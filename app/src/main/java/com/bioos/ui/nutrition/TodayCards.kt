package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.data.db.BioDao
import com.bioos.data.db.DailyGoalSnapshotEntity
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.DayKeys
import com.bioos.ui.rememberLoadedState
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.CalorieDecision
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.nutrition.WeightTrend
import com.bioos.domain.profile.UserProfile
import java.util.Locale

// Karty zakładki „Dzisiaj” wydzielone z NutritionModule (transza 2, etap 2c0): ciała skopiowane bez zmian, stan (pola, komunikaty) zostaje w wywołującym.

/** „Waga dziś”: ostatni wpis, średnia 7 dni, pole wagi i „Zapisz wagę” ([onSave] = istniejąca logika zapisu przez `ProfileRepository.recordWeight`). */
@Composable
fun WeightTodayCard(weights: List<WeightEntry>, todayKey: String, weightInput: String, onWeightInput: (String) -> Unit, weightStatus: String?, onSave: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Waga dziś", style = MaterialTheme.typography.titleSmall)
            val lastWeight = weights.lastOrNull()
            val mean7 = WeightTrend.meanLastDays(weights, todayKey, 7)
            Text(
                com.bioos.ui.newui.dec("Ostatni wpis: ${lastWeight?.let { "${it.weightKg} kg (${PolishDates.formatDayKey(it.dayKey)})" } ?: "brak"} | " +
                    "średnia 7 dni: ${mean7?.let { "%.1f kg".format(Locale.US, it) } ?: "brak"} | wpisów: ${weights.size}"),
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = weightInput, onValueChange = onWeightInput,
                    label = { Text("Waga (kg)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onSave) { Text("Zapisz wagę") }
            }
            weightStatus?.let { Text(com.bioos.ui.newui.dec(it), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** „Cel kalorii — dlaczego”: wyjaśnienie decyzji `CalorieTargetService`. */
internal fun goalHistoryText(
    todayKey: String, currentKcal: Int, mode: CalorieMode, previous: DailyGoalSnapshotEntity?
): String {
    fun source(key: String) = when (key) {
        CalorieMode.FORMULA.name -> "wzór z krokami"
        CalorieMode.ADAPTIVE.name -> "adaptacja"
        else -> "źródło nieznane"
    }
    val today = "Dzisiaj $currentKcal kcal (${source(mode.name)})."
    val yesterday = DayKeys.plusDays(todayKey, -1)
    if (previous?.dayKey != yesterday) return "$today Brak zapisanego celu za $yesterday."
    val manual = if (previous.source == "USER_OVERRIDE") ", ręczna korekta" else ""
    return "$today Zapis z $yesterday to ${previous.targetKcal} kcal (${source(previous.mode)}$manual)."
}

@Composable
fun CalorieWhyCard(calorieDecision: CalorieDecision?, todayKey: String, currentKcal: Int, dao: BioDao) {
    val previous by rememberLoadedState<DailyGoalSnapshotEntity?>(null, dao, todayKey) {
        dao.goalSnapshot(DayKeys.plusDays(todayKey, -1))
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Cel kalorii — dlaczego", style = MaterialTheme.typography.titleSmall)
            val d = calorieDecision
            if (d == null) Text("Liczę cel…", style = MaterialTheme.typography.bodySmall)
            else {
                Text(goalHistoryText(todayKey, currentKcal, d.mode, previous), style = MaterialTheme.typography.bodyMedium)
                d.explanation.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** „Cel na dziś”: spożycie vs cel (kcal i makro), brakujące, mikroelementy dziś. */
@Composable
fun TargetsTodayCard(
    profile: UserProfile, stepsToday: Int, dao: BioDao, todayKey: String, todayLogs: List<NutritionLogEntity>,
    eatenKcal: Int, targetKcal: Int, remKcal: Int, eatenProt: Int, targetProt: Int, remProt: Int, eatenCarbs: Int, targetCarbs: Int, remCarbs: Int, eatenFat: Int, targetFat: Int, remFat: Int
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(com.bioos.ui.newui.dec("Cel na dziś (${profile.goal.label}, ${profile.heightCm} cm, ${profile.weightKg}${profile.targetWeightKg?.let { " -> $it" } ?: ""} kg, $stepsToday kr.):"), style = MaterialTheme.typography.titleSmall)
            Text("Kalorie: $eatenKcal / $targetKcal kcal (Brakuje: $remKcal kcal)")
            Text("Białko: $eatenProt/${targetProt}g (-${remProt}g) | Węgle: $eatenCarbs/${targetCarbs}g (-${remCarbs}g) | Tłuszcze: $eatenFat/${targetFat}g (-${remFat}g)")
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            val lowFlags = com.bioos.ui.nutrition.rememberLowMicroFlags(dao, todayKey, profile.sex, profile.ageYears, todayLogs.size)
            val microModel = remember { com.bioos.data.micro.MicroTodayModel() }
            val microRows = remember(todayLogs, lowFlags, profile.sex, profile.ageYears) {
                microModel.update(todayLogs.map(com.bioos.data.micro.LogMicroMapper::toLogged), profile.sex, profile.ageYears, lowFlags)
            }
            val highlightPrefs = (LocalContext.current.applicationContext as com.bioos.BioOsApp).microHighlight
            val highlightVersion by highlightPrefs.version.collectAsState()
            val highlighted = remember(profile.sex, highlightVersion) { com.bioos.domain.micro.HighlightedMicros.resolve(profile.sex, profile.sex?.let { highlightPrefs.get(it) }) }
            com.bioos.ui.nutrition.MicroTodayList(microRows, todayLogs.isNotEmpty(), profile.sex, highlighted)
        }
    }
}
