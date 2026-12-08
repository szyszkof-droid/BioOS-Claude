package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.strength.DoubleProgression
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.ProgressionDecision
import com.bioos.ui.strength.PlanDayCardView
import com.bioos.ui.strength.RecommendationSync
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Testy charakteryzujące ekranu Siła (etap 3.0): karta „Dzisiejszy trening” w starym układzie (teksty, wiersze, tap/„i”/zamiana, „Czuję się słabiej”) oraz efekt podpowiedzi dla ćwiczenia
 * — razem z ZNANĄ WADĄ (decyzja 4): zmiana planu i „Czuję się słabiej” nadpisują wartości wpisane ręcznie dla tego samego ćwiczenia. Poprawka tej wady: osobny commit (wtedy ten test zmieni się świadomie).
 */
@RunWith(AndroidJUnit4::class)
class StrengthViewsTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()

    private fun planned(pos: Int, id: String, sets: Int): PlannedExercise {
        val e = ExerciseCatalog.get(id)!!
        return PlannedExercise(pos, ExerciseRef.of(e), e.group, sets, DoubleProgression.next(e, emptyList(), 80f, false), 120..180)
    }
    private val bench = planned(0, "bench_bb", 4)        // start: 40 kg × 9 (zakres 6–12)
    private val pushup = planned(1, "pushup", 3)        // ruch z masą ciała

    private fun card(workout: List<PlannedExercise>, done: Map<String, Int> = emptyMap(), current: String = bench.ref.key, feelWeak: Boolean = false) = rule.setContent {
        PlanDayCardView(
            dayName = "Full Body A", workout = workout, doneByKey = done, currentKey = current, feelWeak = feelWeak,
            shownWeight = { if (feelWeak) DoubleProgression.feelWeakWeight(it) else it },
            onFeelWeak = { events += "slabiej:$it" }, onSelect = { events += "wybor:${it.ref.name}" }, onInfo = { events += "info:${it.ref.name}" }, onSwap = { events += "zamiana:${it.ref.name}" }
        )
    }

    @Test fun kartaPokazujeNaglowekPodsumowaniePrzelacznikIWiersze() {
        card(listOf(bench, pushup))
        rule.onNodeWithText("Dzisiejszy trening: Full Body A").assertIsDisplayed()
        rule.onNodeWithText("2 ćwiczeń, 7 serii roboczych").assertIsDisplayed()
        rule.onNodeWithText("Czuję się słabiej: −10% ciężarów na dziś").assertIsDisplayed()
        rule.onNodeWithText("1. ${bench.ref.name}").assertIsDisplayed()
        rule.onNodeWithText("0/4 serii • 40 kg × 9 (zakres 6–12) • przerwa 120–180 s").assertIsDisplayed()
        rule.onNodeWithText("Dlaczego: ${bench.decision.reason}").assertIsDisplayed()
        rule.onNodeWithText("2. ${pushup.ref.name}").assertIsDisplayed()
        rule.onNodeWithText("0/3 serii • masa ciała × ${pushup.decision.targetReps}", substring = true).assertIsDisplayed()
        assertEquals("ikona „i” przy każdym wierszu", 2, rule.onAllNodesWithContentDescription("Technika (Atlas)").fetchSemanticsNodes().size)
        assertEquals("zamiana przy każdym nieukończonym", 2, rule.onAllNodesWithContentDescription("Podmień ćwiczenie").fetchSemanticsNodes().size)
    }

    @Test fun pustyTreningPokazujeLadowanieBezPodsumowania() {
        card(emptyList())
        rule.onNodeWithText("Ładuję trening…").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("serii roboczych", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun ukonczoneCwiczenieNieMaZamianyAPokazujeKomplet() {
        card(listOf(bench, pushup), done = mapOf(bench.ref.key to 4))
        rule.onNodeWithText("4/4 serii • 40 kg × 9 (zakres 6–12) • przerwa 120–180 s").assertIsDisplayed()
        assertEquals("tylko niedokończone ćwiczenie ma zamianę", 1, rule.onAllNodesWithContentDescription("Podmień ćwiczenie").fetchSemanticsNodes().size)
        assertEquals(2, rule.onAllNodesWithContentDescription("Technika (Atlas)").fetchSemanticsNodes().size)
    }

    @Test fun czujeSieSlabiejPokazujeCiezarMinus10ProcentIZnacznik() {
        card(listOf(bench, pushup), feelWeak = true)
        rule.onNodeWithText("0/4 serii • 36 kg × 9 (zakres 6–12) • przerwa 120–180 s • −10%").assertIsDisplayed()
        rule.onNodeWithText("0/3 serii • masa ciała × ${pushup.decision.targetReps} (zakres ${pushup.decision.repRange}) • przerwa 120–180 s").assertIsDisplayed()
    }

    @Test fun tapWWierszTylkoWybieraCwiczenie_iInfoIZamianaIPrzelacznikWolajaSwojeAkcje() {
        card(listOf(bench, pushup))
        rule.onNodeWithText("2. ${pushup.ref.name}").performClick()
        rule.onAllNodesWithContentDescription("Technika (Atlas)")[0].performClick()
        rule.onAllNodesWithContentDescription("Podmień ćwiczenie")[1].performClick()
        rule.onNode(isToggleable()).performClick()
        assertEquals(listOf("wybor:${pushup.ref.name}", "info:${bench.ref.name}", "zamiana:${pushup.ref.name}", "slabiej:true"), events)
    }

    // ---------- efekt podpowiedzi: klucze i nadpisywanie ręcznych wartości ----------

    private class Host {
        var key by mutableStateOf("bench_bb"); var name by mutableStateOf("Wyciskanie"); var workout by mutableStateOf(emptyList<PlannedExercise>())
        var feelWeak by mutableStateOf(false); var checked by mutableStateOf(true)
        var weight by mutableStateOf(""); var reps by mutableStateOf(""); var recommended by mutableStateOf<ProgressionDecision?>(null)
        var fetches = 0
    }

    private fun sync(h: Host, fallback: ProgressionDecision) = rule.setContent {
        RecommendationSync(
            h.key, h.name, h.workout, h.feelWeak, h.checked, recommendationFor = { h.fetches++; fallback }, shownWeight = { if (h.feelWeak) DoubleProgression.feelWeakWeight(it) else it }
        ) { d, w, r -> h.recommended = d; if (w != null) h.weight = w; if (r != null) h.reps = r }
        Text("${h.weight}|${h.reps}", Modifier.testTag("v"))
    }

    @Test fun wejscieNaCwiczenieWypelniaPodpowiedz_zPlanuAlboZHistorii() {
        val h = Host().apply { workout = listOf(bench) }; sync(h, bench.decision); rule.waitForIdle()
        assertEquals("40|9", h.weight + "|" + h.reps); assertEquals("z planu — bez zapytania o historię", 0, h.fetches)
        rule.runOnIdle { h.key = "custom"; h.name = "przysiady" }; rule.waitForIdle()
        assertEquals("ćwiczenie spoza planu: podpowiedź z historii", 1, h.fetches)
    }

    @Test fun brakSprawdzonejSesjiAlboPustaNazwaCzysciPodpowiedzBezRuszaniaPol() {
        val h = Host().apply { workout = listOf(bench); weight = "55"; reps = "5" }; h.checked = false; sync(h, bench.decision); rule.waitForIdle()
        assertEquals(null, h.recommended); assertEquals("55", h.weight); assertEquals("5", h.reps)
    }

    @Test fun znanaWada_przelacznikCzujeSieSlabiejNadpisujeWpisanaRecznieWartosc() {
        val h = Host().apply { workout = listOf(bench) }; sync(h, bench.decision); rule.waitForIdle()
        rule.runOnIdle { h.weight = "42,5"; h.reps = "7" }                // użytkownik wpisał ręcznie dla TEGO SAMEGO ćwiczenia
        rule.runOnIdle { h.feelWeak = true }; rule.waitForIdle()
        assertEquals("ZNANA WADA: ręczny ciężar został nadpisany przez korektę −10%", "36", h.weight); assertEquals("ZNANA WADA: ręczne powtórzenia nadpisane", "9", h.reps)
    }

    @Test fun znanaWada_zmianaPlanuNadpisujeWpisanaRecznieWartosc() {
        val h = Host().apply { workout = listOf(bench) }; sync(h, bench.decision); rule.waitForIdle()
        rule.runOnIdle { h.weight = "42,5"; h.reps = "7" }
        rule.runOnIdle { h.workout = listOf(bench, pushup) }; rule.waitForIdle()                // np. zamiana innego ćwiczenia albo odświeżenie planu
        assertEquals("ZNANA WADA: zmiana planu nadpisała ręczny ciężar", "40", h.weight); assertEquals("9", h.reps)
    }

    @Test fun zmianaCwiczeniaNadpisujeWartosci_toZamierzone() {
        val h = Host().apply { workout = listOf(bench, pushup) }; sync(h, bench.decision); rule.waitForIdle()
        rule.runOnIdle { h.weight = "42,5" }
        rule.runOnIdle { h.key = pushup.ref.key; h.name = pushup.ref.name }; rule.waitForIdle()
        assertEquals("0", h.weight); assertEquals(pushup.decision.targetReps.toString(), h.reps)
    }
}
