package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.BioDatabase
import com.bioos.data.strength.*
import com.bioos.domain.strength.*
import com.bioos.ui.newui.StrengthSummaryRoute
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Etap14WarmSummaryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: BioDatabase
    @After fun close() { if (::db.isInitialized) db.close() }

    private fun display(includeWork: Boolean) {
        db = Room.inMemoryDatabaseBuilder(rule.activity, BioDatabase::class.java).build()
        val dao = db.bioDao()
        val writer = SetWriter(dao)
        val ref = ExerciseRef.fromKey("bench_bb")
        val id = runBlocking {
            suspend fun set(sid: Long?, at: Long, kg: Float, role: SetRole) =
                writer.save(sid, 0, at, ref.name, ref.id, kg, 8, 2, null, null, null,
                    SetWriter.Intent(ref.key, dao.trainingContext(ref), role, 1))
            val sid = set(null, 10, 20f, SetRole.WARMUP).sessionId
            if (includeWork) {
                set(sid, 2010, 60f, SetRole.WORK)
                set(sid, 4010, 40f, SetRole.BACKOFF)
            }
            dao.finishSession(sid, 5000)
            sid
        }
        rule.setContent { MaterialTheme { StrengthSummaryRoute(dao, id, {}) } }
        rule.waitUntil(10000) { rule.onAllNodesWithText("Ukończone serie",substring=true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun warmUpOnlyIsKeptWithoutClaimingWork() {
        display(false)
        rule.onNodeWithText("Ukończone serie · 1", substring=true).assertExists()
        rule.onNodeWithText("Tylko rozgrzewka. Bez zmiany podstawy progresji.").assertExists()
    }

    @Test fun backOffAddsToWorkButWarmUpDoesNot() {
        display(true)
        rule.onNodeWithText("Ukończone serie · 3", substring=true).assertExists()
        rule.onNodeWithText("Bez rozgrzewki · 2 serie · 800 kg").assertExists()
    }
}
