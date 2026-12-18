package com.bioos.ui.nutrition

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.ProfileExclusions
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.EditableMenuIngredient
import com.bioos.domain.nutrition.EstimateSource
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
    replacingLogId: Long? = null,
    configRepo: ConfigRepository,
    config: UserProfileConfig,
    aiBridge: AiBridge,
    dao: BioDao,
    onDismiss: () -> Unit,
    onSaved: (statusMessage: String, updatedIngredientsSummary: String) -> Unit,
    newUi: Boolean = false,
    autoMatchLocal: Boolean = false
) {
    val scope = rememberCoroutineScope()
    val picker = remember { ProductPickerController(app.productCatalog, scope) }
    var items by remember(initialIngredientsText, autoMatchLocal) {
        mutableStateOf(
            (if (autoMatchLocal) DietaVoiceMatcher.parseVoiceItems(initialIngredientsText)
            else AiMenuIngredients.splitIngredients(initialIngredientsText)).ifEmpty {
                listOf(EditableMenuIngredient(1, initialIngredientsText.trim(), "100"))
            }
        )
    }
    var matchingLocal by remember(initialIngredientsText, autoMatchLocal) { mutableStateOf(autoMatchLocal) }
    LaunchedEffect(initialIngredientsText, autoMatchLocal) {
        if (!autoMatchLocal) return@LaunchedEffect
        matchingLocal = true
        val initialSnapshot = items
        val exclusions = ProfileExclusions.of(
            (app.profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile
        )
        val matched = runCatching {
            withContext(Dispatchers.Default) {
                DietaVoiceMatcher.matchAll(initialSnapshot, app.productCatalog, exclusions)
            }
        }.getOrDefault(initialSnapshot)
        items = matched
        matchingLocal = false
    }
    var nextId by remember(initialIngredientsText, autoMatchLocal) { mutableIntStateOf((items.maxOfOrNull { it.id } ?: 0) + 1) }
    var selectedMealType by rememberSaveable(initialMealTypeId) { mutableStateOf(initialMealTypeId) }
    var pickingForId by remember { mutableStateOf<Int?>(null) }
    var addingNewFromDb by remember { mutableStateOf(false) }
    var pickerQuery by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun closePicker() {
        picker.close()
        pickingForId = null
        addingNewFromDb = false
        pickerQuery = ""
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
                        repo = app.productRepository,
                        query = pickerQuery,
                        onQueryChange = { pickerQuery = it },
                        onPicked = { product ->
                            val targetId = pickingForId
                            if (targetId != null) {
                                items = items.map { row ->
                                    if (row.id == targetId) {
                                        val hintG = DietaVoiceMatcher.resolveGramsText(row.rawText, row.gramsText, product)
                                        row.copy(product = product, gramsText = hintG, localCandidates = emptyList())
                                    } else row
                                }
                            } else if (addingNewFromDb) {
                                items = items + EditableMenuIngredient(
                                    id = nextId++,
                                    rawText = product.displayName,
                                    gramsText = "100",
                                    product = product
                                )
                            }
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
                val canSave = !saving && !matchingLocal && (dbItems.isNotEmpty() || textItems.isNotEmpty()) && invalidDbItems.isEmpty()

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

                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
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
                                    OutlinedTextField(
                                        value = row.gramsText,
                                        onValueChange = { v ->
                                            items = items.map { if (it.id == row.id) it.copy(gramsText = v) else it }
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
                                        Text("! Podaj dodatnią gramaturę (1–5000 g).", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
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
                                                items = items.map { if (it.id == row.id) it.copy(product = null) else it }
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
                                        BioSectionLabel("Szacunek AI (opis)")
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
                                            items = items.map { if (it.id == row.id) it.copy(rawText = v, localCandidates = emptyList()) else it }
                                            error = null
                                        },
                                        label = { Text("Składnik i ilość") },
                                        singleLine = false,
                                        maxLines = 3,
                                        modifier = Modifier.fillMaxWidth()
                                    )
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
                                                        val resolvedG = DietaVoiceMatcher.resolveGramsText(row.rawText, row.gramsText, cand)
                                                        items = items.map {
                                                            if (it.id == row.id) it.copy(
                                                                product = cand,
                                                                gramsText = resolvedG,
                                                                localCandidates = emptyList()
                                                            ) else it
                                                        }
                                                        error = null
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
                                if (dbItems.isNotEmpty() && invalidDbItems.isEmpty()) {
                                    Text(
                                        "Z bazy produktów (${dbItems.size}): ${dbTotals.kcal} kcal · B ${dbTotals.proteinG} g · W ${dbTotals.carbsG} g · T ${dbTotals.fatG} g",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BioTokens.Accent
                                    )
                                }
                                if (textItems.isNotEmpty()) {
                                    Text(
                                        "Pozostałe składniki do przeliczenia przez AI: ${textItems.size} (${textItems.joinToString(", ") { it.rawText }})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BioTokens.TextSecondary
                                    )
                                } else if (dbItems.isNotEmpty()) {
                                    Text(
                                        "Wszystkie składniki pochodzą z bazy produktów — wartości są dokładne i pozostają edytowalne w dzienniku.",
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
                            replacingLogId != null -> "Zapisz zmiany w dzienniku"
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
                                        val now = System.currentTimeMillis()
                                        val toInsert = mutableListOf<NutritionLogEntity>()
                                        val summaryParts = mutableListOf<String>()

                                        // 1. Składniki podmienione na realne produkty z bazy — dokładne sumy + ingredientsJson (pełna edytowalność później!)
                                        val matched = items.filter { it.isDbMatched }
                                        if (matched.isNotEmpty()) {
                                            val refs = mutableListOf<IngredientRef>()
                                            for (row in matched) {
                                                val p = row.product!!
                                                val g = row.parsedGrams!!
                                                val persisted = if (p.id != 0L) p else (app.productCatalog.adopt(p) ?: p)
                                                refs += IngredientRef(persisted.id, persisted.displayName, g)
                                                summaryParts += "${persisted.displayName} ${AiMenuIngredients.formatGrams(g)} g"
                                            }
                                            val exact = AiMenuIngredients.sumExactDbItems(matched)
                                            val desc = if (textItems.isEmpty() && mealTitle.isNotBlank()) {
                                                "$mealTitle (${summaryParts.joinToString(", ")})"
                                            } else {
                                                summaryParts.joinToString(", ")
                                            }
                                            toInsert += NutritionLogEntity(
                                                dayKey = todayKey,
                                                timestampMs = now,
                                                mealDescription = desc,
                                                calories = exact.kcal,
                                                proteinG = exact.proteinG,
                                                fatG = exact.fatG,
                                                carbsG = exact.carbsG,
                                                fiberG = exact.fiberG,
                                                potassiumMg = exact.potassiumMg,
                                                magnesiumMg = exact.magnesiumMg,
                                                sodiumMg = exact.sodiumMg,
                                                zincMg = exact.zincMg,
                                                seleniumMcg = exact.seleniumMcg,
                                                vitaminDIu = exact.vitaminDIu,
                                                omega3Mg = exact.omega3Mg,
                                                needsAiSync = false,
                                                estimateSource = EstimateSource.DATABASE,
                                                estimateConfirmed = true,
                                                ingredientsJson = IngredientsJson.encode(refs),
                                                mealType = selectedMealType
                                            )
                                        }

                                        // 2. Pozostałe niepodmienione składniki tekstowe — przeliczenie przez AI
                                        if (textItems.isNotEmpty()) {
                                            val textDesc = textItems.joinToString(", ") { it.rawText.trim() }
                                            summaryParts += textDesc
                                            val apiKey = configRepo.getApiKey(config.aiProvider)
                                            val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                                            val promptText = if (matched.isEmpty() && mealTitle.isNotBlank()) "$mealTitle — $textDesc" else textDesc
                                            val recalc = aiBridge.analyzeMealTextWithAiOrFallback(
                                                todayKey, promptText, config.aiProvider, config.activeModelName(), apiKey, groqBackup
                                            )
                                            if (recalc == null) {
                                                error = com.bioos.core.ai.AiMessages.INCOMPLETE
                                                saving = false
                                                return@launch
                                            }
                                            toInsert += recalc.copy(
                                                timestampMs = now + 1,
                                                mealType = selectedMealType
                                            )
                                        }

                                        if (replacingLogId != null) {
                                            val orig = dao.getNutritionLog(replacingLogId)
                                            val origDay = orig?.dayKey ?: todayKey
                                            val origTs = orig?.timestampMs ?: now
                                            if (toInsert.isNotEmpty()) {
                                                // Aktualizujemy oryginalny rekord w miejscu (zachowuje id, dzień i godzinę — brak ryzyka utraty wpisu).
                                                dao.updateNutritionLog(
                                                    toInsert.first().copy(
                                                        id = replacingLogId,
                                                        dayKey = origDay,
                                                        timestampMs = origTs
                                                    )
                                                )
                                                toInsert.drop(1).forEachIndexed { extraIdx, extra ->
                                                    dao.insertNutritionLog(
                                                        extra.copy(
                                                            dayKey = origDay,
                                                            timestampMs = origTs + extraIdx + 1
                                                        )
                                                    )
                                                }
                                            }
                                        } else {
                                            toInsert.forEach { dao.insertNutritionLog(it) }
                                        }
                                        val totalKcal = toInsert.sumOf { it.calories }
                                        val msg = if (replacingLogId != null) {
                                            "Zaktualizowano wpis (${totalKcal} kcal; z bazy: ${matched.size})."
                                        } else {
                                            "Dodano do dziennika (${totalKcal} kcal; z bazy: ${matched.size})."
                                        }
                                        onSaved(msg, summaryParts.joinToString(", "))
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
