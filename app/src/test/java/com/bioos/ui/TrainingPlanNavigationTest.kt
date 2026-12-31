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
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.data.db.SessionType
import com.bioos.domain.profile.validProfile
import com.bioos.ui.newui.BioThemeSwitch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi", instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrainingPlanNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    // Compose can be idle before the next screen receives its first Room emission.
    // Wait for that destination without retrying the navigation action.
    private fun awaitDestination(matcher: SemanticsMatcher) {
        try {
            rule.waitUntil(10_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        } catch (failure: ComposeTimeoutException) {
            // Diagnostics only on failure. Preserve the original assertion, action count and deadline.
            runCatching {
                val app = rule.activity.application as BioOsApp
                val tab = hasTestTag("tab_TRAINING")
                val nodes = rule.onAllNodes(tab)
                val count = nodes.fetchSemanticsNodes().size
                val enabled = rule.onAllNodes(tab and isEnabled()).fetchSemanticsNodes().size
                val visible = (0 until count).count { nodes[it].isDisplayed() }
                println("Navigation startup=${rule.activity.lifecycle.currentState} newUi=${app.newUi.enabled.value}" +
                    " scanner=${com.bioos.ui.products.ScannerChrome.open.value} tabs=$count enabled=$enabled visible=$visible")
                for (raw in listOf(false, true)) {
                    println("Navigation unmerged=$raw")
                    println(rule.onRoot(useUnmergedTree = raw).printToString())
                }
            }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }

    @org.junit.Before fun resetSessionFixtures() {
        val app = rule.activity.application as BioOsApp
        runBlocking(Dispatchers.IO) {
            app.database.openHelper.writableDatabase.execSQL("DELETE FROM workout_sessions WHERE type = 'STRENGTH'")
        }
    }

    @Test fun pustyPlanGenerowanieInformacjeZamianaIWejscieDoSerii() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        awaitDestination(hasTestTag("tab_TRAINING") and isEnabled())
        rule.onNodeWithTag("tab_TRAINING").performClick()
        // Komunikat o planie może się pojawić przed sprawdzeniem aktywnej sesji w Room.
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("Brak planu siłowego.").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodes(hasTestTag("training_start") and hasText("Ustaw plan tygodnia") and isEnabled())
                    .fetchSemanticsNodes().size == 1
        }
        rule.onNodeWithTag("training_start").assertIsEnabled().performClick()
        awaitDestination(hasTestTag("strength_details"))
        val generate = "Wygeneruj plan tygodnia"
        rule.onNodeWithTag("strength_details").performScrollToNode(hasText(generate))
        rule.onNodeWithText(generate).performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("Informacje:", substring = true).fetchSemanticsNodes().isNotEmpty() }
        capture()
        rule.onNodeWithText("Słabszy dzień").performClick()
        val first = runBlocking(Dispatchers.IO) { app.trainingService.workoutFor(0).first() }
        rule.onNodeWithContentDescription("Informacje: ${first.ref.name}").performClick()
        rule.onNodeWithText(com.bioos.domain.strength.StrengthFormat.polishReason(first.decision.reason)).assertExists()
        rule.onNodeWithText("Zamień ćwiczenie").performScrollTo().performClick()
        rule.onNodeWithText("Zastosuj zamianę").assertIsEnabled()
        rule.onNodeWithContentDescription("Anuluj zamianę").performClick()
        rule.onNodeWithContentDescription("Zamień: ${first.ref.name}").performClick()
        val plan = (app.trainingService.plan.value as com.bioos.data.strength.PlanState.Ready).stored.plan
        val options = com.bioos.domain.strength.PlanEditor.alternatives(plan, 0, first.position,
            com.bioos.domain.strength.PlanInputs.from(validProfile()))
        val chosen = options.getOrElse(1) { options.first() }
        val tag = "swap_option_${chosen.id}"
        rule.onNodeWithTag("swap_options").performScrollToNode(hasTestTag(tag))
        rule.onNodeWithTag(tag).performClick().assertIsSelected()
        rule.onNodeWithTag("swap_options").performScrollToIndex(0)
        capture("trening-zamien-cwiczenie")
        rule.onNodeWithText("Zastosuj zamianę").performClick()
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasTestTag("training_start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithContentDescription("Informacje: ${first.ref.name}").fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithTag("training_start").assertIsEnabled().performClick()
        val replacement = runBlocking(Dispatchers.IO) { app.trainingService.workoutFor(0).first() }
        org.junit.Assert.assertNotEquals(first.ref.key, replacement.ref.key)
        org.junit.Assert.assertEquals(chosen.id, replacement.ref.id)
        rule.onNodeWithText(replacement.ref.name).assertIsDisplayed()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("set_save").fetchSemanticsNodes().isNotEmpty() }
        // RIR nie ma domyślnej wartości — przed wyborem przycisk zapisu jest zablokowany
        rule.onNodeWithTag("set_save").assertIsNotEnabled()
        capture("trening-seria-compose")
        val content = rule.onNodeWithTag("set_content")
        content.performScrollToNode(hasText("Zamień ćwiczenie"))
        rule.onNodeWithText("Zamień ćwiczenie").performClick()
        rule.onNodeWithText("Zastosuj zamianę").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        val moreWeight = hasContentDescription("Zwiększ: Obciążenie (kg)")
        content.performScrollToNode(moreWeight)
        rule.onNode(moreWeight).performClick()
        rule.onNodeWithContentDescription("Zwiększ: Powtórzenia").performClick()
        content.performScrollToNode(hasTestTag("rir_chip_2"))
        rule.onNodeWithTag("rir_chip_2").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("set_save") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("set_save").assertIsEnabled()
        rule.onNodeWithText("Zapisz serię 1").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Zapisz serię 2").fetchSemanticsNodes().isNotEmpty() }
        val dao = app.database.bioDao()
        val saved = runBlocking(Dispatchers.IO) { dao.getSetsForSession(dao.getActiveSession(SessionType.STRENGTH)!!.id).single() }
        org.junit.Assert.assertEquals(replacement.ref.id, saved.exerciseId)
        val expectedKg = com.bioos.domain.strength.DoubleProgression.feelWeakWeight(replacement.decision.weightKg) + replacement.ref.exercise!!.loadStep(false)
        org.junit.Assert.assertEquals(expectedKg, saved.weightKg, 0.001f)
        org.junit.Assert.assertEquals(replacement.decision.targetReps + 1, saved.reps)
        content.performScrollToNode(hasText("+30 s"))
        rule.onNodeWithText("+30 s").performClick()
        val target = replacement.restSeconds.first + 30
        rule.onNodeWithText("Cel: %02d:%02d".format(java.util.Locale.ROOT, target / 60, target % 60)).assertExists()
        capture("trening-seria-przerwa")
        rule.onNodeWithText("Pomiń").performClick()
        rule.onNodeWithText("Pominięto przerwę").assertExists()
        rule.runOnIdle {
            app.eventBus.updateHeartRate(HeartRateSnapshot(bpm = 200, lastPacketTimestampMs = System.currentTimeMillis(), status = SensorStatus.LIVE))
        }
        rule.onNodeWithTag("set_hr_alert").assertIsDisplayed()
        capture("trening-seria-alert")
        rule.runOnIdle {
            app.eventBus.updateHeartRate(HeartRateSnapshot(bpm = 200, lastPacketTimestampMs = System.currentTimeMillis() - 15_000, status = SensorStatus.LIVE))
        }
        rule.onNodeWithTag("set_hr_alert").assertDoesNotExist()
        content.performScrollToNode(hasTestTag("rir_chip_2"))
        rule.onNodeWithTag("rir_chip_2").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Zapisz serię 2") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Zapisz serię 2").performClick()
        rule.waitUntil(10_000) { runBlocking(Dispatchers.IO) { dao.getSetsForSession(saved.sessionId).size == 2 } }
        val second = runBlocking(Dispatchers.IO) { dao.getSetsForSession(saved.sessionId).last() }
        org.junit.Assert.assertEquals(((second.timestampMs - saved.timestampMs) / 1000).toInt(), second.restSecondsBeforeSet)
        content.performScrollToNode(hasText("Zakończ trening"))
        rule.onNodeWithText("Zakończ trening").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("strength_summary").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Ukończone serie · 2", substring = true).assertExists()
        rule.onNodeWithText(replacement.ref.name).assertExists()
        capture("trening-podsumowanie")
        val summary = rule.onNodeWithTag("summary_content")
        summary.performScrollToNode(hasText("Edytuj ocenę i notatkę"))
        rule.onNodeWithText("Edytuj ocenę i notatkę").performClick()
        rule.onNodeWithText("4").performClick()
        rule.onNodeWithTag("summary_note").performTextInput("Dobry trening")
        rule.onNodeWithText("Zapisz").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("summary_note").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Historia sesji").performClick()
        awaitDestination(hasTestTag("strength_details"))
        val sessionTag = "history_session_${saved.sessionId}"
        rule.onNodeWithTag("strength_details").performScrollToNode(hasTestTag(sessionTag))
        rule.onNodeWithTag(sessionTag).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("strength_summary").fetchSemanticsNodes().isNotEmpty() }
        summary.performScrollToNode(hasText("Dobry trening"))
        rule.onNodeWithText("Energia · 4/5").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("strength_details").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("training_plan").assertExists()
    }

    @Test fun historiaOtwieraPustaSesjeZeStarszaNotatka() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        val sid = runBlocking(Dispatchers.IO) {
            app.profileRepository.save(validProfile())
            app.database.bioDao().insertSession(com.bioos.data.db.WorkoutSessionEntity(
                type = SessionType.STRENGTH, startedAtMs = 1000, endedAtMs = 2000, notes = "Wcześniejsza notatka"))
        }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        awaitDestination(hasTestTag("tab_TRAINING") and isEnabled())
        rule.onNodeWithTag("tab_TRAINING").performClick()
        awaitDestination(hasText("Plan tygodnia i historia"))
        rule.onNodeWithText("Plan tygodnia i historia").performScrollTo().performClick()
        awaitDestination(hasTestTag("strength_details"))
        val historyTab = hasText("Historia sesji (", substring = true)
        rule.onNodeWithTag("strength_details").performScrollToNode(historyTab)
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Historia sesji (1)").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(historyTab).performClick()
        rule.onNodeWithTag("strength_details").performScrollToNode(hasTestTag("history_session_$sid"))
        rule.onNodeWithTag("history_session_$sid").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("strength_summary").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Brak zapisanych serii.").assertExists()
        rule.onNodeWithText("Szczyt tętna · —").assertExists()
        rule.onNodeWithTag("summary_content").performScrollToNode(hasText("Wcześniejsza notatka"))
        rule.onNodeWithText("Wcześniejsza notatka").assertIsDisplayed()
    }

    @Test fun historiaWPostepachFiltrujeSesjeILiczyTonaz() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        val dao = app.database.bioDao()
        val now = System.currentTimeMillis()
        val previous = java.time.YearMonth.now().minusMonths(1).atDay(10).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val id = runBlocking(Dispatchers.IO) {
            app.profileRepository.save(validProfile())
            suspend fun session(time: Long, finished: Boolean = true, type: SessionType = SessionType.STRENGTH) =
                dao.insertSession(com.bioos.data.db.WorkoutSessionEntity(type = type, startedAtMs = time, endedAtMs = if (finished) time + 60000 else null))
            val current = session(now)
            val old = session(previous)
            session(now, false)
            session(now, type = SessionType.CARDIO_GPS)
            suspend fun add(sid: Long, key: String?, name: String, weight: Float, peak: Int?, timestamp: Long) {
                dao.insertStrengthSet(com.bioos.data.db.StrengthSetEntity(sessionId = sid, exerciseId = key, exerciseName = name,
                    weightKg = weight, reps = 10, rir = 2, restSecondsBeforeSet = 0, peakBpm = peak, startBpm = null,
                    timestampMs = timestamp))
            }
            add(current, "row_bb", "Wiosłowanie sztangą", 30f, 130, now)
            add(current, null, "Ruch własny", 10f, null, now)
            add(old, null, "Ruch własny", 5f, null, previous)
            current
        }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithTag("tab_PROGRESS").performClick()
        rule.onNodeWithTag("sub_TRAINING_HISTORY").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("400 kg").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Plecy · 300 kg").assertExists()
        rule.onNodeWithText("Bez przypisanej grupy · 100 kg").assertExists()
        rule.onNodeWithText("Sesje siłowe · 1", substring = true).assertExists()
        capture("postepy-historia-treningow")
        rule.onNodeWithTag("history_pick_exercise").performClick()
        rule.onNodeWithTag("extra_exercise_search").performTextInput("ruch własny")
        rule.onNodeWithText("Ruch własny").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("100 kg").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Plecy · 300 kg").assertDoesNotExist()
        rule.onNodeWithText("Wyczyść filtr ćwiczenia").performClick()
        rule.onNodeWithText("400 kg").assertExists()
        rule.onNodeWithContentDescription("Poprzedni miesiąc").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("50 kg").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Z tętnem").performClick()
        rule.onNodeWithText("Brak zakończonych sesji dla wybranych filtrów.").assertExists()
        rule.onNodeWithText("Cały okres").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("400 kg").fetchSemanticsNodes().isNotEmpty() }
        val list = rule.onNodeWithTag("progress_history")
        list.performScrollToNode(hasTestTag("progress_session_$id"))
        rule.onNodeWithTag("progress_session_$id").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("strength_summary").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Historia sesji").performClick()
        list.performScrollToIndex(0)
        rule.onNodeWithText("Z tętnem").assertIsSelected()
        rule.onNodeWithText("Wszystkie").performClick()
        rule.onNodeWithText("450 kg").assertExists()
    }

    @Test fun wyszukanieCwiczeniaSpozaPlanuOtwieraSerieBezZapisu() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        if ("row_bb" !in app.configRepository.favoriteExercises.value) app.configRepository.toggleFavoriteExercise("row_bb")
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        awaitDestination(hasTestTag("tab_TRAINING") and isEnabled())
        rule.onNodeWithTag("tab_TRAINING").performClick()
        awaitDestination(hasText("Dodaj ćwiczenie spoza planu"))
        rule.onNodeWithText("Dodaj ćwiczenie spoza planu").performScrollTo().performClick()
        val field = rule.onNodeWithTag("extra_exercise_search")
        field.performTextInput("wioslo")
        val row = "Wiosłowanie sztangą w opadzie"
        rule.onNodeWithText(row).assertIsDisplayed()
        capture("trening-dodaj-cwiczenie")
        rule.onNodeWithText("Ulubione").performClick()
        rule.onNodeWithText(row).assertIsDisplayed()
        field.performTextReplacement("nieistniejace")
        rule.onNodeWithText("Brak pasujących ćwiczeń.").assertIsDisplayed()
        rule.onNodeWithContentDescription("Wyczyść wyszukiwanie").performClick()
        rule.onNodeWithText("Wszystkie").performClick()
        field.performTextInput("barbell row")
        rule.onNodeWithText(row).assertIsDisplayed()
        rule.onNodeWithText(row).performClick()
        rule.onNodeWithTag("set_save").assertExists()
        rule.onNodeWithText(row).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("training_plan").assertExists()
        org.junit.Assert.assertNull(runBlocking(Dispatchers.IO) { app.database.bioDao().getActiveSession(SessionType.STRENGTH) })
    }

    @Test fun wlasneCwiczenieZFormularzaPrzechodziDoTreninguIHistorii() {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        val exercise = "Wyciskanie hantli na skosie 30°"
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        awaitDestination(hasTestTag("tab_TRAINING") and isEnabled())
        rule.onNodeWithTag("tab_TRAINING").performClick()
        awaitDestination(hasText("Dodaj ćwiczenie spoza planu"))
        rule.onNodeWithText("Dodaj ćwiczenie spoza planu").performScrollTo().performClick()
        rule.onNodeWithText("Własne ćwiczenie").performClick()
        rule.onNodeWithText("Zapisz i dodaj do treningu").assertIsNotEnabled()
        rule.onNodeWithTag("custom_name").performTextInput(exercise)
        rule.onNodeWithTag("custom_equipment").performTextInput("Hantle i ławka")
        rule.onNodeWithTag("custom_start_kg").performScrollTo().performTextInput("15")
        rule.onNodeWithTag("custom_start_reps").performScrollTo().performTextInput("8")
        rule.onNodeWithText("Zapisz w moich ćwiczeniach").performScrollTo().performClick()
        rule.onNodeWithText("Własne").assertIsSelected()
        rule.onNodeWithText(exercise).performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithTag("set_save").fetchSemanticsNodes().isNotEmpty() }
        val fields = rule.onNodeWithTag("set_content")
        fun numberField(label: String) = hasSetTextAction() and hasText(label)
        fields.performScrollToNode(numberField("Obciążenie (kg)"))
        rule.onNode(numberField("Obciążenie (kg)")).performTextReplacement("22,5")
        fields.performScrollToNode(numberField("Powtórzenia"))
        rule.onNode(numberField("Powtórzenia")).performTextReplacement("12")
        fields.performScrollToNode(hasTestTag("rir_chip_2"))
        rule.onNodeWithTag("rir_chip_2").performClick()
        rule.waitUntil(10000) { rule.onAllNodes(hasTestTag("set_save") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("set_save").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText("Zapisz serię 2").fetchSemanticsNodes().isNotEmpty() }
        fields.performScrollToNode(hasTestTag("rir_chip_2"))
        rule.onNodeWithTag("rir_chip_2").performClick()
        rule.waitUntil(10000) { rule.onAllNodes(hasTestTag("set_save") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("set_save").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithText("Zapisz serię 3").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("set_content").performScrollToNode(hasText("Zakończ trening"))
        rule.onNodeWithText("Zakończ trening").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithTag("strength_summary").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("tab_PROGRESS").performClick()
        rule.onNodeWithTag("sub_TRAINING_HISTORY").performClick()
        rule.onNodeWithText("Własne ćwiczenia").performClick()
        // Etap 12: „Własne ćwiczenia” otwiera listę zarządzania; „Historia” w karcie ustawia filtr ćwiczenia
        val manage = hasAnyAncestor(hasTestTag("history_custom_manage"))
        rule.onNode(hasText(exercise) and manage).assertExists()
        rule.onNode(hasText("Historia") and manage).performScrollTo().performClick()
        rule.onNodeWithText("Edytuj ćwiczenie").performScrollTo().performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithTag("custom_name").fetchSemanticsNodes().isNotEmpty() }
        val renamed = "Wyciskanie hantli na ławce 30°"
        rule.onNodeWithTag("custom_name").performTextReplacement(renamed)
        rule.onNodeWithText("Zapisz zmiany").performScrollTo().performClick()
        rule.onNodeWithText(renamed).assertExists()
        val history = rule.onNodeWithTag("progress_history")
        rule.waitUntil(10000) {
            runCatching { history.performScrollToNode(hasText("Seria 2 · 22,5 kg × 12 powt.")) }.isSuccess
        }
        rule.onNode(hasText("Seria 2 · 22,5 kg × 12 powt.")).assert(hasText("Seria 1 · 22,5 kg × 12 powt."))
        awaitDestination(hasTestTag("tab_TRAINING") and isEnabled())
        rule.onNodeWithTag("tab_TRAINING").performClick()
        rule.waitUntil(10000) { rule.onAllNodesWithTag("summary_content").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("summary_content").performScrollToNode(hasText("Wróć do planu dnia"))
        rule.onNodeWithText("Wróć do planu dnia").performClick()
        awaitDestination(hasText("Dodaj ćwiczenie spoza planu"))
        rule.onNodeWithText("Dodaj ćwiczenie spoza planu").performScrollTo().performClick()
        rule.onNodeWithTag("extra_exercise_search").performTextInput("ławce")
        rule.onNodeWithText(renamed).performClick()
        fields.performScrollToNode(numberField("Obciążenie (kg)"))
        rule.onNode(numberField("Obciążenie (kg)")).assert(hasText("25"))
        fields.performScrollToNode(numberField("Powtórzenia"))
        rule.onNode(numberField("Powtórzenia")).assert(hasText("6"))
    }

    @Test fun edycjaStarszejDefinicjiZachowujePowiazanieZSeriami() {
        val prefs = rule.activity.getSharedPreferences("test_atlas_legacy", android.content.Context.MODE_PRIVATE)
        val old = """[{"name":"Skos 30°","equipment":"Hantle","movement":"Pchanie","kg":15,"reps":8}]"""
        prefs.edit().putString("custom_exercise_definitions_v1", old).commit()
        val library = com.bioos.core.config.CustomExerciseLibrary(prefs)
        val original = library.definitions.value.single()
        org.junit.Assert.assertEquals("", original.techniqueNotes)
        val updated = original.copy(name = "Ławka 30°", englishName = "Incline DB press", techniqueNotes = "Ustawienie ławki 30°.")
        org.junit.Assert.assertTrue(library.save(original.ref.key, updated))
        val reopened = com.bioos.core.config.CustomExerciseLibrary(prefs).definitions.value.single()
        org.junit.Assert.assertEquals(original.ref.key, reopened.ref.key)
        org.junit.Assert.assertEquals(updated, reopened)
    }

    private fun capture(name: String = "trening-plan-compose") {
        if (TestLab.current.option("BIOOS_TRAINING_RENDER") != "1") return
        rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val target = File(TestLab.current.reports("ui"), "$name.png")
            target.parentFile?.mkdirs()
            target.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
