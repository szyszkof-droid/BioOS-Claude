package com.bioos.ui.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.products.ProductData

/**
 * Lista przeglądu na końcu rozmowy w kuchni: pozycje „do wyboru”, „nieznane” i „brak gramów” (wyróżnione, najpierw), top 3 kandydatów, pole na gramy, „Pomiń”, „Przywróć”, „Usuń”.
 * Sortowanie: otwarte najpierw, potem pominięte, potem rozstrzygnięte; w grupie wg udziału w kcal (malejąco). Zapis do dziennika jest zablokowany, dopóki każda pozycja nie jest
 * rozstrzygnięta, pominięta albo usunięta — a pominięte trzeba jawnie usunąć ze szkicu („Usuń pominięte”), więc nic nie dzieje się po cichu. Stan liczy kod; ten komponent tylko go pokazuje.
 */
@Composable
fun PendingReview(
    items: List<PendingItem>,
    label: (ProductData) -> String,
    onResolve: (PendingItem, ProductData) -> Unit,
    onAmount: (PendingItem, Double) -> Unit,
    onSkip: (PendingItem) -> Unit,
    onRestore: (PendingItem) -> Unit,
    onRemove: (PendingItem) -> Unit,
    onRemoveSkipped: () -> Unit,
    onClose: () -> Unit
) {
    val open = items.count { it.open }; val skipped = items.count { it.status == PendingStatus.SKIPPED }
    val sorted = items.sortedWith(compareBy<PendingItem>({ if (it.open) 0 else if (it.status == PendingStatus.SKIPPED) 1 else 2 }, { -it.kcalShare }, { it.id }))
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Przegląd przed zapisem", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    open > 0 -> "Do uzupełnienia: $open. Zapis do dziennika jest zablokowany, dopóki każda pozycja nie jest rozstrzygnięta, pominięta albo usunięta."
                    skipped > 0 -> "Pominięte: $skipped. Usuń je ze szkicu (przycisk poniżej) albo przywróć — dopiero wtedy można zapisać."
                    else -> "Wszystko rozstrzygnięte — można zapisać."
                },
                style = MaterialTheme.typography.bodySmall
            )
            sorted.forEach { item ->
                var gramsText by remember(item.id, item.name) { mutableStateOf("") }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${item.id}. ${item.name}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(item.status.label.uppercase(), style = MaterialTheme.typography.labelSmall,
                                color = if (item.open) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            (if (item.grams > 0) "${Math.round(item.grams)} g" else "bez gramów") + (item.kcal?.let { " • ${Math.round(it)} kcal (${Math.round(item.kcalShare * 100)}%)" } ?: ""),
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (item.status == PendingStatus.NEEDS_CHOICE) item.options.take(3).forEach { p ->
                            Button(onClick = { onResolve(item, p) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(label(p)) }
                        }
                        if (item.status == PendingStatus.NEEDS_AMOUNT || item.status == PendingStatus.UNKNOWN || item.status == PendingStatus.NEEDS_CHOICE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(value = gramsText, onValueChange = { gramsText = it }, label = { Text("gramy") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                                Button(onClick = { gramsText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { onAmount(item, it); gramsText = "" } },
                                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Ustaw") }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (item.open) OutlinedButton(onClick = { onSkip(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pomiń") }
                            if (item.status == PendingStatus.SKIPPED) OutlinedButton(onClick = { onRestore(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Przywróć") }
                            if (item.status != PendingStatus.RESOLVED) TextButton(onClick = { onRemove(item) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
                        }
                    }
                }
            }
            if (skipped > 0) Button(onClick = onRemoveSkipped, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Usuń pominięte ($skipped) ze szkicu") }
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zamknij przegląd") }
        }
    }
}
