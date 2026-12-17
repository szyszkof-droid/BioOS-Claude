package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.domain.nutrition.CorrectedMacros
import com.bioos.domain.nutrition.Estimates

private val YELLOW = Color(0xFFFACC15)
private val GREEN = Color(0xFF4ADE80)

/** Krótka informacja przy wynikach AI, zanim trafią do dziennika. */
@Composable
fun EstimateHint(modifier: Modifier = Modifier) {
    Text(
        "Szacunek AI do potwierdzenia — to nie jest wartość z tabeli. Po dodaniu możesz go potwierdzić lub poprawić.",
        style = MaterialTheme.typography.labelSmall, color = YELLOW, modifier = modifier
    )
}

/**
 * Status liczb (kcal/makro) przy wpisie lub daniu: etykieta „szacunek AI — do potwierdzenia”, kontrola spójności kcal vs makro
 * (liczy KOD) oraz przyciski „Potwierdź” i „Popraw liczby”. Mikroelementy pozostają szacunkiem (nie edytujemy ich ręcznie).
 */
@Composable
fun EstimateStatus(
    source: String, confirmed: Boolean,
    kcal: Int, proteinG: Int, fatG: Int, carbsG: Int,
    onConfirm: () -> Unit,
    onCorrect: (CorrectedMacros) -> Unit,
    modifier: Modifier = Modifier
) {
    val label = Estimates.label(source, confirmed)
    val pending = Estimates.needsConfirmation(source, confirmed)
    var editing by remember { mutableStateOf(false) }
    var kcalT by remember(kcal, proteinG, fatG, carbsG) { mutableStateOf(kcal.toString()) }
    var pT by remember(kcal, proteinG, fatG, carbsG) { mutableStateOf(proteinG.toString()) }
    var fT by remember(kcal, proteinG, fatG, carbsG) { mutableStateOf(fatG.toString()) }
    var cT by remember(kcal, proteinG, fatG, carbsG) { mutableStateOf(carbsG.toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        label?.let { Text("[${it.text}]", style = MaterialTheme.typography.labelSmall, color = if (it.pending) YELLOW else GREEN) }
        if (pending) {
            Estimates.macroMismatch(kcal, proteinG, fatG, carbsG)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (pending) TextButton(onClick = onConfirm) { Text("Potwierdź") }
            TextButton(onClick = { editing = !editing; error = null }) { Text(if (editing) "Anuluj poprawkę" else "Popraw liczby") }
        }
        if (editing) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    listOf(
                        Triple("kcal", kcalT) { v: String -> kcalT = v },
                        Triple("Białko (g)", pT) { v: String -> pT = v }
                    ),
                    listOf(
                        Triple("Tłuszcze (g)", fT) { v: String -> fT = v },
                        Triple("Węgle (g)", cT) { v: String -> cT = v }
                    )
                ).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (name, value, set) ->
                            OutlinedTextField(
                                value = value,
                                onValueChange = { set(it.filter { ch -> ch.isDigit() }) },
                                label = { Text(name, maxLines = 1) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = {
                    val r = Estimates.validateCorrection(kcalT, pT, fT, cT)
                    r.onSuccess { onCorrect(it); editing = false; error = null }
                        .onFailure { error = it.message }
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Zapisz poprawkę") }
            Text("Poprawiasz kcal i makro. Mikroelementy (potas, magnez…) pozostają szacunkiem.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
    }
}
