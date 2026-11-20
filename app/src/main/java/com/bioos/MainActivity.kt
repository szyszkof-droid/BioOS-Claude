package com.bioos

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
import com.bioos.core.config.AiModelList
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
    }

    /** „Udostępnij” (ACTION_SEND text/plain): zapamiętujemy tekst/adres; ekran „Moje przepisy → Wklej link” go odbiera. Nic nie jest pobierane automatycznie. */
    private fun acceptShare(intent: android.content.Intent?, app: BioOsApp) {
        if (intent?.action != android.content.Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return
        intent.getStringExtra(android.content.Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { app.sharedRecipeText.value = it.take(4000) }
        intent.action = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as BioOsApp
        acceptShare(intent, app)
        (application as BioOsApp).prewarmMorphology()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BioOsRootApp(app)
            }
        }
    }
}

/** Bramka profilu: onboarding tylko gdy profil nie istnieje; reszta aplikacji dopiero po jego zapisaniu. */
@Composable
fun BioOsRootApp(app: BioOsApp) {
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
    var selectedTab by remember { mutableIntStateOf(0) }
    // udostępniony link/tekst z innej aplikacji: przechodzimy do Produkty → Moje przepisy → Wklej link
    val shared by app.sharedRecipeText.collectAsState()
    LaunchedEffect(shared) { if (shared != null) selectedTab = modules.size + 2 }
    LaunchedEffect(navTarget.value) {
        val id = navTarget.value ?: return@LaunchedEffect
        val idx = modules.indexOfFirst { it.id == id }
        when {
            idx >= 0 -> selectedTab = idx
            id == "settings" -> selectedTab = modules.size + 1
            id == "products" -> selectedTab = modules.size + 2
            id.startsWith("products:edit:") -> {
                var host: android.content.Context? = context
                while (host is android.content.ContextWrapper && host !is androidx.activity.ComponentActivity) host = host.baseContext
                (host as? androidx.activity.ComponentActivity)?.let { act ->
                    androidx.lifecycle.ViewModelProvider(act, com.bioos.data.products.ProductsViewModel.Factory(app.productRepository, app.productSearch, app.starterImport, app.communityImport, app.microFill, app.productsBackup))[com.bioos.data.products.ProductsViewModel::class.java]
                        .editById(id.removePrefix("products:edit:").toLongOrNull() ?: 0L)
                }
                selectedTab = modules.size + 2
            }
            id.startsWith("products:photos:") -> {
                // szybka akcja z czatu Kuchni przy nieznanym produkcie: sesja zdjęć etykiety z wpisaną nazwą
                com.bioos.ui.products.LabelPhotosRequests.request.value = com.bioos.ui.products.LabelStart(name = id.removePrefix("products:photos:"))
                selectedTab = modules.size + 2
            }
            id.startsWith("products:newname:") -> {
                // ekran Produkty od razu w formularzu nowego produktu z wpisaną nazwą (z karty „Brakujące produkty”)
                var host: android.content.Context? = context
                while (host is android.content.ContextWrapper && host !is androidx.activity.ComponentActivity) host = host.baseContext
                (host as? androidx.activity.ComponentActivity)?.let { act ->
                    androidx.lifecycle.ViewModelProvider(act, com.bioos.data.products.ProductsViewModel.Factory(app.productRepository, app.productSearch, app.starterImport, app.communityImport))[com.bioos.data.products.ProductsViewModel::class.java]
                        .newProductNamed(id.removePrefix("products:newname:"))
                }
                selectedTab = modules.size + 2
            }
            id.startsWith("products:new:") -> {
                // ekran Produkty od razu w formularzu nowego produktu z kodem kreskowym (ten sam ViewModel co na ekranie Produkty)
                var host: android.content.Context? = context
                while (host is android.content.ContextWrapper && host !is androidx.activity.ComponentActivity) host = host.baseContext
                (host as? androidx.activity.ComponentActivity)?.let { act ->
                    androidx.lifecycle.ViewModelProvider(act, com.bioos.data.products.ProductsViewModel.Factory(app.productRepository, app.productSearch, app.starterImport, app.communityImport))[com.bioos.data.products.ProductsViewModel::class.java]
                        .newProduct(id.removePrefix("products:new:"))
                }
                selectedTab = modules.size + 2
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
        topBar = {
            TopAppBar(
                title = {
                    val hrLabel = if (hr.isFresh()) "${hr.bpm} BPM" else hr.statusNote
                    Text("BIOGem PRO • H9: $hrLabel • ${if (steps.approximate) "~" else ""}${steps.stepsToday} kr.", style = MaterialTheme.typography.titleSmall)
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (hr.status == SensorStatus.DISCONNECTED || hr.status == SensorStatus.ERROR) {
                                bleGate {
                                    if (H9Control.start(context)) android.widget.Toast.makeText(context, "Łączę z H9. Pas nie ma pamięci — trzymaj telefon przy sobie.", android.widget.Toast.LENGTH_LONG).show()
                                }
                            } else {
                                H9Control.stop(context)
                                android.widget.Toast.makeText(context, "Rozłączono pas H9.", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) { Icon(btIcon, contentDescription = "Polar H9", tint = btTint) }

                    IconButton(onClick = { selectedTab = modules.size + 2 }) { Icon(Icons.Default.Inventory2, contentDescription = "Produkty") }
                    IconButton(onClick = { selectedTab = modules.size }) { Icon(Icons.Default.Psychology, contentDescription = "Trener AI") }
                    IconButton(onClick = { selectedTab = modules.size + 1 }) { Icon(Icons.Default.Settings, contentDescription = "Ustawienia") }
                }
            )
        },
        bottomBar = {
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
            com.bioos.ui.nav.BioBottomBar(navItems, selectedTab) { selectedTab = it }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when {
                selectedTab < modules.size -> modules[selectedTab].RenderScreen()
                selectedTab == modules.size -> AiCoachScreen(app.database.bioDao(), app.configRepository, app.profileRepository, app.calorieTargets, app.bodyRepository, app.eventBus, app.readinessRepository)
                selectedTab == modules.size + 2 -> com.bioos.ui.products.ProductsHubScreen(
                    products = { com.bioos.ui.products.ProductsScreen(app.productRepository, app.configRepository, app.productSearch, app.starterImport, app.communityImport, app.microFill, app.productsBackup, app.dishService) },
                    deps = com.bioos.ui.dishes.DishUiDeps(app.dishLibrary, app.dishService, app.productRepository, app.recipeImport, app.recipeKitchen, app.recipeService, app.productCatalog, { app.configRepository }, app.recipeLink, app.sharedRecipeText, app.choiceMemory, app.ingredientIndex.state) { convId -> app.kitchenOpenRequest.value = convId; navTarget.value = "kitchen" }
                )
                else -> SettingsScreen(app.configRepository, app.profileRepository, app.productSearch)
            }
        }
    }
}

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

    var question by remember { mutableStateOf("Ocen moje tempo przyrostu masy/obwodow, tetno spoczynkowe, regeneracje HRR60 na silowni i dzisiejsza diete. Co korygujemy?") }
    var jsonPreview by remember { mutableStateOf("") }
    var aiReply by remember { mutableStateOf("Kliknij Przygotuj podglad danych, aby sprawdzic pelny raport przed wyslaniem.") }
    var loading by remember { mutableStateOf(false) }

    val activeModel = config.activeModelName()

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Glowny Trener BIOGem AI (${config.aiProvider.displayName}: ${activeModel.ifBlank { "model nie wybrany — Ustawienia" }})", style = MaterialTheme.typography.titleLarge)
        var showAiData by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { showAiData = !showAiData }, modifier = Modifier.fillMaxWidth()) { Text(if (showAiData) "Ukryj: jakie dane idą do AI" else "Jakie dane idą do AI?") }
        if (showAiData) AiDataDisclosure(config, hasPrimaryKey = configRepo.getApiKey(config.aiProvider).isNotBlank(), hasBackupGroqKey = configRepo.getApiKey(AiProvider.GROQ).isNotBlank())
        OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("Pytanie / cel konsultacji") }, modifier = Modifier.fillMaxWidth())

        Button(
            onClick = { scope.launch { jsonPreview = AiPayloadBuilder.buildSanitizedJson(
                    dao, config, profile,
                    DailyTargets.forToday(profile, calorieDecision, steps.stepsToday, config.calorieAdjustmentKcal).kcal,
                    steps.stepsToday, hr.rhythmJumpsCount,
                    measurements = bodyRepository.measurements.value, weights = profileRepo.weights.value,
                    morning = readiness.records.value
                ) } },
            modifier = Modifier.fillMaxWidth()
        ) { Text("1. Przygotuj podglad danych (Cialo + Dieta + Sila + Sen)") }

        if (jsonPreview.isNotEmpty()) {
            OutlinedTextField(value = jsonPreview, onValueChange = { jsonPreview = it }, label = { Text("Podglad JSON") }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 260.dp))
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
fun SettingsScreen(configRepo: ConfigRepository, profileRepo: ProfileRepository, productSearch: com.bioos.data.products.ProductSearchService? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by configRepo.config.collectAsState()
    val profile = profileRepo.collectProfile() ?: return
    val aiBridge = remember { AiBridge.create(configRepo) }
    val ttsTester = remember { VoiceCueHelper(context) }
    var ttsNote by remember { mutableStateOf("Sprawdzanie silnika mowy...") }
    var plVoices by remember { mutableStateOf<List<String>>(emptyList()) }

    DisposableEffect(Unit) { onDispose { ttsTester.shutdown() } }
    LaunchedEffect(Unit) {
        delay(800L)
        ttsNote = ttsTester.engineStatusNote
        plVoices = ttsTester.getAvailablePolishVoices().map { it.name }
    }

    var rhr by remember(config) { mutableStateOf(config.restingBpm.toString()) }
    var calAdj by remember(config) { mutableStateOf(config.calorieAdjustmentKcal?.toString() ?: "") }
    var z2Min by remember(config) { mutableStateOf(config.zone2MinBpm.toString()) }
    var z2Max by remember(config) { mutableStateOf(config.zone2MaxBpm.toString()) }
    var restGate by remember(config) { mutableStateOf(config.strengthRestGateBpm.toString()) }
    var hrAlert by remember(config) { mutableStateOf(config.hrAlertBpm.toString()) }
    var voiceEnabled by remember(config) { mutableStateOf(config.voicePromptsEnabled) }


    var provider by remember(config) { mutableStateOf(config.aiProvider) }
    var geminiModel by remember(config) { mutableStateOf(config.geminiModel) }
    var groqModel by remember(config) { mutableStateOf(config.groqModel) }
    var openAiModel by remember(config) { mutableStateOf(config.openAiModel) }
    // listy modeli wpisuje użytkownik (po jednej na dostawcę); zapis razem z resztą ustawień
    var modelLists by remember(config) { mutableStateOf(AiProvider.entries.associateWith { config.modelsFor(it) }) }
    // osobna lista modeli głosowych (Live/Realtime) — czat tekstowy z niej nie korzysta
    var voiceLists by remember(config) { mutableStateOf(AiProvider.entries.associateWith { config.voiceModelsFor(it) }) }
    var voiceSel by remember(config) { mutableStateOf(AiProvider.entries.associateWith { config.voiceModelFor(it) }) }
    var recipeSel by remember(config) { mutableStateOf(AiProvider.entries.associateWith { config.recipeModelChoice(it) }) }
    var fetchedModels by remember { mutableStateOf<com.bioos.core.ai.ModelCatalog.Fetched?>(null) }
    var fetchingModels by remember { mutableStateOf(false) }
    var fetchReport by remember { mutableStateOf<com.bioos.core.ai.TestReport?>(null) }
    var keyNote by remember { mutableStateOf<String?>(null) }

    var geminiKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.GEMINI)) }
    var groqKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.GROQ)) }
    var openAiKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.OPENAI)) }
    var showKeys by remember { mutableStateOf(false) }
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

    var testingAi by remember { mutableStateOf(false) }
    var aiReport by remember { mutableStateOf<com.bioos.core.ai.TestReport?>(null) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ustawienia BIOGem PRO", style = MaterialTheme.typography.titleLarge)

        ProfileSettingsSection(
            draft = profileDraft,
            errors = profileErrors,
            saving = savingProfile,
            message = profileMessage,
            onDraftChange = { profileDraft = it; profileMessage = null },
            onSave = { scope.launch { saveProfileDraft() } }
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Tetno i kalorie", style = MaterialTheme.typography.titleMedium)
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
            OutlinedTextField(value = hrAlert, onValueChange = { hrAlert = it }, label = { Text("Alert tetna BPM") }, modifier = Modifier.weight(1f))
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Lektor Glosowy PL:", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it })
                    Text("Wlacz komunikaty glosowe i wibracje")
                }
                Text(ttsNote, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA))
                if (plVoices.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        plVoices.take(8).forEach { vName ->
                            AssistChip(onClick = { ttsTester.selectPolishVoice(vName); ttsNote = ttsTester.engineStatusNote; ttsTester.testSpeakNow() }, label = { Text(vName.takeLast(14)) })
                        }
                    }
                }
                Button(onClick = { ttsTester.testSpeakNow() }, modifier = Modifier.fillMaxWidth()) { Text("Testuj polski glos") }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        com.bioos.ui.dishes.ChoiceMemorySettings((context.applicationContext as BioOsApp).choiceMemory)

        if (profile.sex != null) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            com.bioos.ui.nutrition.MicroHighlightSettings((context.applicationContext as BioOsApp).microHighlight, profile.sex!!)
        }

        if (com.bioos.domain.cycle.CycleAvailability.availableFor(profile.sex)) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            com.bioos.ui.cycle.CycleSection((context.applicationContext as BioOsApp).cycleRepository)
        }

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

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Silnik AI (Groq Darmowy / Gemini / OpenAI)", style = MaterialTheme.typography.titleMedium)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AiProvider.entries.forEach { p ->
                FilterChip(selected = provider == p, onClick = { provider = p; fetchedModels = null; fetchReport = null; aiReport = null }, label = { Text(p.displayName) })
            }
        }

        val selectedModel = when (provider) {
            AiProvider.GEMINI -> geminiModel
            AiProvider.GROQ -> groqModel
            AiProvider.OPENAI -> openAiModel
        }
        ModelListEditor(
            providerName = provider.displayName,
            models = modelLists[provider].orEmpty(),
            selected = selectedModel,
            onVoiceModelEntered = { name ->
                val cur = voiceLists[provider].orEmpty()
                if (cur.none { it.equals(name, true) }) voiceLists = voiceLists + (provider to (cur + name))
            },
            onChange = { list, sel ->
                modelLists = modelLists + (provider to list)
                when (provider) {
                    AiProvider.GEMINI -> geminiModel = sel
                    AiProvider.GROQ -> groqModel = sel
                    AiProvider.OPENAI -> openAiModel = sel
                }
            }
        )
        // Lista modeli z konta: filtr do zwykłego czatu tekstowego; nazwy pochodzą od dostawcy
        val curKey = when (provider) { AiProvider.GEMINI -> geminiKey; AiProvider.GROQ -> groqKey; AiProvider.OPENAI -> openAiKey }
        OutlinedButton(
            onClick = {
                fetchingModels = true; fetchReport = null
                scope.launch {
                    aiBridge.fetchModels(provider, curKey).fold(
                        onSuccess = { fetchedModels = it },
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
                f, modelLists[provider].orEmpty(), selectedModel,
                onPick = { name ->
                    val cur = modelLists[provider].orEmpty()
                    modelLists = modelLists + (provider to (if (name in cur) cur else cur + name))
                    when (provider) {
                        AiProvider.GEMINI -> geminiModel = name
                        AiProvider.GROQ -> groqModel = name
                        AiProvider.OPENAI -> openAiModel = name
                    }
                },
                onDismiss = { fetchedModels = null }
            )
        }
        com.bioos.ui.ai.RecipeModelPicker(
            providerName = provider.displayName, models = modelLists[provider].orEmpty(), chatModel = selectedModel,
            selected = recipeSel[provider].orEmpty().takeIf { it in modelLists[provider].orEmpty() } ?: "",
            onSelect = { recipeSel = recipeSel + (provider to it) }
        )
        ModelListEditor(
            providerName = provider.displayName,
            models = voiceLists[provider].orEmpty(),
            selected = voiceSel[provider].orEmpty(),
            voiceList = true,
            onChange = { list, sel ->
                voiceLists = voiceLists + (provider to list)
                voiceSel = voiceSel + (provider to AiModelList.normalizeSelection(sel, list))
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
                value = value, onValueChange = { set(cleanKey(it)) }, label = { Text(label) }, singleLine = true,
                visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(),
                supportingText = com.bioos.core.ai.ApiKeyCheck.warning(p, value)?.let { w -> { Text(w, color = Color(0xFFFACC15)) } },
                modifier = Modifier.fillMaxWidth()
            )
        }
        keyField(groqKey, AiProvider.GROQ, "Klucz Groq API (Darmowy: gsk_... — działa też jako zapas)") { groqKey = it }
        keyField(geminiKey, AiProvider.GEMINI, "Klucz Google Gemini API (AIza...)") { geminiKey = it }
        keyField(openAiKey, AiProvider.OPENAI, "Klucz OpenAI API (sk-...)") { openAiKey = it }
        keyNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15)) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = showKeys, onCheckedChange = { showKeys = it })
            Text("Pokaz klucze i hasla")
        }

        OutlinedButton(
            onClick = {
                testingAi = true
                val selModel = when (provider) {
                    AiProvider.GEMINI -> geminiModel
                    AiProvider.GROQ -> groqModel
                    AiProvider.OPENAI -> openAiModel
                }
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

        Button(
            onClick = {
                scope.launch {
                    // Ten przycisk wcześniej NIE zapisywał profilu, a pisał „Zapisano i przeliczono cele!”.
                    // Teraz najpierw zapisuje niezapisane zmiany profilu, a dopiero potem resztę ustawień.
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
                        voicePromptsEnabled = voiceEnabled,
                        aiProvider = provider,
                        geminiModel = AiModelList.normalizeSelection(geminiModel, modelLists[AiProvider.GEMINI].orEmpty()),
                        groqModel = AiModelList.normalizeSelection(groqModel, modelLists[AiProvider.GROQ].orEmpty()),
                        openAiModel = AiModelList.normalizeSelection(openAiModel, modelLists[AiProvider.OPENAI].orEmpty()),
                        modelLists = modelLists,
                        voiceModelLists = voiceLists,
                        recipeModels = AiProvider.entries.associateWith { p -> recipeSel[p].orEmpty().takeIf { it in modelLists[p].orEmpty() } ?: "" },
                        voiceModels = AiProvider.entries.associateWith { AiModelList.normalizeSelection(voiceSel[it].orEmpty(), voiceLists[it].orEmpty()) }
                    )
                    configRepo.updateConfig(updated)
                    configRepo.saveApiKey(AiProvider.GEMINI, geminiKey)
                    configRepo.saveApiKey(AiProvider.GROQ, groqKey)
                    configRepo.saveApiKey(AiProvider.OPENAI, openAiKey)
                    savedBanner = if (profileNotSaved) {
                        "Ustawienia zapisane, ale PROFIL NIE został zapisany — zobacz komunikat w sekcji Profil."
                    } else {
                        "Zapisano ustawienia" + if (profileDirty) " i profil, cele przeliczone." else "."
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Zapisz ustawienia BIOGem PRO (razem z profilem)") }

        savedBanner?.let { banner ->
            val failed = banner.contains("NIE")
            Text(banner, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        com.bioos.ui.about.AboutSection()
    }
}