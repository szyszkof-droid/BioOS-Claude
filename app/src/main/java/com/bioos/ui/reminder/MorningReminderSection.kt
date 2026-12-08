package com.bioos.ui.reminder

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.reminder.MorningReminderPlanner
import com.bioos.reminder.CheckInReminder
import com.bioos.reminder.MorningReminder
import com.bioos.reminder.ReminderIntents
import com.bioos.ui.permissions.rememberPermissionGate
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.ReminderTimeRow

/** Stan sekcji „Przypomnienie poranne” (czysty opis do wyświetlenia; testowalny bez Androida). */
data class MorningReminderUi(
    val enabled: Boolean, val minuteOfDay: Int, val nextAtMs: Long?, val lastStatus: String?,
    val notificationsOk: Boolean, val batteryOk: Boolean, val message: String?
)

class MorningReminderActions(val onToggle: (Boolean) -> Unit, val onPickTime: () -> Unit, val onOpenBattery: () -> Unit, val onOpenNotificationSettings: () -> Unit)

/**
 * Ustawienia → „Przypomnienie poranne” (2g2, tylko nowy interfejs): przełącznik DOMYŚLNIE WYŁĄCZONY + godzina (podpowiedź 06:30), przypomnienie „około” godziny (okno ±15 min),
 * neutralna treść „Poranek — 1 minuta”. Włączenie prosi o zgodę na powiadomienia w kontekście (Android 13+); odmowa = komunikat i droga ręczna (karta Poranek na Dziś).
 * Krótka podpowiedź o optymalizacji baterii (vivo) z przyciskiem otwierającym ustawienia — bez wymuszania.
 */
@Composable
fun MorningReminderView(ui: MorningReminderUi, actions: MorningReminderActions) {
    BioCard(Modifier.fillMaxWidth().testTag("morning_reminder_section")) {
        BioSectionLabel("Codzienny poranek")
        ReminderTimeRow(MorningReminderPlanner.format(ui.minuteOfDay), ui.enabled, "codziennie",
            "Codzienne przypomnienie poranne", actions.onToggle, Modifier.testTag("morning_reminder_switch"))
        Text("„${MorningReminderPlanner.NOTIFICATION_TITLE}” pojawia się w oknie ±${MorningReminderPlanner.WINDOW_HALF_MIN} min, jeśli poranek czeka jeszcze na zapis.",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        BioButton("Zmień godzinę · ${MorningReminderPlanner.format(ui.minuteOfDay)}" +
            if (ui.minuteOfDay == MorningReminderPlanner.DEFAULT_MINUTE_OF_DAY) " (podpowiedź)" else "",
            actions.onPickTime, Modifier.fillMaxWidth().testTag("morning_reminder_time"), kind = BioButtonKind.OUTLINED)
        if (ui.enabled) ui.nextAtMs?.let {
            Text("Następne przypomnienie: około ${PolishDates.formatDayKey(DayKeys.of(it))} ${MorningReminderPlanner.format(ui.minuteOfDay)}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("morning_reminder_next"))
        }
        if (ui.enabled) ui.lastStatus?.let { Text("Stan: $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("morning_reminder_last")) }
        if (ui.enabled && !ui.notificationsOk) {
            Text("! Powiadomienia wyłączone w systemie.", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn, modifier = Modifier.testTag("morning_reminder_no_notifications"))
            BioButton("Otwórz ustawienia powiadomień", actions.onOpenNotificationSettings, kind = BioButtonKind.OUTLINED)
        }
        Text(
            "W razie opóźnień warto sprawdzić optymalizację baterii dla BioOS.",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.testTag("morning_reminder_battery_hint")
        )
        if (!ui.batteryOk && ui.enabled) BioButton("Otwórz ustawienia baterii", actions.onOpenBattery,
            Modifier.testTag("morning_reminder_battery"), kind = BioButtonKind.GHOST)
        ui.message?.let { Text("! $it", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn, modifier = Modifier.padding(top = 2.dp).testTag("morning_reminder_message")) }
    }
}

@Composable
fun MorningReminderSection() {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(MorningReminder.settings(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    fun refresh() { settings = MorningReminder.settings(context) }
    var notificationsOk by remember { mutableStateOf(CheckInReminder.notificationsAllowed(context)) }
    var batteryOk by remember { mutableStateOf(ReminderIntents.batteryUnrestricted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refresh()
        notificationsOk = CheckInReminder.notificationsAllowed(context)
        batteryOk = ReminderIntents.batteryUnrestricted(context)
        if (notificationsOk) message = null
    }
    val askNotifications = rememberPermissionGate(
        permissions = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList(),
        deniedMessage = "Brak zgody na powiadomienia. Ręczny zapis jest dostępny w karcie Poranek na ekranie Dziś."
    ) { msg -> message = msg }
    val ui = MorningReminderUi(
        enabled = settings.enabled, minuteOfDay = settings.minuteOfDay, nextAtMs = settings.nextAtMs, lastStatus = settings.lastStatus,
        notificationsOk = notificationsOk, batteryOk = batteryOk, message = message
    )
    MorningReminderView(
        ui,
        MorningReminderActions(
            onToggle = { on ->
                message = null
                if (!on) { MorningReminder.setEnabled(context, false); refresh() }
                else askNotifications {
                    notificationsOk = CheckInReminder.notificationsAllowed(context)
                    MorningReminder.setEnabled(context, true)
                    refresh()
                }
            },
            onPickTime = {
                val m = settings.minuteOfDay
                TimePickerDialog(context, { _, h, min -> MorningReminder.setMinuteOfDay(context, MorningReminderPlanner.minuteOf(h, min)); refresh() }, m / 60, m % 60, true).show()
            },
            onOpenBattery = { if (!ReminderIntents.openBatterySettings(context)) message = "Nie udało się otworzyć ustawień baterii — otwórz je ręcznie: Ustawienia → Aplikacje → BioOS → Bateria." },
            onOpenNotificationSettings = { if (!ReminderIntents.openNotificationSettings(context)) message = "Nie udało się otworzyć ustawień powiadomień." }
        )
    )
}
