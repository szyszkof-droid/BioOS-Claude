package com.bioos.ui.dishes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.data.dishes.DishLibraryService
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.LibraryResult
import com.bioos.data.dishes.LogMealResult
import com.bioos.data.dishes.PortionSpec
import com.bioos.data.dishes.RecipeImportResult
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.products.ProductRepository
import com.bioos.domain.dishes.RecipePrompts
import com.bioos.ui.newui.BioChip
import com.bioos.ui.newui.BioChipRow
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import com.bioos.domain.dishes.RecipeLang
import com.bioos.domain.dishes.RecipeLanguage
import com.bioos.domain.dishes.RecipeText
import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishFilter
import com.bioos.domain.dishes.DishLibrary
import com.bioos.domain.dishes.DishSort
import com.bioos.domain.dishes.MealType
import kotlinx.coroutines.launch

/** Usługi potrzebne zakładkom „Moje dania” i „Moje przepisy”. */
class DishUiDeps(
    val library: DishLibraryService, val dishService: DishService, val products: ProductRepository, val importService: RecipeImportService,
    val recipeKitchen: com.bioos.data.dishes.RecipeKitchenService,
    val recipes: com.bioos.data.dishes.RecipeService, val catalog: com.bioos.domain.kitchen.ProductCatalog, val configProvider: () -> com.bioos.core.config.ConfigRepository, val linkImport: com.bioos.data.dishes.RecipeLinkService, val shared: kotlinx.coroutines.flow.MutableStateFlow<String?>,
    /** Pamięć wyborów składników (zapis po wyborze produktu) i stan indeksu rozpoznawania („indeks w budowie” przy próbie importu). */
    val choiceMemory: com.bioos.domain.ingredients.ChoiceMemory? = null, val indexState: kotlinx.coroutines.flow.StateFlow<com.bioos.data.ingredients.IndexState>? = null,
    val openKitchen: (Long) -> Unit
)

/** Jedna lista „Moje dania” (danie z krokami = przepis; filtr „z krokami”). Import z tekstu i z linku zapisuje się jako danie z krokami. */
enum class LibraryMode(val title: String) { DISHES("Moje dania") }

// Jedno danie może być otwierane wielokrotnie, także bez ponownego odczytu z bazy.
internal class PortionDialogState {
    class Request(val card: DishCard)

    var current by mutableStateOf<Request?>(null)
        private set

    fun open(card: DishCard) {
        current = Request(card)
    }

    /** Zamknij tylko to otwarcie, które wywołało akcję, przed rozpoczęciem zapisu. */
    fun finish(request: Request): Boolean {
        if (current !== request) return false
        current = null
        return true
    }
}

private sealed class Nav {
    object List : Nav()
    data class Form(val state: RecipeFormState) : Nav()
}

private const val PREVIEW_RECENT = 3

/** Lista dań albo przepisów: wyszukiwanie, ulubione, ostatnio użyte, filtry czasu i białka, akcje (porcja do dziennika, edytuj, duplikuj, usuń). Cały ekran jest jedną listą (bez zagnieżdżonego przewijania). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DishLibraryScreen(mode: LibraryMode, deps: DishUiDeps, newUi: Boolean = com.bioos.ui.newui.defaultNewUi()) {
    val scope = rememberCoroutineScope()
    val cards by deps.library.cards().collectAsState(initial = emptyList())
    val routeSaver = com.bioos.ui.draftSaver<Nav>(
        { route -> (route as? Nav.Form)?.state?.let(::recipeFields) },
        { fields -> Nav.Form(readRecipeFields(fields)) }
    )
    var nav by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = routeSaver) { mutableStateOf<Nav>(Nav.List) }
    var message by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var maxMinutes by remember { mutableStateOf<Int?>(null) }
    var minProtein by remember { mutableStateOf<Int?>(null) }
    var sort by remember { mutableStateOf(DishSort.RECENT) }
    var toDelete by remember { mutableStateOf<DishCard?>(null) }
    val portions = remember { PortionDialogState() }
    BackHandler(enabled = nav !is Nav.List) { nav = Nav.List }

    when (val n = nav) {
        is Nav.Form -> { RecipeFormScreen(n.state, deps, onDone = { msg -> if (msg != null) message = msg; nav = Nav.List }); return }
        Nav.List -> {}
    }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null }, title = { Text("Usunąć „${c.name}”?") },
            text = { Text("Wpisy w dzienniku zostają bez zmian.") },
            confirmButton = { TextButton(onClick = { scope.launch { message = (deps.library.delete(c.id) as? LibraryResult.Ok)?.message ?: "Nie ma już tego dania." }; toDelete = null }) { Text("Usuń") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Anuluj") } }
        )
    }
    portions.current?.let { request ->
        androidx.compose.runtime.key(request) {
            val c = request.card
            AddPortionDialog(c, onDismiss = { portions.finish(request) }) { spec, meal, toDraft ->
                if (!portions.finish(request)) return@AddPortionDialog
                scope.launch {
                    message = if (!toDraft) describe(deps.dishService.logPortion(c.id, spec, meal))
                    else when (val r = deps.dishService.portionIngredients(c.id, spec)) {
                        is com.bioos.data.dishes.PortionDraft.Ok -> deps.recipeKitchen.openPortionDraft("Zjedzone: ${c.name}", r.ingredients).also { deps.openKitchen(it) }.let { "Otwarto szkic w Kuchni: ${r.description}." }
                        is com.bioos.data.dishes.PortionDraft.Failed -> r.message
                    }
                }
            }
        }
    }

    val base = cards
    val filter = DishFilter(query, favoritesOnly, maxMinutes, minProtein)
    val shown = remember(base, filter, sort) { DishLibrary.apply(base, filter, sort) }
    val recent = remember(base) { DishLibrary.recent(base, PREVIEW_RECENT) }
    val opened = remember(base) { DishLibrary.recentlyOpened(base, PREVIEW_RECENT) }
    val filtering = query.isNotBlank() || favoritesOnly || maxMinutes != null || minProtein != null
    val sec = remember(opened, recent, shown, filtering) { DishLibrary.sections(opened, recent, shown, filtering) }

    if (newUi) {
        com.bioos.ui.newui.NewDishesList(
            message = message, onDismissMessage = { message = null }, isEmpty = base.isEmpty(), query = query, onQuery = { query = it }, favoritesOnly = favoritesOnly, onFavorites = { favoritesOnly = !favoritesOnly },
            maxMinutes = maxMinutes, onMaxMinutes = { maxMinutes = it }, minProtein = minProtein, onMinProtein = { minProtein = it }, sort = sort, onSort = { sort = it },
            sections = sec, shownCount = shown.size, onNew = { nav = Nav.Form(RecipeFormState.empty(false)) },
            card = { c ->
                com.bioos.ui.newui.NewDishCardView(
                    c, onFavorite = { scope.launch { deps.library.toggleFavorite(c.id) } }, onLog = { portions.open(c) }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) },
                    onDuplicate = { scope.launch { message = (deps.library.duplicate(c.id, cards.map { it.name }) as? LibraryResult.Ok)?.message ?: "Nie udało się zduplikować." } },
                    onDelete = { toDelete = c }
                )
            }
        )
        return
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Spacer8() }
        message?.let { m ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); TextButton(onClick = { message = null }) { Text("OK") }
                    }
                }
            }
        }
        item {
            com.bioos.ui.common.ButtonRow {
                Button(onClick = { nav = Nav.Form(RecipeFormState.empty(false)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Nowe danie") }
            }
        }
        item {
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Szukaj (nazwa, tag, składnik)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly }, label = { Text("Ulubione") }, modifier = Modifier.heightIn(min = 48.dp))
                listOf(15, 30, 45).forEach { m -> FilterChip(selected = maxMinutes == m, onClick = { maxMinutes = if (maxMinutes == m) null else m }, label = { Text("do $m min") }, modifier = Modifier.heightIn(min = 48.dp)) }
                listOf(20, 30, 40).forEach { p -> FilterChip(selected = minProtein == p, onClick = { minProtein = if (minProtein == p) null else p }, label = { Text("B ≥ $p g/porcję") }, modifier = Modifier.heightIn(min = 48.dp)) }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DishSort.entries.forEach { s -> FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) }, modifier = Modifier.heightIn(min = 48.dp)) }
            }
        }
        if (sec.opened.isNotEmpty()) {
            item { Text("Ostatnio otwierane", style = MaterialTheme.typography.titleSmall) }
            items(sec.opened, key = { "o-${it.id}" }) { c -> DishCardView(c, deps, onLog = { portions.open(c) }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) }, onDelete = { toDelete = c }, onMessage = { message = it }, names = cards.map { it.name }) }
        }
        if (sec.recent.isNotEmpty()) {
            item { Text("Ostatnio użyte", style = MaterialTheme.typography.titleSmall) }
            items(sec.recent, key = { "r-${it.id}" }) { c -> DishCardView(c, deps, onLog = { portions.open(c) }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) }, onDelete = { toDelete = c }, onMessage = { message = it }, names = cards.map { it.name }) }
        }
        if (sec.hasPreview && sec.rest.isNotEmpty()) item { Text("Pozostałe (${sec.rest.size})", style = MaterialTheme.typography.titleSmall) }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (base.isEmpty()) "Nie masz jeszcze dań. Zapisz danie z czatu Kuchni („Zapisz jako danie”), dodaj nowe albo zrób je z przepisu („Moje przepisy” → Zrobione)."
                    else "Nic nie pasuje do filtrów.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        items(sec.rest, key = { it.id }) { c -> DishCardView(c, deps, onLog = { portions.open(c) }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) }, onDelete = { toDelete = c }, onMessage = { message = it }, names = cards.map { it.name }) }
        item { Spacer8() }
    }
}

@Composable
private fun Spacer8() = androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))

private fun describe(r: LogMealResult): String = when (r) {
    is LogMealResult.Logged -> "Dodano do dziennika: ${r.entry.description} — ${r.entry.kcal} kcal."
    is LogMealResult.Rejected -> r.message
}

@Composable
private fun DishCardView(c: DishCard, deps: DishUiDeps, onLog: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onMessage: (String) -> Unit, names: List<String>) {
    val scope = rememberCoroutineScope()
    var expanded by remember(c.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = if (c.favorite) FontWeight.Bold else FontWeight.Normal)
                    Text(
                        buildString {
                            append("${c.kcal} kcal • B ${c.proteinG} g")
                            c.energyBasis?.let { append(" • $it") }
                            c.portions?.let { append(" • ${com.bioos.domain.format.PolishNumbers.portions(it)} (B ${"%.0f".format(c.proteinPerPortionG)} g/porcję)") }
                            c.prepMinutes?.let { append(" • $it min") }
                            if (c.isRecipe) append(" • przepis")
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (c.tags.isNotEmpty()) Text(c.tags.joinToString(" · ") { "#$it" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    if (!c.estimateConfirmed) Text("Wartości do potwierdzenia !", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                IconButton(onClick = { scope.launch { deps.library.toggleFavorite(c.id) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(if (c.favorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = if (c.favorite) "Usuń z ulubionych" else "Dodaj do ulubionych")
                }
            }
            if (c.ingredientsSummary.isNotBlank()) Text(c.ingredientsSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (c.steps.isNotEmpty() || c.notes.isNotBlank()) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (expanded) "Ukryj kroki" else "Pokaż kroki (${c.steps.size})") }
                if (expanded) {
                    c.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall) }
                    if (c.notes.isNotBlank()) Text("Notatki: ${c.notes}", style = MaterialTheme.typography.bodySmall)
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // danie: „Zjadłem” (gramy albo porcje → dziennik lub szkic Kuchni), edycja, duplikat; Gotuj / Otwórz w Kuchni / Zrobiłem są w „Moje przepisy”
                OutlinedButton(onClick = onLog, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zjedzone") }
                OutlinedButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edytuj") }
                OutlinedButton(onClick = { scope.launch { onMessage((deps.library.duplicate(c.id, names) as? LibraryResult.Ok)?.message ?: "Nie udało się zduplikować.") } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Duplikuj") }
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPortionDialog(c: DishCard, onDismiss: () -> Unit, onConfirm: (PortionSpec, MealType, Boolean) -> Unit) {
    var toDraft by remember { mutableStateOf(false) }
    val hasPortions = c.portions != null
    var byPortions by remember { mutableStateOf(hasPortions) }
    var amount by remember { mutableStateOf(if (hasPortions) "1" else "") }
    var meal by remember(c.id) { mutableStateOf(MealType.defaultFor(tags = c.tags)) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BioTokens.Surface,
        titleContentColor = BioTokens.Text,
        textContentColor = BioTokens.Text,
        title = { Text("Zjedzone: ${c.name}", color = BioTokens.Text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                c.energyBasis?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (hasPortions) BioChipRow {
                    BioChip("Porcje", { byPortions = true; amount = "1" }, tone = if (byPortions) BioTone.OK else BioTone.NEUTRAL)
                    BioChip("Gramy", { byPortions = false; amount = "" }, tone = if (!byPortions) BioTone.OK else BioTone.NEUTRAL)
                }
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it; error = null }, singleLine = true,
                    label = { Text(if (byPortions) "Liczba porcji (z ${c.portions})" else "Gramy (całe danie: ${c.weightG} g)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                val value = amount.trim().replace(',', '.').toDoubleOrNull()
                c.portionLabel(value, byPortions)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                BioChipRow {
                    BioChip("Do dziennika", { toDraft = false }, tone = if (!toDraft) BioTone.OK else BioTone.NEUTRAL)
                    BioChip("Do szkicu w Kuchni", { toDraft = true }, tone = if (toDraft) BioTone.OK else BioTone.NEUTRAL)
                }
                if (!toDraft) BioChipRow {
                    MealType.entries.forEach { m -> BioChip(m.label, { meal = m }, tone = if (meal == m) BioTone.OK else BioTone.NEUTRAL) }
                }
                error?.let { Text(it, color = BioTokens.Warn) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = amount.trim().replace(',', '.').toDoubleOrNull()
                if (v == null || v <= 0.0) error = "Podaj liczbę większą od 0."
                else onConfirm(if (byPortions) PortionSpec.Portions(v) else PortionSpec.Grams(v), meal, toDraft)
            }) { Text(if (toDraft) "Otwórz szkic" else "Dodaj", color = BioTokens.Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj", color = BioTokens.TextSecondary) } }
    )
}

/** Wklejanie tekstu przepisu: AI porządkuje w strukturę, kod dopasowuje składniki do bazy; wynik to szkic do poprawki — nic nie jest zapisane. */
@Composable
internal fun PasteRecipeScreen(deps: DishUiDeps, onDraft: (RecipeFormState) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // układ: nagłówek u góry, pole tekstu zajmuje resztę (ograniczona wysokość, własne przewijanie), przyciski przypięte u dołu — zawsze osiągalne, także z klawiaturą i bardzo długim tekstem
    val tooLong = text.length > RecipePrompts.MAX_TEXT
    // język tekstu: obcy → tłumaczenie przez AI (tekst idzie do dostawcy AI)
    val cleaned = remember(text) { if (text.length < 20) null else RecipeText.clean(text) }
    val lang = remember(cleaned) { cleaned?.let { RecipeLanguage.detect(it.text) } ?: RecipeLang.PL }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Importuj przepis z tekstu", style = MaterialTheme.typography.titleLarge)
        if (text.isEmpty()) Text(
            "Opcja lokalna rozdzieli składniki i kroki według nagłówków. Opcjonalnie AI uporządkuje tekst w składniki z gramaturami, kroki i czas (do AI idzie wklejony tekst bez linków). Ilości (gramy, ml, łyżki, szklanki) przelicza aplikacja z danych produktów; składniki z szacunków AI albo z internetu będą oznaczone „!”. " +
                "Powstanie szkic roboczy na liście przepisów — zapis gotowego przepisu wymaga potwierdzenia.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = text, enabled = !busy, onValueChange = { text = it; error = null }, label = { Text("Tekst przepisu") },
            modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp)
        )
        Text(
            "${text.length} znaków" + if (tooLong) " — do AI pójdzie tylko pierwsze ${RecipePrompts.MAX_TEXT}; skróć tekst (np. bez komentarzy), żeby nie stracić kroków." else "",
            style = MaterialTheme.typography.labelSmall, color = if (tooLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (lang != RecipeLang.PL) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Tekst nie jest po polsku (${if (lang == RecipeLang.EN) "angielski" else "inny język"}). Po kliknięciu „Uporządkuj przez AI” tytuł, kroki i nazwy składników zostaną przetłumaczone przez AI — tekst idzie do dostawcy AI. " +
                        "Ilości i jednostki (oz, lb, cups, łyżki, °F, cale) przeliczy aplikacja, nie AI. Oryginał zobaczysz w szkicu („Pokaż oryginał”).",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        IndexBuildingNote(deps, busy)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 4) }
        fun importText(local: Boolean) {
            if (busy) return
            val snapshot = text
            busy = true
            error = null
            scope.launch {
                try {
                    val result = if (local) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        deps.importService.structureLocally(snapshot)
                    } else deps.importService.structure(snapshot)
                    when (val r = result) {
                        is RecipeImportResult.Draft -> onDraft(RecipeFormState.fromImport(r.draft))
                        is RecipeImportResult.Failed -> error = r.message
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = "Nie udało się odczytać przepisu. Sprawdź tekst i spróbuj ponownie."
                } finally {
                    busy = false
                }
            }
        }
        Button(onClick = { importText(true) }, enabled = !busy && text.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Uporządkuj lokalnie bez AI")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { importText(false) }, enabled = !busy && text.isNotBlank(), modifier = Modifier.weight(1f)) {
                Text("Uporządkuj przez AI")
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wstecz") }
        }
    }
}

/** Import przepisu z linku: pole adresu, pobranie TYLKO po kliknięciu, podgląd do poprawy; tekst strony do AI wyłącznie po potwierdzeniu. */
@Composable
internal fun LinkRecipeScreen(deps: DishUiDeps, initial: String, onDraft: (RecipeFormState) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsAi by remember { mutableStateOf<com.bioos.data.dishes.LinkImportResult.NeedsAi?>(null) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun handle(r: com.bioos.data.dishes.LinkImportResult) {
        when (r) {
            is com.bioos.data.dishes.LinkImportResult.Draft -> onDraft(RecipeFormState.fromImport(r.draft))
            is com.bioos.data.dishes.LinkImportResult.NeedsAi -> needsAi = r
            is com.bioos.data.dishes.LinkImportResult.Failed -> error = r.message
        }
    }
    // „Pobierz” działa tak samo z przycisku i z akcji IME (klawisz „Przejdź” na klawiaturze) — bez potrzeby zamykania klawiatury
    fun fetch() {
        if (busy || input.isBlank()) return
        keyboard?.hide()
        busy = true; error = null; needsAi = null
        scope.launch { handle(deps.linkImport.fetchAndParse(input)); busy = false }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Importuj przepis z linku", style = MaterialTheme.typography.titleLarge)
        // treść przewijana (karta „Wyślij tekst do AI” zawsze osiągalna, także z klawiaturą); przyciski „Pobierz” i „Wstecz” zostają przypięte u dołu
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Pobieram jedną stronę, tylko po kliknięciu (https, do ok. 2 MB). Jeśli strona ma dane przepisu (schema.org), układam je w kodzie — nic nie idzie do AI. " +
                "W przeciwnym razie zapytam, czy wysłać tekst strony do dostawcy AI. Instagram, TikTok i Facebook wymagają logowania — tam wklej opis albo tekst przepisu.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(input, { input = it; error = null; needsAi = null }, label = { Text("Adres strony (https://…)") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Go),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { fetch() }))
        TextButton(onClick = { clipboard.getText()?.text?.let { input = it; error = null; needsAi = null } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wklej ze schowka") }
        needsAi?.let { n ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(n.reason, style = MaterialTheme.typography.bodySmall)
                    n.original?.let { draft ->
                        OutlinedButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            needsAi = null
                            handle(com.bioos.data.dishes.LinkImportResult.Draft(draft))
                        }) { Text("Zachowaj oryginał bez AI") }
                    }
                    Text("Wysyłany tekst: ${n.text.length} znaków (do AI pójdzie najwyżej ${RecipePrompts.MAX_TEXT}).", style = MaterialTheme.typography.labelSmall)
                    Button(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                        busy = true; error = null
                        scope.launch { handle(deps.linkImport.confirmAi(n)); busy = false; if (error == null) needsAi = null }
                    }) { Text(if (busy) "Porządkuję…" else "Wyślij tekst do AI") }
                }
            }
        }
        }
        IndexBuildingNote(deps, busy)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 6) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Button(enabled = !busy && input.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp).weight(1f), onClick = { fetch() }) { Text(if (busy) "Pobieram…" else "Pobierz przepis") }
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wstecz") }
        }
    }
}
