package com.bioos.modules.checkin

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.bioos.reminder.CheckInReminder
import com.bioos.reminder.ReminderIntents
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val GREEN = Color(0xFF4ADE80)
private val YELLOW = Color(0xFFFACC15)

/** Karta przypomnienia niedzielnego: przełącznik, stan trzech uprawnień, test powiadomienia i instrukcja dla vivo. */
@Composable
fun ReminderSection() {
    val context = LocalContext.current
    // odświeżaj stan po powrocie z ustawień systemowych
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }

    val status = remember(tick) { CheckInReminder.status(context) }
    val notifOk = remember(tick) { CheckInReminder.notificationsAllowed(context) }
    val exactOk = remember(tick) { CheckInReminder.canScheduleExact(context) }
    val batteryOk = remember(tick) { ReminderIntents.batteryUnrestricted(context) }

    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var showVivo by remember { mutableStateOf(ReminderIntents.isVivo()) }
    fun show(t: String, error: Boolean) { message = t; messageIsError = error; tick++ }

    fun enableNow() {
        when (val r = CheckInReminder.enable(context)) {
            is CheckInReminder.ScheduleResult.Scheduled -> {
                val at = DateTimeFormatter.ofPattern("EEEE dd.MM HH:mm").format(Instant.ofEpochMilli(r.atMs).atZone(ZoneId.systemDefault()))
                if (r.warning != null) show("Włączono (najbliżej: $at). ${r.warning}", true) else show("Włączono. Najbliższe przypomnienie: $at.", false)
            }
            is CheckInReminder.ScheduleResult.Failed -> { CheckInReminder.disable(context); show("Nie udało się włączyć: ${r.message}", true) }
        }
    }

    // Android 13+: zgoda na powiadomienia prosimy dopiero tutaj, w kontekście (a nie hurtem przy starcie).
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && CheckInReminder.notificationsAllowed(context)) enableNow()
        else {
            show("Bez zgody na powiadomienia przypomnienie nie ma jak się pokazać. Zezwól w ustawieniach powiadomień aplikacji i włącz ponownie.", true)
            if (!ReminderIntents.openNotificationSettings(context)) show("Nie udało się otworzyć ustawień — otwórz ręcznie: Ustawienia → Aplikacje → BioOS → Powiadomienia.", true)
        }
    }

    fun onToggle(on: Boolean) {
        if (!on) { CheckInReminder.disable(context); show("Wyłączono przypomnienie.", false); return }
        val runtimeMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        when {
            runtimeMissing -> notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            !CheckInReminder.notificationsAllowed(context) -> {
                show("Powiadomienia dla BioOS są wyłączone w systemie — włącz je, inaczej przypomnienie się nie pokaże.", true)
                if (!ReminderIntents.openNotificationSettings(context)) show("Nie udało się otworzyć ustawień — otwórz ręcznie: Ustawienia → Aplikacje → BioOS → Powiadomienia.", true)
            }
            else -> enableNow()
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Przypomnienie: niedziela 08:00", style = MaterialTheme.typography.titleSmall)
                    Text("„Czas na pomiary — 3 minuty”", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
                Switch(checked = status.enabled, onCheckedChange = ::onToggle)
            }

            if (status.enabled) {
                val next = status.nextAtMs?.let { DateTimeFormatter.ofPattern("EEEE dd.MM HH:mm").format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "brak terminu (włącz ponownie)"
                Text("Następne: $next • tryb: " + when (status.mode) {
                    CheckInReminder.Mode.EXACT -> "alarm dokładny + zapas"
                    CheckInReminder.Mode.INEXACT -> "alarm niedokładny + zapas (możliwe opóźnienie)"
                    CheckInReminder.Mode.NONE -> "brak"
                }, style = MaterialTheme.typography.bodySmall)
            }
            status.lastStatus?.let { Text("Ostatnie zdarzenie: $it", style = MaterialTheme.typography.labelSmall, color = Color.Gray) }

            StatusRow("Powiadomienia", notifOk, "dozwolone", "wyłączone") {
                if (!ReminderIntents.openNotificationSettings(context)) show("Nie udało się otworzyć ustawień powiadomień — otwórz ręcznie w ustawieniach aplikacji.", true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                StatusRow("Alarmy dokładne", exactOk, "dozwolone", "brak zgody (przypomnienie może się spóźnić)") {
                    if (!ReminderIntents.openExactAlarmSettings(context)) show("Nie udało się otworzyć ustawienia „Alarmy i przypomnienia” — otwórz ręcznie w ustawieniach aplikacji.", true)
                }
            }
            StatusRow("Bateria", batteryOk, "bez ograniczeń", "ograniczona (system może ubić alarm)") {
                if (!ReminderIntents.openBatterySettings(context)) show("Nie udało się otworzyć ustawień baterii — otwórz ręcznie w ustawieniach aplikacji.", true)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (!CheckInReminder.notificationsAllowed(context)) show("Powiadomienia są wyłączone — test nie może się pokazać. Włącz je (wiersz „Powiadomienia”).", true)
                    else if (CheckInReminder.postNotification(context)) show("Wysłano testowe powiadomienie.", false)
                    else show("Nie udało się pokazać powiadomienia (szczegóły w logu).", true)
                }) { Text("Testuj teraz") }
                OutlinedButton(onClick = { showVivo = !showVivo }) { Text(if (showVivo) "Ukryj instrukcję vivo" else "Instrukcja vivo") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (messageIsError) MaterialTheme.colorScheme.error else GREEN) }

            if (showVivo) VivoInstructions(onOpenAutostart = {
                if (!ReminderIntents.openVivoAutostart(context)) show("Nie udało się otworzyć ekranu autostartu — wykonaj kroki ręcznie.", true)
            }, onOpenBattery = {
                if (!ReminderIntents.openBatterySettings(context)) show("Nie udało się otworzyć ustawień baterii — wykonaj kroki ręcznie.", true)
            })
        }
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean, okText: String, badText: String, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("$label: " + if (ok) okText else badText, style = MaterialTheme.typography.bodySmall, color = if (ok) GREEN else YELLOW, modifier = Modifier.weight(1f))
        TextButton(onClick = onFix) { Text(if (ok) "Zmień" else "Napraw") }
    }
}

@Composable
private fun VivoInstructions(onOpenAutostart: () -> Unit, onOpenBattery: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Telefony vivo/iQOO ubijają aplikacje w tle", style = MaterialTheme.typography.titleSmall)
            Text(
                "Funtouch OS/OriginOS potrafi zablokować alarm nawet z uprawnieniem. Żeby niedzielne przypomnienie przyszło, ustaw 4 rzeczy " +
                    "(nazwy ekranów zależą od wersji systemu):",
                style = MaterialTheme.typography.bodySmall
            )
            Text("1. Autostart: Ustawienia → Aplikacje → Autostart (lub Zarządzanie uprawnieniami → Autostart) → włącz dla BioOS.", style = MaterialTheme.typography.bodySmall)
            Text("2. Bateria: Ustawienia → Bateria → Wysokie zużycie baterii w tle → zezwól BioOS (albo „Bez ograniczeń”).", style = MaterialTheme.typography.bodySmall)
            Text("3. Aplikacje ostatnie: otwórz widok ostatnich aplikacji, przytrzymaj kartę BioOS i wybierz kłódkę/„Zablokuj” — wtedy „Wyczyść wszystko” jej nie zabije.", style = MaterialTheme.typography.bodySmall)
            Text("4. Alarmy: Ustawienia → Aplikacje → BioOS → Alarmy i przypomnienia → zezwól (wiersz „Alarmy dokładne” wyżej).", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenAutostart) { Text("Otwórz autostart") }
                OutlinedButton(onClick = onOpenBattery) { Text("Otwórz baterię") }
            }
            Text(
                "Autostartu nie da się sprawdzić z poziomu aplikacji, dlatego jedyną pewną weryfikacją jest przypomnienie w najbliższą niedzielę. " +
                    "Dla szybkiego testu użyj „Testuj teraz” (sprawdza tylko powiadomienia, nie alarm).",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray
            )
        }
    }
}
