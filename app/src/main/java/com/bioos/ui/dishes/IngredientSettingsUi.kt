package com.bioos.ui.dishes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.ingredients.IndexState
import com.bioos.domain.ingredients.ChoiceMemory

/** Pokazywane WYŁĄCZNIE podczas próby importu przepisu, gdy indeks rozpoznawania składników jeszcze się buduje (kilka sekund przy pierwszym uruchomieniu po aktualizacji). */
@Composable
internal fun IndexBuildingNote(deps: DishUiDeps, busy: Boolean) {
    val state = deps.indexState?.collectAsState()?.value ?: return
    if (busy && state !is IndexState.Ready) Text(
        if (state is IndexState.Failed) "Indeks składników nie powstał: ${state.message}. Spróbuj ponownie po restarcie aplikacji."
        else "Indeks składników w budowie — dopasowanie produktów ruszy, gdy będzie gotowy (zwykle kilka sekund).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
    )
}

/** Ustawienia: zapamiętane wybory składników (fraza → produkt). Edycja = usunięcie wpisu (następny import zapyta ponownie) albo wyczyszczenie całości. Dane tylko lokalnie. */
@Composable
fun ChoiceMemorySettings(memory: ChoiceMemory, revision: Int = 0, compact: Boolean = false, onChanged: () -> Unit = {}) {
    var items by remember(memory, revision) { mutableStateOf(memory.all()) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (compact) "Moje domyślne (${items.size})" else "Moje domyślne (zapamiętane wybory składników)", style = MaterialTheme.typography.titleMedium)
        Text(
            if (compact) "Przy kolejnym użyciu tej frazy pojawi się zapisany produkt. Wybór można zmienić przy składniku."
            else "Domyślny produkt dla frazy ustawiasz Ty (propozycje pojawiają się wyżej po co najmniej 2 takich samych poprawkach). Jest zawsze widoczny jako „twoje domyślne”, można go zmienić przy składniku albo usunąć tutaj. Dane zostają na telefonie.",
            style = MaterialTheme.typography.bodySmall
        )
        if (items.isEmpty() && !compact) Text("Brak domyślnych wyborów.", style = MaterialTheme.typography.bodySmall)
        items.forEach { c ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.phrase, style = MaterialTheme.typography.bodyMedium)
                    Text("→ ${c.productName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { memory.forget(c.phraseKey); items = memory.all(); onChanged() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
            }
        }
        if (items.isNotEmpty()) OutlinedButton(onClick = { memory.clear(); items = memory.all(); onChanged() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń wszystkie wybory") }
    }
}
