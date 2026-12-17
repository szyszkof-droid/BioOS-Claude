package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.*
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.config.UserProfileConfig
import com.bioos.ui.ai.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiSettingsScreen(config: UserProfileConfig, repo: ConfigRepository) {
    val provider = config.aiProvider
    val bridge = remember(repo) { AiBridge.create(repo) }
    val keys = remember(repo) { mutableStateMapOf<AiProvider, String>().apply {
        AiProvider.entries.forEach { put(it, repo.getApiKey(it)) }
    } }
    val primaryKey = keys.getValue(provider)
    val model = config.modelFor(provider)
    var disclosure by rememberSaveable { mutableStateOf(false) }
    BioCard {
        BioSectionLabel("Aktywny dostawca")
        Text(provider.displayName, style = MaterialTheme.typography.headlineSmall)
        Text("Model czatu: ${model.ifBlank { "—" }}", style = MaterialTheme.typography.bodyMedium)
        Text(if (primaryKey.isBlank()) "! Brak klucza dostawcy" else "Klucz API zapisany",
            color = if (primaryKey.isBlank()) BioTokens.Warn else BioTokens.TextSecondary)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiProvider.entries.forEach { p ->
                FilterChip(selected = p == provider, onClick = { repo.updateConfig(repo.config.value.copy(aiProvider = p)) },
                    label = { Text(p.displayName) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = BioTokens.AccentContainer,
                        selectedLabelColor = BioTokens.Accent, labelColor = BioTokens.TextSecondary))
            }
        }
    }
    BioCard {
        BioSectionLabel("Prywatność")
        Text("W Trenerze AI przed wysłaniem można przejrzeć i edytować dane. W Kuchni i Diecie zakres zależy od użytej funkcji.")
        if (provider != AiProvider.GROQ && keys.getValue(AiProvider.GROQ).isNotBlank()) {
            Text("! Zapisany jest klucz zapasowy Groq. W razie błędu głównego dostawcy to samo zapytanie może trafić do Groq.",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
        }
        BioButton(if (disclosure) "Ukryj zakres danych" else "Jakie dane idą do AI?", { disclosure = !disclosure },
            Modifier.fillMaxWidth().padding(top = 8.dp), kind = BioButtonKind.OUTLINED)
    }
    if (disclosure) AiDataDisclosure(config, primaryKey.isNotBlank(), keys.getValue(AiProvider.GROQ).isNotBlank())

    key(provider) {
        fun storeKey(p: AiProvider, value: String) {
            repo.saveApiKey(p, value)
            keys[p] = value
        }
        BioCard {
            BioSectionLabel("Klucze API")
            Text("Klucze są zapisywane w zaszyfrowanym magazynie na telefonie.", style = MaterialTheme.typography.bodySmall)
            KeyEditor(provider, "Klucz dostawcy", primaryKey, ::storeKey)
            if (provider != AiProvider.GROQ) KeyEditor(AiProvider.GROQ, "Klucz zapasowy Groq", keys.getValue(AiProvider.GROQ), ::storeKey)
        }
        BioCard {
            BioSectionLabel("Czat i analiza")
            ModelListEditor(provider.displayName, config.modelsFor(provider), model,
                onVoiceModelEntered = { name ->
                    val base = repo.config.value
                    val list = base.voiceModelsFor(provider)
                    if (list.none { it.equals(name, true) }) repo.saveModelList(provider, list + name, base.voiceModelFor(provider), voice = true)
                }, onChange = { list, selected -> repo.saveModelList(provider, list, selected) })
            key(primaryKey) {
                CatalogControls(bridge, provider, primaryKey, config.modelsFor(provider), model) { name ->
                    val list = repo.config.value.modelsFor(provider)
                    repo.saveModelList(provider, if (name in list) list else list + name, name)
                }
            }
        }
        BioCard {
            BioSectionLabel("Przepisy")
            RecipeModelPicker(provider.displayName, config.modelsFor(provider), model, config.recipeModelChoice(provider)) { name ->
                val base = repo.config.value
                repo.updateConfig(base.copy(recipeModels = base.recipeModels + (provider to name)))
            }
        }
        BioCard {
            BioSectionLabel("Głos")
            ModelListEditor(provider.displayName, config.voiceModelsFor(provider), config.voiceModelFor(provider),
                voiceList = true, onChange = { list, selected -> repo.saveModelList(provider, list, selected, voice = true) })
        }
        key(primaryKey, model) {
            ConnectionControls(primaryKey.isNotBlank() && model.isNotBlank()) { bridge.testConnection(provider, model, primaryKey) }
        }
    }
}

@Composable
private fun KeyEditor(provider: AiProvider, label: String, value: String, save: (AiProvider, String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var cleaned by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var clearFromEmptyField by remember { mutableStateOf(false) }
    var keyBeforeEdit by remember(provider, label) { mutableStateOf(value) }
    fun cancelClear() {
        val shouldRestore = clearFromEmptyField
        confirmClear = false
        clearFromEmptyField = false
        if (shouldRestore && keyBeforeEdit.isNotBlank() && value != keyBeforeEdit) {
            save(provider, keyBeforeEdit)
        }
    }
    BioButton(if (editing) "Zamknij · $label" else "Edytuj · $label", {
        if (!editing) keyBeforeEdit = value
        editing = !editing
        cleaned = false
    }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
    if (editing) {
        var visible by remember { mutableStateOf(false) }
        OutlinedTextField(value, { raw ->
            val key = ApiKeyCheck.clean(raw)
            cleaned = key != raw
            if (key.isEmpty() && (value.isNotBlank() || keyBeforeEdit.isNotBlank())) {
                clearFromEmptyField = true
                confirmClear = true
            } else {
                if (key.isNotBlank() && !keyBeforeEdit.contains(key)) keyBeforeEdit = key
                save(provider, key)
            }
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "Ukryj" else "Pokaż") } },
            supportingText = { Text("Nowy klucz zapisuje się od razu. Wyczyszczenie zapisanego klucza wymaga potwierdzenia.") })
        if (cleaned) Text("Usunięto odstępy z klucza.", style = MaterialTheme.typography.bodySmall)
        ApiKeyCheck.warning(provider, value)?.let { Text("! $it", color = BioTokens.Warn, style = MaterialTheme.typography.bodySmall) }
        if (value.isNotBlank()) {
            BioButton("Usuń zapisany klucz", { clearFromEmptyField = false; confirmClear = true }, Modifier.fillMaxWidth(), kind = BioButtonKind.DANGER)
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = ::cancelClear,
            title = { Text("Usunąć zapisany klucz API?") },
            text = { Text("Usunięcie klucza dla ${provider.displayName} wyłączy funkcje AI korzystające z tego dostawcy do czasu wpisania nowego klucza.") },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = BioTokens.Danger),
                    onClick = { confirmClear = false; clearFromEmptyField = false; keyBeforeEdit = ""; save(provider, "") }
                ) { Text("Usuń klucz") }
            },
            dismissButton = {
                TextButton(onClick = ::cancelClear) { Text("Anuluj") }
            }
        )
    }
}

@Composable
private fun CatalogControls(bridge: AiBridge, provider: AiProvider, apiKey: String, models: List<String>,
    selected: String, onSelect: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var fetching by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf<ModelCatalog.Fetched?>(null) }
    var report by remember { mutableStateOf<TestReport?>(null) }
    BioButton(if (fetching) "Pobieranie modeli…" else "Pobierz modele z konta", {
        fetching = true
        report = null
        catalog = null
        scope.launch {
            try {
                bridge.fetchModels(provider, apiKey).fold(onSuccess = { catalog = it },
                    onFailure = { report = ConnectionTest.fromError(AiErrorClassifier.classify(it, provider)) })
            } finally { fetching = false }
        }
    }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = apiKey.isNotBlank() && !fetching)
    catalog?.let { FetchedModelsSection(it, models, selected, onSelect) { catalog = null } }
    report?.let { AiReportCard(it) }
}

@Composable
private fun ConnectionControls(ready: Boolean, test: suspend () -> TestReport) {
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<TestReport?>(null) }
    BioCard {
        BioSectionLabel("Diagnostyka")
        Text(if (ready) "Test wysyła krótkie zapytanie tekstowe do wybranego modelu."
            else "Do testu potrzebne są klucz dostawcy i wybrany model tekstowy.", style = MaterialTheme.typography.bodySmall)
        BioButton(if (testing) "Testowanie połączenia…" else "Testuj połączenie", {
            testing = true
            report = null
            scope.launch { try { report = test() } finally { testing = false } }
        }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = ready && !testing)
        report?.let { AiReportCard(it) }
    }
}
