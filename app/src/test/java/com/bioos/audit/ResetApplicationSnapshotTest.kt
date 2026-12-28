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
}
