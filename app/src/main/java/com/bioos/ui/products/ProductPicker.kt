package com.bioos.ui.products

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.data.products.PickerHit
import com.bioos.data.products.ProductPickerController
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.SaveResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.launch

internal fun isSamePickedProduct(a: ProductData, b: ProductData): Boolean =
    (a.id != 0L && b.id != 0L && a.id == b.id) ||
        (!a.barcode.isNullOrBlank() && a.barcode == b.barcode) ||
        (a.name.equals(b.name, ignoreCase = true) && a.brand.orEmpty().equals(b.brand.orEmpty(), ignoreCase = true))

/**
 * Wspólny pasek wyboru produktu, przypięty nad klawiaturą (imePadding): nagłówek „Edytujesz: …” z X, lista wyników tuż nad polem, pole wyszukiwania i trzy ikony
 * (aparat → skan kodu / zdjęcia etykiety, plus → nowy produkt, AI → szacunek dla wpisanej nazwy). Pola dotykowe ≥ 48 dp. Cała logika siedzi w [ProductPickerController].
 * [onPicked] dostaje zapisany w bazie produkt — podstawienie zachowuje ilość składnika (po stronie wywołującego). Brak cichych zmian: nic nie jest podmieniane bez dotknięcia wyniku.
 *
 * [query]/[onQueryChange] pozwalają wywołującemu trzymać wpisany tekst w `rememberSaveable` (przeżywa obrót ekranu, okno uprawnień i powrót z aparatu).
 * [onScan] / [onPhotos] = null ukrywają pozycję menu aparatu (wywołujący sam obsługuje skan i zdjęcia).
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
    adoptOnPick: Boolean = true
) {
    val ui by controller.state.collectAsState()
    if (!ui.open) return
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var newDialog by remember { mutableStateOf(false) }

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

    // wysokość paska ≤ 35% ekranu: przy otwartej klawiaturze zostaje miejsce na pole wiadomości pod nim (Kuchnia) i pasek nie wjeżdża pod pasek statusu; lista wyników się kurczy, pole i ikony zostają
    val maxBarHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.26f).dp   // 26%: przy klawiaturze zostaje miejsce na edytowany wiersz szkicu (decyzja 101; wcześniej 35% zapadało okno do zera)
    Surface(modifier.fillMaxWidth().imePadding(), tonalElevation = 6.dp, shadowElevation = 8.dp, border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)) {
        Column((if (expanded) Modifier.fillMaxHeight() else Modifier.heightIn(max = maxBarHeight)).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val headerText = if (ui.targetLabel.equals("Szukaj produktu", ignoreCase = true)) ui.targetLabel else "Edytujesz: ${ui.targetLabel}"
                Text(headerText, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, maxLines = 2)
                val gpt = com.bioos.BuildConfig.BUILD_TYPE == "gpt"
                if (!ui.busy && (ui.offerOnline || (gpt && query.trim().length >= 2))) {
                    TextButton(onClick = controller::requestOnline, modifier = Modifier.widthIn(max = 144.dp).heightIn(min = 48.dp)) {
                        Text(if (gpt) "Sprawdź w Open Food Facts" else "Szukaj w internecie")
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Close, contentDescription = "Zamknij wybór produktu") }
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
                scope.launch {
                    if (selectedProducts.isNotEmpty() && onQuickAdd != null && onProceedSelected != null) {
                        val picked = if (adoptOnPick) controller.pickWithoutClosing(h) else controller.pickTransient(h)
                        picked ?: return@launch
                        if (selectedProducts.none { isSamePickedProduct(it, picked) }) {
                            onQuickAdd(picked)
                        }
                        controller.close()
                        onProceedSelected()
                    } else {
                        val picked = if (adoptOnPick) controller.pick(h) else controller.pickTransient(h)?.also { controller.close() }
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
                        val picked = if (adoptOnPick) controller.pickWithoutClosing(h) else controller.pickTransient(h)
                        picked?.let(onQuickAdd)
                    }
                }
            }

            val hits: @Composable () -> Unit = {
                if (ui.hits.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = expanded)) {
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
                if (ui.hits.isNotEmpty()) hits()
                else Spacer(Modifier.weight(1f))
            } else {
                hits()
            }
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
                if (repo != null || onNew != null) {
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
                IconButton(onClick = { scope.launch { controller.estimateAi()?.let { onPicked(it) } } }, enabled = !ui.aiBusy, modifier = Modifier.size(48.dp)) {
                    if (ui.aiBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Default.AutoAwesome, contentDescription = "Szacunek AI dla wpisanej nazwy")
                }
            }
            if (onQuickAdd != null) {
                Text(
                    text = "Wskazówka: możesz wpisać kilka produktów po przecinku (np. „twaróg, masło, jajko”) i dodawać je przyciskiem „+”, a potem podać ilości na jednym ekranie.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selectedProducts.isNotEmpty() && onProceedSelected != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().testTag("picker_selected_bar")
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "Wybrano (${selectedProducts.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Button(
                                onClick = {
                                    controller.close()
                                    onProceedSelected()
                                },
                                modifier = Modifier.heightIn(min = 44.dp).testTag("picker_proceed_selected")
                            ) {
                                Text("Podaj ilości (${selectedProducts.size}) →")
                            }
                        }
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
                "${"%.0f".format(p.nutrients.kcal)} kcal/100 g • ${h.sourceLabel}" + h.flags.joinToString("") { " • $it" },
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
