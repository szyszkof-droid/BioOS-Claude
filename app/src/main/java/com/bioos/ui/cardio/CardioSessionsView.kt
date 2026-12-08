package com.bioos.ui.cardio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.domain.cardio.CardioSessionRow
import com.bioos.domain.cardio.CardioSessionText

/**
 * Sekcja „Ostatnie sesje” w Cardio (3.7b): data, czas, dystans; usunięcie jednej sesji z oknem potwierdzenia. Sesja trwająca nie ma przycisku „Usuń”.
 * Widok dostaje gotowe dane i wywołanie — niczego nie zapisuje sam.
 */
@Composable
fun CardioSessionsView(rows: List<CardioSessionRow>, message: String?, onDelete: (Long) -> Unit, modifier: Modifier = Modifier,
    embedded: Boolean = false) {
    var pending by rememberSaveable { mutableStateOf<Long?>(null) }
    Column(modifier.fillMaxWidth().testTag("cardio_sessions"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Ostatnie sesje", style = MaterialTheme.typography.titleSmall)
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("cardio_sessions_message")) }
        if (rows.isEmpty()) Text(CardioSessionText.EMPTY, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("cardio_sessions_empty"))
        val sessionRow: @Composable (CardioSessionRow) -> Unit = { r ->
            Card(Modifier.fillMaxWidth().testTag("cardio_session_${r.id}")) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(CardioSessionText.line(r), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).testTag("cardio_session_text_${r.id}"))
                    if (!r.active) OutlinedButton(onClick = { pending = r.id }, modifier = Modifier.heightIn(min = 48.dp).testTag("cardio_session_delete_${r.id}")) { Text("Usuń") }
                }
            }
        }
        if (embedded) {
            rows.forEach { row -> androidx.compose.runtime.key(row.id) { sessionRow(row) } }
        } else LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(rows, key = { it.id }) { sessionRow(it) }
        }
    }
    pending?.let { id ->
        AlertDialog(
            onDismissRequest = { pending = null },
            text = { Text(CardioSessionText.DELETE_CONFIRM, modifier = Modifier.testTag("cardio_delete_confirm")) },
            confirmButton = { TextButton(onClick = { pending = null; onDelete(id) }, modifier = Modifier.testTag("cardio_delete_yes")) { Text("Usuń") } },
            dismissButton = { TextButton(onClick = { pending = null }, modifier = Modifier.testTag("cardio_delete_no")) { Text("Anuluj") } }
        )
    }
}
