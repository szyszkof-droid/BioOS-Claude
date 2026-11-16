package com.bioos.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.training.GoalConflicts
import com.bioos.domain.training.WeeklySplitCalculator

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

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Podział tygodnia (${profile.trainingDays} dni, cel: ${profile.goal.label})", style = MaterialTheme.typography.titleSmall)
            split.summaryLines().forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            warnings.forEach {
                Text("⚠ $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
