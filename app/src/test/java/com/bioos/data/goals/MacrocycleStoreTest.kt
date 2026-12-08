package com.bioos.data.goals

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bioos.domain.body.Site
import com.bioos.domain.profile.Goal
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MacrocycleStoreTest {
    @Test fun draftKeepsActiveTargetsUntilActivationAcrossReopening() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("cycle-test", Context.MODE_PRIVATE)
        val store = MacrocycleStore(prefs)
        val lift = LiftGoal("squat", "Przysiad", "90", "5")
        val cycle = Macrocycle.template(Goal.MASS, 80f).copy(lifts = listOf(lift), measures = mapOf(Site.WAIST to "85"))
        store.activate(cycle)
        val active = store.active.value!!
        val draft = active.copy(weeks = 14, step = 3)
        store.saveDraft(draft)
        val reopened = MacrocycleStore(prefs)
        assertEquals(12, reopened.active.value!!.weeks)
        assertEquals(3, reopened.draft.value!!.step)
        reopened.activate(reopened.draft.value!!)
        val result = MacrocycleStore(prefs)
        assertNull(result.draft.value)
        assertEquals(14, result.active.value!!.weeks)
        assertEquals(active.since, result.active.value!!.since)
        assertEquals(listOf(lift), result.active.value!!.lifts)
        assertEquals("85", result.active.value!!.measures[Site.WAIST])
    }
}
