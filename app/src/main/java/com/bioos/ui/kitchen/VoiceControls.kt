package com.bioos.ui.kitchen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.collectAsState
import com.bioos.BioOsApp
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.NoticeLevel
import com.bioos.domain.voice.AudioLossReason
import com.bioos.domain.voice.SttChoice
import com.bioos.domain.voice.SttSelection
import com.bioos.domain.voice.VoiceEngine
import com.bioos.domain.voice.VoicePhase
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate

/** Stan i akcje głosu dla ekranu rozmowy. Mikrofon działa tylko po dotknięciu, w widocznej aplikacji. */
class VoiceUi(
    val engine: VoiceEngine, val onMic: () -> Unit, val consent: @Composable () -> Unit, val silenceMs: Int,
    /** „Anuluj” (bieżące nagrywanie/rozpoznawanie): przy dłuższym nagraniu najpierw pyta o potwierdzenie. */
    val requestDiscard: () -> Unit = {},
    /** „Usuń nagranie” (pierwsze nagranie w kolejce, które czeka na decyzję): zawsze z potwierdzeniem. */
    val requestDiscardQueued: () -> Unit = {}
)

/** Nagranie dłuższe niż tyle ms wymaga potwierdzenia przed odrzuceniem. */
const val DISCARD_CONFIRM_MS = 3_000L

@Composable
fun rememberVoiceUi(c: KitchenChatController): VoiceUi {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val scope = rememberCoroutineScope()
    val settings by app.voiceSettings.state.collectAsState()
    val engine = remember(c, app.voiceSettings.epoch) { app.createVoiceEngine(scope, c) }
    var askConsent by remember { mutableStateOf<com.bioos.data.voice.VoiceSettingsStore.ConsentRequest?>(null) }
    var askDiscard by remember { mutableStateOf(false) }
    var queuedDecision by remember(engine) { mutableStateOf<(() -> Unit)?>(null) }
    val micGate = rememberPermissionGate(Perms.microphone(), "Bez zgody na mikrofon nie mogę słuchać — możesz pisać wiadomości.") { c.notify(it, NoticeLevel.ERROR) }

    // mikrofon tylko przy widocznej aplikacji: wyjście z ekranu/wygaszenie przerywa rozmowę
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, engine) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) engine.stop(AudioLossReason.APP_BACKGROUND) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); engine.release() }
    }

    fun startWithPermission() {
        val expected = app.voiceSettings.epoch
        micGate {
            if (app.voiceSettings.permits(settings.sttSource, expected)) engine.onMicTap()
            else c.notify("Sprawdź zgodę i oczekujące nagrania w ustawieniach głosu.", NoticeLevel.WARN)
        }
    }

    fun startOrToggle() {
        val phase = engine.state.value.phase
        if (phase != VoicePhase.IDLE) { engine.onMicTap(); return }
        // przed włączeniem mikrofonu: czy rozpoznawanie mowy w ogóle jest skonfigurowane (zamiast nagrywać na darmo)
        val choice = SttSelection.selected(settings.sttSource, app.voiceSettings.availability(app.configRepository))
        if (choice is SttChoice.Unavailable) { c.notify(choice.message, NoticeLevel.WARN); return }
        if (!settings.consentGiven) { askConsent = app.voiceSettings.requestConsent(settings.sttSource); return }
        startWithPermission()
    }

    fun requestDiscard() {
        val st = engine.state.value
        // trwające nagrywanie — potwierdzenie, gdy dłuższe niż kilka sekund; w trakcie rozpoznawania nagranie już istnieje, więc zawsze pytamy
        val long = st.phase == VoicePhase.TRANSCRIBING || st.recordedMs > DISCARD_CONFIRM_MS
        if (long) askDiscard = true else engine.onDiscard()
    }

    val dialog: @Composable () -> Unit = {
        if (queuedDecision != null) AlertDialog(
            onDismissRequest = { queuedDecision = null },
            title = { Text("Usunąć nagranie z kolejki?") },
            text = { Text("Nagranie zostanie usunięte i nie zostanie przetworzone. Tej operacji nie można cofnąć. Zamiast tego możesz dotknąć „Ponów”.") },
            confirmButton = { TextButton(onClick = { val discard = queuedDecision; queuedDecision = null; discard?.invoke() }) { Text("Usuń nagranie") } },
            dismissButton = { TextButton(onClick = { queuedDecision = null }) { Text("Wróć") } }
        )
        if (askDiscard) AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text("Odrzucić nagranie?") },
            text = { Text("Nagranie zostanie usunięte i nie zostanie przetworzone. Tej operacji nie można cofnąć. Chcesz tylko zakończyć i wysłać? Dotknij „Wyślij”.") },
            confirmButton = { TextButton(onClick = { askDiscard = false; engine.onDiscard() }) { Text("Odrzuć nagranie") } },
            dismissButton = { TextButton(onClick = { askDiscard = false }) { Text("Wróć") } }
        )
        val request = askConsent
        if (request != null) AlertDialog(
            onDismissRequest = { askConsent = null },
            title = { Text("Mikrofon i dostawca AI") },
            text = {
                Text(
                    "Po dotknięciu mikrofonu nagranie Twojej wypowiedzi jest wysyłane do dostawcy ${request.source.label} wraz ze słowami pomocniczymi z katalogu, z Twoim kluczem API. " +
                        "Dźwięk nie trafia do bazy ani do galerii — w rozmowie zostaje tylko transkrypt. Aplikacja przechowuje nagranie w kolejce do sukcesu lub usunięcia. Przy otwarciu usuwa nagrania starsze niż 24 godziny. Zgodę wycofasz w Ustawieniach → Głos. Mikrofon działa wyłącznie po dotknięciu i gdy aplikacja jest na ekranie. " +
                        "Nagranie może zawierać też głosy osób w pobliżu."
                )
            },
            confirmButton = {
                TextButton(onClick = { askConsent = null
                    if (app.voiceSettings.grant(request)) startWithPermission()
                    else c.notify("Ustawienia głosu zmieniły się. Spróbuj ponownie.", NoticeLevel.WARN) }) { Text("Rozumiem, włącz mikrofon") }
            },
            dismissButton = { TextButton(onClick = { askConsent = null }) { Text("Anuluj") } }
        )
    }
    return VoiceUi(engine, ::startOrToggle, dialog, settings.silenceMs, ::requestDiscard, { queuedDecision = engine.prepareDiscardQueued() })
}

/** Przycisk mikrofonu obok skanera; podpis „Mów” pod ikoną. W trakcie rozmowy zmienia się w „Stop”. */
@Composable
fun VoiceMicButton(voice: VoiceUi, enabled: Boolean) {
    val st by voice.engine.state.collectAsState()
    val active = st.phase != VoicePhase.IDLE
    val speaking = st.phase == VoicePhase.SPEAKING
    // w czasie rozpoznawania przycisk nie anuluje po cichu: jest jawne „Anuluj”
    val locked = st.phase == VoicePhase.TRANSCRIBING
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = voice.onMic, enabled = (enabled || active) && !locked, modifier = Modifier.size(48.dp),
            colors = if (active) IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer) else IconButtonDefaults.iconButtonColors()
        ) {
            Icon(
                if (active) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = if (speaking) "Przerwij odpowiedź głosową" else if (active) "Stop: zakończ nagrywanie i wyślij dotychczasowe nagranie" else "Mów do asystenta: dotknij, powiedz polecenie, po chwili ciszy zostanie wysłane"
            )
        }
        Text(if (speaking) "Przerwij" else if (active) "Stop" else "Mów", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Wyraźny wskaźnik na ekranie: czerwony pasek „MIKROFON WŁĄCZONY” tylko gdy mikrofon naprawdę nagrywa; osobno etapy po nagraniu. */
@Composable
fun VoiceIndicator(voice: VoiceUi) {
    val silenceMs = voice.silenceMs
    val st by voice.engine.state.collectAsState()
    val micLive = st.phase == VoicePhase.LISTENING || st.phase == VoicePhase.CAPTURING
    if (st.phase == VoicePhase.IDLE && st.notice == null && st.latency == null && st.queue.count == 0) return
    Card(
        colors = CardDefaults.cardColors(
            containerColor = when {
                micLive -> MaterialTheme.colorScheme.errorContainer
                st.phase != VoicePhase.IDLE -> MaterialTheme.colorScheme.secondaryContainer
                st.notice?.isError == true -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (st.phase != VoicePhase.IDLE) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (micLive) Row(Modifier.size(12.dp).background(Color(0xFFD32F2F), CircleShape)) {}
                    Text(
                        when (st.phase) {
                            VoicePhase.LISTENING -> "MIKROFON WŁĄCZONY — mów. Koniec po ${silenceMs} ms ciszy. „Wyślij” kończy od razu."
                            VoicePhase.CAPTURING -> "MIKROFON WŁĄCZONY — nagrywanie wypowiedzi… „Wyślij” wyśle dotychczasowe nagranie."
                            VoicePhase.TRANSCRIBING -> "Mikrofon wyłączony. Rozpoznawanie mowy (dźwięk idzie do dostawcy AI)…"
                            VoicePhase.THINKING -> "Rozpoznano. Asystent przetwarza polecenie…"
                            VoicePhase.SPEAKING -> "Czytanie odpowiedzi. Dotknij Przerwij, by zatrzymać."
                            VoicePhase.IDLE -> ""
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (micLive) LinearProgressIndicator(progress = { st.level }, modifier = Modifier.fillMaxWidth().heightIn(min = 4.dp))
                // jawne przyciski: „Wyślij” = flush (nic nie ginie), „Anuluj” = świadome odrzucenie (z potwierdzeniem przy dłuższym nagraniu)
                if (micLive) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = voice.onMic, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wyślij") }
                    androidx.compose.material3.OutlinedButton(onClick = voice.requestDiscard, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
                }
                if (st.phase == VoicePhase.TRANSCRIBING) androidx.compose.material3.OutlinedButton(onClick = voice.requestDiscard, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
            }
            // kolejka nagrań (błąd sieci/API): mikrofon działa dalej, ponawianie idzie samo; decyzja dopiero po wyczerpaniu prób albo błędzie konfiguracji
            val q = st.queue
            if (q.count > 0) {
                Text(
                    "Nagrania czekają: ${q.count}" + (if (q.nextRetryInMs != null) " — ponawiam automatycznie (próba ${q.attempts + 1})" else ""),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface
                )
                if (q.needsDecision) {
                    q.headError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Button(onClick = { voice.engine.onRetryQueued() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ponów") }
                        androidx.compose.material3.OutlinedButton(onClick = voice.requestDiscardQueued, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń nagranie") }
                    }
                }
            }
            st.lastTranscript?.let { Text("Rozpoznano: „$it”", style = MaterialTheme.typography.bodySmall) }
            st.notice?.let { Text(it.text, style = MaterialTheme.typography.bodyMedium, color = if (it.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
            st.latency?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // tryb diagnostyczny: poziom na żywo (dBFS), próg VAD i szum tła; po nagraniu — odsłuch
            st.meter?.let { m ->
                Text(m.text(), style = MaterialTheme.typography.bodySmall, color = if (m.aboveThreshold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                // pasek od −90 do 0 dBFS; poziom powyżej progu VAD = mowa
                LinearProgressIndicator(progress = { ((m.levelDb + 90.0) / 90.0).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth().heightIn(min = 4.dp))
            }
            // tryb diagnostyczny (clipSaved = tylko wtedy): poziom ostatniego nagrania przed i po programowym wyrównaniu głośności
            if (st.clipSaved) st.lastLevels?.let { Text("Poziom ostatniego nagrania: ${it.text()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (st.clipSaved) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val app = ctx.applicationContext as BioOsApp
                androidx.compose.material3.OutlinedButton(onClick = { if (!app.lastClip.play()) voice.engine.let { } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Odtwórz ostatnie nagranie (diagnostyka)") }
            }
        }
    }
}
