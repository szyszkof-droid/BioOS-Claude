package com.bioos.ui.nutrition

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.BioDao
import com.bioos.data.db.SavedDishEntity
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.PortionInput
import kotlinx.coroutines.launch

// Zakładka „Moje Dania” wydzielona z NutritionModule (transza 2, etap 2c0): ciała skopiowane bez zmian, stan i komunikaty zostają w wywołującym.

/** „Utwórz nowe własne danie”: nazwa, składniki (z dyktowaniem), waga gotowego dania i „Zapisz w Moich Daniach” (liczy AI z awaryjnym kodem — jak dotąd). */
@Composable
fun NewDishCard(
    newDishName: String, onNewDishName: (String) -> Unit, newDishIngredients: String, onNewDishIngredients: (String) -> Unit, newDishWeightG: String, onNewDishWeightG: (String) -> Unit,
    loadingMeal: Boolean, setLoadingMeal: (Boolean) -> Unit, setStatus: (String) -> Unit, onDictate: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope, configRepo: ConfigRepository, config: com.bioos.core.config.UserProfileConfig, aiBridge: AiBridge, dao: BioDao
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Utwórz nowe własne danie / garnek (zapisuje się na stałe):", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(value = newDishName, onValueChange = onNewDishName, label = { Text("Nazwa dania (np. Placki serowe, Gulasz wolowy)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = newDishIngredients, onValueChange = onNewDishIngredients,
                label = { Text("Wszystkie składniki całego dania (np. 200g serka, 2 jajka, 40g mąki)") },
                trailingIcon = {
                    IconButton(onClick = onDictate) { Icon(Icons.Default.Mic, contentDescription = "Dyktuj") }
                },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(value = newDishWeightG, onValueChange = onNewDishWeightG, label = { Text("Łączna waga gotowego dania w g (opcjonalnie)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    if (newDishName.isBlank() || newDishIngredients.isBlank()) return@Button
                    setLoadingMeal(true)
                    scope.launch {
                        val apiKey = configRepo.getApiKey(config.aiProvider)
                        val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                        val dish = aiBridge.createSavedDishWithAiOrFallback(
                            newDishName, newDishIngredients, newDishWeightG.toIntOrNull(), dao, config.aiProvider, config.activeModelName(), apiKey, groqBackup
                        )
                        if (dish == null) { setLoadingMeal(false); setStatus(com.bioos.core.ai.AiMessages.INCOMPLETE); return@launch }
                        onNewDishName(""); onNewDishIngredients(""); onNewDishWeightG(""); setLoadingMeal(false)
                        setStatus("Zapisano danie: ${dish.dishName} (całość ${dish.totalWeightGrams}g = ${dish.totalCalories} kcal)")
                    }
                },
                enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
            ) { Text(if (loadingMeal) "Przeliczam..." else "Zapisz w Moich Daniach") }
        }
    }
}

/** Karta zapisanego dania: skład, wartości, potwierdzenie/poprawa szacunku, usunięcie (z potwierdzeniem u wywołującego) i „Zjedz Xg” (porcja liczona przez `DishService`). */
@Composable
fun SavedDishCard(
    dish: SavedDishEntity, pText: String, onPText: (String) -> Unit, setStatus: (String) -> Unit, goToToday: () -> Unit, onDelete: (SavedDishEntity) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope, dao: BioDao, context: Context
) {
    val kcalPer100g = (dish.totalCalories * 100) / dish.totalWeightGrams.coerceAtLeast(1)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(dish.dishName, style = MaterialTheme.typography.titleSmall, color = Color(0xFF4ADE80))
                    Text("Skład: ${dish.ingredientsSummary}", style = MaterialTheme.typography.bodySmall)
                    Text("Całość (${dish.totalWeightGrams}g): ${dish.totalCalories} kcal | B:${dish.totalProteinG}g W:${dish.totalCarbsG}g T:${dish.totalFatG}g (W 100g: $kcalPer100g kcal)", style = MaterialTheme.typography.labelSmall, color = Color(0xFF60A5FA))
                    EstimateStatus(
                        source = dish.estimateSource, confirmed = dish.estimateConfirmed,
                        kcal = dish.totalCalories, proteinG = dish.totalProteinG, fatG = dish.totalFatG, carbsG = dish.totalCarbsG,
                        onConfirm = { scope.launch { dao.updateSavedDish(dish.copy(estimateConfirmed = true)); setStatus("Potwierdzono danie: ${dish.dishName}") } },
                        onCorrect = { c ->
                            scope.launch {
                                dao.updateSavedDish(
                                    dish.copy(
                                        totalCalories = c.kcal, totalProteinG = c.proteinG, totalFatG = c.fatG, totalCarbsG = c.carbsG,
                                        estimateSource = EstimateSource.USER, estimateConfirmed = true
                                    )
                                )
                                setStatus("Poprawiono danie: ${dish.dishName} (${c.kcal} kcal całość)" + (c.warning?.let { " — uwaga: $it" } ?: ""))
                            }
                        }
                    )
                }
                IconButton(onClick = { onDelete(dish) }) { Icon(Icons.Default.Delete, contentDescription = "Usuń danie ${dish.dishName}") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = pText, onValueChange = onPText, label = { Text("Zjedzona porcja (g)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                Button(onClick = {
                    // porcja liczona przez DishService (jedno źródło prawdy), bez doklejonych wartości i bez cichej domyślnej porcji
                    val grams = PortionInput.grams(pText)
                    if (grams == null) {
                        setStatus(PortionInput.INVALID_MESSAGE)
                    } else scope.launch {
                        when (val r = (context.applicationContext as com.bioos.BioOsApp).dishService
                            .logPortion(dish.id, com.bioos.data.dishes.PortionSpec.Grams(grams), null)) {
                            is com.bioos.data.dishes.LogMealResult.Logged -> {
                                setStatus("Dodano do dzisiejszych: ${r.entry.description} (${r.entry.kcal} kcal)")
                                goToToday()
                            }
                            is com.bioos.data.dishes.LogMealResult.Rejected -> setStatus(r.message)
                        }
                    }
                }) { Icon(Icons.Default.AddCircle, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Zjedz ${pText}g") }
            }
        }
    }

}
