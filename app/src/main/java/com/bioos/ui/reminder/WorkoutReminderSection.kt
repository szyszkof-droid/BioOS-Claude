package com.bioos.ui.reminder

import android.Manifest
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.bioos.domain.reminder.MorningReminderPlanner
import com.bioos.domain.reminder.WorkoutReminderPlanner
import com.bioos.reminder.CheckInReminder
import com.bioos.reminder.ReminderIntents
import com.bioos.reminder.WorkoutClockAlarm
import com.bioos.reminder.WorkoutReminder
import com.bioos.ui.newui.*
import com.bioos.ui.permissions.rememberPermissionGate
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun WorkoutReminderSection() {
    val context = LocalContext.current
    var saved by remember { mutableStateOf(WorkoutReminder.settings(context)) }
    val prefs = remember(context) { WorkoutReminder.prefs(context) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> saved = WorkoutReminder.settings(context) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var days by rememberSaveable { mutableIntStateOf(saved.days.sumOf { 1 shl it.ordinal }) }
    var time by rememberSaveable { mutableStateOf(if (saved.minute < 0) "" else MorningReminderPlanner.format(saved.minute)) }
    val selected = DayOfWeek.values().filter { days and (1 shl it.ordinal) != 0 }.toSet()
    val minute = runCatching { LocalTime.parse(time.trim(), DateTimeFormatter.ofPattern("H:mm").withResolverStyle(java.time.format.ResolverStyle.STRICT)) }
        .getOrNull()?.let { it.hour * 60 + it.minute }
    var message by remember { mutableStateOf<String?>(null) }
    fun allowed() = CheckInReminder.notificationsAllowed(context) && context.getSystemService(NotificationManager::class.java)
        .getNotificationChannel(WorkoutReminder.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    var notifications by remember { mutableStateOf(allowed()) }
    var unrestricted by remember { mutableStateOf(ReminderIntents.batteryUnrestricted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notifications = allowed()
        unrestricted = ReminderIntents.batteryUnrestricted(context)
        if (notifications) message = null
    }
    val ask = rememberPermissionGate(
        permissions = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
        deniedMessage = "Do wyświetlania przypomnień potrzebna jest zgoda na powiadomienia."
    ) { message = it }
    val vivo = ReminderIntents.isVivo()
    val format = DateTimeFormatter.ofPattern("EEE, dd.MM · HH:mm", Locale.forLanguageTag("pl")).withZone(ZoneId.systemDefault())
    BioCard {
        BioSectionLabel("Przed treningiem")
        Text("Przypomnienie o treningu", style = MaterialTheme.typography.titleLarge)
        Text("45 minut przed treningiem w wybrane dni tygodnia.", color = BioTokens.TextSecondary)
        listOf(listOf("Pon", "Wt", "Śr", "Czw"), listOf("Pt", "Sob", "Ndz")).forEachIndexed { row, labels ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { col, label ->
                    val bit = 1 shl (4 * row + col)
                    val checked = days and bit != 0
                    Surface(Modifier.weight(1f).heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox) {
                        days = days xor bit
                    }, shape = MaterialTheme.shapes.small,
                        color = if (checked) BioTokens.AccentContainer else BioTokens.SurfaceRaised) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(label, color = if (checked) BioTokens.Accent else BioTokens.TextSecondary)
                        }
                    }
                }
                if (labels.size == 3) Spacer(Modifier.weight(1f))
            }
        }
        OutlinedTextField(time, { time = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Godzina treningu") }, placeholder = { Text("HH:mm") }, isError = time.isNotBlank() && minute == null)
        HorizontalDivider()
        BioSectionLabel("Budzik w telefonie")
        val alarm = minute?.takeIf { selected.isNotEmpty() }?.let { WorkoutReminderPlanner.weeklyAlarm(selected, it) }
        val weekdayNames = alarm?.days?.sorted()?.joinToString(", ") {
            it.getDisplayName(java.time.format.TextStyle.SHORT, Locale.forLanguageTag("pl"))
        }
        if (alarm != null) Text("$weekdayNames · ${alarm.time}", color = BioTokens.Accent)
        Text(if (vivo) "Na vivo do sygnału przy wygaszonym ekranie najlepiej użyć budzika w Zegarze." else "Budzik dzwoni o wybranej porze. Dni i godzinę można później zmienić w Zegarze.",
            color = BioTokens.TextSecondary)
        var clockError by remember(alarm) { mutableStateOf(false) }
        BioButton("Dodaj budzik w Zegarze", {
            if (alarm != null) clockError = !WorkoutClockAlarm.open(context, alarm)
        }, Modifier.fillMaxWidth(), enabled = alarm != null, kind = if (vivo) BioButtonKind.PRIMARY else BioButtonKind.OUTLINED)
        BioButton("Otwórz listę budzików", {
            clockError = !WorkoutClockAlarm.showAlarms(context)
        }, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
        if (clockError) Text("! Nie udało się otworzyć aplikacji Zegar.", color = BioTokens.Warn)
        HorizontalDivider()
        BioSectionLabel("Powiadomienie GPT BioOS")
        if (vivo && !saved.enabled) Text("! Po uśpieniu aplikacji powiadomienie może pojawić się dopiero po jej otwarciu.", color = BioTokens.Warn)
        if (saved.enabled) {
            Text("Najbliższy trening · " + format.format(Instant.ofEpochMilli(saved.nextWorkout)))
            Text("Powiadomienie · " + format.format(Instant.ofEpochMilli(saved.nextWorkout - WorkoutReminderPlanner.LEAD_MS)),
                color = BioTokens.Accent)
            if (!saved.exact) Text("Android może opóźnić alarm przybliżony.", color = BioTokens.TextSecondary)
            if (!unrestricted || vivo) {
                val restriction = if (vivo) "vivo może wstrzymać powiadomienie nawet po wyłączeniu optymalizacji baterii." else "Uśpienie aplikacji może opóźnić sygnał."
                Text("! $restriction Po ponownym otwarciu przypomnienie pojawi się, jeśli trening jeszcze się nie zaczął.", color = BioTokens.Warn)
                BioButton("Ustawienia baterii dla przypomnień", {
                    if (!ReminderIntents.openBatterySettings(context)) message = "Otwórz ustawienia baterii dla GPT BioOS."
                }, kind = BioButtonKind.OUTLINED)
            }
        }
        if (!notifications && (saved.enabled || message != null)) {
            Text("! Powiadomienia są zablokowane.", color = BioTokens.Warn)
            BioButton("Ustawienia powiadomień", { ReminderIntents.openNotificationSettings(context) }, kind = BioButtonKind.OUTLINED)
        }
        message?.let { Text(it, color = BioTokens.Warn) }
        BioButton(if (saved.enabled) "Zapisz termin treningu" else "Włącz przypomnienie", {
            if (minute != null) ask {
                notifications = allowed()
                if (notifications) {
                    WorkoutReminder.save(context, selected, minute)
                    saved = WorkoutReminder.settings(context)
                    message = null
                } else message = "Sprawdź ustawienia powiadomień."
            }
        }, Modifier.fillMaxWidth(), kind = if (vivo) BioButtonKind.OUTLINED else BioButtonKind.PRIMARY, enabled = minute != null && selected.isNotEmpty() &&
            (!saved.enabled || saved.days != selected || saved.minute != minute))
        if (saved.enabled) BioButton("Wyłącz przypomnienie o treningu", {
            WorkoutReminder.disable(context)
            saved = WorkoutReminder.settings(context)
            message = null
        }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
    }
}
