package com.bioos.data.checkin

import android.app.Application
import androidx.room.Room
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.db.BioDatabase
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.nutrition.RoomCalorieDataSource
import com.bioos.data.profile.*
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.data.readiness.RoomReadinessDataSource
import com.bioos.data.strength.*
import com.bioos.domain.checkin.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Etap 13. Zmiana ręczna między sporządzeniem raportu i pierwszym kliknięciem.
 *  Proponowany kontrakt: przed zapisem korekty odrzucić zmianę odwracającą kierunek.
 *  Repozytorium i usługi używają wyłącznie losowej bazy Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class Etap13StaleOffsetRoomTest {
    private fun firstDecision(change: Change.KcalOffset, manual: Int?) = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val name = "etap13-offset-" + UUID.randomUUID() + ".db"
        val db = Room.databaseBuilder(app, BioDatabase::class.java, name).build()
        val job = SupervisorJob()
        val workers = CoroutineScope(job + Dispatchers.IO)
        try {
            val day = "2026-12-28"
            val week = WeekKeys.of(day)
            val now = LocalDate.parse(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val profile = RoomProfileDataSource(db)
            profile.upsertProfile(ProfileMapper.toEntity(validProfile(), 1, now, now))
            val profiles = ProfileRepository(profile, workers, clock = { now })
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            val training = TrainingService(RoomTrainingDataSource(db), profiles, workers, clock = { now })
            withTimeout(10000) { training.plan.first { it !is PlanState.Loading } }
            val dao = db.bioDao()
            val body = BodyRepository(RoomBodyDataSource(dao), profiles, PhotoStorage(app.filesDir), workers, clock = { now })
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), workers, clock = { now })
            val from = change.newOffsetKcal - change.deltaKcal
            var offset: Int? = from
            var writes = 0
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, { offset }, clock = { now })
            val room = RoomCheckInDataSource(dao)
            val report = CorrectionReport(Goal.MASS, VerdictKind.CHANGES, "QA", listOf(change),
                emptyList(), emptyList(), emptyList(), emptyList(), listOf(change.rule))
            room.saveReport(StoredReport(0, week, day, now, 7.0, report, listOf(ChangeDecision())))
            val service = CheckInService(room, profiles, body, training, calories, readiness,
                { offset }, { writes++; offset = it }, workers, clock = { now })
            withTimeout(10000) { service.current.first { it != null } }
            if (manual != null) {
                require((change.newOffsetKcal - manual) * change.deltaKcal < 0)
                offset = manual
            }
            val attempt = service.decide(week, 0, true)
            if (manual != null) {
                assertEquals("Zastąpiono nowszą decyzję użytkownika", manual, offset)
                assertEquals("Nie wolno wykonać nawet przejściowego zapisu", 0, writes)
                assertFalse(attempt is CheckInService.DecideOutcome.Applied)
                assertNotEquals(DecisionStatus.ACCEPTED, room.getReport(week)?.decisions?.single()?.status)
            } else {
                assertTrue(attempt.toString(), attempt is CheckInService.DecideOutcome.Applied)
                assertEquals(change.newOffsetKcal, offset)
                assertEquals(1, writes)
                assertEquals(DecisionStatus.ACCEPTED, room.getReport(week)?.decisions?.single()?.status)
            }
        } finally {
            job.cancelAndJoin()
            db.close()
            app.deleteDatabase(name)
        }
    }

    private val plus = Change.KcalOffset(3, 350, 150, "Naddatek +200 → +350 kcal")
    private val minus = Change.KcalOffset(2, 200, -150, "Naddatek +350 → +200 kcal")
    @Test fun plannedIncreaseCannotLowerManualValue() = firstDecision(plus, 400)
    @Test fun plannedDecreaseCannotRaiseManualValue() = firstDecision(minus, 150)
    @Test fun plannedIncreaseWhenBaseStillCurrent() = firstDecision(plus, null)
    @Test fun plannedDecreaseWhenBaseStillCurrent() = firstDecision(minus, null)
}
