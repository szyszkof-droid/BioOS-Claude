package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.BioOsMainApp
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.products.ProductSource
import com.bioos.domain.profile.validProfile
import com.bioos.ui.newui.BioThemeSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi", instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
class LabelManualNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun recznaEtykietaZapisujeProduktAPorcjaTrafiaDoWybranegoPosilku() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        val dao = app.database.bioDao()
        val day = DayKeys.of(System.currentTimeMillis())
        val before = runBlocking(Dispatchers.IO) {
            app.profileRepository.save(validProfile())
            dao.getNutritionForDay(day)
        }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithTag("tab_DIET").performClick()
        rule.onNodeWithContentDescription("Skanuj kod kreskowy").performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("Etykieta").fetchSemanticsNodes().size == 1
        }
        rule.onNodeWithText("Etykieta").performClick()
        rule.onNodeWithTag("label_manual").performScrollTo().performClick()
        val name = "Twaróg z etykiety testowej"
        fun fill(tag: String, text: String) = rule.onNodeWithTag(tag).performScrollTo().performTextReplacement(text)
        fill("label_name", name)
        fill("label_value_KCAL", "186")
        fill("label_value_PROTEIN", "19,8")
        fill("label_value_FAT", "0,5")
        fill("label_value_CARBS", "3,5")
        rule.onNodeWithTag("label_checked").performClick()
        rule.onNodeWithTag("label_save").performClick()
        rule.onNodeWithText("Zapisz mimo rozbieżności").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("scan_result").fetchSemanticsNodes().isNotEmpty() }
        val product = runBlocking { app.productRepository.observeAll().first().first { it.name == name && it.source == ProductSource.LABEL } }
        assertEquals(186.0, product.nutrients.kcal, 0.001)
        assertEquals(19.8, product.nutrients.proteinG, 0.001)
        assertEquals(before, runBlocking { dao.getNutritionForDay(day) })
        rule.onNodeWithTag("scan_energy_warning").assertExists()
        fill("scan_amount", "50 g")
        rule.onNodeWithText("Obiad").performScrollTo().performClick()
        rule.onNodeWithTag("scan_add_diary").performScrollTo().performClick()
        rule.waitUntil(10_000) { runBlocking { dao.getNutritionForDay(day).size == before.size + 1 } }
        val added = (runBlocking { dao.getNutritionForDay(day) } - before.toSet()).single()
        assertEquals(93, added.calories)
        assertEquals("LUNCH", added.mealType)
    }
}
