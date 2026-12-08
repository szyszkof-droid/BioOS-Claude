package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.data.products.ProductSearchService
import com.bioos.domain.profile.Sex
import com.bioos.ui.dishes.ChoiceMemorySettings
import com.bioos.ui.kitchen.MyWordsEditor
import com.bioos.ui.nutrition.MicroHighlightSettings
import com.bioos.ui.quality.DefaultSuggestionsSettings
import com.bioos.ui.quality.QualitySettings

@Composable
internal fun FoodPreferences(app: BioOsApp, productSearch: ProductSearchService?, sex: Sex?) {
    var revision by remember { mutableIntStateOf(0) }
    val words by app.myWords.words.collectAsState()
    BioCard {
        BioSectionLabel("Dopasowanie składników")
        ChoiceMemorySettings(app.choiceMemory, revision, compact = true, onChanged = { revision++ })
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = BioTokens.Outline)
        DefaultSuggestionsSettings(revision, redesigned = true, onAccepted = { revision++ })
    }
    SettingsDisclosure("Moje słowa", "Nazwy produktów i marek · ${words.size}") { MyWordsEditor(app, words) }
    if (productSearch != null) {
        val online by productSearch.enabled.collectAsState()
        BioCard {
            BioSectionLabel("Wyszukiwanie po nazwie")
            Text("Open Food Facts", style = MaterialTheme.typography.titleLarge, color = BioTokens.DataBlue)
            Text("Do wyszukiwarki trafia nazwa produktu. Wybrany wynik można dodać do bazy jako produkt do potwierdzenia.",
                style = MaterialTheme.typography.bodyMedium)
            if (online == null) Text("Brak decyzji. Przy pierwszym wyszukiwaniu pojawi się pytanie.",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            Column(Modifier.selectableGroup()) {
                SearchOption("Zezwalaj na wyszukiwanie online", online == true) { productSearch.setEnabled(true) }
                SearchOption("Wyłącz wyszukiwanie online", online == false) { productSearch.setEnabled(false) }
            }
        }
    }
    if (sex != null) SettingsDisclosure("Mikroelementy w Diecie", "Wybór wyróżnionych składników") {
        MicroHighlightSettings(app.microHighlight, sex)
    }
    SettingsDisclosure("Dziennik poprawek", "Statystyki rozpoznawania, eksport i usuwanie") {
        QualitySettings(onCleared = { revision++ })
    }
}

@Composable
private fun SearchOption(label: String, selected: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = BioTokens.MinTouch)
        .selectable(selected, role = Role.RadioButton, onClick = choose),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RadioButton(selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
