package com.bioos.audit

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.ui.cooking.CookingModeScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowApplication

@Implements(Application::class)
class CookingTestHost : ShadowApplication() {
    @RealObject lateinit var app: Application
    @Implementation fun onCreate() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }
}

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], shadows = [CookingTestHost::class],
    qualifiers = "w440dp-h1260dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CookingRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var closes = 0

    private fun screen(): StateRestorationTester {
        val recipe = RecipeSnapshot("Zupa", 2, emptyList(), listOf(
            "Podgrzej 3 min", "Gotuj 9 min", "Wymieszaj"
        ))
        shadowOf(rule.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val state = StateRestorationTester(rule)
        state.setContent { CookingModeScreen(recipe) { closes++ } }
        rule.onNodeWithText("Krok 1 z 3").assertExists()
        return state
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick()
    private fun count(n: Int) = rule.onAllNodesWithText("Wyłącz").assertCountEquals(n)
    private fun alarms(): List<Long> = rule.runOnIdle {
        val am = rule.activity.getSystemService(AlarmManager::class.java)
        shadowOf(am).scheduledAlarms.map { it.triggerAtMs }.sorted()
    }

    private fun twoTimers(): StateRestorationTester {
        val state = screen()
        tap("Minutnik z kroku: 3 min")
        count(1)
        tap("Dalej")
        tap("Minutnik z kroku: 9 min")
        count(2)
        assertEquals(2, alarms().size)
        return state
    }

    @Test fun touchLockPreservesTwoDeadlinesPositionAndPrivacy() {
        val state = twoTimers()
        val before = alarms()
        tap("Zablokuj")
        rule.onNodeWithText("Dalej").assertDoesNotExist()
        rule.onNodeWithText("Wyłącz").assertDoesNotExist()
        state.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("mikrofon wyłączony", substring = true).assertExists()
        rule.onNodeWithText("Krok 2 z 3").assertExists()
        assertEquals(before, alarms())
        tap("Odblokuj przyciski")
        count(2)
        assertEquals(before, alarms())
        tap("Dalej")
        rule.onNodeWithText("Krok 3 z 3").assertExists()
    }

    @Test fun lockCannotSilentlyFinishCooking() {
        screen()
        tap("Zablokuj")
        rule.onNodeWithText("Zakończ").assertDoesNotExist()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Odblokuj przyciski").assertExists()
        assertEquals(0, closes)
        tap("Odblokuj przyciski")
        tap("Zakończ")
        assertEquals(1, closes)
    }

    @Test fun restorePositionWithoutTimer() {
        val state = screen()
        tap("Dalej")
        rule.onNodeWithText("Krok 2 z 3").assertExists()
        state.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Krok 2 z 3").assertExists()
        count(0)
    }

    @Test fun restoreBothDeadlinesWithoutExtendingOrDuplicating() {
        val state = twoTimers()
        val before = alarms()
        rule.mainClock.advanceTimeBy(1800)
        state.emulateSavedInstanceStateRestore()
        count(2)
        assertEquals(before, alarms())
        assertEquals(0, closes)
    }

    @Test fun cancellationSurvivesRecreation() {
        val state = twoTimers()
        rule.onAllNodesWithText("Wyłącz")[1].performClick()
        count(1)
        val first = alarms().single()
        state.emulateSavedInstanceStateRestore()
        count(1)
        assertEquals(listOf(first), alarms())
    }

    @Test fun closingWithActiveTimersRequiresDecision() {
        twoTimers()
        tap("Zakończ")
        rule.runOnIdle { assertEquals(0, closes) }
        assertEquals(2, alarms().size)
    }

    @Test fun closingWithoutTimersExitsOnce() {
        screen()
        tap("Zakończ")
        rule.runOnIdle { assertEquals(1, closes) }
    }

    @Test fun changingStepsKeepsBothTimers() {
        twoTimers()
        val initial = alarms()
        tap("Dalej")
        tap("Wstecz")
        count(2)
        assertEquals(initial, alarms())
        rule.onAllNodesWithText("Wyłącz")[0].performClick()
        count(1)
        assertEquals(listOf(initial.last()), alarms())
    }

    @Test fun rejectedNotificationPermissionNeverPromisesAnUnscheduledTimer() {
        val notification = Manifest.permission.POST_NOTIFICATIONS
        shadowOf(rule.activity.application).denyPermissions(notification)
        val recipe = RecipeSnapshot("Zupa", 2, emptyList(), listOf("Gotuj 9 min"))
        rule.setContent { CookingModeScreen(recipe) { closes++ } }
        tap("Minutnik z kroku: 9 min")
        val request = rule.runOnIdle { requireNotNull(shadowOf(rule.activity).lastRequestedPermission) }
        assertEquals(listOf(notification), request.requestedPermissions.toList())
        rule.runOnIdle {
            rule.activity.onRequestPermissionsResult(
                request.requestCode, request.requestedPermissions,
                intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)
            )
        }
        count(0)
        assertTrue(alarms().isEmpty())
        rule.onNodeWithText("Nie uruchomiono minutnika", substring = true).assertExists()
        rule.onNodeWithText("zadzwoni", substring = true).assertDoesNotExist()
        shadowOf(rule.activity.application).grantPermissions(notification)
        tap("Minutnik z kroku: 9 min")
        count(1)
        assertEquals(1, alarms().size)
        tap("Zakończ")
        tap("Wyłącz i zakończ")
        assertTrue(alarms().isEmpty())
    }

    @Test fun actualScreenRestoresInitialAndReopenedIngredientsSeparately() {
        val recipe = RecipeSnapshot("Zupa", 2,
            listOf(com.bioos.domain.dishes.IngredientRef(null, "Masło", 20.0)),
            listOf("Obierz", "Ugotuj", "Odcedź"))
        val state = StateRestorationTester(rule)
        state.setContent { CookingModeScreen(recipe) { closes++ } }
        state.emulateSavedInstanceStateRestore()
        tap("Zacznij gotować · Krok 1")
        state.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Krok 1 z 3").assertExists()
        tap("Dalej")
        tap("Składniki (1)")
        state.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Składniki · krok 2 z 3").assertExists()
        tap("Wróć do kroku 2")
        rule.onNodeWithText("Krok 2 z 3").assertExists()
        tap("Dalej")
        rule.onNodeWithText("Krok 3 z 3").assertExists()
        assertEquals(0, closes)
    }
}
