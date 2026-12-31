package com.bioos.ui.products

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bioos.data.products.PickerHit
import com.bioos.data.products.ProductPickerController
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.SaveResult
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal fun isSamePickedProduct(a: ProductData, b: ProductData): Boolean =
    (a.id != 0L && b.id != 0L && a.id == b.id) ||
        (!a.barcode.isNullOrBlank() && a.barcode == b.barcode) ||
        (a.name.equals(b.name, ignoreCase = true) && a.brand.orEmpty().equals(b.brand.orEmpty(), ignoreCase = true))

/**
 * Wspólny pasek wyboru produktu, przypięty nad klawiaturą (imePadding):
 * w trybie pełnoekranowym ([expanded] = true) pole wyszukiwania z mikrofonem jest na górze,
 * lista wyników zajmuje całą dostępną wysokość i automatycznie chowa klawiaturę przy przewijaniu,
 * a pasek „Wybrano (N)” na dole jest kompaktowy i rozwijany jednym stuknięciem.
 *
 * [query]/[onQueryChange] pozwalają wywołującemu trzymać wpisany tekst w `rememberSaveable` (przeżywa obrót ekranu, okno uprawnień i powrót z aparatu).
 * [onScan] / [onPhotos] = null ukrywają pozycję menu aparatu (wywołujący sam obsługuje skan i zdjęcia).
 * [showHeader] = false usuwa zdublowany nagłówek i obramowanie, gdy ekran nadrzędny ma już własny pasek „Szukaj produktu / Zamknij”.
 */
@Composable
fun ProductPickerBar(
    controller: ProductPickerController,
    repo: ProductRepository?,
    query: String,
    onQueryChange: (String) -> Unit,
    onPicked: (ProductData) -> Unit,
    onClose: () -> Unit,
    onScan: (() -> Unit)? = null,
    onPhotos: (() -> Unit)? = null,
    /** Własny przepływ „nowy produkt” (np. formularz Produktów w Kuchni); null = wbudowane okno z repozytorium. */
    onNew: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    /** Szybki „+” przy produkcie na liście wyników (zbieranie jednego lub wielu produktów przed podaniem ilości). */
    onQuickAdd: ((ProductData) -> Unit)? = null,
    selectedProducts: List<ProductData> = emptyList(),
    onProceedSelected: (() -> Unit)? = null,
    /** Czy wybór wyniku od razu zapisuje produkt w „Twoich produktach”; false = odroczona adopcja dopiero przy zapisie do dziennika. */
    adoptOnPick: Boolean = true,
    /** Czy pokazać wewnętrzny pasek nagłówka z X (false w ekranie „Szukaj produktu”, który ma już własny nagłówek). */
    showHeader: Boolean = true,
    /** Edytor Diety nie tworzy produktów ani nie zmienia zgód podczas wyboru składnika. */
    previewOnly: Boolean = false
) {
    val ui by controller.state.collectAsState()
    if (!ui.open) return
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    var menu by remember { mutableStateOf(false) }
    var newDialog by remember { mutableStateOf(false) }
    var voiceMatching by remember { mutableStateOf(false) }
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    var showSelectedChips by remember { mutableStateOf(false) }

    val hideKeyboardOnScroll = remember(keyboardController) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && abs(available.y) > 4f) {
                    keyboardController?.hide()
                }
                return Offset.Zero
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
        if (spoken.isBlank()) {
            controller.showMessage("Nie rozpoznano mowy. Spróbuj ponownie.")
            return@rememberLauncherForActivityResult
        }
        keyboardController?.hide()
        if (onQuickAdd != null) {
            voiceMatching = true
            voiceNotice = null
            scope.launch {
                val res = runCatching {
                    withContext(Dispatchers.Default) { controller.matchDictatedProducts(spoken) }
                }.getOrNull()
                voiceMatching = false
                if (res == null) {
                    val cleaned = DietaVoiceMatcher.cleanVoiceQuery(spoken)
                    onQueryChange(cleaned)
                    controller.setQuery(cleaned)
                    return@launch
                }
                val alreadyAdded = selectedProducts.toMutableList()
                var addedCount = 0
                for (p in res.matched) {
                    if (alreadyAdded.none { isSamePickedProduct(it, p) }) {
                        onQuickAdd(p)
                        alreadyAdded += p
                        addedCount++
                    }
                }
                if (res.remainingQueries.isNotEmpty()) {
                    val nextQ = res.remainingQueries.joinToString(", ")
                    onQueryChange(nextQ)
                    controller.setQuery(nextQ)
                    voiceNotice = if (addedCount > 0) {
                        "Dodano głosem z bazy: $addedCount · wybierz pozostałe poniżej."
                    } else null
                } else if (addedCount > 0) {
                    onQueryChange("")
                    controller.setQuery("")
                    voiceNotice = "Dodano głosem z lokalnej bazy: $addedCount."
                } else {
                    voiceNotice = "Podyktowane produkty są już na liście wybranych."
                }
            }
        } else {
            val cleaned = DietaVoiceMatcher.cleanVoiceQuery(spoken)
            voiceNotice = null
            onQueryChange(cleaned)
            controller.setQuery(cleaned)
        }
    }

    fun launchVoiceDictation() {
        try {
            voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    if (onQuickAdd != null) "Podyktuj jeden lub kilka produktów" else "Podyktuj nazwę produktu"
                )
            })
        } catch (_: android.content.ActivityNotFoundException) {
            controller.showMessage("Systemowe dyktowanie głosowe jest niedostępne na tym urządzeniu.")
        }
    }

    if (newDialog && repo != null) NewProductDialog(
        initialName = query, repo = repo, onDismiss = { newDialog = false },
        onCreated = { p -> newDialog = false; onPicked(controller.pickCreated(p)) }
    )
    if (ui.askOnlineConsent) AlertDialog(
        onDismissRequest = { scope.launch { controller.confirmOnline(false) } },
        title = { Text("Szukać w internecie?") },
        text = { Text("Wyślę samą wpisaną nazwę „${ui.query}” do Open Food Facts (bez Twoich danych osobowych). Wyniki zapiszę jako „do potwierdzenia”. Włączyć szukanie w internecie?") },
        confirmButton = { TextButton(onClick = { scope.launch { controller.confirmOnline(true) } }) { Text("Włącz i szukaj") } },
        dismissButton = { TextButton(onClick = { scope.launch { controller.confirmOnline(false) } }) { Text("Nie teraz") } }
    )

    // wysokość paska ≤ 26% ekranu w trybie kompaktowym (Kuchnia / przepis): przy otwartej klawiaturze zostaje miejsce na edytowany wiersz szkicu
    val maxBarHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.26f).dp
    val surfaceBorder = if (expanded && !showHeader) null else BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    val surfaceElevation = if (expanded && !showHeader) 0.dp else 6.dp
    val surfaceShadow = if (expanded && !showHeader) 0.dp else 8.dp
    val gpt = com.bioos.BuildConfig.BUILD_TYPE == "gpt"
    val showOnlineAction = !previewOnly && !ui.busy && (ui.offerOnline || (gpt && query.trim().length >= 2))

    Surface(
        modifier.fillMaxWidth().imePadding(),
        tonalElevation = surfaceElevation,
        shadowElevation = surfaceShadow,
        border = surfaceBorder
    ) {
        Column(
            (if (expanded) Modifier.fillMaxHeight() else Modifier.heightIn(max = maxBarHeight))
                .padding(horizontal = 12.dp, vertical = if (expanded && !showHeader) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (expanded) 4.dp else 6.dp)
        ) {
            if (showHeader) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val headerText = if (ui.targetLabel.equals("Szukaj produktu", ignoreCase = true)) ui.targetLabel else "Edytujesz: ${ui.targetLabel}"
                    Text(headerText, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2)
                    if (!expanded && showOnlineAction) {
                        TextButton(onClick = controller::requestOnline, modifier = Modifier.widthIn(max = 144.dp).heightIn(min = 48.dp)) {
                            Text(if (gpt) "Sprawdź w Open Food Facts" else "Szukaj w internecie")
                        }
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Close, contentDescription = "Zamknij wybór produktu") }
                }
            }

            var expandedGroups by remember(ui.query) { mutableStateOf<Set<String>>(emptySet()) }
            val hasGroups = remember(ui.hits) { ui.hits.any { it.termGroup != null } }
            val groupedHits = remember(ui.hits, hasGroups) {
                if (!hasGroups) emptyList()
                else {
                    val map = LinkedHashMap<String, MutableList<PickerHit>>()
                    for (h in ui.hits) {
                        val g = h.termGroup ?: "Wyniki"
                        map.getOrPut(g) { ArrayList() }.add(h)
                    }
                    map.entries.map { it.key to it.value.toList() }
                }
            }

            fun hitClick(h: PickerHit) {
                keyboardController?.hide()
                scope.launch {
                    if (selectedProducts.isNotEmpty() && onQuickAdd != null && onProceedSelected != null) {
                        val picked = if (adoptOnPick && !previewOnly) controller.pickWithoutClosing(h) else controller.pickTransient(h)
                        picked ?: return@launch
                        if (selectedProducts.none { isSamePickedProduct(it, picked) }) {
                            onQuickAdd(picked)
                        }
                        controller.close()
                        onProceedSelected()
                    } else {
                        val picked = if (adoptOnPick && !previewOnly) controller.pick(h) else controller.pickTransient(h)?.also { controller.close() }
                        picked?.let { onPicked(it) }
                    }
                }
            }

            fun hitQuickAdd(h: PickerHit, isSelected: Boolean) {
                if (onQuickAdd == null) return
                scope.launch {
                    if (isSelected) {
                        val match = selectedProducts.firstOrNull { isSamePickedProduct(it, h.product) } ?: h.product
                        onQuickAdd(match)
                    } else {
                        val picked = if (adoptOnPick && !previewOnly) controller.pickWithoutClosing(h) else controller.pickTransient(h)
                        picked?.let(onQuickAdd)
                    }
                }
            }

            val hits: @Composable () -> Unit = {
                if (ui.hits.isNotEmpty()) LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = expanded)
                        .nestedScroll(hideKeyboardOnScroll)
                ) {
                    if (hasGroups) {
                        groupedHits.forEach { (groupLabel, list) ->
                            val isExp = groupLabel in expandedGroups
                            val visible = if (isExp) list else list.take(4)
                            item(key = "grp_hdr_$groupLabel") {
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "„$groupLabel” (${list.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (list.size > 4) {
                                        TextButton(
                                            onClick = {
                                                expandedGroups = if (isExp) expandedGroups - groupLabel else expandedGroups + groupLabel
                                            },
                                            modifier = Modifier.heightIn(min = 36.dp)
                                        ) {
                                            Text(if (isExp) "Zwiń" else "Pokaż więcej (${list.size - 4})")
                                        }
                                    }
                                }
                            }
                            items(visible, key = { "g:$groupLabel|" + (it.product.barcode ?: "") + "|" + it.product.id + "|" + it.product.name + "|" + it.product.brand }) { h ->
                                val isSelected = selectedProducts.any { isSamePickedProduct(it, h.product) }
                                HitRow(
                                    h = h,
                                    onClick = { hitClick(h) },
                                    isSelected = isSelected,
                                    onQuickAdd = if (onQuickAdd == null) null else ({ hitQuickAdd(h, isSelected) })
                                )
                            }
                        }
                    } else {
                        items(ui.hits, key = { (it.product.barcode ?: "") + "|" + it.product.id + "|" + it.product.name + "|" + it.product.brand }) { h ->
                            val isSelected = selectedProducts.any { isSamePickedProduct(it, h.product) }
                            HitRow(
                                h = h,
                                onClick = { hitClick(h) },
                                isSelected = isSelected,
                                onQuickAdd = if (onQuickAdd == null) null else ({ hitQuickAdd(h, isSelected) })
                            )
                        }
                    }
                    if (ui.extraEnglishHits.isNotEmpty()) {
                        item(key = "extra_english_toggle") {
                            TextButton(
                                onClick = { controller.toggleExtraEnglish() },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("picker_toggle_extra_english")
                            ) {
                                Text(
                                    if (ui.showExtraEnglish) "Ukryj pozycje angielskie"
                                    else "Pokaż pozycje angielskie z baz źródłowych (${ui.extraEnglishHits.size})"
                                )
                            }
                        }
                        if (ui.showExtraEnglish) {
                            items(ui.extraEnglishHits, key = { "en|" + (it.product.barcode ?: "") + "|" + it.product.id + "|" + it.product.name + "|" + it.product.brand }) { h ->
                                val isSelected = selectedProducts.any { isSamePickedProduct(it, h.product) }
                                HitRow(
                                    h = h,
                                    onClick = { hitClick(h) },
                                    isSelected = isSelected,
                                    onQuickAdd = if (onQuickAdd == null) null else ({ hitQuickAdd(h, isSelected) })
                                )
                            }
                        }
                    }
                }
            }

            if (expanded) {
                // Tryb pełnoekranowy: pole wyszukiwania + mikrofon na górze, pod nim kompaktowy pasek akcji, a poniżej pełna lista wyników
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            voiceNotice = null
                            onQueryChange(it)
                            controller.setQuery(it)
                        },
                        singleLine = true,
                        placeholder = {
                            Text(
                                if (onQuickAdd != null) "Szukaj (np. jabłko, twaróg) lub dyktuj" else "Szukaj produktu…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = {
                                voiceNotice = null
                                onQueryChange("")
                                controller.setQuery("")
                            }) {
                                Icon(Icons.Default.Clear, contentDescription = "Wyczyść wyszukiwanie")
                            }
                        }) else null,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(
                        onClick = ::launchVoiceDictation,
                        enabled = !voiceMatching,
                        modifier = Modifier.size(48.dp).testTag("picker_voice_btn")
                    ) {
                        if (voiceMatching) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = if (onQuickAdd != null) "Dodaj produkty głosem" else "Dyktuj nazwę produktu"
                            )
                        }
                    }
                }

                // Jednolinijkowy, kompaktowy pasek akcji (nie zabiera miejsca wynikom)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!previewOnly && (repo != null || onNew != null)) {
                        TextButton(
                            onClick = { if (onNew != null) onNew() else newDialog = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .semantics { contentDescription = "Dodaj jako nowy produkt" }
                        ) {
                            Text("Nowy")
                        }
                    }
                    if (!previewOnly) TextButton(
                        onClick = { scope.launch { controller.estimateAi()?.let { onPicked(it) } } },
                        enabled = !ui.aiBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .semantics { contentDescription = "Szacunek AI dla wpisanej nazwy" }
                    ) {
                        if (ui.aiBusy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("Szacunek AI")
                    }
                    if (showOnlineAction) {
                        TextButton(
                            onClick = controller::requestOnline,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Text(if (gpt) "Sprawdź w Open Food Facts" else "Szukaj w internecie")
                        }
                    }
                    if (onScan != null || onPhotos != null) {
                        Column {
                            TextButton(
                                onClick = { menu = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 38.dp)
                            ) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Aparat")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                onScan?.let { DropdownMenuItem(text = { Text("Skanuj kod") }, onClick = { menu = false; it() }) }
                                onPhotos?.let { DropdownMenuItem(text = { Text("Zdjęcia etykiety") }, onClick = { menu = false; it() }) }
                            }
                        }
                    }
                }

                if (ui.busy || voiceMatching) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            if (voiceMatching) "  Dopasowuję z lokalnej bazy…" else "  Szukam…",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (ui.noResults && !ui.busy && !voiceMatching) {
                    Text(
                        "Nie znaleziono „${ui.query.trim()}”. Zmień wpis, dodaj nowy produkt albo użyj szacunku AI.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                voiceNotice?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                ui.message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }

                if (ui.hits.isNotEmpty()) {
                    hits()
                } else if (query.trim().length < 2 && !ui.busy && ui.recentHits.isNotEmpty()) {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .nestedScroll(hideKeyboardOnScroll)
                            .testTag("picker_recent_list")
                    ) {
                        item(key = "recent_hdr") {
                            Text(
                                text = "Ostatnio używane",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        items(ui.recentHits, key = { "rec|" + (it.product.barcode ?: "") + "|" + it.product.id + "|" + it.product.name + "|" + it.product.brand }) { h ->
                            val isSelected = selectedProducts.any { isSamePickedProduct(it, h.product) }
                            HitRow(
                                h = h,
                                onClick = { hitClick(h) },
                                isSelected = isSelected,
                                onQuickAdd = if (onQuickAdd == null) null else ({ hitQuickAdd(h, isSelected) })
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
            } else {
                // Tryb kompaktowy (Kuchnia / przepis): lista wyników nad polem wpisu
                hits()
                if (ui.busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text("  Szukam…", style = MaterialTheme.typography.bodySmall) }
                if (ui.noResults && !ui.busy) Text("Nie znaleziono „${ui.query.trim()}”. Zmień wpis, dodaj produkt (plus) albo poproś o szacunek AI.", style = MaterialTheme.typography.bodySmall)
                ui.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { onQueryChange(it); controller.setQuery(it) },
                        singleLine = false,
                        maxLines = 3,
                        label = { Text("Szukaj produktu") },
                        placeholder = { Text("np. twaróg, masło, jajko") },
                        trailingIcon = if (query.isNotEmpty()) ({
                            IconButton(onClick = { onQueryChange(""); controller.setQuery("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Wyczyść wyszukiwanie")
                            }
                        }) else null,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                    )
                    if (onScan != null || onPhotos != null) {
                        Column {
                            IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.PhotoCamera, contentDescription = "Aparat: skan kodu albo zdjęcia etykiety") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                onScan?.let { DropdownMenuItem(text = { Text("Skanuj kod") }, onClick = { menu = false; it() }) }
                                onPhotos?.let { DropdownMenuItem(text = { Text("Zdjęcia etykiety") }, onClick = { menu = false; it() }) }
                            }
                        }
                    }
                    if (!previewOnly && (repo != null || onNew != null)) {
                        TextButton(
                            onClick = { if (onNew != null) onNew() else newDialog = true },
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "Dodaj jako nowy produkt" }
                        ) {
                            Text("Nowy")
                        }
                    }
                    if (!previewOnly) IconButton(onClick = { scope.launch { controller.estimateAi()?.let { onPicked(it) } } }, enabled = !ui.aiBusy, modifier = Modifier.size(48.dp)) {
                        if (ui.aiBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.AutoAwesome, contentDescription = "Szacunek AI dla wpisanej nazwy")
                    }
                }
            }

            if (selectedProducts.isNotEmpty() && onProceedSelected != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().testTag("picker_selected_bar")
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (showSelectedChips) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                selectedProducts.forEach { sp ->
                                    val chipKey = if (sp.id != 0L) "id:${sp.id}" else "tmp:${sp.source}|${sp.barcode.orEmpty()}|${sp.name}|${sp.brand.orEmpty()}"
                                    key(chipKey) {
                                        FilterChip(
                                            selected = true,
                                            onClick = { onQuickAdd?.invoke(sp) },
                                            label = { Text("${sp.displayName} ×", maxLines = 1) }
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 44.dp)
                                    .clickable { showSelectedChips = !showSelectedChips }
                                    .padding(end = 8.dp)
                                    .testTag("picker_selected_toggle"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Wybrano (${selectedProducts.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Icon(
                                    imageVector = if (showSelectedChips) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                    contentDescription = if (showSelectedChips) "Zwiń wybrane produkty" else "Pokaż wybrane produkty",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Button(
                                onClick = {
                                    keyboardController?.hide()
                                    controller.close()
                                    onProceedSelected()
                                },
                                modifier = Modifier.heightIn(min = 44.dp).testTag("picker_proceed_selected")
                            ) {
                                Text("Podaj ilości (${selectedProducts.size}) →")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HitRow(
    h: PickerHit,
    onClick: () -> Unit,
    isSelected: Boolean = false,
    onQuickAdd: (() -> Unit)? = null
) {
    val p = h.product
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 6.dp)
        ) {
            Text((if (h.isDefault) "★ " else "") + p.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            val hasSevereFlag = h.flags.any { it.startsWith("⚠") || it.contains("szacunek AI", ignoreCase = true) }
            Text(
                buildString {
                    append("%.0f".format(p.nutrients.kcal))
                    if (p.portionBased) {
                        append(" kcal na porcję")
                        p.portionLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" • $it") }
                    } else {
                        append(" kcal/100 g")
                    }
                    append(" • ${h.sourceLabel}")
                    h.flags.forEach { append(" • $it") }
                },
                style = MaterialTheme.typography.labelSmall, color = if (hasSevereFlag) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onQuickAdd != null) {
            val tag = "picker_quick_add_${p.id}_${p.name}"
            if (isSelected) {
                FilledTonalIconButton(
                    onClick = onQuickAdd,
                    modifier = Modifier.size(48.dp).testTag(tag)
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Usuń z wybranych: ${p.displayName}")
                }
            } else {
                OutlinedIconButton(
                    onClick = onQuickAdd,
                    modifier = Modifier.size(48.dp).testTag(tag)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Dodaj do wybranych: ${p.displayName}")
                }
            }
        }
    }
}

/** „Dodaj jako nowy produkt”: nazwa z paska jako punkt wyjścia, liczby na 100 g (kcal, białko, tłuszcz, węglowodany) i potwierdzenie z opakowaniem; zapis przez [ProductRepository.save] (walidacja w kodzie). */
@Composable
private fun NewProductDialog(initialName: String, repo: ProductRepository, onDismiss: () -> Unit, onCreated: (ProductData) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initialName.trim()) }
    var brand by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Nowy produkt (na 100 g)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nazwa") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(brand, { brand = it }, label = { Text("Marka (opcjonalnie)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(kcal, { kcal = it }, label = { Text("kcal") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(protein, { protein = it }, label = { Text("Białko g") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(fat, { fat = it }, label = { Text("Tłuszcz g") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                    OutlinedTextField(carbs, { carbs = it }, label = { Text("Węgle g") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, { checked = it })
                    Text("Liczby sprawdzone z opakowaniem", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val n = Nutrients100(num(kcal) ?: Double.NaN, num(protein) ?: Double.NaN, num(fat) ?: Double.NaN, num(carbs) ?: Double.NaN)
                if (name.trim().length < 2) { error = "Podaj nazwę (min. 2 znaki)."; return@TextButton }
                if (listOf(n.kcal, n.proteinG, n.fatG, n.carbsG).any { it.isNaN() }) { error = "Wpisz kcal, białko, tłuszcz i węglowodany (na 100 g)."; return@TextButton }
                saving = true; error = null
                scope.launch {
                    val draft = ProductData(0L, name.trim(), brand.trim().takeIf { it.isNotEmpty() }, null, emptyList(), n, ProductSource.OWN, confirmed = checked)
                    when (val r = repo.save(draft, userConfirmed = checked)) {
                        is SaveResult.Rejected -> { error = r.messages.joinToString(" "); saving = false }
                        is SaveResult.Saved -> repo.get(r.id)?.let(onCreated) ?: run { error = "Zapisano, ale nie udało się odczytać produktu."; saving = false }
                    }
                }
            }) { Text(if (saving) "Zapisuję…" else "Zapisz i użyj") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } }
    )
}
