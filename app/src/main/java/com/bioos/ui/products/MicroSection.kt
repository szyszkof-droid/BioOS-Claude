package com.bioos.ui.products

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bioos.data.products.ProductsUiState
import com.bioos.data.products.ProductsViewModel
import com.bioos.ui.newui.ProductBackupOverview
import com.bioos.ui.newui.ProductBackupResult
import com.bioos.ui.newui.ProductExportForm
import com.bioos.ui.newui.ProductImportPassword
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sekcja ekranu Produkty: uzupełnianie mikroelementów (szacunek kosztu, limit dzienny, anulowanie) oraz eksport/import „Baza produktów”. */
@Composable
fun MicroAndBackupSection(vm: ProductsViewModel, ui: ProductsUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Mikroelementy i kopia bazy produktów", style = MaterialTheme.typography.titleMedium)
        if (vm.microAvailable) {
            val progress = ui.microProgress
            if (progress != null) {
                val (d, t) = progress
                Text("Uzupełniam mikro: $d z $t produktów…", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { if (t == 0) 0f else d.toFloat() / t }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = vm::cancelMicroFill, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Anuluj") }
            } else {
                OutlinedButton(onClick = vm::openMicroDialog, enabled = ui.busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Uzupełnij mikro moich produktów") }
            }
            Text(
                "Kolejność: Open Food Facts (gdy jest kod kreskowy i internet włączony) → USDA z najbliższej kategorii („z kategorii”) → szacunek AI tylko dla produktów o dobrze znanym profilu " +
                    "(oznaczony „!”, niska pewność nie jest zapisywana) → puste. Do AI idzie wyłącznie nazwa i marka produktu. Ręcznych i lepszych danych nic nie nadpisuje.",
                style = MaterialTheme.typography.labelSmall
            )
        }
        OutlinedButton(onClick = vm::runAudit, enabled = ui.busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Przegląd bazy produktów") }
        Text(
            "Szuka produktów o nazwie z „lub / albo” (to dwa różne produkty) oraz niepotwierdzonych szacunków AI, które przesłaniają lepsze dane (USDA, baza PL). Nic nie jest usuwane bez Twojego kliknięcia.",
            style = MaterialTheme.typography.labelSmall
        )
        if (vm.backupAvailable) ProductBackupControls(vm, ui)
    }

    ui.audit?.let { found ->
        AlertDialog(
            onDismissRequest = vm::closeAudit,
            title = { Text(if (found.isEmpty()) "Przegląd bazy" else "Przegląd bazy: ${found.size}") },
            text = {
                if (found.isEmpty()) Text("Nic do poprawy: brak nazw z alternatywami i szacunków AI przesłaniających lepsze dane.")
                else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    found.forEach { f ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(f.product.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(f.kind.label, style = MaterialTheme.typography.labelMedium)
                            Text(f.reason, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { vm.deleteAudited(f.product) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń ten produkt") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = vm::closeAudit) { Text("Zamknij") } }
        )
    }

    ui.microEstimate?.let { e ->
        AlertDialog(
            onDismissRequest = vm::closeMicroDialog,
            title = { Text("Uzupełnić mikro?") },
            text = {
                Text(
                    if (e.products == 0) "Wszystkie produkty mają komplet mikro albo były już próbowane — nic do zrobienia."
                    else "Produktów do uzupełnienia: ${e.products}.\nZapytań do AI: do ${e.aiQueries} (po jednym na produkt), ok. ${e.approxTokens} tokenów łącznie.\n" +
                        "Dzienny limit zapytań AI: ${e.dailyLimit}, dziś zostało: ${e.remainingToday}. Po limicie reszta czeka do jutra.\n" +
                        "Koszt zależy od wybranego w Ustawieniach modelu i dostawcy — aplikacja nie zna cennika. Do AI idzie tylko nazwa i marka. Możesz anulować w każdej chwili."
                )
            },
            confirmButton = { if (e.products > 0) TextButton(onClick = vm::startMicroFill) { Text("Start") } else TextButton(onClick = vm::closeMicroDialog) { Text("OK") } },
            dismissButton = { if (e.products > 0) TextButton(onClick = vm::closeMicroDialog) { Text("Anuluj") } }
        )
    }
}

@Composable
internal fun ProductBackupControls(vm: ProductsViewModel, ui: ProductsUiState, inlinePrompt: Boolean = false) {
    val context = LocalContext.current
    var exportDialog by if (inlinePrompt) androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        else remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var encryptedExport by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Boolean?>(null) }
    var pendingPassword by remember { mutableStateOf<String?>(null) }
    var importPassword by remember { mutableStateOf("") }

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val pw = pendingPassword; pendingPassword = null
        val encrypted = encryptedExport
        encryptedExport = null
        if (uri == null) { vm.showMessage("Eksport anulowany — nic nie zapisano."); return@rememberLauncherForActivityResult }
        if (encrypted == null || (encrypted && pw == null)) {
            vm.showMessage("Przerwano eksport. Wybierz ponownie format kopii i plik.")
            return@rememberLauncherForActivityResult
        }
        vm.exportProducts(pw) { bytes ->
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }
            }
        }
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.importProducts({ withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } } } }, null)
    }

    fun saveAs(password: String?) {
        exportDialog = false
        pendingPassword = password
        encryptedExport = password != null
        exportPassword = ""
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        createDoc.launch("bioos_produkty_$stamp" + if (password != null) ".bioosenc" else ".json")
    }
    if (inlinePrompt) {
        when {
            ui.askImportPassword -> {
                val cancel = { vm.cancelImportPassword(); vm.dismissMessage() }
                androidx.activity.compose.BackHandler(onBack = cancel)
                ProductImportPassword(ui.message, { vm.importProducts({ Result.success(ByteArray(0)) }, it) }, cancel)
            }
            exportDialog -> {
                val cancel = { exportDialog = false }
                androidx.activity.compose.BackHandler(onBack = cancel)
                ProductExportForm(::saveAs, cancel)
            }
            else -> {
                ProductBackupResult(ui.busy, ui.message)
                ProductBackupOverview(enabled = ui.busy == null,
                    onExport = { vm.dismissMessage(); exportDialog = true },
                    onImport = { vm.dismissMessage(); openDoc.launch(arrayOf("*/*")) })
            }
        }
        return
    }
    OutlinedButton(onClick = { exportPassword = ""; exportDialog = true }, enabled = ui.busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Eksportuj bazę produktów") }
    OutlinedButton(onClick = { openDoc.launch(arrayOf("*/*")) }, enabled = ui.busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Importuj bazę produktów") }
    Text(
        "Plik zawiera produkty (własne, z internetu, uzupełnione), Twoje dania i przepisy, wartości, źródło i pewność każdego mikroelementu oraz licencje danych " +
            "(Open Food Facts: ODbL, USDA FoodData Central: domena publiczna). Import tylko dodaje i uzupełnia — istniejących danych lepszej jakości nie nadpisuje.",
        style = MaterialTheme.typography.labelSmall
    )

    if (exportDialog) {
        AlertDialog(
            onDismissRequest = { exportDialog = false },
            title = { Text("Eksport bazy produktów") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Zwykły plik JSON albo zaszyfrowany za pomocą hasła (AES-256). Hasła nie da się odzyskać — bez niego plik będzie nie do odczytania. Zostaw puste, żeby zapisać zwykły plik.")
                    OutlinedTextField(
                        value = exportPassword, onValueChange = { exportPassword = it }, label = { Text("Hasło (opcjonalnie)") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
            },
            confirmButton = {
                Button(onClick = { saveAs(exportPassword.takeIf { it.isNotEmpty() }) }) { Text("Zapisz plik") }
            },
            dismissButton = { TextButton(onClick = { exportDialog = false }) { Text("Anuluj") } }
        )
    }

    if (ui.askImportPassword) {
        AlertDialog(
            onDismissRequest = vm::cancelImportPassword,
            title = { Text("Plik jest zaszyfrowany") },
            text = {
                OutlinedTextField(
                    value = importPassword, onValueChange = { importPassword = it }, label = { Text("Hasło") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
            },
            confirmButton = { Button(onClick = { val pw = importPassword; importPassword = ""; vm.importProducts({ Result.success(ByteArray(0)) }, pw) }) { Text("Importuj") } },
            dismissButton = { TextButton(onClick = { importPassword = ""; vm.cancelImportPassword() }) { Text("Anuluj") } }
        )
    }
}

