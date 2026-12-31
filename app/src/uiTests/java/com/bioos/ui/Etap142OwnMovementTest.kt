package com.bioos.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.BioDatabase
import com.bioos.data.strength.*
import com.bioos.domain.strength.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Etap142OwnMovementTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BioDatabase::class.java)
        .allowMainThreadQueries().build()
    private val dao = db.bioDao()
    private val source = RoomTrainingDataSource(db)
    private val a = LoadOptions("A", LoadUnit.TOTAL, listOf(60f, 62.5f))

    @After fun close() { db.close() }

    private suspend fun exercise(original: String, alias: String, useStation: Boolean) {
        val ref = ExerciseRef.fromName(original)
        val other = ExerciseRef.fromName(alias)
        assertTrue(ref.isCustom)
        assertEquals(ref.key, other.key)
        if (useStation) assertTrue(dao.setStrengthPreference(ref.key, StationSettings().select(a).encode(), 0L))
        val before = dao.trainingContext(ref)
        val saved = SetWriter(dao).save(null, 0L, 1000L, ref.name, ref.id,
            60f, 12, 2, null, null, null, SetWriter.Intent(ref.key, before, SetRole.WORK, null, false, false))
        val exact = source.movement(ref).rows
        assertEquals(1, exact.size)
        assertEquals(exact, source.movement(other).rows)
        assertEquals(exact, source.movement(ExerciseRef.fromKey(ref.key)).rows)
        assertTrue(source.movement(ExerciseRef.fromName("Żurawka QA")).rows.isEmpty())
        if (useStation) {
            for (gear in listOf(a.copy(key = "B"), a.copy(unit = LoadUnit.PER_HAND), a)) {
                val settings = StationSettings.from(dao.strengthPreference(ref.key))
                assertTrue(dao.setStrengthPreference(ref.key, settings.select(gear).encode(), settings.revision))
                val actual = source.movement(other).rows
                if (gear == a) assertEquals(exact, actual) else assertTrue(actual.isEmpty())
            }
        }
        assertEquals(1, dao.getSetsForSession(saved.sessionId).size)
    }

    @Test fun polishCaseWithStation() = runBlocking { exercise("Żuraw QA", "żuraw QA", true) }
    @Test fun internalSpacingWithStation() = runBlocking { exercise("żuraw  QA", "żuraw QA", true) }
    @Test fun casingAndSpacesWithoutStation() = runBlocking { exercise("Ławka  QA", "ławka qa", false) }
    @Test fun ordinaryAsciiControlWithStation() = runBlocking { exercise("Atlas QA", "atlas qa", true) }
}
