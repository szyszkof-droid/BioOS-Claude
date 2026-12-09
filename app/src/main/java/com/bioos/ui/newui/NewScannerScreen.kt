package com.bioos.ui.newui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.data.products.LookupResult
import com.bioos.data.products.ScanView
import com.bioos.data.products.ScanLogResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.DiaryDecision
import com.bioos.domain.products.DiaryForm
import com.bioos.domain.products.ScannerDiary
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult
import com.bioos.domain.products.KitchenUse
import com.bioos.domain.products.ProductCardModel
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ScannerRules
import com.bioos.ui.products.BarcodeScanner
import kotlinx.coroutines.launch

/**
 * Plansza „Dieta: skaner etykiet” (2f1; tylko z flagą „Nowy interfejs”; wchodzi się z FAB-ów „Skan kodu” w Diecie i z „Skanuj” w Produktach — poza rozmową w Kuchni). Zakładki: **Kod kreskowy** | **Etykieta**
 * (2f2 dopracuje układ Etykiety; na razie [labelTab] pokazuje dotychczasowy ekran zdjęć). Zgoda na aparat jest proszona RAZ, po kliknięciu skanu, przez bramkę w hoście; tu: [cameraAvailable] = false → komunikat
 * [cameraNote] z drogą ręczną (wpisanie EAN) i przycisk „Zezwól na aparat” ([onRequestCamera], prosi dopiero po kliknięciu).
 * Droga zapisu bez zmian: wynik z [lookup] (= `ProductRepository.lookupBarcode`) zapisuje znaleziony produkt w „Moich produktach” jako „do potwierdzenia”; plansza niczego nie zapisuje w dzienniku.
 * „Użyj w Kuchni” ([onUseInKitchen]) = nowa rozmowa z produktem w szkicu (pole ilości w Kuchni, gdy nie podano).
 */
@Composable
fun NewScannerScreen(
    cameraAvailable: Boolean, cameraNote: String?, onRequestCamera: () -> Unit,
    lookup: suspend (String) -> LookupResult, confirmProduct: suspend (Long) -> Boolean, loadProduct: suspend (Long) -> ProductData?,
    onUseInKitchen: (ProductData, Double?) -> Unit, labelTab: @Composable (code: String, onSaved: (Long) -> Unit, done: (String?) -> Unit) -> Unit, onClose: () -> Unit,
    camera: @Composable (onCode: (String) -> Unit) -> Unit = { onCode -> BarcodeScanner(onCode = onCode, onClose = {}, window = true) },
    /** „Dodaj do dziennika” (2f3); null = bez tej akcji (tylko „Użyj w Kuchni”). */
    diary: ScannerDiaryPorts? = null,
    /** Pole wyszukiwania produktu nad kartą wyniku (wspólny pasek wyboru); null = bez wyszukiwania. */
    searchBar: (@Composable (onPicked: (ProductData) -> Unit, onClose: () -> Unit) -> Unit)? = null,
    startInSearch: Boolean = false, initialMeal: MealType? = null,
    onEdit: ((ProductData) -> Unit)? = null, deleteProduct: (suspend (Long) -> Unit)? = null,
    editor: (@Composable () -> Unit)? = null,
    /** Zakładka „Wiele z foto” (Etap 3: rozpoznawanie wielu produktów z jednego zdjęcia przez Gemini / AI Vision + StrictIngredientMatcher). */
    multiPhotoTab: (@Composable () -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var ean by rememberSaveable { mutableStateOf("") }
    var view by remember { mutableStateOf<ScanView?>(null) }
    var busy by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf<String?>(null) }
    var amount by remember { mutableStateOf("") }
    var labelCode by rememberSaveable { mutableStateOf("") }
    var scanning by remember(cameraAvailable) { mutableStateOf(cameraAvailable && !startInSearch) }
    var searching by rememberSaveable { mutableStateOf(startInSearch) }
    var added by remember { mutableStateOf<AddedInfo?>(null) }
    val addedState = added
    LaunchedEffect(addedState?.logId) { if (addedState?.undoable == true) { kotlinx.coroutines.delay(com.bioos.modules.nutrition.DiaryUndo.WINDOW_MS); added = added?.copy(undoable = false) } }

    fun search(raw: String) {
        if (busy) return
        scope.launch {
            busy = true; banner = null
            val code = raw.trim()
            val v = ScanView.from(lookup(code), code)
            view = v; amount = ""; busy = false; scanning = false
            if (v is ScanView.Unknown) { labelCode = v.code; tab = 1 }      // nieznany kod → zakładka „Etykieta” z przeniesionym kodem
        }
    }

    var fromSearch by rememberSaveable { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var deleting by remember { mutableStateOf<ProductData?>(null) }
    val searchState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun backToResults() {
        searching = true
        fromSearch = false
        scanning = false
        view = null
        amount = ""
        banner = null
    }
    if (editor != null) {
        editor()
        return
    }
    LaunchedEffect(editingId) {
        editingId?.let { id ->
            val current = view as? ScanView.Found
            if (current?.product?.id == id) loadProduct(id)?.let { view = current.copy(product = it) }
            editingId = null
        }
    }
    androidx.activity.compose.BackHandler(enabled = fromSearch && view is ScanView.Found && deleting == null) { backToResults() }
    deleting?.let { p ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null }, title = { Text("Usunąć produkt?") },
            text = { Text("Usunąć „${p.displayName}” z Moich produktów?") },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { Text("Anuluj") } },
            confirmButton = { androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                if (!busy && deleteProduct != null) scope.launch {
                    busy = true
                    try { deleteProduct(p.id); backToResults() }
                    catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; banner = "Nie udało się usunąć produktu." }
                    finally { busy = false; deleting = null }
                }
            }) { Text("Usuń") } }
        )
    }

    Column(Modifier.fillMaxSize().imePadding().testTag("new_scanner")) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val heading = if (tab == 0 && (searching || fromSearch) && initialMeal != null) {
                "Dodaj produkt · ${initialMeal.label.replaceFirstChar { it.uppercase() }}"
            } else "Skaner etykiet"
            Text(heading, Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text)
            if (tab == 0 && searching && multiPhotoTab != null) {
                BioChip("Wiele z foto", { searching = false; fromSearch = false; scanning = false; tab = 2 }, tone = BioTone.OK, modifier = Modifier.testTag("scanner_open_multi_photo"))
            }
            BioChip("Zamknij", onClose, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scanner_close"))
        }
        if (tab == 0 && searching && searchBar != null) {
            Box(Modifier.fillMaxWidth().weight(1f).testTag("scanner_search_bar")) {
                searchState.SaveableStateProvider("name") {
                    searchBar({ p ->
                        searching = false; fromSearch = true; scanning = false; amount = ""
                        view = ScanView.Found(p, ScanView.Kind.LOCAL, "Wybrano z wyszukiwania.")
                    }, { if (initialMeal != null) onClose() else searching = false })
                }
            }
            return@Column
        }
        val tabLabels = if (multiPhotoTab != null) listOf("Kod kreskowy", "Etykieta", "Wiele z foto") else listOf("Kod kreskowy", "Etykieta")
        if (!fromSearch) BioSegmentedTabs(tabLabels, tab, { tab = it }, Modifier.padding(top = 8.dp))
        if (tab == 1) Box(Modifier.weight(1f).fillMaxWidth().testTag("scanner_label_tab")) {
            labelTab(labelCode, { id ->
                // produkt zapisany z etykiety: jest w „Moich produktach”; pokazujemy go na karcie wyniku (dziennik tylko przyciskiem „Dodaj do dziennika”)
                scope.launch { loadProduct(id)?.let { p -> view = ScanView.Found(p, ScanView.Kind.LOCAL, "Zapisano produkt z etykiety w Moich produktach. Do dziennika dodasz go przyciskiem poniżej."); amount = "" } }
            }) { msg -> banner = msg; tab = 0; scanning = false; searching = false }
        } else if (tab == 2 && multiPhotoTab != null) Box(Modifier.weight(1f).fillMaxWidth().testTag("scanner_multi_photo_tab")) {
            multiPhotoTab()
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                when {
                    fromSearch -> Unit
                    !cameraAvailable && startInSearch -> Unit          // tryb wyszukiwania: bez karty „Aparat jest niedostępny” i prośby o zgodę
                    cameraAvailable && scanning -> Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(16.dp)).testTag("scanner_camera")) { camera { code -> ean = code; search(code) } }
                    !cameraAvailable -> BioCard(tone = BioTone.WARN, modifier = Modifier.testTag("scanner_no_camera")) {
                        Text(cameraNote ?: "Aparat jest niedostępny — wpisz kod ręcznie.", fontSize = 13.sp, color = BioTokens.Text)
                        BioChipRow(Modifier.padding(top = 8.dp)) { BioChip("Zezwól na aparat", onRequestCamera, tone = BioTone.OK, modifier = Modifier.testTag("scanner_allow_camera")) }
                    }
                    else -> BioChipRow { BioChip("Skanuj ponownie", { scanning = true; view = null; banner = null }, tone = BioTone.OK, modifier = Modifier.testTag("scanner_rescan")) }
                }
            }
            added?.let { a -> item { AddedBar(a, onUndo = { scope.launch { val ok = diary?.undo?.invoke(a.logId) == true; added = AddedInfo(a.logId, if (ok) "Cofnięto: ${a.label}" else "Nie udało się cofnąć — wpisu już nie ma.", null, false, a.label) } }) } }
            if (searchBar != null) item {
                BioChipRow {
                    BioChip(if (fromSearch) "Wróć do wyboru produktu" else "Szukaj po nazwie", ::backToResults, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scanner_search_open"))
                }
            }
            if (!fromSearch) item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = ean, onValueChange = { ean = it }, label = { Text("Kod kreskowy (EAN)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("scanner_ean")
                    )
                    BioButton(if (busy) "Szukam…" else "Szukaj kodu", { search(ean) }, enabled = !busy && ean.isNotBlank(), kind = BioButtonKind.OUTLINED, modifier = Modifier.testTag("scanner_search"))
                }
            }
            banner?.let { b -> item { BioCard(tone = BioTone.OK) { Text(b, fontSize = 13.sp, color = BioTokens.Text, modifier = Modifier.testTag("scanner_banner")) } } }
            when (val v = view) {
                is ScanView.Found -> item {
                    if (fromSearch) BioChipRow {
                        onEdit?.let { edit -> BioChip("Edytuj produkt", { editingId = v.product.id; edit(v.product) }, tone = BioTone.NEUTRAL) }
                        if (deleteProduct != null) BioChip("Usuń produkt", { deleting = v.product }, tone = BioTone.DANGER)
                    }
                    ScanResultCard(
                        p = v.product, note = v.note, amount = amount, onAmount = { amount = it },
                        onConfirm = { scope.launch { if (confirmProduct(v.product.id)) loadProduct(v.product.id)?.let { view = v.copy(product = it) } } },
                        onUse = { g -> onUseInKitchen(v.product, g) },
                        diary = diary,
                        initialMeal = initialMeal,
                        onAdded = { info -> added = info; view = null; amount = ""; scanning = cameraAvailable && !searching }
                    )
                }
                is ScanView.Failed -> item { BioCard(tone = BioTone.DANGER) { Text(v.message + " Możesz też wpisać kod ręcznie albo dodać produkt z zakładki „Etykieta”.", fontSize = 13.sp, color = BioTokens.Text, modifier = Modifier.testTag("scanner_failed")) } }
                is ScanView.Unknown -> item { BioCard(tone = BioTone.WARN) { Text(v.note, fontSize = 13.sp, color = BioTokens.Text, modifier = Modifier.testTag("scanner_unknown")) } }
                null -> Unit
            }
        }
    }
}

/** Porty „Dodaj do dziennika” (2f3): podgląd z silnika dań, zapis (jedna droga: [ScannerLogger]), cofnięcie (okno [com.bioos.modules.nutrition.DiaryUndo.WINDOW_MS]). */
class ScannerDiaryPorts(
    val preview: suspend (productId: Long, grams: Double) -> com.bioos.data.dishes.DishService.ProductPreview?,
    val add: suspend (ProductData, DiaryDecision.Ready, MealType) -> ScanLogResult,
    val undo: suspend (logId: Long) -> Boolean
)

/** Ostatnio dodany wpis: [undoable] = okno „Cofnij” jeszcze otwarte; [today] = neutralne „Dziś razem: N kcal”. */
data class AddedInfo(val logId: Long, val text: String, val today: Int?, val undoable: Boolean, val label: String = text)

/** Pasek po dodaniu — wygląd jak „Cofnij” w Diecie (karta: tekst + przycisk „Cofnij”). */
@Composable
fun AddedBar(a: AddedInfo, onUndo: () -> Unit) {
    BioCard(tone = BioTone.OK, modifier = Modifier.testTag("scan_added")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(a.text, fontSize = 14.sp, color = BioTokens.Text, modifier = Modifier.testTag("scan_added_text"))
                a.today?.let { Text("Dziś razem: ${groupDigits(it)} kcal", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.testTag("scan_added_today")) }
            }
            if (a.undoable) BioChip("Cofnij", onUndo, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scan_undo"))
        }
    }
}

/**
 * Karta wyniku: kcal/B/T/W na 100 g, znaczniki („OFF !”), ostrzeżenie o odchyleniu (decyzja 108), „Potwierdzone z opakowaniem”, ilość z jednostkami,
 * „Dodaj do dziennika” (2f3: typ posiłku bez domyślnego, podgląd z silnika dań) i „Użyj w Kuchni” jako druga opcja.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ScanResultCard(
    p: ProductData, note: String, amount: String, onAmount: (String) -> Unit, onConfirm: () -> Unit, onUse: (Double?) -> Unit,
    diary: ScannerDiaryPorts? = null, initialMeal: MealType? = null, onAdded: (AddedInfo) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val deviation = ScannerRules.deviationNote(p)
    val energyWarning = if (p.source == com.bioos.domain.products.ProductSource.LABEL ||
        p.source == com.bioos.domain.products.ProductSource.LABEL_PHOTO) with(p.nutrients) {
        com.bioos.domain.products.LabelChecks.energyWarning(kcal, proteinG, fatG, carbsG)
    } else null
    val use = ScannerRules.kitchenUse(p, amount)
    val chip = ScannerRules.portionChip(p)
    val result = ScannerRules.amount(p, amount)
    var meal by rememberSaveable(p.id, initialMeal) { mutableStateOf(initialMeal) }
    var portionMode by remember(p.id) { mutableStateOf(true) }
    var portionsText by remember(p.id) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember(p.id) { mutableStateOf<String?>(null) }
    val form = DiaryForm(p, amount, meal, portionMode, portionsText)
    val decision = ScannerDiary.decide(form)
    val previewGrams = ScannerDiary.previewGrams(form)
    var preview by remember { mutableStateOf<com.bioos.data.dishes.DishService.ProductPreview?>(null) }
    LaunchedEffect(p.id, p.confirmed, previewGrams) {
        preview = null
        if (diary != null && previewGrams != null) { kotlinx.coroutines.delay(150); preview = runCatching { diary.preview(p.id, previewGrams) }.getOrNull() }
    }
    // klawiatura otwarta przy polu „Ilość”: przewiń tak, żeby pole i przeliczenie („200 ml = 206,3 g”) były nad klawiaturą (jak w edycji wpisu)
    val amountReq = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val labelReq = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(amount, portionsText) { if (amount.isNotBlank() || portionsText.isNotBlank()) { kotlinx.coroutines.delay(250); runCatching { labelReq.bringIntoView() } } }
    ProductCard(
        title = p.displayName, value = ProductCardModel.value(p), subtitle = ProductCardModel.subtitle(p), tags = ScannerRules.tags(p).map { it.toProductTag() },
        note = ProductCardModel.microNote(p), tone = if (deviation != null || !p.confirmed) BioTone.WARN else BioTone.NEUTRAL, modifier = Modifier.testTag("scan_result")
    ) {
        Text(note, fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 6.dp).testTag("scan_note"))
        energyWarning?.let { Text("! $it", fontSize = 13.sp, color = BioTokens.Warn, modifier = Modifier.testTag("scan_energy_warning")) }
        if (deviation != null) Text("Uwaga ! — $deviation", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Warn, modifier = Modifier.padding(top = 4.dp).testTag("scan_deviation"))
        if (!p.confirmed) BioChipRow(Modifier.padding(top = 8.dp)) { BioChip("Potwierdzone z opakowaniem", onConfirm, tone = BioTone.WARN, modifier = Modifier.testTag("scan_confirm")) }

        val portionField = diary != null && p.portionBased && portionMode
        if (portionField) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BioChip("−", { portionsText = ScannerDiary.stepPortions(portionsText, up = false) }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scan_portions_minus"))
                OutlinedTextField(
                    value = portionsText, onValueChange = { portionsText = it }, label = { Text("Liczba porcji${p.portionLabel?.let { " ($it)" }.orEmpty()}") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f).testTag("scan_portions")
                )
                BioChip("+", { portionsText = ScannerDiary.stepPortions(portionsText, up = true) }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scan_portions_plus"))
            }
            if (ScannerDiary.canSwitchToGrams(p)) BioChipRow(Modifier.padding(top = 4.dp)) { BioChip("Podaj w gramach", { portionMode = false }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scan_to_grams")) }
        } else {
            OutlinedTextField(
                value = amount, onValueChange = onAmount, label = { Text("Ilość") }, placeholder = { Text(AmountInput.PLACEHOLDER) }, singleLine = true,
                enabled = !p.portionBased || diary != null,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("scan_amount").bringIntoViewRequester(amountReq)
                    .onFocusChanged { if (it.isFocused) scope.launch { kotlinx.coroutines.delay(350); runCatching { amountReq.bringIntoView() } } }
            )
            if (diary != null && p.portionBased) BioChipRow(Modifier.padding(top = 4.dp)) { BioChip("Podaj w porcjach", { portionMode = true }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scan_to_portions")) }
            chip?.let { c -> BioChipRow(Modifier.padding(top = 4.dp)) { BioChip(c.label, { onAmount(com.bioos.domain.format.PolishNumbers.trimmed(c.grams)) }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("scan_portion_chip")) } }
            when (result) {
                is AmountResult.Ok -> Text(result.label, fontSize = 12.sp, color = if (result.assumed) BioTokens.Warn else BioTokens.TextSecondary, modifier = Modifier.testTag("scan_amount_label").bringIntoViewRequester(labelReq))
                is AmountResult.Bad -> Text(result.message, fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.testTag("scan_amount_error"))
                null -> if (use !is KitchenUse.PortionProduct && diary == null) Text("Bez ilości: pole ilości pojawi się w szkicu w Kuchni.", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.testTag("scan_amount_hint"))
            }
        }

        if (diary != null) {
            Text("Posiłek", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 8.dp))
            BioChipRow(Modifier.testTag("scan_meal_chips")) {
                MealType.entries.forEach { t -> BioChip(t.label.replaceFirstChar { it.uppercase() }, { meal = t }, tone = if (t == meal) BioTone.OK else BioTone.NEUTRAL) }
            }
            preview?.let { pv ->
                val m = pv.macros
                fun n(v: Double) = com.bioos.domain.format.PolishNumbers.trimmed(Math.round(v * 10.0) / 10.0)
                Text("Wpis: ${Math.round(m.kcal)} kcal · B ${n(m.proteinG)} g · T ${n(m.fatG)} g · W ${n(m.carbsG)} g" + if (pv.unconfirmed) " !" else "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (pv.unconfirmed) BioTokens.Warn else BioTokens.Text, modifier = Modifier.padding(top = 6.dp).testTag("scan_preview"))
                if (pv.unconfirmed) Text("! — produkt „do potwierdzenia”: liczby orientacyjne, dopóki nie sprawdzisz ich z opakowaniem.", fontSize = 11.sp, color = BioTokens.Warn)
            }
            (decision as? DiaryDecision.Blocked)?.detail?.let { Text(it, fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.padding(top = 4.dp).testTag("scan_block_detail")) }
            error?.let { Text(it, fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.padding(top = 4.dp).testTag("scan_error")) }
            BioButton(
                if (saving) "Dodaję…" else (decision as? DiaryDecision.Blocked)?.label ?: "Dodaj do dziennika",
                {
                    val ready = decision as? DiaryDecision.Ready; val m = meal
                    if (ready != null && m != null && !saving) scope.launch {
                        saving = true; error = null
                        when (val r = diary.add(p, ready, m)) {
                            is ScanLogResult.Added -> onAdded(AddedInfo(r.logId, "Dodano do dziennika: ${r.description} (${r.kcal} kcal)" + if (r.estimate) " !" else "", r.todayKcal, true, r.description))
                            is ScanLogResult.Rejected -> error = r.message
                        }
                        saving = false
                    }
                },
                Modifier.fillMaxWidth().padding(top = 10.dp).testTag("scan_add_diary"), enabled = decision is DiaryDecision.Ready && !saving, height = BioTokens.PrimaryActionHeight
            )
        }
        if (use is KitchenUse.PortionProduct) Text("Produkt liczony w porcjach — nie trafia do szkicu dania w Kuchni.", fontSize = 12.sp, color = BioTokens.Warn, modifier = Modifier.padding(top = 6.dp).testTag("scan_portion_product"))
        BioButton(
            "Użyj w Kuchni", { (use as? KitchenUse.Ready)?.let { onUse(it.grams) } }, Modifier.fillMaxWidth().padding(top = 10.dp).testTag("scan_use"),
            enabled = use is KitchenUse.Ready, kind = if (diary != null) BioButtonKind.OUTLINED else BioButtonKind.PRIMARY, height = BioTokens.ActionHeight
        )
        Text(
            if (diary != null) "Wpis trafia do dzisiejszego dziennika po „Dodaj do dziennika”; godzinę i typ posiłku zmienisz później w edycji wpisu. „Użyj w Kuchni” niczego nie zapisuje w dzienniku."
            else "Produkt jest już w Moich produktach. Do dziennika nic nie trafia ze skanera — zapis dopiero z przeglądu w Kuchni.",
            fontSize = 11.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 6.dp)
        )
    }
}
