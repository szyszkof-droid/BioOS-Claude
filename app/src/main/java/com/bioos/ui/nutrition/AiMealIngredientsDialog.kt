package com.bioos.ui.nutrition

import com.bioos.domain.kitchen.ProductCatalog
import kotlinx.coroutines.ensureActive
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.lazy.rememberLazyListState
import com.bioos.domain.nutrition.DictationReview
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bioos.BioOsApp
import com.bioos.core.ai.AiBridge
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.nutrition.commitDietMeal
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.products.checkedDietRecord
import com.bioos.domain.products.DietProductConflict
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.ProfileExclusions
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.AmountCorrection
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.EditableMenuIngredient
import com.bioos.ui.newui.BioBottomActionBar
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioCard
import com.bioos.ui.newui.BioChip
import com.bioos.ui.newui.BioChipRow
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import com.bioos.ui.products.ProductPickerBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Edytor składników posiłku z AI (z jadłospisu na cały dzień, z 1 propozycji posiłku albo z istniejącego wpisu AI w dzienniku):
 * pozwala zmieniać opisy/ilości ORAZ podmieniać dowolne konkretne składniki na realne produkty z bazy danych.
 */
@Composable
fun AiMealIngredientsDialog(
    app: BioOsApp,
    todayKey: String,
    mealTitle: String,
    initialIngredientsText: String,
    initialMealTypeId: String?,
    replacingLog: NutritionLogEntity? = null,
    configRepo: ConfigRepository,
    config: UserProfileConfig,
    aiBridge: AiBridge,
    onDismiss: () -> Unit,
    onSaved: (statusMessage: String, updatedIngredientsSummary: String) -> Unit,
    newUi: Boolean = false,
    autoMatchLocal: Boolean = false,
    matchCatalog: ProductCatalog = app.productCatalog
) {
    val scope = rememberCoroutineScope()
    val picker = remember(app, scope) {
        ProductPickerController(app.productCatalog, scope) {
            ProfileExclusions.of((app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile)
        }
    }
    var items by remember(initialIngredientsText, autoMatchLocal) {
        mutableStateOf(
            (if (autoMatchLocal) DietaVoiceMatcher.parseSpeechResult(initialIngredientsText)
            else AiMenuIngredients.splitIngredients(initialIngredientsText)).ifEmpty {
                listOf(EditableMenuIngredient(1, initialIngredientsText.trim(), "100"))
            }
        )
    }
    var acceptedCounts by remember(initialIngredientsText, autoMatchLocal) {
        mutableStateOf(emptyMap<Int, EditableMenuIngredient>(), referentialEqualityPolicy())
    }
    val problems by remember(initialIngredientsText, autoMatchLocal) {
        derivedStateOf { DictationReview.problems(items, acceptedCounts) }
    }
    val originalRows = remember(initialIngredientsText, autoMatchLocal) { items.associateBy { it.id } }
    var suggested by remember(initialIngredientsText) { mutableStateOf<Pair<String, List<EditableMenuIngredient>>?>(null) }
    var initialMatches by remember(initialIngredientsText) { mutableStateOf<List<EditableMenuIngredient>?>(null) }
    var showTranscript by remember(initialIngredientsText, autoMatchLocal) {
        mutableStateOf(autoMatchLocal && com.bioos.domain.kitchen.IngredientDictation.containsPackageMeasure(initialIngredientsText))
    }
    val listState = rememberLazyListState()
    var matchingLocal by remember(initialIngredientsText, autoMatchLocal) { mutableStateOf(autoMatchLocal) }
    LaunchedEffect(initialIngredientsText, autoMatchLocal, matchCatalog) {
        if (!autoMatchLocal) return@LaunchedEffect
        matchingLocal = true
        val initialSnapshot = items
        val exclusions = ProfileExclusions.of(
            (app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile
        )
        val matched = runCatching {
            withContext(Dispatchers.Default) {
                DietaVoiceMatcher.matchSpeechResult(initialIngredientsText, matchCatalog, exclusions, initialSnapshot)
            }
        }.getOrElse { initialSnapshot.map { it.requireScopeChoice() } }
        ensureActive()
        val alternative = runCatching {
            withContext(Dispatchers.Default) {
                val split = DictationReview.propose(initialIngredientsText) ?: return@withContext null
                val first = matched.firstOrNull() ?: return@withContext null
                val cards = listOfNotNull(first.product) + first.localCandidates
                if (cards.any { card -> listOfNotNull(card.name, card.brand, card.polishLabel).any {
                    it.equals(split.fused, ignoreCase = true)
                } }) return@withContext null
                val proposed = DietaVoiceMatcher.matchSpeechResult(split.text, matchCatalog, exclusions)
                if (DictationReview.supports(split, proposed)) split.text to proposed else null
            }
        }.getOrNull()
        ensureActive()
        val original = initialSnapshot.associateBy { it.id }
        val byId = matched.associateBy { it.id }
        // Merge into the live list. A changed, removed or newly inserted row belongs to the user.
        items = items.map { row ->
            val result = byId[row.id]
            when {
                result == null -> row
                row === original[row.id] -> result
                result.needsScopeConfirmation -> row.requireScopeChoice()
                else -> row
            }
        }
        if (items == matched) {
            initialMatches = items
            suggested = alternative
        }
        matchingLocal = false
    }
    var nextId by remember(initialIngredientsText, autoMatchLocal) { mutableIntStateOf((items.maxOfOrNull { it.id } ?: 0) + 1) }
    var selectedMealType by rememberSaveable(initialMealTypeId) { mutableStateOf(initialMealTypeId) }
    var pickingForId by remember { mutableStateOf<Int?>(null) }
    var addingNewFromDb by remember { mutableStateOf(false) }
    var pickerQuery by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun recheck(row: EditableMenuIngredient, text: String) {
        if (saving || matchingLocal) return
        val parsed = DietaVoiceMatcher.parseVoiceItems(text).singleOrNull()
        if (parsed == null) {
            error = "Wpisz jeden składnik i jego ilość. Następną pozycję dodaj osobno."
            return
        }
        matchingLocal = true
        error = null
        scope.launch {
            try {
                val exclusions = ProfileExclusions.of(
                    (app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile
                )
                val updated = withContext(Dispatchers.Default) {
                    DietaVoiceMatcher.matchAll(listOf(parsed), matchCatalog, exclusions).single()
                }
                items = DictationReview.replaceIfCurrent(items, row, updated)
            } catch (e: Exception) {
                ensureActive()
                error = "Nie udało się sprawdzić produktu. Opis pozostał bez zmian."
            } finally {
                matchingLocal = false
            }
        }
    }

    fun closePicker() {
        picker.close()
        pickingForId = null
        addingNewFromDb = false
        pickerQuery = ""
    }

    fun chooseProduct(target: Int?, candidate: com.bioos.domain.products.ProductData) {
        if (matchingLocal || saving) return
        matchingLocal = true
        scope.launch {
            try {
                val stored = candidate.checkedDietRecord(app.productCatalog.existingForDiet(candidate))
                val product = stored ?: candidate.takeIf { it.id == 0L }
                    ?: throw com.bioos.data.nutrition.DietPreviewChanged()
                val exclusions = ProfileExclusions.of(
                    (app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile
                )
                check(com.bioos.domain.kitchen.ExclusionFilter.matchProduct(product, exclusions) == null) {
                    "Produkt jest wykluczony w profilu."
                }
                items = if (target == null) {
                    items + EditableMenuIngredient(nextId++, product.displayName, "100", product)
                } else items.map { row ->
                    if (row.id != target) row else row.copy(product = product, previewCatalogId = null, conflict = null,
                        needsScopeConfirmation = false,
                        gramsText = DietaVoiceMatcher.resolveGramsText(row, product), localCandidates = emptyList())
                }
                error = null
            } catch (conflict: DietProductConflict) {
                items = items.map { if (it.id == target && it.product == null) it.copy(conflict = conflict.message) else it }
                error = conflict.message
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "Nie udało się odczytać produktu."
            } finally {
                matchingLocal = false
            }
        }
    }

    val content: @Composable () -> Unit = {
        Surface(Modifier.fillMaxSize(), color = BioTokens.Background) {
            if (pickingForId != null || addingNewFromDb) {
                val targetItem = items.firstOrNull { it.id == pickingForId }
                val label = targetItem?.rawText ?: "Nowy składnik z bazy"
                LaunchedEffect(pickingForId, addingNewFromDb) {
                    picker.open(label, pickerQuery)
                }
                Box(Modifier.fillMaxSize().imePadding()) {
                    ProductPickerBar(
                        controller = picker,
                        repo = null,
                        previewOnly = true,
                        adoptOnPick = false,
                        query = pickerQuery,
                        onQueryChange = { pickerQuery = it },
                        onPicked = { product ->
                            chooseProduct(pickingForId, product)
                            closePicker()
                        },
                        onClose = ::closePicker,
                        expanded = true
                    )
                }
            } else {
                val dbItems = items.filter { it.product != null }
                val invalidDbItems = dbItems.filter { it.parsedGrams == null }
                val textItems = items.filter { it.product == null && it.rawText.isNotBlank() }
                val dbTotals = remember(items) { AiMenuIngredients.sumExactDbItems(items) }
                val needsUnit = items.any { it.conflict != null || it.needsScopeConfirmation } || textItems.any { it.needsUnitConfirmation || it.previewCatalogId != null }
                val pendingCount = autoMatchLocal && problems.any { items[it].isDbMatched }
                val suggestion = suggested?.takeIf { items === initialMatches }
                val canSave = suggestion == null && !pendingCount && !saving && !matchingLocal && !needsUnit && (dbItems.isNotEmpty() || textItems.isNotEmpty()) && invalidDbItems.isEmpty()

                Column(Modifier.fillMaxSize().imePadding().testTag("ai_meal_ingredients_dialog")) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(mealTitle.ifBlank { "Składniki posiłku" }, style = MaterialTheme.typography.titleLarge, color = BioTokens.Text)
                            Text(
                                "Edytuj ilości albo podmień konkretne składniki na produkty z bazy.",
                                style = MaterialTheme.typography.bodySmall,
                                color = BioTokens.TextSecondary
                            )
                        }
                        TextButton(onClick = onDismiss, enabled = !saving) { Text("Zamknij") }
                    }

                    if (autoMatchLocal && !matchingLocal) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (problems.isNotEmpty()) {
                                TextButton(onClick = {
                                    scope.launch { listState.animateScrollToItem(1 + problems.first()) }
                                }, modifier = Modifier.weight(1f)) {
                                    Text("Sprawdź (" + problems.size + ") · suma częściowa " + dbTotals.kcal + " kcal")
                                }
                            }
                            TextButton(onClick = { showTranscript = !showTranscript }) {
                                Text(if (showTranscript) "Ukryj tekst" else "Oryginał")
                            }
                        }
                        if (showTranscript) {
                            Text(initialIngredientsText, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                .heightIn(max = 100.dp).verticalScroll(rememberScrollState()), color = BioTokens.Text)
                        }
                        if (suggestion != null) {
                            Text("Rozpoznano „" + initialIngredientsText + "”. Czy chodziło o „" + suggestion.first + "”?",
                                modifier = Modifier.padding(horizontal = 16.dp), color = BioTokens.Warn)
                            Row {
                                TextButton(enabled = !saving, onClick = {
                                    if (items === initialMatches) {
                                        items = suggestion.second.map { it.copy(id = nextId++) }
                                        suggested = null
                                    }
                                }) { Text("Sprawdź poprawioną wersję") }
                                TextButton(onClick = { suggested = null }) { Text("Zachowaj tekst") }
                            }
                        }
                    }
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (matchingLocal) {
                            item {
                                BioCard {
                                    Text(
                                        "Sprawdzam lokalną bazę produktów i OFF…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BioTokens.TextSecondary
                                    )
                                }
                            }
                        }

                        item {
                            BioCard {
                                BioSectionLabel("Posiłek w dzienniku")
                                BioChipRow {
                                    MealType.entries.forEach { mt ->
                                        BioChip(
                                            text = mt.label.replaceFirstChar { it.uppercase() },
                                            onClick = { selectedMealType = if (selectedMealType == mt.id) null else mt.id },
                                            tone = if (selectedMealType == mt.id) BioTone.OK else BioTone.NEUTRAL
                                        )
                                    }
                                }
                            }
                        }

                        items(items, key = { it.id }) { row ->
                            val product = row.product
                            if (product != null) {
                                val grams = row.parsedGrams
                                val preview = grams?.let { AiMenuIngredients.exactNutrients(product, it) }
                                BioCard(tone = BioTone.OK) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            BioSectionLabel("Z bazy · ${DietaVoiceMatcher.sourceLabel(product)}", tone = BioTone.OK)
                                            Text(product.displayName, style = MaterialTheme.typography.titleMedium, color = BioTokens.Text)
                                            if (row.rawText.isNotBlank() && row.rawText != product.displayName) {
                                                Text("Zamiast: ${row.rawText}", style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
                                            }
                                        }
                                        IconButton(
                                            onClick = { items = items.filterNot { it.id == row.id } },
                                            enabled = !saving
                                        ) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Usuń składnik", tint = BioTokens.TextSecondary)
                                        }
                                    }
                                    if (autoMatchLocal) {
                                        remember(row) { DictationReview.conversionNote(row) }?.let { note ->
                                            Text(note, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                                        }
                                        if (row.isDbMatched && acceptedCounts[row.id] !== row &&
                                            remember(row) { DictationReview.needsCountCheck(row) }) {
                                            Text("Duża liczba sztuk. Potwierdź masę lub ją popraw.", color = BioTokens.Warn)
                                            TextButton(
                                                enabled = !saving && !matchingLocal,
                                                onClick = {
                                                    if (items.any { it === row }) acceptedCounts = acceptedCounts + (row.id to row)
                                                }
                                            ) { Text("Potwierdź masę ${row.gramsText} g") }
                                        }
                                    }
                                    if (remember(row.rawText, product) { DietaVoiceMatcher.needsLabelCheck(row.rawText, product) }) {
                                        Text("Nazwa produktu nie potwierdza wszystkich wykluczeń. Sprawdź skład na etykiecie.",
                                            style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                                    }
                                    OutlinedTextField(
                                        value = row.gramsText,
                                        onValueChange = { v ->
                                            items = items.map { if (it.id == row.id) it.editGrams(v) else it }
                                            error = null
                                        },
                                        label = { Text("Ilość (g)") },
                                        suffix = { Text("g") },
                                        singleLine = true,
                                        isError = grams == null,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                                    )
                                    if (preview != null) {
                                        Text(
                                            "${preview.kcal} kcal · B ${preview.proteinG} g · W ${preview.carbsG} g · T ${preview.fatG} g",
                                            Modifier.padding(top = 4.dp),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = BioTokens.Accent
                                        )
                                    } else {
                                        val message = if (row.correction == AmountCorrection.NEEDS_UNIT)
                                            "Nie ma jednoznacznej masy. Potwierdź ilość w gramach."
                                        else "Podaj dodatnią gramaturę (1–5000 g)."
                                        Text(message, style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                                    }
                                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        BioButton(
                                            "Zmień produkt",
                                            {
                                                pickerQuery = AiMenuIngredients.searchQueryFor(row.rawText)
                                                pickingForId = row.id
                                            },
                                            Modifier.weight(1f),
                                            kind = BioButtonKind.OUTLINED,
                                            enabled = !saving,
                                            icon = Icons.Outlined.SwapHoriz
                                        )
                                        BioButton(
                                            "Cofnij do opisu",
                                            {
                                                items = items.map { if (it.id == row.id) it.copy(product = null, previewCatalogId = null) else it }
                                            },
                                            Modifier.weight(1f),
                                            kind = BioButtonKind.GHOST,
                                            enabled = !saving
                                        )
                                    }
                                }
                            } else {
                                BioCard {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        BioSectionLabel(if (autoMatchLocal) "Sprawdź składnik" else "Szacunek AI (opis)")
                                        IconButton(
                                            onClick = { items = items.filterNot { it.id == row.id } },
                                            enabled = !saving
                                        ) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Usuń składnik", tint = BioTokens.TextSecondary)
                                        }
                                    }
                                    OutlinedTextField(
                                        value = row.rawText,
                                        onValueChange = { v ->
                                            items = items.map { if (it.id == row.id) it.editDescription(v) else it }
                                            error = null
                                        },
                                        enabled = !saving,
                                        label = { Text("Składnik i ilość") },
                                        singleLine = false,
                                        maxLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (autoMatchLocal) {
                                        Row {
                                            TextButton(enabled = !matchingLocal && !saving && row.rawText.isNotBlank(),
                                                onClick = { recheck(row, row.rawText) }) { Text("Dopasuj ponownie") }
                                            val original = originalRows[row.id]
                                            if (original != null && original.rawText != row.rawText) {
                                                TextButton(enabled = !matchingLocal && !saving, onClick = {
                                                    items = DictationReview.replaceIfCurrent(items, row, original)
                                                }) { Text("Przywróć opis") }
                                            }
                                        }
                                    }
                                    row.conflict?.let { Text(it, color = BioTokens.Warn) }
                                    if (row.needsUnitConfirmation) {
                                        Text(DictationReview.conversionNote(row)
                                            ?: "Potwierdź składnik i ilość w gramach lub wybierz produkt i wpisz gramy.",
                                            style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                                    }
                                    if (row.localCandidates.isNotEmpty()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            "Dopasowania z lokalnej bazy:",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BioTokens.TextSecondary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        BioChipRow {
                                            row.localCandidates.forEach { cand ->
                                                BioChip(
                                                    text = cand.displayName,
                                                    onClick = {
                                                        chooseProduct(row.id, cand)
                                                    },
                                                    tone = BioTone.NEUTRAL,
                                                    enabled = !saving && !matchingLocal
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    BioButton(
                                        "Podmień na produkt z bazy",
                                        {
                                            pickerQuery = AiMenuIngredients.searchQueryFor(row.rawText)
                                            pickingForId = row.id
                                        },
                                        Modifier.fillMaxWidth(),
                                        kind = BioButtonKind.OUTLINED,
                                        enabled = !saving,
                                        icon = Icons.Outlined.SwapHoriz
                                    )
                                }
                            }
                        }

                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BioButton(
                                    "Składnik z bazy",
                                    {
                                        pickerQuery = ""
                                        addingNewFromDb = true
                                    },
                                    Modifier.weight(1f),
                                    kind = BioButtonKind.OUTLINED,
                                    enabled = !saving,
                                    icon = Icons.Outlined.Add
                                )
                                BioButton(
                                    "+ Opis ręczny",
                                    {
                                        items = items + EditableMenuIngredient(id = nextId++, rawText = "", gramsText = "100")
                                    },
                                    Modifier.weight(1f),
                                    kind = BioButtonKind.GHOST,
                                    enabled = !saving
                                )
                            }
                        }

                        item {
                            BioCard(tone = if (textItems.isEmpty() && dbItems.isNotEmpty()) BioTone.OK else BioTone.NEUTRAL) {
                                BioSectionLabel("Podsumowanie przed dodaniem")
                                if (dbItems.any { it.product?.confirmed == false }) {
                                    Text("Wartości niektórych produktów są niepotwierdzone. Po zapisie wpis pozostanie oznaczony do sprawdzenia.", color = BioTokens.Warn)
                                }
                                if (dbItems.isNotEmpty() && invalidDbItems.isEmpty()) {
                                    Text(
                                        "Z bazy produktów (${dbItems.size}): ${dbTotals.kcal} kcal · B ${dbTotals.proteinG} g · W ${dbTotals.carbsG} g · T ${dbTotals.fatG} g",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BioTokens.Accent
                                    )
                                }
                                if (needsUnit || invalidDbItems.isNotEmpty()) {
                                    Text("Uzupełnij ilości przed dodaniem posiłku.", color = BioTokens.Warn)
                                } else if (textItems.isNotEmpty()) {
                                    Text(
                                        "Pozostałe składniki do przeliczenia przez AI: ${textItems.size} (${textItems.joinToString(", ") { it.rawText }})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BioTokens.TextSecondary
                                    )
                                } else if (dbItems.isNotEmpty()) {
                                    Text(
                                        "Wynik obliczono z masy i danych produktów. Sprawdź porcje przed zapisem.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BioTokens.TextSecondary
                                    )
                                }
                            }
                        }
                    }

                    BioBottomActionBar(solid = true) {
                        error?.let { Text("! $it", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn) }
                        val buttonText = when {
                            saving -> "Zapisywanie…"
                            matchingLocal -> "Sprawdzam lokalną bazę…"
                            suggestion != null -> "Sprawdź rozpoznany tekst"
                            items.any { it.needsScopeConfirmation } -> "Potwierdź składnik lub go usuń"
                            pendingCount -> "Potwierdź liczbę sztuk lub popraw masę"
                            autoMatchLocal && textItems.isNotEmpty() -> "Oszacuj opisy przez AI i zapisz"
                            replacingLog != null -> "Zapisz zmiany w dzienniku"
                            textItems.isEmpty() -> "Dodaj z bazy do dziennika (${dbTotals.kcal} kcal)"
                            else -> "Przelicz i Zjedzone"
                        }
                        BioButton(
                            text = buttonText,
                            onClick = {
                                if (!canSave) return@BioButton
                                saving = true
                                error = null
                                scope.launch {
                                    try {
                                        val matched = items.filter { it.isDbMatched }
                                        val textDesc = textItems.joinToString(", ") { it.rawText.trim() }
                                        val estimate = if (textItems.isEmpty()) null else {
                                            val prompt = if (matched.isEmpty() && mealTitle.isNotBlank()) "$mealTitle — $textDesc" else textDesc
                                            aiBridge.analyzeMealTextWithAiOrFallback(
                                                todayKey, prompt, config.aiProvider, config.activeModelName(),
                                                configRepo.getApiKey(config.aiProvider), configRepo.getApiKey(AiProvider.GROQ)
                                            ) ?: run {
                                                error = com.bioos.core.ai.AiMessages.INCOMPLETE
                                                return@launch
                                            }
                                        }
                                        val saved = app.database.commitDietMeal(
                                            app.productCatalog, matched, estimate, todayKey, System.currentTimeMillis(),
                                            mealTitle, selectedMealType, replacingLog
                                        )
                                        val action = if (replacingLog != null) "Zaktualizowano wpis" else "Dodano do dziennika"
                                        val msg = "$action (${saved.calories} kcal, z bazy ${matched.size})."
                                        onSaved(msg, listOf(saved.description, textDesc).filter { it.isNotBlank() }.joinToString(", "))
                                    } catch (changed: com.bioos.data.nutrition.DietPreviewChanged) {
                                        // Nie ponawiaj zapisu bez kolejnego kliknięcia. Usuń nieaktualne powiązanie.
                                        items = items.map { row ->
                                            val previous = row.product ?: return@map row
                                            val fresh = runCatching { app.productCatalog.existingForDiet(previous) }.getOrNull()
                                            if (fresh != null && fresh == previous.copy(id = row.previewCatalogId ?: previous.id)) row
                                            else row.copy(product = null, previewCatalogId = row.previewCatalogId ?: previous.id, gramsText = "", manualGrams = false, localCandidates = listOfNotNull(fresh),
                                                correction = com.bioos.domain.nutrition.AmountCorrection.NEEDS_UNIT)
                                        }
                                        error = changed.message
                                    } catch (e: Exception) {
                                        com.bioos.core.log.BioLog.e("Dieta: błąd zapisu składników posiłku AI", e)
                                        error = "Nie udało się zapisać posiłku: ${e.message ?: "błąd"}"
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("ai_meal_ingredients_save"),
                            enabled = canSave
                        )
                    }
                }
            }
        }
    }
    if (newUi) {
        BackHandler(enabled = !saving) {
            if (pickingForId != null || addingNewFromDb) closePicker() else onDismiss()
        }
        content()
    } else {
        Dialog(
            onDismissRequest = { if (!saving) onDismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            content()
        }
    }
}
