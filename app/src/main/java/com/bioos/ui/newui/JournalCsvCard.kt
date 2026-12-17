package com.bioos.ui.newui

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bioos.BioOsApp
import com.bioos.data.export.JournalCsv
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class CsvStatus(val busy: Boolean = false, val message: String? = null)

internal class JournalCsvModel(application: Application) : AndroidViewModel(application) {
    private val current = MutableStateFlow(CsvStatus())
    val status = current.asStateFlow()

    fun export(kind: JournalCsv, destination: Uri) {
        if (current.value.busy) return
        current.value = CsvStatus(true, "Przygotowywanie pliku CSV…")
        viewModelScope.launch {
            val result = try {
                val rows = withContext(Dispatchers.IO) {
                    val app = getApplication<BioOsApp>()
                    val temp = File.createTempFile("bioos-export-", ".csv", app.cacheDir)
                    try {
                        val count = temp.bufferedWriter(Charsets.UTF_8).use { kind.write(app.database, it) }
                        val output = app.contentResolver.openOutputStream(destination, "wt") ?: throw IOException()
                        output.use { sink -> temp.inputStream().use { it.copyTo(sink) } }
                        count
                    } finally { temp.delete() }
                }
                "Zapisano CSV · ${kind.title} · liczba wierszy: $rows"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "! Eksport nie został ukończony. Sprawdź miejsce zapisu i spróbuj ponownie."
            }
            current.value = CsvStatus(message = result)
        }
    }
}

@Composable
internal fun JournalCsvCard(model: JournalCsvModel) {
    val status by model.status.collectAsState()
    var selected by rememberSaveable { mutableStateOf<JournalCsv?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val kind = selected
        selected = null
        if (uri != null && kind != null) model.export(kind, uri)
    }
    BioCard {
        BioSectionLabel("Eksport tabelaryczny")
        Text("Pliki CSV", style = MaterialTheme.typography.titleLarge)
        JournalCsv.entries.forEach { kind ->
            BioButton(kind.title, { selected = kind; create.launch(kind.datedFileName()) }, Modifier.fillMaxWidth(),
                enabled = !status.busy && selected == null, kind = BioButtonKind.OUTLINED)
        }
        status.message?.let { Text(it, color = if (it.startsWith("!")) BioTokens.Warn else BioTokens.TextSecondary) }
    }
}
