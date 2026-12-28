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
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.LogEdit
import com.bioos.domain.nutrition.ProductLogTitle
import com.bioos.modules.nutrition.DiaryMealCopies

@Composable
internal fun MealCopyDialog(
    meal: MealType, rows: List<NutritionLogEntity>,
    close: () -> Unit, paste: (DiaryMealCopies.Plan) -> Unit
) {
    var selected by remember(rows) { mutableStateOf(rows.map { it.id }.toSet()) }
    val amounts = remember(rows) { mutableStateMapOf<Long, String>() }
    val edits = amounts.filterKeys { it in selected }.mapValues { it.value.trim().replace(',', '.').toDoubleOrNull() ?: Double.NaN }
    val plan = DiaryMealCopies.Plan(rows, selected, edits)
    val result = plan.preview()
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
                    if (include && parsed != null && parsed.amount > 0) {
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
                    result == null -> "Sprawdź ilości. Każda musi być większa od zera i najwyżej 10 000."
                    else -> "Suma wpisów · ${result.sumOf { it.calories }} kcal"
                })
            }
        },
        confirmButton = { TextButton({ paste(plan) }, enabled = result != null) { Text("Wklej na dziś") } },
        dismissButton = { TextButton(close) { Text("Anuluj") } }
    )
}
