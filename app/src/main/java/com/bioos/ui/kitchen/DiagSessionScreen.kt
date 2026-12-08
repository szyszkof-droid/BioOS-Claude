package com.bioos.ui.kitchen

import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bioos.BioOsApp
import com.bioos.data.voice.DiagSessionFlow
import com.bioos.domain.voice.C01Scenario
import com.bioos.domain.voice.CueKind
import com.bioos.domain.voice.DiagKind
import com.bioos.domain.voice.DiagPlan
import com.bioos.domain.voice.DiagPrecheck
import com.bioos.domain.voice.DiagSession
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun vibrate(context: android.content.Context, ms: Long = 80) {
    runCatching {
        val v = context.getSystemService(Vibrator::class.java) ?: return
        v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

/**
 * Sesja nagrań: jedna pozycja na ekranie, duży druk — numer („12 z 29”), dokładny tekst do powiedzenia, odległość (z podpowiedzią), warunek, odliczanie i licznik czasu; „Nagraj” = jeden dotyk.
 * Po zapisie automatycznie następna pozycja z „Pomiń” i „Powtórz poprzednie”; N i C kończą się same, W i WK po końcu mowy. Bez sygnałów dźwiękowych (tylko wizualnie i krótka wibracja
 * przy odliczaniu i po zapisie — nigdy w trakcie nagrywania). Ekran nie gaśnie, postęp wynika z plików na telefonie i z listy pominiętych (wznowienie po przerwie).
 */
@Composable
fun DiagSessionScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val rec = remember { app.createDiagRecorder() }
    val scope = rememberCoroutineScope()
    val st by rec.state.collectAsState()
    val flow = remember { DiagSessionFlow({ rec.state.value.saved }, app.diagProgress) }
    val ui by flow.ui.collectAsState()
    val settings by app.voiceSettings.state.collectAsState()
    var started by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    val gate = rememberPermissionGate(Perms.microphone(), "Bez zgody na mikrofon nie nagram sesji.") { }
    val view = LocalView.current

    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false; rec.release() } }
    LaunchedEffect(st.recording) {
        while (st.recording != null) { elapsedMs = android.os.SystemClock.elapsedRealtime() - st.startedAtMs; delay(200) }
        elapsedMs = 0L
    }
    val item = flow.current()
    // automatyczne zakończenie: po zadanym czasie (N, C) albo po końcu mowy (W, WK); wibracja dopiero po zatrzymaniu
    LaunchedEffect(elapsedMs, st.speechStarted, st.speechEnded, st.recording) {
        val name = st.recording ?: return@LaunchedEffect
        val it = DiagPlan.byName(name) ?: return@LaunchedEffect
        if (DiagSession.shouldAutoStop(it, elapsedMs, st.speechStarted, st.speechEnded)) {
            rec.stop(); vibrate(context, 120)
            flow.onSaved(it, rec.state.value.lastResult?.speechDetected == true)
        }
    }

    fun begin(it: com.bioos.domain.voice.DiagItem) {
        gate {
            countdownJob?.cancel()
            countdownJob = scope.launch {
                vibrate(context, 60)
                for (s in it.countdownSec downTo 1) { countdown = s; delay(1000) }
                countdown = null
                val err = rec.start(it)
                if (err != null) countdown = null
            }
        }
    }

    Dialog(onDismissRequest = { }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!started) {
                    Text("Sesja nagrań (29 pozycji)", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Przed startem: włącz w telefonie „Nie przeszkadzać” (powiadomienia psują nagrania), zostaw telefon w kablu i odblokowany. Ekran w tej sesji nie zgaśnie. Potem tylko klikaj „Nagraj” i rób, co jest napisane.", style = MaterialTheme.typography.bodyLarge)
                    val problems = DiagPrecheck.problems(settings)
                    if (problems.isEmpty()) Text("Ustawienia mikrofonu OK: źródło MIC, czułość ×1,00, cisza kończąca ${settings.silenceMs} ms.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
                    else {
                        problems.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge) }
                        Button(onClick = { app.voiceSettings.modify { DiagPrecheck.fixed(it) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Ustaw MIC, ×1,00 i domyślną ciszę") }
                    }
                    Text(flow.summary() + ". " + DiagPlan.DISTANCE_HINT, style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { started = true; flow.resume() }, enabled = problems.isEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
                        Text(if (flow.ui.value.index == 0) "Zacznij sesję" else if (flow.finished()) "Zobacz podsumowanie" else "Wznów od pozycji ${flow.ui.value.index + 1}", fontSize = 20.sp)
                    }
                    OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Zamknij") }
                    return@Column
                }
                if (item == null) {
                    Text(flow.summary(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    val skipped = flow.skippedPending()
                    if (skipped.isNotEmpty()) {
                        Text("Pominięte: ${skipped.joinToString()}", style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { flow.revisitSkipped() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Wróć do pominiętych") }
                    } else Text("Wszystko nagrane. Daj znać „gotowe”: pobiorę pliki na komputer i zrobię testy.", style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Zamknij") }
                    return@Column
                }
                val recording = st.recording == item.name
                DiagItemPanel(item, ui.index + 1, flow.total, flow.summary(), if (recording) (elapsedMs / 1000).toInt() else null, ui.notice)
                st.message?.takeIf { !recording && ui.notice == null }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (st.messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }

                // stan: odliczanie / nagrywanie / gotowe
                when {
                    countdown != null -> {
                        Text("Przygotuj się…", style = MaterialTheme.typography.titleLarge)
                        Text("${countdown}", fontSize = 96.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                        OutlinedButton(onClick = { countdownJob?.cancel(); countdown = null }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Anuluj") }
                    }
                    recording -> {
                        val limit = (item.autoStopSec ?: item.kind.maxSeconds)
                        val secs = (elapsedMs / 1000).toInt()
                        Text("● NAGRYWAM", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        Text("%d:%02d / %d:%02d".format(secs / 60, secs % 60, limit / 60, limit % 60), fontSize = 56.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                        st.levelDb?.let { Text("poziom ${it.toInt()} dBFS" + if (item.kind.stopOnSpeechEnd) (if (st.speechStarted) " • mowa wykryta" else " • czekam na mowę") else "", style = MaterialTheme.typography.bodyLarge) }
                        Button(
                            onClick = { rec.stop(); vibrate(context, 120); flow.onSaved(item, rec.state.value.lastResult?.speechDetected == true) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        ) { Text(if (item.kind.stopOnSpeechEnd) "Stop i wyślij" else "Stop i zapisz", fontSize = 20.sp) }
                        OutlinedButton(onClick = { rec.cancel() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Anuluj (bez zapisu)") }
                    }
                    else -> {
                        val again = item.name in st.saved
                        Button(onClick = { begin(item) }, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)) { Text(if (again) "Nagraj ponownie" else "Nagraj", fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { flow.skip() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Pomiń") }
                            OutlinedButton(onClick = { flow.repeatPrevious() }, enabled = ui.previousIndex >= 0, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Powtórz poprzednie") }
                        }
                        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Zamknij sesję (postęp zostaje)") }
                    }
                }
            }
        }
    }
}

/**
 * Panel pozycji sesji, duży druk: numer („12 z 29”), dokładny tekst do powiedzenia, odległość z podpowiedzią (długość ramienia = ok. 0,5 m, dwie ręce = ok. 1 m), warunek i uwaga;
 * dla C01 bieżąca wskazówka scenariusza ([cueElapsedSec] = sekunda nagrania, null = przed startem). Bezstanowy (testowany).
 */
@Composable
fun DiagItemPanel(item: com.bioos.domain.voice.DiagItem, number: Int, total: Int, summary: String, cueElapsedSec: Int?, notice: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("$number z $total", fontSize = 40.sp, fontWeight = FontWeight.Bold)
        Text(item.name + "  •  " + summary, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.kind == DiagKind.CONTINUOUS) {
                    val cs = C01Scenario.stateAt(cueElapsedSec ?: -1)
                    val cue = cs.current
                    if (cueElapsedSec == null) Text("Podczas nagrania zobaczysz tu kolejne zdania do przeczytania (ok. 3 min).", fontSize = 22.sp)
                    else if (cue != null) {
                        Text(cue.kind.label, style = MaterialTheme.typography.titleMedium, color = if (cue.kind == CueKind.ASIDE) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
                        Text(if (cue.kind == CueKind.WAIT || cue.kind == CueKind.END) "…" else "„${cue.text}”", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        cs.next?.let { Text("Za ${cs.nextInSec} s: ${it.kind.label.substringBefore(' ').lowercase()} …", style = MaterialTheme.typography.bodyLarge) }
                    } else Text("Za chwilę pierwsze zdanie…", fontSize = 26.sp)
                } else if (item.say != null) {
                    Text("POWIEDZ:", style = MaterialTheme.typography.titleMedium)
                    Text("„${item.say}”", fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
                } else {
                    Text("NIC NIE MÓW", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Tło ma być bez Twoich słów.", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Text("Odległość od telefonu: ${item.distance}", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(DiagPlan.DISTANCE_HINT, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Warunek: ${item.condition}", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        item.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        notice?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
    }
}
