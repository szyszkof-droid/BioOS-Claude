package com.bioos.ui.nutrition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DietaSums
import com.bioos.domain.nutrition.HistoryView

// Zakładka „Historia” wydzielona z NutritionModule (transza 2, etap 2c0): ciała skopiowane bez zmian; historia jest tylko do odczytu (decyzja 113).

/** Podsumowanie ostatnich 7 dni (średnie kcal i makro vs cel; dni niepełne wyłączone — [HistoryView]). */
@Composable
fun WeeklySummaryCard(last7Days: List<Pair<String, List<NutritionLogEntity>>>, targetKcal: Int, targetProt: Int, targetCarbs: Int, targetFat: Int,
                      omitted: Set<String> = emptySet()) {
    com.bioos.ui.newui.BioCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val eligible = last7Days.filterNot { it.first in omitted }
            val weekly = HistoryView.weekly(eligible.map { (k, logs) -> HistoryView.DayTotals(k, logs.sumOf { it.calories }, logs.sumOf { it.proteinG }, logs.sumOf { it.carbsG }, logs.sumOf { it.fatG }, logs.size) })
            val kcalDiff = weekly.avgKcal - targetKcal
            val complete = eligible.filter { (_, entries) -> HistoryView.isComplete(entries.sumOf { it.calories }) }
            val included = complete.flatMap { it.second }
            val goals = com.bioos.domain.history.DayTargets(targetKcal, targetProt, targetFat, targetCarbs)
            val hits = complete.count { (_, entries) ->
                val totals = com.bioos.domain.history.DayNutrition(entries.sumOf { it.calories }, entries.sumOf { it.proteinG },
                    entries.sumOf { it.fatG }, entries.sumOf { it.carbsG }, entries.size, entries.any { !it.estimateConfirmed })
                com.bioos.domain.history.GoalEvaluator.evaluateNutrition(goals, totals).any { value ->
                    value.type == com.bioos.domain.history.GoalType.KCAL && value.status in setOf(
                        com.bioos.domain.history.GoalStatus.MET, com.bioos.domain.history.GoalStatus.MET_WITH_NOTE)
                }
            }
            val estimated = included.count { it.estimateSource == com.bioos.domain.nutrition.EstimateSource.AI ||
                it.estimateSource == com.bioos.domain.nutrition.EstimateSource.OFFLINE }
            val pending = included.count { com.bioos.domain.nutrition.Estimates.needsConfirmation(it.estimateSource, it.estimateConfirmed) }

            Text(weekly.title, style = MaterialTheme.typography.titleSmall, color = com.bioos.ui.newui.BioTokens.Text)
            Text("Do wczoraj · pełne dni ${complete.size}/7 · bez wpisów ${(7 - last7Days.size).coerceAtLeast(0)}")
            if (complete.isNotEmpty()) Text("W granicach obecnego celu kcal (±15%) · $hits z ${complete.size} pełnych dni")
            if (last7Days.size > eligible.size) Text("Dni pominięte ręcznie · ${last7Days.size - eligible.size}")
            if (weekly.enough) {
                Text("Śr. kalorie: ${weekly.avgKcal} / $targetKcal kcal (bilans: ${DietaSums.diffLabel(kcalDiff)} kcal/dzień)", color = if (kcalDiff in -250..250) com.bioos.ui.newui.BioTokens.Accent else com.bioos.ui.newui.BioTokens.Warn)
                Text("Śr. makro: białko ${weekly.avgProteinG}/${targetProt} g | węglowodany ${weekly.avgCarbsG}/${targetCarbs} g | tłuszcze ${weekly.avgFatG}/${targetFat} g", color = com.bioos.ui.newui.BioTokens.Text)
            }
            if (estimated > 0) Text("Pełne dni zawierają szacunki AI lub offline ($estimated).", style = MaterialTheme.typography.bodySmall)
            if (pending > 0) Text("Wpisy do potwierdzenia w pełnych dniach · $pending", style = MaterialTheme.typography.bodySmall)
            weekly.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.TextSecondary) }
            Text("Mikro: patrz „Mikroelementy dziś” (normy ze źródła, z oznaczeniem braków danych).", style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.TextSecondary)
        }
    }
}

/** Karta dnia w historii: bilans, makro i (po rozwinięciu) lista wpisów. Tylko podgląd — bez edycji. */
@Composable
fun DayHistoryCard(dayStr: String, dayMeals: List<NutritionLogEntity>, isExp: Boolean, onToggle: () -> Unit, targetKcal: Int) {
    val dKcal = dayMeals.sumOf { it.calories }
    val dProt = dayMeals.sumOf { it.proteinG }
    val dCarbs = dayMeals.sumOf { it.carbsG }
    val dFat = dayMeals.sumOf { it.fatG }
    val diff = dKcal - targetKcal
    val dayTotals = HistoryView.DayTotals(dayStr, dKcal, dProt, dCarbs, dFat, dayMeals.size)

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle),
        colors = CardDefaults.cardColors(containerColor = if (isExp) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(HistoryView.dayLabel(PolishDates.formatDayKey(dayStr), dayTotals), style = MaterialTheme.typography.titleSmall)
                Text("$dKcal / $targetKcal kcal (${DietaSums.diffLabel(diff)})", color = if (!HistoryView.colorizeDeficit(dayTotals)) MaterialTheme.colorScheme.onSurfaceVariant else if (diff in -300..300) Color(0xFF4ADE80) else Color(0xFFFACC15), style = MaterialTheme.typography.bodySmall)
            }
            Text("B:${dProt}g | W:${dCarbs}g | T:${dFat}g", style = MaterialTheme.typography.bodySmall)
            if (isExp) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                dayMeals.forEach { m ->
                    Text("• ${m.mealDescription}: ${m.calories} kcal (B:${m.proteinG}g W:${m.carbsG}g T:${m.fatG}g)", style = MaterialTheme.typography.bodySmall)
                    com.bioos.domain.nutrition.Estimates.label(m.estimateSource, m.estimateConfirmed)?.let { label ->
                        Text(label.text, style = MaterialTheme.typography.labelSmall,
                            color = if (label.pending) com.bioos.ui.newui.BioTokens.Warn else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
