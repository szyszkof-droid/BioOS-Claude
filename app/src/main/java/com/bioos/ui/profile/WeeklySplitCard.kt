package com.bioos.ui.profile

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.training.GoalConflicts
import com.bioos.domain.training.WeeklySplitCalculator
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens

/**
 * Podział tygodnia policzony z priorytetów profilu (WeeklySplitCalculator) + ostrzeżenia o sprzecznych ustawieniach.
 * Pełne generowanie planu (ćwiczenia, serie) dojdzie w kroku 5 — tu tylko ile dni siły, strefy 2 i interwałów.
 */
@Composable
fun WeeklySplitCard(profile: UserProfile, modifier: Modifier = Modifier) {
    val split = remember(profile.trainingDays, profile.priorities) {
        WeeklySplitCalculator.compute(profile.trainingDays, profile.priorities)
    } ?: return
    val warnings = remember(profile.goal, profile.trainingDays, profile.priorities) {
        GoalConflicts.warnings(profile.goal, profile.trainingDays, profile.priorities)
    }

    BioCard(modifier = modifier.fillMaxWidth()) {
        BioSectionLabel("Podział tygodnia")
        Text("${profile.trainingDays} dni · cel: ${profile.goal.label}", style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
        split.summaryLines().forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = BioTokens.Text) }
        warnings.forEach {
            Text("⚠ $it", color = BioTokens.Warn, style = MaterialTheme.typography.bodySmall)
        }
    }
}
