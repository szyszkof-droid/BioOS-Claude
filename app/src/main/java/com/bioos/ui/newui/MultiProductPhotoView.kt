package com.bioos.ui.newui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.bioos.data.products.LabelPhotoFile
import com.bioos.data.products.MultiProductPhotoService
import com.bioos.data.products.PhotoBatchResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiPhotoDraftItem
import com.bioos.domain.products.MultiPhotoMatchStatus
import com.bioos.domain.products.MultiProductPhotoParser
import com.bioos.domain.products.ProductCardModel
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ScannerDiary
import com.bioos.domain.products.ScannerRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Widok „Wiele z foto” (Etap 3): użytkownik robi jedno zdjęcie wielu produktów lub wybiera je z galerii.
 * 1. Model Vision (dostawca z Ustawień) odczytuje widoczne nazwy lub części nazw, marki i wydrukowaną wagę opakowania.
 * 2. [MultiProductPhotoService] dopasowuje każdy odczytany produkt przez [com.bioos.data.dishes.StrictIngredientMatcher] do zweryfikowanej bazy.
 * 3. Zgodnie z decyzją 41 (D1) pole ilości jest początkowo puste i wymagane przed dodaniem do dziennika; waga z opakowania jest jedynie podpowiedzią (chipem).
 * 4. Produkty porcjowe ([ProductData.portionBased], D2) przyjmują liczbę porcji zamiast gramów.
 * 5. Zdjęcie z aparatu/galerii jest skalowane z użyciem `inSampleSize` i obracane wg EXIF na `Dispatchers.IO` ([LabelPhotoFile], D6).
 */
@Composable
fun MultiProductPhotoView(
    service: MultiProductPhotoService,
    detectFromBitmap: suspend (Bitmap, String) -> Result<List<DetectedPhotoItem>>,
    providerLabel: String = "AI",
    diary: ScannerDiaryPorts? = null,
    initialMeal: MealType? = null,
    searchBar: (@Composable (onPicked: (ProductData) -> Unit, onClose: () -> Unit) -> Unit)? = null,
    /** Opcjonalny pasek wyszukiwania ze wstępnie wpisaną frazą z karty (Drobne 4). */
    searchBarWithQuery: (@Composable (initialQuery: String, onPicked: (ProductData) -> Unit, onClose: () -> Unit) -> Unit)? = null,
    onUseInKitchen: ((ProductData, Double?) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photoFile = remember { File(context.cacheDir, "multi_products_photo.jpg") }

    var hintText by rememberSaveable { mutableStateOf("") }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var summaryBanner by remember { mutableStateOf<String?>(null) }
    val rowsSaver = com.bioos.ui.draftSaver(::photoFields, ::readPhotoFields)
    var items by rememberSaveable(stateSaver = rowsSaver) { mutableStateOf<List<MultiPhotoDraftItem>>(emptyList()) }
    var nextManualId by rememberSaveable { mutableIntStateOf(100) }
    var meal by rememberSaveable(initialMeal) { mutableStateOf(initialMeal) }
    LaunchedEffect(initialMeal) { if (initialMeal != null && meal == null) meal = initialMeal }
    var pickingForItemId by remember { mutableStateOf<Int?>(null) }
    var draftId by rememberSaveable { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var savingAll by remember { mutableStateOf(false) }
    var savedItemIds by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<Set<Int>, IntArray>(
        save = { it.toIntArray() }, restore = { it.toSet() }
    )) { mutableStateOf<Set<Int>>(emptySet()) }
    // Po utracie procesu między transakcją a odpowiedzią stan ekranu może być starszy
    // od pokwitowań. Nie pokazuj jako zapisanych ilości z takiego szkicu.
    var reconciling by remember(draftId) { mutableStateOf(items.isNotEmpty() && diary?.photoWriter != null) }
    var reconcileError by remember(draftId) { mutableStateOf(false) }
    LaunchedEffect(draftId, diary?.photoWriter) {
        val writer = diary?.photoWriter ?: return@LaunchedEffect
        if (!reconciling) return@LaunchedEffect
        val key = draftId
        try {
            val receipts = writer.completed(key)
            if (draftId == key) {
                val unknown = receipts - savedItemIds
                if (unknown.isNotEmpty()) {
                    items = items.filterNot { it.id in unknown }
                    summaryBanner = "Odnaleziono wcześniejszy zapis. Sprawdź ilości w Dzienniku."
                }
                savedItemIds = savedItemIds + receipts
                reconciling = false
            }
        } catch (e: android.database.SQLException) {
            reconcileError = true
        }
    }
    if (reconciling) {
        Text(if (reconcileError) "Nie można potwierdzić zapisów. Otwórz ponownie zdjęcie po sprawdzeniu Dziennika."
             else "Sprawdzam wcześniejszy zapis…")
        return
    }
    var lastRemoved by remember { mutableStateOf<Pair<Int, MultiPhotoDraftItem>?>(null) }

    suspend fun analyzeBitmap(bmp: Bitmap) {
        busyMessage = "Odczytuję produkty ze zdjęcia ($providerLabel) i dopasowuję do bazy…"
        errorMessage = null
        summaryBanner = null
        val rowsBefore = items
        val savedBefore = savedItemIds
        val detectedRes = detectFromBitmap(bmp, hintText)
        detectedRes.fold(
            onSuccess = { detected ->
                val resolved = service.resolveDetectedItems(detected)
                if (items !== rowsBefore || savedItemIds != savedBefore || savingAll) {
                    busyMessage = null
                    errorMessage = "Lista została zmieniona. Zachowano Twoje poprawki."
                    return@fold
                }
                draftId = java.util.UUID.randomUUID().toString()
                savedItemIds = emptySet()
                lastRemoved = null
                items = resolved
                nextManualId = (resolved.maxOfOrNull { it.id } ?: 0) + 1
                busyMessage = null
            },
            onFailure = { err ->
                busyMessage = null
                errorMessage = err.message ?: "Nie udało się odczytać produktów ze zdjęcia."
            }
        )
    }

    val hdCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (!ok) {
            runCatching { photoFile.delete() }
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            busyMessage = "Wczytuję zdjęcie…"
            errorMessage = null
            val bmp = withContext(Dispatchers.IO) {
                try {
                    LabelPhotoFile.decode(photoFile, maxDim = 1600)
                } finally {
                    runCatching { photoFile.delete() }
                }
            }
            if (bmp != null) analyzeBitmap(bmp) else {
                busyMessage = null
                errorMessage = "Nie udało się wczytać zdjęcia z aparatu."
            }
        }
    }

    val fallbackCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            scope.launch { analyzeBitmap(bmp) }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busyMessage = "Wczytuję obraz z galerii…"
            errorMessage = null
            val bmp = withContext(Dispatchers.IO) {
                LabelPhotoFile.decode(context, uri, maxDim = 1600)
            }
            if (bmp != null) analyzeBitmap(bmp) else {
                busyMessage = null
                errorMessage = "Nie udało się otworzyć wybranego obrazu."
            }
        }
    }

    val activePickerItemId = pickingForItemId
    val hasSearchBar = searchBarWithQuery != null || searchBar != null
    if (activePickerItemId != null && hasSearchBar) {
        val targetForSeed = items.firstOrNull { it.id == activePickerItemId }
        val seedQuery = targetForSeed?.editedPhrase?.trim().orEmpty()
        val onPickedFromCatalog: (ProductData) -> Unit = { picked ->
            val target = items.firstOrNull { it.id == activePickerItemId }
            pickingForItemId = null
            if (target != null && target.id !in savedItemIds && !savingAll) {
                scope.launch {
                    val updated = service.selectCandidate(target, picked)
                    items = items.map { if (!savingAll && it === target && it.id !in savedItemIds) updated else it }
                }
            }
        }
        val onCloseCatalog: () -> Unit = { pickingForItemId = null }
        Box(Modifier.fillMaxSize().testTag("multi_photo_picker")) {
            if (searchBarWithQuery != null) searchBarWithQuery(seedQuery, onPickedFromCatalog, onCloseCatalog)
            else searchBar?.invoke(onPickedFromCatalog, onCloseCatalog)
        }
        return
    }

    val readyEntries = remember(items, savedItemIds) {
        MultiProductPhotoParser.readyEntries(items).filterNot { it.itemId in savedItemIds }
    }
    val matchedCount = remember(items, savedItemIds) { items.count { it.isProductMatched && it.id !in savedItemIds } }
    val missingAmountCount = remember(items, savedItemIds) { items.count { it.id !in savedItemIds && it.isProductMatched && !it.isReadyToAdd } }
    val unresolvedCount = remember(items) { items.count { it.included && !it.isProductMatched } }

    Column(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("multi_photo_view"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            BioCard(tone = BioTone.NEUTRAL) {
                Text(
                    "Zdjęcie wielu produktów ($providerLabel)",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BioTokens.Text
                )
                Text(
                    "Zrób jedno zdjęcie kilku produktów. AI odczyta widoczne nazwy lub ich fragmenty, a aplikacja dopasuje je do bazy produktów. Aby dodać produkt do dziennika, podaj zjedzoną ilość (lub kliknij podpowiedź z opakowania) i wybierz posiłek.",
                    fontSize = 12.sp,
                    color = BioTokens.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                OutlinedTextField(
                    value = hintText,
                    onValueChange = { hintText = it },
                    label = { Text("Wskazówka do zdjęcia (opcjonalnie, np. produkty na śniadanie)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("multi_photo_hint")
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BioButton(
                        text = if (busyMessage != null) "Analizuję…" else "Zrób zdjęcie produktów",
                        onClick = {
                            runCatching {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                                hdCameraLauncher.launch(uri)
                            }.onFailure { fallbackCameraLauncher.launch() }
                        },
                        enabled = busyMessage == null && !savingAll,
                        modifier = Modifier.weight(1f).testTag("multi_photo_take")
                    )
                    BioButton(
                        text = "Z galerii",
                        onClick = { galleryLauncher.launch("image/*") },
                        enabled = busyMessage == null && !savingAll,
                        kind = BioButtonKind.OUTLINED,
                        modifier = Modifier.testTag("multi_photo_gallery")
                    )
                }
                BioChipRow(Modifier.padding(top = 8.dp)) {
                    BioChip(
                        text = "+ Dopisz pozycję ręcznie",
                        onClick = {
                            val newId = nextManualId++
                            // D3: ręcznie dopisana pozycja ma partialRead = false i puste pole ilości (D1)
                            val manualDetected = DetectedPhotoItem(rawName = "", partialRead = false)
                            items = items + MultiPhotoDraftItem(
                                id = newId,
                                detected = manualDetected,
                                editedPhrase = "",
                                gramsText = "",
                                status = MultiPhotoMatchStatus.UNKNOWN,
                                note = "Wpisz nazwę lub fragment nazwy i kliknij „Dopasuj po nazwie”."
                            )
                        },
                        tone = BioTone.NEUTRAL,
                        modifier = Modifier.testTag("multi_photo_add_manual")
                    )
                    if (items.isNotEmpty()) {
                        BioChip(
                            text = "Wyczyść listę",
                            onClick = {
                                    if (!savingAll) {
                                        items = emptyList()
                                        draftId = java.util.UUID.randomUUID().toString()
                                        savedItemIds = emptySet()
                                        summaryBanner = null
                                        errorMessage = null
                                        lastRemoved = null
                                    }
                                },
                            tone = BioTone.NEUTRAL,
                            modifier = Modifier.testTag("multi_photo_clear")
                        )
                    }
                }
            }
        }

        busyMessage?.let { msg ->
            item {
                BioCard(tone = BioTone.NEUTRAL) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text(msg, fontSize = 13.sp, color = BioTokens.Text)
                    }
                }
            }
        }

        errorMessage?.let { err ->
            item {
                BioCard(tone = BioTone.DANGER, modifier = Modifier.testTag("multi_photo_error")) {
                    Text(err, fontSize = 13.sp, color = BioTokens.Text)
                }
            }
        }

        summaryBanner?.let { banner ->
            item {
                BioCard(tone = BioTone.OK, modifier = Modifier.testTag("multi_photo_banner")) {
                    Text(banner, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                }
            }
        }

        if (items.isNotEmpty()) {
            item {
                BioCard(tone = if (unresolvedCount == 0 && missingAmountCount == 0 && readyEntries.isNotEmpty()) BioTone.OK else BioTone.WARN) {
                    val statusParts = buildList {
                        add("Pozycji: ${items.size}")
                        add("dopasowano: $matchedCount")
                        add("z podaną ilością: ${readyEntries.size}")
                        if (missingAmountCount > 0) add("brakuje ilości: $missingAmountCount")
                        if (unresolvedCount > 0) add("do wyboru/poprawy: $unresolvedCount")
                    }
                    Text(
                        statusParts.joinToString(" • "),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BioTokens.Text,
                        modifier = Modifier.testTag("multi_photo_summary")
                    )
                    if (diary != null) {
                        Text(
                            "Wybierz posiłek dla pozycji dodawanych do dziennika:",
                            fontSize = 12.sp,
                            color = BioTokens.TextSecondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        BioChipRow(Modifier.padding(top = 4.dp).testTag("multi_photo_meal_chips")) {
                            MealType.entries.forEach { t ->
                                BioChip(
                                    t.label.replaceFirstChar { it.uppercase() },
                                    { meal = t },
                                    tone = if (t == meal) BioTone.OK else BioTone.NEUTRAL
                                )
                            }
                        }
                        val canSaveAll = diary.photoWriter != null && readyEntries.isNotEmpty() && meal != null && !savingAll
                        val buttonLabel = when {
                            savingAll -> "Dodaję produkty…"
                            items.isNotEmpty() && items.all { it.id in savedItemIds } -> "Zapisano wszystkie pozycje"
                            matchedCount == 0 -> "Najpierw dopasuj co najmniej 1 produkt"
                            readyEntries.isEmpty() -> "Podaj ilość przy dopasowanych produktach"
                            meal == null -> "Wybierz posiłek powyżej (gotowe: ${readyEntries.size})"
                            else -> "Dodaj gotowe pozycje (${readyEntries.size}) do dziennika"
                        }
                        BioButton(
                            text = buttonLabel,
                            onClick = {
                                val chosenMeal = meal ?: return@BioButton
                                if (readyEntries.isEmpty() || savingAll) return@BioButton
                                val writer = diary.photoWriter ?: return@BioButton
                                val key = draftId
                                savingAll = true
                                errorMessage = null
                                summaryBanner = null
                                scope.launch {
                                    try {
                                        val result = writer.save(key, readyEntries, chosenMeal)
                                        if (key != draftId) return@launch
                                        val completed = when (result) {
                                            is PhotoBatchResult.Saved -> {
                                                val today = result.today?.let { " • Dziś razem: ${groupDigits(it)} kcal" }.orEmpty()
                                                summaryBanner = "Dodano do dziennika (${result.ids.size} poz., +${result.kcal} kcal): " +
                                                    result.names.joinToString(", ") + today
                                                result.ids
                                            }
                                            is PhotoBatchResult.AlreadySaved -> {
                                                items = items.filterNot { it.id in result.ids }
                                                summaryBanner = "Te pozycje zapisano wcześniej. Sprawdź dziennik i zatwierdź pozostałe."
                                                result.ids
                                            }
                                            is PhotoBatchResult.Rejected -> {
                                                errorMessage = result.message
                                                emptySet()
                                            }
                                        }
                                        savedItemIds = savedItemIds + completed
                                        items = items.map { if (it.id in completed) it.copy(included = false) else it }
                                    } finally {
                                        savingAll = false
                                    }
                                }
                            },
                            enabled = canSaveAll,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).testTag("multi_photo_add_all"),
                            height = BioTokens.PrimaryActionHeight
                        )
                    }
                }
            }

            items(items, key = { it.id }) { item ->
                MultiPhotoItemCard(
                    item = item,
                    alreadySaved = item.id in savedItemIds,
                    hasSearchBar = hasSearchBar,
                    onToggleInclude = { checked ->
                        if (!savingAll && item.id !in savedItemIds) items = items.map { if (it.id == item.id) it.copy(included = checked) else it }
                    },
                    onPhraseChange = { newText ->
                        items = items.map { if (!savingAll && it.id == item.id && item.id !in savedItemIds) it.editPhrase(newText) else it }
                    },
                    onGramsChange = { newGrams ->
                        items = items.map { if (!savingAll && it.id == item.id && item.id !in savedItemIds) it.copy(gramsText = newGrams) else it }
                    },
                    onRematch = {
                        scope.launch {
                            val updated = service.rematchItem(item, item.editedPhrase)
                            items = items.map { if (!savingAll && it === item && item.id !in savedItemIds) updated else it }
                        }
                    },
                    onPickCandidate = { cand ->
                        scope.launch {
                            val updated = service.selectCandidate(item, cand)
                            items = items.map { if (!savingAll && it === item && item.id !in savedItemIds) updated else it }
                        }
                    },
                    onOpenSearch = { if (!savingAll && item.id !in savedItemIds) pickingForItemId = item.id },
                    onRemove = {
                        val idx = items.indexOfFirst { it.id == item.id }
                        if (!savingAll && item.id !in savedItemIds && idx >= 0) {
                            lastRemoved = idx to item
                            items = items.filterNot { it.id == item.id }
                        }
                    },
                    onUseInKitchen = onUseInKitchen?.let { use ->
                        {
                            val p = item.selectedProduct
                            if (p != null && !p.portionBased) use(p, item.parsedGrams())
                        }
                    }
                )
            }
        }
    }
    // P3-5: pasek „Usunięto … Cofnij” przypięty u dołu ekranu, zawsze widoczny niezależnie od przewinięcia listy
    lastRemoved?.let { (removedIdx, removedItem) ->
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            BioCard(tone = BioTone.NEUTRAL, modifier = Modifier.testTag("multi_photo_undo_remove")) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val removedLabel = removedItem.editedPhrase.ifBlank { "pozycję" }
                    Text(
                        "Usunięto „$removedLabel”.",
                        fontSize = 13.sp,
                        color = BioTokens.Text,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    BioChip(
                        text = "Cofnij",
                        onClick = {
                            val idx = removedIdx.coerceIn(0, items.size)
                            items = items.toMutableList().apply { add(idx, removedItem) }
                            lastRemoved = null
                        },
                        tone = BioTone.OK
                    )
                }
            }
        }
    }
    }
}

@Composable
internal fun MultiPhotoItemCard(
    item: MultiPhotoDraftItem,
    alreadySaved: Boolean,
    hasSearchBar: Boolean,
    onToggleInclude: (Boolean) -> Unit,
    onPhraseChange: (String) -> Unit,
    onGramsChange: (String) -> Unit,
    onRematch: () -> Unit,
    onPickCandidate: (ProductData) -> Unit,
    onOpenSearch: () -> Unit,
    onRemove: () -> Unit,
    onUseInKitchen: (() -> Unit)?
) {
    if (alreadySaved) {
        BioCard(tone = BioTone.OK, modifier = Modifier.testTag("multi_photo_item_${item.id}")) {
            Text("Dodano do dziennika ✓", color = BioTokens.Accent)
            val quantity = item.gramsText.trim()
            val unit = if (item.selectedProduct?.portionBased == true) "porcji" else "g"
            Text("${item.selectedProduct?.displayName ?: item.editedPhrase} · $quantity $unit")
            Text("Ilość możesz zmienić w Dzienniku.", color = BioTokens.TextSecondary)
        }
        return
    }
    val isPortionBased = item.selectedProduct?.portionBased == true
    val hasValidQuantity = item.toDiaryDecision() != null
    val cardTone = when {
        !item.included -> BioTone.NEUTRAL
        item.isReadyToAdd -> BioTone.OK
        item.status == MultiPhotoMatchStatus.EXCLUDED -> BioTone.DANGER
        else -> BioTone.WARN
    }
    val statusBadge = when (item.status) {
        MultiPhotoMatchStatus.MATCHED -> when {
            !item.included -> "Odznaczono — nie trafi do dziennika"
            hasValidQuantity -> "Dopasowano i podano ilość ✓"
            isPortionBased -> "Dopasowano — podaj liczbę porcji"
            else -> "Dopasowano — podaj ilość (g)"
        }
        MultiPhotoMatchStatus.AMBIGUOUS -> "Wybierz wariant (${item.candidates.size})"
        MultiPhotoMatchStatus.EXCLUDED -> "Wykluczone w profilu"
        MultiPhotoMatchStatus.UNKNOWN -> "Do ręcznej poprawy"
    }

    BioCard(tone = cardTone, modifier = Modifier.testTag("multi_photo_item_${item.id}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Checkbox(
                checked = item.included,
                onCheckedChange = onToggleInclude,
                modifier = Modifier.testTag("multi_photo_check_${item.id}")
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.selectedProduct?.displayName
                        ?: item.editedPhrase.ifBlank { "Nowa pozycja" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BioTokens.Text
                )
                Text(
                    text = statusBadge,
                    fontSize = 12.sp,
                    color = if (hasValidQuantity) BioTokens.Accent else BioTokens.Warn
                )
            }
            BioChip("Usuń", onRemove, tone = BioTone.NEUTRAL)
        }

        item.selectedProduct?.let { p ->
            // D2: dla produktów porcjowych wartości są NA PORCJĘ, a dla zwykłych — NA 100 G
            val previewSuffix = if (p.portionBased) {
                val portions = item.parsedPortions()
                val kcalForPortions = portions?.let { Math.round(p.nutrients.kcal * it).toInt() }
                if (portions != null && kcalForPortions != null) {
                    " → dla ${PolishNumbers.trimmed(portions)} porcji: $kcalForPortions kcal"
                } else ""
            } else {
                val grams = item.parsedGrams()
                val kcalForGrams = grams?.let { Math.round(p.nutrients.kcal * it / 100.0).toInt() }
                if (grams != null && kcalForGrams != null) {
                    " → dla ${PolishNumbers.trimmed(grams)} g: $kcalForGrams kcal"
                } else ""
            }
            Text(
                text = "${ProductCardModel.value(p)} • ${ProductCardModel.subtitle(p)}$previewSuffix",
                fontSize = 12.sp,
                color = BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 4.dp)
            )
            DataQuality.effectiveQualityNote(p)?.let { qn ->
                Text(
                    text = "⚠ $qn",
                    fontSize = 12.sp,
                    color = BioTokens.Warn,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        item.note?.let { n ->
            Text(
                text = n,
                fontSize = 12.sp,
                color = if (item.status == MultiPhotoMatchStatus.MATCHED) BioTokens.TextSecondary else BioTokens.Warn,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (item.candidates.isNotEmpty()) {
            val candHeading = if (item.status == MultiPhotoMatchStatus.MATCHED && item.candidates.size > 1) {
                "Inny wariant w bazie (stuknij, aby zmienić):"
            } else {
                "Kandydaci z bazy (stuknij, aby wybrać):"
            }
            Text(
                text = candHeading,
                fontSize = 12.sp,
                color = BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 6.dp)
            )
            BioChipRow(Modifier.padding(top = 4.dp)) {
                item.candidates.forEach { cand ->
                    val selected = item.selectedProduct?.let { sel ->
                        (sel.id > 0L && sel.id == cand.id) ||
                            (sel.name == cand.name && sel.brand == cand.brand && sel.barcode == cand.barcode && sel.nutrients.kcal == cand.nutrients.kcal)
                    } == true
                    val hasQualityWarn = DataQuality.effectiveQualityNote(cand) != null
                    val warnMark = if (hasQualityWarn) " ⚠" else ""
                    BioChip(
                        text = "${cand.displayName} (${ProductCardModel.fmt(cand.nutrients.kcal)} kcal)$warnMark",
                        onClick = { onPickCandidate(cand) },
                        tone = when {
                            selected -> BioTone.OK
                            hasQualityWarn -> BioTone.WARN
                            else -> BioTone.NEUTRAL
                        }
                    )
                }
            }
        }

        // Drobne 1, 2, 6: pełna szerokość wieloliniowego pola nazwy z przyciskiem „×” oraz zwięzła etykieta gramów bez łamania słów
        val phraseLabel = if (item.detected.rawName.isBlank()) "Nazwa produktu" else "Nazwa ze zdjęcia"
        OutlinedTextField(
            value = item.editedPhrase,
            onValueChange = onPhraseChange,
            label = { Text(phraseLabel) },
            singleLine = false,
            maxLines = 3,
            trailingIcon = if (item.editedPhrase.isNotEmpty()) ({
                IconButton(onClick = { onPhraseChange("") }) {
                    Icon(Icons.Default.Clear, contentDescription = "Wyczyść nazwę")
                }
            }) else null,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("multi_photo_phrase_${item.id}")
        )
        val amountLabel = if (isPortionBased) "Porcje" else "Gramy"
        val amountPlaceholder = if (isPortionBased) (item.selectedProduct?.portionLabel ?: "np. 1") else "wymagane"
        OutlinedTextField(
            value = item.gramsText,
            onValueChange = onGramsChange,
            label = { Text(amountLabel) },
            placeholder = { Text(amountPlaceholder) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("multi_photo_grams_${item.id}")
        )

        // D1 & D2: podpowiedzi ilości (waga z opakowania jako świadomy chip do kliknięcia, porcja ze ScannerRules albo przyciski -/+ dla porcji)
        val packageGrams = item.detected.suggestedGrams?.takeIf { !isPortionBased && it in 1.0..5000.0 }
        val portionChip = item.selectedProduct?.takeIf { !it.portionBased }?.let { ScannerRules.portionChip(it) }
        if (isPortionBased || packageGrams != null || portionChip != null) {
            BioChipRow(Modifier.padding(top = 6.dp)) {
                if (isPortionBased) {
                    BioChip(
                        text = "−",
                        onClick = { onGramsChange(ScannerDiary.stepPortions(item.gramsText, up = false)) },
                        tone = BioTone.NEUTRAL,
                        modifier = Modifier.testTag("multi_photo_portions_minus_${item.id}")
                    )
                    BioChip(
                        text = "1 porcja",
                        onClick = { onGramsChange("1") },
                        tone = BioTone.NEUTRAL,
                        modifier = Modifier.testTag("multi_photo_portion_one_${item.id}")
                    )
                    BioChip(
                        text = "+",
                        onClick = { onGramsChange(ScannerDiary.stepPortions(item.gramsText, up = true)) },
                        tone = BioTone.NEUTRAL,
                        modifier = Modifier.testTag("multi_photo_portions_plus_${item.id}")
                    )
                } else {
                    packageGrams?.let { pkgG ->
                        val formatted = PolishNumbers.trimmed(pkgG)
                        BioChip(
                            text = "Opakowanie: $formatted g (odczyt AI — sprawdź)",
                            onClick = { onGramsChange(formatted) },
                            tone = if (item.gramsText.trim() == formatted) BioTone.OK else BioTone.WARN,
                            modifier = Modifier.testTag("multi_photo_pkg_chip_${item.id}")
                        )
                    }
                    portionChip?.let { c ->
                        val formatted = PolishNumbers.trimmed(c.grams)
                        if (packageGrams == null || PolishNumbers.trimmed(packageGrams) != formatted) {
                            BioChip(
                                text = c.label,
                                onClick = { onGramsChange(formatted) },
                                tone = if (item.gramsText.trim() == formatted) BioTone.OK else BioTone.NEUTRAL,
                                modifier = Modifier.testTag("multi_photo_portion_chip_${item.id}")
                            )
                        }
                    }
                }
            }
        }

        BioChipRow(Modifier.padding(top = 8.dp)) {
            // Drobne 3: zwykły przycisk akcji zamiast zielonego chipu z ✓ na kartach UNKNOWN
            if (item.status == MultiPhotoMatchStatus.UNKNOWN) {
                BioButton(
                    text = "Dopasuj po nazwie",
                    onClick = onRematch,
                    kind = BioButtonKind.OUTLINED,
                    height = BioTokens.MinTouch,
                    modifier = Modifier.testTag("multi_photo_rematch_${item.id}")
                )
            } else {
                BioChip(
                    text = "Dopasuj po nazwie",
                    onClick = onRematch,
                    tone = BioTone.NEUTRAL,
                    modifier = Modifier.testTag("multi_photo_rematch_${item.id}")
                )
            }
            if (hasSearchBar) {
                BioChip(
                    text = "Wybierz z katalogu",
                    onClick = onOpenSearch,
                    tone = BioTone.NEUTRAL,
                    modifier = Modifier.testTag("multi_photo_search_${item.id}")
                )
            }
            if (onUseInKitchen != null && item.selectedProduct != null && !isPortionBased) {
                BioChip(
                    text = "Użyj w Kuchni",
                    onClick = onUseInKitchen,
                    tone = BioTone.NEUTRAL
                )
            }
        }
    }
}
