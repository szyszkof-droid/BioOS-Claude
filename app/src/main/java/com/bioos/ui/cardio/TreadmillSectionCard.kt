package com.bioos.ui.cardio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.domain.cardio.TreadmillAcsm
import com.bioos.domain.cardio.TreadmillGait
import com.bioos.domain.cardio.TreadmillInput
import com.bioos.domain.cardio.TreadmillSessionLog
import com.bioos.domain.format.PolishDates
import com.bioos.sensors.FtmsUiState
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioChip
import com.bioos.ui.newui.BioChipRow
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import java.util.Locale

/**
 * Panel bieżni na ekranie Cardio (Etap 4):
 * - skanowanie i wybór bieżni Bluetooth FTMS (0x1826 / 0x2ACD) obok tętna z pasa Polar H9,
 * - kalkulator kosztu tlenowego ACSM (auto / chód / bieg: prędkość + nachylenie → VO₂, METs, VO₂/skurcz),
 * - zapis i usuwanie sesji bieżni oraz autopilot prędkości/nachylenia na kolejną sesję Strefy 2.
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
    onConnectFtmsDevice: ((String) -> Unit)? = null,
    onDeleteLog: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val pl = remember { Locale.forLanguageTag("pl-PL") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var speedText by rememberSaveable { mutableStateOf(recentLogs.firstOrNull()?.let { String.format(pl, "%.1f", it.speedKmh) } ?: "5,5") }
    var inclineText by rememberSaveable { mutableStateOf(recentLogs.firstOrNull()?.let { String.format(pl, "%.1f", it.inclinePct) } ?: "6,0") }
    var bpmText by rememberSaveable { mutableStateOf(liveBpm?.toString() ?: recentLogs.firstOrNull()?.avgBpm?.toString().orEmpty()) }
    var gaitName by rememberSaveable { mutableStateOf(TreadmillGait.AUTO.name) }
    var savedMsg by remember { mutableStateOf<String?>(null) }

    val gait = remember(gaitName) { runCatching { TreadmillGait.valueOf(gaitName) }.getOrDefault(TreadmillGait.AUTO) }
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

        // Lista wykrytych bieżni FTMS — świadomy wybór urządzenia na siłowni (E2)
        if (!ftmsState.connected && ftmsState.discovered.isNotEmpty() && onConnectFtmsDevice != null) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ftmsState.discovered.forEach { dev ->
                    BioButton(
                        text = "Połącz: ${dev.name} (${dev.rssi} dBm)",
                        onClick = { onConnectFtmsDevice(dev.address) },
                        modifier = Modifier.fillMaxWidth().testTag("ftms_pick_${dev.address}"),
                        kind = BioButtonKind.OUTLINED
                    )
                }
            }
        }

        ftmsState.latest?.let { s ->
            val liveSpeed = s.speedKmh
            val liveInc = s.inclinationPct ?: 0.0
            val liveAcsm = liveSpeed?.let { TreadmillAcsm.compute(it, liveInc, weightKg.toDouble(), liveBpm, gait) }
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
                text = when {
                    ftmsState.connected -> "Rozłącz FTMS"
                    ftmsState.scanning -> "Zatrzymaj skan"
                    ftmsState.active -> "Wyczyść FTMS"
                    else -> "Skanuj bieżnię FTMS"
                },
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
                BioChipRow(Modifier.testTag("treadmill_gait_chips")) {
                    listOf(
                        TreadmillGait.AUTO to "Auto",
                        TreadmillGait.WALK to "Chód",
                        TreadmillGait.RUN to "Bieg"
                    ).forEach { (g, label) ->
                        BioChip(
                            text = label,
                            onClick = { gaitName = g.name },
                            tone = if (gait == g) BioTone.OK else BioTone.NEUTRAL,
                            modifier = Modifier.testTag("treadmill_gait_${g.name}")
                        )
                    }
                }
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

                val parsedSpeed = TreadmillInput.parseSpeed(speedText)
                val parsedIncline = TreadmillInput.parseIncline(inclineText)
                val parsedBpm = bpmText.trim().toIntOrNull() ?: liveBpm

                if (parsedSpeed != null && parsedSpeed in 0.5..25.0 && parsedIncline != null && parsedIncline in 0.0..30.0) {
                    val acsm = TreadmillAcsm.compute(parsedSpeed, parsedIncline, weightKg.toDouble(), parsedBpm, gait)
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
                        val inc = parsedIncline
                        val hr = parsedBpm
                        if (sp != null && sp in 0.5..25.0 && inc != null && inc in 0.0..30.0 && hr != null && hr in 50..220) {
                            onSaveLog(TreadmillSessionLog(todayKey, sp, inc, hr))
                            savedMsg = "Zapisano sesję (${String.format(pl, "%.1f", sp)} km/h, ${String.format(pl, "%.1f", inc)}%, $hr bpm) ✓"
                        } else {
                            savedMsg = "Podaj prędkość (0,5–25 km/h), nachylenie (0–30%) oraz śr. tętno (50–220 bpm)."
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("treadmill_save"),
                    kind = BioButtonKind.PRIMARY
                )
                savedMsg?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = if (msg.endsWith("✓")) BioTokens.Accent else BioTokens.Warn)
                }

                var pendingDeleteIdx by rememberSaveable { mutableStateOf<Int?>(null) }
                pendingDeleteIdx?.let { delIdx ->
                    val target = recentLogs.getOrNull(delIdx)
                    if (target == null) {
                        pendingDeleteIdx = null
                    } else {
                        AlertDialog(
                            onDismissRequest = { pendingDeleteIdx = null },
                            containerColor = BioTokens.Surface,
                            title = { Text("Usunąć sesję bieżni?", color = BioTokens.Text) },
                            text = {
                                Text(
                                    "Sesja z dnia ${PolishDates.formatDayKey(target.dayKey)} (${String.format(pl, "%.1f", target.speedKmh)} km/h, ${String.format(pl, "%.1f", target.inclinePct)}%) zostanie usunięta.",
                                    color = BioTokens.TextSecondary
                                )
                            },
                            confirmButton = {
                                BioButton("Usuń", {
                                    pendingDeleteIdx = null
                                    savedMsg = null
                                    onDeleteLog?.invoke(delIdx)
                                }, kind = BioButtonKind.DANGER)
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingDeleteIdx = null }) { Text("Anuluj") }
                            }
                        )
                    }
                }

                if (recentLogs.isNotEmpty() && onDeleteLog != null) {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Ostatnie zapisane sesje bieżni:",
                            style = MaterialTheme.typography.labelMedium,
                            color = BioTokens.TextSecondary
                        )
                        recentLogs.take(5).forEachIndexed { idx, log ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${PolishDates.formatDayKey(log.dayKey)} · ${String.format(pl, "%.1f", log.speedKmh)} km/h · ${String.format(pl, "%.1f", log.inclinePct)}% · ${log.avgBpm} bpm",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BioTokens.Text,
                                    modifier = Modifier.weight(1f)
                                )
                                BioChip(
                                    text = "Usuń",
                                    onClick = { pendingDeleteIdx = idx },
                                    tone = BioTone.WARN,
                                    modifier = Modifier.testTag("treadmill_delete_$idx")
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
