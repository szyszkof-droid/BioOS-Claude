package com.bioos.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
        LabelEvalSection()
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
