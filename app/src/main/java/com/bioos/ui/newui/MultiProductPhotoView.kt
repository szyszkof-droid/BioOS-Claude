package com.bioos.ui.newui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.bioos.data.products.MultiProductPhotoService
import com.bioos.data.products.ScanLogResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.DiaryDecision
import com.bioos.domain.products.MultiPhotoDraftItem
import com.bioos.domain.products.MultiPhotoMatchStatus
import com.bioos.domain.products.MultiProductPhotoParser
import com.bioos.domain.products.ProductCardModel
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.launch
import java.io.File

/**
 * Widok „Wiele z foto” (Etap 3): użytkownik robi jedno zdjęcie wielu produktów (np. zakupy na blacie, składniki posiłku)
 * lub wybiera je z galerii.
 * 1. Model Vision (Gemini / dostawca z Ustawień) odczytuje widoczne nazwy lub części nazw, marki i gramatury z opakowań.
 * 2. [MultiProductPhotoService] dopasowuje każdy odczytany produkt przez [com.bioos.data.dishes.StrictIngredientMatcher] do zweryfikowanej bazy.
 * 3. Pozycje rozpoznane jednoznacznie są od razu zaznaczone i gotowe do dodania jednym kliknięciem.
 * 4. Pozycje częściowo czytelne lub nierozpoznane w 100% użytkownik może na miejscu poprawić ręcznie i kliknąć „Dopasuj” albo wskazać z wyszukiwarki.
 */
@Composable
fun MultiProductPhotoView(
    service: MultiProductPhotoService,
    detectFromBitmap: suspend (Bitmap, String) -> Result<List<DetectedPhotoItem>>,
    diary: ScannerDiaryPorts? = null,
    initialMeal: MealType? = null,
    searchBar: (@Composable (onPicked: (ProductData) -> Unit, onClose: () -> Unit) -> Unit)? = null,
    onUseInKitchen: ((ProductData, Double?) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photoFile = remember { File(context.cacheDir, "multi_products_photo.jpg") }

    var hintText by rememberSaveable { mutableStateOf("") }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var summaryBanner by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<MultiPhotoDraftItem>>(emptyList()) }
    var nextManualId by remember { mutableIntStateOf(100) }
    var meal by rememberSaveable(initialMeal) { mutableStateOf(initialMeal) }
    var pickingForItemId by remember { mutableStateOf<Int?>(null) }
    var savingAll by remember { mutableStateOf(false) }

    fun processBitmap(bmp: Bitmap) {
        scope.launch {
            busyMessage = "Odczytuję produkty ze zdjęcia (AI Vision) i dopasowuję do bazy…"
            errorMessage = null
            summaryBanner = null
            val detectedRes = detectFromBitmap(bmp, hintText)
            detectedRes.fold(
                onSuccess = { detected ->
                    val resolved = service.resolveDetectedItems(detected)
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
    }

    val hdCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (!ok) return@rememberLauncherForActivityResult
        val bmp = runCatching { BitmapFactory.decodeFile(photoFile.absolutePath) }.getOrNull()
        runCatching { photoFile.delete() }
        if (bmp != null) processBitmap(bmp) else errorMessage = "Nie udało się wczytać zdjęcia z aparatu."
    }

    val fallbackCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) processBitmap(bmp)
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val bmp = runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
        if (bmp != null) processBitmap(bmp) else errorMessage = "Nie udało się otworzyć wybranego obrazu."
    }

    val activePickerItemId = pickingForItemId
    if (activePickerItemId != null && searchBar != null) {
        Box(Modifier.fillMaxSize().testTag("multi_photo_picker")) {
            searchBar(
                { picked ->
                    val target = items.firstOrNull { it.id == activePickerItemId }
                    pickingForItemId = null
                    if (target != null) {
                        scope.launch {
                            val updated = service.selectCandidate(target, picked)
                            items = items.map { if (it.id == target.id) updated else it }
                        }
                    }
                },
                { pickingForItemId = null }
            )
        }
        return
    }

    val readyList = remember(items) { MultiProductPhotoParser.readyToSave(items) }
    val unresolvedCount = remember(items) { items.count { it.included && !it.isReadyToAdd } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("multi_photo_view"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            BioCard(tone = BioTone.NEUTRAL) {
                Text(
                    "Zdjęcie wielu produktów (Gemini / AI Vision)",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = BioTokens.Text
                )
                Text(
                    "Zrób jedno zdjęcie kilku produktów na blacie. AI odczyta widoczne nazwy lub ich fragmenty, a aplikacja dopasuje je do bazy produktów. Pozycje niepełne poprawisz ręcznie jednym ruchem przed dodaniem.",
                    fontSize = 12.sp,
                    color = BioTokens.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                OutlinedTextField(
                    value = hintText,
                    onValueChange = { hintText = it },
                    label = { Text("Wskazówka do zdjęcia (opcjonalnie, np. zakupy na śniadanie)") },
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
                            val manualDetected = DetectedPhotoItem(rawName = "", partialRead = true)
                            items = items + MultiPhotoDraftItem(
                                id = newId,
                                detected = manualDetected,
                                editedPhrase = "",
                                gramsText = "100",
                                status = MultiPhotoMatchStatus.UNKNOWN,
                                note = "Wpisz nazwę lub fragment nazwy i kliknij „Dopasuj”."
                            )
                        },
                        tone = BioTone.NEUTRAL,
                        modifier = Modifier.testTag("multi_photo_add_manual")
                    )
                    if (items.isNotEmpty()) {
                        BioChip(
                            text = "Wyczyść listę",
                            onClick = { items = emptyList(); summaryBanner = null; errorMessage = null },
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
                BioCard(tone = if (unresolvedCount == 0 && readyList.isNotEmpty()) BioTone.OK else BioTone.WARN) {
                    Text(
                        "Rozpoznano: ${items.size} poz. • gotowe do dodania: ${readyList.size}" +
                            if (unresolvedCount > 0) " • do ręcznej poprawy/wyboru: $unresolvedCount" else "",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = BioTokens.Text,
                        modifier = Modifier.testTag("multi_photo_summary")
                    )
                    if (diary != null) {
                        Text(
                            "Wybierz posiłek dla dodawanych produktów:",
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
                        val canSaveAll = readyList.isNotEmpty() && meal != null && !savingAll
                        val buttonLabel = when {
                            savingAll -> "Dodaję produkty…"
                            readyList.isEmpty() -> "Najpierw dopasuj co najmniej 1 produkt"
                            meal == null -> "Wybierz posiłek powyżej (gotowe: ${readyList.size})"
                            else -> "Dodaj wszystkie dopasowane (${readyList.size}) do dziennika"
                        }
                        BioButton(
                            text = buttonLabel,
                            onClick = {
                                val chosenMeal = meal ?: return@BioButton
                                if (readyList.isEmpty() || savingAll) return@BioButton
                                scope.launch {
                                    savingAll = true
                                    errorMessage = null
                                    var addedCount = 0
                                    var totalKcal = 0
                                    var lastTodayKcal: Int? = null
                                    val addedNames = ArrayList<String>()
                                    val rejectedMessages = ArrayList<String>()

                                    for ((product, grams) in readyList) {
                                        val decision = if (product.portionBased) {
                                            val portionW = product.pieceWeightG?.takeIf { it > 0.0 } ?: 100.0
                                            DiaryDecision.Ready(grams = null, portions = (grams / portionW).coerceIn(0.5, 20.0))
                                        } else {
                                            DiaryDecision.Ready(grams = grams, portions = null)
                                        }
                                        when (val r = diary.add(product, decision, chosenMeal)) {
                                            is ScanLogResult.Added -> {
                                                addedCount++
                                                totalKcal += r.kcal
                                                lastTodayKcal = r.todayKcal
                                                addedNames += r.description
                                            }
                                            is ScanLogResult.Rejected -> {
                                                rejectedMessages += "${product.displayName}: ${r.message}"
                                            }
                                        }
                                    }

                                    if (addedCount > 0) {
                                        val todaySuffix = lastTodayKcal?.let { " • Dziś razem: ${groupDigits(it)} kcal" }.orEmpty()
                                        summaryBanner = "Dodano do dziennika ($addedCount poz., +$totalKcal kcal): ${addedNames.joinToString(", ")}$todaySuffix"
                                        // Odznacz dodane już pozycje, zostawiając ewentualne nierozpoznane do poprawy
                                        val addedIds = items.filter { it.isReadyToAdd }.map { it.id }.toSet()
                                        items = items.map { if (it.id in addedIds) it.copy(included = false) else it }
                                    }
                                    if (rejectedMessages.isNotEmpty()) {
                                        errorMessage = rejectedMessages.joinToString("\n")
                                    }
                                    savingAll = false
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
                    hasSearchBar = searchBar != null,
                    onToggleInclude = { checked ->
                        items = items.map { if (it.id == item.id) it.copy(included = checked) else it }
                    },
                    onPhraseChange = { newText ->
                        items = items.map { if (it.id == item.id) it.copy(editedPhrase = newText) else it }
                    },
                    onGramsChange = { newGrams ->
                        items = items.map { if (it.id == item.id) it.copy(gramsText = newGrams) else it }
                    },
                    onRematch = {
                        scope.launch {
                            val updated = service.rematchItem(item, item.editedPhrase)
                            items = items.map { if (it.id == item.id) updated else it }
                        }
                    },
                    onPickCandidate = { cand ->
                        scope.launch {
                            val updated = service.selectCandidate(item, cand)
                            items = items.map { if (it.id == item.id) updated else it }
                        }
                    },
                    onOpenSearch = { pickingForItemId = item.id },
                    onRemove = { items = items.filterNot { it.id == item.id } },
                    onUseInKitchen = onUseInKitchen?.let { use ->
                        {
                            val p = item.selectedProduct
                            if (p != null) use(p, item.parsedGrams())
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun MultiPhotoItemCard(
    item: MultiPhotoDraftItem,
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
    val cardTone = when {
        !item.included -> BioTone.NEUTRAL
        item.isReadyToAdd -> BioTone.OK
        item.status == MultiPhotoMatchStatus.EXCLUDED -> BioTone.DANGER
        else -> BioTone.WARN
    }
    val statusBadge = when (item.status) {
        MultiPhotoMatchStatus.MATCHED -> "Dopasowano ✓"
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
                    color = if (item.isReadyToAdd) BioTokens.Accent else BioTokens.Warn
                )
            }
            BioChip("Usuń", onRemove, tone = BioTone.NEUTRAL)
        }

        item.selectedProduct?.let { p ->
            val grams = item.parsedGrams()
            val kcalForGrams = grams?.let { Math.round(p.nutrients.kcal * it / 100.0).toInt() }
            Text(
                text = "${ProductCardModel.value(p)} • ${ProductCardModel.subtitle(p)}" +
                    (kcalForGrams?.let { " → dla ${PolishNumbers.trimmed(grams)} g: $it kcal" } ?: ""),
                fontSize = 12.sp,
                color = BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 4.dp)
            )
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
            Text(
                text = "Kandydaci z bazy (stuknij, aby wybrać):",
                fontSize = 12.sp,
                color = BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 6.dp)
            )
            BioChipRow(Modifier.padding(top = 4.dp)) {
                item.candidates.forEach { cand ->
                    val selected = item.selectedProduct?.name == cand.name && item.selectedProduct.brand == cand.brand
                    BioChip(
                        text = "${cand.displayName} (${ProductCardModel.fmt(cand.nutrients.kcal)} kcal)",
                        onClick = { onPickCandidate(cand) },
                        tone = if (selected) BioTone.OK else BioTone.NEUTRAL
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = item.editedPhrase,
                onValueChange = onPhraseChange,
                label = { Text("Nazwa ze zdjęcia (popraw ręcznie)") },
                singleLine = true,
                modifier = Modifier.weight(1.6f).testTag("multi_photo_phrase_${item.id}")
            )
            OutlinedTextField(
                value = item.gramsText,
                onValueChange = onGramsChange,
                label = { Text("Gramy") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(0.75f).testTag("multi_photo_grams_${item.id}")
            )
        }

        BioChipRow(Modifier.padding(top = 8.dp)) {
            BioChip(
                text = "Dopasuj po nazwie",
                onClick = onRematch,
                tone = if (item.status == MultiPhotoMatchStatus.UNKNOWN) BioTone.OK else BioTone.NEUTRAL,
                modifier = Modifier.testTag("multi_photo_rematch_${item.id}")
            )
            if (hasSearchBar) {
                BioChip(
                    text = "Wybierz z katalogu",
                    onClick = onOpenSearch,
                    tone = BioTone.NEUTRAL,
                    modifier = Modifier.testTag("multi_photo_search_${item.id}")
                )
            }
            if (onUseInKitchen != null && item.selectedProduct != null) {
                BioChip(
                    text = "Użyj w Kuchni",
                    onClick = onUseInKitchen,
                    tone = BioTone.NEUTRAL
                )
            }
        }
    }
}
