package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bioos.domain.micro.ProductsFile

@Composable
internal fun ProductBackupOverview(enabled: Boolean, onExport: () -> Unit, onImport: () -> Unit) {
    BioCard {
        BioSectionLabel("Zakres kopii")
        Text("Produkty, dania i przepisy", style = MaterialTheme.typography.headlineSmall)
        Text("Plik zawiera produkty z ich wartościami odżywczymi, źródłem i pewnością mikroelementów oraz dania i przepisy ze składnikami z bazy produktów.",
            style = MaterialTheme.typography.bodyMedium)
        Text("Licencje w pliku: Open Food Facts (ODbL), USDA FoodData Central (domena publiczna), Matvaretabellen 2026 (CC BY 4.0) i CIQUAL 2020 (CC BY 4.0).",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    }
    BioCard {
        BioSectionLabel("Eksport")
        Text("Zapis do pliku", style = MaterialTheme.typography.titleLarge)
        Text("Do wyboru JSON lub plik szyfrowany. Miejsce zapisu wskazuje się w systemowym oknie Androida.",
            style = MaterialTheme.typography.bodyMedium)
        BioButton("Eksportuj bazę produktów", onExport, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = enabled)
    }
    BioCard {
        BioSectionLabel("Import")
        Text("Scalanie z obecną bazą", style = MaterialTheme.typography.titleLarge)
        Text("Nowe produkty są dodawane. Przy zgodnym kodzie kreskowym lub nazwie i marce uzupełniane są brakujące mikroelementy lub wartości z lepszego źródła. Dania o tej samej nazwie są pomijane.",
            style = MaterialTheme.typography.bodyMedium)
        BioButton("Importuj bazę produktów", onImport, Modifier.fillMaxWidth().padding(top = 8.dp),
            kind = BioButtonKind.OUTLINED, enabled = enabled)
    }
}

@Composable
internal fun ProductExportForm(onSave: (String?) -> Unit, onCancel: () -> Unit) {
    var encrypted by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    BioCard {
        BioSectionLabel("Eksport bazy produktów")
        Text("Format pliku", style = MaterialTheme.typography.titleLarge)
        Column(Modifier.selectableGroup()) {
            FormatOption("JSON · .json", "Czytelny plik BioOS v${ProductsFile.SCHEMA_VERSION}", !encrypted) {
                encrypted = false
                password = ""
            }
            FormatOption("Plik szyfrowany · .bioosenc", "Hasło i szyfrowanie AES-256", encrypted) { encrypted = true }
        }
        if (encrypted) {
            BackupPasswordField(password) { password = it }
            Text("! Hasło jest potrzebne do importu. Odzyskanie go jest niemożliwe.", color = BioTokens.Warn,
                style = MaterialTheme.typography.bodySmall)
        }
        BioButton("Wybierz miejsce zapisu", { onSave(if (encrypted) password else null) },
            Modifier.fillMaxWidth().padding(top = 8.dp), enabled = !encrypted || password.isNotEmpty())
        BioButton("Anuluj", onCancel, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
    }
}

@Composable
private fun FormatOption(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        }
    }
}

@Composable
private fun BackupPasswordField(password: String, onChange: (String) -> Unit) {
    OutlinedTextField(password, onChange, Modifier.fillMaxWidth(), label = { Text("Hasło") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}

@Composable
internal fun ProductImportPassword(message: String?, onImport: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    BioCard {
        BioSectionLabel("Import bazy produktów")
        Text("Plik jest zaszyfrowany", style = MaterialTheme.typography.titleLarge)
        BackupPasswordField(password) { password = it }
        if (message != null) Text("! $message", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = BioTokens.Warn)
        BioButton("Importuj", { onImport(password); password = "" }, Modifier.fillMaxWidth().padding(top = 8.dp),
            enabled = password.isNotEmpty())
        BioButton("Anuluj", onCancel, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
    }
}

@Composable
internal fun ProductBackupResult(busy: String?, message: String?) {
    val detail = busy ?: message ?: return
    BioCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        BioSectionLabel(if (busy != null) "Operacja w toku" else "Wynik operacji")
        Text(detail)
        if (busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
