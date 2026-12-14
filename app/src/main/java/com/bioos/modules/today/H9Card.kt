package com.bioos.modules.today

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.SensorStatus
import com.bioos.domain.hrv.BatteryReminder
import com.bioos.sensors.H9Battery
import com.bioos.sensors.H9Control
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioChip
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate

/** Ostrzeżenie o H9 (jedno połączenie BLE, brak pamięci) — używane na ekranie Dziś i przy starcie treningu. */
@Composable
fun H9MemoryNotice(modifier: Modifier = Modifier) {
    Text(
        "H9 nie ma pamięci i obsługuje jedno połączenie: trzymaj telefon przy sobie. Bez telefonu dane z treningu lub pomiaru przepadają.",
        style = MaterialTheme.typography.labelSmall, color = BioTokens.Warn, modifier = modifier
    )
}

/** Stan pasa, przycisk połącz/rozłącz (zgoda Bluetooth proszona dopiero tu), ostrzeżenie o braku pamięci i przypomnienie o baterii. */
@Composable
fun H9Card(bus: BioEventBus) {
    val context = LocalContext.current
    val hr by bus.heartRate.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hr.status) {
        if (hr.status == SensorStatus.ERROR || hr.status == SensorStatus.LIVE) {
            message = null
        }
    }
    var tick by remember { mutableIntStateOf(0) }
    val gate = rememberPermissionGate(Perms.ble(), "Bez zgody na Bluetooth połączenie z paskiem H9 nie jest możliwe.") { message = it }

    val color = when (hr.status) {
        SensorStatus.LIVE -> BioTokens.Accent
        SensorStatus.SCANNING, SensorStatus.CONNECTING, SensorStatus.CONNECTED_NO_DATA, SensorStatus.STALE -> BioTokens.Warn
        SensorStatus.ERROR -> BioTokens.Danger
        SensorStatus.DISCONNECTED -> BioTokens.TextSecondary
    }
    val active = hr.status != SensorStatus.DISCONNECTED && hr.status != SensorStatus.ERROR
    val nowMs = System.currentTimeMillis()
    val battery = remember(tick) { BatteryReminder.status(H9Battery.changedAtMs(context), nowMs) }

    BioCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BioSectionLabel("Pas Polar H9")
                    Text(
                        if (hr.isFresh()) "Sygnał na żywo: ${hr.bpm} BPM" else hr.statusNote,
                        style = MaterialTheme.typography.bodySmall, color = color,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                if (active) BioChip("Rozłącz", { H9Control.stop(context); message = "Rozłączono pas." }, tone = BioTone.NEUTRAL)
                else BioChip("Połącz", { gate { H9Control.start(context); message = "Łączenie z paskiem — zwilż elektrody i załóż pas." } }, tone = BioTone.NEUTRAL)
            }
            H9MemoryNotice()
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if ("Bez zgody" in it || "Zezwól" in it) BioTokens.Danger else BioTokens.Accent) }

            HorizontalDivider(color = BioTokens.Outline)
            Text(
                battery.message, style = MaterialTheme.typography.bodySmall,
                color = when (battery.level) { BatteryReminder.Level.OVERDUE -> BioTokens.Danger; BatteryReminder.Level.SOON -> BioTokens.Warn; else -> BioTokens.TextSecondary }
            )
            BioButton(
                text = if (battery.level == BatteryReminder.Level.UNKNOWN) "Ustaw: bateria wymieniona dziś" else "Bateria wymieniona dzisiaj",
                onClick = { H9Battery.markChanged(context); tick++; message = "Zapisano: bateria wymieniona dzisiaj. Przypomnienie za ok. 12 miesięcy." },
                modifier = Modifier.fillMaxWidth(),
                kind = BioButtonKind.OUTLINED
            )
        }
    }
}
