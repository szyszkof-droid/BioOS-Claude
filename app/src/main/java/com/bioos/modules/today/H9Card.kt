package com.bioos.modules.today

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.SensorStatus
import com.bioos.domain.hrv.BatteryReminder
import com.bioos.sensors.H9Battery
import com.bioos.sensors.H9Control
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate

private val GREEN = Color(0xFF4ADE80)
private val YELLOW = Color(0xFFFACC15)
private val GRAY = Color(0xFF9CA3AF)

/** Ostrzeżenie o H9 (jedno połączenie BLE, brak pamięci) — używane na ekranie Dziś i przy starcie treningu. */
@Composable
fun H9MemoryNotice(modifier: Modifier = Modifier) {
    Text(
        "H9 nie ma pamięci i obsługuje jedno połączenie: trzymaj telefon przy sobie. Bez telefonu dane z treningu lub pomiaru przepadają.",
        style = MaterialTheme.typography.labelSmall, color = YELLOW, modifier = modifier
    )
}

/** Stan pasa, przycisk połącz/rozłącz (zgoda Bluetooth proszona dopiero tu), ostrzeżenie o braku pamięci i przypomnienie o baterii. */
@Composable
fun H9Card(bus: BioEventBus) {
    val context = LocalContext.current
    val hr by bus.heartRate.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val gate = rememberPermissionGate(Perms.ble(), "Bez zgody na Bluetooth nie połączę się z paskiem H9.") { message = it }

    val color = when (hr.status) {
        SensorStatus.LIVE -> GREEN
        SensorStatus.SCANNING, SensorStatus.CONNECTING, SensorStatus.CONNECTED_NO_DATA, SensorStatus.STALE -> YELLOW
        SensorStatus.ERROR -> MaterialTheme.colorScheme.error
        SensorStatus.DISCONNECTED -> GRAY
    }
    val active = hr.status != SensorStatus.DISCONNECTED && hr.status != SensorStatus.ERROR
    val nowMs = System.currentTimeMillis()
    val battery = remember(tick) { BatteryReminder.status(H9Battery.changedAtMs(context), nowMs) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pas Polar H9", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (hr.isFresh()) "Sygnał na żywo: ${hr.bpm} BPM" else hr.statusNote,
                        style = MaterialTheme.typography.bodySmall, color = color
                    )
                }
                if (active) OutlinedButton(onClick = { H9Control.stop(context); message = "Rozłączono pas." }) { Text("Rozłącz") }
                else Button(onClick = { gate { H9Control.start(context); message = "Łączę z paskiem — zwilż elektrody i załóż pas." } }) { Text("Połącz") }
            }
            H9MemoryNotice()
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if ("Bez zgody" in it || "Zezwól" in it) MaterialTheme.colorScheme.error else GREEN) }

            HorizontalDivider()
            Text(
                battery.message, style = MaterialTheme.typography.bodySmall,
                color = when (battery.level) { BatteryReminder.Level.OVERDUE -> MaterialTheme.colorScheme.error; BatteryReminder.Level.SOON -> YELLOW; else -> GRAY }
            )
            TextButton(onClick = { H9Battery.markChanged(context); tick++; message = "Zapisano: bateria wymieniona dzisiaj. Przypomnę za ok. 12 miesięcy." }) {
                Text(if (battery.level == BatteryReminder.Level.UNKNOWN) "Ustaw: bateria wymieniona dziś" else "Bateria wymieniona dzisiaj")
            }
        }
    }
}
