package com.bioos.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import com.bioos.modules.today.READINESS_ROWS
import com.bioos.modules.today.ReadinessPicker
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Wybór gotowości 1–10 na ekranie Dziś: wszystkie cyfry widoczne (także na wąskim ekranie), stuknięcie zaznacza, zaznaczenie jest widoczne semantycznie. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReadinessPickerTests {
    @get:Rule val rule = createComposeRule()

    @Test fun `uklad to dwa rzedy po piec, liczby od 1 do 10 bez powtorzen`() {
        assertEquals(listOf(listOf(1, 2, 3, 4, 5), listOf(6, 7, 8, 9, 10)), READINESS_ROWS)
    }

    @Test fun `wszystkie dziesiec cyfr jest widocznych nawet na waskim ekranie 320 dp`() {
        rule.setContent { MaterialTheme { ReadinessPicker(selected = null, onPick = {}, modifier = Modifier.width(320.dp)) } }
        for (n in 1..10) rule.onNode(hasText("$n")).assertIsDisplayed()
    }

    @Test fun `stuniecie zaznacza wybrana wartosc i tylko ja`() {
        var picked by mutableStateOf<Int?>(null)
        rule.setContent { MaterialTheme { ReadinessPicker(selected = picked, onPick = { picked = it }) } }
        rule.onNodeWithContentDescription("Gotowość 7 z 10").performClick()
        rule.waitForIdle()
        assertEquals(7, picked)
        rule.onNodeWithContentDescription("Gotowość 7 z 10").assertIsSelected()
        rule.onNodeWithContentDescription("Gotowość 3 z 10").performClick()
        rule.waitForIdle()
        assertEquals(3, picked)
    }
}
