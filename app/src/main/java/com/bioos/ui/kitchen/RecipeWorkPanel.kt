package com.bioos.ui.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.kitchen.ChatUiState
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.domain.dishes.IngredientChangeKind
import com.bioos.domain.dishes.RecipeDiff
import com.bioos.domain.dishes.StepChangeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

private fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(Locale.forLanguageTag("pl-PL"), v)
private fun signed(v: Double): String = (if (v >= 0) "+" else "−") + fmt(Math.abs(v))

/** Rozmowa o przepisie: kroki widoczne obok składników oraz propozycje zmian jako RÓŻNICA względem oryginału. Oryginał zmienia dopiero zatwierdzony przycisk. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeWorkPanel(ui: ChatUiState, c: KitchenChatController, scope: CoroutineScope) {
    if (!ui.recipeLinked && ui.draft.steps.isEmpty()) return
    var confirmOverwrite by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ui.draft.steps.isNotEmpty()) {
            Text("Kroki przepisu", style = MaterialTheme.typography.titleSmall)
            ui.draft.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodyMedium) }
        }
        val diff = ui.recipeDiff
        if (ui.recipeLinked && diff != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Propozycja zmian względem oryginału", style = MaterialTheme.typography.titleSmall)
                    DiffLines(diff)
                    Text("Nic nie zostało zapisane. Oryginał zmieni dopiero „Zapisz zmiany”.", style = MaterialTheme.typography.labelSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { confirmOverwrite = true }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zapisz zmiany") }
                        OutlinedButton(onClick = { scope.launch { c.saveRecipeVariant() } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zapisz jako nowy przepis (wariant)") }
                        TextButton(onClick = { scope.launch { c.discardRecipeChanges() } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Odrzuć") }
                    }
                }
            }
        } else if (ui.recipeLinked) {
            Text("Szkic jest zgodny z zapisanym przepisem. Poproś o zmianę (porcje, podmiana składnika, krok) — zobaczysz różnicę przed zapisem.", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (confirmOverwrite) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            title = { Text("Nadpisać oryginał?") },
            text = { Text("Przepis w „Moich przepisach” zostanie zmieniony na wersję ze szkicu. Jeśli chcesz zachować oryginał, wybierz „Zapisz jako nowy przepis (wariant)”.") },
            confirmButton = { TextButton(onClick = { confirmOverwrite = false; scope.launch { c.saveRecipeChanges() } }) { Text("Nadpisz") } },
            dismissButton = { TextButton(onClick = { confirmOverwrite = false }) { Text("Anuluj") } }
        )
    }
}

/** Składniki: stare vs nowe z różnicą kcal/makro z kodu; kroki: zmieniony krok jako „było → jest”. */
@Composable
private fun DiffLines(d: RecipeDiff) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        d.nameChanged?.let { (a, b) -> Text("Nazwa: $a → $b", style = MaterialTheme.typography.bodySmall) }
        if (d.oldPortions != d.newPortions) Text("Porcje: ${d.oldPortions ?: "—"} → ${d.newPortions ?: "—"}", style = MaterialTheme.typography.bodySmall)
        d.ingredients.forEach { ch ->
            Text(
                when (ch.kind) {
                    IngredientChangeKind.ADDED -> "+ ${ch.name}: ${fmt(ch.newGrams!!)} g"
                    IngredientChangeKind.REMOVED -> "− ${ch.name}: było ${fmt(ch.oldGrams!!)} g"
                    IngredientChangeKind.AMOUNT_CHANGED -> "~ ${ch.name}: ${fmt(ch.oldGrams!!)} g → ${fmt(ch.newGrams!!)} g"
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
        d.macroDelta?.let { m ->
            Text(
                "Razem (całe danie): ${fmt(d.oldMacros!!.kcal)} → ${fmt(d.newMacros!!.kcal)} kcal (${signed(m.kcal)}) • B ${signed(m.proteinG)} g • T ${signed(m.fatG)} g • W ${signed(m.carbsG)} g",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
            )
        } ?: if (d.ingredients.isNotEmpty()) Text("Różnicy kcal/makro nie da się policzyć (nieznany składnik).", style = MaterialTheme.typography.labelSmall) else Unit
        d.steps.forEach { s ->
            when (s.kind) {
                StepChangeKind.CHANGED -> { Text("Krok ${s.number}:", style = MaterialTheme.typography.bodySmall); Text("− ${s.old}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error); Text("+ ${s.new}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                StepChangeKind.ADDED -> Text("+ Nowy krok ${s.number}: ${s.new}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                StepChangeKind.REMOVED -> Text("− Usunięty krok ${s.number}: ${s.old}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
