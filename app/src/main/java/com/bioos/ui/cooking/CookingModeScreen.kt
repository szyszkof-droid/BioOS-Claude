package com.bioos.ui.cooking

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.BioOsApp
import com.bioos.core.log.BioLog
import com.bioos.data.voice.AudioRecordCapture
import com.bioos.domain.cooking.CookingCommand
import com.bioos.domain.cooking.CookingController
import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.cooking.CookingVoiceSession
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.SttChoice
import com.bioos.domain.voice.SttSelection
import com.bioos.domain.voice.VadParams
import com.bioos.reminder.CookingTimers
import com.bioos.sensors.PolishSpeechState
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.products.ScannerChrome
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Tryb gotowania przepisu:
 *  - ekran 0 (start): pełna lista składników z przeliczaniem porcji i odhaczaniem przed krokiem 1;
 *  - powrót do listy składników 1 kliknięciem z dowolnego kroku i powrót na ten sam krok bez utraty postępu ani minutników;
 *  - czytanie kroków na głos (polski lektor TTS) + opcjonalna obsługa głosowa (dalej, wstecz, powtórz, składniki, minutnik).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CookingModeScreen(recipe: RecipeSnapshot, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? BioOsApp }
    val voiceCue = remember(app) { app?.voiceCue }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val controller = rememberSaveable(recipe, saver = controllerSaver(recipe)) { CookingController(recipe) }
    var version by remember { mutableStateOf(0) }            // wymusza odświeżenie po poleceniu
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var message by remember { mutableStateOf<String?>(null) }
    var choosingTimer by remember(recipe) { mutableStateOf(false) }
    var messageIsError by remember { mutableStateOf(false) }

    // ekran 0 = lista składników przed krokiem 1 (jeśli przepis ma składniki); po kliknięciu „Zacznij gotować” przechodzimy do kroku 1
    var viewingIngredients by rememberSaveable(recipe) { mutableStateOf(recipe.ingredients.isNotEmpty()) }
    var startedCooking by rememberSaveable(recipe) { mutableStateOf(recipe.ingredients.isEmpty()) }
    var checkedIngredients by rememberSaveable(recipe, stateSaver = androidx.compose.runtime.saveable.Saver<Set<Int>, IntArray>(
        save = { it.toIntArray() }, restore = { it.toSet() }
    )) { mutableStateOf(setOf<Int>()) }

    // czytanie kroków (TTS) + sterowanie głosem
    val speechState by (voiceCue?.polishSpeechState ?: remember { MutableStateFlow(PolishSpeechState.FAILED) }).collectAsState()
    var readAloud by rememberSaveable(recipe) { mutableStateOf(true) }
    var voiceControlOn by remember(recipe) { mutableStateOf(false) }
    var askVoiceConsent by remember(recipe) { mutableStateOf<com.bioos.data.voice.VoiceSettingsStore.ConsentRequest?>(null) }
    var voiceStatus by remember(recipe) { mutableStateOf<String?>(null) }
    var micSpeaking by remember(recipe) { mutableStateOf(false) }
    var micBusy by remember(recipe) { mutableStateOf(false) }
    var ttsSpeaking by remember(recipe) { mutableStateOf(false) }
    val capture = remember(context, recipe) { AudioRecordCapture(context) }
    val session = remember(recipe) { CookingVoiceSession() }
    val pending = remember(session) { mutableStateListOf<CookingVoiceSession.Delivery>() }
    var voiceGrant by remember(session) { mutableStateOf<com.bioos.data.voice.VoiceSettingsStore.ConsentRequest?>(null) }

    fun stopListening() {
        session.stop()
        pending.clear()
        voiceControlOn = false
        voiceGrant = null
        micBusy = false
        micSpeaking = false
        voiceStatus = null
        capture.stop()
    }

    LaunchedEffect(session, app) {
        val store = app?.voiceSettings ?: return@LaunchedEffect
        store.state.collect {
            val grant = voiceGrant
            if (grant != null && !store.permits(grant.source, grant.epoch)) stopListening()
        }
    }

    // Identyfikatory systemowe należą do jednego otwarcia przepisu.
    val alarmBase = rememberSaveable(recipe) { kotlin.random.Random.nextInt(1, 1_000_000_000) }
    val timerActions = remember(context, controller, alarmBase) {
        CookingTimers.forRecipe(context, alarmBase, controller)
    }
    fun alarm(id: Int) = alarmBase + id
    var exitQuestion by rememberSaveable(recipe) { mutableStateOf(false) }
    var controlsLocked by rememberSaveable(recipe) { mutableStateOf(false) }
    var finished by remember(recipe) { mutableStateOf(false) }
    fun finish() {
        if (finished) return
        finished = true
        controller.timers.forEach { CookingTimers.cancel(context, alarm(it.id)) }
        onClose()
    }
    fun requestClose() {
        stopListening()
        session.interruptReading()
        ttsSpeaking = false
        voiceCue?.stopSpeaking()
        if (controller.timers.any { !it.isDone(System.currentTimeMillis()) }) exitQuestion = true else finish()
    }
    if (exitQuestion) AlertDialog(
        onDismissRequest = { exitQuestion = false },
        title = { Text("Zakończyć gotowanie i wyłączyć minutniki?") },
        text = { Text("Liczba aktywnych minutników · ${controller.timers.size}. Po zakończeniu nie zadzwonią.") },
        confirmButton = { TextButton(onClick = { exitQuestion = false; finish() }) { Text("Wyłącz i zakończ") } },
        dismissButton = { TextButton(onClick = { exitQuestion = false }) { Text("Gotuj dalej") } }
    )
    val stepScroll = rememberScrollState()
    val ingredientsScroll = rememberScrollState()

    fun setInfo(text: String?, isError: Boolean = false) {
        choosingTimer = false
        message = text
        messageIsError = isError
    }

    // Jeśli użytkownik zajrzał do składników w trakcie kroku, systemowy „Wstecz” wraca najpierw do bieżącego kroku
    BackHandler {
        if (controlsLocked) return@BackHandler
        if (viewingIngredients && startedCooking) {
            viewingIngredients = false
        } else {
            requestClose()
        }
    }

    // pełny ekran + brak wygaszania + sprzątanie minutników, lektora i mikrofonu przy wyjściu
    DisposableEffect(session) {
        view.keepScreenOn = true
        ScannerChrome.open.value = true
        onDispose {
            view.keepScreenOn = false
            ScannerChrome.open.value = false
            session.dispose()
            capture.stop()
            voiceCue?.stopSpeaking()
            // Odtworzenie aktywności nie oznacza rezygnacji z minutników.
        }
    }

    fun startVoiceMic() {
        val bioApp = app ?: return
        if (session.disposed || !voiceControlOn || ttsSpeaking || exitQuestion || finished) return
        val grant = voiceGrant ?: return
        val s = bioApp.voiceSettings.state.value
        if (!bioApp.voiceSettings.permits(grant.source, grant.epoch)) {
            stopListening()
            setInfo("Sprawdź zgodę w ustawieniach głosu.", true)
            return
        }
        val vad = VadParams.forSettings(s.silenceMs, s.sensitivity)
        val listen = session.listen { bioApp.voiceSettings.permits(grant.source, grant.epoch) }
        val router = bioApp.routerFor(grant.epoch, listen::current)
        val receive = listen.bindCapture(controller) { ev, timerTarget ->
            scope.launch(Dispatchers.Main) {
                if (!listen.current()) return@launch
                when (ev) {
                    CaptureEvent.Ready -> voiceStatus = "Słucham poleceń (dalej, wstecz, powtórz, składniki, minutnik…)"
                    CaptureEvent.SpeechStarted -> {
                        micSpeaking = true
                        voiceStatus = "Słyszę polecenie…"
                    }
                    is CaptureEvent.SpeechEnded -> {
                        micSpeaking = false
                        if (voiceControlOn) voiceStatus = "Przetwarzam polecenie…"
                    }
                    is CaptureEvent.Lost -> {
                        stopListening()
                        setInfo("Mikrofon został przerwany (${ev.reason}). Włącz ponownie „Głos”, jeśli chcesz sterować głosem.", true)
                    }
                    is CaptureEvent.Segment -> {
                        listen.processVoiceClip(
                            router, ev.clip, normalizeLevel = s.normalizeLevel,
                            timerTarget = timerTarget,
                            onBusy = { micBusy = it },
                            onStatus = { voiceStatus = it },
                            onError = { setInfo(it, true) },
                            onConfigFailure = ::stopListening,
                            onAction = {
                                voiceStatus = "Usłyszano: „${it.transcript}”"
                                pending.add(it)
                            }
                        )
                    }
                    else -> Unit
                }
            }
        }
        val refused = capture.startSegments(vad, s.audioSource, receive)
        if (refused != null) {
            stopListening()
            setInfo("Nie można włączyć mikrofonu ($refused).", true)
        }
    }

    fun speakText(text: String) {
        val cue = voiceCue ?: return
        if (speechState != PolishSpeechState.AVAILABLE) return
        val reading = session.reading()
        if (voiceControlOn) {
            pending.clear()
            micBusy = false
            micSpeaking = false
            capture.stop()
        }
        ttsSpeaking = true
        cue.speakReply(
            message = text,
            onStart = {},
            onDone = {
                scope.launch(Dispatchers.Main) {
                    if (!session.finishReading(reading)) return@launch
                    ttsSpeaking = false
                    if (voiceControlOn) startVoiceMic()
                }
            }
        )
    }

    fun pauseReading() {
        readAloud = false
        session.interruptReading()
        voiceCue?.stopSpeaking()
        if (ttsSpeaking) {
            ttsSpeaking = false
            if (voiceControlOn) startVoiceMic()
        }
    }

    fun speakCurrentStep() {
        val step = controller.currentStep ?: return
        speakText("Krok ${controller.stepIndex + 1} z ${controller.stepCount}. $step")
    }

    var lastSpokenStep by rememberSaveable(recipe) { androidx.compose.runtime.mutableIntStateOf(-1) }
    LaunchedEffect(controller, controller.stepIndex, viewingIngredients) {
        if (viewingIngredients) lastSpokenStep = -1
        else if (lastSpokenStep != controller.stepIndex && !exitQuestion) {
            lastSpokenStep = controller.stepIndex
            stepScroll.scrollTo(0)
            if (readAloud && controller.stepCount > 0) speakCurrentStep()
        }
    }

    LaunchedEffect(controller) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            controller.collectFinished().forEach { t ->
                val doneMsg = "${t.label}: czas minął."
                setInfo(doneMsg, false)
                if (readAloud) speakText(doneMsg)
                version++
            }
        }
    }

    fun showTimerEvent(event: com.bioos.domain.cooking.CookingEvent) {
        setInfo(event.speech, !event.ok)
        version++
        if (readAloud && event.speech.isNotBlank()) speakText(event.speech)
    }

    fun run(cmd: CookingCommand): com.bioos.domain.cooking.CookingEvent {
        val ev = controller.handle(cmd)
        val text = when (cmd) {
            CookingCommand.Next, CookingCommand.Previous, CookingCommand.Repeat -> if (ev.ok) null else ev.speech
            is CookingCommand.ScalePortions -> controller.portions?.let { p ->
                val w = if (p == 1) "porcję" else if (p % 10 in 2..4 && p % 100 !in 12..14) "porcje" else "porcji"
                "Przeliczono składniki na $p $w (liczby w treści kroków pozostają z oryginału)."
            } ?: ev.speech
            else -> ev.speech
        }
        setInfo(text, !ev.ok)
        version++
        if (cmd == CookingCommand.Repeat && ev.ok) {
            if (viewingIngredients) speakText(controller.ingredientsSpeech()) else speakCurrentStep()
        }
        return ev
    }

    val notifGate = rememberPermissionGate(
        if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
        "Nie uruchomiono minutnika. Włącz powiadomienia i ponownie ustaw czas."
    ) { setInfo(it, true) }

    val micGate = rememberPermissionGate(
        Perms.microphone(),
        "Bez zgody na mikrofon obsługa głosowa nie zadziała."
    ) { setInfo(it, true) }

    fun startTimer(minutes: Double, current: () -> Boolean = { true }) {
        notifGate {
            if (session.disposed || exitQuestion || finished || !current()) return@notifGate
            val result = timerActions.start(minutes)
            showTimerEvent(result.event)
            if (result.event.ok && !result.scheduled) {
                setInfo("Minutnik działa tylko na ekranie (system nie pozwolił zaplanować alarmu).", false)
            }
        }
    }

    fun beginVoiceAfterConsent() {
        val store = app?.voiceSettings ?: return
        val expected = store.requestConsent(store.state.value.sttSource)
        micGate {
            if (session.disposed || exitQuestion || finished || voiceControlOn) return@micGate
            if (!store.permits(expected.source, expected.epoch)) {
                setInfo("Ustawienia głosu zmieniły się. Spróbuj ponownie.", true)
                return@micGate
            }
            voiceGrant = expected
            voiceControlOn = true
            voiceStatus = "Włączanie mikrofonu…"
            startVoiceMic()
        }
    }

    fun toggleVoiceControl() {
        if (voiceControlOn) {
            stopListening()
            return
        }
        val bioApp = app
        if (bioApp == null) {
            setInfo("Sterowanie głosem jest niedostępne w tym widoku.", true)
            return
        }
        val s = bioApp.voiceSettings.state.value
        val choice = SttSelection.selected(s.sttSource, bioApp.voiceSettings.availability(bioApp.configRepository))
        if (choice is SttChoice.Unavailable) {
            BioLog.e("STT/konfiguracja: ${choice.message}")
            setInfo(choice.message, true)
            return
        }
        if (!s.consentGiven) {
            askVoiceConsent = bioApp.voiceSettings.requestConsent(s.sttSource)
            return
        }
        beginVoiceAfterConsent()
    }

    val request = askVoiceConsent
    if (request != null) {
        AlertDialog(
            onDismissRequest = { askVoiceConsent = null },
            title = { Text("Sterowanie głosem w trybie gotowania") },
            text = {
                Text(
                    "Gdy sterowanie głosem jest włączone, nagrania poleceń (np. dalej, wstecz, składniki, minutnik — a także głosy w pobliżu) " +
                        "trafiają do ${request.source.label} ze słowami pomocniczymi z katalogu. Zgoda obejmuje też Kuchnię, gdzie nieprzetworzone nagrania mogą czekać w kolejce telefonu. Wycofasz ją w Ustawieniach → Głos."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askVoiceConsent = null
                    if (app?.voiceSettings?.grant(request) == true) beginVoiceAfterConsent()
                    else setInfo("Ustawienia głosu zmieniły się. Spróbuj ponownie.", true)
                }) { Text("Rozumiem, zgadzam się") }
            },
            dismissButton = {
                TextButton(onClick = { askVoiceConsent = null }) { Text("Anuluj") }
            }
        )
    }

    fun dispatchCommand(
        action: CookingVoiceAction,
        delivery: CookingVoiceSession.Delivery
    ) {
        if (exitQuestion || finished || !delivery.current()) return
        when (action) {
            CookingVoiceAction.Next -> {
                if (viewingIngredients) {
                    startedCooking = true
                    viewingIngredients = false
                } else {
                    run(CookingCommand.Next)
                }
            }
            CookingVoiceAction.Previous -> {
                if (!viewingIngredients && controller.isFirst && recipe.ingredients.isNotEmpty()) {
                    viewingIngredients = true
                } else if (!viewingIngredients) {
                    run(CookingCommand.Previous)
                }
            }
            CookingVoiceAction.Repeat -> {
                if (viewingIngredients) speakText(controller.ingredientsSpeech()) else speakCurrentStep()
            }
            CookingVoiceAction.RepeatTemperature -> {
                val message = CookingVoiceCommands.temperatureReply(controller.currentStep)
                setInfo(message)
                speakText(message)
            }
            CookingVoiceAction.PauseSpeech -> {
                pauseReading()
                setInfo("Lektor wstrzymany. Włącz go przyciskiem „Lektor”.")
            }
            CookingVoiceAction.ShowIngredients -> {
                viewingIngredients = true
                if (readAloud) speakText(controller.ingredientsSpeech())
            }
            CookingVoiceAction.BackToStep -> {
                if (viewingIngredients) {
                    startedCooking = true
                    viewingIngredients = false
                }
            }
            is CookingVoiceAction.GoToStep -> {
                if (run(CookingCommand.GoTo(action.step)).ok) {
                    startedCooking = true
                    viewingIngredients = false
                }
            }
            is CookingVoiceAction.StartTimer -> startTimer(action.minutes, delivery::current)
            CookingVoiceAction.CancelTimer, CookingVoiceAction.ChooseTimer -> {
                val result = timerActions.cancel(delivery)
                if (result != null) showTimerEvent(result) else {
                    setInfo(null)
                    choosingTimer = true
                }
            }
            CookingVoiceAction.Close -> requestClose()
        }
    }

    val nextCommand = pending.firstOrNull()
    LaunchedEffect(nextCommand) {
        val delivery = nextCommand ?: return@LaunchedEffect
        if (pending.firstOrNull() !== delivery) return@LaunchedEffect
        pending.removeAt(0)
        delivery.deliver { dispatchCommand(it, delivery) }
    }

    @Suppress("UNUSED_EXPRESSION") version
    val visibleMessage = if (choosingTimer) controller.timerChoiceMessage(controlsLocked) else message
    if (controlsLocked) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(recipe.name, style = MaterialTheme.typography.titleLarge)
            Text("Przyciski zablokowane · " + if (voiceControlOn) "sterowanie głosem aktywne" else "mikrofon wyłączony")
            if (voiceControlOn) {
                TextButton(onClick = ::toggleVoiceControl) { Text("Wyłącz sterowanie głosem") }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (viewingIngredients) {
                    Text("Składniki", style = MaterialTheme.typography.titleMedium)
                    controller.ingredients().forEach { Text("${it.name} · ${PolishNumbers.trimmed(it.grams)} g") }
                } else {
                    if (controller.stepCount > 0) Text("Krok ${controller.stepIndex + 1} z ${controller.stepCount}")
                    Text(controller.currentStep.orEmpty(), fontSize = 28.sp, lineHeight = 38.sp)
                }
                voiceStatus?.let { Text(it) }
                visibleMessage?.let { Text(it) }
            }
            controller.timers.forEach { timer ->
                val seconds = timer.remainingMs(now) / 1000
                Text("${timer.label} · %d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = { controlsLocked = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Odblokuj przyciski")
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Nagłówek: nazwa przepisu, aktualne miejsce (Składniki / Krok N z M) i Zakończ
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(recipe.name, style = MaterialTheme.typography.titleMedium)
                val subtitle = when {
                    viewingIngredients && !startedCooking -> "Lista składników · przed krokiem 1"
                    viewingIngredients && controller.stepCount > 0 -> "Składniki · krok ${controller.stepIndex + 1} z ${controller.stepCount}"
                    viewingIngredients -> "Lista składników"
                    controller.stepCount == 0 -> "Brak kroków"
                    else -> "Krok ${controller.stepIndex + 1} z ${controller.stepCount}"
                }
                Text(subtitle, style = MaterialTheme.typography.labelLarge, color = BioTokens.Accent)
            }
            TextButton(onClick = { controlsLocked = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zablokuj") }
            TextButton(onClick = ::requestClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zakończ") }
        }

        if (controller.stepCount > 0) {
            val progress = if (viewingIngredients && !startedCooking) 0f else (controller.stepIndex + 1).toFloat() / controller.stepCount
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }

        // Pasek szybkiego dostępu: Składniki (1 klik bez utraty kroku), Lektor (TTS), Głos (komendy)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (recipe.ingredients.isNotEmpty()) {
                if (viewingIngredients && startedCooking && controller.stepCount > 0) {
                    FilterChip(
                        selected = true,
                        onClick = { viewingIngredients = false },
                        label = { Text("Krok ${controller.stepIndex + 1}") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                } else if (!viewingIngredients) {
                    FilterChip(
                        selected = false,
                        onClick = { viewingIngredients = true },
                        label = { Text("Składniki (${controller.ingredients().size})") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            if (voiceCue != null) {
                FilterChip(
                    selected = readAloud && speechState == PolishSpeechState.AVAILABLE,
                    onClick = {
                        if (speechState != PolishSpeechState.AVAILABLE) {
                            setInfo("Polski lektor nie jest gotowy na tym telefonie (sprawdź Ustawienia → Głos).", true)
                        } else {
                            if (readAloud) pauseReading() else readAloud = true
                        }
                    },
                    label = { Text(if (readAloud && speechState == PolishSpeechState.AVAILABLE) "Lektor: wł." else "Lektor: wył.") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            if (app != null) {
                FilterChip(
                    selected = voiceControlOn,
                    onClick = ::toggleVoiceControl,
                    label = { Text(if (voiceControlOn) "Głos: wł." else "Głos: wył.") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        voiceStatus?.let { st ->
            Text(
                if (micBusy) "Rozpoznaję polecenie…" else st,
                style = MaterialTheme.typography.bodySmall,
                color = if (micSpeaking) BioTokens.Accent else BioTokens.TextSecondary
            )
        }

        // Porcje w locie (widoczne na liście składników oraz gdy przepis ma liczbę porcji)
        controller.portions?.let { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Porcje:", style = MaterialTheme.typography.bodyLarge)
                OutlinedButton(onClick = { run(CookingCommand.ScalePortions(p - 1)) }, enabled = p > 1, modifier = Modifier.heightIn(min = 48.dp)) { Text("−") }
                Text("$p", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { run(CookingCommand.ScalePortions(p + 1)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("+") }
            }
        }

        // Główny obszar: albo pełnoekranowa Lista składników, albo duży tekst bieżącego kroku
        if (viewingIngredients) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(ingredientsScroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Przygotuj składniki:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                controller.ingredients().forEachIndexed { idx, ing ->
                    val checked = idx in checkedIngredients
                    val gramsText = "${PolishNumbers.trimmed(ing.grams)} g"
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                checkedIngredients = if (checked) checkedIngredients - idx else checkedIngredients + idx
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = if (checked) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { c ->
                                    checkedIngredients = if (c) checkedIngredients + idx else checkedIngredients - idx
                                }
                            )
                            Text(
                                "• ${ing.name}: $gramsText",
                                fontSize = 19.sp,
                                fontWeight = if (checked) FontWeight.Normal else FontWeight.Medium,
                                textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (checked) BioTokens.TextSecondary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (recipe.portions != null && controller.portions != null && controller.portions != recipe.portions) {
                    Text(
                        "Liczby w treści kroków dotyczą oryginalnego przepisu (${recipe.portions} porcji); powyżej przeliczone ilości.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(stepScroll), verticalArrangement = Arrangement.Top) {
                    Text(controller.currentStep ?: "Ten przepis nie ma kroków.", fontSize = 28.sp, lineHeight = 38.sp, fontWeight = FontWeight.Medium)
                }
                if (stepScroll.canScrollForward) {
                    Text("↓ Przewiń w dół, aby przeczytać cały krok", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        visibleMessage?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = if (messageIsError) BioTokens.Danger else MaterialTheme.colorScheme.primary)
        }

        // Aktywne minutniki (widoczne także wtedy, gdy użytkownik zagląda do listy składników!)
        controller.timers.forEach { t ->
            val left = t.remainingMs(now) / 1000
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${t.label}: %d:%02d".format(left / 60, left % 60), style = MaterialTheme.typography.titleMedium)
                TextButton(
                    onClick = { CookingTimers.cancel(context, alarm(t.id)); run(CookingCommand.CancelTimer(t.id)) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Wyłącz") }
            }
        }

        // Dolne akcje: na składnikach — start / powrót do bieżącego kroku; na kroku — minutniki + Wstecz / Powtórz / Dalej
        if (viewingIngredients) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (voiceCue != null && speechState == PolishSpeechState.AVAILABLE) {
                    OutlinedButton(
                        onClick = { speakText(controller.ingredientsSpeech()) },
                        modifier = Modifier.heightIn(min = 64.dp)
                    ) { Text("Czytaj") }
                }
                if (controller.stepCount > 0) {
                    val ctaLabel = if (startedCooking) "Wróć do kroku ${controller.stepIndex + 1}" else "Zacznij gotować · Krok 1"
                    Button(
                        onClick = {
                            startedCooking = true
                            viewingIngredients = false
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 64.dp)
                    ) { Text(ctaLabel, fontSize = 18.sp) }
                }
            }
        } else {
            controller.timerHint()?.let { m ->
                Button(onClick = { startTimer(m) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("Minutnik z kroku: ${com.bioos.domain.cooking.TimerFormat.describeMinutes(m)}")
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1.0, 5.0, 10.0, 15.0).forEach { m ->
                    OutlinedButton(onClick = { startTimer(m) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("${m.toInt()} min") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        if (controller.isFirst && recipe.ingredients.isNotEmpty()) viewingIngredients = true
                        else run(CookingCommand.Previous)
                    },
                    enabled = !controller.isFirst || recipe.ingredients.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 72.dp)
                ) { Text(if (controller.isFirst && recipe.ingredients.isNotEmpty()) "Składniki" else "Wstecz", fontSize = 18.sp) }
                OutlinedButton(
                    onClick = { run(CookingCommand.Repeat) },
                    modifier = Modifier.heightIn(min = 72.dp)
                ) { Text("Powtórz") }
                Button(
                    onClick = { run(CookingCommand.Next) },
                    enabled = !controller.isLast && controller.stepCount > 0,
                    modifier = Modifier.weight(1f).heightIn(min = 72.dp)
                ) { Text("Dalej", fontSize = 20.sp) }
            }
        }
    }
}
