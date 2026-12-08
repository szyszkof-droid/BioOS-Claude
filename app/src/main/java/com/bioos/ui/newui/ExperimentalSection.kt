package com.bioos.ui.newui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Ustawienia → Eksperymentalne: przełącznik „Nowy interfejs” (domyślnie wyłączony). */
@Composable
fun ExperimentalSection(flag: NewUiFlag) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Eksperymentalne", style = MaterialTheme.typography.titleMedium)
        InterfaceToggle(flag)
    }
}

@Composable
internal fun InterfaceToggle(flag: NewUiFlag) {
    val enabled by flag.enabled.collectAsState()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .toggleable(enabled, role = Role.Switch, onValueChange = flag::set), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Nowy interfejs", style = MaterialTheme.typography.titleMedium)
            Text(if (enabled) "Wyłączenie przywraca klasyczny wygląd od razu."
                else "Włączenie przełącza aplikację na nowy wygląd od razu.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(enabled, onCheckedChange = null)
    }
}
