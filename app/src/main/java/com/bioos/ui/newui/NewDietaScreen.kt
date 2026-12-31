package com.bioos.ui.newui

import com.bioos.ui.rememberLoadedState
import com.bioos.domain.nutrition.ProductLogTitle
import com.bioos.domain.nutrition.DiaryEnergy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.bioos.modules.nutrition.DiaryMealCopies

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import com.bioos.domain.dishes.MealType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.DietaSums
import com.bioos.domain.nutrition.HistoryView
import com.bioos.domain.nutrition.LogMacros
import com.bioos.domain.nutrition.MacroSums
import com.bioos.domain.nutrition.MealGroup
import com.bioos.domain.nutrition.MealGroups

/** Odstęp na dole listy: ostatnia karta i „Więcej” da się przewinąć ponad kolumnę FAB-ów (3 przyciski ≈ 200 dp + margines). */
val DIETA_BOTTOM_SPACE = 260.dp

/** FAB-y są ukryte przy otwartej klawiaturze (nie nachodzą na pola edycji). */
object DietaFabs { fun visible(imeVisible: Boolean): Boolean = !imeVisible }

/** Ile dni wstecz można podejrzeć (zgodnie z oknem 60 dni używanym przez statusy i wyniki celów). */
const val DIETA_PREVIEW_DAYS = 60
private val diaryMealOrder = listOf(MealType.BREAKFAST, MealType.SECOND_BREAKFAST, MealType.LUNCH, MealType.SNACK, MealType.DINNER, null)

/** Etykieta dnia w nawigatorze: „Dziś”, „Wczoraj” albo data dd.mm.rrrr. */
fun dietaDayLabel(offset: Int, dayKey: String): String = when (offset) { 0 -> "Dziś"; -1 -> "Wczoraj"; else -> PolishDates.formatDayKey(dayKey) }

/**
 * Dieta: dziennik w nowym interfejsie (plansza „Dieta: dziennik”). Nawigacja ‹ Dziś › pokazuje poprzednie dni WYŁĄCZNIE do podglądu (decyzja 113: bez edycji przeszłości);
 * wpisy dzisiejsze są edytowalne przez [todayEntry] (ta sama karta co w starym układzie: potwierdzenie, edycja, usunięcie z cofnięciem). Stare moduły (waga, jadłospis AI, zdjęcie+opis,
 * wpisywanie posiłku, historia) są pod „Więcej” ([more]). FAB-y prowadzą do Kuchni (głos) i Produktów (skan, szukanie) — niczego nie zapisują.
 */
@Composable
fun NewDietaScreen(
    todayKey: String, targets: MacroSums, dao: BioDao, todayLogs: List<NutritionLogEntity>?, statusMessage: String,
    undoBar: @Composable () -> Unit, todayEntry: @Composable (NutritionLogEntity) -> Unit, more: @Composable () -> Unit,
    onOpenKitchen: () -> Unit, onOpenScanner: () -> Unit, onOpenSearch: () -> Unit,
    onAddToMeal: ((MealType) -> Unit)? = null, loadProductSource: suspend (Long) -> String? = { null }, mealCopies: DiaryMealCopies? = null,
    dietMode: com.bioos.domain.nutrition.DietTrackingMode = com.bioos.domain.nutrition.DietTrackingMode.DETAILED,
    onDietModeChange: ((com.bioos.domain.nutrition.DietTrackingMode) -> Unit)? = null,
    todaySatiety: Int? = null,
    onRecordSatiety: ((Int?) -> Unit)? = null,
    simpleAdvice: com.bioos.domain.nutrition.SimpleDietAdvice? = null,
    loadProductsById: (suspend (Set<Long>) -> Map<Long, com.bioos.domain.products.ProductData>)? = null,
    initialShowMore: Boolean = false,
    onShowMoreChange: ((Boolean) -> Unit)? = null,
    onDeletePrevious: ((NutritionLogEntity, List<NutritionLogEntity>) -> Unit)? = null
) {
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var showMore by rememberSaveable { androidx.compose.runtime.mutableStateOf(initialShowMore) }
    val dayKey = DayKeys.plusDays(todayKey, offset.toLong())
    val isToday = offset == 0
    val previous = if (isToday) null else key(dayKey, dao) {
        remember(dao, dayKey) { dao.observeNutritionForDay(dayKey) }.collectAsState(initial = null).value
    }
    val logs = if (isToday) todayLogs else remember(previous) { previous?.map(ProductLogTitle::forDisplay) }
    val productsById by rememberLoadedState(emptyMap<Long, com.bioos.domain.products.ProductData>(), logs, loadProductsById) {
        val rows = logs.orEmpty()
        val loader = loadProductsById
        if (loader == null || rows.isEmpty()) {
            emptyMap()
        } else {
            val ids = com.bioos.domain.nutrition.ExactMacroSums.referencedProductIds(rows)
            if (ids.isEmpty()) emptyMap() else runCatching { loader(ids) }.getOrDefault(emptyMap())
        }
    }
    val eaten = logs?.takeIf { it.isNotEmpty() }?.let { rows ->
        com.bioos.domain.nutrition.ExactMacroSums.sum(rows, productsById)
    }
    val scope = rememberCoroutineScope()
    var pasteMessage by remember(dayKey) { mutableStateOf<String?>(null) }
    val yesterday = if (isToday && mealCopies != null) key(dayKey, dao) {
        remember { dao.observeNutritionForDay(DayKeys.plusDays(dayKey, -1)) }.collectAsState(initial = emptyList()).value
    } else emptyList()
    val yesterdayMeals = remember(yesterday) { yesterday.mapNotNull { MealType.fromId(it.mealType) }.toSet() }
    var preview by remember(dayKey) { mutableStateOf<Pair<MealType, List<NutritionLogEntity>>?>(null) }
    fun pasteRows(meal: MealType, plan: DiaryMealCopies.Plan) {
        val service = mealCopies ?: return
        pasteMessage = null
        scope.launch {
            try {
                if (!service.paste(dayKey, meal, plan) && service.pending.value.none { it.day == dayKey && it.meal == meal })
                    pasteMessage = "Nie wklejono posiłku. Sprawdź dzień i aktualne wpisy."
            } catch (e: android.database.SQLException) { pasteMessage = "! Nie udało się wkleić posiłku." }
        }
    }
    preview?.let { (meal, rows) ->
        MealCopyDialog(meal, rows, mealCopies, { preview = null }) { plan ->
            if (preview != null) {
                preview = null
                pasteRows(meal, plan)
            }
        }
    }
    val flags by remember(dao) { dao.observeIncompleteIntakes() }.collectAsState(initial = emptyList())
    val marked = flags.firstOrNull { it.dayKey == dayKey }
    var changing by remember(dayKey) { mutableStateOf(false) }
    val pendingCopies = mealCopies?.pending?.collectAsState()?.value.orEmpty().filter { it.day == dayKey }
    val groups = MealGroups.group(logs.orEmpty(), { it.mealType }, { it.calories }, { it.timestampMs }, includeEmptySnack = MealType.SNACK in yesterdayMeals)
        .sortedBy { diaryMealOrder.indexOf(it.type) }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().testTag("new_dieta")) {
        val actionsVisible = isToday && DietaFabs.visible(imeVisible)
        val floating = actionsVisible && maxHeight >= 750.dp
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                if (mealCopies != null) pendingCopies.forEach { batch -> key(batch) {
                    DiaryUndoNotice("Wklejono posiłek z wczoraj", "${batch.meal.label.replaceFirstChar { it.uppercase() }} · +${batch.kcal} kcal · liczba wpisów: ${batch.entries.size}", batch.expiresAt) {
                        scope.launch {
                            pasteMessage = try {
                                if (mealCopies.undo(batch)) "Cofnięto wklejenie · −${batch.kcal} kcal"
                                else "Cofnięcie jest już niedostępne."
                            } catch (e: android.database.SQLException) { "! Nie udało się cofnąć wklejenia." }
                        }
                    }
                } }
                pasteMessage?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = BioTokens.Text) }
                undoBar()
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("dieta_list"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (floating) DIETA_BOTTOM_SPACE else 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Dieta", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, color = BioTokens.Text)
                        val date = remember(dayKey) { LocalDate.parse(dayKey).format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("pl-PL"))) }
                        DayNavigator(dietaDayLabel(offset, dayKey), canPrev = offset > -DIETA_PREVIEW_DAYS, canNext = offset < 0,
                            onPrev = { offset = (offset - 1).coerceAtLeast(-DIETA_PREVIEW_DAYS) }, onNext = { offset = (offset + 1).coerceAtMost(0) },
                            dateLabel = if (offset >= -1) date else null)
                    }
                }
                if (logs == null) item { Text("Wczytywanie dziennika…", color = BioTokens.TextSecondary) }
                else {
                    item {
                        if (logs.isNotEmpty() || marked != null) {
                            androidx.compose.material3.TextButton(
                                enabled = !changing, modifier = Modifier.testTag("intake_status"),
                                onClick = {
                                    if (!changing) {
                                        changing = true
                                        scope.launch {
                                            try {
                                                val changed = dao.changeIntakeStatus(dayKey, marked, todayKey, System.currentTimeMillis())
                                                pasteMessage = if (changed) null else "Oznaczenie dnia już się zmieniło."
                                            } catch (_: android.database.SQLException) {
                                                pasteMessage = "Nie udało się zmienić oznaczenia dnia."
                                            } finally { changing = false }
                                        }
                                    }
                                }
                            ) { Text(if (marked == null) "Oznacz dzień jako niepełny" else "Dzień niepełny · usuń oznaczenie") }
                            if (marked != null) Text("Wpisy zostają w dzienniku. Spożycie pomijamy w ocenie celów, serii wpisów i nowych wyliczeniach. Wcześniejsze decyzje pozostają w historii.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        val candidates = remember(logs) {
                            logs.asSequence().filter { DiaryEnergy.mismatch(it) != null }
                                .mapNotNull(DiaryEnergy::productId).distinct().toList()
                        }
                        val hasLabelWarning = key(dayKey, candidates, loadProductSource) {
                            produceState(false) {
                                value = candidates.any { DiaryEnergy.isLabel(loadProductSource(it)) }
                            }.value
                        }
                        if (isToday && dietMode == com.bioos.domain.nutrition.DietTrackingMode.SIMPLE && simpleAdvice != null) {
                            SimpleDietModeCard(
                                advice = simpleAdvice,
                                eatenProteinG = eaten?.proteinG ?: 0,
                                onDietModeChange = onDietModeChange,
                                todaySatiety = todaySatiety,
                                onRecordSatiety = onRecordSatiety
                            )
                        } else {
                            DaySummaryCard(eaten, if (isToday) targets else null, dayKey, past = !isToday, hasLabelWarning = hasLabelWarning)
                        }
                    }
                    if (isToday && dietMode == com.bioos.domain.nutrition.DietTrackingMode.DETAILED && (onDietModeChange != null || onRecordSatiety != null)) {
                        item {
                            DietSatietyAndModeStrip(
                                dietMode = dietMode,
                                onDietModeChange = onDietModeChange,
                                todaySatiety = todaySatiety,
                                onRecordSatiety = onRecordSatiety,
                                simpleAdvice = simpleAdvice
                            )
                        }
                    }
                    items(groups, key = { "$dayKey:${it.label}" }) { g ->
                        val meal = g.type
                        val source = if (meal == null) emptyList() else yesterday.filter { it.mealType == meal.id }
                        val paste: (() -> Unit)? = if (meal != null && source.isNotEmpty()) ({
                            pasteRows(meal, DiaryMealCopies.Plan(source, source.map { it.id }.toSet()))
                        }) else null
                        val mealExact = remember(g.items, productsById) { com.bioos.domain.nutrition.ExactMacroSums.sum(g.items, productsById) }
                        MealGroupCard(g, onAdd = if (isToday) onAddToMeal else null, onPaste = paste, pasteEnabled = pendingCopies.none { it.meal == meal }, exactSums = mealExact,
                            onCustomize = if (paste != null && meal != null) ({ preview = meal to source }) else null) { e ->
                            if (isToday) todayEntry(e) else {
                                DiaryEntryRow(e, loadProductSource = loadProductSource)
                                if (previous != null && onDeletePrevious != null) {
                                    val snapshot = previous.firstOrNull { it.id == e.id }
                                    if (snapshot != null) androidx.compose.material3.TextButton(
                                        onClick = { onDeletePrevious(snapshot, previous) },
                                        modifier = Modifier.testTag("delete_past_${e.id}")
                                    ) { Text("Usuń wpis z dnia ${PolishDates.formatDayKey(dayKey)}") }
                                }
                            }
                        }
                    }
                }
                if (isToday && statusMessage.isNotEmpty()) item { Text(statusMessage, fontSize = 12.sp, color = BioTokens.Text, modifier = Modifier.testTag("dieta_status")) }
                if (isToday) item {
                    BioButton(if (showMore) "Mniej" else "Więcej", { showMore = !showMore; onShowMoreChange?.invoke(showMore) }, Modifier.fillMaxWidth().testTag("dieta_more"), kind = BioButtonKind.OUTLINED)
                }
                if (isToday && showMore) item { Column(Modifier.testTag("dieta_more_content"), verticalArrangement = Arrangement.spacedBy(10.dp)) { more() } }
            }
            if (actionsVisible && !floating) {
                Row(Modifier.fillMaxWidth().background(BioTokens.Background).padding(horizontal = 16.dp, vertical = 6.dp).testTag("dieta_fabs"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    DiaryShortcut("Skan kodu", "Skanuj kod kreskowy", Icons.Outlined.QrCodeScanner, onOpenScanner, Modifier.weight(1f))
                    DiaryShortcut("Szukaj", "Szukaj produktu i dodaj do dziennika", Icons.Default.Search, onOpenSearch, Modifier.weight(1f))
                    BioButton("Dodaj głosem", onOpenKitchen, Modifier.weight(2.4f), height = BioTokens.ActionHeight,
                        contentDescription = "Dodaj głosem (dyktuj posiłek)", icon = Icons.Default.Mic)
                }
            }
        }
        if (floating) Column(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp).testTag("dieta_fabs"), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BioFab("Skan kodu", onOpenScanner, icon = Icons.Outlined.QrCodeScanner, contentDescription = "Skanuj kod kreskowy")
            BioFab("Szukaj produktu", onOpenSearch, icon = Icons.Default.Search, contentDescription = "Szukaj produktu i dodaj do dziennika")
            BioFab("Dodaj głosem", onOpenKitchen, icon = Icons.Default.Mic, primary = true, contentDescription = "Dodaj głosem (dyktuj posiłek)")
        }
    }
}

@Composable
private fun DiaryShortcut(label: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier) {
    Surface(onClick = onClick, modifier = modifier.heightIn(min = BioTokens.ActionHeight),
        color = BioTokens.SurfaceRaised, contentColor = BioTokens.Text, shape = BioTokens.shapes.medium) {
        Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, description, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun DaySummaryCard(eaten: MacroSums?, target: MacroSums?, dayKey: String, past: Boolean, hasLabelWarning: Boolean = false) {
    BioCard(Modifier.testTag("day_summary")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                BioSectionLabel("Spożyto")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(eaten?.kcal?.let(::groupDigits) ?: "—", style = MaterialTheme.typography.headlineMedium,
                        color = BioTokens.Text, modifier = Modifier.testTag("summary_kcal"))
                    Text(target?.let { " / ${groupDigits(it.kcal)} kcal" } ?: " kcal",
                        style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                }
            }
            if (target != null) Column(horizontalAlignment = Alignment.End) {
                BioSectionLabel("Pozostało")
                Text(eaten?.remainingTo(target)?.kcal?.let { "${groupDigits(it)} kcal" } ?: "—",
                    style = MaterialTheme.typography.titleMedium, color = BioTokens.Accent)
            }
        }
        if (target != null) DiaryProgress(eaten?.kcal, target.kcal, BioTokens.Accent, Modifier.padding(top = 10.dp), 8.dp)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MacroCell("Białko", eaten?.proteinG, target?.proteinG, BioTokens.DataBlue, Modifier.weight(1f))
            MacroCell("Tłuszcz", eaten?.fatG, target?.fatG, BioTokens.Warn, Modifier.weight(1f))
            MacroCell("Węgle", eaten?.carbsG, target?.carbsG, BioTokens.Accent, Modifier.weight(1f))
        }
        if (hasLabelWarning) {
            Text("! Rozbieżność kcal na etykiecie", style = MaterialTheme.typography.labelMedium, color = BioTokens.Warn,
                modifier = Modifier.padding(top = 8.dp))
            Text("Bilans dnia uwzględnia kcal z etykiety. Przy oznaczonym wpisie widać też energię z makroskładników.",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        }
        if (past) {
            val incomplete = eaten != null && !HistoryView.isComplete(eaten.kcal)
            val note = when {
                eaten == null -> " Brak wpisów."
                incomplete -> " Dzień niepełny (poniżej 1000 kcal)."
                else -> ""
            }
            Text("Podgląd dnia ${PolishDates.formatDayKey(dayKey)} — bez edycji.$note",
                style = MaterialTheme.typography.bodySmall, color = if (incomplete) BioTokens.Warn else BioTokens.TextSecondary,
                modifier = Modifier.padding(top = 8.dp).testTag("past_note"))
        }
    }
}

@Composable
private fun DiaryProgress(value: Int?, goal: Int, tint: Color, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 4.dp) {
    Box(modifier.fillMaxWidth().height(height).background(BioTokens.Outline, CircleShape)) {
        Box(Modifier.fillMaxWidth(ringFraction(value, goal)).height(height).background(tint, CircleShape))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroCell(label: String, value: Int?, goal: Int?, color: Color, modifier: Modifier) {
    Column(modifier.background(BioTokens.Background, BioTokens.shapes.small).padding(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = BioTokens.Text)
            if (value != null && goal != null && goal > 0) Text("${(100.0 * value / goal).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall, color = color)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value?.toString() ?: "—", style = MaterialTheme.typography.titleMedium, color = color)
            Text(goal?.let { "/ $it g" } ?: "g", modifier = Modifier.align(Alignment.Bottom),
                style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
        }
        if (goal != null) DiaryProgress(value, goal, color, Modifier.padding(top = 6.dp))
    }
}

@Composable
fun MealGroupCard(g: MealGroup<NutritionLogEntity>, onAdd: ((MealType) -> Unit)?, onPaste: (() -> Unit)? = null, pasteEnabled: Boolean = true,
                  exactSums: MacroSums? = null, onCustomize: (() -> Unit)? = null,
                  entry: @Composable (NutritionLogEntity) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val icon = when (g.type) {
        MealType.BREAKFAST -> Icons.Outlined.WbTwilight
        MealType.SECOND_BREAKFAST -> Icons.Outlined.BrunchDining
        MealType.LUNCH -> Icons.Outlined.WbSunny
        MealType.SNACK -> Icons.Outlined.LocalCafe
        MealType.DINNER -> Icons.Outlined.Bedtime
        null -> Icons.Outlined.Restaurant
    }
    BioCard(Modifier.testTag("meal_${g.type?.id ?: "NONE"}")) {
        val toggle = if (g.isEmpty) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = if (expanded) "Zwiń posiłek" else "Rozwiń posiłek") { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "Rozwinięty" else "Zwinięty" }
        Row(Modifier.fillMaxWidth().then(toggle).heightIn(min = BioTokens.MinTouch),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (g.type == MealType.LUNCH) BioTokens.Warn else BioTokens.Accent, modifier = Modifier.size(20.dp))
            Text(g.label, style = MaterialTheme.typography.titleSmall, color = BioTokens.Text, modifier = Modifier.weight(0.85f))
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1.15f, fill = false)) {
                val shownKcal = exactSums?.kcal ?: g.kcal
                val shownP = exactSums?.proteinG ?: g.items.sumOf { it.proteinG }
                val shownF = exactSums?.fatG ?: g.items.sumOf { it.fatG }
                val shownC = exactSums?.carbsG ?: g.items.sumOf { it.carbsG }
                Text(if (g.isEmpty) "jeszcze pusto" else "${groupDigits(shownKcal)} kcal", style = MaterialTheme.typography.labelLarge,
                    color = if (g.isEmpty) BioTokens.TextSecondary else BioTokens.Text, modifier = Modifier.testTag("meal_kcal"))
                if (!g.isEmpty) Text("B: $shownP g · T: $shownF g · W: $shownC g",
                    style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            if (!g.isEmpty) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = BioTokens.TextSecondary, modifier = Modifier.size(18.dp))
        }
        if (expanded) g.items.forEach { e ->
            HorizontalDivider(color = BioTokens.Outline)
            entry(e)
        }
        val meal = g.type
        if (onPaste != null && (expanded || g.isEmpty)) {
            BioButton("Wklej posiłek z wczoraj", onPaste, Modifier.fillMaxWidth().padding(top = 6.dp).testTag("paste_${meal?.id}"),
                kind = BioButtonKind.OUTLINED, enabled = pasteEnabled)
            if (onCustomize != null) androidx.compose.material3.TextButton(
                onClick = onCustomize, enabled = pasteEnabled, modifier = Modifier.testTag("customize_${meal?.id}")
            ) { Text("Dostosuj przed wklejeniem") }
        }
        if (onAdd != null && meal != null && (expanded || g.isEmpty)) {
            val label = when (meal) {
                MealType.BREAKFAST -> "Dodaj do śniadania"
                MealType.SECOND_BREAKFAST -> "Dodaj do drugiego śniadania"
                MealType.LUNCH -> "Dodaj do obiadu"
                MealType.SNACK -> "Dodaj do przekąski"
                MealType.DINNER -> "Dodaj do kolacji"
            }
            BioButton(label, { onAdd(meal) }, Modifier.align(Alignment.Start).padding(top = 6.dp).testTag("add_${meal.id}"),
                kind = BioButtonKind.OUTLINED, icon = Icons.Outlined.Add)
        }
    }
}

@Composable
private fun SimpleDietModeCard(
    advice: com.bioos.domain.nutrition.SimpleDietAdvice,
    eatenProteinG: Int,
    onDietModeChange: ((com.bioos.domain.nutrition.DietTrackingMode) -> Unit)?,
    todaySatiety: Int?,
    onRecordSatiety: ((Int?) -> Unit)?
) {
    val tone = when (advice.action) {
        com.bioos.domain.nutrition.SimpleDietAction.REDISTRIBUTE_OVERFULL,
        com.bioos.domain.nutrition.SimpleDietAction.REDUCE_FOOD -> BioTone.WARN
        com.bioos.domain.nutrition.SimpleDietAction.KEEP_CURRENT -> BioTone.OK
        else -> BioTone.NEUTRAL
    }
    BioCard(Modifier.testTag("simple_diet_card"), tone = tone) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            BioSectionLabel("Tryb prosty diety", tone = tone)
            if (onDietModeChange != null) {
                BioChip(
                    text = "Tryb dokładny",
                    onClick = { onDietModeChange(com.bioos.domain.nutrition.DietTrackingMode.DETAILED) },
                    tone = BioTone.NEUTRAL,
                    modifier = Modifier.testTag("diet_mode_detailed")
                )
            }
        }
        Text(advice.headline, style = MaterialTheme.typography.titleMedium, color = BioTokens.Text, modifier = Modifier.padding(top = 6.dp))
        Text(advice.foodAction, style = MaterialTheme.typography.bodyMedium, color = BioTokens.Text, modifier = Modifier.padding(top = 4.dp))
        Text(advice.explanation, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 4.dp))
        val proteinTargetMin = advice.proteinRange.minG.coerceAtLeast(1)
        val proteinProgress = (eatenProteinG.toFloat() / proteinTargetMin.toFloat()).coerceIn(0f, 1f)
        Text(
            "Białko dziś: $eatenProteinG g z ${advice.proteinRange.minG}–${advice.proteinRange.maxG} g (${com.bioos.domain.format.PolishNumbers.dec1(advice.proteinRange.minPerKg)}–${com.bioos.domain.format.PolishNumbers.dec1(advice.proteinRange.maxPerKg)} g/kg)",
            style = MaterialTheme.typography.labelMedium,
            color = if (eatenProteinG >= advice.proteinRange.minG) BioTokens.Accent else BioTokens.DataBlue,
            modifier = Modifier.padding(top = 8.dp).testTag("simple_diet_protein")
        )
        androidx.compose.material3.LinearProgressIndicator(
            progress = { proteinProgress },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp),
            color = if (eatenProteinG >= advice.proteinRange.minG) BioTokens.Accent else BioTokens.DataBlue,
            trackColor = BioTokens.SurfaceRaised
        )
        if (onRecordSatiety != null) {
            SatietyRow(todaySatiety = todaySatiety, onRecordSatiety = onRecordSatiety, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun DietSatietyAndModeStrip(
    dietMode: com.bioos.domain.nutrition.DietTrackingMode,
    onDietModeChange: ((com.bioos.domain.nutrition.DietTrackingMode) -> Unit)?,
    todaySatiety: Int?,
    onRecordSatiety: ((Int?) -> Unit)?,
    simpleAdvice: com.bioos.domain.nutrition.SimpleDietAdvice?
) {
    BioCard(Modifier.testTag("diet_satiety_card")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            BioSectionLabel("Sytość i tryb diety")
            if (onDietModeChange != null) {
                BioChip(
                    text = if (dietMode == com.bioos.domain.nutrition.DietTrackingMode.DETAILED) "Przełącz na tryb prosty" else "Tryb dokładny",
                    onClick = {
                        onDietModeChange(
                            if (dietMode == com.bioos.domain.nutrition.DietTrackingMode.DETAILED)
                                com.bioos.domain.nutrition.DietTrackingMode.SIMPLE
                            else com.bioos.domain.nutrition.DietTrackingMode.DETAILED
                        )
                    },
                    tone = BioTone.NEUTRAL,
                    modifier = Modifier.testTag("diet_mode_toggle")
                )
            }
        }
        if (onRecordSatiety != null) {
            SatietyRow(todaySatiety = todaySatiety, onRecordSatiety = onRecordSatiety, modifier = Modifier.padding(top = 6.dp))
        }
        simpleAdvice?.let { adv ->
            Text(
                "Przedział białka: ${adv.proteinRange.minG}–${adv.proteinRange.maxG} g/dzień",
                style = MaterialTheme.typography.bodySmall,
                color = BioTokens.DataBlue,
                modifier = Modifier.padding(top = 6.dp)
            )
            if (adv.action == com.bioos.domain.nutrition.SimpleDietAction.REDISTRIBUTE_OVERFULL) {
                Text(adv.foodAction, style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun SatietyRow(todaySatiety: Int?, onRecordSatiety: (Int?) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val current = com.bioos.domain.nutrition.SatietyLevel.fromScore(todaySatiety)
        Text(
            if (current != null) "Sytość dziś: ${current.score}/5 · ${current.label}" else "Sytość dziś (1 = głodny, 5 = przejedzony):",
            style = MaterialTheme.typography.bodySmall,
            color = BioTokens.TextSecondary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        BioChipRow(Modifier.testTag("satiety_chips")) {
            com.bioos.domain.nutrition.SatietyLevel.entries.forEach { lvl ->
                BioChip(
                    text = "${lvl.score}",
                    onClick = { onRecordSatiety(if (todaySatiety == lvl.score) null else lvl.score) },
                    tone = if (todaySatiety == lvl.score) BioTone.OK else BioTone.NEUTRAL,
                    modifier = Modifier.testTag("satiety_${lvl.score}")
                )
            }
        }
        if (current != null) {
            Text(
                "Dotknij ponownie wybranej cyfry, aby wyczyścić.",
                style = MaterialTheme.typography.labelSmall,
                color = BioTokens.TextSecondary,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
    }
}
