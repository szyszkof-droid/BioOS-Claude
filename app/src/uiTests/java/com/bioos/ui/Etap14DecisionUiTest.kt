package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.checkin.*
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.products.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.MuscleGroup
import com.bioos.ui.newui.MultiPhotoItemCard
import com.bioos.ui.newui.weeklyCheckInItems
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Etap14DecisionUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun photo(portions: Boolean, saved: Boolean) {
        val product = ProductData(id = 10L, name = "Mus", nutrients = Nutrients100(80.0, 0.0, 0.0, 20.0),
            source = ProductSource.OWN, portionBased = portions, portionLabel = if (portions) "saszetka" else null)
        val item = MultiPhotoDraftItem(id = 7, detected = DetectedPhotoItem("Mus", null, 100.0),
            editedPhrase = "Mus", gramsText = if (portions) "2" else "100", selectedProduct = product,
            included = !saved, status = MultiPhotoMatchStatus.MATCHED)
        rule.setContent {
            MaterialTheme {
                Column {
                    MultiPhotoItemCard(item, saved, true, {}, {}, {}, {}, {}, {}, {}, null)
                }
            }
        }
        if (saved) {
            rule.onNodeWithText("Dodano do dziennika", substring = true).assertExists()
            rule.onNodeWithText(if (portions) "2 porc" else "100 g", substring = true).assertExists()
            for (name in listOf("phrase", "grams", "check", "search", "rematch", "pkg_chip",
                    "portion_chip", "portion_one", "portions_minus", "portions_plus")) {
                rule.onNodeWithTag("multi_photo_${name}_7").assertDoesNotExist()
            }
        } else {
            rule.onNodeWithTag("multi_photo_grams_7").assertIsEnabled()
            rule.onNodeWithTag("multi_photo_phrase_7").assertIsEnabled()
            rule.onNodeWithTag("multi_photo_search_7").assertIsEnabled()
        }
    }

    @Test fun failedConfirmationKeepsTheRecoveryScreen() {
        var attempts = 0
        rule.setContent { MaterialTheme {
            com.bioos.ResetRecoveryScreen { attempts++; false }
        } }
        rule.onNodeWithText("Dokończ reset").performClick()
        rule.onNodeWithText("Nie udało się potwierdzić", substring = true).assertExists()
        rule.onNodeWithText("Dokończ reset").assertIsEnabled().performClick()
        rule.runOnIdle { org.junit.Assert.assertEquals(2, attempts) }
    }

    @Test fun receiptLocksWeightNameAndProduct() = photo(false, true)
    @Test fun receiptLocksPortionCount() = photo(true, true)
    @Test fun ordinaryDraftRemainsEditable() = photo(false, false)

    private fun week(status: DecisionStatus, reserved: Boolean) {
        val report = CorrectionReport(Goal.MASS, VerdictKind.CHANGES, "Korekta",
            listOf(Change.Volume(4, MuscleGroup.BICEPS, 2, false, "Serie"),
                Change.KcalOffset(2, 200, -150, "Zmiana")), emptyList(), emptyList(), emptyList(),
            emptyList(), listOf(4, 2))
        val date = DayKeys.of(System.currentTimeMillis())
        val stored = StoredReport(1, WeekKeys.of(date), date, 1, null, report,
            listOf(ChangeDecision(status), ChangeDecision(operationId = if (reserved) "1:1:1" else null)))
        rule.setContent { MaterialTheme {
            LazyColumn {
                weeklyCheckInItems(stored, Goal.MASS, emptyList(), emptyList(), emptyList(), false, {},
                    { _, _ -> error("Nie wybrano decyzji") }, {})
            }
        } }
        rule.onNodeWithText("Rozpatrzone korekty: 1 z 2").assertExists()
        rule.onNodeWithText("następny raport", substring = true, ignoreCase = true).assertExists()
        rule.onNodeWithText("Przelicz raport ponownie").assertDoesNotExist()
    }

    @Test fun secondDecisionAfterAcceptance() = week(DecisionStatus.ACCEPTED, false)
    @Test fun secondDecisionAfterRefusal() = week(DecisionStatus.REJECTED, false)
    @Test fun reservationIsNotASecondReceipt() = week(DecisionStatus.ACCEPTED, true)
}
