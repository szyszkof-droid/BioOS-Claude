package com.bioos

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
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
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bioos.core.ai.AiBridge
import com.bioos.core.ai.AiPayloadBuilder
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.SensorStatus
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.ModuleRegistry
import com.bioos.data.db.BioDao
import com.bioos.sensors.BioForegroundService
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as BioOsApp
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BioOsRootApp(app)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BioOsRootApp(app: BioOsApp) {
    val context = LocalContext.current
    val modules = remember {
        ModuleRegistry.createModules().onEach {
            it.bind(app.eventBus, app.database.bioDao(), app.configRepository)
        }
    }
    val hr by app.eventBus.heartRate.collectAsState()
    val steps by app.eventBus.steps.collectAsState()
    val cam by app.eventBus.cameraMotion.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }

    val requiredPermissions = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(Manifest.permission.ACTIVITY_RECOGNITION)
            add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.RECORD_AUDIO); add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        ContextCompat.startForegroundService(context, Intent(context, BioForegroundService::class.java))
    }

    LaunchedEffect(Unit) { permissionLauncher.launch(requiredPermissions) }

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
                    Text("BIOGem PRO • H9: $hrLabel • ${steps.stepsToday} kr.", style = MaterialTheme.typography.titleSmall)
                },
                actions = {
                    IconButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_ASSIST).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK })
                            }.onFailure {
                                val bardIntent = Intent().apply {
                                    component = ComponentName("com.google.android.apps.bard", "com.google.android.apps.bard.shellapp.BardEntryPointActivity")
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                runCatching { context.startActivity(bardIntent) }
                            }
                        }
                    ) { Icon(Icons.Default.Mic, contentDescription = "Gemini Voice") }

                    IconButton(
                        onClick = {
                            val action = if (hr.status == SensorStatus.DISCONNECTED || hr.status == SensorStatus.ERROR) BioForegroundService.ACTION_START_BLE else BioForegroundService.ACTION_STOP_BLE
                            ContextCompat.startForegroundService(context, Intent(context, BioForegroundService::class.java).apply { this.action = action })
                        }
                    ) { Icon(btIcon, contentDescription = "Polar H9", tint = btTint) }

                    IconButton(onClick = {
                        val camAct = if (cam.status == SensorStatus.LIVE || cam.status == SensorStatus.CONNECTING) BioForegroundService.ACTION_STOP_CAMERA else BioForegroundService.ACTION_START_CAMERA
                        ContextCompat.startForegroundService(context, Intent(context, BioForegroundService::class.java).apply { action = camAct })
                    }) {
                        val camOn = cam.status == SensorStatus.LIVE || cam.status == SensorStatus.CONNECTING
                        Icon(if (camOn) Icons.Default.Videocam else Icons.Default.VideocamOff, contentDescription = "Kamera Tapo", tint = if (cam.status == SensorStatus.LIVE) Color(0xFF4ADE80) else if (cam.status == SensorStatus.CONNECTING) Color(0xFFFACC15) else Color(0xFF9CA3AF))
                    }
                    IconButton(onClick = { selectedTab = modules.size }) { Icon(Icons.Default.Psychology, contentDescription = "Trener AI") }
                    IconButton(onClick = { selectedTab = modules.size + 1 }) { Icon(Icons.Default.Settings, contentDescription = "Ustawienia") }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                modules.forEachIndexed { idx, mod ->
                    val icon = when (mod.id) {
                        "strength" -> Icons.Default.FitnessCenter
                        "cardio_gps" -> Icons.AutoMirrored.Filled.DirectionsRun
                        "nutrition" -> Icons.Default.Restaurant
                        "body_eval" -> Icons.Default.MonitorWeight
                        else -> Icons.Default.NightsStay
                    }
                    NavigationBarItem(selected = selectedTab == idx, onClick = { selectedTab = idx }, icon = { Icon(icon, contentDescription = mod.title) }, label = { Text(mod.title) })
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when {
                selectedTab < modules.size -> modules[selectedTab].RenderScreen()
                selectedTab == modules.size -> AiCoachScreen(app.database.bioDao(), app.configRepository, app.eventBus)
                else -> SettingsScreen(app.configRepository)
            }
        }
    }
}

@Composable
fun AiCoachScreen(dao: BioDao, configRepo: ConfigRepository, bus: BioEventBus) {
    val scope = rememberCoroutineScope()
    val config by configRepo.config.collectAsState()
    val steps by bus.steps.collectAsState()
    val hr by bus.heartRate.collectAsState()
    val bridge = remember { AiBridge() }

    var question by remember { mutableStateOf("Ocen moje tempo przyrostu masy/obwodow, tetno spoczynkowe, regeneracje HRR60 na silowni i dzisiejsza diete. Co korygujemy?") }
    var jsonPreview by remember { mutableStateOf("") }
    var aiReply by remember { mutableStateOf("Kliknij Przygotuj podglad danych, aby sprawdzic pelny raport przed wyslaniem.") }
    var loading by remember { mutableStateOf(false) }

    val activeModel = config.activeModelName()

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Glowny Trener BIOGem AI (${config.aiProvider.displayName}: $activeModel)", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("Pytanie / cel konsultacji") }, modifier = Modifier.fillMaxWidth())

        Button(
            onClick = { scope.launch { jsonPreview = AiPayloadBuilder.buildSanitizedJson(dao, config, steps.stepsToday, hr.rhythmJumpsCount) } },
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
fun SettingsScreen(configRepo: ConfigRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by configRepo.config.collectAsState()
    val aiBridge = remember { AiBridge() }
    val ttsTester = remember { VoiceCueHelper(context) }
    var ttsNote by remember { mutableStateOf("Sprawdzanie silnika mowy...") }
    var plVoices by remember { mutableStateOf<List<String>>(emptyList()) }

    DisposableEffect(Unit) { onDispose { ttsTester.shutdown() } }
    LaunchedEffect(Unit) {
        delay(800L)
        ttsNote = ttsTester.engineStatusNote
        plVoices = ttsTester.getAvailablePolishVoices().map { it.name }
    }

    val geminiPresets = remember { listOf("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-2.5-flash") }
    val groqPresets = remember { listOf("meta-llama/llama-4-scout-17b-16e-instruct", "llama-3.3-70b-versatile", "qwen/qwen3.8-27b") }
    val openAiPresets = remember { listOf("gpt-6-luna", "gpt-5-mini", "gpt-4o") }

    var height by remember(config) { mutableStateOf(config.heightCm.toString()) }
    var age by remember(config) { mutableStateOf(config.ageYears.toString()) }
    var weight by remember(config) { mutableStateOf(config.currentWeightKg.toString()) }
    var targetWeight by remember(config) { mutableStateOf(config.targetWeightKg.toString()) }
    var rhr by remember(config) { mutableStateOf(config.restingBpm.toString()) }
    var calAdj by remember(config) { mutableStateOf(config.calorieAdjustmentKcal.toString()) }
    var z2Min by remember(config) { mutableStateOf(config.zone2MinBpm.toString()) }
    var z2Max by remember(config) { mutableStateOf(config.zone2MaxBpm.toString()) }
    var restGate by remember(config) { mutableStateOf(config.strengthRestGateBpm.toString()) }
    var hrAlert by remember(config) { mutableStateOf(config.hrAlertBpm.toString()) }
    var voiceEnabled by remember(config) { mutableStateOf(config.voicePromptsEnabled) }
    var snoreDbfs by remember(config) { mutableStateOf(config.snoreThresholdDbfs.toString()) }

    var tapoIp by remember(config) { mutableStateOf(config.tapoCameraIp) }
    var tapoUser by remember(config) { mutableStateOf(config.tapoRtspUser) }
    var tapoPass by remember(config) { mutableStateOf(config.tapoRtspPass) }

    var provider by remember(config) { mutableStateOf(config.aiProvider) }
    var geminiModel by remember(config) { mutableStateOf(config.geminiModel) }
    var groqModel by remember(config) { mutableStateOf(config.groqModel) }
    var openAiModel by remember(config) { mutableStateOf(config.openAiModel) }

    var geminiKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.GEMINI)) }
    var groqKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.GROQ)) }
    var openAiKey by remember { mutableStateOf(configRepo.getApiKey(AiProvider.OPENAI)) }
    var showKeys by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }

    var testingAi by remember { mutableStateOf(false) }
    var aiTestResult by remember { mutableStateOf("") }
    var aiTestSuccess by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ustawienia BIOGem PRO", style = MaterialTheme.typography.titleLarge)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = height, onValueChange = { height = it }, label = { Text("Wzrost (cm)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = age, onValueChange = { age = it }, label = { Text("Wiek") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = rhr, onValueChange = { rhr = it }, label = { Text("Spoczynkowe BPM") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = weight, onValueChange = { weight = it }, label = { Text("Waga (kg)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = targetWeight, onValueChange = { targetWeight = it }, label = { Text("Cel (kg)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = calAdj, onValueChange = { calAdj = it }, label = { Text("Nadwyzka kcal") }, modifier = Modifier.weight(1f))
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

        OutlinedTextField(value = snoreDbfs, onValueChange = { snoreDbfs = it }, label = { Text("Prog audio snu (dBFS, np. -34)") }, modifier = Modifier.fillMaxWidth())

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Kamera Tapo C260 (RTSP)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = tapoIp, onValueChange = { tapoIp = it }, label = { Text("IP kamery (np. 192.168.1.50)") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = tapoUser, onValueChange = { tapoUser = it }, label = { Text("Login Konta Kamery Tapo") }, modifier = Modifier.weight(1f))
            OutlinedTextField(value = tapoPass, onValueChange = { tapoPass = it }, label = { Text("Haslo Konta Kamery") }, visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.weight(1f))
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text("Silnik AI (Groq Darmowy / Gemini / OpenAI)", style = MaterialTheme.typography.titleMedium)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AiProvider.entries.forEach { p ->
                FilterChip(selected = provider == p, onClick = { provider = p }, label = { Text(p.displayName) })
            }
        }

        val presets = when (provider) {
            AiProvider.GEMINI -> geminiPresets
            AiProvider.GROQ -> groqPresets
            AiProvider.OPENAI -> openAiPresets
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { m ->
                val isSel = when (provider) {
                    AiProvider.GEMINI -> geminiModel == m
                    AiProvider.GROQ -> groqModel == m
                    AiProvider.OPENAI -> openAiModel == m
                }
                FilterChip(
                    selected = isSel,
                    onClick = {
                        when (provider) {
                            AiProvider.GEMINI -> geminiModel = m
                            AiProvider.GROQ -> groqModel = m
                            AiProvider.OPENAI -> openAiModel = m
                        }
                    },
                    label = { Text(m.substringAfterLast("/")) }
                )
            }
        }

        OutlinedTextField(value = groqKey, onValueChange = { groqKey = it }, label = { Text("Klucz Groq API (Darmowy: gsk_... — dziala tez jako Backup!)") }, visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = geminiKey, onValueChange = { geminiKey = it }, label = { Text("Klucz Google Gemini API (AIza...)") }, visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = openAiKey, onValueChange = { openAiKey = it }, label = { Text("Klucz OpenAI API (sk-...)") }, visualTransformation = if (showKeys) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())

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
                    val res = aiBridge.testConnection(provider, selModel, selKey)
                    res.onSuccess { aiTestSuccess = true; aiTestResult = it }.onFailure { aiTestSuccess = false; aiTestResult = "Blad: ${it.message}" }
                    testingAi = false
                }
            },
            enabled = !testingAi, modifier = Modifier.fillMaxWidth()
        ) { Text(if (testingAi) "Sprawdzam polaczenie..." else "Testuj polaczenie i klucz AI teraz") }

        if (aiTestResult.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(aiTestResult, color = if (aiTestSuccess) Color(0xFF4ADE80) else Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
            }
        }

        Button(
            onClick = {
                val updated = config.copy(
                    heightCm = height.toIntOrNull() ?: config.heightCm,
                    ageYears = age.toIntOrNull() ?: config.ageYears,
                    restingBpm = rhr.toIntOrNull() ?: config.restingBpm,
                    currentWeightKg = weight.replace(",", ".").toFloatOrNull() ?: config.currentWeightKg,
                    targetWeightKg = targetWeight.replace(",", ".").toFloatOrNull() ?: config.targetWeightKg,
                    calorieAdjustmentKcal = calAdj.toIntOrNull() ?: config.calorieAdjustmentKcal,
                    zone2MinBpm = z2Min.toIntOrNull() ?: config.zone2MinBpm,
                    zone2MaxBpm = z2Max.toIntOrNull() ?: config.zone2MaxBpm,
                    strengthRestGateBpm = restGate.toIntOrNull() ?: config.strengthRestGateBpm,
                    hrAlertBpm = hrAlert.toIntOrNull() ?: config.hrAlertBpm,
                    voicePromptsEnabled = voiceEnabled,
                    snoreThresholdDbfs = snoreDbfs.replace(",", ".").toDoubleOrNull() ?: config.snoreThresholdDbfs,
                    tapoCameraIp = tapoIp,
                    tapoRtspUser = tapoUser,
                    tapoRtspPass = tapoPass,
                    aiProvider = provider,
                    geminiModel = geminiModel.ifBlank { "gemini-3.8-flash" },
                    groqModel = groqModel.ifBlank { "meta-llama/llama-4-scout-17b-16e-instruct" },
                    openAiModel = openAiModel.ifBlank { "gpt-6-luna" }
                )
                configRepo.updateConfig(updated)
                configRepo.saveApiKey(AiProvider.GEMINI, geminiKey)
                configRepo.saveApiKey(AiProvider.GROQ, groqKey)
                configRepo.saveApiKey(AiProvider.OPENAI, openAiKey)
                savedBanner = true
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Zapisz ustawienia BIOGem PRO") }

        if (savedBanner) {
            Text("Zapisano i przeliczono cele!", color = MaterialTheme.colorScheme.primary)
        }
    }
}