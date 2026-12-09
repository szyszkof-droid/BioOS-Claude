package com.bioos.ui.cardio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.domain.cardio.TreadmillAcsm
import com.bioos.domain.cardio.TreadmillSessionLog
import com.bioos.sensors.FtmsUiState
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import java.util.Locale

/**
 * Panel bieżni na ekranie Cardio (Etap 4):
 * - skanowanie i podgląd Bluetooth FTMS (0x1826 / 0x2ACD) obok tętna z pasa Polar H9,
 * - kalkulator kosztu tlenowego ACSM (chód / bieg: prędkość + nachylenie → VO₂, METs, VO₂/uderzenie),
 * - zapis sesji bieżni i autopilot prędkości/nachylenia na kolejną sesję Strefy 2.
 */
@Composable
fun TreadmillSectionCard(
    ftmsState: FtmsUiState,
    liveBpm: Int?,
    weightKg: Float,
    zone2Target: IntRange,
    restingBpm: Int,
    recentLogs: List<TreadmillSessionLog>,
    todayKey: String,
    onToggleFtmsScan: () -> Unit,
    onSaveLog: (TreadmillSessionLog) -> Unit,
    modifier: Modifier = Modifier
) {
    val pl = remember { Locale.forLanguageTag("pl-PL") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var speedText by rememberSaveable { mutableStateOf(recentLogs.firstOrNull()?.let { String.format(Locale.US, "%.1f", it.speedKmh) } ?: "5.5") }
    var inclineText by rememberSaveable { mutableStateOf(recentLogs.firstOrNull()?.let { String.format(Locale.US, "%.1f", it.inclinePct) } ?: "6.0") }
    var bpmText by rememberSaveable { mutableStateOf(liveBpm?.toString() ?: recentLogs.firstOrNull()?.avgBpm?.toString().orEmpty()) }
    var savedMsg by remember { mutableStateOf<String?>(null) }

    val recommendation = remember(recentLogs, zone2Target, restingBpm) {
        TreadmillAcsm.recommendNext(recentLogs, zone2Target, restingBpm)
    }

    BioCard(modifier.testTag("treadmill_card")) {
        BioSectionLabel("Bieżnia · FTMS i koszt O₂ (ACSM)")
        if (recommendation != null) {
            Text(
                recommendation.summary,
                style = MaterialTheme.typography.titleSmall,
                color = BioTokens.Accent,
                modifier = Modifier.padding(top = 4.dp).testTag("treadmill_recommendation")
            )
            Text(
                recommendation.reason,
                style = MaterialTheme.typography.bodySmall,
                color = BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 2.dp)
            )
        } else {
            Text(
                "Połącz bieżnię Bluetooth (FTMS) albo zapisz 1 sesję poniżej, aby wyliczać prędkość i nachylenie pod Strefę 2.",
                style = MaterialTheme.typography.bodySmall,
                color = BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // Status BLE FTMS na żywo
        Text(
            ftmsState.statusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (ftmsState.connected) BioTokens.Accent else BioTokens.TextSecondary,
            modifier = Modifier.padding(top = 6.dp).testTag("ftms_status")
        )
        ftmsState.latest?.let { s ->
            val liveSpeed = s.speedKmh
            val liveInc = s.inclinationPct ?: 0.0
            val liveAcsm = liveSpeed?.let { TreadmillAcsm.compute(it, liveInc, weightKg.toDouble(), liveBpm) }
            val parts = buildList {
                liveSpeed?.let { add("${String.format(pl, "%.1f", it)} km/h") }
                s.inclinationPct?.let { add("nachylenie ${String.format(pl, "%.1f", it)}%") }
                s.totalDistanceMeters?.let { add("${it} m") }
                s.positiveElevationGainM?.let { add("+${String.format(pl, "%.0f", it)} m") }
                liveAcsm?.let { add("VO₂ ${String.format(pl, "%.1f", it.vo2MlKgMin)} ml/kg/min") }
            }
            if (parts.isNotEmpty()) {
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = BioTokens.DataBlue,
                    modifier = Modifier.padding(top = 4.dp).testTag("ftms_live_metrics")
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BioButton(
                text = if (ftmsState.active) "Rozłącz FTMS" else "Skanuj bieżnię FTMS",
                onClick = onToggleFtmsScan,
                modifier = Modifier.weight(1f).testTag("ftms_toggle"),
                kind = if (ftmsState.active) BioButtonKind.OUTLINED else BioButtonKind.GHOST
            )
            BioButton(
                text = if (expanded) "Ukryj kalkulator" else "Kalkulator i zapis",
                onClick = { expanded = !expanded },
                modifier = Modifier.weight(1f).testTag("treadmill_expand"),
                kind = BioButtonKind.OUTLINED
            )
        }

        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = speedText,
                        onValueChange = { speedText = it; savedMsg = null },
                        label = { Text("Prędkość (km/h)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("treadmill_speed_input")
                    )
                    OutlinedTextField(
                        value = inclineText,
                        onValueChange = { inclineText = it; savedMsg = null },
                        label = { Text("Nachylenie (%)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("treadmill_incline_input")
                    )
                }
                OutlinedTextField(
                    value = bpmText,
                    onValueChange = { bpmText = it; savedMsg = null },
                    label = { Text("Śr. tętno z H9 (bpm)") },
                    placeholder = { Text(liveBpm?.toString() ?: "np. 130") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("treadmill_bpm_input")
                )
                val parsedSpeed = speedText.trim().replace(',', '.').toDoubleOrNull()
                val parsedIncline = inclineText.trim().replace(',', '.').toDoubleOrNull() ?: 0.0
                val parsedBpm = bpmText.trim().toIntOrNull() ?: liveBpm

                if (parsedSpeed != null && parsedSpeed > 0.5) {
                    val acsm = TreadmillAcsm.compute(parsedSpeed, parsedIncline, weightKg.toDouble(), parsedBpm)
                    val modeText = if (acsm.usedRunningFormula) "bieg" else "chód"
                    val perBeatText = acsm.vo2PerBeat?.let { " · ${String.format(pl, "%.3f", it)} ml O₂/skurcz" }.orEmpty()
                    Text(
                        "ACSM ($modeText): ${String.format(pl, "%.1f", acsm.vo2MlKgMin)} ml/kg/min (${String.format(pl, "%.1f", acsm.mets)} MET)$perBeatText",
                        style = MaterialTheme.typography.bodySmall,
                        color = BioTokens.DataBlue,
                        modifier = Modifier.testTag("treadmill_acsm_preview")
                    )
                }
                BioButton(
                    text = "Zapisz sesję bieżni do autopilota",
                    onClick = {
                        val sp = parsedSpeed
                        val hr = parsedBpm
                        if (sp != null && sp > 0.5 && hr != null && hr in 50..220) {
                            onSaveLog(TreadmillSessionLog(todayKey, sp, parsedIncline.coerceAtLeast(0.0), hr))
                            savedMsg = "Zapisano sesję (${String.format(pl, "%.1f", sp)} km/h, ${String.format(pl, "%.1f", parsedIncline)}%, $hr bpm) ✓"
                        } else {
                            savedMsg = "Podaj poprawną prędkość (> 0,5 km/h) oraz średnie tętno (50–220 bpm)."
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("treadmill_save"),
                    kind = BioButtonKind.PRIMARY
                )
                savedMsg?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = if (msg.endsWith("✓")) BioTokens.Accent else BioTokens.Warn)
                }
            }
        }
    }
}
