package com.bioos.ui.nutrition

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import com.bioos.core.ai.MealPolicy
import com.bioos.core.ai.MealProposal
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiBridge
import com.bioos.core.ai.GeneratedDayMeal
import com.bioos.core.ai.GeneratedFullDayMenu
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.launch

private const val FILTERED = "Nie mogę polecić tej propozycji przy bieżących ograniczeniach. Sprawdź skład i czas przygotowania."

@Composable
private fun menuPolicy(profile: UserProfile): MealPolicy {
    var share by remember(profile.maxCookMinutes) { mutableStateOf(false) }
    FilterChip(selected = share, onClick = { share = !share }, label = {
        Text("Przekaż AI mój limit ${profile.maxCookMinutes} min")
    })
    Text("Wykluczenia sprawdzam w telefonie. Opis nie potwierdza pełnego składu ani czasu. Sprawdź etykiety.",
        style = MaterialTheme.typography.bodySmall)
    return remember(profile, share) { MealPolicy.from(profile, share) }
}

/** Generator jadłospisu AI na cały dzień (tryb mięsny/wege), karty posiłków z edycją i „Zjedzone”. Wydzielone z NutritionModule (2c0): ciało bez zmian, stan jako MutableState. */
@Composable
fun AiMenuCard(
    targetKcal: Int, targetProt: Int, targetCarbs: Int, targetFat: Int, todayKey: String, profile: UserProfile, todayLogsSize: Int,
    isVegeModeState: MutableState<Boolean>, loadingFullMenuState: MutableState<Boolean>, generatedMenuState: MutableState<GeneratedFullDayMenu?>, editingMenuIdxState: MutableState<Int?>,
    editingMenuTextState: MutableState<String>, loadingMealState: MutableState<Boolean>, statusMessageState: MutableState<String>,
    scope: kotlinx.coroutines.CoroutineScope, configRepo: ConfigRepository, config: UserProfileConfig, aiBridge: AiBridge, dao: BioDao,
    onMenuChanged: (GeneratedFullDayMenu?) -> Unit = {},
    onOpenIngredientEditor: ((Int, GeneratedDayMeal) -> Unit)? = null
) {
    var isVegeMode by isVegeModeState
    var loadingFullMenu by loadingFullMenuState
    var generatedMenu by generatedMenuState
    var editingMenuIdx by editingMenuIdxState
    var editingMenuText by editingMenuTextState
    var loadingMeal by loadingMealState
    var statusMessage by statusMessageState
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val policy = menuPolicy(profile)
            val latest by rememberUpdatedState(policy)
            var menuFiltered by remember(policy, isVegeMode) { mutableStateOf(false) }
            val editReview = mealReview(dao, todayKey, loadingMealState, statusMessageState, editingMenuIdx, editingMenuText, generatedMenu, policy)
            Text("Gotowy jadłospis na cały dzień ($targetKcal kcal):", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(selected = !isVegeMode, onClick = { isVegeMode = false }, label = { Text("Tryb Mięsny") }, modifier = Modifier.weight(1f))
                FilterChip(selected = isVegeMode, onClick = { isVegeMode = true }, label = { Text("Tryb Wege") }, modifier = Modifier.weight(1f))
            }

            Button(
                onClick = {
                    if (loadingFullMenu) return@Button
                    val requestedMode = isVegeMode
                    menuFiltered = false
                    loadingFullMenu = true
                    editingMenuIdx = null
                    scope.launch {
                        val apiKey = configRepo.getApiKey(config.aiProvider)
                        val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                        val result = aiBridge.generateFullDayMenuWithAi(
                            targetKcal, targetProt, targetCarbs, targetFat, requestedMode, config.aiProvider, config.activeModelName(), apiKey, groqBackup, policy
                        )
                        val fresh = result.accepted
                        if (policy !== latest || isVegeMode != requestedMode) {
                            statusMessage = "Zmieniono opcje. Wygeneruj menu ponownie."
                        } else if (result === MealProposal.Filtered) {
                            menuFiltered = true
                            statusMessage = FILTERED
                        } else if (fresh != null && latest.accepts(fresh)) {
                            generatedMenu = fresh
                            onMenuChanged(fresh)
                            statusMessage = "Zapisano jadłospis na cały dzień."
                        } else {
                            statusMessage = com.bioos.core.ai.AiMessages.NO_MENU
                        }
                        loadingFullMenu = false
                    }
                },
                enabled = !loadingFullMenu, modifier = Modifier.fillMaxWidth()
            ) {
                val mode = if (isVegeMode) "Wege" else "Mięsny"
                val label = when {
                    loadingFullMenu -> "AI układa pełne menu na cały dzień..."
                    generatedMenu != null -> "Wymień jadłospis na dziś ($mode)"
                    else -> "Wygeneruj menu na cały dzień ($mode)"
                }
                Text(label)
            }
            if (generatedMenu != null) {
                Text("Zapisany jadłospis na dziś — zostaje po zmianie zakładki. Możesz podmienić konkretne składniki na produkty z bazy.", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4ADE80))
            }

            if (generatedMenu != null) com.bioos.ui.nutrition.MicroHintLine(dao, todayKey, profile, todayLogsSize)

            if (menuFiltered || generatedMenu?.let { !policy.accepts(it) } == true) Text(FILTERED)
            generatedMenu?.takeIf(policy::accepts)?.let { menu ->
                menu.meals.forEachIndexed { idx, dm ->
                    val isEditingThis = editingMenuIdx == idx
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${dm.slot}: ${dm.title}", style = MaterialTheme.typography.titleSmall, color = Color(0xFF4ADE80))
                                    Text(dm.ingredients, style = MaterialTheme.typography.bodySmall)
                                    Text("Propozycja AI — wartości orientacyjne (szacunek do potwierdzenia po dodaniu).", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFACC15))
                                    Text("${dm.calories} kcal | B:${dm.proteinG}g W:${dm.carbsG}g T:${dm.fatG}g | ${com.bioos.ui.nutrition.menuMicroLine(dm)}", style = MaterialTheme.typography.labelSmall, color = Color(0xFF60A5FA))
                                }
                                IconButton(onClick = {
                                    if (onOpenIngredientEditor != null) onOpenIngredientEditor(idx, dm)
                                    else if (isEditingThis) editingMenuIdx = null
                                    else { editingMenuIdx = idx; editingMenuText = "${dm.title}: ${dm.ingredients}" }
                                }) { Icon(Icons.Default.Edit, contentDescription = "Edytuj składniki") }
                                OutlinedButton(onClick = {
                                    if (!loadingMeal && generatedMenu == menu && latest.accepts(menu)) {
                                        loadingMeal = true
                                        scope.launch {
                                            try {
                                                val entry = com.bioos.core.ai.AiMicroFields.flag(NutritionLogEntity(
                                                dayKey = todayKey, timestampMs = System.currentTimeMillis(),
                                                mealDescription = "${dm.slot}: ${dm.title} (${dm.ingredients})",
                                                calories = dm.calories, proteinG = dm.proteinG, fatG = dm.fatG, carbsG = dm.carbsG,
                                                fiberG = 0, potassiumMg = dm.potassiumMg, magnesiumMg = dm.magnesiumMg, sodiumMg = 0,
                                                zincMg = dm.zincMg, seleniumMcg = dm.seleniumMcg, vitaminDIu = 0, omega3Mg = 0, needsAiSync = false,
                                                estimateSource = menu.estimateSource, estimateConfirmed = false,
                                                mealType = com.bioos.domain.nutrition.AiMenuIngredients.inferMealTypeFromSlot(dm.slot)
                                            ), dm.missingMicro + setOf(com.bioos.domain.micro.Micro.FIBER, com.bioos.domain.micro.Micro.SODIUM, com.bioos.domain.micro.Micro.VITAMIN_D, com.bioos.domain.micro.Micro.OMEGA3))
                                                statusMessage = if (dao.insertReviewedMeal(entry, policy.restrictions))
                                                    "Dodano z menu · ${dm.title} (${dm.calories} kcal)"
                                                else FILTERED
                                            } finally { loadingMeal = false }
                                        }
                                    }
                                }) { Text("Zjedzone") }
                            }
                            if (onOpenIngredientEditor != null) {
                                OutlinedButton(
                                    onClick = { onOpenIngredientEditor(idx, dm) },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Edytuj składniki / podmień z bazy") }
                            }

                            if (isEditingThis) {
                                OutlinedTextField(value = editingMenuText, onValueChange = { editingMenuText = it }, label = { Text("Zmień składniki / gramaturę przed dodaniem") }, modifier = Modifier.fillMaxWidth())
                                Button(
                                    onClick = {
                                        val raw = editingMenuText
                                        val ingredients = raw.substringAfter(":", raw).trim()
                                        val title = raw.substringBefore(":").trim().ifEmpty { dm.title }
                                        if (!policy.accepts(title, ingredients)) {
                                            statusMessage = FILTERED
                                        } else {
                                            var reviewed: NutritionLogEntity? = null
                                            editReview.request(raw,
                                                current = { editingMenuText == raw && generatedMenu == menu && latest === policy },
                                                onSaved = {
                                                    val r = checkNotNull(reviewed)
                                                    val meals = menu.meals.toMutableList()
                                                    meals[idx] = GeneratedDayMeal(dm.slot, title, ingredients,
                                                        r.calories, r.proteinG, r.fatG, r.carbsG, r.potassiumMg,
                                                        r.magnesiumMg, r.zincMg, r.seleniumMcg)
                                                    val updated = menu.copy(meals = meals)
                                                    generatedMenu = updated
                                                    onMenuChanged(updated)
                                                    editingMenuIdx = null
                                                },
                                                policy = policy
                                            ) {
                                                aiBridge.analyzeMealTextWithAiOrFallback(todayKey, "${dm.slot} — $raw",
                                                    config.aiProvider, config.activeModelName(), configRepo.getApiKey(config.aiProvider),
                                                    configRepo.getApiKey(AiProvider.GROQ)).also { reviewed = it }
                                            }
                                        }
                                    },
                                    enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
                                ) { Text("Przelicz i Zjedzone") }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Podgląd zdjęcia posiłku z polem porcji i „Oblicz dla tej porcji” (AI). Wydzielone z NutritionModule (2c0): ciało bez zmian. */
@Composable
fun PhotoPreviewCard(
    bmp: Bitmap, todayKey: String, photoPortionNoteState: MutableState<String>, loadingMealState: MutableState<Boolean>, capturedBitmapState: MutableState<Bitmap?>,
    mealInputState: MutableState<String>, statusMessageState: MutableState<String>,
    scope: kotlinx.coroutines.CoroutineScope, configRepo: ConfigRepository, config: UserProfileConfig, aiBridge: AiBridge, dao: BioDao
) {
    var photoPortionNote by photoPortionNoteState
    var loadingMeal by loadingMealState
    var capturedBitmap by capturedBitmapState
    val review = mealReview(dao, todayKey, loadingMealState, statusMessageState, bmp, photoPortionNote, config.aiProvider, config.activeModelName())
    var statusMessage by statusMessageState
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Podgląd zdjęcia:", style = MaterialTheme.typography.titleSmall)
            Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)))
            OutlinedTextField(value = photoPortionNote, onValueChange = { photoPortionNote = it }, label = { Text("Ile zjedzono/wypito? (np. 250 ml, 1 łyżeczka)") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val note = photoPortionNote
                        review.request(note, { capturedBitmap === bmp && photoPortionNote == note },
                            { capturedBitmap = null; photoPortionNote = "" }) {
                            aiBridge.analyzeMealPhotoWithAi(todayKey, bmp, note, config.aiProvider,
                                config.activeModelName(), configRepo.getApiKey(config.aiProvider),
                                configRepo.getApiKey(AiProvider.GROQ)).getOrNull()
                        }
                    },
                    enabled = !loadingMeal, modifier = Modifier.weight(1f)
                ) { Text(if (loadingMeal) "Rozpoznaje..." else "Oblicz dla tej porcji") }
                OutlinedButton(onClick = { review.close(); capturedBitmap = null; photoPortionNote = "" }) { Text("Anuluj") }
            }
        }
    }
}

/** Wpisywanie pojedynczego posiłku (dyktowanie, zdjęcie, „Dodaj wpisany posiłek”, przeliczanie offline, sugestia posiłku, podpowiedź mikro, komunikat). Wydzielone z NutritionModule (2c0): ciało bez zmian. */
@Composable
fun MealInputBlock(
    todayKey: String, profile: UserProfile, todayLogs: List<NutritionLogEntity>, savedDishes: List<SavedDishEntity>, pendingCount: Int,
    remKcal: Int, remProt: Int, remCarbs: Int, remFat: Int, onDictate: () -> Unit, onPhoto: () -> Unit,
    mealInputState: MutableState<String>, loadingMealState: MutableState<Boolean>, loadingSuggestionState: MutableState<Boolean>, mealSuggestionState: MutableState<String>,
    statusMessageState: MutableState<String>,
    scope: kotlinx.coroutines.CoroutineScope, configRepo: ConfigRepository, config: UserProfileConfig, aiBridge: AiBridge, dao: BioDao,
    /** false = bez przycisku „Dyktuj” (nowy układ: zastępuje go „Dodaj głosem” w dolnym pasku Diety). */
    showDictation: Boolean = true,
    onSuggestionChanged: (String) -> Unit = {},
    onEditSuggestedMeal: ((title: String, ingredients: String) -> Unit)? = null
) {
    var mealInput by mealInputState
    val review = mealReview(dao, todayKey, loadingMealState, statusMessageState, mealInput, config.aiProvider, config.activeModelName())
    var loadingMeal by loadingMealState
    var loadingSuggestion by loadingSuggestionState
    var mealSuggestion by mealSuggestionState
    var statusMessage by statusMessageState
    OutlinedTextField(value = mealInput, onValueChange = { mealInput = it }, label = { Text("Wpisz pojedynczy posiłek") }, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        if (showDictation) {
            OutlinedButton(
                onClick = onDictate,
                modifier = Modifier.weight(1f)
            ) { Icon(Icons.Default.Mic, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Dyktuj") }
        }

        OutlinedButton(
            onClick = onPhoto,
            enabled = !loadingMeal, modifier = Modifier.weight(1f)
        ) { Icon(Icons.Default.CameraAlt, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Zdjęcie + opis") }
    }

    Spacer(Modifier.height(6.dp))
    Button(
        onClick = {
            val text = mealInput
            if (text.isBlank()) return@Button
            review.request(text, { mealInput == text }, { mealInput = "" }) {
                aiBridge.analyzeMealTextWithAiOrFallback(todayKey, text, config.aiProvider,
                    config.activeModelName(), configRepo.getApiKey(config.aiProvider), configRepo.getApiKey(AiProvider.GROQ))
            }
        },
        enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
    ) { Text(if (loadingMeal) "Przeliczam..." else "Dodaj wpisany posiłek") }

    if (pendingCount > 0) {
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = {
                loadingMeal = true
                scope.launch {
                    val apiKey = configRepo.getApiKey(config.aiProvider)
                    val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                    val synced = aiBridge.syncPendingMealsWithAi(dao, config, apiKey, groqBackup)
                    statusMessage = if (synced > 0) "Zaktualizowano przez AI posiłków: $synced." else "Sprawdz klucz AI."
                    loadingMeal = false
                }
            },
            enabled = !loadingMeal, modifier = Modifier.fillMaxWidth()
        ) { Text("Przelicz oczekujące posiłki offline przez AI ($pendingCount)") }
    }

    Spacer(Modifier.height(6.dp))
    val policy = menuPolicy(profile)
    val latest by rememberUpdatedState(policy)
    var suggestionFiltered by remember(policy) { mutableStateOf(false) }
    val optionReview = mealReview(dao, todayKey, loadingMealState, statusMessageState, mealSuggestion, policy)
    OutlinedButton(
        onClick = {
            if (loadingSuggestion) return@OutlinedButton
            loadingSuggestion = true
            suggestionFiltered = false
            scope.launch {
                val apiKey = configRepo.getApiKey(config.aiProvider)
                val groqBackup = configRepo.getApiKey(AiProvider.GROQ)
                val result = aiBridge.suggestSmartMealWithAi(
                    remKcal, remProt, remCarbs, remFat,
                    todayLogs.map { it.mealDescription }, config.aiProvider, config.activeModelName(), apiKey, groqBackup, policy
                )
                if (latest !== policy || result === MealProposal.Filtered) {
                    suggestionFiltered = true
                    loadingSuggestion = false
                    statusMessage = FILTERED
                    return@launch
                }
                val freshSuggestion = result.accepted ?: (com.bioos.core.ai.AiMessages.NO_AI_SUGGESTION + "\n\n" +
                    com.bioos.domain.dishes.DishSuggester.message(
                        savedDishes.map(com.bioos.data.dishes.DishCards::of), remKcal, remProt, policy.restrictions
                    ))
                mealSuggestion = freshSuggestion
                onSuggestionChanged(freshSuggestion)
                loadingSuggestion = false
            }
        },
        enabled = !loadingSuggestion, modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            when {
                loadingSuggestion -> "AI dobiera posiłek..."
                mealSuggestion.isNotEmpty() -> "Wygeneruj inną propozycję 1 posiłku"
                else -> "Zasugeruj 1 posiłek uzupełniający braki"
            }
        )
    }

    if (suggestionFiltered || (mealSuggestion.isNotEmpty() && !policy.accepts(mealSuggestion))) {
        Text(FILTERED)
    } else if (mealSuggestion.isNotEmpty()) {
        val parsedOptions = com.bioos.domain.nutrition.AiMenuIngredients.parseSuggestedMeals(mealSuggestion)
        if (parsedOptions.isEmpty()) {
            com.bioos.ui.newui.BioCard(modifier = Modifier.padding(top = 6.dp)) {
                Text(mealSuggestion, style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.Text)
            }
        } else {
            Text("Zapisana propozycja na dziś — zostaje po zmianie zakładki.", style = MaterialTheme.typography.labelSmall, color = com.bioos.ui.newui.BioTokens.Accent, modifier = Modifier.padding(top = 4.dp))
            parsedOptions.forEach { opt ->
                com.bioos.ui.newui.BioCard(modifier = Modifier.padding(top = 6.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(opt.title, style = MaterialTheme.typography.titleSmall, color = com.bioos.ui.newui.BioTokens.Accent)
                        Text(com.bioos.core.ai.CoachReplyGuard.analyze(opt.details).plainText, style = MaterialTheme.typography.bodySmall, color = com.bioos.ui.newui.BioTokens.Text)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    val origin = mealSuggestion
                                    val cleanDesc = suggestionDescription(opt.title, opt.ingredientsText)
                                    val mealType = com.bioos.domain.dishes.MealType.defaultFor(tags = listOf(opt.title)).id
                                    optionReview.request(cleanDesc, { origin == mealSuggestion && policy === latest },
                                        onSaved = {}, policy = policy) {
                                        val approx = opt.approxMacros
                                        if (approx != null) {
                                            suggestionLogEntry(todayKey, opt, approx, mealTypeId = mealType)
                                        } else {
                                            val result = aiBridge.analyzeMealTextWithAiOrFallback(
                                                todayKey, opt.ingredientsText.ifBlank { opt.title }, config.aiProvider,
                                                config.activeModelName(), configRepo.getApiKey(config.aiProvider),
                                                configRepo.getApiKey(AiProvider.GROQ)
                                            )
                                            result?.takeIf { policy.accepts(opt.title, it.mealDescription) }?.copy(
                                                mealDescription = cleanDesc, mealType = result.mealType ?: mealType
                                            )
                                        }
                                    }
                                },
                                enabled = !loadingMeal,
                                modifier = Modifier.weight(1f)
                            ) { Text(if (loadingMeal) "Dodawanie…" else "Dodaj do dziennika") }
                            if (onEditSuggestedMeal != null) {
                                OutlinedButton(
                                    onClick = { onEditSuggestedMeal(suggestionDescription(opt.title, ""), opt.ingredientsText) },
                                    enabled = !loadingMeal,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Podmień z bazy") }
                            }
                        }
                    }
                }
            }
        }
    }
    com.bioos.ui.nutrition.MicroHintLine(dao, todayKey, profile, todayLogs.size)

    if (statusMessage.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80))
    }
}

private val optionPrefixRegex = Regex("""(?i)^opcja\s*\d+\s*[:.\-–]?\s*""")

/** Buduje czysty opis wpisu z propozycji AI (bez etykiety karty „Opcja 1:”). */
internal fun suggestionDescription(title: String, ingredientsText: String): String {
    val cleanTitle = title.trim()
        .replace(optionPrefixRegex, "")
        .trim()
        .ifEmpty { title.trim().ifEmpty { "Propozycja posiłku" } }
    val cleanIng = ingredientsText.trim()
    return if (cleanIng.isNotEmpty()) "$cleanTitle ($cleanIng)" else cleanTitle
}

/**
 * Tworzy wpis dziennika z pokazanej propozycji 1 posiłku AI:
 * - zachowuje dokładnie liczby kcal/B/T/W z karty jako szacunek AI,
 * - oznacza wszystkie 15 mikroelementów jako „brak danych” (zero nie udaje wartości),
 * - przypisuje typ posiłku (z nazwy opcji albo pory dnia).
 */
internal fun suggestionLogEntry(
    dayKey: String,
    opt: com.bioos.domain.nutrition.SuggestedMealOption,
    approx: com.bioos.domain.nutrition.ApproxMealMacros,
    timestampMs: Long = System.currentTimeMillis(),
    mealTypeId: String = com.bioos.domain.dishes.MealType.defaultFor(tags = listOf(opt.title)).id
): NutritionLogEntity {
    val allLegacy = com.bioos.domain.micro.Micro.entries.filter { it.legacy }.toSet()
    return com.bioos.core.ai.AiMicroFields.flag(
        NutritionLogEntity(
            dayKey = dayKey,
            timestampMs = timestampMs,
            mealDescription = suggestionDescription(opt.title, opt.ingredientsText),
            calories = approx.kcal,
            proteinG = approx.proteinG,
            fatG = approx.fatG,
            carbsG = approx.carbsG,
            needsAiSync = false,
            estimateSource = com.bioos.domain.nutrition.EstimateSource.AI,
            estimateConfirmed = false,
            mealType = mealTypeId
        ),
        allLegacy
    )
}
