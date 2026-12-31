@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.ui.kitchen

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import com.bioos.domain.voice.KitchenSession
import kotlinx.coroutines.flow.StateFlow
import android.Manifest
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.BioOsApp
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.NoticeLevel
import com.bioos.domain.voice.ResumeSource
import com.bioos.domain.voice.SessionConfig
import com.bioos.domain.voice.SessionPhase
import com.bioos.domain.voice.SessionState
import com.bioos.domain.voice.SttChoice
import com.bioos.domain.voice.SttSelection
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate

const val SESSION_CONTINUOUS_WARNING = "Tryb ciągły: mikrofon jest włączony bez limitu ciszy, a CAŁA słyszana mowa (rozmowy domowników, telewizor, radio) idzie do dostawcy rozpoznawania mowy. " +
    "Telewizor, rozmowa albo garnki mogą też dodać do szkicu składniki, których nie dyktowano — wszystko z mowy jest oznaczone „z mowy” i można je cofnąć jednym przyciskiem."
const val SESSION_GATE_WARNING = "Bramka „Hej Bajo” (EKSPERYMENTALNA): po wstrzymaniu mikrofon zostaje włączony, a cała mowa słyszana w kuchni idzie do dostawcy AI, żeby wykryć hasło. " +
    "Hasło bywa pominięte lub wykryte omyłkowo; dotyk „Wznów” zawsze działa. Liczniki aktywacji i kosztu są tylko lokalne, dźwięk nie jest zapisywany."

/** Etykieta limitu ciszy dla suwaka (indeks w [SessionConfig.STOPS]; ostatni = ciągły). */
fun silenceLabel(sec: Int?): String = if (sec == null) "ciągły (bez limitu)" else "$sec s"
fun silenceFromIndex(i: Int): Int? = SessionConfig.STOPS.getOrNull(i)
fun indexOfSilence(sec: Int?): Int = if (sec == null) SessionConfig.STOPS.size else SessionConfig.STOPS.indexOf(sec).takeIf { it >= 0 } ?: SessionConfig.STOPS.indexOf(SessionConfig.DEFAULT_SILENCE_SEC)

/** Indeksy pozycji szkicu dodanych z mowy (nazwa i gramatura zgodne z dodaniami sesji) — do oznaczenia „z mowy” przy pozycjach szkicu. */
/** Bind a rendered action to the original session and conversation, including after Stop. */
internal class SpeechControls(
    private val source: StateFlow<KitchenSession?>,
    private val captured: KitchenSession?,
    private val conversationId: Long
) {
    var attached = true
    val session get() = captured?.takeIf { attached && source.value === it && it.belongsTo(conversationId) }
    fun undo() { session?.undoLast(conversationId) }
}

@Composable
internal fun speechControls(source: StateFlow<KitchenSession?>, conversationId: Long): SpeechControls {
    val current by source.collectAsState()
    val controls = remember(source, current, conversationId) { SpeechControls(source, current, conversationId) }
    DisposableEffect(controls) { onDispose { controls.attached = false } }
    return controls
}

@Composable
internal fun SpeechControls.sessionState(): SessionState {
    val owned = session ?: return SessionState()
    return key(owned) { owned.state.collectAsState().value }
}

@Composable
fun rememberSpeechLines(conversationId: Long, lines: List<com.bioos.domain.kitchen.DraftLine>): Set<Int> {
    val context = LocalContext.current
    val host = remember(context) { (context.applicationContext as BioOsApp).kitchenSessionHost }
    val st = speechControls(host.session, conversationId).sessionState()
    val pool = st.items.flatMap { it.added }.toMutableList()
    return lines.filter { l -> pool.indexOfFirst { it.name == l.name && Math.abs(it.grams - l.grams) < 0.01 }.also { if (it >= 0) pool.removeAt(it) } >= 0 }.map { it.index }.toSet()
}

/** Panel „Tryb kuchenny” (minimalny, w obecnym stylu): start jednym dotknięciem, limit ciszy, duży przycisk „Wznów”, „Wyślij”, „Stop”, „Odrzuć”, cofnięcie dodań z mowy, liczniki. */
/** Który fragment panelu sesji pokazać: cały (dotychczasowy wygląd), tylko karta stanu albo tylko dolny pasek akcji (nowy interfejs). Logika, okna dialogowe i stan są te same. */
enum class SessionPart { FULL, STATUS, ACTIONS }

@Composable
fun KitchenSessionPanel(c: KitchenChatController, part: SessionPart = SessionPart.FULL, counters: com.bioos.ui.newui.KitchenCounters? = null) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val host = app.kitchenSessionHost
    val scope = rememberCoroutineScope()
    val ui by c.state.collectAsState()
    val controls = speechControls(host.session, ui.conversationId)
    val session = controls.session
    val st = controls.sessionState()
    val running by host.session.collectAsState()
    val otherActive = running?.takeIf { session == null }?.let { !it.state.collectAsState().value.finished } == true
    val cfg by app.sessionPrefs.state.collectAsState()
    val settings by app.voiceSettings.state.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var askConsent by remember { mutableStateOf<com.bioos.data.voice.VoiceSettingsStore.ConsentRequest?>(null) }
    var askContinuous by remember { mutableStateOf(false) }
    var askGate by remember { mutableStateOf(false) }
    var askDiscard by remember(controls) { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val perms = buildList { add(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }
    val gate = rememberPermissionGate(perms, "Bez zgody na mikrofon nie uruchomię trybu kuchennego.", required = Perms.microphone()) { message = it; c.notify(it, NoticeLevel.ERROR) }

    fun start() {
        message = null
        if (otherActive) { message = "Najpierw zakończ sesję w innej rozmowie."; return }
        val choice = SttSelection.selected(settings.sttSource, app.voiceSettings.availability(app.configRepository))
        if (choice is SttChoice.Unavailable) { com.bioos.core.log.BioLog.e("STT/konfiguracja: ${choice.message}"); message = choice.message; return }
        if (!app.voiceSettings.state.value.consentGiven) { askConsent = app.voiceSettings.requestConsent(settings.sttSource); return }
        val expected = app.voiceSettings.epoch
        gate {
            if (!app.voiceSettings.permits(settings.sttSource, expected) || !host.begin(c))
                message = "Sprawdź dostawcę i zgodę na nagrywanie."
        }
    }

    val request = askConsent
    if (request != null) AlertDialog(
        onDismissRequest = { askConsent = null },
        title = { Text("Mowa w trybie kuchennym") },
        text = { Text("Gdy okno nasłuchu jest otwarte, dźwięk wypowiedzi (także domowników i telewizora) trafia do ${request.source.label} ze słowami pomocniczymi. Po rozpoznaniu pozostaje transkrypt. Przy ponownym otwarciu kolejki aplikacja usuwa nieprzetworzone nagrania starsze niż 24 godziny. Zgodę wycofasz w Ustawieniach → Głos.") },
        confirmButton = { TextButton(onClick = { askConsent = null
            if (app.voiceSettings.grant(request)) start()
            else message = "Ustawienia głosu zmieniły się. Spróbuj ponownie." }) { Text("Rozumiem, zgadzam się") } },
        dismissButton = { TextButton(onClick = { askConsent = null }) { Text("Anuluj") } }
    )
    if (askContinuous) AlertDialog(
        onDismissRequest = { askContinuous = false }, title = { Text("Tryb ciągły") }, text = { Text(SESSION_CONTINUOUS_WARNING) },
        confirmButton = { TextButton(onClick = { askContinuous = false; app.sessionPrefs.setSilenceLimit(null) }) { Text("Włącz tryb ciągły") } },
        dismissButton = { TextButton(onClick = { askContinuous = false }) { Text("Zostaw limit") } }
    )
    if (askDiscard) AlertDialog(
        onDismissRequest = { askDiscard = false }, title = { Text("Odrzucić nagrania?") },
        text = { Text("Nagrane, jeszcze nieprzetworzone wypowiedzi zostaną usunięte i nie trafią do szkicu. Tej operacji nie można cofnąć. Żeby tylko zakończyć nagrywanie, dotknij „Wyślij”.") },
        confirmButton = { TextButton(onClick = { askDiscard = false; controls.session?.discard() }) { Text("Odrzuć") } },
        dismissButton = { TextButton(onClick = { askDiscard = false }) { Text("Zostaw") } }
    )
    if (askGate) AlertDialog(
        onDismissRequest = { askGate = false }, title = { Text("Bramka „Hej Bajo” (eksperymentalna)") }, text = { Text(SESSION_GATE_WARNING) },
        confirmButton = { TextButton(onClick = { askGate = false; app.sessionPrefs.setGate(true) }) { Text("Włącz mimo to") } },
        dismissButton = { TextButton(onClick = { askGate = false }) { Text("Zostaw wyłączoną") } }
    )

    // ---------- nowy interfejs: karta stanu (góra ekranu) i pasek akcji (dół) ----------
    var confirmChat by remember(session) { mutableStateOf(false) }
    if (confirmChat && st.phase != SessionPhase.OFF) AlertDialog(
        onDismissRequest = { confirmChat = false },
        title = { Text("Włączyć asystenta AI w tej sesji?") },
        text = { Text("Dostawca modelu rozmowy może otrzymać transkrypcję, szkic i wcześniejsze wiadomości z tej rozmowy, także do streszczenia. Rozpoznawanie mowy działa osobno.") },
        confirmButton = { TextButton(onClick = { confirmChat = false; controls.session?.setChatEnabled(true) }) { Text("Włącz w tej sesji") } },
        dismissButton = { TextButton(onClick = { confirmChat = false }) { Text("Zostaw bez AI") } }
    )
    @Composable fun chatChoice() {
        if (st.phase != SessionPhase.OFF && host.controller === c) TextButton(onClick = {
            if (st.chatEnabled) controls.session?.setChatEnabled(false) else confirmChat = true
        }) { Text(if (st.chatEnabled) "Wyłącz asystenta AI" else "Włącz asystenta AI…") }
    }

    if (part == SessionPart.STATUS) {
        var askWindow by remember { mutableStateOf(false) }
        var elapsed by remember(st.startedAtMs, st.phase) { mutableLongStateOf(0L) }
        LaunchedEffect(st.startedAtMs, st.phase) {
            if (st.phase == SessionPhase.OFF || st.startedAtMs <= 0) return@LaunchedEffect
            while (true) {
                elapsed = android.os.SystemClock.elapsedRealtime() - st.startedAtMs
                kotlinx.coroutines.delay(1000)
            }
        }
        if (askWindow) AlertDialog(
            onDismissRequest = { askWindow = false }, title = { Text("Okno słuchania: ${silenceLabel(cfg.silenceLimitSec)}") },
            text = {
                Column {
                    val idx = indexOfSilence(cfg.silenceLimitSec)
                    Slider(value = idx.toFloat(), onValueChange = { v ->
                        val i = v.toInt(); val sec = silenceFromIndex(i)
                        if (sec == null) { if (cfg.silenceLimitSec != null) askContinuous = true } else app.sessionPrefs.setSilenceLimit(sec)
                    }, valueRange = 0f..SessionConfig.STOPS.size.toFloat(), steps = SessionConfig.STOPS.size - 1)
                    Text("Domyślnie ${SessionConfig.DEFAULT_SILENCE_SEC} s. Każda wypowiedź zeruje licznik; po limicie mikrofon jest zwalniany i sesja czeka na „Wznów”.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { askWindow = false }) { Text("Gotowe") } }
        )
        Column(Modifier.fillMaxWidth()) {
            chatChoice()
            com.bioos.ui.newui.SessionStatusCard(st, cfg.silenceLimitSec, elapsed, onStart = ::start, onResume = { controls.session?.resume(ResumeSource.TAP) }, onWindow = { askWindow = true }, reviewPending = ui.voiceReview != null, counters = counters)
            st.notice?.let { Text(it, color = if (st.noticeIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (otherActive) Text("Sesja dodaje składniki do INNEJ rozmowy (tej, w której ją uruchomiono).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    if (part == SessionPart.ACTIONS) {
        com.bioos.ui.newui.SessionActionsBar(onStop = { controls.session?.stop(send = true) }, onDiscard = { askDiscard = true }, recording = st.phase != SessionPhase.OFF)
        return
    }

    val active = st.phase != SessionPhase.OFF
    val detailsMaxHeight = (LocalConfiguration.current.screenHeightDp * 0.4f).dp   // szczegóły: własne przewijanie, najwyżej ok. 40% ekranu
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            chatChoice()
            // PRZYCISKI NA DOLE PANELU: panel rośnie w górę (szczegóły, komunikaty), przyciski zostają w tym samym miejscu ekranu
            // ---------- szczegóły: rozwijany blok z własnym przewijaniem (max. ok. 40% ekranu) ----------
            if (expanded) Column(Modifier.fillMaxWidth().heightIn(max = detailsMaxHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!active) {
                    val idx = indexOfSilence(cfg.silenceLimitSec)
                    Text("Limit ciszy: ${silenceLabel(cfg.silenceLimitSec)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Slider(value = idx.toFloat(), onValueChange = { v ->
                        val i = v.toInt(); val sec = silenceFromIndex(i)
                        if (sec == null) { if (cfg.silenceLimitSec != null) askContinuous = true } else app.sessionPrefs.setSilenceLimit(sec)
                    }, valueRange = 0f..SessionConfig.STOPS.size.toFloat(), steps = SessionConfig.STOPS.size - 1)
                    Text("Domyślnie ${SessionConfig.DEFAULT_SILENCE_SEC} s. Każda wypowiedź zeruje licznik; po limicie mikrofon jest zwalniany (wibracja) i sesja czeka na „Wznów”.", style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Bramka „Hej Bajo” (eksperyment)", style = MaterialTheme.typography.bodyMedium); Text("Wyłączona. Cała mowa w kuchni idzie do dostawcy AI.", style = MaterialTheme.typography.bodySmall) }
                        Switch(checked = cfg.gateEnabled, onCheckedChange = { v -> if (v) askGate = true else app.sessionPrefs.setGate(false) })
                    }
                }
                if (st.unsure.isNotEmpty()) {
                    Text("Pominięte (niepewne) — nie dodano do szkicu:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    st.unsure.takeLast(6).forEach { u ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("„${u.text.take(70)}”", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { controls.session?.addAnyway(u.seq) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Potwierdź i dodaj") }
                        }
                    }
                }
                if (st.heard.isNotEmpty()) {
                    var all by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Usłyszano:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (st.heard.size > 3) TextButton(onClick = { all = !all }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (all) "Zwiń" else "Rozwiń (${st.heard.size})") }
                    }
                    (if (all) st.heard else st.heard.takeLast(3)).forEach { h ->
                        Text("${h.seq}. „${if (all) h.text else h.text.take(60) + if (h.text.length > 60) "…" else ""}” → ${h.note}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (st.items.isNotEmpty()) {
                    Text("Dodano z mowy (do potwierdzenia, nic nie trafia do dziennika bez zatwierdzenia):", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    st.items.takeLast(8).forEach { Text("${it.seq}. „${it.text}”" + if (it.added.isNotEmpty()) " → ${it.added.joinToString { a -> a.name }}" else "", style = MaterialTheme.typography.bodySmall) }
                }
                if (st.skipped.isNotEmpty()) {
                    Text("Pominięte:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    st.skipped.takeLast(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (st.questions.isNotEmpty()) {
                    Text("Pytania asystenta (do odpowiedzi na koniec):", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    st.questions.takeLast(5).forEach { Text("? $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (st.segmentsSent > 0) Text("Wysłano do rozpoznawania: ${st.segmentsSent} wypowiedzi (${"%.0f".format(st.audioSentSec)} s dźwięku). Szacunkowy koszt rozpoznawania: ${"%.4f".format(st.costUsd)} USD (bez modelu asystenta).", style = MaterialTheme.typography.bodySmall)
                if (cfg.gateEnabled || st.gate.checked > 0) Text("Bramka: sprawdzone ${st.gate.checked}, aktywacje ${st.gate.activations}, zamknięte jako fałszywe ${st.gate.falseClosed}, ${"%.0f".format(st.gate.audioSec)} s dźwięku w chmurze (liczniki lokalne).", style = MaterialTheme.typography.bodySmall)
                Text("Prywatność: gdy okno jest otwarte, wypowiedzi (także cudze) idą do dostawcy rozpoznawania mowy; dźwięk nie jest zapisywany. Mikrofon działa tylko między „Start” a „Stop”/limitem ciszy.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            st.notice?.let { Text(it, color = if (st.noticeIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (otherActive) Text("Sesja dodaje składniki do INNEJ rozmowy (tej, w której ją uruchomiono).", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

            // ---------- JEDNA LINIA statusu i przycisków (zawsze widoczna) ----------
            val pendingN = st.queued + if (st.processing) 1 else 0
            val processingText = com.bioos.domain.voice.ProcessingText.of(pendingN, st.stage, com.bioos.domain.nutrition.HistoryView.plural(pendingN, "wypowiedź", "wypowiedzi", "wypowiedzi"))
            val phaseText = when (st.phase) {
                SessionPhase.LISTENING -> (if (st.speaking) "Słyszę wypowiedź…" else if (!st.ready) "Przygotowuję mikrofon…" else "Mów — słucham") + (st.remainingMs?.let { " · ${(it + 999) / 1000} s" } ?: "") + if (pendingN > 0) " · $pendingN w kolejce" else ""
                SessionPhase.PAUSED -> "Wstrzymany" + if (pendingN > 0) " · $processingText" else ""
                SessionPhase.OFF -> if (st.busy) processingText else "Tryb kuchenny"
            }
            // KOMPAKT: bezczynny panel to JEDEN wiersz (status + Start + Szczegóły), żeby zostawić miejsce na czat i szkic; w sesji dochodzi wiersz przycisków o stałej wysokości
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(phaseText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 2)
                if (!active) Button(onClick = ::start, modifier = Modifier.heightIn(min = 48.dp)) { Text("Start") }
                if (st.items.any { it.added.isNotEmpty() }) OutlinedButton(onClick = { controls.undo() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cofnij dodanie") }
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (expanded) "Ukryj" else "Szczegóły" + (st.unsure.size.takeIf { it > 0 }?.let { " ($it)" } ?: ""))
                }
            }
            if (active) FlowRow(Modifier.fillMaxWidth().heightIn(min = 56.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {   // zawijanie zamiast ściśnięcia („Odr zuć”)
                if (st.phase == SessionPhase.PAUSED) Button(onClick = { controls.session?.resume(ResumeSource.TAP) }, modifier = Modifier.heightIn(min = 56.dp)) { Text("WZNÓW", fontWeight = FontWeight.Bold) }
                Button(onClick = { controls.session?.stop(send = true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wyślij") }
                OutlinedButton(onClick = { controls.session?.stop(send = true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Stop") }
                TextButton(onClick = { askDiscard = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Odrzuć") }
            }
            // po „Wyślij”/„Stop” mikrofon jest wyłączony, ale kolejka nadal się przetwarza — można ją odrzucić tylko świadomie
            if (!active && st.busy) TextButton(onClick = { askDiscard = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Odrzuć nieprzetworzone") }
        }
    }
}
