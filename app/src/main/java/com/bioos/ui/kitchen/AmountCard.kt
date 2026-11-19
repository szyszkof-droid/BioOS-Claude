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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.domain.kitchen.DraftLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Karta „brak ilości”: składnik jest w szkicu bez ilości; pole liczbowe (gramy albo sztuki) i przycisk „Dodaj”. Pytanie o ilość nie znika z ekranu, dopóki ilość nie zostanie podana. */
@Composable
fun AmountCard(lines: List<DraftLine>, c: KitchenChatController, scope: CoroutineScope) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Podaj ilość (${lines.size})", style = MaterialTheme.typography.titleSmall)
            lines.forEach { l -> AmountRow(l, c, scope) }
        }
    }
}

@Composable
private fun AmountRow(l: DraftLine, c: KitchenChatController, scope: CoroutineScope) {
    var text by remember(l.index, l.name) { mutableStateOf("") }
    var pieces by remember(l.index, l.name) { mutableStateOf(false) }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${l.index}. ${l.name} — brak ilości", style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.weight(1f),
                label = { Text(if (pieces) "Sztuki" else "Gramy") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            FilterChip(selected = !pieces, onClick = { pieces = false }, label = { Text("g") }, modifier = Modifier.heightIn(min = 48.dp))
            FilterChip(selected = pieces, onClick = { pieces = true }, label = { Text("szt.") }, modifier = Modifier.heightIn(min = 48.dp))
            Button(
                onClick = { value?.let { v -> scope.launch { if (pieces) c.setAmount(l.index, null, v) else c.setAmount(l.index, v, null) } } },
                enabled = value != null, modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Dodaj") }
        }
    }
}
