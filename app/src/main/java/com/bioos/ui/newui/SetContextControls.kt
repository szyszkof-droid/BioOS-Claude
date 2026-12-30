package com.bioos.ui.newui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.strength.StationSettings
import com.bioos.domain.strength.*

@Composable
internal fun SetContextControls(
    movement: String,
    settings: StationSettings,
    condition: ReturnState,
    role: SetRole,
    onRole: (SetRole) -> Unit,
    techniqueIssue: Boolean,
    onTechnique: (Boolean) -> Unit,
    stop: Boolean,
    onStop: (Boolean) -> Unit,
    onStation: (StationSettings) -> Unit,
    onReturn: (ReturnState) -> Unit,
    last: StrengthSetEntity?,
    onFlag: (StrengthSetEntity) -> Unit
) {
    var edit by rememberSaveable(movement) { mutableStateOf(false) }
    var chooseRole by remember { mutableStateOf(false) }
    var detail by rememberSaveable(movement) { mutableStateOf(false) }
    val station = settings.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Box {
            OutlinedButton(onClick = { chooseRole = true }, modifier = Modifier.testTag("set_role")) { Text(role.label) }
            DropdownMenu(expanded = chooseRole, onDismissRequest = { chooseRole = false }) {
                for (value in SetRole.entries.filterNot { it == SetRole.UNKNOWN }) {
                    DropdownMenuItem(text = { Text(value.label) }, onClick = {
                        chooseRole = false
                        onRole(value)
                    })
                }
            }
        }
        TextButton(onClick = { edit = true }, modifier = Modifier.testTag("station")) {
            Text(station?.let { "${it.key} · kg ${it.unit.label}" } ?: "Sprzęt i powrót")
        }
        TextButton(onClick = { detail = !detail }, modifier = Modifier.testTag("set_safety")) {
            Text(if (techniqueIssue || stop) "Sprawdź flagi" else "Technika / STOP")
        }
    }
    condition.reason?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (station != null) {
        Text(if (station.levels.isEmpty()) "Nieznany zakres. Uzupełnij obciążenia."
            else "Sprzęt · ${setKg(station.levels.first())}–${setKg(station.levels.last())} kg ${station.unit.label}",
            style = MaterialTheme.typography.bodySmall)
    }
    if (detail || techniqueIssue || stop) {
        Row {
            FilterChip(selected = techniqueIssue, onClick = { onTechnique(!techniqueIssue) },
                label = { Text("Problem z techniką") })
            Spacer(Modifier.width(6.dp))
            FilterChip(selected = stop, onClick = { onStop(!stop) }, label = { Text("Przerwano · STOP") })
        }
        if (stop) Text("Zapisz tylko wykonaną serię. Kolejne podpowiedzi zostaną wstrzymane.")
        if (last != null) {
            TextButton(onClick = { onFlag(last) }, modifier = Modifier.testTag("edit_technique")) {
                Text(if (last.techniqueIssue == true) "Popraw flagę techniki ostatniej serii" else "Zgłoś problem z techniką ostatniej serii")
            }
        }
    }
    if (edit) StationDialog(settings, condition, onDismiss = { edit = false },
        onStation = { edit = false; onStation(it) }, onReturn = { edit = false; onReturn(it) })
}

private fun String.kilograms(): Float? = trim().replace(',', '.').toFloatOrNull()

internal fun readLoads(key: String, unit: LoadUnit, values: String, increment: String, bar: String): LoadOptions {
    val parsed = values.trim().split(Regex("[;\\s]+")).filter(String::isNotEmpty).map { requireNotNull(it.kilograms()) }
    require(parsed.isNotEmpty())
    if (bar.isNotBlank()) {
        require(unit == LoadUnit.TOTAL && increment.isBlank())
        return LoadOptions.barbell(key.trim(), requireNotNull(bar.kilograms()), parsed)
    }
    if (increment.isNotBlank()) {
        require(parsed.size == 2)
        return LoadOptions.ladder(key.trim(), unit, parsed.first(), requireNotNull(increment.kilograms()), parsed.last())
    }
    return LoadOptions(key.trim(), unit, parsed)
}

@Composable
private fun StationDialog(
    settings: StationSettings, condition: ReturnState, onDismiss: () -> Unit,
    onStation: (StationSettings) -> Unit, onReturn: (ReturnState) -> Unit
) {
    val current = settings.current
    var name by rememberSaveable { mutableStateOf(current?.key.orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(current?.unit ?: LoadUnit.TOTAL) }
    var values by rememberSaveable { mutableStateOf(current?.levels?.joinToString(" ") { setKg(it) }.orEmpty()) }
    var increment by rememberSaveable { mutableStateOf("") }
    var bar by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sprzęt i powrót") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Gotowość całego treningu · ${condition.label}")
                if (condition == ReturnState.STOP) {
                    if (release) {
                        Text("Odblokować wybór obciążeń? Trening nie wznowi się sam.")
                        TextButton(onClick = { onReturn(ReturnState.CONFIRMED) }) { Text("Potwierdzam odblokowanie") }
                    } else TextButton(onClick = { release = true }) { Text("Sprawdź STOP") }
                } else {
                    Row {
                        TextButton(onClick = { onReturn(ReturnState.ILLNESS) }) { Text("Po chorobie") }
                        TextButton(onClick = { onReturn(ReturnState.STOP) }) { Text("STOP") }
                    }
                    if (condition == ReturnState.ILLNESS)
                        TextButton(onClick = { onReturn(ReturnState.CONFIRMED) }) { Text("Potwierdzam powrót") }
                    if (condition == ReturnState.CONFIRMED)
                        TextButton(onClick = { onReturn(ReturnState.NORMAL) }) { Text("Zakończ okres powrotu") }
                    if (condition == ReturnState.ILLNESS)
                        TextButton(onClick = { onReturn(ReturnState.NORMAL) }) { Text("Wycofaj zgłoszenie choroby") }
                }
                HorizontalDivider()
                Text("Historia tego ruchu")
                for (station in settings.stations) {
                    TextButton(onClick = { onStation(settings.copy(selected = station.identity)) }) {
                        Text("Wybierz ${station.key} · ${station.unit.label}")
                    }
                }
                if (current != null) {
                    TextButton(onClick = { onStation(settings.select(null)) }) { Text("Wróć do historii bez sprzętu") }
                    TextButton(onClick = { onStation(settings.select(current.copy(weights = emptyList(), stepKg = null))) }) {
                        Text("Usuń zakres i wstrzymaj progresję")
                    }
                }
                Text("Użyj osobnych oznaczeń dla różnych maszyn. Zmiana jednostki rozpoczyna osobną historię.")
                OutlinedTextField(name, { name = it }, label = { Text("Oznaczenie sprzętu") }, singleLine = true)
                Row {
                    for (u in LoadUnit.entries) FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u.label) })
                }
                Text("Podaj wszystkie ciężary oddzielone spacjami lub dwie granice oraz krok. Dla sztangi wpisz pojedyncze talerze i masę gryfu.")
                OutlinedTextField(values, { values = it }, label = { Text("Dostępne kg") })
                OutlinedTextField(increment, { increment = it }, label = { Text("Krok dla zakresu") }, singleLine = true)
                OutlinedTextField(bar, { bar = it }, label = { Text("Gryf w kg przy liście talerzy") }, singleLine = true)
            }
        },
        confirmButton = {
            Column {
                if (error) Text("Sprawdź oznaczenie, jednostkę, listę i krok (0 < kg ≤ 500).")
                TextButton(onClick = {
                    val parsed = runCatching { readLoads(name, unit, values, increment, bar) }.getOrNull()
                    if (parsed == null) error = true else onStation(settings.select(parsed))
                }) { Text("Zastosuj sprzęt") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } }
    )
}
