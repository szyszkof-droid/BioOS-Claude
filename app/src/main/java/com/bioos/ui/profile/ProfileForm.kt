package com.bioos.ui.profile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.domain.profile.Diet
import com.bioos.domain.profile.Equipment
import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.ProfileField
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.SmallStepsChoice
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.training.GoalConflicts
import com.bioos.domain.training.WeeklySplitCalculator
import com.bioos.domain.profile.ValidationError

/**
 * Wspólny formularz profilu (onboarding + edycja w ustawieniach). Brak ukrytych wartości domyślnych:
 * wszystkie wybory zaczynają jako puste, a podpowiedzi (np. tempo) są widoczne i edytowalne.
 */
@Composable
fun ProfileForm(
    draft: ProfileDraft,
    errors: List<ValidationError>,
    onChange: (ProfileDraft) -> Unit
) {
    fun err(field: ProfileField) = errors.firstOrNull { it.field == field }?.message

    @Composable
    fun FieldError(field: ProfileField) {
        err(field)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }

    @Composable
    fun NumberField(
        value: String, label: String, field: ProfileField, decimal: Boolean, modifier: Modifier = Modifier,
        onValue: (String) -> Unit
    ) {
        OutlinedTextField(
            value = value, onValueChange = onValue, label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
            isError = err(field) != null, singleLine = true, modifier = modifier
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Podstawowe dane", style = MaterialTheme.typography.titleMedium)
        Text("Płeć", style = MaterialTheme.typography.labelLarge)
        ChipRow(Sex.entries, draft.sex, { it.label }) { onChange(draft.copy(sex = it)) }
        FieldError(ProfileField.SEX)
        Text(
            "Płeć wpływa na wzór podstawowej przemiany materii (Mifflin-St Jeor) i na tętno maksymalne (kobiety: wzór Gulati). " +
                "„Nie podaję” = średnia wzorów, wynik jest wtedy przybliżony.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(draft.age, "Wiek", ProfileField.AGE, false, Modifier.weight(1f)) { onChange(draft.copy(age = it)) }
            NumberField(draft.height, "Wzrost (cm)", ProfileField.HEIGHT, false, Modifier.weight(1f)) { onChange(draft.copy(height = it)) }
        }
        FieldError(ProfileField.AGE); FieldError(ProfileField.HEIGHT)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(draft.weight, "Waga (kg)", ProfileField.WEIGHT, true, Modifier.weight(1f)) { onChange(draft.copy(weight = it)) }
            NumberField(draft.targetWeight, "Waga docelowa (opcjonalnie)", ProfileField.TARGET_WEIGHT, true, Modifier.weight(1f)) { onChange(draft.copy(targetWeight = it)) }
        }
        FieldError(ProfileField.WEIGHT); FieldError(ProfileField.TARGET_WEIGHT)

        Text("Cel żywieniowy (jeden)", style = MaterialTheme.typography.titleMedium)
        ChipRow(Goal.entries, draft.goal, { it.label }) { picked -> onChange(draft.withGoal(picked)) }
        FieldError(ProfileField.GOAL)
        Text(
            "Decyduje o kaloriach i makro. Zmiana celu przelicza tempo i czyści wagę docelową, jeśli do niego nie pasuje " +
                "(masa: wyższa niż obecna, redukcja: niższa).",
            style = MaterialTheme.typography.bodySmall
        )
        if (draft.goal != null && draft.goal != Goal.MAINTAIN) {
            NumberField(draft.pace, "Tempo zmiany masy (kg/tydz.)", ProfileField.PACE, true, Modifier.fillMaxWidth()) { onChange(draft.copy(pace = it)) }
            Text(
                "Podpowiedź startowa — możesz zmienić. Masa: ${ProfileValidation.MASS_PACE_MIN}–${ProfileValidation.MASS_PACE_MAX}, " +
                    "redukcja: ${ProfileValidation.CUT_PACE_MIN}–${ProfileValidation.CUT_PACE_MAX} kg/tydz.",
                style = MaterialTheme.typography.bodySmall
            )
            FieldError(ProfileField.PACE)
        }

        Text("Trening", style = MaterialTheme.typography.titleMedium)
        Text("Doświadczenie", style = MaterialTheme.typography.labelLarge)
        ChipRow(Experience.entries, draft.experience, { it.label }) { onChange(draft.copy(experience = it)) }
        FieldError(ProfileField.EXPERIENCE)
        Text("Dni treningowe w tygodniu", style = MaterialTheme.typography.labelLarge)
        ChipRow(ProfileValidation.TRAINING_DAYS_RANGE.toList(), draft.trainingDays, { "$it" }) { onChange(draft.copy(trainingDays = it)) }
        FieldError(ProfileField.TRAINING_DAYS)

        Text("Priorytety treningu (wiele naraz)", style = MaterialTheme.typography.titleMedium)
        Text("0 = nie trenuję tego, 3 = najwyższy priorytet. Z nich liczymy podział tygodnia.", style = MaterialTheme.typography.bodySmall)
        val levels = TrainingPriorities.RANGE.toList()
        Text(TrainingPriorities.STRENGTH_LABEL, style = MaterialTheme.typography.labelLarge)
        ChipRow(levels, draft.priorityStrength, { "$it" }) { onChange(draft.copy(priorityStrength = it)) }
        Text(TrainingPriorities.ZONE2_LABEL, style = MaterialTheme.typography.labelLarge)
        ChipRow(levels, draft.priorityZone2, { "$it" }) { onChange(draft.copy(priorityZone2 = it)) }
        Text(TrainingPriorities.INTERVALS_LABEL, style = MaterialTheme.typography.labelLarge)
        ChipRow(levels, draft.priorityIntervals, { "$it" }) { onChange(draft.copy(priorityIntervals = it)) }
        FieldError(ProfileField.PRIORITIES)

        val goalPicked = draft.goal
        val days = draft.trainingDays
        val ps = draft.priorityStrength
        val pz = draft.priorityZone2
        val pi = draft.priorityIntervals
        if (goalPicked != null && days != null && ps != null && pz != null && pi != null) {
            val priorities = TrainingPriorities(ps, pz, pi)
            val split = WeeklySplitCalculator.compute(days, priorities)
            if (split != null) {
                Text("Podział tygodnia: " + split.summaryLines().joinToString(" • "), style = MaterialTheme.typography.bodySmall)
            }
            GoalConflicts.warnings(goalPicked, days, priorities).forEach { w ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                    Text("⚠ $w", modifier = Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Text("Skoki ciężaru (ćwiczenia z hantlami i izolowane)", style = MaterialTheme.typography.labelLarge)
        ChipRow(SmallStepsChoice.entries, draft.smallSteps, { it.label }) { onChange(draft.copy(smallSteps = it)) }
        Text(
            "Automatycznie: małe skoki (1,25 kg zamiast 2,5 kg) mają kobiety i osoby zaawansowane; pozostali — standardowe. Możesz to zmienić.",
            style = MaterialTheme.typography.bodySmall
        )

        Text("Sprzęt", style = MaterialTheme.typography.labelLarge)
        ChipRow(Equipment.entries, draft.equipment, { it.label }) { onChange(draft.copy(equipment = it)) }
        FieldError(ProfileField.EQUIPMENT)
        OutlinedTextField(
            value = draft.injuries, onValueChange = { onChange(draft.copy(injuries = it)) },
            label = { Text("Kontuzje / ograniczenia (opcjonalnie)") }, isError = err(ProfileField.INJURIES) != null,
            modifier = Modifier.fillMaxWidth()
        )
        FieldError(ProfileField.INJURIES)
        NumberField(draft.hrMax, "HRmax (BPM, opcjonalnie — puste = wzór z wieku)", ProfileField.HR_MAX, false, Modifier.fillMaxWidth()) { onChange(draft.copy(hrMax = it)) }
        FieldError(ProfileField.HR_MAX)

        Text("Żywienie", style = MaterialTheme.typography.titleMedium)
        Text("Dieta", style = MaterialTheme.typography.labelLarge)
        ChipRow(Diet.entries, draft.diet, { it.label }) { onChange(draft.copy(diet = it)) }
        FieldError(ProfileField.DIET)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = draft.lactoseFree, onCheckedChange = { onChange(draft.copy(lactoseFree = it)) })
            Text("Bez laktozy")
        }
        NumberField(draft.maxCookMinutes, "Maks. czas gotowania (min)", ProfileField.COOK_MINUTES, false, Modifier.fillMaxWidth()) { onChange(draft.copy(maxCookMinutes = it)) }
        FieldError(ProfileField.COOK_MINUTES)

        Text("Wykluczenia (twarde filtry — wpisz po przecinku)", style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(
            value = draft.allergies, onValueChange = { onChange(draft.copy(allergies = it)) },
            label = { Text("Alergie") }, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = draft.wontEat, onValueChange = { onChange(draft.copy(wontEat = it)) },
            label = { Text("Nie jem") }, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = draft.dislikes, onValueChange = { onChange(draft.copy(dislikes = it)) },
            label = { Text("Nie lubię") }, modifier = Modifier.fillMaxWidth()
        )
        FieldError(ProfileField.EXCLUSIONS)

        SafetyAck(draft.safetyAck, err(ProfileField.SAFETY_ACK)) { onChange(draft.copy(safetyAck = it)) }
    }
}

/** Zastrzeżenie bezpieczeństwa z checkboxem „Rozumiem” (onboarding, edycja profilu i ekran „uzupełnij profil”). */
@Composable
fun SafetyAck(checked: Boolean, error: String?, onChecked: (Boolean) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Bezpieczeństwo", style = MaterialTheme.typography.titleSmall)
            Text(PREGNANCY_NOTICE, style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = onChecked)
                Text("Rozumiem")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { o ->
            FilterChip(selected = selected == o, onClick = { onPick(o) }, label = { Text(label(o)) })
        }
    }
}

/** Lista błędów walidacji przy przycisku zapisu — pola z błędem mogą być poza ekranem. */
@Composable
fun ErrorSummary(errors: List<ValidationError>) {
    if (errors.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Nie zapisano — popraw:", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
        errors.forEach { Text("• ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
