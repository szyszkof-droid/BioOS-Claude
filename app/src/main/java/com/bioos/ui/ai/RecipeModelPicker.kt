package com.bioos.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * „Model do przepisów”: osobny wybór modelu (z listy modeli tekstowych dostawcy) dla importu przepisu, tłumaczenia i propozycji przepisu.
 * Domyślnie „taki sam jak czat”. Zapytania do przepisów idą z niską temperaturą i w trybie strukturalnym (schemat JSON), jeśli dostawca to obsługuje.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeModelPicker(providerName: String, models: List<String>, chatModel: String, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Model do przepisów ($providerName)", style = MaterialTheme.typography.titleSmall)
        Text(
            "Import przepisu, tłumaczenie i propozycja przepisu. Wybór z listy modeli tekstowych powyżej; domyślnie ten sam co czat" +
                (if (chatModel.isNotBlank()) " ($chatModel)." else "."),
            style = MaterialTheme.typography.labelSmall
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = selected.isBlank(), onClick = { onSelect("") }, label = { Text("Taki sam jak czat") })
            models.forEach { m -> FilterChip(selected = m == selected, onClick = { onSelect(m) }, label = { Text(m) }) }
        }
    }
}
