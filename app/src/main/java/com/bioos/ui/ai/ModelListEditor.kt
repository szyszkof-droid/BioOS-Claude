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
import com.bioos.core.config.AiModelList

/**
 * Edytor listy modeli jednego dostawcy: nazwy wpisuje użytkownik (aplikacja niczego nie podpowiada), wybór = aktywny model,
 * „×” usuwa wpis. Zmiany są lokalne do ekranu Ustawienia i trafiają do konfiguracji przyciskiem „Zapisz”.
 */
@Composable
fun ModelListEditor(
    providerName: String,
    models: List<String>,
    selected: String,
    onChange: (models: List<String>, selected: String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Modele — $providerName", style = MaterialTheme.typography.titleSmall)
        if (models.isEmpty()) {
            Text(
                "Lista jest pusta. Wpisz nazwę modelu dokładnie tak, jak podaje ją dostawca (aplikacja niczego nie zakłada), i naciśnij „Dodaj”.",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                    message = "Usunięto „$m” z listy."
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
                when (val r = AiModelList.add(models, input)) {
                    is AiModelList.AddResult.Added -> { onChange(r.list, r.name); input = ""; message = "Dodano i wybrano „${r.name}”. Sprawdź go przyciskiem „Testuj połączenie”." }
                    is AiModelList.AddResult.Duplicate -> { onChange(r.list, r.name); input = ""; message = "„${r.name}” już jest na liście — wybrano go." }
                    is AiModelList.AddResult.Invalid -> message = r.message
                }
            }) { Text("Dodaj") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("Dodano") || it.startsWith("Usunięto") || it.contains("wybrano")) Color(0xFF4ADE80) else MaterialTheme.colorScheme.error) }
    }
}

