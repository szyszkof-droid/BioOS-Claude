package com.bioos.ui.products

import androidx.compose.ui.focus.focusRequester

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.ConfigRepository
import com.bioos.data.products.LabelPhotoFile
import com.bioos.data.products.LabelPhotoReader
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductsViewModel
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductForm
import com.bioos.domain.products.ProductSource
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import java.io.File

private fun Context.findActivity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is ComponentActivity) return c; c = c.baseContext }
    return null
}

/** Ile produktów pokazuje zwinięta lista na ekranie głównym; reszta w „Pokaż wszystkie”. */
private const val PREVIEW_COUNT = 5

@Composable
internal fun SettingsBackupSection() {
    val context = LocalContext.current
    val vm = remember(context) {
        val app = context.applicationContext as com.bioos.BioOsApp
        val factory = ProductsViewModel.Factory(app.productRepository, backup = app.productsBackup)
        ViewModelProvider(checkNotNull(context.findActivity()), factory)["settings-products-backup", ProductsViewModel::class.java]
    }
    val ui by vm.state.collectAsState()
    val databaseBackup = remember(context) { ViewModelProvider(checkNotNull(context.findActivity()))[com.bioos.ui.newui.DatabaseBackupModel::class.java] }
    com.bioos.ui.newui.AutomaticBackupCard()
    com.bioos.ui.newui.DatabaseBackupCard(databaseBackup)
    val restore = remember(context) { ViewModelProvider(checkNotNull(context.findActivity()))[com.bioos.ui.newui.DatabaseRestoreModel::class.java] }
    com.bioos.ui.newui.DatabaseRestoreCard(restore)
    ProductBackupControls(vm, ui, inlinePrompt = true)
    val csv = remember(context) { ViewModelProvider(checkNotNull(context.findActivity()))[com.bioos.ui.newui.JournalCsvModel::class.java] }
    com.bioos.ui.newui.JournalCsvCard(csv)
}

/** Ekran „Produkty”: własne produkty, kod kreskowy + Open Food Facts (bufor offline), dodawanie z etykiety z potwierdzeniem liczb. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProductsScreen(
    repo: ProductRepository, configRepo: ConfigRepository,
    search: com.bioos.data.products.ProductSearchService? = null, starter: com.bioos.data.products.StarterImportService? = null,
    community: com.bioos.data.products.CommunityImportService? = null,
    micro: com.bioos.data.micro.MicroFillService? = null, backup: com.bioos.data.micro.ProductsBackupService? = null,
    dishService: com.bioos.data.dishes.DishService? = null,
    newUi: Boolean = com.bioos.ui.newui.defaultNewUi(),
    /** „Użyj w Kuchni” z planszy skanera (nowy układ): nazwa, id produktu i ilość w gramach (null = bez ilości) → nowa rozmowa Kuchni z produktem w szkicu. */
    onUseInKitchen: ((ProductData, Double?) -> Unit)? = null,
    /** „Dodaj do dziennika” ze skanera/wyszukiwania (2f3, nowy układ): zapis jedną drogą silnika dań; null = plansza bez tej akcji. */
    scannerDiary: com.bioos.ui.newui.ScannerDiaryPorts? = null,
    /** Pasek wyszukiwania produktu na planszy (wspólny pasek wyboru), budowany tam, gdzie jest katalog produktów. */
    scannerSearch: (@androidx.compose.runtime.Composable (onPicked: (ProductData) -> Unit, onClose: () -> Unit) -> Unit)? = null,
    /** Pasek wyszukiwania ze wstępnie wpisaną frazą (np. „Wybierz z katalogu” w „Wiele z foto”). */
    scannerSearchWithQuery: (@androidx.compose.runtime.Composable (initialQuery: String, onPicked: (ProductData) -> Unit, onClose: () -> Unit) -> Unit)? = null,
    /** Rozszerzony pasek wyszukiwania z przyciskiem „+” do wyboru wielu produktów naraz i przejścia do okna wpisywania ilości. */
    scannerMultiSearch: (@androidx.compose.runtime.Composable (
        selected: List<ProductData>,
        onPickedSingle: (ProductData) -> Unit,
        onToggleSelect: (ProductData) -> Unit,
        onProceedBatch: () -> Unit,
        onClose: () -> Unit
    ) -> Unit)? = null,
    /** Powrót do Dziennika po zamknięciu lub cofnięciu wyszukiwarki/skanera otwartych z Dziennika (np. „Dodaj do śniadania/obiadu”). */
    onReturnToDiary: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val vm = remember(activity) {
        ViewModelProvider(checkNotNull(activity) { "Produkty wymagają ComponentActivity" }, ProductsViewModel.Factory(repo, search, starter, community, micro, backup))[ProductsViewModel::class.java]
    }
    val ui by vm.state.collectAsState()
    RestoreNewProductDraft(vm)
    val ed = ui.editor
    // sesja „Dodaj ze zdjęć”: z ekranu Produkty albo z czatu Kuchni (LabelPhotosRequests)
    var photos by remember { mutableStateOf<LabelStart?>(null) }
    val photoRequest by LabelPhotosRequests.request.collectAsState()
    LaunchedEffect(photoRequest) { photoRequest?.let { photos = it; LabelPhotosRequests.request.value = null } }
    var toDelete by remember { mutableStateOf<ProductData?>(null) }
    // „Zjadłem 1 saszetkę”: produkt liczony w porcjach → wpis w dzienniku (liczba porcji × wartości na porcję)
    var logTarget by remember { mutableStateOf<ProductData?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    /** Pełna lista produktów jako osobny ekran: ekran główny nie ma zagnieżdżonego przewijania, a lista na nim jest zwinięta do kilku pozycji. */
    var showAll by remember { mutableStateOf(false) }

    // plansza „Dieta: skaner etykiet” (nowy układ, 2f1): otwierana po kliknięciu skanu; kamera tylko po zgodzie (jedna bramka), odmowa = ta sama plansza z komunikatem i wpisaniem EAN ręcznie
    var scannerOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var scannerCamera by remember { mutableStateOf(false) }
    var scannerNote by remember { mutableStateOf<String?>(null) }
    var scannerSearchStart by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var searchMeal by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<com.bioos.domain.dishes.MealType?>(null) }
    var returnToDiaryOnClose by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val closeScanner: () -> Unit = {
        val backToDiary = returnToDiaryOnClose
        scannerOpen = false
        returnToDiaryOnClose = false
        if (backToDiary) onReturnToDiary?.invoke()
    }
    androidx.compose.runtime.DisposableEffect(newUi && scannerOpen) { ScannerChrome.open.value = newUi && scannerOpen; onDispose { ScannerChrome.open.value = false } }
    BackHandler(enabled = ed != null || ui.scanning || showAll || scannerOpen) { if (ed != null) vm.closeEditor() else if (scannerOpen) closeScanner() else if (ui.scanning) vm.stopScan() else showAll = false }
    val cameraGate = rememberPermissionGate(Perms.camera(), "Bez zgody na aparat nie zeskanuję kodu — możesz go wpisać ręcznie.") { msg ->
        if (newUi) { scannerCamera = false; scannerNote = msg; scannerOpen = true } else vm.showMessage(msg)
    }
    /** Skan po kliknięciu: stary układ = pełnoekranowy skaner jak dotąd, nowy = plansza skanera (ta sama bramka zgody na aparat). */
    val startScan: () -> Unit = {
        searchMeal = null
        scannerSearchStart = false
        returnToDiaryOnClose = false
        if (newUi) cameraGate { scannerCamera = true; scannerNote = null; scannerOpen = true }
        else cameraGate { vm.startScan() }
    }
    // akcja z FAB-ów Diety: skan (ta sama bramka zgody co przycisk „Skanuj”) albo aktywne pole wyszukiwania
    val queryFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val productsAction by ProductsRequests.action.collectAsState()
    LaunchedEffect(productsAction) {
        when (val action = productsAction) {
            ProductsAction.Scan -> {
                searchMeal = null
                ProductsRequests.action.value = null
                startScan()
                returnToDiaryOnClose = true
            }
            is ProductsAction.Search -> {
                searchMeal = action.meal
                returnToDiaryOnClose = true
                // nowy układ: „Szukaj produktu” = ta sama plansza z polem wyszukiwania nad kartą wyniku (bez kamery, bez prośby o zgodę)
                if (newUi && (scannerSearch != null || scannerMultiSearch != null)) { scannerCamera = false; scannerNote = null; scannerSearchStart = true; scannerOpen = true; ProductsRequests.action.value = null }
                else { kotlinx.coroutines.delay(300); runCatching { queryFocus.requestFocus() }; ProductsRequests.action.value = null }
            }
            null -> Unit
        }
    }

    photos?.let { start ->
        LabelPhotosScreen(repo, configRepo, start) { msg -> photos = null; vm.dismissLabelOffer(); msg?.let(vm::showMessage) }
        return
    }

    if (newUi && scannerOpen) {
        val app = context.applicationContext as? com.bioos.BioOsApp
        val bridge = remember(configRepo) { AiBridge.create(configRepo) }
        com.bioos.ui.newui.NewScannerScreen(
            cameraAvailable = scannerCamera, cameraNote = scannerNote, onRequestCamera = { cameraGate { scannerCamera = true; scannerNote = null } },
            lookup = { repo.lookupBarcode(it) }, confirmProduct = { repo.confirmOff(it) }, loadProduct = { repo.get(it) },
            onUseInKitchen = { p, g -> scannerOpen = false; returnToDiaryOnClose = false; onUseInKitchen?.invoke(p, g) },
            labelTab = { code, saved, done ->
                LabelPhotosScreen(repo, configRepo, LabelStart(barcode = code), onSaved = saved, newLayout = true,
                    startWithCamera = scannerCamera && code.isBlank(), onDone = done)
            },
            onClose = closeScanner,
            diary = scannerDiary, searchBar = scannerSearch, multiSearchBar = scannerMultiSearch, startInSearch = scannerSearchStart,
            initialMeal = if (scannerSearchStart) searchMeal else null,
            onEdit = vm::edit, deleteProduct = repo::delete,
            adoptProduct = if (app == null) null else ({ p -> app.productCatalog.adopt(p) }),
            editor = if (ed == null) null else ({ ProductEditorScreen(vm, ed) { configRepo } }),
            multiPhotoTab = if (app == null) null else ({
                val cfg by configRepo.config.collectAsState()
                com.bioos.ui.newui.MultiProductPhotoView(
                    service = app.multiProductPhotoService,
                    detectFromBitmap = { bmp, hint ->
                        val activeCfg = configRepo.config.value
                        bridge.detectProductsInPhoto(
                            bitmap = bmp,
                            hintText = hint,
                            provider = activeCfg.aiProvider,
                            model = activeCfg.activeModelName(),
                            apiKey = configRepo.getApiKey(activeCfg.aiProvider),
                            backupGroqKey = configRepo.getApiKey(com.bioos.core.config.AiProvider.GROQ)
                        )
                    },
                    providerLabel = cfg.aiProvider.displayName,
                    diary = scannerDiary,
                    initialMeal = searchMeal ?: (productsAction as? ProductsAction.Search)?.meal,
                    searchBar = scannerSearch,
                    searchBarWithQuery = scannerSearchWithQuery,
                    onUseInKitchen = onUseInKitchen?.let { use -> { p, g -> scannerOpen = false; returnToDiaryOnClose = false; use(p, g) } }
                )
            })
        )
        return
    }

    if (ui.scanning) {
        BarcodeScanner(onCode = vm::onScanned, onClose = vm::stopScan)
        return
    }

    if (ed != null) {
        ProductEditorScreen(vm, ed) { configRepo }
        return
    }

    if (showAll && newUi) com.bioos.ui.newui.NewProductsAll(ui, vm, dishService != null, onBack = { showAll = false }, onToDelete = { toDelete = it }, onLogTarget = { logTarget = it })
    if (showAll && !newUi) {
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Wszystkie produkty (${ui.shown.size})", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAll = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wróć") }
                }
            }
            items(ui.shown, key = { it.id }) { p -> ProductCard(p, onEdit = { vm.edit(p) }, onDelete = { toDelete = p }, onConfirm = { vm.confirmOff(p) }, onLogPortions = if (p.portionBased && dishService != null) ({ logTarget = p }) else null) }
        }
    }

    toDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Usunąć produkt?") },
            text = { Text("„${p.displayName}” zniknie z Twojej bazy produktów. Wpisy w dzienniku żywienia zostają bez zmian.") },
            confirmButton = { TextButton(onClick = { vm.delete(p); toDelete = null }) { Text("Usuń") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Anuluj") } }
        )
    }

    logTarget?.let { p ->
        var count by remember(p.id) { mutableStateOf("1") }
        var submitted by remember(p) { mutableStateOf(false) }
        val missingWeight = p.pieceWeightG == null || p.pieceWeightG <= 0.0
        var meal by remember(p.id) { mutableStateOf(com.bioos.domain.dishes.MealType.SNACK) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { logTarget = null },
            title = { Text("Dodaj do dziennika") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${p.displayName}: 1 porcja = ${p.portionLabel ?: "porcja"}", style = MaterialTheme.typography.bodyMedium)
                    if (missingWeight) Text(
                        "Brak masy porcji. Podaj liczbę porcji albo uzupełnij wagę w karcie produktu, aby użyć gramów.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(count, { count = it }, label = { Text("Liczba porcji") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.bioos.domain.dishes.MealType.entries.forEach { m -> androidx.compose.material3.FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(m.label) }) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (submitted) return@TextButton
                    val n = count.trim().replace(',', '.').toDoubleOrNull()
                    val ds = dishService
                    if (n == null || ds == null) { vm.showMessage("Podaj liczbę porcji (np. 1)."); return@TextButton }
                    submitted = true
                    scope.launch {
                        vm.showMessage(when (val r = ds.logProductPortions(p.id, n, meal, expected = p)) {
                            is com.bioos.data.dishes.LogMealResult.Logged -> "Dodano do dziennika: ${r.entry.description} (${r.entry.kcal} kcal)."
                            is com.bioos.data.dishes.LogMealResult.Rejected -> r.message
                        })
                    }
                    logTarget = null
                }) { Text("Dodaj") }
            },
            dismissButton = { TextButton(onClick = { logTarget = null }) { Text("Anuluj") } }
        )
    }

    if (ui.askOnline) OnlineSearchConsentDialog(onYes = { vm.answerOnline(true) }, onNo = { vm.answerOnline(false) }, onDismiss = vm::dismissAskOnline)

    if (showAll) return

    if (newUi) com.bioos.ui.newui.NewProductsListView(
        ui = ui, vm = vm, community = community, canLogPortions = dishService != null, queryFocus = queryFocus,
        onScan = startScan, onPhotos = { photos = it }, onToDelete = { toDelete = it }, onLogTarget = { logTarget = it }, onShowAll = { showAll = true },
        onAddOwn = { vm.newProduct() }
    )
    else ProductsListView(
        ui = ui, vm = vm, community = community, canLogPortions = dishService != null, queryFocus = queryFocus,
        onScan = startScan, onPhotos = { photos = it }, onToDelete = { toDelete = it }, onLogTarget = { logTarget = it }, onShowAll = { showAll = true }
    )
}


/**
 * Widok listy ekranu „Produkty” (stary układ): bez własnego stanu i bez logiki — stan i zdarzenia przychodzą z [ProductsScreen] (wydzielone w 2d0, zachowanie bez zmian).
 * Nowy interfejs ma własny widok ([com.bioos.ui.newui.NewProductsListView]) nad tymi samymi danymi i akcjami.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ProductsListView(
    ui: com.bioos.data.products.ProductsUiState, vm: ProductsViewModel, community: com.bioos.data.products.CommunityImportService?, canLogPortions: Boolean,
    queryFocus: androidx.compose.ui.focus.FocusRequester, onScan: () -> Unit, onPhotos: (LabelStart) -> Unit, onToDelete: (ProductData) -> Unit,
    onLogTarget: (ProductData) -> Unit, onShowAll: () -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Produkty", style = MaterialTheme.typography.titleLarge) }
        item {
            Text(
                "Wartości na 100 g lub na porcję zgodnie z opisem produktu. Własne produkty działają offline. Kod kreskowy: najpierw szukam u Ciebie, potem w Open Food Facts " +
                    "(do serwisu idzie tylko sam kod). Wyniki z Open Food Facts to dane społeczności — sprawdź z opakowaniem.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        ui.message?.let { m ->
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = vm::dismissMessage) { Text("OK") }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.barcodeInput, onValueChange = vm::setBarcodeInput, label = { Text("Kod kreskowy (EAN)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                )
                Button(onClick = vm::lookupBarcode, enabled = ui.busy == null) { Text("Szukaj") }
                OutlinedButton(onClick = { onScan() }, enabled = ui.busy == null) { Text("Skanuj") }
            }
        }
        ui.busy?.let { b -> item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.padding(end = 8.dp)); Text(b) } } }
        ui.labelOffer?.let { code ->
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Nie ma tego produktu w bazach (kod $code).", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onPhotos(LabelStart(barcode = code)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zrób zdjęcia etykiety") }
                            OutlinedButton(onClick = { vm.dismissLabelOffer(); vm.newProduct(code) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wpisz ręcznie") }
                        }
                    }
                }
            }
        }
        item { OutlinedButton(onClick = { onPhotos(LabelStart()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj ze zdjęć") } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = ui.query, onValueChange = vm::setQuery, label = { Text("Szukaj po nazwie, marce, aliasie") },
                    singleLine = true, modifier = Modifier.weight(1f).focusRequester(queryFocus)
                )
                Button(onClick = { vm.newProduct() }) { Text("Dodaj") }
            }
        }
        if (ui.shown.isEmpty()) {
            item {
                Text(
                    if (ui.all.isEmpty()) "Nie masz jeszcze produktów. Dodaj pierwszy z etykiety albo zeskanuj kod kreskowy."
                    else "Nic nie pasuje do „${ui.query}”.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        items(ui.shown.take(PREVIEW_COUNT), key = { it.id }) { p ->
            ProductCard(p, onEdit = { vm.edit(p) }, onDelete = { onToDelete(p) }, onConfirm = { vm.confirmOff(p) }, onLogPortions = if (p.portionBased && canLogPortions) ({ onLogTarget(p) }) else null)
        }
        if (ui.shown.size > PREVIEW_COUNT) {
            item {
                OutlinedButton(onClick = { onShowAll() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Pokaż wszystkie (${ui.shown.size})") }
            }
        }

        // ---------- „Z bazy społeczności (PL)”: lokalna baza po imporcie (działa offline) ----------
        if (community != null && ui.query.trim().length >= 2) {
            item { Text("Z bazy społeczności (PL)", style = MaterialTheme.typography.titleMedium) }
            val n = community.count.value
            when {
                ui.communityHits.isNotEmpty() -> {
                    items(ui.communityHits, key = { "pl-${it.barcode}" }) { p -> CommunityProductCard(p, added = isAdded(ui.all, p), onAdd = { vm.addCommunity(p) }) }
                    item { Text("Dane: Open Food Facts (ODbL), wkład społeczności — mogą być błędne; po dodaniu produkt jest „do potwierdzenia”.", style = MaterialTheme.typography.labelSmall) }
                }
                n == null || n == 0 -> item { Text("Polska baza społeczności nie jest jeszcze zaimportowana — sekcja „Polska baza społeczności” poniżej.", style = MaterialTheme.typography.bodySmall) }
                else -> item { Text("Brak wyników w bazie PL ($n produktów) dla „${ui.query.trim()}”.", style = MaterialTheme.typography.bodyMedium) }
            }
        }

        // ---------- „Z internetu”: tylko przy włączonym przełączniku; do serwisu idzie wyłącznie wpisana nazwa ----------
        if (vm.onlineAvailable && ui.query.trim().length >= 2) {
            item { Text("Z internetu (Open Food Facts)", style = MaterialTheme.typography.titleMedium) }
            if (ui.onlineEnabled != true) {
                item { Text("Wyszukiwanie w internecie jest wyłączone. Włączysz je w Ustawieniach albo przyciskiem poniżej (zapytam o zgodę).", style = MaterialTheme.typography.bodySmall) }
            }
            if (ui.onlineBusy) item { Text("Szukam w internecie…", style = MaterialTheme.typography.bodyMedium) }
            item {
                OutlinedButton(onClick = vm::searchOnline, enabled = !ui.onlineBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(if (ui.onlineBusy) "Szukam w internecie…" else if (ui.onlineEnabled == true) "Szukaj w internecie: „${ui.query.trim()}”" else "Szukaj w internecie (zapytam o zgodę)")
                }
            }
            when (val o = ui.online) {
                null -> Unit
                is com.bioos.data.products.OnlineResult.Hits -> {
                    items(o.products, key = { "online-${it.barcode}" }) { p -> OnlineProductCard(p, added = isAdded(ui.all, p), onAdd = { vm.addOnline(p) }) }
                    item { Text(o.attribution + if (o.fromCache) " (z pamięci podręcznej)" else "", style = MaterialTheme.typography.labelSmall) }
                }
                is com.bioos.data.products.OnlineResult.NoHits -> item { Text("Brak wyników w internecie dla „${ui.query.trim()}”. Dodaj produkt z etykiety albo zeskanuj kod.", style = MaterialTheme.typography.bodyMedium) }
                is com.bioos.data.products.OnlineResult.RateLimited -> item { Text("Limit zapytań do Open Food Facts — spróbuj za ${o.retryAfterSec} s.", color = MaterialTheme.colorScheme.error) }
                is com.bioos.data.products.OnlineResult.Failed -> item { Text(o.message, color = MaterialTheme.colorScheme.error) }
                com.bioos.data.products.OnlineResult.Disabled, com.bioos.data.products.OnlineResult.NotAsked -> item { Text("Wyszukiwanie w internecie nie jest włączone.", style = MaterialTheme.typography.bodyMedium) }
            }
        }

        if (community != null) item { CommunitySection(community) }

        if (vm.microAvailable || vm.backupAvailable) item { MicroAndBackupSection(vm, ui) }

        if (vm.starterAvailable) {
            item {
                OutlinedButton(onClick = vm::importStarter, enabled = ui.busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Importuj bazę startową (USDA)")
                }
            }
            item {
                Text(
                    "Pobiera publiczny plik USDA FoodData Central (ok. 6 MB) i dodaje ~70 podstawowych produktów (jajko, mleko, mąka…) z polskimi nazwami. " +
                        "Liczby pochodzą z pliku USDA. Twoich produktów nie zmienia. Dane: USDA FoodData Central (domena publiczna).",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

/** Zgoda przy pierwszym użyciu: wysyłana jest tylko nazwa produktu, a odpowiedzią są dane społeczności Open Food Facts. */
@Composable
fun OnlineSearchConsentDialog(onYes: () -> Unit, onNo: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Szukać brakujących produktów w internecie?") },
        text = {
            Text(
                "Gdy produktu nie ma u Ciebie, mogę poszukać go w Open Food Facts (openfoodfacts.org). Do serwisu wysyłana jest tylko nazwa produktu " +
                    "(bez Twoich danych, bez kodów i bez dziennika). Wyniki to dane społeczności: trafiają do bazy jako „do potwierdzenia”, " +
                    "dopóki nie sprawdzisz ich z opakowaniem. Możesz to zmienić w Ustawieniach."
            )
        },
        confirmButton = { TextButton(onClick = onYes) { Text("Tak, szukaj") } },
        dismissButton = { TextButton(onClick = onNo) { Text("Nie, dziękuję") } }
    )
}

/** Produkt z bazy/internetu jest już na liście użytkownika (ten sam kod kreskowy) — przycisk pokazuje „Dodano”. */
internal fun isAdded(mine: List<ProductData>, p: ProductData): Boolean = !p.barcode.isNullOrBlank() && mine.any { it.barcode == p.barcode }

@Composable
private fun CommunityProductCard(p: ProductData, added: Boolean, onAdd: () -> Unit) {
    val n = p.nutrients
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.displayName, style = MaterialTheme.typography.titleSmall)
            Text("${fmt(n.kcal)} kcal • B ${fmt(n.proteinG)} • T ${fmt(n.fatG)} • W ${fmt(n.carbsG)}  (na 100 g)" + com.bioos.domain.products.DataQuality.suffix(p), style = MaterialTheme.typography.bodySmall)
            Button(onClick = onAdd, enabled = !added, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (added) "Dodano ✓ (do potwierdzenia — na górze listy)" else "Dodaj do moich produktów") }
        }
    }
}

@Composable
private fun OnlineProductCard(p: ProductData, added: Boolean, onAdd: () -> Unit) {
    val n = p.nutrients
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.displayName, style = MaterialTheme.typography.titleSmall)
                Text("${fmt(n.kcal)} kcal • B ${fmt(n.proteinG)} • T ${fmt(n.fatG)} • W ${fmt(n.carbsG)}  (na 100 g) • DO POTWIERDZENIA", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = onAdd, enabled = !added, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (added) "Dodano ✓" else "Dodaj") }
        }
    }
}

@Composable
private fun ProductCard(p: ProductData, onEdit: () -> Unit, onDelete: () -> Unit, onConfirm: () -> Unit, onLogPortions: (() -> Unit)? = null) {
    val n = p.nutrients
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(p.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                "${fmt(n.kcal)} kcal • B ${fmt(n.proteinG)} g • T ${fmt(n.fatG)} g • W ${fmt(n.carbsG)} g" +
                    (n.fiberG?.let { " • błonnik ${fmt(it)} g" } ?: "") + (if (p.portionBased) "  (na porcję: ${p.portionLabel ?: "porcja"})" else "  (na 100 g)") + (p.pieceWeightG?.let { " • sztuka ${fmt(it)} g" } ?: ""),
                style = MaterialTheme.typography.bodyMedium
            )
            val unconfirmed = !p.confirmed
            val microAi = com.bioos.domain.micro.MicroProfile.aiCount(p)
            Text(
                com.bioos.domain.micro.MicroProfile.summary(p) + if (com.bioos.domain.micro.MicroProfile.known(p) < com.bioos.domain.micro.Micro.ALL.size) " • w sumach dnia: niekompletne" else "",
                style = MaterialTheme.typography.labelSmall, color = if (microAi > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Źródło: ${ProductSource.label(p.source)}" + (p.barcode?.let { " • kod $it" } ?: "") + if (unconfirmed) " • DO POTWIERDZENIA" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (unconfirmed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            com.bioos.domain.products.UsdaSourceInfo.text(p)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            com.bioos.ui.common.ButtonRow {
                if (onLogPortions != null) Button(onClick = onLogPortions) { Text("Dodaj porcję") }
                OutlinedButton(onClick = onEdit) { Text("Edytuj") }
                if (unconfirmed) OutlinedButton(onClick = onConfirm) { Text("Sprawdzone") }
                TextButton(onClick = onDelete) { Text("Usuń") }
            }
        }
    }
}

private fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(v).replace('.', ',')

@Composable
internal fun ProductEditorScreen(vm: ProductsViewModel, ed: com.bioos.data.products.ProductEditor, configRepo: () -> ConfigRepository) {
    val context = LocalContext.current
    val f = ed.form
    val ui by vm.state.collectAsState()
    val photoFile = remember { File(context.cacheDir, "label_photo.jpg") }
    val bridge by remember { lazy { AiBridge.create(configRepo()) } }   // konfiguracja (klucze) dopiero przy odczycie zdjęcia, nie przy samym otwarciu edytora

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (!ok) return@rememberLauncherForActivityResult
        val bmp = LabelPhotoFile.decode(photoFile)
        runCatching { photoFile.delete() } // zdjęcie etykiety nie zostaje na telefonie
        if (bmp == null) { vm.photoFailed(); return@rememberLauncherForActivityResult }
        val repoCfg = configRepo()
        val cfg = repoCfg.config.value
        vm.readLabelPhoto(bmp, LabelPhotoReader { b ->
            bridge.readLabelFromPhoto(b, cfg.aiProvider, cfg.activeModelName(), repoCfg.getApiKey(cfg.aiProvider), repoCfg.getApiKey(com.bioos.core.config.AiProvider.GROQ))
        })
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fun change(block: (ProductForm) -> ProductForm) = vm.updateForm(block(f))
        Text(if (f.id == 0L) "Nowy produkt" else "Edycja produktu", style = MaterialTheme.typography.titleLarge)
        val nameErr = ed.errors.any { it.contains("nazwę", ignoreCase = true) }
        val portionLabelErr = ed.errors.any { it.contains("etykietę porcji", ignoreCase = true) }
        val kcalErr = ed.errors.any { it.contains("kalorie", ignoreCase = true) }
        val macroSumErr = ed.errors.any { it.contains("przekraczają 100 g", ignoreCase = true) }
        val proteinErr = macroSumErr || ed.errors.any { it.contains("białko", ignoreCase = true) }
        val fatErr = macroSumErr || ed.errors.any { it.contains("tłuszcz", ignoreCase = true) }
        val carbsErr = macroSumErr || ed.errors.any { it.contains("węglowodany", ignoreCase = true) }
        val fiberErr = ed.errors.any { it.contains("błonnik", ignoreCase = true) }
        val sodiumErr = ed.errors.any { it.contains("sód", ignoreCase = true) }
        val pieceErr = ed.errors.any { it.contains("waga sztuki", ignoreCase = true) }

        if (ed.pendingMismatchWarnings.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = vm::dismissMismatchWarning,
                title = { Text("Niespójne kalorie i makroskładniki") },
                text = {
                    Text(
                        ed.pendingMismatchWarnings.joinToString("\n\n") +
                            "\n\nSprawdź wartości z etykietą. Jeśli na opakowaniu podano właśnie takie liczby (np. przez błonnik, alkohol lub poliole), możesz zapisać produkt mimo ostrzeżenia."
                    )
                },
                confirmButton = {
                    Button(onClick = { vm.save(allowWarnings = true) }) { Text("Zapisz mimo to") }
                },
                dismissButton = {
                    TextButton(onClick = vm::dismissMismatchWarning) { Text("Wróć do edycji") }
                }
            )
        }

        OutlinedTextField(value = f.name, onValueChange = { v -> change { it.copy(name = v) } }, label = { Text("Nazwa") }, singleLine = true, isError = nameErr, modifier = Modifier.fillMaxWidth())
        if (ed.nameOnly) OutlinedButton(onClick = vm::saveName, enabled = f.name.trim().length >= 2, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Zapisz nazwę")
        }
        ed.preview?.let { pv ->
            Text("PODGLĄD: wartości poniżej to przeliczenie na 100 g z wagi porcji ${if (pv.portionWeightG == Math.floor(pv.portionWeightG)) pv.portionWeightG.toLong().toString() else pv.portionWeightG.toString()} g. Nic nie jest zapisane do kliknięcia „Zapisz produkt”.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            OutlinedButton(onClick = vm::cancelConversionPreview, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cofnij podgląd (wróć do wartości na porcję)") }
        }
        if (f.portionBased) Text("Produkt liczony w porcjach: wartości poniżej są NA PORCJĘ (${f.portionLabel.ifBlank { "porcja" }}), nie na 100 g.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Z etykiety (opcjonalnie)", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Wklej albo podyktuj klawiaturą (mikrofon na klawiaturze) tekst typu „kalorie 250, białko 12, tłuszcz 5, węglowodany 30”. " +
                        "Liczby odczyta kod, bez AI — wartości muszą być na 100 g.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(value = ed.labelText, onValueChange = vm::setLabelText, label = { Text("Tekst z etykiety") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::parseLabelText, enabled = ed.labelText.isNotBlank()) { Text("Odczytaj liczby") }
                    OutlinedButton(
                        onClick = {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
                            camera.launch(uri)
                        },
                        enabled = ui.busy == null
                    ) { Text("Zdjęcie etykiety") }
                }
                Text(
                    "Zdjęcie etykiety jest wysyłane do dostawcy AI wybranego w Ustawieniach (Twój klucz) i nie zostaje na telefonie. " +
                        "AI tylko przepisuje tabelę — liczby zawsze sprawdzasz sam.",
                    style = MaterialTheme.typography.bodySmall
                )
                ui.busy?.let { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.padding(end = 8.dp)); Text(it) } }
            }
        }

        OutlinedTextField(value = f.brand, onValueChange = { v -> change { it.copy(brand = v) } }, label = { Text("Marka (opcjonalnie)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = f.barcode, onValueChange = { v -> change { it.copy(barcode = v) } }, label = { Text("Kod kreskowy (opcjonalnie)") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = f.aliases, onValueChange = { v -> change { it.copy(aliases = v) } }, label = { Text("Aliasy (po przecinku, np. „jajko, jajo”)") },
            modifier = Modifier.fillMaxWidth()
        )
        if (f.portionBased) {
            // produkt liczony w porcjach: wartości NA PORCJĘ z etykietą porcji; waga porcji jest opcjonalna i służy tylko do przeliczenia na 100 g
            Text("Wartości na porcję", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = f.portionLabel, onValueChange = { v -> change { it.copy(portionLabel = v) } }, label = { Text("Porcja (np. „1 saszetka (8 tabletek)”)") },
                singleLine = true, isError = portionLabelErr, modifier = Modifier.fillMaxWidth()
            )
            NumberRow("Kalorie (kcal / porcję)", f.kcal, { v -> change { it.copy(kcal = v) } }, "Białko (g / porcję)", f.protein, { v -> change { it.copy(protein = v) } }, e1 = kcalErr, e2 = proteinErr)
            NumberRow("Tłuszcz (g / porcję)", f.fat, { v -> change { it.copy(fat = v) } }, "Węglowodany (g / porcję)", f.carbs, { v -> change { it.copy(carbs = v) } }, e1 = fatErr, e2 = carbsErr)
            NumberRow("Błonnik (g / porcję, opc.)", f.fiber, { v -> change { it.copy(fiber = v) } }, "Sód (mg / porcję, opc.)", f.sodiumMg, { v -> change { it.copy(sodiumMg = v) } }, e1 = fiberErr, e2 = sodiumErr)
            Text("Puste białko, tłuszcz lub węglowodany = 0 (etykieta ich nie podaje). Wartości mikro z etykiety zostają przy produkcie bez zmian.", style = MaterialTheme.typography.bodySmall)
            if (f.id != 0L) {
                OutlinedTextField(
                    value = f.portionWeight, onValueChange = { v -> change { it.copy(portionWeight = v) } }, label = { Text("Waga porcji (g) — tylko do przeliczenia na 100 g") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(onClick = vm::convertToPer100, enabled = f.portionWeight.isNotBlank() && ed.preview == null) { Text("Przelicz na 100 g (podgląd)") }
                Text("Bez wagi porcji przeliczenia nie ma — produkt zostaje liczony w porcjach.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Text("Wartości na 100 g", style = MaterialTheme.typography.titleSmall)
            NumberRow("Kalorie (kcal)", f.kcal, { v -> change { it.copy(kcal = v) } }, "Białko (g)", f.protein, { v -> change { it.copy(protein = v) } }, e1 = kcalErr, e2 = proteinErr)
            NumberRow("Tłuszcz (g)", f.fat, { v -> change { it.copy(fat = v) } }, "Węglowodany (g)", f.carbs, { v -> change { it.copy(carbs = v) } }, e1 = fatErr, e2 = carbsErr)
            NumberRow("Błonnik (g, opc.)", f.fiber, { v -> change { it.copy(fiber = v) } }, "Sód (mg, opc.)", f.sodiumMg, { v -> change { it.copy(sodiumMg = v) } }, e1 = fiberErr, e2 = sodiumErr)
            OutlinedTextField(
                value = f.pieceWeight, onValueChange = { v -> change { it.copy(pieceWeight = v) } }, label = { Text("Waga jednej sztuki (g, opc. — np. jajko 55)") },
                singleLine = true, isError = pieceErr, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
            )
        }
        Text("Źródło: ${ProductSource.label(f.source)}", style = MaterialTheme.typography.bodySmall)

        ed.warnings.forEach { Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
        ed.errors.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

        if (ed.nameOnly) {
            Text(
                "Zmiana samej nazwy zachowuje status szacunku AI (bez oznaczania liczb jako sprawdzonych z opakowaniem). Aby potwierdzić makroskładniki, zaznacz pole poniżej.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = ed.confirmed, onCheckedChange = vm::setConfirmed)
            Text(if (f.portionBased) "Wartości na porcję sprawdzone z opakowaniem" else "Liczby sprawdzone z opakowaniem (wartości na 100 g)", modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (ed.nameOnly && !ed.confirmed) vm.saveName() else vm.save() },
                enabled = ed.confirmed || (ed.nameOnly && f.name.trim().length >= 2)
            ) {
                Text(if (ed.nameOnly && !ed.confirmed) "Zapisz nazwę (pozostaw jako szacunek)" else "Zapisz produkt")
            }
            OutlinedButton(onClick = vm::closeEditor) { Text("Anuluj") }
        }
        if (!ed.confirmed && !ed.nameOnly) Text(if (f.portionBased) "Zapis wymaga potwierdzenia, że wartości na porcję zgadzają się z opakowaniem (nie na 100 g)." else "Zapis jest zablokowany, dopóki nie potwierdzisz liczb.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NumberRow(l1: String, v1: String, c1: (String) -> Unit, l2: String, v2: String, c2: (String) -> Unit, e1: Boolean = false, e2: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(value = v1, onValueChange = c1, label = { Text(l1) }, singleLine = true, isError = e1, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        OutlinedTextField(value = v2, onValueChange = c2, label = { Text(l2) }, singleLine = true, isError = e2, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
    }
}
