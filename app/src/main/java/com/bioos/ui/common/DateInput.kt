package com.bioos.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.domain.format.PolishDates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Pole daty w całej aplikacji: tekst z maską dd.mm.rrrr (wpisywane cyfry same dostają kropki) + przycisk „Kalendarz” (wybór daty).
 * [value] to tekst w formacie dd.mm.rrrr; zamiana na klucz dnia: [PolishDates.parseToDayKey].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    var picker by remember { mutableStateOf(false) }
    val error = PolishDates.error(value)
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value, onValueChange = { onValueChange(PolishDates.mask(it)) }, label = { Text(label) }, singleLine = true, isError = error != null,
                placeholder = { Text("dd.mm.rrrr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { picker = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Kalendarz") }
        }
        error?.let { Text(it, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
    }
    if (picker) {
        val initial = PolishDates.parseToDayKey(value)?.let { LocalDate.parse(it).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { picker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms -> onValueChange(PolishDates.format(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate())) }
                    picker = false
                }) { Text("Wybierz") }
            },
            dismissButton = { TextButton(onClick = { picker = false }) { Text("Anuluj") } }
        ) { DatePicker(state = state) }
    }
}
