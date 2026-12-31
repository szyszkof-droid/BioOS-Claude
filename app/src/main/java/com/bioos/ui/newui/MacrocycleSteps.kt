package com.bioos.ui.newui

import com.bioos.ui.rememberLoadedState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.goals.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.AtlasList
import com.bioos.domain.strength.E1rm
import com.bioos.domain.strength.ExerciseRef
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
internal fun GoalToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}

@Composable
internal fun GoalField(label: String, value: String, update: (String) -> Unit, hint: String? = null,
                       invalid: Boolean = false, increment: Double? = null) {
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        trailingIcon = increment?.let { step -> {
            Row {
                for ((sign, symbol) in listOf(-1 to "−", 1 to "+")) {
                    IconButton({ update(goalDecimal(((value.goalNumber() ?: 0.0) + step * sign).coerceAtLeast(0.0))) }) {
                        Text(symbol, modifier = Modifier.semantics {
                            contentDescription = (if (sign < 0) "Zmniejsz" else "Zwiększ") + " · " + label
                        })
                    }
                }
            }
        } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = invalid,
        supportingText = hint?.let { { Text(it) } })
}

@Composable
internal fun GoalTemplate(kind: Goal, selected: Boolean, choose: () -> Unit) {
    val note = when (kind) {
        Goal.MASS -> "Stopniowy wzrost wagi i kontrola obwodu talii"
        Goal.CUT -> "Spadek wagi i obserwacja wyników siłowych"
        Goal.MAINTAIN -> "Stabilna waga i progresja w wybranych ćwiczeniach"
    }
    BioCard(container = if (selected) BioTokens.AccentContainer else BioTokens.Surface) {
        TextButton(choose, contentPadding = PaddingValues(0.dp)) {
            Text(kind.cycleTitle, style = MaterialTheme.typography.titleMedium, color = if (selected) BioTokens.Accent else BioTokens.Text)
        }
        Text(note, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    }
}

@Composable
internal fun WeightGoalStep(c: Macrocycle, update: (Macrocycle) -> Unit) {
    Goal.entries.forEach { kind -> GoalTemplate(kind, kind == c.kind) {
        if (kind != c.kind) {
            val proposed = Macrocycle.template(kind, (c.start.goalNumber() ?: 0.0).toFloat())
            update(c.copy(kind = kind, target = proposed.target))
        }
    } }
    BioCard {
        BioSectionLabel("Parametry wagowe")
        GoalField("Waga początkowa (kg)", c.start, { update(c.copy(start = it, target = if (c.kind == Goal.MAINTAIN) it else c.target)) })
        if (c.kind != Goal.MAINTAIN) GoalField("Waga docelowa (kg)", c.target, { update(c.copy(target = it)) }, increment = 0.5)
        else Text("Waga docelowa · ${c.target} kg")
        if (!c.validWeight) Text("! Sprawdź wagi (40–250 kg) i wybrany kierunek.", color = BioTokens.Warn)
        BioSectionLabel("Czas trwania makrocyklu")
        Text("${c.weeks} tygodni", style = MaterialTheme.typography.headlineSmall)
        Slider(c.weeks.toFloat(), { update(c.copy(weeks = it.roundToInt())) }, valueRange = 8f..16f, steps = 7)
        val start = LocalDate.parse(c.since.ifEmpty { LocalDate.now().toString() })
        Text("Planowany koniec · ${start.plusWeeks(c.weeks.toLong()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}")
        if (c.validWeight) Text(
            "Średnie tempo · ${goalDecimal(c.pace)} kg/tydz.",
            color = if (c.paceWarning != null) BioTokens.Warn else BioTokens.Accent
        )
        c.paceWarning?.let { warning ->
            BioCard(tone = BioTone.WARN) {
                BioSectionLabel("Uwaga: bardzo szybkie tempo", tone = BioTone.WARN)
                Text("! $warning", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
            }
        }
    }
}

@Composable
private fun latestSet(app: BioOsApp, lift: LiftGoal): StrengthSetEntity? {
    return rememberLoadedState<StrengthSetEntity?>(null, app, lift.key) {
        val dao = app.database.bioDao()
        val legacy = dao.getRecentSetsForCustomName(lift.historyName, 1).firstOrNull()
        val byId = if (lift.key.startsWith("custom:")) null else dao.getRecentSetsForExerciseId(lift.key, 1).firstOrNull()
        listOfNotNull(byId, legacy).maxByOrNull { it.timestampMs }
    }.value
}

@Composable
internal fun LiftGoalCard(app: BioOsApp, lift: LiftGoal, update: ((LiftGoal) -> Unit)? = null, remove: (() -> Unit)? = null) {
    val defs by app.configRepository.customExerciseLibrary.definitions.collectAsState()
    val name = defs.find { it.ref.key == lift.key }?.name ?: lift.historyName
    val last = latestSet(app, lift)
    BioCard {
        Text(name, style = MaterialTheme.typography.titleMedium)
        val current = last?.let { "${goalDecimal(it.weightKg)} kg × ${it.reps}" } ?: "—"
        Text("Ostatnia seria · $current", color = BioTokens.TextSecondary)
        if (update == null) {
            val title = if (lift.max) "Maks 1RM" else "Seria robocza"
            Text("$title · ${lift.kg} kg" + if (lift.max) "" else " × ${lift.reps}")
            if (last != null) {
                val kg = if (lift.max) E1rm.epley(last.weightKg, last.reps) else last.weightKg
                val target = lift.kg.goalNumber() ?: return@BioCard
                if (target > 0.0) {
                    val fraction = (kg / target).toFloat().coerceIn(0f, 1f)
                    Text((if (lift.max) "Szacowany 1RM" else "Ciężar względem celu") + " · ${(fraction * 100).roundToInt()}%")
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = BioTokens.Accent)
                }
            }
        } else {
            GoalToggle("Cel jako maks na 1 powt. (1RM)", lift.max) { update(lift.copy(max = it)) }
            val invalidKg = lift.kg.isNotBlank() && lift.kg.goalNumber()?.let { it > 0.0 && it <= LiftGoal.MAX_WEIGHT_KG } != true
            val invalidReps = !lift.max && lift.reps.isNotBlank() && lift.reps.toIntOrNull() !in 1..200
            GoalField(
                if (lift.max) "Docelowy maks 1RM (kg)" else "Docelowy ciężar roboczy (kg)",
                lift.kg,
                { update(lift.copy(kg = it)) },
                increment = 2.5,
                invalid = invalidKg
            )
            if (!lift.max) GoalField("Docelowa liczba powtórzeń", lift.reps, { update(lift.copy(reps = it)) }, invalid = invalidReps)
            if (lift.valid) {
                val summary = if (lift.max) "Cel: ${lift.kg} kg (maks 1RM)" else "Cel: ${lift.kg} kg × ${lift.reps} powt. (seria robocza)"
                Text(summary, style = MaterialTheme.typography.bodySmall, color = BioTokens.Accent)
            } else {
                Text("! Podaj ciężar od 0,5 do 500 kg i od 1 do 200 powtórzeń.", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
            }
            if (remove != null) TextButton(remove) { Text("Usuń z celu") }
        }
    }
}

@Composable
internal fun StrengthGoalStep(app: BioOsApp, c: Macrocycle, update: (Macrocycle) -> Unit) {
    var picker by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val defs by app.configRepository.customExerciseLibrary.definitions.collectAsState()
    BioSectionLabel("Zadeklarowane ćwiczenia · ${c.lifts.size}/6")
    if (c.lifts.isEmpty()) Text("Wybierz od 1 do 6 ćwiczeń z Atlasu i określ wynik na koniec makrocyklu.")
    c.lifts.forEach { lift -> key(lift.key) {
        LiftGoalCard(app, lift, { edit -> update(c.copy(lifts = c.lifts.map { if (it.key == edit.key) edit else it })) },
            { update(c.copy(lifts = c.lifts.filterNot { it.key == lift.key })) })
    } }
    if (c.lifts.size < 6) BioButton("Dodaj ćwiczenie z Atlasu", { query = ""; picker = true },
        Modifier.fillMaxWidth(), BioButtonKind.OUTLINED)
    if (picker) {
        val choices = remember(query, defs, c.lifts) {
            val own = defs.filter { AtlasList.fold(it.name + " " + it.englishName).contains(AtlasList.fold(query.trim())) }
                .map { it.ref to it.name }
            val catalog = AtlasList.catalog(null, query).map { ExerciseRef.of(it) to it.namePl }
            (own + catalog).filterNot { (ref, _) -> c.lifts.any { it.key == ref.key } }
        }
        AlertDialog(onDismissRequest = { picker = false }, containerColor = BioTokens.Surface,
            title = { Text("Wybierz ćwiczenie") }, text = {
                Column {
                    OutlinedTextField(query, { query = it }, label = { Text("Szukaj w Atlasie") }, singleLine = true)
                    if (choices.isEmpty()) Text("Brak pasujących ćwiczeń", Modifier.padding(vertical = 8.dp))
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(choices, key = { it.first.key }) { (ref, name) ->
                            TextButton({
                                update(c.copy(lifts = c.lifts + LiftGoal(ref.key, ref.name)))
                                picker = false
                            }, Modifier.fillMaxWidth()) { Text(name) }
                        }
                    }
                }
            }, confirmButton = { TextButton({ picker = false }) { Text("Zamknij") } })
    }
}
