package com.bioos.ui.strength

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bioos.domain.strength.PlanRowText
import com.bioos.domain.strength.PlannedExercise
import com.bioos.domain.strength.ProgressionDecision

/**
 * Widok karty „Dzisiejszy trening” (etap 3.0: wydzielony z `StrengthModule.RenderScreen` BEZ zmiany zachowania — stan i efekty zostają w ekranie, widok dostaje gotowe wartości i wywołania).
 * Stary układ; nowy układ planszy „Trening: dzisiejszy plan” powstanie w etapie 3.3.
 */
@Composable
fun PlanDayCardView(
    dayName: String, workout: List<PlannedExercise>, doneByKey: Map<String, Int>, currentKey: String, feelWeak: Boolean,
    shownWeight: (Float) -> Float,
    onFeelWeak: (Boolean) -> Unit, onSelect: (PlannedExercise) -> Unit, onInfo: (PlannedExercise) -> Unit, onSwap: (PlannedExercise) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Dzisiejszy trening: $dayName", style = MaterialTheme.typography.titleSmall)
            if (workout.isNotEmpty()) {
                Text("${workout.size} ćwiczeń, ${workout.sumOf { it.sets }} serii roboczych", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = feelWeak, onCheckedChange = onFeelWeak)
                Spacer(Modifier.width(8.dp))
                Text("Czuję się słabiej: −10% ciężarów na dziś")
            }
            if (workout.isEmpty()) Text("Ładuję trening…", style = MaterialTheme.typography.bodySmall)

            workout.forEach { item ->
                val done = doneByKey[item.ref.key] ?: 0
                val completed = done >= item.sets
                val isActive = currentKey == item.ref.key
                val d = item.decision
                Row(
                    modifier = Modifier.fillMaxWidth().background(if (isActive) Color(0x334ADE80) else Color.Transparent)
                        .clickable { onSelect(item) }.padding(vertical = 4.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            PlanRowText.title(item),
                            color = if (completed) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val w = d.displayedLoad(feelWeak, item.equipment)
                        val label = when {
                            w == null -> d.selectionMessage(feelWeak)
                            item.equipment == null -> PlanRowText.detail(done, item, shownWeight(d.weightKg), feelWeak)
                            else -> PlanRowText.detail(done, item, w, false) + " · ${item.equipment.key} · ${item.equipment.unit.label}"
                        }
                        Text(label, style = MaterialTheme.typography.bodySmall)
                        Text("Dlaczego: ${d.displayedReason(feelWeak)}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                    Row {
                        IconButton(onClick = { onInfo(item) }) { Icon(Icons.Default.Info, contentDescription = "Technika (Atlas)") }
                        if (completed) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF4ADE80))
                        } else {
                            IconButton(onClick = { onSwap(item) }) { Icon(Icons.Default.SwapHoriz, contentDescription = "Podmień ćwiczenie") }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Odświeża podpowiedź po zmianie ćwiczenia, planu lub historii treningów.
 * Ekran decyduje, czy pola edytowane w bieżącej sesji mają zachować ręczną wartość.
 */
@Composable
fun RecommendationSync(
    exerciseKey: String, exerciseName: String, workout: List<PlannedExercise>, feelWeak: Boolean, sessionChecked: Boolean,
    recommendationFor: suspend () -> ProgressionDecision,
    shownWeight: (Float) -> Float,
    historyRevision: Int = 0,
    scopeKey: com.bioos.domain.strength.TrainingContext? = null,
    onRecommended: (decision: ProgressionDecision?, weight: String?, reps: String?) -> Unit
) {
    LaunchedEffect(exerciseKey, workout, feelWeak, sessionChecked, historyRevision, scopeKey) {
        if (!sessionChecked || exerciseName.isBlank()) { onRecommended(null, null, null); return@LaunchedEffect }
        val d = workout.firstOrNull { it.ref.key == exerciseKey }?.decision ?: recommendationFor()
        if (d.stopped || scopeKey?.readiness == com.bioos.domain.strength.ReturnState.STOP)
            onRecommended(d, null, null)
        else onRecommended(d, com.bioos.domain.strength.StrengthFormat.kg(shownWeight(d.weightKg)), d.targetReps.toString())
    }
}
