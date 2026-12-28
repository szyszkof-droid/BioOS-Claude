package com.bioos.ui.newui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.domain.hrv.HrvPhase
import com.bioos.domain.hrv.HrvRecordingUi
import com.bioos.domain.hrv.HrvScreenUi
import com.bioos.domain.hrv.HrvTone

class HrvActions(
    val onBack: () -> Unit, val onStart: () -> Unit, val onCancel: () -> Unit, val onClose: () -> Unit,
    val onConnect: () -> Unit, val onDisconnect: () -> Unit
)

private fun HrvTone.tone(): BioTone = when (this) { HrvTone.OK -> BioTone.OK; HrvTone.WARN -> BioTone.WARN; HrvTone.DANGER -> BioTone.DANGER; HrvTone.NEUTRAL -> BioTone.NEUTRAL }

/**
 * Plansza „Pomiar HRV” (3.1; tylko z flagą „Nowy interfejs”, trasa `today:hrv`, wstecz = poprzedni ekran): karta pasa H9 (stan, sygnał, przypomnienie o baterii — wyłącznie z danych aplikacji),
 * pierścień odliczania 3 min, tętno i jakość nagrania, ostatni pomiar z trendem 7 dni. Stan protokołu trzyma [com.bioos.data.hr.MorningHrvService] — plansza go tylko pokazuje, więc wyjście z ekranu nie przerywa pomiaru.
 * RMSSD „na żywo” nie jest pokazywany (stan protokołu go nie dostarcza); surowe R-R zapisuje serwis jak dotąd.
 */
@Composable
fun NewHrvScreen(ui: HrvScreenUi, actions: HrvActions, deviceMessage: String? = null) {
    val view = LocalView.current
    val running = ui.phase == HrvPhase.PREPARING || ui.phase == HrvPhase.RECORDING
    if (running) DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    Column(Modifier.fillMaxSize().testTag("hrv_screen")) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.onBack, modifier = Modifier.size(BioTokens.MinTouch).testTag("hrv_back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć", tint = BioTokens.Text) }
            Text("Pomiar HRV", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.padding(start = 6.dp))
        }
        LazyColumn(Modifier.weight(1f).testTag("hrv_content"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (running) item { RingCard(ui) }
            ui.recording?.let { item { RecordingCard(it) } }
            item { DeviceCard(ui, actions, deviceMessage) }
            when (ui.phase) {
                HrvPhase.IDLE, HrvPhase.FAILED -> {
                    ui.message?.let { m -> item { Text(m, fontSize = BioTokens.Small, color = BioTokens.Danger, modifier = Modifier.testTag("hrv_message")) } }
                    item { BioCard(modifier = Modifier.testTag("hrv_steps")) { BioSectionLabel("Przed pomiarem"); ui.steps.forEach { Text(it, fontSize = BioTokens.Small, color = BioTokens.Text, modifier = Modifier.padding(top = 4.dp)) } } }
                }
                HrvPhase.PREPARING, HrvPhase.RECORDING -> Unit
                HrvPhase.SAVING -> item { BioCard { Text(ui.message.orEmpty(), fontSize = 15.sp, color = BioTokens.Text, modifier = Modifier.testTag("hrv_message")) } }
                HrvPhase.DONE -> item { BioCard(tone = if (ui.messageIsError) BioTone.DANGER else BioTone.OK) { Text(ui.message.orEmpty(), fontSize = 15.sp, color = if (ui.messageIsError) BioTokens.Danger else BioTokens.Text, modifier = Modifier.testTag("hrv_message")) } }
            }
            ui.attemptsNote?.let { note -> item { Text(note, fontSize = BioTokens.Small, color = BioTokens.Text) } }
            ui.last?.let { l ->
                item {
                    BioCard(modifier = Modifier.testTag("hrv_last")) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(l.title, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.testTag("hrv_last_title"))
                                Text(l.valueText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.testTag("hrv_last_value"))
                            }
                            if (l.trend.size >= 2) Sparkline(l.trend, Modifier.size(width = 96.dp, height = 36.dp).testTag("hrv_trend").semantics { contentDescription = "Trend HRV z 7 dni: ${l.trend.size} pomiarów" })
                        }
                        Text(if (l.trend.size >= 2) l.baselineText else l.baselineText + " Trend 7 dni: za mało pomiarów.", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 4.dp).testTag("hrv_baseline"))
                    }
                }
            }
            if (ui.last == null && (ui.phase == HrvPhase.IDLE || ui.phase == HrvPhase.FAILED)) {
                item {
                    BioCard {
                        BioSectionLabel("Ostatni pomiar")
                        Text("HRV —", style = BioTypography.typography.titleLarge, color = BioTokens.Text)
                        Text("Brak zapisanego pomiaru.", fontSize = BioTokens.Small, color = BioTokens.TextSecondary)
                    }
                }
            }
        }
        // pasek akcji POD listą (nie nakładka): nie zasłania treści
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (ui.phase) {
                HrvPhase.IDLE, HrvPhase.FAILED -> {
                    ui.startDisabledReason?.let { Text("! $it", fontSize = BioTokens.Helper, color = BioTokens.Warn, modifier = Modifier.testTag("hrv_start_reason")) }
                    Text(ui.autoSaveNote, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.testTag("hrv_autosave"))
                    Text(com.bioos.domain.hrv.HRV_DAY_RULE, fontSize = BioTokens.Helper,
                        color = BioTokens.TextSecondary, modifier = Modifier.testTag("hrv_day_rule"))
                    BioButton("Start pomiaru", actions.onStart, Modifier.fillMaxWidth().testTag("hrv_start"), enabled = ui.startEnabled, height = BioTokens.PrimaryActionHeight)
                }
                HrvPhase.PREPARING, HrvPhase.RECORDING -> {
                    Text(ui.autoSaveNote, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.testTag("hrv_autosave"))
                    BioButton("Przerwij", actions.onCancel, Modifier.fillMaxWidth().testTag("hrv_cancel"), kind = BioButtonKind.DANGER, height = BioTokens.PrimaryActionHeight, contentDescription = "Przerwij pomiar bez zapisu")
                }
                HrvPhase.SAVING -> Unit
                HrvPhase.DONE -> BioButton("Zamknij", actions.onClose, Modifier.fillMaxWidth().testTag("hrv_close"), height = BioTokens.PrimaryActionHeight)
            }
        }
    }
}

@Composable
private fun DeviceCard(ui: HrvScreenUi, actions: HrvActions, deviceMessage: String?) {
    val d = ui.device
    BioCard(modifier = Modifier.testTag("hrv_device")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(d.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.testTag("hrv_device_title"))
                Text(d.signal, fontSize = BioTokens.Helper, color = d.tone.tone().fg(), modifier = Modifier.testTag("hrv_device_signal"))
            }
            if (d.connected) BioChip("Rozłącz", actions.onDisconnect, Modifier.testTag("hrv_device_toggle"), tone = BioTone.NEUTRAL, enabled = ui.phase != HrvPhase.RECORDING && ui.phase != HrvPhase.PREPARING)
            else BioChip("Połącz", actions.onConnect, Modifier.testTag("hrv_device_toggle"), tone = BioTone.NEUTRAL)
        }
        Text(d.battery, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 4.dp).testTag("hrv_battery"))
        deviceMessage?.let { Text(it, fontSize = BioTokens.Helper, color = if ("Bez zgody" in it || "Zezwól" in it) BioTokens.Danger else BioTokens.Accent, modifier = Modifier.padding(top = 4.dp).testTag("hrv_device_message")) }
    }
}

@Composable
private fun RingCard(ui: HrvScreenUi) {
    val ring = ui.ring ?: return
    BioCard(modifier = Modifier.testTag("hrv_ring_card")) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            BioSectionLabel(if (ui.phase == HrvPhase.PREPARING) "Krok 1 z 2 · Przygotowanie" else "Krok 2 z 2 · Rejestracja R-R", tone = BioTone.OK)
            Box(Modifier.padding(top = 12.dp).size(180.dp).semantics { contentDescription = "Pomiar trwa: ${ring.center} ${ring.caption}" }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 12.dp.toPx(); val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(BioTokens.Outline, 0f, 360f, false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
                    drawArc(BioTokens.Accent, -90f, 360f * ring.fraction.coerceIn(0f, 1f), false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(ring.center, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.testTag("hrv_ring_center"))
                    Text(ring.caption, fontSize = BioTokens.Small, color = BioTokens.TextSecondary, modifier = Modifier.testTag("hrv_ring_caption"))
                }
            }
            ui.message?.let { Text(it, fontSize = BioTokens.Small, color = BioTokens.TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).testTag("hrv_message")) }
        }
    }
}

@Composable
private fun RecordingCard(recording: HrvRecordingUi) {
    BioCard {
        BioSectionLabel("Dane nagrania")
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RecordingMetric("Tętno", recording.bpm?.let { "$it BPM" } ?: "—", Modifier.weight(1f))
            RecordingMetric("Odstępy R-R", recording.intervals.toString(), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RecordingMetric("Artefakty", recording.artifactPct?.let { "$it%" } ?: "—", Modifier.weight(1f))
            RecordingMetric("Czas nagrania", recording.elapsed, Modifier.weight(1f))
        }
    }
}

@Composable
private fun RecordingMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, fontSize = BioTokens.Small, color = BioTokens.TextSecondary)
        Text(value, style = BioTypography.typography.titleLarge, color = BioTokens.Text)
    }
}

@Composable
private fun Sparkline(values: List<Double>, modifier: Modifier) {
    Canvas(modifier) {
        val min = values.min(); val max = values.max(); val span = (max - min).takeIf { it > 1e-9 } ?: 1.0
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = (size.height - 4.dp.toPx() * 2) * (1f - ((v - min) / span).toFloat()) + 4.dp.toPx()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, BioTokens.Accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Karta wejścia w „Dziś” i w check-inie porannym zamiast pełnego protokołu: stan pomiaru jedną linią + przejście do planszy „Pomiar HRV”. */
@Composable
fun HrvEntryCard(summary: String, progress: Float?, isError: Boolean = false, onOpen: () -> Unit) {
    BioCard(modifier = Modifier.testTag("hrv_entry"), tone = if (isError) BioTone.DANGER else BioTone.NEUTRAL) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BioSectionLabel("Pomiar HRV dnia", Modifier.weight(1f))
            Icon(Icons.Outlined.MonitorHeart, null, tint = if (isError) BioTokens.Danger else BioTokens.Warn, modifier = Modifier.size(20.dp))
        }
        Text(summary, fontSize = 14.sp, color = if (isError) BioTokens.Danger else BioTokens.Text, modifier = Modifier.padding(top = 10.dp).testTag("hrv_entry_summary"))
        progress?.let { androidx.compose.material3.LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = BioTokens.Accent, trackColor = BioTokens.Outline) }
        BioButton(if (progress != null) "Pokaż pomiar" else "Pomiar HRV", onOpen, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("hrv_entry_open"), kind = BioButtonKind.OUTLINED, icon = Icons.Outlined.FavoriteBorder)
    }
}

/** Podsumowanie stanu protokołu dla [HrvEntryCard] (jedna linia, tylko z tego, co zna serwis). */
fun hrvEntrySummary(ui: HrvScreenUi): Pair<String, Float?> = when (ui.phase) {
    HrvPhase.IDLE -> (ui.last?.let { it.title + ": " + it.valueText } ?: "Brak pomiaru — trzy minuty leżąc, z paskiem H9.") to null
    HrvPhase.FAILED -> ("Błąd pomiaru. " + ui.message.orEmpty()) to null
    HrvPhase.PREPARING -> (ui.message.orEmpty()) to ui.ring?.fraction
    HrvPhase.RECORDING -> ("Pomiar trwa — zostało ${ui.ring?.center}") to ui.ring?.fraction
    HrvPhase.SAVING -> "Zapisywanie wyniku…" to null
    HrvPhase.DONE -> (if (ui.messageIsError) ui.message.orEmpty() else ui.message?.lineSequence()?.firstOrNull().orEmpty()) to null
}
