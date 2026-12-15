package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.modules.nutrition.DiaryUndo
import com.bioos.ui.newui.DiaryLabelWarning
import com.bioos.ui.newui.rememberDiaryProductSource
import kotlinx.coroutines.launch

/**
 * Karta wpisu z dzisiejszego dziennika (potwierdzenie/poprawa szacunku, „Składniki”, edycja nazwy i ilości, usunięcie z cofnięciem). Wydzielona z NutritionModule (2c0) bez zmiany zachowania:
 * stan edycji i komunikatów zostaje w wywołującym i jest ustawiany przez przekazane funkcje.
 */
@Composable
fun TodayLogCard(
    item: NutritionLogEntity, isEditingLog: Boolean, editingLogText: String, editingLogAmount: String,
    onEditingLogText: (String) -> Unit, onEditingLogAmount: (String) -> Unit, setEditingLogId: (Long?) -> Unit,
    setStatus: (String) -> Unit, setEditIngredientsLog: (NutritionLogEntity?) -> Unit, setDeletedLog: (NutritionLogEntity?) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope, dao: BioDao, compact: Boolean = false,
    loadProductSource: suspend (Long) -> String? = { null }, onRequestDelete: ((NutritionLogEntity) -> Unit)? = null,
    onEnergyChange: ((NutritionLogEntity) -> Unit)? = null,
    onSwapIngredientsFromDb: ((NutritionLogEntity) -> Unit)? = null
) {
    val toggleEdit = {
        if (isEditingLog) setEditingLogId(null)
        else if (compact && item.ingredientsJson != null) {
            setEditIngredientsLog(item)
        } else {
            val parsed = com.bioos.domain.nutrition.LogEdit.parse(item.mealDescription)
            setEditingLogId(item.id)
            onEditingLogText(parsed?.name ?: item.mealDescription)
            onEditingLogAmount(parsed?.let { com.bioos.domain.nutrition.LogEdit.fmt(it.amount).replace(',', '.') } ?: "")
        }
    }
    if (compact && !isEditingLog) {
        com.bioos.ui.newui.DiaryEntryRow(item, loadProductSource, toggleEdit, onEnergyChange)
        return
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.mealDescription, style = MaterialTheme.typography.bodyMedium)
                    Text(com.bioos.ui.newui.dec("${item.calories} kcal | B:${item.proteinG}g W:${item.carbsG}g T:${item.fatG}g | ${com.bioos.ui.nutrition.entryMicroLine(item)}"), style = MaterialTheme.typography.bodySmall)
                    if (compact) {
                        val source = rememberDiaryProductSource(item, loadProductSource)
                        DiaryLabelWarning(item, source, onEnergyChange)
                    }
                    EstimateStatus(
                        source = item.estimateSource, confirmed = item.estimateConfirmed,
                        kcal = item.calories, proteinG = item.proteinG, fatG = item.fatG, carbsG = item.carbsG,
                        onConfirm = { scope.launch { dao.updateNutritionLog(item.copy(estimateConfirmed = true)); setStatus("Potwierdzono: ${item.mealDescription}") } },
                        onCorrect = { c ->
                            scope.launch {
                                dao.updateNutritionLog(
                                    item.copy(
                                        calories = c.kcal, proteinG = c.proteinG, fatG = c.fatG, carbsG = c.carbsG,
                                        estimateSource = EstimateSource.USER, estimateConfirmed = true, needsAiSync = false,
                                        ingredientsJson = null   // liczby wpisane ręcznie nie wynikają już ze składników
                                    )
                                )
                                setStatus("Poprawiono: ${item.mealDescription} (${c.kcal} kcal)" + (c.warning?.let { " — uwaga: $it" } ?: ""))
                            }
                        }
                    )
                }
                if (item.ingredientsJson != null) TextButton(onClick = { setEditIngredientsLog(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Składniki") }
                IconButton(onClick = toggleEdit) { Icon(Icons.Default.Edit, contentDescription = "Edytuj") }
                IconButton(onClick = {
                    if (onRequestDelete != null) onRequestDelete(item)
                    else scope.launch { setDeletedLog(DiaryUndo.delete(dao, item.id)) }
                }, modifier = Modifier.heightIn(min = 48.dp)) { Icon(Icons.Default.Delete, contentDescription = "Usuń wpis") }
            }

            if (isEditingLog) {
                // Edycja BEZ AI (AI nie zna produktu i potrafiło zamienić wpis na zupełnie inny): nazwa + zjedzona ilość, przeliczenie proporcjonalne w kodzie.
                val parsed = com.bioos.domain.nutrition.LogEdit.parse(item.mealDescription)
                OutlinedTextField(
                    value = editingLogText, onValueChange = onEditingLogText, label = { Text("Nazwa") },
                    minLines = 1, maxLines = 4, modifier = Modifier.fillMaxWidth()
                )
                if (parsed != null) {
                    val unitLabel = if (parsed.unit == com.bioos.domain.nutrition.LogEdit.Unit.GRAMS) "Zjedzone (g)" else "Zjedzone (porcje)"
                    OutlinedTextField(
                        value = editingLogAmount, onValueChange = onEditingLogAmount, label = { Text(unitLabel) }, singleLine = true,
                        supportingText = { Text("Wartości przeliczą się proporcjonalnie. ${parsed.rest.ifEmpty { "" }}".trim()) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text("Ten wpis nie ma zapisanej ilości — możesz zmienić nazwę i liczby („Popraw liczby”).", style = MaterialTheme.typography.bodySmall)
                }
                if (item.ingredientsJson == null && onSwapIngredientsFromDb != null) {
                    OutlinedButton(
                        onClick = { setEditingLogId(null); onSwapIngredientsFromDb(item) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Rozbij na składniki i podmień z bazy") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            scope.launch {
                                if (parsed == null) {
                                    dao.updateNutritionLog(com.bioos.domain.nutrition.LogEdit.rename(item, editingLogText))
                                    setStatus("Zmieniono nazwę wpisu.")
                                    setEditingLogId(null)
                                } else {
                                    val amount = editingLogAmount.replace(',', '.').toDoubleOrNull() ?: Double.NaN
                                    when (val r = com.bioos.domain.nutrition.LogEdit.rescale(item, amount, editingLogText)) {
                                        is com.bioos.domain.nutrition.LogEdit.Result.Error -> setStatus(r.message)
                                        is com.bioos.domain.nutrition.LogEdit.Result.Ok -> {
                                            dao.updateNutritionLog(r.log)
                                            setStatus("Zapisano: ${r.log.mealDescription} — ${r.log.calories} kcal")
                                            setEditingLogId(null)
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Zapisz") }
                    OutlinedButton(onClick = { setEditingLogId(null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
                }
            }
        }
    }
}
