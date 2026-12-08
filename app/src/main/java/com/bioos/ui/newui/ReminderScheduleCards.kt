package com.bioos.ui.newui

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bioos.domain.reminder.ReminderPlanner.TestState
import com.bioos.reminder.CheckInReminder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val reminderTime = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", Locale.forLanguageTag("pl-PL"))
private fun localTime(atMs: Long) = reminderTime.format(Instant.ofEpochMilli(atMs).atZone(ZoneId.systemDefault()))

@Composable
internal fun ReminderTimeRow(time: String, enabled: Boolean, frequency: String, label: String,
    onToggle: (Boolean) -> Unit, switchModifier: Modifier = Modifier) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(time, style = MaterialTheme.typography.headlineMedium)
            Text(if (enabled) "Włączone · $frequency" else "Wyłączone", color = BioTokens.TextSecondary)
        }
        Switch(enabled, onToggle, switchModifier.semantics { contentDescription = label },
            colors = SwitchDefaults.colors(uncheckedThumbColor = BioTokens.TextSecondary,
                uncheckedTrackColor = BioTokens.SurfaceRaised, uncheckedBorderColor = BioTokens.TextSecondary))
    }
}

@Composable
internal fun ReminderScheduleCards(
    status: CheckInReminder.Status, test: TestState, notifications: Boolean, exact: Boolean, battery: Boolean,
    onToggle: (Boolean) -> Unit, onNotifications: () -> Unit, onExactAlarm: () -> Unit, onBattery: () -> Unit,
    onTestNotification: () -> Unit, onTestAlarm: () -> Unit, message: String?, messageIsError: Boolean,
    showVivo: Boolean, onToggleVivo: () -> Unit
) {
    BioCard {
        BioSectionLabel("Niedzielny check-in")
        ReminderTimeRow("08:00", status.enabled, "co niedzielę", "Niedzielne przypomnienie o pomiarach", onToggle)
        Text("Przypomnienie o pomiarze masy ciała i obwodów.", style = MaterialTheme.typography.bodySmall)
        if (status.enabled) {
            Text("Najbliższy termin: ${status.nextAtMs?.let(::localTime) ?: "—"}")
            when (status.mode) {
                CheckInReminder.Mode.INEXACT -> Text("! Alarm przybliżony. System może opóźnić powiadomienie.", color = BioTokens.Warn)
                CheckInReminder.Mode.EXACT -> Text("Alarm dokładny", color = BioTokens.Accent)
                CheckInReminder.Mode.NONE -> Text("! Brak zaplanowanego alarmu", color = BioTokens.Warn)
            }
        }
        Text("Ostatnie zdarzenie: ${status.lastStatus ?: "—"}", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    }
    BioCard {
        BioSectionLabel("Uprawnienia systemowe")
        SystemSetting("Powiadomienia", notifications, "Dozwolone", "Wyłączone", onNotifications)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SystemSetting("Alarmy dokładne", exact, "Dozwolone", "Brak zgody", onExactAlarm)
        }
        SystemSetting("Praca w tle", battery, "Bez ograniczeń baterii", "Włączona optymalizacja baterii", onBattery)
    }
    BioCard {
        BioSectionLabel("Diagnostyka przypomnień")
        val result = when (test) {
            TestState.None -> "Ostatni test alarmu: —"
            is TestState.Pending -> if (test.secondsLeft > 0) "Do alarmu testowego: ${test.secondsLeft} s" else "Oczekiwanie na alarm testowy"
            is TestState.Fired -> "Alarm odebrany ${localTime(test.firedAtMs)} · opóźnienie ${test.delaySec} s"
            is TestState.Missed -> "! Brak potwierdzenia alarmu. Od terminu minęło ${test.overdueSec} s."
        }
        Text(result, color = if (test is TestState.Missed) BioTokens.Warn else BioTokens.Text)
        BioButton("Powiadomienie teraz", onTestNotification, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        BioButton("Testowy alarm za 2 minuty", onTestAlarm, Modifier.fillMaxWidth(), enabled = test !is TestState.Pending)
    }
    message?.let {
        BioCard(tone = if (messageIsError) BioTone.WARN else BioTone.OK) {
            Text(if (messageIsError) "! $it" else it)
        }
    }
    BioButton(if (showVivo) "Ukryj instrukcję vivo" else "Instrukcja vivo", onToggleVivo,
        Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
}

@Composable
private fun SystemSetting(label: String, ok: Boolean, granted: String, restricted: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(if (ok) granted else "! $restricted", style = MaterialTheme.typography.bodySmall,
                color = if (ok) BioTokens.Accent else BioTokens.Warn)
        }
        BioButton("Zmień", open, kind = BioButtonKind.GHOST, contentDescription = "Zmień ustawienia: $label")
    }
}
