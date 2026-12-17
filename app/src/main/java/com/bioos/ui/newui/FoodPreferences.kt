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
    val offCount by app.communityImport.count.collectAsState()
    SettingsDisclosure("Wbudowane bazy referencyjne", "USDA SR Legacy, Matvaretabellen, CIQUAL i OFF PL") {
        val refCounts by produceState<Map<String, Int>?>(null, app) {
            val loaded = runCatching {
                app.loadReferenceCatalog().groupingBy { it.source }.eachCount()
            }.getOrNull()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { value = loaded }
        }
        Text(
            "USDA SR Legacy, Matvaretabellen 2026 i CIQUAL 2020 są wbudowane w aplikację (tylko do odczytu) i działają offline przy rozpoznawaniu składników oraz wyszukiwaniu produktów.",
            style = MaterialTheme.typography.bodySmall,
            color = BioTokens.TextSecondary
        )
        val usda = refCounts?.get(com.bioos.domain.products.ProductSource.USDA)
        val matvare = refCounts?.get(com.bioos.domain.products.ProductSource.MATVARE)
        val ciqual = refCounts?.get(com.bioos.domain.products.ProductSource.CIQUAL)
        Text("USDA FoodData Central (SR Legacy): ${usda?.let { "$it pozycji" } ?: "wczytywanie…"}", style = MaterialTheme.typography.bodySmall)
        Text("Matvaretabellen 2026 (Mattilsynet): ${matvare?.let { "$it pozycji" } ?: "wczytywanie…"}", style = MaterialTheme.typography.bodySmall)
        Text("CIQUAL 2020 (ANSES): ${ciqual?.let { "$it pozycji" } ?: "wczytywanie…"}", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = BioTokens.Outline)
        Text(
            "Pobrana baza społeczności (aktualizowana co tydzień w sieci bez limitu danych):",
            style = MaterialTheme.typography.bodySmall,
            color = BioTokens.TextSecondary
        )
        Text(
            "Polska baza Open Food Facts: " + (offCount?.takeIf { it > 0 }?.let { "$it produktów (offline + cotygodniowe paczki delta)" } ?: "niezaimportowana"),
            style = MaterialTheme.typography.bodySmall
        )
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
