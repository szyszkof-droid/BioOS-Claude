package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.reminder.MorningReminderActions
import com.bioos.ui.reminder.MorningReminderUi
import com.bioos.ui.reminder.MorningReminderView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MorningReminderTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()

    private fun view(ui: MorningReminderUi) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            MorningReminderView(ui, MorningReminderActions({ events += "przelacz:$it" }, { events += "godzina" }, { events += "bateria" }, { events += "powiadomienia" }))
        }
    }
    private fun ui(enabled: Boolean = false, minute: Int = 390, next: Long? = null, notifOk: Boolean = true, batteryOk: Boolean = true, message: String? = null, last: String? = null) =
        MorningReminderUi(enabled, minute, next, last, notifOk, batteryOk, message)

    // --- sekcja Ustawień -----------------------------------------------------------------------------------------------------------------------------------

    @Test fun sekcjaDomyslnieWylaczonaZGodzina0630JakoPodpowiedziaIPodpowiedziaOBaterii() {
        view(ui())
        rule.onNodeWithTag("morning_reminder_section").assertIsDisplayed()
        rule.onNodeWithTag("morning_reminder_time").assertTextContains("06:30", substring = true); rule.onNodeWithTag("morning_reminder_time").assertTextContains("podpowiedź", substring = true)
        rule.onNodeWithTag("morning_reminder_battery_hint").assertTextContains("optymalizację baterii", substring = true)
        rule.onNodeWithTag("morning_reminder_next").assertDoesNotExist()
        rule.onNodeWithTag("morning_reminder_switch").performClick(); assertEquals(listOf("przelacz:true"), events)
    }

    @Test fun poWlaczeniuPokazujeTerminOstatnieZdarzenieIPrzyciskBaterii() {
        view(ui(enabled = true, minute = 5 * 60 + 10, next = 1_800_000_000_000L, batteryOk = false, last = "2026-11-28 06:31:02: powiadomienie pokazane (alarm)."))
        rule.onNodeWithTag("morning_reminder_next").assertTextContains("około", substring = true); rule.onNodeWithTag("morning_reminder_time").assertTextContains("05:10", substring = true)
        rule.onNodeWithTag("morning_reminder_last").assertTextContains("powiadomienie pokazane", substring = true)
        rule.onNodeWithTag("morning_reminder_battery").performClick(); rule.onNodeWithTag("morning_reminder_time").performClick()
        assertEquals(listOf("bateria", "godzina"), events)
    }

    @Test fun brakZgodyNaPowiadomieniaIOdmowaMajaKomunikat() {
        view(ui(enabled = true, notifOk = false, message = "Bez zgody na powiadomienia nie pokażę przypomnienia — poranek zapiszesz ręcznie w karcie Poranek na ekranie Dziś."))
        rule.onNodeWithTag("morning_reminder_no_notifications").assertIsDisplayed()
        rule.onNodeWithTag("morning_reminder_message").assertTextContains("karcie Poranek", substring = true)
    }
}
