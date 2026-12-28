package com.bioos.modules.today

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.BioEventBus
import com.bioos.data.hr.MorningHrvService
import com.bioos.data.hr.MorningHrvService.ProtocolState
import com.bioos.domain.readiness.HrvBaseline

private val GREEN = Color(0xFF4ADE80)
private val YELLOW = Color(0xFFFACC15)

/**
 * Poranny protokół HRV (3 min leżąc). Stan trzyma [MorningHrvService] — ekran tylko go pokazuje, więc wyjście z ekranu
 * nie gubi pomiaru, a wynik i błędy zawsze są widoczne.
 */
@Composable
fun MorningHrvCard(service: MorningHrvService, bus: BioEventBus, baseline: HrvBaseline?, onNeedConnection: () -> Unit) {
    val state by service.state.collectAsState()
    val hr by bus.heartRate.collectAsState()
    val view = LocalView.current
    val running = state is ProtocolState.Preparing || state is ProtocolState.Recording
    DisposableEffect(running) {
        view.keepScreenOn = running // ekran nie gaśnie w trakcie pomiaru
        onDispose { view.keepScreenOn = false }
    }
    val p = service.protocolParams

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Poranny pomiar HRV (${p.durationSec / 60} min, leżąc)", style = MaterialTheme.typography.titleSmall)

            when (val s = state) {
                ProtocolState.Idle, is ProtocolState.Failed -> {
                    if (s is ProtocolState.Failed) {
                        Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Text("1. Zwilż elektrody pasa wodą i załóż go na klatkę.", style = MaterialTheme.typography.bodySmall)
                    Text("2. Połóż się na plecach rano, po toalecie. Oddychaj spokojnie, nie mów i nie ruszaj się.", style = MaterialTheme.typography.bodySmall)
                    Text("3. Trzymaj telefon przy sobie — H9 nie ma pamięci, bez telefonu pomiar przepadnie.", style = MaterialTheme.typography.bodySmall)
                    Text("4. Najpierw ${p.prepSec} s przygotowania (leż spokojnie), potem pomiar ${p.durationSec / 60} min.", style = MaterialTheme.typography.bodySmall)
                    if (!hr.isFresh()) {
                        Text("Pas nie przesyła tętna (${hr.statusNote}) — połącz go w karcie H9 poniżej.", style = MaterialTheme.typography.bodySmall, color = YELLOW)
                    }
                    baselineLine(baseline)
                    Text(com.bioos.domain.hrv.HRV_DAY_RULE, style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { service.reset(); if (service.start() != null) onNeedConnection() },
                        enabled = hr.isFresh(), modifier = Modifier.fillMaxWidth()
                    ) { Text("Start pomiaru") }
                }
                is ProtocolState.Preparing -> {
                    Text("Leż spokojnie — pomiar zacznie się za ${s.secondsLeft} s", style = MaterialTheme.typography.titleMedium, color = YELLOW)
                    LinearProgressIndicator(progress = { 1f - s.secondsLeft.toFloat() / s.totalSec }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { service.cancel() }, modifier = Modifier.fillMaxWidth()) { Text("Anuluj") }
                }
                is ProtocolState.Recording -> {
                    val left = (s.totalSec - s.elapsedSec).coerceAtLeast(0)
                    Text("Pomiar trwa — zostało ${left / 60}:${"%02d".format(left % 60)}", style = MaterialTheme.typography.titleMedium, color = GREEN)
                    LinearProgressIndicator(progress = { s.elapsedSec.toFloat() / s.totalSec }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Uderzeń: ${s.beats} • artefakty: ${s.artifactPct}% • tętno: ${hr.bpm ?: "—"} BPM. Leż spokojnie, oddychaj równo.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { service.cancel() }, modifier = Modifier.fillMaxWidth()) { Text("Anuluj (nic nie zapiszę)") }
                }
                ProtocolState.Saving -> {
                    Text("Zapisuję wynik…", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is ProtocolState.Done -> {
                    val r = s.result
                    Text(
                        if (s.accepted) "HRV (RMSSD): ${"%.0f".format(r.rmssdMs)} ms • tętno spoczynkowe: ${r.restingBpm ?: "—"} BPM"
                        else "Pomiar odrzucony",
                        style = MaterialTheme.typography.titleMedium, color = if (s.accepted) GREEN else MaterialTheme.colorScheme.error
                    )
                    Text(s.message, style = MaterialTheme.typography.bodySmall)
                    if (s.accepted && r.rmssdMs != null) {
                        val b = baseline
                        Text(
                            if (b != null) "To ${(r.rmssdMs / b.meanMs * 100).toInt()}% Twojej normy (${"%.0f".format(b.meanMs)} ms, średnia z ${b.days} dni)."
                            else "Norma 7 dni: zbieram dane (min. ${com.bioos.domain.readiness.ReadinessMath.BASELINE_MIN_DAYS} dni pomiarów) — jeszcze bez oceny.",
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray
                        )
                    }
                    OutlinedButton(onClick = { service.reset() }, modifier = Modifier.fillMaxWidth()) { Text("Zamknij") }
                }
            }
        }
    }
}

@Composable
private fun baselineLine(baseline: HrvBaseline?) {
    Text(
        if (baseline != null) "Twoja norma HRV: ${"%.0f".format(baseline.meanMs)} ms (średnia z ${baseline.days} dni)."
        else "Norma HRV: zbieram dane — potrzebne min. ${com.bioos.domain.readiness.ReadinessMath.BASELINE_MIN_DAYS} dni pomiarów w ostatnich 7.",
        style = MaterialTheme.typography.labelSmall, color = Color.Gray
    )
}
