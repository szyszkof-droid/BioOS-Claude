package com.bioos.ui.newui

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bioos.data.export.AutomaticDatabaseBackup
import com.bioos.data.export.RotatingDatabaseCopies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun AutomaticBackupCard() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(AutomaticDatabaseBackup.PREFS, Context.MODE_PRIVATE) }
    var state by remember { mutableStateOf(prefs.all) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> state = prefs.all }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val folder = (state["folder"] as? String)?.let(Uri::parse)
    val enabled = state["generation"] != null
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun configure(uri: Uri?, on: Boolean, grant: Boolean = false) {
        busy = true
        failure = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { AutomaticDatabaseBackup.configure(context, uri, on, grant) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = true }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) configure(uri, enabled, grant = true)
    }
    BioCard {
        BioSectionLabel("Harmonogram kopii")
        Text("Automatyczna kopia SQLite", style = MaterialTheme.typography.titleLarge)
        Text("Codziennie od 04:00, podczas ładowania i bezczynności telefonu.", color = BioTokens.TextSecondary)
        Text(BACKUP_SCOPE, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        Text("Folder · ${state["label"] ?: "—"}")
        BioButton(if (folder == null) "Wybierz folder kopii" else "Zmień folder kopii", {
            picker.launch(folder ?: DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"))
        }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = !busy)
        Text("W folderze pozostaje ${RotatingDatabaseCopies.KEEP} najnowszych kopii automatycznych. Pliki zapisane ręcznie pozostają poza rotacją.",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        val due = (state["due"] as? String)?.let(LocalDate::parse)
        if (enabled && due != null) Text("Zaplanowano od " + due.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) + " · 04:00", color = BioTokens.Accent)
        val last = (state["last"] as? Long)?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")) } ?: "—"
        Text("Ostatnia kopia automatyczna · $last")
        (state["error"] as? String)?.let { Text("! $it", color = BioTokens.Warn) }
        if (failure) Text("! Nie zapisano ustawień. Sprawdź dostęp do wybranego folderu.", color = BioTokens.Warn)
        if (folder == null) {
            Text("Najpierw wybierz folder kopii powyżej, aby włączyć kopie automatyczne.",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        }
        BioButton(if (enabled) "Wyłącz kopie automatyczne" else "Włącz kopie automatyczne", { configure(folder, !enabled) },
            Modifier.fillMaxWidth(), kind = if (enabled) BioButtonKind.OUTLINED else BioButtonKind.PRIMARY, enabled = folder != null && !busy)
    }
}
