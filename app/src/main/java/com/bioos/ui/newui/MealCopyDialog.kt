package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.LogEdit
import com.bioos.domain.nutrition.ProductLogTitle
import com.bioos.modules.nutrition.DiaryMealCopies

@Composable
internal fun MealCopyDialog(
    meal: MealType, rows: List<NutritionLogEntity>, copies: DiaryMealCopies?,
    close: () -> Unit, paste: (DiaryMealCopies.Plan) -> Unit
) {
    var selected by remember(rows) { mutableStateOf(rows.map { it.id }.toSet()) }
    val amounts = remember(rows) { mutableStateMapOf<Long, String>() }
    val parts = remember(rows) { rows.associate { it.id to IngredientsJson.decode(it.ingredientsJson).orEmpty() } }
    val edits = remember(rows) { mutableStateMapOf<Pair<Long, Int>, String>() }
    val skipped = remember(rows) { mutableStateMapOf<Pair<Long, Int>, Boolean>() }
    fun String.amount() = trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN
    val changeParts = selected.mapNotNull { id ->
        val list = parts[id].orEmpty()
        if (list.indices.none { i -> (id to i) in edits || skipped[id to i] == true }) return@mapNotNull null
        id to list.mapIndexed { i, part ->
            if (skipped[id to i] == true) null else edits[id to i]?.amount() ?: part.grams
        }
    }.toMap()
    val whole = amounts.filterKeys { it in selected && it !in changeParts }.mapValues { it.value.amount() }
    val initial = remember(rows, selected, whole) { DiaryMealCopies.Plan(rows, selected, whole) }
    var pending by remember(initial, changeParts) { mutableStateOf(changeParts.isNotEmpty()) }
    var plan by remember(initial, changeParts) { mutableStateOf(initial.takeIf { changeParts.isEmpty() }) }
    if (changeParts.isNotEmpty()) LaunchedEffect(initial, changeParts) {
        try {
            plan = copies?.prepare(initial, changeParts)
        } catch (_: android.database.SQLException) {
            plan = null
        } finally { pending = false }
    }
    val result = plan?.preview()
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Z wczoraj · ${meal.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Zaznacz wpisy na dziś. Wczorajszy posiłek pozostanie bez zmian.")
                rows.forEach { row ->
                    val id = row.id
                    val include = id in selected
                    val parsed = LogEdit.parse(row.mealDescription)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(include, { selected = if (it) selected + id else selected - id })
                        Text(ProductLogTitle.forDisplay(row).mealDescription)
                    }
                    val ingredients = parts[id].orEmpty()
                    if (include && ingredients.size > 1) {
                        ingredients.forEachIndexed { index, ref ->
                            val key = id to index
                            val keep = skipped[key] != true
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(keep, { skipped[key] = !it })
                                if (keep) {
                                    OutlinedTextField(edits[key] ?: LogEdit.fmt(ref.grams), { edits[key] = it },
                                        Modifier.weight(1f), singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text("${ref.name} (g)") })
                                    TextButton({ edits[key] = LogEdit.fmt(ref.grams / 2) }) { Text("Połowa") }
                                } else Text("Pominięto · ${ref.name}")
                            }
                        }
                        if (id in changeParts) {
                            Text("Przeliczenie z aktualnych kart produktów.", style = MaterialTheme.typography.bodySmall)
                            TextButton({
                                ingredients.indices.forEach { index ->
                                    edits.remove(id to index)
                                    skipped.remove(id to index)
                                }
                            }) { Text("Przywróć składniki") }
                        }
                    } else if (include && parsed != null && parsed.amount > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            OutlinedTextField(amounts[id] ?: LogEdit.fmt(parsed.amount), { amounts[id] = it },
                                Modifier.weight(1f), singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                label = { Text(if (parsed.unit == LogEdit.Unit.GRAMS) "Gramy" else "Porcje") })
                            TextButton({ amounts[id] = LogEdit.fmt(parsed.amount / 2) }) { Text("Połowa") }
                        }
                    }
                }
                Text(when {
                    selected.isEmpty() -> "Wybierz przynajmniej jeden wpis."
                    pending -> "Przeliczam składniki…"
                    result == null && changeParts.isNotEmpty() -> "Sprawdź ilości i dostępność produktów. Zostaw składnik lub odznacz cały wpis."
                    result == null -> "Sprawdź ilości. Każda musi być większa od zera i najwyżej 10 000."
                    else -> "Suma wpisów · ${result.sumOf { it.calories }} kcal"
                })
            }
        },
        confirmButton = { TextButton({ plan?.let(paste) }, enabled = !pending && result != null) { Text("Wklej na dziś") } },
        dismissButton = { TextButton(close) { Text("Anuluj") } }
    )
}
