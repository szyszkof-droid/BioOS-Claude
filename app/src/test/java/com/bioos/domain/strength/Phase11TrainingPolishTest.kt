package com.bioos.domain.strength

import com.bioos.domain.cardio.TreadmillInput
import com.bioos.domain.format.PolishDates
import com.bioos.domain.format.PolishNumbers
import com.bioos.ui.nav.AppRoute
import com.bioos.ui.nav.NewTab
import com.bioos.ui.nav.RouteState
import com.bioos.ui.newui.BioTone
import com.bioos.ui.newui.NewTrainingState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase11TrainingPolishTest {

    // ---------- Wazne 2: gorny limit ciezaru i progi potwierdzenia ----------

    @Test fun `SetEntry odrzuca ciezar powyzej 500 kg i akceptuje 500 kg`() {
        assertTrue(SetEntry.validate("Przysiad", "500", "5", "2") is SetEntryResult.Ok)
        val over = SetEntry.validate("Przysiad", "500,5", "5", "2") as SetEntryResult.Error
        assertEquals("Podaj realistyczny ciężar (maks. 500 kg).", over.message)
        val huge = SetEntry.validate("Przysiad", "99999", "5", "2") as SetEntryResult.Error
        assertEquals("Podaj realistyczny ciężar (maks. 500 kg).", huge.message)
    }

    @Test fun `SetEntry wykrywa ciezar ponad 2x zalecenia i 0 kg na cwiczeniu z obciazeniem`() {
        assertTrue(SetEntry.isSuspiciousWeight(250f, 40f))
        assertFalse(SetEntry.isSuspiciousWeight(80f, 40f))
        assertFalse(SetEntry.isSuspiciousWeight(22.5f, 15f))
        assertFalse(SetEntry.isSuspiciousWeight(50f, 0f))
        assertFalse(SetEntry.isSuspiciousWeight(50f, null))

        assertTrue(SetEntry.isZeroOnWeighted(0f, 40f))
        assertFalse(SetEntry.isZeroOnWeighted(0f, 0f))
        assertFalse(SetEntry.isZeroOnWeighted(0f, null))
        assertFalse(SetEntry.isZeroOnWeighted(20f, 40f))
    }

    // ---------- Wazne 4: walidacja nachylenia biezni ----------

    @Test fun `TreadmillInput zwraca 0 dla pustego pola i null dla blednego zapisu nachylenia`() {
        assertEquals(0.0, TreadmillInput.parseIncline("")!!, 0.0001)
        assertEquals(0.0, TreadmillInput.parseIncline("   ")!!, 0.0001)
        assertEquals(6.5, TreadmillInput.parseIncline("6,5")!!, 0.0001)
        assertEquals(6.0, TreadmillInput.parseIncline("6.0")!!, 0.0001)
        assertNull(TreadmillInput.parseIncline("6,,0"))
        assertNull(TreadmillInput.parseIncline("abc"))
        assertNull(TreadmillInput.parseSpeed("6,,0"))
        assertEquals(5.5, TreadmillInput.parseSpeed("5,5")!!, 0.0001)
    }

    // ---------- Drobne 2: bezosobowy styl i przecinek dziesietny w UI ----------

    @Test fun `DoubleProgression nie uzywa pierwszej osoby i StrengthFormat zamienia kropki na przecinki`() {
        val bench = ExerciseCatalog.get("bench_bb")!!
        val start = DoubleProgression.next(bench, emptyList(), 80f)
        val failed = DoubleProgression.next(bench, listOf(SessionSets(1, 1000, listOf(LoggedSet(60f, 5, 0)))), 80f)
        val addLoad = DoubleProgression.next(bench, listOf(SessionSets(1, 1000, listOf(LoggedSet(60f, 12, 2)))), 80f)
        val holdHard = DoubleProgression.next(bench, listOf(SessionSets(1, 1000, listOf(LoggedSet(60f, 12, 1)))), 80f)
        val addReps = DoubleProgression.next(bench, listOf(SessionSets(1, 1000, listOf(LoggedSet(60f, 8, 2)))), 80f)
        val hold = DoubleProgression.next(bench, listOf(SessionSets(1, 1000, listOf(LoggedSet(60f, 8, 1)))), 80f)

        val forbidden = listOf("dobierzemy", "Zostaję", "zostaję", "celuję", "dołożymy")
        for (decision in listOf(start, failed, addLoad, holdHard, addReps, hold)) {
            for (word in forbidden) {
                assertFalse("Nieoczekiwana 1. osoba '$word' w: ${decision.reason}", word in decision.reason)
            }
        }
        assertEquals(
            "47,5 kg +2,5 kg = 62,5 kg",
            StrengthFormat.polishReason("47.5 kg +2.5 kg = 62.5 kg")
        )
    }

    // ---------- Drobne 10: Wstecz z Cardio nie wraca do Sily ----------

    @Test fun `Wstecz po przelaczeniu podzakladki Sila na Cardio wraca do poprzedniej zakladki`() {
        val fromToday = RouteState(AppRoute.TODAY)
        fromToday.selectTab(NewTab.TRAINING)
        assertEquals(AppRoute.STRENGTH, fromToday.current)
        fromToday.go(AppRoute.CARDIO)
        assertEquals(AppRoute.CARDIO, fromToday.current)
        fromToday.back()
        assertEquals(AppRoute.TODAY, fromToday.current)

        val fromDiet = RouteState(AppRoute.TODAY)
        fromDiet.selectTab(NewTab.DIET)
        fromDiet.selectTab(NewTab.TRAINING)
        fromDiet.go(AppRoute.CARDIO)
        fromDiet.back()
        assertEquals(AppRoute.NUTRITION, fromDiet.current)
        fromDiet.back()
        assertEquals(AppRoute.TODAY, fromDiet.current)
    }

    // ---------- Drobne 1, 11 i Etap 10: odmiana serii i format daty ----------

    @Test fun `odmiana serii i format daty biezni sa poprawne po polsku`() {
        assertEquals("seria", PolishNumbers.plural(1, "seria", "serie", "serii"))
        assertEquals("serie", PolishNumbers.plural(2, "seria", "serie", "serii"))
        assertEquals("serie", PolishNumbers.plural(4, "seria", "serie", "serii"))
        assertEquals("serii", PolishNumbers.plural(5, "seria", "serie", "serii"))
        assertEquals("serii", PolishNumbers.plural(12, "seria", "serie", "serii"))
        assertEquals("serie", PolishNumbers.plural(23, "seria", "serie", "serii"))
        assertEquals("14.12.2026", PolishDates.formatDayKey("2026-12-14"))
    }

    // ---------- Kontrakt strukturalny Phase 11 ----------

    @Test fun `manifest rejestruje StrengthRestTimerReceiver i usunieto zargon oraz pierwsza osobe`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("Brak StrengthRestTimerReceiver w AndroidManifest.xml", ".reminder.StrengthRestTimerReceiver" in manifest)
        val header = File("src/main/java/com/bioos/ui/newui/TodayHeader.kt").readText()
        assertFalse("Zargon Androida nadal w TodayHeader.kt", "TYPE_STEP_COUNTER" in header)
        val customLib = File("src/main/java/com/bioos/core/config/CustomExerciseLibrary.kt").readText()
        assertTrue("Brak funkcji delete w CustomExerciseLibrary.kt", "fun delete(key: String): Boolean" in customLib)
        val atlasRoute = File("src/main/java/com/bioos/ui/newui/NewAtlasRoute.kt").readText()
        assertTrue("Atlas BackHandler powinien zamykac otwarta karte", "BackHandler(enabled = panelOpen, onBack = ::closeCard)" in atlasRoute)
        val trailingLambdaState = NewTrainingState(null, null, null, BioTone.NEUTRAL, false) {}
        assertFalse(trailingLambdaState.sessionActive)
    }
}
