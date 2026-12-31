package com.bioos.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.data.db.*
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
class ResetApplicationSnapshotTest {
    @Test fun publishedUndoSnapshotPrecedesHistoryReset() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as BioOsApp
        app.profileRepository.save(validProfile())
        val dao = app.database.bioDao()
        dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 100L, endedAtMs = 200L))
        val result = app.resetTrainerHistory(false)
        if (!DatabaseRestore.hasUndo(app)) {
            throw AssertionError(result, ShadowLog.getLogsForTag("BioRestore").lastOrNull()?.throwable)
        }
        assertTrue(dao.getRecentSessions(5).isEmpty())
    }

    private fun resumeInProcess(clear: Boolean, commit: Boolean = true) = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication() as BioOsApp
        val dao = app.database.bioDao()
        val cfg = app.configRepository
        app.profileRepository.save(validProfile().copy(injuries = "QA"))
        cfg.commitCheckInOffset(177)
        app.morningDraft.weight = "81"
        app.trainingService.generatePlan()
        app.trainingService.refreshBlock()
        assertNotNull(dao.getTrainingPlan())
        assertNotNull(app.trainingService.week.value)
        val operation = PendingTrainerReset(zoneMin = 122, zoneMax = 138)
        cfg.prepareReset(operation)
        if (commit) {
            dao.resetTrainerHistory(operation, clear)
            val sql = app.database.openHelper.writableDatabase
            val table = sql.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name LIKE '%reset%'").use {
                check(it.moveToFirst())
                it.getString(0)
            }
            sql.execSQL("CREATE TRIGGER refusal BEFORE DELETE ON $table BEGIN SELECT RAISE(ABORT, 'qa'); END")
            assertFalse(app.retryReset())
            assertTrue(app.resetNeedsRecovery.value)
            assertTrue(runCatching { cfg.commitCheckInOffset(91) }.isFailure)
            sql.execSQL("DROP TRIGGER refusal")
        }
        // An event after SQL must survive any number of completions of the original reset.
        val previous = dao.getRecentSessions(100).map { it.id }.toSet()
        if (commit) assertTrue(previous.isEmpty())
        val sentinel = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 100, endedAtMs = 200))
        assertTrue(app.retryReset())
        assertFalse(app.resetNeedsRecovery.value)
        assertEquals(!commit, dao.getTrainingPlan() != null)
        assertEquals(!commit, app.trainingService.plan.value is com.bioos.data.strength.PlanState.Ready)
        assertEquals(!commit, app.trainingService.week.value != null)
        assertEquals(!commit, app.morningDraft.weight == "81")
        val profile = (app.profileRepository.state.value as com.bioos.data.profile.ProfileState.Ready).profile
        assertEquals(!(commit && clear), profile.injuries == "QA")
        assertEquals(if (commit) null else 177, cfg.config.value.calorieAdjustmentKcal)
        cfg.commitCheckInOffset(91)
        assertTrue(app.retryReset())
        assertEquals(91, cfg.config.value.calorieAdjustmentKcal)
        assertEquals(previous + sentinel, dao.getRecentSessions(100).map { it.id }.toSet())
    }

    @Test fun activeServicesRefreshBeforeUnlocking() = resumeInProcess(false)
    @Test fun removedInjuriesDoNotSurviveInMemory() = resumeInProcess(true)
    @Test fun failureBeforeSqlPreservesLiveState() = resumeInProcess(true, commit = false)
}
