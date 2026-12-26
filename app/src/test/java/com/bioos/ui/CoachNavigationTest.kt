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
import com.bioos.domain.profile.validProfile
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewCoachScreen
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi",
    instrumentedPackages = ["androidx.security.crypto"], shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoachNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun podgladPrawdziwegoRaportuJestDostepnyBezKlucza() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithTag("tab_PROGRESS").performClick()
        rule.onNodeWithText("Trener AI", ignoreCase = true).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("coach_question").fetchSemanticsNodes().isNotEmpty() }
        val action = rule.onNodeWithTag("coach_action")
        action.assertIsNotEnabled()
        rule.onNodeWithText("Sen i gotowość").performScrollTo().performClick()
        capture("trener-ai-pytanie")
        action.performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Podgląd przed wysyłką").fetchSemanticsNodes().isNotEmpty() }
        action.assertIsNotEnabled()
        rule.onNodeWithText("Profil i cel: 80 kg · Masa").assertExists()
        capture("trener-ai-podglad")
        rule.onNodeWithText("Pokaż i edytuj pełny JSON").performScrollTo().performClick()
        val json = rule.onNodeWithTag("coach_json").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        assertEquals(180, JSONObject(json).getJSONObject("profile").getInt("heightCm"))
        assertTrue(JSONObject(json).has("recentSessions"))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("coach_question").assertExists()
    }

    @Test fun wysylkaWymagaPotwierdzeniaIPonawiaDokladnieZatwierdzonyTekst() {
        val sent = mutableListOf<Pair<String, String>>()
        var prepared = 0
        rule.setContent {
            NewCoachScreen(listOf("Dostawca testowy"), prepare = {
                prepared++
                """{"nutritionToday":{"eatenKcal":0},"bodyMeasurements":[],"recentWeights":[{"weightKg":80}]}"""
            },
                send = { prompt, data ->
                    sent.add(prompt to data)
                    if (sent.size == 1) throw IOException("offline")
                    "Przykładowa odpowiedź"
                }, disclosure = {})
        }
        val action = rule.onNodeWithTag("coach_action")
        rule.onNodeWithTag("coach_question").performTextReplacement("Pytanie testowe")
        action.performClick()
        rule.onNodeWithText("Dieta dziś: —").assertExists()
        rule.onNodeWithText("Pomiary obwodów: brak wpisów").assertExists()
        rule.onNodeWithText("Pokaż i edytuj pełny JSON").performScrollTo().performClick()
        val field = rule.onNodeWithTag("coach_json")
        field.performTextReplacement("{")
        action.assertIsNotEnabled()
        field.performTextReplacement("{} dodatkowy tekst")
        action.assertIsNotEnabled()
        val edited = """{ "recentWeights": [] }"""
        field.performTextReplacement(edited)
        rule.onNodeWithText("Wróć do pytania").performScrollTo().performClick()
        rule.onNodeWithTag("coach_question").performTextReplacement("Nowa treść")
        action.performClick()
        assertEquals(1, prepared)
        assertTrue(sent.isEmpty())
        action.performClick()
        rule.onNodeWithText("Brak połączenia", substring = true).assertExists()
        action.assertIsEnabled().performClick()
        rule.onNodeWithText("Przykładowa odpowiedź").assertIsDisplayed()
        assertEquals(listOf("Nowa treść" to edited, "Nowa treść" to edited), sent)
        action.performClick()
        action.assertIsNotEnabled()
    }

    private fun capture(name: String) {
        if (TestLab.current.option("BIOOS_COACH_RENDER") != "1") return
        rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val file = File(TestLab.current.reports("ui"), "$name.png")
            file.parentFile?.mkdirs()
            file.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
