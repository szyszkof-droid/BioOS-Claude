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
import com.bioos.domain.reminder.ReminderPlanner
import com.bioos.reminder.CheckInReminder
import kotlinx.coroutines.delay
import com.bioos.reminder.ReminderIntents
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.bioos.ui.newui.ReminderScheduleCards

private val GREEN = Color(0xFF4ADE80)
private val YELLOW = Color(0xFFFACC15)

/** Karta przypomnienia niedzielnego: przełącznik, stan trzech uprawnień, test powiadomienia i instrukcja dla vivo. */
@Composable
fun ReminderSection(settingsPage: Boolean = false) {
    val context = LocalContext.current
    // odświeżaj stan po powrocie z ustawień systemowych
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }

    // wynik alarmu zapisuje odbiornik w SharedPreferences (także gdy ekran jest otwarty) — odśwież widok od razu
    DisposableEffect(Unit) {
        val stop = CheckInReminder.observe(context) { tick++ }
        onDispose { stop() }
    }
    val testState = remember(tick) { CheckInReminder.testState(context) }
    // odliczanie i wykrycie „alarm nie przyszedł” bez ręcznego odświeżania
    LaunchedEffect(testState is ReminderPlanner.TestState.Pending) {
        while (CheckInReminder.testState(context) is ReminderPlanner.TestState.Pending) { delay(1000); tick++ }
    }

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
                val at = DateTimeFormatter.ofPattern("EEEE dd.MM.yyyy HH:mm").format(Instant.ofEpochMilli(r.atMs).atZone(ZoneId.systemDefault()))
                if (r.warning != null) show("Włączono (najbliżej: $at). ${r.warning}", true) else show("Włączono. Najbliższe przypomnienie: $at.", false)
            }
            is CheckInReminder.ScheduleResult.Failed -> { CheckInReminder.disable(context); show("Nie udało się włączyć: ${r.message}", true) }
        }
    }

    // Android 13+: zgodę na powiadomienia prosimy dopiero tutaj, w kontekście działania, które jej potrzebuje (nie hurtem przy starcie).
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pendingAction
        pendingAction = null
        if (granted && CheckInReminder.notificationsAllowed(context)) action?.invoke()
        else {
            show("Bez zgody na powiadomienia ta funkcja nie ma jak się pokazać. Zezwól w ustawieniach powiadomień aplikacji i spróbuj ponownie.", true)
            if (!ReminderIntents.openNotificationSettings(context)) show("Nie udało się otworzyć ustawień — otwórz ręcznie: Ustawienia → Aplikacje → BioOS → Powiadomienia.", true)
        }
    }

    /** Wykonuje [action] dopiero, gdy powiadomienia są dozwolone; w razie potrzeby prosi o zgodę lub kieruje do ustawień. */
    fun requireNotifications(action: () -> Unit) {
        val runtimeMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        when {
            CheckInReminder.notificationsAllowed(context) -> action()
            runtimeMissing -> { pendingAction = action; notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            else -> {
                show("Powiadomienia dla BioOS są wyłączone w systemie — włącz je, inaczej nic się nie pokaże.", true)
                if (!ReminderIntents.openNotificationSettings(context)) show("Nie udało się otworzyć ustawień — otwórz ręcznie: Ustawienia → Aplikacje → BioOS → Powiadomienia.", true)
            }
        }
    }

    fun onToggle(on: Boolean) {
        if (!on) { CheckInReminder.disable(context); show("Wyłączono przypomnienie.", false); return }
        requireNotifications { enableNow() }
    }

    fun startTestAlarm() {
        when (val r = CheckInReminder.scheduleTest(context)) {
            is CheckInReminder.ScheduleResult.Scheduled ->
                show("Test ustawiony — za 2 minuty powinien przyjść alarm. Możesz zablokować ekran i zamknąć aplikację." + (r.warning?.let { " $it" } ?: ""), r.warning != null)
            is CheckInReminder.ScheduleResult.Failed -> show(r.message, true)
        }
    }

    fun permissionSettings(open: (android.content.Context) -> Boolean) {
        if (!open(context)) show("Nie udało się otworzyć ustawień systemowych. Opcje BioOS są dostępne w ustawieniach aplikacji telefonu.", true)
    }
    fun testNotification() = requireNotifications {
        val posted = CheckInReminder.postNotification(context)
        show(if (posted) "Wysłano testowe powiadomienie." else "Nie udało się pokazać powiadomienia.", !posted)
    }

    if (settingsPage) {
        ReminderScheduleCards(status, testState, notifOk, exactOk, batteryOk, ::onToggle,
            onNotifications = { permissionSettings(ReminderIntents::openNotificationSettings) },
            onExactAlarm = { permissionSettings(ReminderIntents::openExactAlarmSettings) },
            onBattery = { permissionSettings(ReminderIntents::openBatterySettings) },
            onTestNotification = ::testNotification,
            onTestAlarm = { requireNotifications { startTestAlarm() } },
            message = message, messageIsError = messageIsError, showVivo = showVivo, onToggleVivo = { showVivo = !showVivo })
        if (showVivo) VivoInstructions(onOpenAutostart = { permissionSettings(ReminderIntents::openVivoAutostart) },
            onOpenBattery = { permissionSettings(ReminderIntents::openBatterySettings) })
        return
    }

    com.bioos.ui.newui.BioCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (status.enabled) "Przypomnienie: niedziela 08:00" else "Przypomnienie: wyłączone",
                        style = MaterialTheme.typography.titleSmall,
                        color = com.bioos.ui.newui.BioTokens.Text
                    )
                    Text(
                        if (status.enabled) "Włączone · „Czas na pomiary — 3 minuty”" else "Niedziela 08:00 · „Czas na pomiary — 3 minuty”",
                        style = MaterialTheme.typography.bodySmall,
                        color = com.bioos.ui.newui.BioTokens.TextSecondary
                    )
                }
                Switch(
                    checked = status.enabled,
                    onCheckedChange = ::onToggle,
                    colors = androidx.compose.material3.SwitchDefaults.colors(
                        checkedThumbColor = com.bioos.ui.newui.BioTokens.Background,
                        checkedTrackColor = com.bioos.ui.newui.BioTokens.Accent,
                        uncheckedThumbColor = com.bioos.ui.newui.BioTokens.TextSecondary,
                        uncheckedTrackColor = com.bioos.ui.newui.BioTokens.SurfaceRaised,
                        uncheckedBorderColor = com.bioos.ui.newui.BioTokens.Outline
                    )
                )
            }

            if (status.enabled) {
                val next = status.nextAtMs?.let { DateTimeFormatter.ofPattern("EEEE dd.MM.yyyy HH:mm").format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: "brak terminu (włącz ponownie)"
                Text("Następne: $next • tryb: " + when (status.mode) {
                    CheckInReminder.Mode.EXACT -> "alarm dokładny + zapas"
                    CheckInReminder.Mode.INEXACT -> "alarm niedokładny + zapas (możliwe opóźnienie)"
                    CheckInReminder.Mode.NONE -> "brak"
                }, style = MaterialTheme.typography.bodySmall)
            }
            when (val t = testState) {
                is ReminderPlanner.TestState.Pending -> Text(
                    "Test alarmu: czekam — zostało ${t.secondsLeft / 60}:${"%02d".format(t.secondsLeft % 60)}.",
                    style = MaterialTheme.typography.bodySmall, color = YELLOW
                )
                is ReminderPlanner.TestState.Missed -> Text(
                    "Test alarmu NIE zadziałał (minęło ${t.overdueSec} s po terminie). System zablokował alarm — sprawdź autostart i baterię (instrukcja vivo poniżej), potem powtórz test.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
                )
                else -> {}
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
                OutlinedButton(onClick = ::testNotification) { Text("Powiadomienie teraz") }
                OutlinedButton(onClick = { showVivo = !showVivo }) { Text(if (showVivo) "Ukryj instrukcję vivo" else "Instrukcja vivo") }
            }
            Button(
                onClick = { requireNotifications { startTestAlarm() } },
                enabled = testState !is ReminderPlanner.TestState.Pending,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Testowy alarm za 2 minuty") }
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
    com.bioos.ui.newui.BioCard(container = com.bioos.ui.newui.BioTokens.SurfaceRaised) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Ustawienia pracy w tle na vivo i iQOO", style = MaterialTheme.typography.titleSmall)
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
                "Stan autostartu można sprawdzić w ustawieniach telefonu. „Powiadomienie teraz” sprawdza wyświetlanie powiadomień. " +
                    "„Testowy alarm za 2 minuty” pozwala sprawdzić dostarczenie alarmu po zablokowaniu ekranu.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
