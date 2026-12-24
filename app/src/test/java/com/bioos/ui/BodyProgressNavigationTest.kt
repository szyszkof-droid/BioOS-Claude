package com.bioos.ui

import com.bioos.TestLab
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.BioOsMainApp
import com.bioos.domain.body.Site
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.ui.newui.NewBodyScreen
import com.bioos.domain.profile.validProfile
import com.bioos.ui.newui.BioThemeSwitch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi",
    instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BodyProgressNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun zakresObwodowFiltrujeWykresIListePomiarow() {
        val dates = listOf("2026-06-07", "2026-06-08", "2026-09-14", "2026-09-15", "2026-11-09", "2026-11-10", "2026-12-07")
        val rows = dates.mapIndexed { index, date -> BodyMeasurement(date, 0L, mapOf(Site.WAIST to Reading(80.0 + index, null))) }
        rule.setContent {
            NewBodyScreen("2026-12-07", rows, emptyList(), 0, "", emptyMap(), emptyMap(), {}, { _, _, _ -> }, false,
                emptyList(), emptyList(), null, {}, emptyList(), { error("Brak zdjęć") }, {}, null, {}, {})
        }
        val content = rule.onNodeWithTag("body_content")
        fun checkRange(label: String, count: Int, start: String) {
            content.performScrollToNode(hasText(label))
            rule.onNodeWithText(label).performScrollTo().performClick()
            val chart = "$start  →  07.12.2026  ($count ${if (count in 2..4) "pomiary" else "pomiarów"})"
            content.performScrollToNode(hasText(chart))
            rule.onNodeWithText(chart).performScrollTo().assertIsDisplayed()
            content.performScrollToNode(hasText("Historia pomiarów ($count)"))
        }
        checkRange("4 tyg.", 2, "10.11.2026")
        checkRange("12 tyg.", 4, "15.09.2026")
        checkRange("6 mies.", 6, "08.06.2026")
        checkRange("Wszystko", 7, "07.06.2026")
    }

    @Test fun zapisDwochOdczytowIHistoriaJednegoDnia() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithTag("tab_PROGRESS").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("body_save").fetchSemanticsNodes().isNotEmpty() }
        val save = rule.onNodeWithTag("body_save")
        save.assertIsNotEnabled()
        rule.onNodeWithTag("body_weight").performTextReplacement("81,4")
        save.assertIsNotEnabled()
        rule.onNodeWithTag("body_WAIST_1").performScrollTo().performTextReplacement("84,0")
        val second = rule.onNodeWithTag("body_WAIST_2")
        second.performTextReplacement("89")
        save.performClick()
        rule.onNodeWithTag("body_avg_WAIST").assertTextEquals("Średnia: —")
        assertEquals(0, app.bodyRepository.measurements.value.size)
        second.performTextReplacement("84,2")
        rule.onNodeWithTag("body_avg_WAIST").assertTextEquals("Średnia: 84,1 cm")
        rule.onNodeWithTag("body_content").performScrollToIndex(0)
        capture()
        save.performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("Zapisano pomiar z", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(84.1, app.bodyRepository.measurements.value.single().avg(Site.WAIST)!!, 0.001)
        assertEquals(81.4f, app.profileRepository.weights.value.last().weightKg, 0.001f)
        save.assertIsNotEnabled()
        val content = rule.onNodeWithTag("body_content")
        content.performScrollToNode(hasText("Jeden punkt to jeszcze nie trend", substring = true))
        content.performScrollToNode(hasText("Historia pomiarów (1)"))
        rule.onNodeWithText("Historia pomiarów (1)").performClick()
        content.performScrollToNode(hasText("Talia (pępek) · 84,1 cm"))
        rule.onNodeWithText("Talia (pępek) · 84,1 cm").assertIsDisplayed()
    }

    private fun capture() {
        if (TestLab.current.option("BIOOS_BODY_RENDER") != "1") return
        rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val target = File(TestLab.current.reports("ui"), "postepy-cialo-compose.png")
            target.parentFile?.mkdirs()
            target.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
