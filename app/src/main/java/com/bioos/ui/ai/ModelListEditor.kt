@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.ui.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.VoiceModels
import com.bioos.core.config.AiModelList

/**
 * Edytor listy modeli jednego dostawcy: nazwy wpisuje użytkownik albo wybiera z listy pobranej z konta, wybór = aktywny model,
 * „×” usuwa wpis. Zmiany są lokalne do ekranu Ustawienia i trafiają do konfiguracji przyciskiem „Zapisz”.
 *
 * [voiceList] = false: lista TEKSTOWA (czat Kuchni, plany, analiza) — nazwa wyglądająca na model głosowy (live/realtime/audio) nie trafia na tę listę
 * (ostrzeżenie + przekazanie do [onVoiceModelEntered]). [voiceList] = true: lista modeli głosowych (Live/Realtime), nieużywana przez czat tekstowy.
 */
@Composable
fun ModelListEditor(
    providerName: String,
    models: List<String>,
    selected: String,
    voiceList: Boolean = false,
    onVoiceModelEntered: (String) -> Unit = {},
    onChange: (models: List<String>, selected: String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var warning by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (voiceList) "Modele głosowe (Live/Realtime) — $providerName" else "Modele tekstowe (czat Kuchni, plany, analiza) — $providerName",
            style = MaterialTheme.typography.titleSmall
        )
        if (voiceList) Text("Te modele działają tylko w trybie głosowym (WebSocket). Czat tekstowy ich nie używa.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        if (models.isEmpty()) {
            Text(
                if (voiceList) "Lista jest pusta." else "Lista jest pusta. Pobierz listę z konta przyciskiem poniżej albo wpisz nazwę modelu dokładnie tak, jak podaje ją dostawca, i naciśnij „Dodaj”.",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray
            )
        } else {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                models.forEach { m ->
                    InputChip(
                        selected = m == selected,
                        onClick = { onChange(models, m); message = null },
                        label = { Text(m) },
                        trailingIcon = {
                            Icon(
                                Icons.Default.Close, contentDescription = "Usuń $m",
                                modifier = Modifier.size(18.dp).clickable {
                                    val newList = AiModelList.remove(models, m)
                                    onChange(newList, AiModelList.normalizeSelection(if (m == selected) "" else selected, newList))
                                    message = "Usunięto „$m” z listy."; warning = false
                                }
                            )
                        }
                    )
                }
            }
            Text(
                if (selected.isBlank()) "Nie wybrano modelu — dotknij nazwy, żeby go wybrać." else "Aktywny model: $selected",
                style = MaterialTheme.typography.bodySmall, color = if (selected.isBlank()) Color(0xFFFACC15) else Color(0xFF4ADE80)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                label = { Text("Nowa nazwa modelu") }, singleLine = true, modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                val typed = input.trim()
                if (!voiceList && VoiceModels.looksVoice(typed)) {
                    // ostrzeżenie zamiast cichego przyjęcia: do czatu tekstowego takiego modelu nie wolno wybrać
                    onVoiceModelEntered(typed); input = ""; warning = true
                    message = "Ten model („$typed”) działa tylko w trybie głosowym — nie będzie używany do czatu tekstowego. Dodano go do listy modeli głosowych."
                } else when (val r = AiModelList.add(models, input)) {
                    is AiModelList.AddResult.Added -> { onChange(r.list, if (voiceList) selected else r.name); input = ""; warning = false; message = "Dodano „${r.name}”. Sprawdź go przyciskiem „Testuj połączenie”." }
                    is AiModelList.AddResult.Duplicate -> { onChange(r.list, if (voiceList) selected else r.name); input = ""; warning = false; message = "„${r.name}” już jest na liście — wybrano go." }
                    is AiModelList.AddResult.Invalid -> { warning = true; message = r.message }
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj") }
        }
        message?.let {
            Text(
                it, style = MaterialTheme.typography.bodySmall,
                color = if (warning) Color(0xFFFACC15) else Color(0xFF4ADE80)
            )
        }
    }
}
