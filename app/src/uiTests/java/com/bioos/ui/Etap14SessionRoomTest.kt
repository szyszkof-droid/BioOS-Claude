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
class Etap14SessionRoomTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BioDatabase::class.java)
        .allowMainThreadQueries().build()
    private val dao = db.bioDao()
    private val source = RoomTrainingDataSource(db)
    private val ref = ExerciseRef.fromKey("bench_bb")
    private val writer = SetWriter(dao)
    private val spec = ProgressionSpec(RepRange(6, 12), 2.5f, 20f)

    @After fun close() { db.close() }

    private suspend fun save(session: Long? = null, at: Long = 100L, ref: ExerciseRef = this.ref,
        issue: Boolean = false, stop: Boolean = false, role: SetRole = SetRole.WORK,
        context: TrainingContext? = null) =
        writer.save(session, 0, at, ref.name, ref.id, 60f, 12, 2, 141, 130, 9,
            SetWriter.Intent(ref.key, context ?: dao.trainingContext(ref), role, 778L, issue, stop))

    @Test fun delayedRecoveryIsAttachedOnceToTheRightInterval() = runBlocking {
        val a = save()
        val row = dao.strengthSetById(a.setId)!!
        assertNull(row.hrr60DropBpm)
        assertFalse(row.matchesLive(a.sessionId, "squat_bb", null))
        assertFalse(row.matchesLive(a.sessionId, ref.key, "A/TOTAL"))
        assertFalse(row.matchesLive(a.sessionId+1, ref.key, null))
        assertTrue(row.matchesLive(a.sessionId, ref.key, null))
        assertFalse(dao.recordRecovery(row.copy(sessionId = a.sessionId + 1), 60_100, 122))
        assertFalse(dao.recordRecovery(row, 57_999, 122))
        assertFalse(dao.recordRecovery(row, 66_100, 122))
        assertTrue(dao.recordRecovery(row, 61_100, 122))
        assertFalse(dao.recordRecovery(row, 62_100, 117))
        val next = save(a.sessionId, 70_000, ExerciseRef.fromKey("squat_bb"))
        assertNull(dao.strengthSetById(next.setId)!!.hrr60DropBpm)
        assertEquals(8, dao.strengthSetById(a.setId)!!.hrr60DropBpm)
        assertEquals(778L, dao.strengthSetById(next.setId)!!.planRevision)
    }

    @Test fun editAndRemovalInvalidateTheSample() = runBlocking {
        val a = save()
        val row = dao.strengthSetById(a.setId)!!
        assertTrue(dao.reviseStrengthSet(row, false, 60f, 12, 3))
        assertFalse(dao.recordRecovery(row, 61_100, 123))
        val updated = dao.strengthSetById(a.setId)!!
        assertEquals(3, updated.reserve)
        assertTrue(dao.removeStrengthSet(updated, false, true))
        assertFalse(dao.recordRecovery(updated, 61_100, 123))
    }

    @Test fun techniqueCorrectionDoesNotCreateAnotherSet() = runBlocking {
        val a = save()
        save(a.sessionId, 300)
        val last = save(a.sessionId, 500, issue = true)
        suspend fun advice() = DoubleProgression.next(spec, SessionGrouper.group(source.movement(ref).rows))
        assertEquals(ProgressionKind.HOLD, advice().kind)
        assertTrue(advice().reason.contains("technik"))
        val row = dao.strengthSetById(last.setId)!!
        assertTrue(dao.reviseTechnique(row, false))
        assertFalse(dao.reviseTechnique(row, false))
        assertEquals(3, dao.getSetsForSession(a.sessionId).size)
        assertEquals(ProgressionKind.ADD_LOAD, advice().kind)
    }

    private fun stations(movement: ExerciseRef) = runBlocking {
        val a = LoadOptions("A", LoadUnit.TOTAL, listOf(60f, 62.5f))
        val settings = StationSettings().select(a)
        assertTrue(dao.setStrengthPreference(movement.key, settings.encode(), 0))
        val saved = save(ref = movement)
        val old = source.movement(movement)
        assertEquals(1, old.rows.size)
        for ((i, station) in listOf(a.copy(key = "B"), a.copy(unit = LoadUnit.PER_HAND)).withIndex()) {
            assertTrue(dao.setStrengthPreference(movement.key, settings.select(station).encode(), 1L+i))
            assertTrue(source.movement(movement).rows.isEmpty())
            assertTrue(runCatching { save(saved.sessionId, 700L, movement, context = old.context) }.isFailure)
        }
        assertTrue(dao.setStrengthPreference(movement.key, settings.encode(), 3))
        assertEquals(old.rows, source.movement(movement).rows)
        assertEquals(1, dao.getSetsForSession(saved.sessionId).size)
    }

    @Test fun planStationIsolation() = stations(ref)
    @Test fun ownStationIsolation() = stations(ExerciseRef.fromName("Moja maszyna 16"))

    @Test fun stopIsAtomicAndBlocksOtherMovements() = runBlocking {
        val a = save(stop = true)
        assertTrue(dao.strengthSetById(a.setId)!!.stopped == true)
        val b = ExerciseRef.fromKey("squat_bb")
        assertEquals(ReturnState.STOP, source.movement(b).context.readiness)
        assertTrue(runCatching { save(a.sessionId, 300, b) }.isFailure)
        assertEquals(1, dao.getSetsForSession(a.sessionId).size)
    }

    @Test fun editRespectsKnownStationAndAllowsExplicitReconfiguration() = runBlocking {
        val station = LoadOptions("Prasa", LoadUnit.TOTAL, listOf(60f, 65f))
        val selected = StationSettings().select(station)
        assertTrue(dao.setStrengthPreference(ref.key, selected.encode(), 0))
        val row = dao.strengthSetById(save().setId)!!
        assertFalse(dao.reviseStrengthSet(row, false, 62.5f, 10, 2))
        assertEquals(row, dao.strengthSetById(row.id))
        val updated = selected.select(station.copy(weights = listOf(60f, 62.5f, 65f)))
        assertTrue(dao.setStrengthPreference(ref.key, updated.encode(), 1))
        assertTrue(dao.reviseStrengthSet(row, false, 62.5f, 10, 2))
        assertEquals(62.5f, dao.strengthSetById(row.id)!!.weightKg, 0f)
    }

    @Test fun switchingEquipmentDoesNotValidateAnEditAgainstTheWrongMachine() = runBlocking {
        val current = LoadOptions("A", LoadUnit.TOTAL, listOf(60f, 70f))
        val selected = StationSettings().select(current)
        assertTrue(dao.setStrengthPreference(ref.key, selected.encode(), 0))
        val row = dao.strengthSetById(save().setId)!!
        val other = selected.select(LoadOptions("B", LoadUnit.PER_HAND, listOf(30f, 35f)))
        assertTrue(dao.setStrengthPreference(ref.key, other.encode(), 1))
        assertFalse(dao.reviseStrengthSet(row, false, 35f, 10, 2))
        assertTrue(dao.reviseStrengthSet(row, false, 70f, 10, 2))
    }

    @Test fun trendUsesSelectionWithoutWaitingForAnotherSet() = runBlocking {
        val first = LoadOptions("Prasa", LoadUnit.TOTAL, listOf(60f, 65f))
        val other = first.copy(unit = LoadUnit.PER_HAND)
        var settings = StationSettings()
        var revision = 0L
        suspend fun choose(equipment: LoadOptions?) {
            settings = settings.select(equipment)
            assertTrue(dao.setStrengthPreference(ref.key, settings.encode(), revision++))
        }
        choose(first)
        val session = save()
        choose(other)
        save(session.sessionId, 500L)
        suspend fun trend() = source.trendRecordsSince(0).map { it.loadIdentity }
        assertEquals(listOf(other.identity), trend())
        choose(first)
        assertEquals(listOf(first.identity), trend())
        choose(null)
        assertTrue(trend().isEmpty())
        assertEquals(2, source.setRecordsSince(0).size)
    }
}
