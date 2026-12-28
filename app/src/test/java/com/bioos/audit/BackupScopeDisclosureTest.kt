package com.bioos.audit

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.ui.KitchenTestMasterKey
import com.bioos.ui.KitchenTestPreferences
import com.bioos.ui.NoWeeklyImport
import com.bioos.ui.newui.AutomaticBackupCard
import com.bioos.ui.newui.DatabaseBackupCard
import com.bioos.ui.newui.DatabaseBackupModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w480dp-h2000dp-port-mdpi",
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class, NoWeeklyImport::class],
    instrumentedPackages = ["androidx.security.crypto", "com.bioos.data.products"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupScopeDisclosureTest {
    private val ui = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }).around(ui)

    private fun scope(auto: Boolean = false): String {
        val app = ui.activity.application as BioOsApp
        val model = DatabaseBackupModel(app)
        ui.setContent { MaterialTheme {
            if (auto) AutomaticBackupCard() else DatabaseBackupCard(model)
        } }
        ui.onNodeWithText(if (auto) "Wybierz folder kopii" else "Zapisz kopię SQLite").assertIsDisplayed()
        assertFalse(model.status.value.busy)
        assertNull(model.status.value.last)
        return ui.onAllNodes(hasAnyText(), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text] }
            .joinToString(" ") { it.text }.lowercase()
    }

    private fun hasAnyText() = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Text)

    @Test fun databaseAndCycleAreDescribed() {
        val t = scope()
        assertTrue(t, t.contains("dziennik") && t.contains("trening") && t.contains("cykl"))
    }

    @Test fun bodyPhotosOmittedBeforeChoosingFile() {
        val t = scope()
        assertTrue(t, t.contains("zdję") && t.contains("sylwet") && Regex("osobn|poza|pomij|bez |nie obejm|nie zawier").containsMatchIn(t))
    }

    @Test fun libraryAndExercisePhotosDisclosed() {
        val t = scope()
        assertTrue(t, t.contains("zdję") && t.contains("ćwiczeń") && t.contains("ustawieni"))
        assertTrue(t, Regex("własne ćwicz|[ćc]wiczenia własne|ćwiczeń własnych|własnych ćwiczeń|bibliotek").containsMatchIn(t))
    }

    @Test fun localScheduleAndConsentAreDescribed() {
        val t = scope()
        assertTrue(t, Regex("harmonogram|przypomni").containsMatchIn(t))
        assertTrue(t, Regex("zg[oó]d|uprawnie").containsMatchIn(t))
    }

    @Test fun automaticCopiesAlsoClarifyImageScope() {
        val t = scope(auto = true)
        assertTrue(t, t.contains("zdję") && t.contains("sylwet") && t.contains("ćwiczeń"))
    }

    @Test fun automaticCopyStartsDisabledWithoutTarget() {
        scope(auto = true)
        ui.onNodeWithText("Włącz kopie automatyczne").assertIsNotEnabled()
    }
}
