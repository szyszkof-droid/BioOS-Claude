package com.bioos.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult
import com.bioos.domain.products.ProductData

/**
 * Pole ilości z jednostkami (g, ml, łyżka, łyżeczka, szklanka, szt.): pod polem na żywo wynik w gramach („200 ml = 206 g !”) albo prośba o gramy
 * (brak gęstości / wagi sztuki). Przelicza [AmountInput] — ten sam mechanizm co czat. [onSet] dostaje WYŁĄCZNIE poprawne gramy; przycisk nieaktywny, gdy wpis jest niepoprawny.
 */
@Composable
fun AmountField(
    product: ProductData?, spokenName: String, onSet: (Double) -> Unit, modifier: Modifier = Modifier, tag: String = "amount", buttonLabel: String = "Ustaw",
    label: String = "ilość", button: @Composable (enabled: Boolean, click: () -> Unit, label: String) -> Unit = { enabled, click, l -> Button(onClick = click, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(l) } }
) {
    var text by remember(product?.id, spokenName) { mutableStateOf("") }
    val result = if (text.isBlank()) null else AmountInput.parse(text, product, spokenName)
    val ok = result as? AmountResult.Ok
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text(label) }, placeholder = { Text(AmountInput.PLACEHOLDER) }, singleLine = true,
                modifier = Modifier.weight(1f).testTag(tag)
            )
            button(ok != null, { ok?.let { onSet(it.grams); text = "" } }, buttonLabel)
        }
        when (result) {
            is AmountResult.Ok -> Text(result.label, style = MaterialTheme.typography.labelMedium, color = if (result.assumed) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("${tag}_preview"))
            is AmountResult.Bad -> Text(result.message, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("${tag}_error"))
            null -> {}
        }
    }
}
