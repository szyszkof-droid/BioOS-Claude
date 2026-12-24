package com.bioos.ui.about

import com.bioos.ui.rememberLoadedState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.bioos.BuildConfig
import com.bioos.data.db.BIO_DB_VERSION

/** Dane identyfikujące zainstalowany build — żeby wiedzieć, czy na telefonie jest aktualna wersja. */
data class BuildInfo(val versionName: String, val commit: String, val builtAt: String, val dbVersion: Int) {
    /** Jednolinijkowy opis do kopiowania w zgłoszeniach: „5.0.0 • a1b2c3d • 2026-11-17 19:30 • baza v23”. */
    fun oneLine() = "$versionName • $commit • $builtAt • baza v$dbVersion"

    companion object {
        fun current() = BuildInfo(BuildConfig.VERSION_NAME, BuildConfig.GIT_HASH, BuildConfig.BUILD_DATE, BIO_DB_VERSION)
    }
}

@Composable
fun AboutSection(info: BuildInfo = BuildInfo.current()) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("O aplikacji", style = MaterialTheme.typography.titleMedium)
        Text("Build: ${info.builtAt} • ${info.commit}", style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Text("Wersja: ${info.versionName}")
        Text("Commit: ${info.commit}" + if (info.commit.endsWith("+zmiany")) " (build z niezacommitowanymi zmianami)" else "")
        Text("Data budowy: ${info.builtAt}")
        Text("Schemat bazy: v${info.dbVersion}", style = MaterialTheme.typography.bodySmall)
        DataAttributions()
        LegacyExportNote()
        OffAttribution()
        LabelEvalSection()
        RecipeEvalSection()
    }
}

@Composable
internal fun DataAttributions() {
    Text("Fleksja polska: PoliMorf / Morfologik (BSD 2-clause, © 2016 Marcin Miłkowski). Dane produktów: Open Food Facts (ODbL), USDA FoodData Central.", style = MaterialTheme.typography.bodySmall)
    Text("Matvaretabellen: The Norwegian Food Composition Table 2026. The Norwegian Food Safety Authority. www.matvaretabellen.no. Licencja CC BY 4.0, wersja 2026 (pobrane 20.11.2026), https://www.matvaretabellen.no/. Dane mogą zawierać błędy. CIQUAL 2020 (ANSES, Zenodo 10.5281/zenodo.4770202, CC BY 4.0): wartości odżywcze surowców; pełne noty w MATVARE_NOTICE.txt i CIQUAL_NOTICE.txt.", style = MaterialTheme.typography.bodySmall)
    Text("USDA FoodData Central (SR Legacy, domena publiczna, CC0 1.0): ${com.bioos.domain.products.UsdaAsset.ATTRIBUTION}.", style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun LegacyExportNote() {
    val legacy = androidx.compose.ui.platform.LocalContext.current.let { com.bioos.data.db.LegacyChatExport.result(it) }
    if (legacy != null) Text("Stary czat (moduł usunięty): wątek (${legacy.first} wiadomości) zapisano do pliku JSON: ${legacy.second}", style = MaterialTheme.typography.bodySmall)
}

/** Opis zrzutu Open Food Facts do pokazania w „O aplikacji” (czysta funkcja — testowalna): data, commit zrzutu i liczby; brak metadanych = jawna informacja. */
fun offSnapshotText(meta: Map<String, String>): String {
    val date = meta["snapshot_date"]
    if (date.isNullOrBlank()) return "Baza produktów z Polski (Open Food Facts): brak informacji o dacie zrzutu (plik sprzed wersji v3 albo baza jeszcze niezaimportowana)."
    val commit = meta["hf_commit"].orEmpty().ifBlank { "—" }.take(8)
    val ok = meta["products_ok"]?.toIntOrNull()
    val dq = meta["products_dq"]?.toIntOrNull()
    val inc = meta["products_inconsistent"]?.toIntOrNull()
    val warned = if (dq != null && inc != null) (dq + inc).toString() else "—"
    val counts = " W bazie: ${ok ?: "—"} produktów OK, $warned z ostrzeżeniem „${com.bioos.domain.products.DataQuality.NOTE_OFF_FLAGGED}”."
    return "Baza produktów z Polski (Open Food Facts): zrzut z $date, commit zrzutu $commit (Hugging Face openfoodfacts/product-database).$counts"
}

/** Opis zrzutu OFF w formacie polskim dd.MM.yyyy wraz z wyjaśnieniem różnicy względem cotygodniowych paczek delta. */
fun offSnapshotDisplayText(meta: Map<String, String>, liveCount: Int? = null): String {
    val date = meta["snapshot_date"]
    if (date.isNullOrBlank()) return "Baza produktów z Polski (Open Food Facts): brak informacji o dacie zrzutu (plik sprzed wersji v3 albo baza jeszcze niezaimportowana)."
    val formattedDate = com.bioos.domain.format.PolishDates.formatDayKey(date)
    val commit = meta["hf_commit"].orEmpty().ifBlank { "—" }.take(8)
    val ok = meta["products_ok"]?.toIntOrNull()
    val dq = meta["products_dq"]?.toIntOrNull()
    val inc = meta["products_inconsistent"]?.toIntOrNull()
    val warnedInt = if (dq != null && inc != null) dq + inc else null
    val baseTotal = if (ok != null && warnedInt != null) ok + warnedInt else null
    val warned = warnedInt?.toString() ?: "—"
    val counts = " W zrzucie bazowym: ${ok ?: "—"} produktów OK, $warned z ostrzeżeniem „${com.bioos.domain.products.DataQuality.NOTE_OFF_FLAGGED}”" +
        (baseTotal?.let { " (razem $it)." } ?: ".")
    val deltaNote = if (liveCount != null && baseTotal != null && liveCount != baseTotal) {
        " Aktualnie w bazie na telefonie: $liveCount (uwzględnia cotygodniowe paczki zmian delta OFF)."
    } else ""
    return "Baza produktów z Polski (Open Food Facts): zrzut bazowy z $formattedDate, commit $commit (Hugging Face openfoodfacts/product-database).$counts$deltaNote"
}

@Composable
fun OffAttribution() {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.bioos.BioOsApp
    val liveCount = if (app != null) app.communityImport.count.collectAsState().value else null
    val meta by rememberLoadedState(emptyMap<String, String>(), app) {
        runCatching {
            app?.let { a -> com.bioos.data.products.CommunityImportService.OFF_META_KEYS.associateWith { k -> a.communityImport.store0.meta("off.$k").orEmpty() }.filterValues { it.isNotEmpty() } }.orEmpty()
        }.getOrDefault(emptyMap())
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Open Food Facts", style = MaterialTheme.typography.labelMedium)
        Text(com.bioos.data.products.CommunityImportService.ATTRIBUTION, style = MaterialTheme.typography.bodySmall)
        Text(offSnapshotDisplayText(meta, liveCount), style = MaterialTheme.typography.bodySmall)
    }
}

/** Ocena importu przepisów na fiksturach z telefonu (tools/recipe-eval/README.md): wybrane modele z Twojej listy, raport trafności, kosztu i składników spoza tekstu. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RecipeEvalSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as com.bioos.BioOsApp
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val cfg by app.configRepository.config.collectAsState()
    val models = cfg.modelsFor(cfg.aiProvider)
    var chosen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(setOf<String>()) }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var report by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Test importu przepisów (dla developera)", style = MaterialTheme.typography.labelMedium)
        Text("Wysyła fikstury z folderu recipe-eval do wybranych modeli (${cfg.aiProvider.displayName}; płatne wywołania z Twojego klucza) i liczy trafność, składniki spoza tekstu, przeliczenia i koszt.", style = MaterialTheme.typography.bodySmall)
        if (models.isEmpty()) Text("Lista modeli jest pusta — dodaj modele w Ustawieniach.", style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            models.forEach { m -> androidx.compose.material3.FilterChip(selected = m in chosen, onClick = { chosen = if (m in chosen) chosen - m else chosen + m }, label = { Text(m) }) }
        }
        androidx.compose.material3.OutlinedButton(
            onClick = {
                busy = "start"
                scope.launch {
                    report = runCatching { com.bioos.data.dishes.RecipeEvalRunner(context, app.aiBridge, app.configRepository).run(models.filter { it in chosen }) { busy = it } }.getOrElse { "Błąd: ${it.message}" }
                    busy = null
                }
            },
            enabled = busy == null && chosen.isNotEmpty(), modifier = androidx.compose.ui.Modifier.heightIn(min = 48.dp)
        ) { Text(busy?.let { "Importuję… $it" } ?: "Uruchom test importu przepisów (${chosen.size} mod.)") }
        report?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Ręczny test odczytu etykiet na zdjęciach z folderu na telefonie (patrz tools/label-eval/README.md); wynik także w pliku label-eval-report.txt. */
@Composable
fun LabelEvalSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var report by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Test odczytu etykiet (dla developera)", style = MaterialTheme.typography.labelMedium)
        Text("Czyta zdjęcia z folderu label-eval w pamięci aplikacji (lokalny OCR, bez AI, nic nie jest wysyłane) i liczy skuteczność per pole.", style = MaterialTheme.typography.bodySmall)
        androidx.compose.material3.OutlinedButton(
            onClick = { busy = "start"; scope.launch { report = runCatching { com.bioos.data.products.LabelEvalRunner(context).run { busy = it } }.getOrElse { "Błąd: ${it.message}" }; busy = null } },
            enabled = busy == null, modifier = androidx.compose.ui.Modifier.heightIn(min = 48.dp)
        ) { Text(busy?.let { "Czytam… $it" } ?: "Uruchom test odczytu etykiet") }
        report?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
