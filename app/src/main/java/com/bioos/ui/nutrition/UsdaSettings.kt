package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.products.UsdaPrefs
import com.bioos.domain.products.UsdaAsset

/** Ustawienia: pełna baza USDA używana do rozpoznawania składników z przepisów. Domyślnie ukryte kategorie nieogólne; wiersze nie są usuwane. */
@Composable
fun UsdaSettings(prefs: UsdaPrefs) {
    val show by prefs.showNonGeneric.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Baza USDA (składniki z przepisów)", style = MaterialTheme.typography.titleMedium)
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Pokaż też fast food i dania restauracyjne", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(checked = show, onCheckedChange = { prefs.setShowNonGeneric(it) })
        }
        Text(
            "Domyślnie ukryte (nie usunięte): ${UsdaAsset.NON_GENERIC.joinToString()}. Dotyczy dopasowania składników z przepisów do bazy USDA; dane: ${UsdaAsset.SOURCE}.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}
