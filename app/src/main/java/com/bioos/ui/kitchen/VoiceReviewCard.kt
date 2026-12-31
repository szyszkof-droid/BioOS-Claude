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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.VoiceReviewState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Transkrypt z mikrofonu do sprawdzenia PRZED wysłaniem do asystenta: niepewne słowa (nie pasują do żadnej znanej marki ani nazwy) są podkreślone,
 * podpowiedzi fonetyczne to pytania („Czy chodziło o: Piątnica?” + „Tak”), a tekst można poprawić ręcznie. Nic nie jest podmieniane po cichu.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceReviewCard(state: VoiceReviewState, c: KitchenChatController, scope: CoroutineScope) = key(c, state.cardId) {
    // Nowa karta musi mieć własne węzły semantyki. Stary gest ma pozostać przy starym ID.
    val actions = c.reviewActions(state)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sprawdź rozpoznany tekst", style = MaterialTheme.typography.titleSmall)
            Text(
                buildAnnotatedString {
                    state.review.tokens.forEachIndexed { i, t ->
                        if (i > 0) append(" ")
                        if (t.uncertain) withStyle(SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline, color = MaterialTheme.colorScheme.error)) { append(t.text) } else append(t.text)
                    }
                },
                style = MaterialTheme.typography.bodyLarge
            )
            val uncertain = state.review.uncertainWords
            if (uncertain.isNotEmpty()) Text("Niepewne słowa (nie pasują do żadnej znanej marki ani nazwy): ${uncertain.joinToString(", ")}.", style = MaterialTheme.typography.labelMedium)
            state.review.suggestions.forEach { s ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Czy chodziło o: ${s.to}? (zamiast „${s.from}”)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                    OutlinedButton(onClick = { scope.launch { actions.suggest(s) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tak: ${s.to}") }
                }
            }
            OutlinedTextField(
                value = state.text, onValueChange = { scope.launch { actions.edit(it) } }, label = { Text("Popraw tekst, jeśli trzeba") },
                modifier = Modifier.fillMaxWidth(), maxLines = 4
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions.send, enabled = state.text.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text("Wyślij") }
                TextButton(onClick = actions.dismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Odrzuć") }
            }
        }
    }
}
