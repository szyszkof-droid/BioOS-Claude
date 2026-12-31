package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.GpsSnapshot
import com.bioos.core.bus.StepSnapshot
import com.bioos.domain.cardio.CardioSessionText
import com.bioos.domain.format.PolishNumbers
import java.util.Locale

@Composable
internal fun NewCardioScreen(
    startedAt: Long?, now: Long, ready: Boolean, distance: Double?, gps: GpsSnapshot, steps: StepSnapshot,
    bpm: Int?, target: IntRange, calculated: IntRange?, onApply: () -> Unit, follow: Boolean, onFollow: () -> Unit,
    sessionCount: Int, showSessions: Boolean, onToggleSessions: () -> Unit, onSessionAction: () -> Unit,
    routeMap: @Composable () -> Unit, sessions: @Composable () -> Unit,
    restingSource: String, maximumSource: String, updateRest: Boolean, onMorning: () -> Unit,
    planHeadline: String? = null, planReason: String? = null, hrr60Notice: String? = null,
    dfaNote: String? = null,
    safetyAlert: com.bioos.domain.cardio.LiveCardioSafetyGuard.SafetyAlert? = null,
    intervalSection: (@Composable () -> Unit)? = null,
    treadmillSection: (@Composable () -> Unit)? = null,
    interrupted: Boolean = false
) {
    val active = startedAt != null
    val fix = active && gps.active && gps.latitude != null && gps.longitude != null
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (safetyAlert != null) {
                BioCard(tone = BioTone.DANGER, modifier = Modifier.testTag("cardio_safety_alert")) {
                    BioSectionLabel("Bezpieczeństwo sesji", tone = BioTone.DANGER)
                    Text(safetyAlert.title, style = MaterialTheme.typography.titleMedium, color = BioTokens.Danger)
                    Text(safetyAlert.message, style = MaterialTheme.typography.bodySmall)
                }
            }
            BioCard {
                BioSectionLabel("Cardio i GPS")
                Text(if (interrupted) "Zapis GPS przerwany" else if (active) "Sesja w toku" else "Trening w terenie", style = MaterialTheme.typography.titleLarge, color = BioTokens.Text)
                if (interrupted) Text(com.bioos.domain.cardio.GpsTimeline.INTERRUPTED_NOTE, color = BioTokens.Warn)
            if (hrr60Notice != null) {
                    Text(hrr60Notice, style = MaterialTheme.typography.bodyMedium, color = BioTokens.Accent,
                        modifier = Modifier.padding(top = 4.dp).testTag("cardio_hrr60_notice"))
                }
                if (planHeadline != null) {
                    Text(planHeadline, style = MaterialTheme.typography.bodyMedium, color = BioTokens.Text,
                        modifier = Modifier.padding(top = 4.dp).testTag("cardio_plan_headline"))
                }
                if (planReason != null && !active) {
                    Text(planReason, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary,
                        modifier = Modifier.padding(top = 2.dp).testTag("cardio_plan_reason"))
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val seconds = startedAt?.let { (now - it).coerceAtLeast(0) / 1000 }
                    CardioMetric("Czas sesji", seconds?.let { String.format(Locale.ROOT, "%02d:%02d:%02d",
                        it / 3600, it / 60 % 60, it % 60) } ?: "—", Modifier.weight(1f))
                    CardioMetric("Dystans GPS", distance?.takeIf { active }?.let(CardioSessionText::km) ?: "—", Modifier.weight(1f))
                }
                val count = if (!steps.hasReading) "—" else (if (steps.approximate) "≈ " else "") + steps.stepsToday
                Text("Kroki dziś: $count" + if (steps.hasReading) " · ok. ${CardioSessionText.km(steps.estimatedMetersToday)}" else "",
                    style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            }
            BioCard {
                BioSectionLabel("Tętno · Polar H9")
                Text(bpm?.let { "$it bpm" } ?: "—", style = MaterialTheme.typography.headlineMedium)
                val zone = when {
                    bpm == null -> "! Brak aktualnego sygnału z pasa H9"
                    bpm > target.last -> "! Powyżej strefy 2"
                    bpm < target.first -> "Poniżej strefy 2"
                    else -> "W strefie 2"
                }
                Text(zone, style = MaterialTheme.typography.bodyMedium,
                    color = if (bpm == null || bpm > target.last) BioTokens.Warn else if (bpm in target) BioTokens.Accent else BioTokens.TextSecondary)
                Text("Cel strefy 2: ${target.first}–${target.last} bpm", style = MaterialTheme.typography.bodyMedium, color = BioTokens.Accent)
                Text("Spokojne cardio · tempo pozwalające swobodnie mówić pełnymi zdaniami.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                if (dfaNote != null) {
                    Text(dfaNote, style = MaterialTheme.typography.bodySmall, color = BioTokens.Accent,
                        modifier = Modifier.padding(top = 4.dp).testTag("cardio_dfa_note"))
                }
                if (!active) {
                    androidx.compose.material3.HorizontalDivider(color = BioTokens.Outline, modifier = Modifier.padding(vertical = 4.dp))
                    Text("Proponowany zakres: " + (calculated?.let { "${it.first}–${it.last} bpm" } ?: "—"), style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                    Text(restingSource, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    Text("$maximumSource · oszacowanie celu metodą Karvonena (50–62% rezerwy).", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    if (calculated != null && (calculated != target || updateRest)) {
                        BioButton("Zastosuj do spokojnego cardio", onApply, Modifier.fillMaxWidth())
                    }
                    BioButton("Poranny pomiar z H9", onMorning, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
                }
            }
            if (intervalSection != null) intervalSection()
            if (treadmillSection != null) treadmillSection()
            BioSectionLabel("Trasa GPS")
            Text(when {
                fix -> "Dokładność: ${gps.accuracyMeters?.let { "±${PolishNumbers.trimmed(it.toDouble())} m" } ?: "—"} · Prędkość: ${PolishNumbers.dec1(gps.speedMps * 3.6)} km/h"
                active -> if (gps.active) "Oczekiwanie na pozycję GPS" else "! ${gps.statusNote}"
                else -> "Po rozpoczęciu sesji na mapie pojawi się rejestrowana trasa."
            }, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            Box(Modifier.fillMaxWidth().height(250.dp).clip(BioTokens.shapes.large)) { routeMap() }
            Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
            if (distance != null && active) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Poniżej celu", style = MaterialTheme.typography.labelSmall, color = BioTokens.Accent)
                    Text("Strefa 2", style = MaterialTheme.typography.labelSmall, color = BioTokens.DataBlue)
                    Text("Powyżej celu", style = MaterialTheme.typography.labelSmall, color = BioTokens.Warn)
                    Text("Brak tętna", style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
                }
            }
            BioButton(if (follow) "Śledzenie pozycji: włączone" else "Śledzenie pozycji: wyłączone", onFollow,
                Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            BioButton(if (showSessions) "Ukryj ostatnie sesje" else "Ostatnie sesje ($sessionCount)", onToggleSessions,
                Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            if (showSessions) sessions()
        }
        BioBottomActionBar(solid = true) {
            BioButton(if (active) "Zakończ GPS" else "Start GPS", onSessionAction, Modifier.fillMaxWidth().testTag("cardio_action"),
                kind = if (active) BioButtonKind.OUTLINED else BioButtonKind.PRIMARY, enabled = ready)
        }
    }
}

@Composable
private fun CardioMetric(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}
