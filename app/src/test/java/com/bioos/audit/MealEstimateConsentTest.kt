package com.bioos.audit

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.profile.validProfile
import com.bioos.ui.nutrition.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@Implements(AiBridge::class, isInAndroidSdk = false)
class EstimateBridge {
    companion object {
        var invocations = 0
        var returnValue = true
        var response = CompletableDeferred<Unit>()
        var finished = false
        fun reset() {
            invocations = 0
            finished = false
            returnValue = true
            response = CompletableDeferred()
        }
        private suspend fun estimate(day: String, description: String): NutritionLogEntity? {
            invocations++
            response.await()
            finished = true
            return if (returnValue) NutritionLogEntity(dayKey = day, timestampMs = 7L,
                mealDescription = description, calories = 199, proteinG = 12, fatG = 7, carbsG = 22) else null
        }
    }

    @Suppress("UNUSED_PARAMETER")
    @Implementation
    suspend fun analyzeMealTextWithAiOrFallback(day: String, text: String, provider: AiProvider,
        model: String, key: String, backup: String) = estimate(day, text)

    @Suppress("UNUSED_PARAMETER")
    @Implementation
    suspend fun analyzeMealPhotoWithAi(day: String, bitmap: Bitmap, hint: String, provider: AiProvider,
        model: String, key: String, backup: String): Result<NutritionLogEntity> =
        estimate(day, hint)?.let { Result.success(it) } ?: Result.failure(IllegalStateException("offline"))
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], shadows = [EstimateBridge::class],
    instrumentedPackages = ["com.bioos.core.ai"])
class MealEstimateConsentTest {
    private val ui = createComposeRule()
    private val day = "2026-02-11"
    private val a = "porcja 1"
    private val b = "porcja 2"
    private val input = mutableStateOf("zapiekanka")
    private val note = mutableStateOf(a)
    private val busy = mutableStateOf(false)
    private val status = mutableStateOf("")
    private val bitmap = mutableStateOf<Bitmap?>(null)
    private lateinit var db: BioDatabase

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            db = Room.inMemoryDatabaseBuilder(app, BioDatabase::class.java).allowMainThreadQueries().build()
            EstimateBridge.reset()
        }
        override fun after() {
            EstimateBridge.response.cancel()
            db.close()
        }
    }).around(ui)

    private fun start(photo: Boolean, click: Boolean = true) {
        val app = RuntimeEnvironment.getApplication()
        val config = ConfigRepository(app.getSharedPreferences("isolated", 0))
        val bridge = AiBridge()
        if (photo) bitmap.value = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        ui.setContent {
            val scope = rememberCoroutineScope()
            val currentConfig by config.config.collectAsState()
            MaterialTheme {
                if (photo) {
                    bitmap.value?.let {
                        PhotoPreviewCard(it, day, note, busy, bitmap, input, status, scope, config,
                            currentConfig, bridge, db.bioDao())
                    }
                } else androidx.compose.foundation.layout.Column {
                    MealInputBlock(day, validProfile(), emptyList(), emptyList(), 0, 2000, 100, 250, 80,
                        {}, {}, input, busy, remember { mutableStateOf(false) }, remember { mutableStateOf("") },
                        status, scope, config, currentConfig, bridge, db.bioDao(), showDictation = false)
                }
            }
        }
        if (click) {
            ui.onNodeWithText(if (photo) "Oblicz dla tej porcji" else "Dodaj wpisany posiłek").performClick()
            ui.waitForIdle()
            assertEquals(1, EstimateBridge.invocations)
        }
    }

    private fun release() {
        ui.runOnIdle { EstimateBridge.response.complete(Unit) }
        ui.waitUntil(5_000) { !busy.value }
        ui.waitForIdle()
    }

    private fun noLogs() {
        val rows = runBlocking { db.bioDao().observeNutritionForDay(day).first() }
        assertTrue(rows.toString(), rows.isEmpty())
    }

    private fun saveOnce(photo: Boolean) {
        start(photo)
        release()
        noLogs()
        ui.onNodeWithText("Zapisz w dzienniku").performClick()
        ui.waitUntil(5_000) { !busy.value }
        ui.waitForIdle()
        ui.onNodeWithText("Zapisz w dzienniku").assertDoesNotExist()
        val row = runBlocking { db.bioDao().getNutritionForDay(day) }.single()
        assertEquals(199, row.calories)
        assertEquals(12, row.proteinG)
        assertEquals(if (photo) a else "zapiekanka", row.mealDescription)
        assertEquals(if (photo) "zapiekanka" else "", input.value)
        assertEquals(1, EstimateBridge.invocations)
    }

    @Test fun confirmationLogsExactlyOnePhotoWithoutResettingText() = saveOnce(true)
    @Test fun confirmationLogsExactlyOneText() = saveOnce(false)

    @Test fun dismissKeepsPhotoEditable() {
        start(true)
        val bmp = bitmap.value
        release()
        ui.onNodeWithText("Wróć").performClick()
        ui.waitForIdle()
        assertSame(bmp, bitmap.value)
        assertEquals(a, note.value)
        noLogs()
    }

    @Test fun changingAndRestoringThePortionInvalidatesTheOriginalRequest() {
        start(true)
        ui.runOnIdle { note.value = b }
        ui.runOnIdle { note.value = a }
        release()
        ui.onNodeWithText("Zapisz w dzienniku").assertDoesNotExist()
        noLogs()
    }

    @Test fun profileChangedAfterEstimateRequiresNewReview() {
        start(false)
        release()
        runBlocking {
            val p = validProfile().copy(allergies = listOf("migdały"))
            db.bioDao().upsertProfile(com.bioos.data.profile.ProfileMapper.toEntity(p, 1, 1, 1))
            db.bioDao().insertFoodExclusions(com.bioos.data.profile.ProfileMapper.toExclusions(p))
        }
        ui.onNodeWithText("Zapisz w dzienniku").performClick()
        ui.waitUntil(5_000) { !busy.value }
        ui.waitForIdle()
        noLogs()
        assertTrue(status.value.contains("Profil"))
        assertEquals("zapiekanka", input.value)
    }

    @Test fun textRequiresReview() {
        start(false)
        release()
        assertTrue(EstimateBridge.finished)
        noLogs()
        ui.onNodeWithText("199", substring = true).assertExists()
    }

    @Test fun photoRequiresReview() {
        start(true)
        release()
        assertTrue(EstimateBridge.finished)
        noLogs()
        ui.onNodeWithText("199", substring = true).assertExists()
    }

    @Test fun cancelledPhotoCannotBeLogged() {
        start(true)
        ui.onNodeWithText("Anuluj").performClick()
        release()
        noLogs()
        assertNull(bitmap.value)
        assertEquals("zapiekanka", input.value)
    }

    @Test fun newPhotoSurvivesEarlierResponse() {
        start(true)
        ui.onNodeWithText("Anuluj").performClick()
        ui.waitForIdle()
        val replacement = Bitmap.createBitmap(21, 21, Bitmap.Config.ARGB_8888)
        ui.runOnIdle { bitmap.value = replacement; note.value = b }
        release()
        assertSame(replacement, bitmap.value)
        assertEquals(b, note.value)
        noLogs()
    }

    @Test fun rewrittenInputSurvivesLateResponse() {
        start(false)
        ui.runOnIdle { input.value = "zupa pomidorowa" }
        release()
        assertEquals("zupa pomidorowa", input.value)
        noLogs()
    }

    @Test fun textFailureDoesNotSave() {
        start(false)
        EstimateBridge.returnValue = false
        release()
        noLogs()
        assertEquals("zapiekanka", input.value)
    }

    @Test fun photoFailureKeepsTheImage() {
        start(true)
        val old = bitmap.value
        EstimateBridge.returnValue = false
        release()
        noLogs()
        assertSame(old, bitmap.value)
    }

    @Test fun closeBeforeEstimateDoesNotCallAnything() {
        start(true, click = false)
        ui.onNodeWithText("Anuluj").performClick()
        ui.waitForIdle()
        assertNull(bitmap.value)
        assertEquals(0, EstimateBridge.invocations)
        noLogs()
    }
}
