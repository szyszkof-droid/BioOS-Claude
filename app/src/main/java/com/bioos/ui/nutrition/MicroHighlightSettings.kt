package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.micro.SharedHighlightPrefs
import com.bioos.domain.micro.HighlightedMicros
import com.bioos.domain.micro.Micro
import com.bioos.domain.profile.Sex

/** Ustawienia: które mikroelementy wyróżnić w Diecie. Tylko informacja — nie zmienia obliczeń ani planów posiłków. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MicroHighlightSettings(prefs: SharedHighlightPrefs, sex: Sex) {
    var selected by remember(sex) { mutableStateOf(HighlightedMicros.resolve(sex, prefs.get(sex))) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Wyróżnione mikroelementy (Dieta)", style = MaterialTheme.typography.titleMedium)
        Text(HighlightedMicros.DISCLAIMER, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Micro.ALL.forEach { m ->
                FilterChip(
                    selected = m in selected, modifier = Modifier.heightIn(min = 48.dp), label = { Text(m.label) },
                    onClick = { selected = if (m in selected) selected - m else selected + m; prefs.set(sex, selected) }
                )
            }
        }
        TextButton(onClick = { prefs.set(sex, null); selected = HighlightedMicros.resolve(sex, null) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Przywróć domyślne (${HighlightedMicros.defaults(sex).joinToString { it.label }})")
        }
    }
}
