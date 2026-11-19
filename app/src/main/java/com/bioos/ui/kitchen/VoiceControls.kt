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
class VoiceUi(val engine: VoiceEngine, val onMic: () -> Unit, val consent: @Composable () -> Unit, val silenceMs: Int)

@Composable
fun rememberVoiceUi(c: KitchenChatController): VoiceUi {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val scope = rememberCoroutineScope()
    val engine = remember(c) { app.createVoiceEngine(scope, c) }
    val settings by app.voiceSettings.state.collectAsState()
    var askConsent by remember { mutableStateOf(false) }
    val micGate = rememberPermissionGate(Perms.microphone(), "Bez zgody na mikrofon nie mogę słuchać — możesz pisać wiadomości.") { c.notify(it, NoticeLevel.ERROR) }

    // mikrofon tylko przy widocznej aplikacji: wyjście z ekranu/wygaszenie przerywa rozmowę
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, engine) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) engine.stop(AudioLossReason.APP_BACKGROUND) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); engine.release() }
    }

    fun startOrToggle() {
        val phase = engine.state.value.phase
        if (phase != VoicePhase.IDLE) { engine.onMicTap(); return }
        // przed włączeniem mikrofonu: czy rozpoznawanie mowy w ogóle jest skonfigurowane (zamiast nagrywać na darmo)
        val choice = SttSelection.choose(settings.sttSource, app.voiceSettings.availability(app.configRepository))
        if (choice is SttChoice.Unavailable) { c.notify(choice.message, NoticeLevel.WARN); return }
        if (!settings.consentGiven) { askConsent = true; return }
        micGate { engine.onMicTap() }
    }

    val dialog: @Composable () -> Unit = {
        if (askConsent) AlertDialog(
            onDismissRequest = { askConsent = false },
            title = { Text("Mikrofon i dostawca AI") },
            text = {
                Text(
                    "Po dotknięciu mikrofonu nagranie Twojej wypowiedzi jest wysyłane do dostawcy rozpoznawania mowy wybranego w Ustawieniach (Gemini albo Groq), z Twoim kluczem API. " +
                        "Dźwięk nie jest zapisywany w telefonie ani w bazie — zostaje tylko transkrypt w rozmowie. Mikrofon działa wyłącznie po dotknięciu i gdy aplikacja jest na ekranie. " +
                        "Nagranie może zawierać też głosy osób w pobliżu."
                )
            },
            confirmButton = {
                TextButton(onClick = { app.voiceSettings.modify { it.copy(consentGiven = true) }; askConsent = false; micGate { engine.onMicTap() } }) { Text("Rozumiem, włącz mikrofon") }
            },
            dismissButton = { TextButton(onClick = { askConsent = false }) { Text("Anuluj") } }
        )
    }
    return VoiceUi(engine, ::startOrToggle, dialog, settings.silenceMs)
}

/** Przycisk mikrofonu obok skanera; podpis „Mów” pod ikoną. W trakcie rozmowy zmienia się w „Stop”. */
@Composable
fun VoiceMicButton(voice: VoiceUi, enabled: Boolean) {
    val st by voice.engine.state.collectAsState()
    val active = st.phase != VoicePhase.IDLE
    val speaking = st.phase == VoicePhase.SPEAKING
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = voice.onMic, enabled = enabled || active, modifier = Modifier.size(48.dp),
            colors = if (active) IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.errorContainer) else IconButtonDefaults.iconButtonColors()
        ) {
            Icon(
                if (active) Icons.Default.Stop else Icons.Default.Mic,
                contentDescription = if (speaking) "Przerwij odpowiedź głosową" else if (active) "Zatrzymaj rozmowę głosową" else "Mów do asystenta: dotknij, powiedz polecenie, po chwili ciszy zostanie wysłane"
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
    if (st.phase == VoicePhase.IDLE && st.notice == null && st.latency == null) return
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
                            VoicePhase.LISTENING -> "MIKROFON WŁĄCZONY — mów. Koniec po ${silenceMs} ms ciszy. Dotknij Stop, by anulować."
                            VoicePhase.CAPTURING -> "MIKROFON WŁĄCZONY — nagrywanie wypowiedzi…"
                            VoicePhase.TRANSCRIBING -> "Mikrofon wyłączony. Rozpoznawanie mowy (dźwięk idzie do dostawcy AI)…"
                            VoicePhase.THINKING -> "Rozpoznano. Asystent przetwarza polecenie…"
                            VoicePhase.SPEAKING -> "Czytanie odpowiedzi. Dotknij Przerwij, by zatrzymać."
                            VoicePhase.IDLE -> ""
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (micLive) LinearProgressIndicator(progress = { st.level }, modifier = Modifier.fillMaxWidth().heightIn(min = 4.dp))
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
            if (st.clipSaved) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val app = ctx.applicationContext as BioOsApp
                androidx.compose.material3.OutlinedButton(onClick = { if (!app.lastClip.play()) voice.engine.let { } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Odtwórz ostatnie nagranie (diagnostyka)") }
            }
        }
    }
}
