package com.bioos.domain.profile

import com.bioos.data.cycle.CyclePeriod
import com.bioos.data.cycle.CycleRepository
import com.bioos.data.cycle.CycleStore
import com.bioos.data.cycle.MemoryCyclePrefs
import com.bioos.domain.cycle.CycleAvailability
import com.bioos.domain.cycle.CycleSettings
import com.bioos.domain.cycle.CycleStatus
import com.bioos.domain.micro.Micro
import com.bioos.domain.nutrition.EnergyMath
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.nutrition.PolishNorms
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Płeć: tylko kobieta i mężczyzna. Bez trzeciej opcji w kodzie, formułach, normach, UI i cyklu. */
class TwoSexesTest {
    @Test fun `w kodzie zrodlowym i tekstach nie ma odwolan do trzeciej opcji plci`() {
        val bad = Regex("UNDISCLOSED|Nie podaję|nie podaję|NIE PODAJĘ|KCAL_FLOOR_UNDISCLOSED|MIFFLIN_UNKNOWN")
        // dozwolony ślad: migracja 26→27 (SQL i jej test) oraz test mappera, że stary zapis w bazie czyta się jak brak wyboru
        val allowedFiles = setOf("TwoSexesTest.kt", "MigrationSql.kt", "Migrations.kt", "Migration26To27Test.kt", "SexTest.kt")
        val offenders = mutableListOf<String>()
        listOf(File("src/main/java"), File("src/test/java")).forEach { r ->
            assertTrue(r.exists())
            r.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name !in allowedFiles }.forEach { f ->
                f.readLines().forEachIndexed { i, l -> if (bad.containsMatchIn(l)) offenders += "${f.name}:${i + 1}: ${l.trim().take(90)}" }
            }
        }
        assertEquals(emptyList<String>(), offenders)
        // w SexTest dozwolone tylko jedno odwołanie: stary zapis „UNDISCLOSED” w bazie czytany jak brak wyboru
        val sexTestHits = File("src/test/java/com/bioos/domain/profile/SexTest.kt").readLines().filter { bad.containsMatchIn(it) }
        assertEquals(1, sexTestHits.size); assertTrue(sexTestHits.single().contains("stary zapis"))
        // w kodzie głównym tylko migracja
        val mainHits = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f -> f.readLines().filter { bad.containsMatchIn(it) }.map { f.name } }.toSet()
        assertEquals(setOf("MigrationSql.kt"), mainHits)
    }

    @Test fun `wzory dla dwoch plci - BMR, HRmax i dolna granica, brak wyboru ostroznie`() {
        assertEquals(1750, EnergyMath.mifflinBmrKcal(78f, 180, 32, Sex.MALE)); assertEquals(1584, EnergyMath.mifflinBmrKcal(78f, 180, 32, Sex.FEMALE))
        assertEquals(1584, EnergyMath.mifflinBmrKcal(78f, 180, 32, null))
        assertEquals(178, HeartRateZones.estimatedMaxHr(32, Sex.FEMALE)); assertEquals(186, HeartRateZones.estimatedMaxHr(32, Sex.MALE))
        assertEquals(1400, SexParams.kcalFloor(Sex.FEMALE)); assertEquals(1800, SexParams.kcalFloor(Sex.MALE)); assertEquals(1800, SexParams.kcalFloor(null))
        assertEquals(2100, SexParams.effectiveFloor(Sex.FEMALE, 2100))      // BMR jako dolna granica nadal działa
        assertNotNull(SexParams.sexNote(null)); assertNull(SexParams.sexNote(Sex.MALE))
        assertFalse(SexParams.sexNote(null)!!.contains("średni"))
    }

    @Test fun `normy zywienia dla dwoch plci, bez wyboru brak`() {
        val t = PolishNorms.TABLE
        assertEquals(10.0, t.normFor(Micro.IRON, Sex.MALE, 30)!!, 0.0); assertEquals(18.0, t.normFor(Micro.IRON, Sex.FEMALE, 30)!!, 0.0)
        assertEquals(10.0, t.normFor(Micro.IRON, Sex.FEMALE, 55)!!, 0.0)
        assertNull(t.normFor(Micro.IRON, null, 30))
    }

    private class Store : CycleStore {
        override fun observe(): Flow<List<CyclePeriod>> = flowOf(emptyList())
        override suspend fun all() = emptyList<CyclePeriod>()
        override suspend fun insert(p: CyclePeriod, nowMs: Long) {}
        override suspend fun setEnd(startDayKey: String, endDayKey: String?) {}
        override suspend fun delete(startDayKey: String) {}
    }

    @Test fun `cykl dostepny tylko dla kobiety - mezczyzna i brak plci ukryte, a ustawienia nieaktywne`() = runBlocking {
        assertTrue(CycleAvailability.availableFor(Sex.FEMALE)); assertFalse(CycleAvailability.availableFor(Sex.MALE)); assertFalse(CycleAvailability.availableFor(null))
        val prefs = MemoryCyclePrefs(CycleSettings(enabled = true))
        var sex: Sex? = Sex.FEMALE
        val repo = CycleRepository(Store(), prefs, available = { CycleAvailability.availableFor(sex) })
        assertTrue(repo.effectiveSettings().enabled)
        assertTrue(repo.assessment().status != CycleStatus.NOT_TRACKING)
        sex = Sex.MALE
        assertFalse(repo.effectiveSettings().enabled)                       // włączone wcześniej, ale płeć = mężczyzna → nieaktywne
        assertEquals(CycleStatus.NOT_TRACKING, repo.assessment().status)
        sex = null
        assertEquals(CycleStatus.NOT_TRACKING, repo.assessment().status)
    }
}
