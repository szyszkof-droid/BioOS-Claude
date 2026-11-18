package com.bioos.ui.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.kitchen.ChatUiState
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.NoticeLevel
import com.bioos.domain.kitchen.RecipeProposalText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Karta pod propozycją przepisu od AI: wyraźne oznaczenie „propozycja AI”, braki i oznaczenia „!”, wartości policzone przez aplikację oraz przyciski
 * „Zapisz jako przepis”, „Dodaj do szkicu”, „Dopasuj do mojego celu”. Żadna z akcji nie zapisuje nic sama — zapis tylko po kliknięciu.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProposalCard(ui: ChatUiState, c: KitchenChatController, scope: CoroutineScope) {
    val view = ui.proposal ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(RecipeProposalText.BADGE, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(view.proposal.name, style = MaterialTheme.typography.titleMedium)
            view.totals?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall) }
                ?: Text("Za mało danych z bazy, żeby policzyć wartości odżywcze.", style = MaterialTheme.typography.bodySmall)
            if (view.lines.isEmpty()) Text("Składniki nie zostały dopasowane do Twojej bazy — „Dodaj do szkicu” nie jest dostępne.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            else if (!view.allReady) Text("Do uzupełnienia: ${view.unresolved.joinToString { it.parsedName }} — zapis jako przepis możliwy po uzupełnieniu (dodaj do szkicu).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { scope.launch { c.saveProposalAsRecipe()?.let { c.notify(it, NoticeLevel.ERROR) } } },
                    enabled = !ui.busy && view.allReady && c.canSaveRecipe, modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Zapisz jako przepis") }
                OutlinedButton(onClick = { scope.launch { c.addProposalToDraft() } }, enabled = !ui.busy && view.lines.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj do szkicu") }
                OutlinedButton(onClick = { scope.launch { c.fitProposalToGoal() } }, enabled = !ui.busy && view.lines.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) { Text("Dopasuj do mojego celu") }
            }
            ui.proposalFit?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
