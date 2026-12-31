@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos

import kotlinx.coroutines.flow.first
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiBridge
import com.bioos.core.ai.AiPayloadBuilder
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.SensorStatus
import com.bioos.core.config.AiProvider
import com.bioos.ui.ai.AiDataDisclosure
import com.bioos.ui.ai.ModelListEditor
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.ModuleDeps
import com.bioos.core.module.ModuleRegistry
import com.bioos.data.db.BioDao
import com.bioos.data.body.BodyRepository
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.nutrition.DailyTargets
import androidx.compose.runtime.saveable.rememberSaveable
import com.bioos.data.profile.SaveProfileAction
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.ValidationError
import com.bioos.ui.profile.OnboardingScreen
import com.bioos.ui.profile.ProfileDraftSaver
import com.bioos.ui.profile.ProfileSaveMessage
import com.bioos.ui.profile.ProfileSettingsSection
import com.bioos.ui.profile.collectProfile
import com.bioos.sensors.H9Control
import com.bioos.domain.cardio.effectiveMaxHr
import com.bioos.ui.newui.SettingsPage
import com.bioos.ui.nav.AppRoute
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptShare(intent, application as BioOsApp)
        acceptRoute(intent, application as BioOsApp)
    }

    /** Trasa z powiadomienia (np. `today:checkin` z przypomnienia porannego): działa przy `onNewIntent` (aplikacja w tle) i w `onCreate` (aplikacja zabita); dodatek jest zużywany raz. */
    private fun acceptRoute(intent: android.content.Intent?, app: BioOsApp) {
        com.bioos.reminder.RouteIntent.consume(intent)?.let { app.pendingRoute.value = it }
    }

    /** „Udostępnij” (ACTION_SEND text/plain): zapamiętujemy tekst/adres; ekran „Moje przepisy → Wklej link” go odbiera. Nic nie jest pobierane automatycznie. */
    private fun acceptShare(intent: android.content.Intent?, app: BioOsApp) {
        if (intent?.action != android.content.Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return
        intent.getStringExtra(android.content.Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { app.sharedRecipeText.value = it.take(4000) }
        intent.action = null
    }

    override fun onResume() {
        super.onResume()
        com.bioos.reminder.WorkoutReminder.reconcile(this)
        (application as? BioOsApp)?.flushStepCounter()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as BioOsApp
        acceptShare(intent, app)
        acceptRoute(intent, app)
        (application as BioOsApp).prewarmMorphology()
        setContent {
            com.bioos.ui.newui.BioThemeSwitch(app.newUi) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                    val blocked by app.resetNeedsRecovery.collectAsState()
                    if (blocked) ResetRecoveryScreen { app.retryReset() } else BioOsRootApp(app)
                }
            }
        }
    }
}

@Composable
internal fun ResetRecoveryScreen(retry: suspend () -> Boolean) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Reset historii wymaga dokończenia", style = MaterialTheme.typography.titleLarge)
        Text("Do tego czasu edycja jest wstrzymana. Sprawdź wolne miejsce. Ponowienie kończy bieżącą operację bez ponownego usuwania historii.")
        if (failed) Text("Nie udało się potwierdzić ustawień. Możesz spróbować ponownie.")
        Button(enabled = !busy, onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    try { failed = !retry() } finally { busy = false }
                }
            }
        }) { Text("Dokończ reset") }
    }
}

/** Bramka profilu: onboarding tylko gdy profil nie istnieje; reszta aplikacji dopiero po jego zapisaniu. */
@Composable
fun BioOsRootApp(app: BioOsApp) {
    com.bioos.ui.newui.RestoreOutcome(app)
    val profileState by app.profileRepository.state.collectAsState()
    when (profileState) {
        ProfileState.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        ProfileState.Missing -> OnboardingScreen(app.profileRepository, app.configRepository)
        is ProfileState.Ready -> {
            val p = (profileState as ProfileState.Ready).profile
            // profile sprzed pola płci: wymuszamy wybór i zastrzeżenie, zanim aplikacja ruszy dalej
            if (p.needsCompletion) com.bioos.ui.profile.CompleteProfileScreen(p, app.profileRepository) else BioOsMainApp(app)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BioOsMainApp(app: BioOsApp) {
    val context = LocalContext.current
    val strengthState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // nawigacja między modułami (np. ze skrótu na ekranie Dziś): moduł zgłasza id, a zakładkę przełącza LaunchedEffect poniżej
    val navTarget = remember { mutableStateOf<String?>(null) }
    val modules = remember {
        ModuleRegistry.createModules().onEach {
            it.bind(
                ModuleDeps(
                    bus = app.eventBus, dao = app.database.bioDao(), configRepo = app.configRepository,
                    profileRepo = app.profileRepository, calorieTargets = app.calorieTargets,
                    trainingService = app.trainingService, bodyRepository = app.bodyRepository, checkIn = app.checkInService,
                    readiness = app.readinessRepository, morningHrv = app.morningHrv, navigateTo = { id -> navTarget.value = id }
                )
            )
        }
    }
    val hr by app.eventBus.heartRate.collectAsState()
    val steps by app.eventBus.steps.collectAsState()
    // trasy zamiast indeksów zakładek: jedno miejsce mapowania (`ui/nav/AppRoute.kt`); stary pasek mapuje trasę na indeks modułu, nowy — na jedną z 5 zakładek
    val gpsActive = remember(app) { { app.eventBus.gps.value.active } }
    val nav = rememberSaveable(saver = com.bioos.ui.nav.RouteState.saver(gpsActive)) {
        com.bioos.ui.nav.RouteState(gpsActive = gpsActive)
    }
    androidx.activity.compose.BackHandler(enabled = nav.current != AppRoute.TODAY) { nav.back() }
    val newUi = com.bioos.ui.newui.rememberNewUi(app.newUi)
    var goalDraft by rememberSaveable(nav.current) { mutableStateOf<com.bioos.data.goals.Macrocycle?>(null) }
    val goalWizardOpen = newUi && nav.current == AppRoute.GOALS && goalDraft != null
    // udostępniony link/tekst z innej aplikacji: przechodzimy do Produkty → Moje przepisy → Wklej link
    val shared by app.sharedRecipeText.collectAsState()
    LaunchedEffect(shared) { if (shared != null) nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS) }
    // trasa z powiadomienia (np. przypomnienie poranne → today:checkin): zużywana raz, po wejściu do głównej aplikacji (profil wczytany)
    val pendingRoute by app.pendingRoute.collectAsState()
    LaunchedEffect(pendingRoute) { pendingRoute?.let { navTarget.value = it; app.pendingRoute.value = null } }
    LaunchedEffect(navTarget.value) {
        val id = navTarget.value ?: return@LaunchedEffect
        val route = com.bioos.ui.nav.Routes.fromId(id)
        when {
            id == com.bioos.ui.nav.Routes.KITCHEN_NEW -> {
                // FAB „Dodaj głosem”: nowa rozmowa otwarta od razu, z panelem trybu kuchennego i przyciskiem „Start” (start sesji i zgoda na mikrofon po stronie użytkownika)
                com.bioos.data.kitchen.KitchenEntry.openNew(app.kitchenRepository, app.kitchenOpenRequest)
                nav.go(com.bioos.ui.nav.AppRoute.KITCHEN)
            }
            route != null && !id.startsWith("products:") -> nav.go(route)
            id.startsWith("products:edit:") -> {
                var host: android.content.Context? = context
                while (host is android.content.ContextWrapper && host !is androidx.activity.ComponentActivity) host = host.baseContext
                (host as? androidx.activity.ComponentActivity)?.let { act ->
                    androidx.lifecycle.ViewModelProvider(act, com.bioos.data.products.ProductsViewModel.Factory(app.productRepository, app.productSearch, app.starterImport, app.communityImport, app.microFill, app.productsBackup))[com.bioos.data.products.ProductsViewModel::class.java]
                        .editById(id.removePrefix("products:edit:").toLongOrNull() ?: 0L)
                }
                nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS)
            }
            id == "products:scan" || id == "products:search" || id.startsWith("products:search:") -> {
                // FAB-y Diety: Produkty z uruchomionym skanerem albo z aktywnym polem wyszukiwania (akcję wykonuje ProductsScreen; droga zapisu i logika skanera bez zmian)
                com.bioos.ui.products.ProductsRequests.action.value = if (id == "products:scan") com.bioos.ui.products.ProductsAction.Scan
                    else com.bioos.ui.products.ProductsAction.Search(com.bioos.domain.dishes.MealType.fromId(id.substringAfter("products:search:", "")))
                nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS)
            }
            id.startsWith("products:photos:") -> {
                // szybka akcja z czatu Kuchni przy nieznanym produkcie: sesja zdjęć etykiety z wpisaną nazwą
                com.bioos.ui.products.LabelPhotosRequests.request.value = com.bioos.ui.products.LabelStart(name = id.removePrefix("products:photos:"))
                nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS)
            }
            id.startsWith("products:newname:") -> {
                // ekran Produkty od razu w formularzu nowego produktu z wpisaną nazwą (z karty „Brakujące produkty”)
                var host: android.content.Context? = context
                while (host is android.content.ContextWrapper && host !is androidx.activity.ComponentActivity) host = host.baseContext
                (host as? androidx.activity.ComponentActivity)?.let { act ->
                    androidx.lifecycle.ViewModelProvider(act, com.bioos.data.products.ProductsViewModel.Factory(app.productRepository, app.productSearch, app.starterImport, app.communityImport))[com.bioos.data.products.ProductsViewModel::class.java]
                        .newProductNamed(id.removePrefix("products:newname:"))
                }
                nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS)
            }
            id.startsWith("products:new:") -> {
                // ekran Produkty od razu w formularzu nowego produktu z kodem kreskowym (ten sam ViewModel co na ekranie Produkty)
                var host: android.content.Context? = context
                while (host is android.content.ContextWrapper && host !is androidx.activity.ComponentActivity) host = host.baseContext
                (host as? androidx.activity.ComponentActivity)?.let { act ->
                    androidx.lifecycle.ViewModelProvider(act, com.bioos.data.products.ProductsViewModel.Factory(app.productRepository, app.productSearch, app.starterImport, app.communityImport))[com.bioos.data.products.ProductsViewModel::class.java]
                        .newProduct(id.removePrefix("products:new:"))
                }
                nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS)
            }
            else -> com.bioos.core.log.BioLog.e("Nie ma modułu o id „$id” (nawigacja)")
        }
        navTarget.value = null
    }

    // Przy starcie prosimy WYŁĄCZNIE o zgodę na kroki (licznik w pasku i cel kcal). Pozostałe zgody są proszone w kontekście:
    // Bluetooth — przy łączeniu z H9, lokalizacja — przy starcie GPS, mikrofon — przy włączeniu notatek głosowych/nasłuchu,
    // powiadomienia — przy włączaniu przypomnień (Check-in).
    val stepsPermission = remember { Perms.activity().toTypedArray() }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (!app.startStepCounter()) android.widget.Toast.makeText(context, "Bez zgody na aktywność fizyczną nie policzę kroków.", android.widget.Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(Unit) {
        if (stepsPermission.isNotEmpty() && !Perms.granted(context, stepsPermission.toList())) permissionLauncher.launch(stepsPermission)
    }

    val bleGate = rememberPermissionGate(Perms.ble(), "Bez zgody na Bluetooth nie połączę się z paskiem H9.") {
        android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
    }

    val toggleH9: () -> Unit = {
        if (hr.status == SensorStatus.DISCONNECTED || hr.status == SensorStatus.ERROR) {
            bleGate {
                if (H9Control.start(context)) android.widget.Toast.makeText(context, "Łączenie z H9. Pas nie ma pamięci — trzymaj telefon przy sobie.", android.widget.Toast.LENGTH_LONG).show()
            }
        } else {
            H9Control.stop(context)
            android.widget.Toast.makeText(context, "Rozłączono pas H9.", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val btIcon = when (hr.status) {
        SensorStatus.LIVE -> Icons.Default.BluetoothConnected
        SensorStatus.SCANNING, SensorStatus.CONNECTING, SensorStatus.CONNECTED_NO_DATA -> Icons.AutoMirrored.Filled.BluetoothSearching
        else -> Icons.Default.BluetoothDisabled
    }

    val btTint = when (hr.status) {
        SensorStatus.LIVE -> Color(0xFF4ADE80)
        SensorStatus.SCANNING, SensorStatus.CONNECTING, SensorStatus.CONNECTED_NO_DATA -> Color(0xFFFACC15)
        else -> Color(0xFF9CA3AF)
    }

    Scaffold(
        topBar = top@{
            if (goalWizardOpen) return@top
            // nowy interfejs: górny pasek (H9, kroki, Ustawienia) tylko na Dziś; Produkty i Trener AI są podekranami zakładek Dieta i Postępy
            if (newUi && (com.bioos.ui.nav.Routes.tabOf(nav.current) == com.bioos.ui.nav.NewTab.PROGRESS || nav.current in listOf(com.bioos.ui.nav.AppRoute.TODAY, com.bioos.ui.nav.AppRoute.MORNING, com.bioos.ui.nav.AppRoute.HRV, com.bioos.ui.nav.AppRoute.NUTRITION, AppRoute.SUPPLEMENTS, com.bioos.ui.nav.AppRoute.STRENGTH))) {
                com.bioos.ui.newui.TodayAppBar(onProfile = { nav.go(com.bioos.ui.nav.AppRoute.SETTINGS) },
                    title = when (nav.current) {
                        com.bioos.ui.nav.AppRoute.MORNING -> "Poranek"
                        com.bioos.ui.nav.AppRoute.HRV -> "Pomiar HRV"
                        com.bioos.ui.nav.AppRoute.NUTRITION, AppRoute.SUPPLEMENTS -> "Dieta"
                        com.bioos.ui.nav.AppRoute.STRENGTH -> "Trening"
                        AppRoute.GOALS, AppRoute.TRAINING_HISTORY, com.bioos.ui.nav.AppRoute.BODY, com.bioos.ui.nav.AppRoute.CHECKIN, com.bioos.ui.nav.AppRoute.COACH -> "Postępy"
                        else -> "Dziś"
                    },
                    modifier = Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets))
            } else if (!newUi || (nav.current != AppRoute.SETTINGS && com.bioos.ui.nav.Routes.tabOf(nav.current) == com.bioos.ui.nav.NewTab.TODAY)) TopAppBar(
                title = {
                    val hrLabel = if (hr.isFresh()) "${hr.bpm} BPM" else hr.statusNote
                    Text("BioOS • H9: $hrLabel • ${if (steps.approximate) "~" else ""}${steps.stepsToday} kr.", style = MaterialTheme.typography.titleSmall)
                },
                actions = {
                    IconButton(onClick = toggleH9) { Icon(btIcon, contentDescription = com.bioos.domain.sensors.H9Description.of(hr.status == SensorStatus.DISCONNECTED || hr.status == SensorStatus.ERROR, if (hr.isFresh()) "${hr.bpm} BPM" else hr.statusNote), tint = btTint) }

                    if (!newUi) IconButton(onClick = { nav.go(com.bioos.ui.nav.AppRoute.PRODUCTS) }) { Icon(Icons.Default.Inventory2, contentDescription = "Produkty i dania: baza produktów, skaner, etykiety") }
                    if (!newUi) IconButton(onClick = { nav.go(com.bioos.ui.nav.AppRoute.COACH) }) { Icon(Icons.Default.Psychology, contentDescription = "Trener AI: rozmowa i analiza danych") }
                    IconButton(onClick = { nav.go(com.bioos.ui.nav.AppRoute.SETTINGS) }) { Icon(Icons.Default.Settings, contentDescription = "Ustawienia aplikacji") }
                }
            )
        },
        bottomBar = bottom@{
            val scannerBarOpen by com.bioos.ui.products.ScannerChrome.open.collectAsState()
            if (goalWizardOpen || (newUi && (WindowInsets.isImeVisible || scannerBarOpen))) return@bottom
            if (newUi) com.bioos.ui.newui.BioNavigationBar(if (nav.current == AppRoute.SETTINGS) null else com.bioos.ui.nav.Routes.tabOf(nav.current), onSelect = { nav.selectTab(it) }) else {
            val navItems = modules.map { mod ->
                com.bioos.ui.nav.NavItem(
                    mod.title,
                    when (mod.id) {
                        "today" -> Icons.Default.WbSunny
                        "strength" -> Icons.Default.FitnessCenter
                        "cardio_gps" -> Icons.AutoMirrored.Filled.DirectionsRun
                        "nutrition" -> Icons.Default.Restaurant
                        "kitchen" -> Icons.Default.Kitchen
                        "checkin" -> Icons.Default.Assessment
                        else -> Icons.Default.MonitorWeight
                    }
                )
            }
            // 7 zakładek: zwykły pasek, gdy zakładka ma ≥ 64 dp szerokości, inaczej pasek przewijany (pola dotykowe ≥ 48 dp)
            com.bioos.ui.nav.BioBottomBar(navItems, com.bioos.ui.nav.Routes.legacyIndex(nav.current, modules.map { it.id })) { nav.go(com.bioos.ui.nav.Routes.fromId(modules[it].id)!!) }
            }
        }
    ) { innerPadding ->
        val content: @Composable () -> Unit = {
            when (nav.current) {
                com.bioos.ui.nav.AppRoute.TODAY -> {
                    val today = modules.first { it.id == nav.current.id }
                    if (newUi && today is com.bioos.modules.today.TodayModule) {
                        today.RenderScreen { date ->
                            com.bioos.ui.newui.TodayHeader(date, steps, hr, toggleH9, onSettings = { nav.go(com.bioos.ui.nav.AppRoute.SETTINGS) }, onFlushSteps = { app.flushStepCounter() }, onCalibrateSteps = { app.calibrateTodaySteps(it) })
                        }
                    } else today.RenderScreen()
                }
                com.bioos.ui.nav.AppRoute.STRENGTH -> {
                    val strength = modules.first { it.id == nav.current.id }
                    if (newUi) strengthState.SaveableStateProvider("strength") { strength.RenderScreen() }
                    else strength.RenderScreen()
                }
                AppRoute.GOALS -> if (newUi) app.profileRepository.collectProfile()?.let { profile ->
                    com.bioos.ui.newui.MacrocycleScreen(app, profile, goalDraft) { goalDraft = it }
                } else modules.first { it.id == AppRoute.BODY.id }.RenderScreen()
                AppRoute.SUPPLEMENTS -> if (newUi) {
                    app.profileRepository.collectProfile()?.let { profile ->
                        com.bioos.ui.newui.SupplementsScreen(app.supplementSchedule, app.database.bioDao(), profile)
                    }
                } else modules.first { it.id == AppRoute.NUTRITION.id }.RenderScreen()
                com.bioos.ui.nav.AppRoute.CARDIO, com.bioos.ui.nav.AppRoute.NUTRITION, com.bioos.ui.nav.AppRoute.KITCHEN, com.bioos.ui.nav.AppRoute.BODY, com.bioos.ui.nav.AppRoute.CHECKIN ->
                    modules.first { it.id == nav.current.id }.RenderScreen()
                // „Dziś: check-in poranny” (2g1): tylko nowy interfejs; przy wyłączonej fladze trasa pokazuje zwykły ekran Dziś
                com.bioos.ui.nav.AppRoute.MORNING ->
                    (modules.first { it.id == "today" } as? com.bioos.modules.today.TodayModule)?.let { if (newUi) it.RenderMorningCheckIn() else it.RenderScreen() } ?: modules.first { it.id == "today" }.RenderScreen()
                // „Pomiar HRV” (3.1): tylko nowy interfejs; przy wyłączonej fladze trasa pokazuje zwykły ekran Dziś
                com.bioos.ui.nav.AppRoute.HRV ->
                    (modules.first { it.id == "today" } as? com.bioos.modules.today.TodayModule)?.let { if (newUi) it.RenderHrv(onBack = { nav.back() }) else it.RenderScreen() } ?: modules.first { it.id == "today" }.RenderScreen()
                // „Atlas ćwiczeń” (3.2): tylko nowy interfejs; przy wyłączonej fladze trasa pokazuje zwykły ekran Siła (z dotychczasowym Atlasem w ekranie)
                com.bioos.ui.nav.AppRoute.ATLAS ->
                    if (newUi) com.bioos.ui.newui.NewAtlasRoute(
                        app.configRepository, app.atlasOpenRequest,
                        onBack = { nav.back() },
                        onUse = { ref -> app.pendingExercise.value = ref; nav.go(com.bioos.ui.nav.AppRoute.STRENGTH) }
                    ) else modules.first { it.id == "strength" }.RenderScreen()
                com.bioos.ui.nav.AppRoute.COACH -> AiCoachScreen(app.database.bioDao(), app.configRepository, app.profileRepository, app.calorieTargets, app.bodyRepository, app.eventBus, app.readinessRepository)
                AppRoute.TRAINING_HISTORY -> if (newUi) com.bioos.ui.newui.StrengthHistoryScreen(app.database.bioDao(),
                    app.configRepository.favoriteExercises.collectAsState().value, app.configRepository.customExerciseLibrary)
                    else modules.first { it.id == AppRoute.BODY.id }.RenderScreen()
                com.bioos.ui.nav.AppRoute.PRODUCTS -> com.bioos.ui.products.ProductsHubScreen(
                    products = {
                        val kitchenScope = androidx.compose.runtime.rememberCoroutineScope()
                        com.bioos.ui.products.ProductsScreen(
                            app.productRepository, app.configRepository, app.productSearch, app.starterImport, app.communityImport, app.microFill, app.productsBackup, app.dishService,
                            // plansza skanera poza rozmową: „Użyj w Kuchni” = nowa rozmowa z produktem w szkicu (adopcja produktu dopiero tu, nie przy podglądzie)
                            onUseInKitchen = { p, g ->
                                kitchenScope.launch {
                                    val saved = if (p.id != 0L) p else app.productCatalog.adopt(p) ?: p
                                    com.bioos.data.kitchen.KitchenEntry.openNewWithProduct(app.kitchenRepository, app.kitchenOpenRequest, app.kitchenPendingAdd, saved.displayName, saved.id, g)
                                    navTarget.value = "kitchen"
                                }
                            },
                            // „Dodaj do dziennika” ze skanera (2f3): jedna droga zapisu (silnik dań), tylko dziś; adopcja produktu dopiero przy zapisie
                            scannerDiary = remember {
                                val logger = com.bioos.data.products.ScannerLogger(
                                    dishes = app.dishService,
                                    todayKcal = {
                                        val day = com.bioos.domain.nutrition.DayKeys.of(System.currentTimeMillis())
                                        val rows = app.database.bioDao().observeNutritionForDay(day).first()
                                        val ids = com.bioos.domain.nutrition.ExactMacroSums.referencedProductIds(rows)
                                        val prods = if (ids.isEmpty()) emptyMap() else ids.mapNotNull { id -> app.productRepository.get(id)?.let { id to it } }.toMap()
                                        com.bioos.domain.nutrition.ExactMacroSums.sum(rows, prods).kcal
                                    },
                                    adopt = { p -> app.productCatalog.adopt(p) }
                                )
                                com.bioos.ui.newui.ScannerDiaryPorts(
                                    photoWriter = com.bioos.data.products.PhotoBatchWriter(app.database, logger),
                                    preview = { id, g -> app.dishService.previewProduct(id, g) },
                                    add = { p, ready, meal -> logger.add(p, ready, meal) },
                                    undo = { logger.undo(it) },
                                    previewTransient = { p, g -> app.dishService.previewTransientProduct(p, g) }
                                )
                            },
                            scannerSearch = { onPicked, onClose ->
                                val sScope = androidx.compose.runtime.rememberCoroutineScope()
                                val picker = remember { com.bioos.data.products.ProductPickerController(app.scannerCatalog, sScope) { com.bioos.domain.kitchen.ProfileExclusions.of((app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile) } }
                                var q by rememberSaveable { mutableStateOf("") }
                                androidx.compose.runtime.LaunchedEffect(Unit) { picker.open("Szukaj produktu", q) }
                                com.bioos.ui.products.ProductPickerBar(
                                    expanded = true, controller = picker, repo = app.productRepository, query = q, onQueryChange = { q = it },
                                    onPicked = { picker.close(); onPicked(it) }, onClose = { picker.close(); onClose() },
                                    adoptOnPick = false, showHeader = false
                                )
                            },
                            scannerSearchWithQuery = { initialQuery, onPicked, onClose ->
                                val sScope = androidx.compose.runtime.rememberCoroutineScope()
                                val picker = remember { com.bioos.data.products.ProductPickerController(app.scannerCatalog, sScope) { com.bioos.domain.kitchen.ProfileExclusions.of((app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile) } }
                                var q by rememberSaveable(initialQuery) { mutableStateOf(initialQuery) }
                                androidx.compose.runtime.LaunchedEffect(initialQuery) { picker.open("Szukaj produktu", q) }
                                com.bioos.ui.products.ProductPickerBar(
                                    expanded = true, controller = picker, repo = app.productRepository, query = q, onQueryChange = { q = it },
                                    onPicked = { picker.close(); onPicked(it) }, onClose = { picker.close(); onClose() },
                                    adoptOnPick = false, showHeader = false
                                )
                            },
                            scannerMultiSearch = { selected, onPickedSingle, onToggleSelect, onProceedBatch, onClose ->
                                val sScope = androidx.compose.runtime.rememberCoroutineScope()
                                val picker = remember { com.bioos.data.products.ProductPickerController(app.scannerCatalog, sScope) { com.bioos.domain.kitchen.ProfileExclusions.of((app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile) } }
                                val draftState by com.bioos.ui.newui.BatchLogDraftStore.state.collectAsState()
                                var q by rememberSaveable { mutableStateOf(draftState.query) }
                                androidx.compose.runtime.LaunchedEffect(Unit) { picker.open("Szukaj produktu", q) }
                                com.bioos.ui.products.ProductPickerBar(
                                    expanded = true,
                                    controller = picker,
                                    repo = app.productRepository,
                                    query = q,
                                    onQueryChange = { nextQ ->
                                        q = nextQ
                                        com.bioos.ui.newui.BatchLogDraftStore.update { it.copy(query = nextQ) }
                                    },
                                    onPicked = { picker.close(); onPickedSingle(it) },
                                    onClose = { picker.close(); onClose() },
                                    onQuickAdd = onToggleSelect,
                                    selectedProducts = selected,
                                    onProceedSelected = onProceedBatch,
                                    adoptOnPick = false,
                                    showHeader = false
                                )
                            },
                            onReturnToDiary = { nav.go(com.bioos.ui.nav.AppRoute.NUTRITION) }
                        )
                    },
                    deps = com.bioos.ui.dishes.DishUiDeps(app.dishLibrary, app.dishService, app.productRepository, app.recipeImport, app.recipeKitchen, app.recipeService, app.productCatalog, { app.configRepository }, app.recipeLink, app.sharedRecipeText, app.choiceMemory, app.ingredientIndex.state) { convId -> app.kitchenOpenRequest.value = convId; navTarget.value = "kitchen" }
                )
                com.bioos.ui.nav.AppRoute.SETTINGS -> SettingsScreen(app.configRepository, app.profileRepository, app.productSearch, app.newUi,
                    onBack = nav::back, onRoute = nav::go, h9Status = hr.statusNote,
                    h9Action = when (hr.status) {
                        SensorStatus.DISCONNECTED, SensorStatus.ERROR -> "Połącz H9"
                        SensorStatus.SCANNING, SensorStatus.CONNECTING -> "Anuluj łączenie"
                        else -> "Rozłącz H9"
                    },
                    onToggleH9 = toggleH9)
            }
        }
        if (newUi) Column(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()) {
            val tab = com.bioos.ui.nav.Routes.tabOf(nav.current)
            val scannerOpen by com.bioos.ui.products.ScannerChrome.open.collectAsState()
            if (!goalWizardOpen && !scannerOpen && nav.current != com.bioos.ui.nav.AppRoute.ATLAS) com.bioos.ui.newui.SubTabs(com.bioos.ui.nav.Routes.routesOf(tab), nav.current, onSelect = { nav.go(it) })
            Box(Modifier.weight(1f)) {
                androidx.compose.runtime.CompositionLocalProvider(com.bioos.ui.nav.LocalRouteState provides nav, content = content)
            }
        } else Box(modifier = Modifier.padding(innerPadding)) { content() }
    }
}

private val coachSessionViewState = com.bioos.ui.newui.CoachActiveViewState()

@Composable
fun AiCoachScreen(dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, bodyRepository: BodyRepository, bus: BioEventBus, readiness: com.bioos.data.readiness.ReadinessRepository) {
    val scope = rememberCoroutineScope()
    val config by configRepo.config.collectAsState()
    val profile = profileRepo.collectProfile() ?: return
    val calorieDecision by calorieTargets.decision.collectAsState()
    LaunchedEffect(profile) { calorieTargets.refresh() }
    val steps by bus.steps.collectAsState()
    val hr by bus.heartRate.collectAsState()
    val bridge = remember { AiBridge.create(configRepo) }

    suspend fun preparePayload() = AiPayloadBuilder.buildSanitizedJson(
        dao, config, profile,
        DailyTargets.forToday(profile, calorieDecision, steps.stepsToday, config.calorieAdjustmentKcal).kcal,
        steps.stepsToday, hr.rhythmJumpsCount, measurements = bodyRepository.measurements.value,
        weights = profileRepo.weights.value, morning = readiness.records.value
    )
    if (com.bioos.ui.newui.defaultNewUi()) {
        val provider = config.aiProvider
        val model = config.activeModelName()
        val primary = configRepo.getApiKey(provider).isNotBlank() && model.isNotBlank()
        val backup = provider != AiProvider.GROQ && configRepo.getApiKey(AiProvider.GROQ).isNotBlank() && config.groqModel.isNotBlank()
        val recipients = listOfNotNull(
            if (primary) "${provider.displayName} · $model" else null,
            if (backup) (if (primary) "Zapasowo: " else "") + "Groq · ${config.groqModel}" else null
        )
        val coachContext = LocalContext.current
        val historyStore = remember(coachContext) {
            com.bioos.core.ai.CoachHistoryStore(coachContext.getSharedPreferences("bioos_coach_history", android.content.Context.MODE_PRIVATE))
        }
        var history by remember { mutableStateOf(historyStore.load()) }
        val recipientSummary = recipients.firstOrNull().orEmpty()
        key(provider, model, backup, primary, config.groqModel) {
            com.bioos.ui.newui.NewCoachScreen(
                recipients = recipients, prepare = ::preparePayload,
                send = { prompt, json ->
                    bridge.sendApprovedPayload(provider, model, if (primary) configRepo.getApiKey(provider) else "",
                        prompt, json, if (backup) configRepo.getApiKey(AiProvider.GROQ) else "").getOrThrow()
                },
                disclosure = {
                    AiDataDisclosure(config, configRepo.getApiKey(provider).isNotBlank(), configRepo.getApiKey(AiProvider.GROQ).isNotBlank())
                },
                history = history,
                onSaveHistory = { q, r -> history = historyStore.add(q, r, recipientSummary) },
                onDeleteHistory = { id -> history = historyStore.delete(id) },
                onClearHistory = { history = historyStore.clear() },
                activeView = coachSessionViewState
            )
        }
        return
    }
    var question by remember { mutableStateOf("Ocen moje tempo przyrostu masy/obwodow, tetno spoczynkowe, regeneracje HRR60 na silowni i dzisiejsza diete. Co korygujemy?") }
    var jsonPreview by remember { mutableStateOf("") }
    var aiReply by remember { mutableStateOf("Kliknij Przygotuj podgląd danych, aby sprawdzić pełny raport przed wysłaniem.") }
    var loading by remember { mutableStateOf(false) }

    val activeModel = config.activeModelName()

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Główny Trener BioOS AI", style = MaterialTheme.typography.titleLarge)
        var showAiData by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { showAiData = !showAiData }, modifier = Modifier.fillMaxWidth()) { Text(if (showAiData) "Ukryj: jakie dane idą do AI" else "Jakie dane idą do AI?") }
        if (showAiData) AiDataDisclosure(config, hasPrimaryKey = configRepo.getApiKey(config.aiProvider).isNotBlank(), hasBackupGroqKey = configRepo.getApiKey(AiProvider.GROQ).isNotBlank())
        OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("Pytanie / cel konsultacji") }, modifier = Modifier.fillMaxWidth())

        Button(
            onClick = { scope.launch { jsonPreview = preparePayload() } },
            modifier = Modifier.fillMaxWidth()
        ) { Text("1. Przygotuj podgląd danych (Ciało + Dieta + Siła + Sen)") }

        if (jsonPreview.isNotEmpty()) {
            OutlinedTextField(value = jsonPreview, onValueChange = { jsonPreview = it }, label = { Text("Podgląd JSON") }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 260.dp))
            Button(
                onClick = {
                    loading = true
                    scope.launch {
                        val key = configRepo.getApiKey(config.aiProvider)
                        val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                        val res = bridge.sendApprovedPayload(config.aiProvider, activeModel, key, question, jsonPreview, groqBackup)
                        aiReply = res.getOrElse { "Blad: ${it.message}" }
                        loading = false
                    }
                },
                enabled = !loading, modifier = Modifier.fillMaxWidth()
            ) { Text(if (loading) "Analizuje..." else "2. Zatwierdz i wyslij do AI") }
        }
        Card(modifier = Modifier.fillMaxWidth()) { Text(aiReply, modifier = Modifier.padding(14.dp)) }
    }
}

@Composable
fun SettingsScreen(configRepo: ConfigRepository, profileRepo: ProfileRepository, productSearch: com.bioos.data.products.ProductSearchService? = null, newUi: com.bioos.ui.newui.NewUiFlag? = null,
    onBack: () -> Unit = {}, onRoute: (AppRoute) -> Unit = {}, h9Status: String = "—",
    h9Action: String = "Połącz H9", onToggleH9: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by configRepo.config.collectAsState()
    val profile = profileRepo.collectProfile() ?: return
    val redesigned = newUi != null && com.bioos.ui.newui.rememberNewUi(newUi)
    var selected by rememberSaveable { mutableStateOf(SettingsPage.HOME) }
    var profileFromHeart by rememberSaveable { mutableStateOf(false) }
    val page = selected.takeIf { redesigned }
    val homeScroll = rememberScrollState()

    var rhr by rememberSaveable(config.restingBpm) { mutableStateOf(config.restingBpm.toString()) }
    var calAdj by rememberSaveable(config.calorieAdjustmentKcal) { mutableStateOf(config.calorieAdjustmentKcal?.toString() ?: "") }
    var z2Min by rememberSaveable(config.zone2MinBpm) { mutableStateOf(config.zone2MinBpm.toString()) }
    var z2Max by rememberSaveable(config.zone2MaxBpm) { mutableStateOf(config.zone2MaxBpm.toString()) }
    var restGate by rememberSaveable(config.strengthRestGateBpm) { mutableStateOf(config.strengthRestGateBpm.toString()) }
    var hrAlert by rememberSaveable(config.hrAlertBpm) { mutableStateOf(config.hrAlertBpm.toString()) }
    var voiceEnabled by rememberSaveable(config.voicePromptsEnabled) { mutableStateOf(config.voicePromptsEnabled) }


    var savedBanner by remember { mutableStateOf<String?>(null) }

    // --- Profil: stan edycji należy do tego ekranu, żeby oba przyciski zapisu działały na tym samym drafcie ---
    var profileDraft by rememberSaveable(stateSaver = ProfileDraftSaver) { mutableStateOf(ProfileDraft.fromProfile(profile)) }
    var profileErrors by remember { mutableStateOf<List<ValidationError>>(emptyList()) }
    var profileMessage by remember { mutableStateOf<ProfileSaveMessage?>(null) }
    var savingProfile by remember { mutableStateOf(false) }
    val saveProfileAction = remember(profileRepo, configRepo) {
        SaveProfileAction(profileRepo) {
            // Zmiana celu = domyślna korekta kcal dla nowego celu (ręczne nadpisanie dotyczyło poprzedniego).
            configRepo.updateConfig(configRepo.config.value.copy(calorieAdjustmentKcal = null))
        }
    }

    /** Zapis profilu z draftu. Zwraca wynik; stan UI (błędy, komunikat, „zapisuję”) aktualizuje zawsze, także przy wyjątku. */
    suspend fun saveProfileDraft(): SaveProfileAction.Outcome? {
        if (savingProfile) return null
        savingProfile = true
        profileMessage = null
        try {
            val outcome = saveProfileAction.run(profileDraft, previous = profile)
            when (outcome) {
                is SaveProfileAction.Outcome.Saved -> {
                    val latest = configRepo.config.value
                    val clearFormula = profile.hrMaxBpm != outcome.profile.hrMaxBpm && latest.hrMaxFormula != null
                    val effFormula = if (clearFormula) null else latest.hrMaxFormula
                    val uncalibratedZ2 = latest.zone2MinBpm == 110 && latest.zone2MaxBpm == 128
                    if (clearFormula || uncalibratedZ2) {
                        val z2 = com.bioos.domain.cardio.HeartRateZones.zone2Karvonen(
                            outcome.profile.ageYears,
                            latest.restingBpm,
                            outcome.profile.effectiveMaxHr(effFormula),
                            outcome.profile.sex
                        )
                        configRepo.updateConfig(
                            latest.copy(
                                hrMaxFormula = effFormula,
                                zone2MinBpm = if (uncalibratedZ2) z2.first else latest.zone2MinBpm,
                                zone2MaxBpm = if (uncalibratedZ2) z2.second else latest.zone2MaxBpm
                            )
                        )
                    }
                    profileErrors = emptyList()
                    profileMessage = ProfileSaveMessage("Profil zapisany, cele przeliczone.", isError = false)
                }
                is SaveProfileAction.Outcome.Invalid -> {
                    profileErrors = outcome.errors
                    profileMessage = ProfileSaveMessage("Profil NIE został zapisany — popraw błędy powyżej.", isError = true)
                }
                is SaveProfileAction.Outcome.Failed -> {
                    profileErrors = emptyList()
                    profileMessage = ProfileSaveMessage(outcome.message, isError = true)
                }
            }
            return outcome
        } finally {
            savingProfile = false
        }
    }

    fun back() {
        if (selected == SettingsPage.HOME) onBack() else {
            val leavingHeartToHome = selected == SettingsPage.HEART
            selected = if (selected in setOf(SettingsPage.HR_FORMULA, SettingsPage.HR_TEST) || (selected == SettingsPage.PROFILE && profileFromHeart)) SettingsPage.HEART else SettingsPage.HOME
            profileFromHeart = false
            savedBanner = null
            if (leavingHeartToHome) {
                val savedCfg = configRepo.config.value
                rhr = savedCfg.restingBpm.toString()
                calAdj = savedCfg.calorieAdjustmentKcal?.toString() ?: ""
                z2Min = savedCfg.zone2MinBpm.toString()
                z2Max = savedCfg.zone2MaxBpm.toString()
                restGate = savedCfg.strengthRestGateBpm.toString()
                hrAlert = savedCfg.hrAlertBpm.toString()
            }
        }
    }
    androidx.activity.compose.BackHandler(enabled = redesigned, onBack = ::back)
    com.bioos.ui.newui.SettingsLayout(page, ::back, homeScroll) {
        if (page == SettingsPage.HOME) {
            com.bioos.ui.newui.SettingsHome(profile, h9Status, { selected = it }, onRoute, onToggleH9, h9Action)
            return@SettingsLayout
        }
        if (page == null) Text("Ustawienia BioOS", style = MaterialTheme.typography.titleLarge)

        if (page == SettingsPage.PROFILE) {
            com.bioos.ui.newui.NewProfileSettings(profile, profileDraft, profileErrors, savingProfile, profileMessage,
                initialPart = if (profileFromHeart) com.bioos.ui.profile.ProfilePart.HEART_RATE else com.bioos.ui.profile.ProfilePart.BODY,
                onDraftChange = { profileDraft = it; profileErrors = emptyList(); profileMessage = null },
                onSave = { scope.launch { saveProfileDraft() } })
            return@SettingsLayout
        }
        if (page == null) {
            ProfileSettingsSection(
                draft = profileDraft,
                errors = profileErrors,
                saving = savingProfile,
                message = profileMessage,
                onDraftChange = { profileDraft = it; profileMessage = null },
                onSave = { scope.launch { saveProfileDraft() } }
            )
        }

        if (page == SettingsPage.HR_TEST) {
            com.bioos.ui.newui.HrTestScreen((context.applicationContext as BioOsApp).heartRateHub, profile,
                config, h9Status, h9Action, onToggleH9, onCancel = ::back, onSave = { result ->
                    check(profileRepo.recordMaxHeartRate(result.peak))
                    configRepo.updateConfig(configRepo.config.value.copy(hrMaxFormula = null, lastHrTest = result))
                    profileDraft = profileDraft.copy(hrMax = result.peak.toString())
                    selected = SettingsPage.HEART
                })
            return@SettingsLayout
        }
        if (page == SettingsPage.HR_FORMULA) {
            com.bioos.ui.newui.HrMaxFormulaScreen(profile, config.restingBpm, config.hrMaxFormula, onSave = { formula ->
                configRepo.updateConfig(configRepo.config.value.copy(hrMaxFormula = formula))
                selected = SettingsPage.HEART
            }, onCancel = ::back)
            return@SettingsLayout
        }
        if (page == SettingsPage.HEART) {
            com.bioos.ui.newui.HeartParameters(profile, config.zone2MinBpm, config.zone2MaxBpm, config.hrMaxFormula,
                onTest = { selected = SettingsPage.HR_TEST }, onFormula = { selected = SettingsPage.HR_FORMULA },
                onUseProfile = { configRepo.updateConfig(configRepo.config.value.copy(hrMaxFormula = null)) }) {
                profileFromHeart = true
                selected = SettingsPage.PROFILE
            }
            com.bioos.ui.newui.ZoneRanges(profile.effectiveMaxHr(config.hrMaxFormula), config.restingBpm,
                config.referenceZonesUseReserve) { useReserve ->
                configRepo.updateConfig(configRepo.config.value.copy(referenceZonesUseReserve = useReserve))
            }
            val appObj = context.applicationContext as? BioOsApp
            val morningRecords = appObj?.readinessRepository?.records?.collectAsState()?.value.orEmpty()
            val todayKey = com.bioos.ui.newui.rememberDayKey()
            val maxHr = profile.effectiveMaxHr(config.hrMaxFormula)
            val (morningDays, morningRestBpm) = remember(morningRecords, todayKey, maxHr) {
                com.bioos.domain.readiness.ReadinessMath.cardioResting(morningRecords, todayKey, maxHr)
            }
            val heartValidationActive = savedBanner?.startsWith("!") == true
            val rhrBad = heartValidationActive && (rhr.toIntOrNull()?.let { it <= 0 } ?: true)
            val z2MinVal = z2Min.toIntOrNull()
            val z2MaxVal = z2Max.toIntOrNull()
            val z2OrderBad = heartValidationActive && z2MinVal != null && z2MaxVal != null && z2MinVal >= z2MaxVal
            val z2MinBad = (heartValidationActive && (z2MinVal?.let { it <= 0 } ?: true)) || z2OrderBad
            val z2MaxBad = (heartValidationActive && (z2MaxVal?.let { it <= 0 } ?: true)) || z2OrderBad
            val restGateBad = heartValidationActive && (restGate.toIntOrNull()?.let { it <= 0 } ?: true)
            val hrAlertBad = heartValidationActive && (hrAlert.toIntOrNull()?.let { it <= 0 } ?: true)
            val calAdjBad = heartValidationActive && !DailyTargets.validAdjustment(calAdj)
            com.bioos.ui.newui.BioCard {
                com.bioos.ui.newui.BioSectionLabel("Wyliczenie zakresu treningowego")
                com.bioos.ui.newui.SettingsNumber("Tętno spoczynkowe", "bpm", rhr, isError = rhrBad) { rhr = it; savedBanner = null }
                if (morningRestBpm != null) {
                    Text(
                        "Mediana z porannych pomiarów H9 ($morningDays dni w ostatnich 7): $morningRestBpm bpm",
                        style = MaterialTheme.typography.bodySmall,
                        color = com.bioos.ui.newui.BioTokens.DataBlue
                    )
                    if (rhr != morningRestBpm.toString()) {
                        com.bioos.ui.newui.BioButton(
                            "Użyj RHR z porannych pomiarów ($morningRestBpm bpm)",
                            {
                                rhr = morningRestBpm.toString()
                                com.bioos.ui.newui.calculatedZone2(profile, morningRestBpm, config.hrMaxFormula)?.let { (low, high) ->
                                    z2Min = low.toString()
                                    z2Max = high.toString()
                                }
                                savedBanner = null
                            },
                            Modifier.fillMaxWidth(),
                            kind = com.bioos.ui.newui.BioButtonKind.OUTLINED
                        )
                    }
                }
                com.bioos.ui.newui.Zone2Preview(profile, rhr, config.hrMaxFormula) { low, high ->
                    z2Min = low.toString()
                    z2Max = high.toString()
                    savedBanner = null
                }
            }
            com.bioos.ui.newui.BioCard {
                com.bioos.ui.newui.BioSectionLabel("Progi do zapisania (cel cardio)")
                com.bioos.ui.newui.SettingsNumber("Dolny próg zakresu cardio", "bpm", z2Min, isError = z2MinBad) { z2Min = it; savedBanner = null }
                com.bioos.ui.newui.SettingsNumber("Górny próg zakresu cardio", "bpm", z2Max, isError = z2MaxBad) { z2Max = it; savedBanner = null }
            }
            com.bioos.ui.newui.WorkoutZoneSettings(config, profile, configRepo)
            com.bioos.ui.newui.BioCard {
                com.bioos.ui.newui.BioSectionLabel("Przerwy i alerty")
                com.bioos.ui.newui.SettingsNumber("Próg końca przerwy", "bpm", restGate, isError = restGateBad) { restGate = it; savedBanner = null }
                com.bioos.ui.newui.SettingsNumber("Alert tętna", "bpm", hrAlert, isError = hrAlertBad) { hrAlert = it; savedBanner = null }
            }
            com.bioos.ui.newui.BioCard {
                com.bioos.ui.newui.BioSectionLabel("Bilans energetyczny")
                com.bioos.ui.newui.SettingsNumber("Korekta względem TDEE", "kcal", calAdj, signed = true, isError = calAdjBad) { calAdj = it; savedBanner = null }
                Text("Puste pole przywraca korektę wynikającą z profilu. Zapis dotyczy całej Diety.", style = MaterialTheme.typography.bodySmall)
                if (!DailyTargets.validAdjustment(calAdj)) {
                    Text("Wpisz liczbę całkowitą z zakresu −${DailyTargets.CEILING_KCAL}…${DailyTargets.CEILING_KCAL} kcal lub usuń wartość.",
                        color = MaterialTheme.colorScheme.error)
                } else (context.applicationContext as? BioOsApp)?.let { app ->
                    val steps by app.eventBus.steps.collectAsState()
                    val decision by app.calorieTargets.decision.collectAsState()
                    var preview by remember(calAdj, steps.stepsToday, decision, profile) { mutableStateOf<String?>(null) }
                    LaunchedEffect(calAdj, steps.stepsToday, decision, profile) {
                        preview = runCatching { app.calorieTargets.adjustmentPreview(calAdj.trim().toIntOrNull(), steps.stepsToday) }.getOrNull()
                    }
                    preview?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        } else if (page == null) {
            HorizontalDivider()
            Text("Tętno i kalorie", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = rhr, onValueChange = { rhr = it }, label = { Text("Spoczynkowe BPM") }, modifier = Modifier.weight(1f))
                OutlinedTextField(
                    value = calAdj, onValueChange = { calAdj = it },
                    label = { Text("Naddatek/deficyt kcal wzgl. TDEE (puste = z celu i tempa w profilu)") },
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = z2Min, onValueChange = { z2Min = it }, label = { Text("Strefa 2 Min") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = z2Max, onValueChange = { z2Max = it }, label = { Text("Strefa 2 Max") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = restGate, onValueChange = { restGate = it }, label = { Text("Bramka przerw BPM") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = hrAlert, onValueChange = { hrAlert = it }, label = { Text("Alert tętna BPM") }, modifier = Modifier.weight(1f))
            }
        }

        if (page == SettingsPage.VOICE) {
            com.bioos.ui.newui.TrainingVoiceSettings(config.voicePromptsEnabled, voiceEnabled,
                onChange = { voiceEnabled = it; savedBanner = null },
                onSave = {
                    configRepo.updateConfig(configRepo.config.value.copy(voicePromptsEnabled = voiceEnabled))
                    savedBanner = "Zapisano ustawienia lektora."
                }, message = savedBanner)
            com.bioos.ui.kitchen.VoiceSettingsCard(context.applicationContext as BioOsApp, grouped = true)
            return@SettingsLayout
        }
        if (page == null) {
            val ttsTester = remember { VoiceCueHelper(context) }
            var ttsNote by remember { mutableStateOf("Sprawdzanie silnika mowy...") }
            var plVoices by remember { mutableStateOf<List<String>>(emptyList()) }

            DisposableEffect(Unit) { onDispose { ttsTester.shutdown() } }
            LaunchedEffect(Unit) {
                delay(800L)
                ttsNote = ttsTester.engineStatusNote
                plVoices = ttsTester.getAvailablePolishVoices().map { it.name }
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Lektor głosowy PL:", style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it })
                        Text("Włącz komunikaty głosowe i wibracje")
                    }
                    Text(ttsNote, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA))
                    if (plVoices.isNotEmpty()) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            plVoices.take(8).forEach { vName ->
                                AssistChip(onClick = { ttsTester.selectPolishVoice(vName); ttsNote = ttsTester.engineStatusNote; ttsTester.testSpeakNow() }, label = { Text(vName.takeLast(14)) })
                            }
                        }
                    }
                    Button(onClick = { ttsTester.testSpeakNow() }, modifier = Modifier.fillMaxWidth()) { Text("Testuj polski głos") }
                }
            }
        }

        if (page == SettingsPage.FOOD) {
            com.bioos.ui.newui.FoodPreferences(context.applicationContext as BioOsApp, productSearch, profile.sex)
            return@SettingsLayout
        }
        if (page == null) {
            com.bioos.ui.quality.DefaultSuggestionsSettings()
            com.bioos.ui.dishes.ChoiceMemorySettings((context.applicationContext as BioOsApp).choiceMemory)
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            com.bioos.ui.quality.QualitySettings()

            if (profile.sex != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                com.bioos.ui.nutrition.MicroHighlightSettings((context.applicationContext as BioOsApp).microHighlight, profile.sex!!)
            }
        }

        if (page == null || page == SettingsPage.REMINDERS) {
            // przypomnienie poranne (2g2): tylko w nowym interfejsie (trasa today:checkin istnieje tylko tam)
            if (redesigned) {
                com.bioos.ui.reminder.WorkoutReminderSection()
                com.bioos.ui.newui.BioSectionLabel("Harmonogram pomiarów")
                com.bioos.ui.reminder.MorningReminderSection()
                com.bioos.modules.checkin.ReminderSection(settingsPage = true)
            }

            if (com.bioos.domain.cycle.CycleAvailability.availableFor(profile.sex)) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                com.bioos.ui.cycle.CycleSection((context.applicationContext as BioOsApp).cycleRepository)
            }
        }

        if (page == null) {
            if (productSearch != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                val online by productSearch.enabled.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Szukaj brakujących produktów w internecie", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Gdy produktu nie ma u Ciebie, szukam go w Open Food Facts (openfoodfacts.org). Wysyłana jest tylko nazwa produktu. " +
                                "Wyniki trafiają do bazy jako „do potwierdzenia”." + if (online == null) " Jeszcze nie zdecydowano — zapytam przy pierwszym użyciu." else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = online == true, onCheckedChange = { productSearch.setEnabled(it) })
                }
            }
        }

        if (page == SettingsPage.MODELS) com.bioos.ui.newui.AiSettingsScreen(config, configRepo)
        if (page == null) {
            val provider = config.aiProvider
            val aiBridge = remember { AiBridge.create(configRepo) }
            var fetchedModels by remember { mutableStateOf<com.bioos.core.ai.ModelCatalog.Fetched?>(null) }
            var fetchingModels by remember { mutableStateOf(false) }
            var fetchReport by remember { mutableStateOf<com.bioos.core.ai.TestReport?>(null) }
            var keyNote by remember { mutableStateOf<String?>(null) }
            var geminiKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.GEMINI)) }
            var groqKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.GROQ)) }
            var openAiKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.OPENAI)) }
            var showKeys by remember { mutableStateOf(false) }
            var testingAi by remember { mutableStateOf(false) }
            var aiReport by remember { mutableStateOf<com.bioos.core.ai.TestReport?>(null) }
            Text("Silnik AI (Groq Darmowy / Gemini / OpenAI)", style = MaterialTheme.typography.titleMedium)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AiProvider.entries.forEach { p ->
                    FilterChip(selected = provider == p, onClick = { configRepo.updateConfig(configRepo.config.value.copy(aiProvider = p)); fetchedModels = null; fetchReport = null; aiReport = null }, label = { Text(p.displayName) })
                }
            }

            val selectedModel = config.modelFor(provider)
            ModelListEditor(
                providerName = provider.displayName,
                models = config.modelsFor(provider),
                selected = selectedModel,
                onVoiceModelEntered = { name ->
                    val cur = config.voiceModelsFor(provider)
                    if (cur.none { it.equals(name, true) }) configRepo.saveModelList(provider, cur + name, config.voiceModelFor(provider), voice = true)
                },
                onChange = { list, sel ->
                    configRepo.saveModelList(provider, list, sel)
                }
            )
            // Lista modeli z konta: filtr do zwykłego czatu tekstowego; nazwy pochodzą od dostawcy
            val curKey = when (provider) { AiProvider.GEMINI -> geminiKey; AiProvider.GROQ -> groqKey; AiProvider.OPENAI -> openAiKey }
            OutlinedButton(
                onClick = {
                    fetchingModels = true; fetchReport = null
                    scope.launch {
                        aiBridge.fetchModels(provider, curKey).fold(
                            onSuccess = { if (configRepo.config.value.aiProvider == provider && configRepo.getApiKey(provider) == curKey) fetchedModels = it },
                            onFailure = {
                                fetchedModels = null
                                fetchReport = com.bioos.core.ai.ConnectionTest.fromError(com.bioos.core.ai.AiErrorClassifier.classify(it, provider))
                            }
                        )
                        fetchingModels = false
                    }
                },
                enabled = !fetchingModels, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text(if (fetchingModels) "Pobieram listę modeli..." else "Pobierz listę modeli z konta (${provider.displayName})") }
            fetchReport?.let { com.bioos.ui.ai.AiReportCard(it) }
            fetchedModels?.let { f ->
                com.bioos.ui.ai.FetchedModelsSection(
                    f, config.modelsFor(provider), selectedModel,
                    onPick = { name ->
                        val cur = config.modelsFor(provider)
                        configRepo.saveModelList(provider, if (name in cur) cur else cur + name, name)
                    },
                    onDismiss = { fetchedModels = null }
                )
            }
            com.bioos.ui.ai.RecipeModelPicker(
                providerName = provider.displayName, models = config.modelsFor(provider), chatModel = selectedModel,
                selected = config.recipeModelChoice(provider),
                onSelect = { name -> val base = configRepo.config.value; configRepo.updateConfig(base.copy(recipeModels = base.recipeModels + (provider to name))) }
            )
            ModelListEditor(
                providerName = provider.displayName,
                models = config.voiceModelsFor(provider),
                selected = config.voiceModelFor(provider),
                voiceList = true,
                onChange = { list, sel ->
                    configRepo.saveModelList(provider, list, sel, voice = true)
                }
            )
            Text(
                "Zapasowy klucz Groq (poniżej) używa modelu tekstowego wybranego na liście Groq.",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray
            )
            com.bioos.ui.kitchen.VoiceSettingsCard(context.applicationContext as BioOsApp)

            // klucze: spacje i znaki nowej linii są usuwane od razu przy wklejeniu; ostrzeżenie, gdy klucz wygląda na innego dostawcę (zapis nie jest blokowany)
            fun cleanKey(v: String): String {
                val c = com.bioos.core.ai.ApiKeyCheck.clean(v)
                keyNote = if (c != v) "Usunięto spacje/znaki nowej linii z wklejonego klucza." else null
                return c
            }
            @Composable fun keyField(value: String, p: AiProvider, label: String, set: (String) -> Unit) {
                OutlinedTextField(
                    value = value, onValueChange = {
                        val clean = cleanKey(it)
                        configRepo.saveApiKey(p, clean)
                        set(clean)
                        fetchedModels = null; fetchReport = null; aiReport = null
                    }, label = { Text(label) }, singleLine = true,
                    visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                    supportingText = com.bioos.core.ai.ApiKeyCheck.warning(p, value)?.let { w -> { Text(w, color = Color(0xFFFACC15)) } },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            keyField(groqKey, AiProvider.GROQ, "Klucz Groq API (Darmowy: gsk_... — działa też jako zapas)") { groqKey = it }
            keyField(geminiKey, AiProvider.GEMINI, "Klucz Google Gemini API (AIza...)") { geminiKey = it }
            keyField(openAiKey, AiProvider.OPENAI, "Klucz OpenAI API (sk-...)") { openAiKey = it }
            Text(if (curKey.isBlank()) "Aktywny dostawca: ${provider.displayName}. Brak zapisanego klucza."
                else if (selectedModel.isBlank()) "Klucz ${provider.displayName} zapisany. Do rozmowy z AI wybierz model tekstowy."
                else "${provider.displayName} · klucz zapisany · $selectedModel", style = MaterialTheme.typography.bodySmall)
            keyNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15)) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = showKeys, onCheckedChange = { showKeys = it })
                Text("Pokaż klucze API")
            }

            OutlinedButton(
                onClick = {
                    testingAi = true
                    val selModel = selectedModel
                    val selKey = when (provider) {
                        AiProvider.GEMINI -> geminiKey
                        AiProvider.GROQ -> groqKey
                        AiProvider.OPENAI -> openAiKey
                    }
                    scope.launch {
                        aiReport = aiBridge.testConnection(provider, selModel, selKey)
                        testingAi = false
                    }
                },
                enabled = !testingAi, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text(if (testingAi) "Sprawdzam połączenie..." else "Testuj połączenie (zapytanie tekstowe do wybranego modelu)") }

            aiReport?.let { com.bioos.ui.ai.AiReportCard(it) }

            var showAiData by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { showAiData = !showAiData }, modifier = Modifier.fillMaxWidth()) { Text(if (showAiData) "Ukryj: jakie dane idą do AI" else "Jakie dane idą do AI?") }
            if (showAiData) AiDataDisclosure(
                config.copy(aiProvider = provider), hasPrimaryKey = when (provider) { AiProvider.GEMINI -> geminiKey; AiProvider.GROQ -> groqKey; AiProvider.OPENAI -> openAiKey }.isNotBlank(),
                hasBackupGroqKey = groqKey.isNotBlank()
            )
        }

        if (page == null) {
            Button(
                onClick = {
                    scope.launch {
                        // Ten przycisk wcześniej NIE zapisywał profilu, a pisał „Zapisano i przeliczono cele!”.
                        // Teraz najpierw zapisuje niezapisane zmiany profilu, a dopiero potem resztę ustawień.
                        if (!DailyTargets.validAdjustment(calAdj)) {
                            savedBanner = "! Sprawdź korektę kalorii."
                            return@launch
                        }
                        val profileDirty = profileDraft != ProfileDraft.fromProfile(profile)
                        val outcome = if (profileDirty) saveProfileDraft() else null
                        val profileNotSaved = outcome != null && outcome !is SaveProfileAction.Outcome.Saved
                        val goalChanged = (outcome as? SaveProfileAction.Outcome.Saved)?.goalChanged == true

                        // Świeży config (nie zdjęcie sprzed zapisu profilu, które cofnęłoby reset korekty kcal).
                        val base = configRepo.config.value
                        val updated = base.copy(
                            restingBpm = rhr.toIntOrNull() ?: base.restingBpm,
                            calorieAdjustmentKcal = when {
                                goalChanged -> null
                                calAdj.isBlank() -> null
                                else -> calAdj.trim().toIntOrNull() ?: base.calorieAdjustmentKcal
                            },
                            zone2MinBpm = z2Min.toIntOrNull() ?: base.zone2MinBpm,
                            zone2MaxBpm = z2Max.toIntOrNull() ?: base.zone2MaxBpm,
                            strengthRestGateBpm = restGate.toIntOrNull() ?: base.strengthRestGateBpm,
                            hrAlertBpm = hrAlert.toIntOrNull() ?: base.hrAlertBpm,
                            voicePromptsEnabled = voiceEnabled
                        )
                        configRepo.updateConfig(updated)
                        savedBanner = if (profileNotSaved) {
                            "Ustawienia zapisane, ale PROFIL NIE został zapisany — zobacz komunikat w sekcji Profil."
                        } else {
                            "Zapisano ustawienia" + if (profileDirty) " i profil, cele przeliczone." else "."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Zapisz ustawienia BioOS (razem z profilem)") }
        } else if (page == SettingsPage.HEART) {
            savedBanner?.let { banner ->
                val failed = banner.startsWith("!") || banner.contains("NIE")
                com.bioos.ui.newui.BioCard(tone = if (failed) com.bioos.ui.newui.BioTone.WARN else com.bioos.ui.newui.BioTone.OK) {
                    Text(
                        banner,
                        color = if (failed) MaterialTheme.colorScheme.error else com.bioos.ui.newui.BioTokens.Accent,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            com.bioos.ui.newui.BioButton("Zapisz ustawienia", {
                val base = configRepo.config.value
                val bpm = rhr.toIntOrNull()
                val min = z2Min.toIntOrNull()
                val max = z2Max.toIntOrNull()
                val gate = restGate.toIntOrNull()
                val alert = hrAlert.toIntOrNull()
                val adjustment = calAdj.trim().toIntOrNull()
                if (bpm == null || min == null || max == null || gate == null || alert == null ||
                    listOf(bpm, min, max, gate, alert).any { it <= 0 } || !DailyTargets.validAdjustment(calAdj)) {
                    savedBanner = "! Progi tętna wymagają dodatnich liczb całkowitych. Sprawdź zakres korekty kalorii lub pozostaw puste pole."
                } else if (min >= max) {
                    savedBanner = "! Górny próg zakresu cardio musi być wyższy od dolnego."
                } else {
                    configRepo.updateConfig(base.copy(restingBpm = bpm, zone2MinBpm = min, zone2MaxBpm = max,
                        strengthRestGateBpm = gate, hrAlertBpm = alert, calorieAdjustmentKcal = adjustment))
                    savedBanner = "Zapisano ustawienia tętna i kalorii."
                    (context.applicationContext as? BioOsApp)?.let { app -> scope.launch { app.calorieTargets.refresh() } }
                }
            }, Modifier.fillMaxWidth())
        }

        if (page != SettingsPage.HEART) {
            savedBanner?.let { banner ->
                val failed = banner.startsWith("!") || banner.contains("NIE")
                Text(banner, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }

        if (page == SettingsPage.BACKUP) com.bioos.ui.products.SettingsBackupSection()

        if (page == SettingsPage.APP && newUi != null) {
            com.bioos.ui.newui.AppInterfaceSettings(newUi, currentInjuries = profile.injuries)
        } else if (page == null) {
            if (newUi != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                com.bioos.ui.newui.ExperimentalSection(newUi)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            com.bioos.ui.about.AboutSection()
        }
    }
}
