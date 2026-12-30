package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.ui.newui.ExerciseSwapScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Etap14SwapUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var once: String? = null
    private var persisted: String? = null
    private fun render(available: Boolean) {
        val exercise = requireNotNull(ExerciseCatalog.get("row_bb"))
        val other = requireNotNull(ExerciseCatalog.get("row_db"))
        rule.setContent { MaterialTheme {
            ExerciseSwapScreen(exercise, listOf(other), "A", available, false, null, {},
                { once = it.id }, { persisted = it.id })
        } }
    }

    @Test fun oneOffDoesNotRequestPermanentChange() {
        render(true)
        rule.onNodeWithText("Wykonaj raz poza planem").performClick()
        rule.runOnIdle { assertNull(persisted); assertEquals("row_db", once) }
    }

    @Test fun persistentDoesNotLaunchAnExtraExercise() {
        render(true)
        rule.onNodeWithText("Zastosuj zamianę").performClick()
        rule.runOnIdle { assertNull(once); assertEquals("row_db", persisted) }
    }

    @Test fun staleSelectionDisablesBothPaths() {
        render(false)
        rule.onNodeWithText("Wykonaj raz poza planem").assertIsNotEnabled()
        rule.onNodeWithText("Zastosuj zamianę").assertIsNotEnabled()
    }
}
