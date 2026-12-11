package com.bioos.ui.quality

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.domain.quality.DefaultSuggestion
import com.bioos.domain.quality.QualityStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Tekst odsetka pewnych zmienionych przez użytkownika (null = brak danych, nigdy „0%”). */
fun changedShareText(s: QualityStats): String = s.changedShare30d?.let { "${"%.0f".format(it * 100)}% (zmienione ${s.sureChanged30d}, zatwierdzone bez zmian ${s.confirmedUnchanged30d})" } ?: "brak danych (jeszcze żadnych poprawek ani zatwierdzeń w ostatnich 30 dniach)"

/** Ustawienia → „Jakość rozpoznawania”: statystyki z lokalnego dziennika poprawek (dane z Twojego użycia, tylko na tym telefonie). */
@Composable
fun QualitySettings(onCleared: () -> Unit = {}) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<Result<QualityStats>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    fun reload() { scope.launch { val r = runCatching { app.correctionLog.stats() }; withContext(Dispatchers.Main) { stats = r } } }
    LaunchedEffect(Unit) { reload() }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Jakość rozpoznawania", style = MaterialTheme.typography.titleMedium)
        Text("To dane z TWOJEGO użycia: dziennik poprawek (gdy zmieniasz, usuwasz lub pomijasz przypisanie produktu) zapisany tylko na tym telefonie, bez dźwięku i bez danych zdrowotnych. Przechowywany 12 miesięcy; nigdzie nie jest wysyłany.", style = MaterialTheme.typography.bodySmall)
        val s = stats?.getOrNull()
        if (stats?.isFailure == true) {
            Text("! Nie udało się wczytać dziennika.", color = MaterialTheme.colorScheme.error)
            TextButton(onClick = ::reload) { Text("Ponów odczyt") }
        } else if (s == null) Text("Wczytywanie…", style = MaterialTheme.typography.bodySmall) else {
            Text("Zdarzeń w dzienniku: ${s.totalEvents} (ostatnie 30 dni: ${s.events30d})", style = MaterialTheme.typography.bodyMedium)
            Text("Pewne dopasowania zmienione przez Ciebie (30 dni): ${changedShareText(s)}", style = MaterialTheme.typography.bodyMedium)
            if (s.byRisk.isNotEmpty()) Text("Kategorie: " + s.byRisk.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key.label} ${it.value}" }, style = MaterialTheme.typography.bodySmall)
            if (s.topPhrases.isNotEmpty()) {
                Text("Najczęściej poprawiane frazy:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                s.topPhrases.forEach { Text("• ${it.phrase} (${it.count}×)", style = MaterialTheme.typography.bodySmall) }
            } else Text("Brak poprawek — jeszcze nie ma czego pokazać.", style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch {
                    message = runCatching {
                        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "backup").also { it.mkdirs() }
                        val f = File(dir, "dziennik_poprawek_${System.currentTimeMillis()}.json"); f.writeText(app.correctionLog.exportJson(), Charsets.UTF_8)
                        "Wyeksportowano do: ${f.absolutePath}"
                    }.getOrElse { "Nie udało się wyeksportować: ${it.message}" }
                }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Eksportuj dziennik") }
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń dziennik") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, title = { Text("Usunąć dziennik poprawek?") },
        text = { Text("Zostaną usunięte wszystkie zdarzenia i liczniki. Zapamiętane domyślne wybory zostają. Tej operacji nie można cofnąć.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; scope.launch { app.correctionLog.clearAll(); withContext(Dispatchers.Main) { message = "Dziennik usunięty."; onCleared(); reload() } } }) { Text("Usuń dziennik") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Anuluj") }}
    )
}

/** Ustawienia → „Moje domyślne”: propozycje z dziennika (fraza poprawiona ≥ 2 razy na ten sam produkt) — zawsze po JAWNEJ decyzji; składniki o dużym wpływie (olej, masło, ser, mąka, cukier) z dodatkowym potwierdzeniem. */
@Composable
fun DefaultSuggestionsSettings(revision: Int = 0, redesigned: Boolean = false, onAccepted: () -> Unit = {}) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    var refresh by remember { mutableStateOf(0) }
    var result by remember(revision, refresh) { mutableStateOf<Result<List<DefaultSuggestion>>?>(null) }
    var pending by remember { mutableStateOf<DefaultSuggestion?>(null) }
    LaunchedEffect(revision, refresh) {
        val r = runCatching { app.correctionLog.suggestions(app.choiceMemory.all().map { it.phraseKey }.toSet()) }
        withContext(Dispatchers.Main) { result = r } // zapis na wątku głównym (patrz AppInterfaceSettings)
    }
    fun accept(s: DefaultSuggestion) {
        if (app.choiceMemory.remember(s.phrase, s.productRef, s.productName, explicit = true)) {
            refresh++
            onAccepted()
        }
    }
    val items = result?.getOrNull().orEmpty()
    if (redesigned && items.isEmpty()) {
        Text(when {
            result == null -> "Wczytywanie propozycji…"
            result?.isFailure == true -> "! Nie udało się wczytać propozycji."
            else -> "Propozycja pojawi się po co najmniej dwóch poprawkach tej samej frazy na ten sam produkt."
        }, style = MaterialTheme.typography.bodySmall)
        if (result?.isFailure == true) TextButton(onClick = { refresh++ }) { Text("Ponów odczyt propozycji") }
    }

    if (items.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Propozycje z dziennika poprawek", style = MaterialTheme.typography.titleMedium)
        Text("Po co najmniej dwóch poprawkach tej samej frazy można zapisać produkt jako domyślny.", style = MaterialTheme.typography.bodySmall)
        items.forEach { s ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("„${s.phrase}” → ${s.productName} (${s.count}×)", style = MaterialTheme.typography.bodyMedium)
                if (s.highImpact) Text("! Składnik o dużym wpływie na kalorie wymaga dodatkowego potwierdzenia.", style = MaterialTheme.typography.labelSmall, color = if (redesigned) com.bioos.ui.newui.BioTokens.Warn else MaterialTheme.colorScheme.error)
                val choose = { if (s.highImpact) pending = s else accept(s) }
                if (redesigned) com.bioos.ui.newui.BioButton("Zapamiętaj jako domyślne", choose, Modifier.fillMaxWidth())
                else Button(onClick = choose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Zapamiętaj jako domyślne") }
            }
        }
    }
    pending?.let { s ->
        AlertDialog(
            onDismissRequest = { pending = null }, title = { Text("Domyślny wybór dla „${s.phrase}”") },
            text = { Text("To składnik o dużym wpływie na kalorie. Czy na pewno ustawić „${s.productName}” jako domyślny produkt dla frazy „${s.phrase}”? Zawsze zobaczysz oznaczenie „twoje domyślne” i będziesz mógł to zmienić.") },
            confirmButton = { TextButton(onClick = { val x = s; pending = null; accept(x) }) { Text("Tak, ustaw jako domyślny") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Anuluj") } }
        )
    }
}
