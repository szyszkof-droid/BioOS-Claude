package com.bioos.ui.dishes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import com.bioos.domain.dishes.CupSystem
import com.bioos.domain.dishes.RecipeLang
import com.bioos.domain.dishes.RecipeLanguage
import com.bioos.domain.dishes.RecipeText
import com.bioos.data.dishes.ImportOptions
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
    val linkImport: com.bioos.data.dishes.RecipeLinkService, val shared: kotlinx.coroutines.flow.MutableStateFlow<String?>, val openKitchen: (Long) -> Unit
)

/** Jedna lista „Moje dania” (danie z krokami = przepis; filtr „z krokami”). Import z tekstu i z linku zapisuje się jako danie z krokami. */
enum class LibraryMode(val title: String) { DISHES("Moje dania") }

private sealed class Nav {
    object List : Nav()
    data class Form(val state: RecipeFormState) : Nav()
    object Paste : Nav()
    /** Import z linku; [initial] = adres/tekst z udostępnienia lub schowka. */
    data class Link(val initial: String) : Nav()
    /** Tryb gotowania: pełny ekran kroków. */
    data class Cook(val recipe: com.bioos.domain.dishes.RecipeSnapshot) : Nav()
}

private const val PREVIEW_RECENT = 3

/** Lista dań albo przepisów: wyszukiwanie, ulubione, ostatnio użyte, filtry czasu i białka, akcje (porcja do dziennika, edytuj, duplikuj, usuń). Cały ekran jest jedną listą (bez zagnieżdżonego przewijania). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DishLibraryScreen(mode: LibraryMode, deps: DishUiDeps) {
    val scope = rememberCoroutineScope()
    val cards by deps.library.cards().collectAsState(initial = emptyList())
    var nav by remember { mutableStateOf<Nav>(Nav.List) }
    var message by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var maxMinutes by remember { mutableStateOf<Int?>(null) }
    var minProtein by remember { mutableStateOf<Int?>(null) }
    var sort by remember { mutableStateOf(DishSort.RECENT) }
    var toDelete by remember { mutableStateOf<DishCard?>(null) }
    var toLog by remember { mutableStateOf<DishCard?>(null) }
    var kitchenChoice by remember { mutableStateOf<Pair<DishCard, List<com.bioos.domain.kitchen.Conversation>>?>(null) }
    var addStepsFor by remember { mutableStateOf<DishCard?>(null) }
    val onCook: (DishCard) -> Unit = { c -> scope.launch {
        val snap = deps.recipeKitchen.snapshot(c.id)
        when {
            snap == null -> message = "Tego dania nie da się ugotować w trybie gotowania (brak składników z bazy)."
            snap.steps.isEmpty() -> addStepsFor = c      // danie bez kroków: propozycja dodania kroków zamiast samego błędu
            else -> { deps.library.markOpened(c.id, System.currentTimeMillis()); nav = Nav.Cook(snap) }
        }
    } }
    val onKitchen: (DishCard) -> Unit = { c -> scope.launch {
        val convs = deps.recipeKitchen.conversationsFor(c.id)
        if (convs.isEmpty()) { deps.recipeKitchen.open(c.id)?.let { deps.openKitchen(it) } ?: run { message = "Tego przepisu nie da się otworzyć w Kuchni (brak składników z bazy)." } }
        else kitchenChoice = c to convs
    } }

    // udostępnienie z innej aplikacji (ACTION_SEND) otwiera import z linku w zakładce „Moje przepisy”; pobieranie dopiero po kliknięciu
    val shared by deps.shared.collectAsState()
    LaunchedEffect(shared, mode) {
        val s = shared
        if (s != null) { nav = Nav.Link(s); deps.shared.value = null }
    }

    BackHandler(enabled = nav !is Nav.List) { nav = Nav.List }

    when (val n = nav) {
        is Nav.Form -> { RecipeFormScreen(n.state, deps, onDone = { msg -> if (msg != null) message = msg; nav = Nav.List }); return }
        is Nav.Link -> { LinkRecipeScreen(deps, n.initial, onDraft = { nav = Nav.Form(it) }, onBack = { nav = Nav.List }); return }
        Nav.Paste -> { PasteRecipeScreen(deps, onDraft = { nav = Nav.Form(it) }, onBack = { nav = Nav.List }); return }
        is Nav.Cook -> { com.bioos.ui.cooking.CookingModeScreen(n.recipe, onClose = { nav = Nav.List }); return }
        Nav.List -> {}
    }

    addStepsFor?.let { c ->
        AlertDialog(
            onDismissRequest = { addStepsFor = null }, title = { Text("„${c.name}” nie ma kroków") },
            text = { Text("Tryb gotowania prowadzi krok po kroku, więc potrzebuje kroków. Dodać je teraz? Otworzy się edycja dania — wpisz kroki (jeden na linię) i zapisz.") },
            confirmButton = { TextButton(onClick = { addStepsFor = null; nav = Nav.Form(RecipeFormState.from(c)) }) { Text("Dodaj kroki") } },
            dismissButton = { TextButton(onClick = { addStepsFor = null }) { Text("Anuluj") } }
        )
    }
    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null }, title = { Text("Usunąć „${c.name}”?") },
            text = { Text("Wpisy w dzienniku zostają bez zmian.") },
            confirmButton = { TextButton(onClick = { scope.launch { message = (deps.library.delete(c.id) as? LibraryResult.Ok)?.message ?: "Nie ma już tego dania." }; toDelete = null }) { Text("Usuń") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Anuluj") } }
        )
    }
    kitchenChoice?.let { (c, convs) ->
        AlertDialog(
            onDismissRequest = { kitchenChoice = null }, title = { Text("Otwórz w Kuchni: ${c.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Rozmowy o tym przepisie (${convs.size}):", style = MaterialTheme.typography.bodySmall)
                    convs.take(5).forEachIndexed { i, conv ->
                        TextButton(onClick = { kitchenChoice = null; deps.openKitchen(conv.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text((if (i == 0) "Wznów ostatnią • " else "") + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.forLanguageTag("pl-PL")).format(java.util.Date(conv.updatedAtMs)), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { kitchenChoice = null; scope.launch { deps.recipeKitchen.open(c.id, forceNew = true)?.let { deps.openKitchen(it) } } }) { Text("Nowa rozmowa") } },
            dismissButton = { TextButton(onClick = { kitchenChoice = null }) { Text("Anuluj") } }
        )
    }
    toLog?.let { c -> AddPortionDialog(c, onDismiss = { toLog = null }) { spec, meal -> scope.launch { message = describe(deps.dishService.logPortion(c.id, spec, meal)) }; toLog = null } }

    var withSteps by remember { mutableStateOf(false) }
    val base = remember(cards, withSteps) { if (withSteps) cards.filter { it.isRecipe } else cards }
    val filter = DishFilter(query, favoritesOnly, maxMinutes, minProtein)
    val shown = remember(base, filter, sort) { DishLibrary.apply(base, filter, sort) }
    val recent = remember(base) { DishLibrary.recent(base, PREVIEW_RECENT) }
    val opened = remember(base) { DishLibrary.recentlyOpened(base, PREVIEW_RECENT) }
    val filtering = query.isNotBlank() || favoritesOnly || maxMinutes != null || minProtein != null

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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { nav = Nav.Form(RecipeFormState.empty(false)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Nowe danie") }
                OutlinedButton(onClick = { nav = Nav.Form(RecipeFormState.empty(true)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Nowe danie z krokami") }
                OutlinedButton(onClick = { nav = Nav.Paste }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wklej tekst przepisu") }
                OutlinedButton(onClick = { nav = Nav.Link("") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wklej link") }
            }
        }
        item {
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Szukaj (nazwa, tag, składnik)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly }, label = { Text("Ulubione") }, modifier = Modifier.heightIn(min = 48.dp))
                FilterChip(selected = withSteps, onClick = { withSteps = !withSteps }, label = { Text("z krokami") }, modifier = Modifier.heightIn(min = 48.dp))
                listOf(15, 30, 45).forEach { m -> FilterChip(selected = maxMinutes == m, onClick = { maxMinutes = if (maxMinutes == m) null else m }, label = { Text("do $m min") }, modifier = Modifier.heightIn(min = 48.dp)) }
                listOf(20, 30, 40).forEach { p -> FilterChip(selected = minProtein == p, onClick = { minProtein = if (minProtein == p) null else p }, label = { Text("B ≥ $p g/porcję") }, modifier = Modifier.heightIn(min = 48.dp)) }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DishSort.entries.forEach { s -> FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) }, modifier = Modifier.heightIn(min = 48.dp)) }
            }
        }
        if (!filtering && opened.isNotEmpty()) {
            item { Text("Ostatnio otwierane", style = MaterialTheme.typography.titleSmall) }
            items(opened, key = { "o-${it.id}" }) { c -> DishCardView(c, deps, onLog = { toLog = c }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) }, onDelete = { toDelete = c }, onMessage = { message = it }, names = cards.map { it.name }, onCook = onCook, onKitchen = onKitchen) }
        }
        if (!filtering && recent.isNotEmpty()) {
            item { Text("Ostatnio użyte", style = MaterialTheme.typography.titleSmall) }
            items(recent, key = { "r-${it.id}" }) { c -> DishCardView(c, deps, onLog = { toLog = c }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) }, onDelete = { toDelete = c }, onMessage = { message = it }, names = cards.map { it.name }, onCook = onCook, onKitchen = onKitchen) }
            item { Text("Wszystkie (${shown.size})", style = MaterialTheme.typography.titleSmall) }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (base.isEmpty()) "Nie masz jeszcze dań. Zapisz danie z czatu Kuchni („Zapisz jako danie”), dodaj nowe, wklej tekst przepisu albo link."
                    else "Nic nie pasuje do filtrów.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        items(shown, key = { it.id }) { c -> DishCardView(c, deps, onLog = { toLog = c }, onEdit = { nav = Nav.Form(RecipeFormState.from(c)) }, onDelete = { toDelete = c }, onMessage = { message = it }, names = cards.map { it.name }, onCook = onCook, onKitchen = onKitchen) }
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
private fun DishCardView(c: DishCard, deps: DishUiDeps, onLog: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onMessage: (String) -> Unit, names: List<String>, onCook: (DishCard) -> Unit, onKitchen: (DishCard) -> Unit) {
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
                            c.portions?.let { append(" • $it ${if (it == 1) "porcja" else "porcje"} (B ${"%.0f".format(c.proteinPerPortionG)} g/porcję)") }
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
                // każde danie: „Gotuj” (bez kroków — propozycja dodania kroków), „Otwórz w Kuchni” (praca nad nim w czacie) i „Dodaj porcję do dziennika”
                if (c.hasIngredients) Button(onClick = { onCook(c) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Gotuj") }
                if (c.hasIngredients) OutlinedButton(onClick = { onKitchen(c) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Otwórz w Kuchni") }
                OutlinedButton(onClick = onLog, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj porcję do dziennika") }
                OutlinedButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edytuj") }
                OutlinedButton(onClick = { scope.launch { onMessage((deps.library.duplicate(c.id, names) as? LibraryResult.Ok)?.message ?: "Nie udało się zduplikować.") } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Duplikuj") }
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPortionDialog(c: DishCard, onDismiss: () -> Unit, onConfirm: (PortionSpec, MealType) -> Unit) {
    val hasPortions = c.portions != null
    var byPortions by remember { mutableStateOf(hasPortions) }
    var amount by remember { mutableStateOf(if (hasPortions) "1" else "") }
    var meal by remember { mutableStateOf(MealType.LUNCH) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dodaj do dziennika: ${c.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPortions) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = byPortions, onClick = { byPortions = true; amount = "1" }, label = { Text("Porcje") })
                    FilterChip(selected = !byPortions, onClick = { byPortions = false; amount = "" }, label = { Text("Gramy") })
                }
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it; error = null }, singleLine = true,
                    label = { Text(if (byPortions) "Liczba porcji (z ${c.portions})" else "Gramy (całe danie: ${c.weightG} g)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealType.entries.forEach { m -> FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(m.label) }) }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = amount.trim().replace(',', '.').toDoubleOrNull()
                if (v == null || v <= 0.0) error = "Podaj liczbę większą od 0."
                else onConfirm(if (byPortions) PortionSpec.Portions(v) else PortionSpec.Grams(v), meal)
            }) { Text("Dodaj") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } }
    )
}

/** Wklejanie tekstu przepisu: AI porządkuje w strukturę, kod dopasowuje składniki do bazy; wynik to szkic do poprawki — nic nie jest zapisane. */
@Composable
private fun PasteRecipeScreen(deps: DishUiDeps, onDraft: (RecipeFormState) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // układ: nagłówek u góry, pole tekstu zajmuje resztę (ograniczona wysokość, własne przewijanie), przyciski przypięte u dołu — zawsze osiągalne, także z klawiaturą i bardzo długim tekstem
    val tooLong = text.length > RecipePrompts.MAX_TEXT
    // język tekstu: obcy → tłumaczenie przez AI (tekst idzie do dostawcy AI); kubek amerykański 237 ml albo metryczny 250 ml (podpowiedź z domeny .au/.uk/.nz w linku)
    val cleaned = remember(text) { if (text.length < 20) null else RecipeText.clean(text) }
    val lang = remember(cleaned) { cleaned?.let { RecipeLanguage.detect(it.text) } ?: RecipeLang.PL }
    val cupHint = remember(cleaned) { CupSystem.suggestFor(cleaned?.sourceUrl) }
    var cup by remember { mutableStateOf(CupSystem.US) }
    LaunchedEffect(cupHint) { cupHint?.let { cup = it } }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Wklej tekst przepisu", style = MaterialTheme.typography.titleLarge)
        if (text.isEmpty()) Text(
            "AI uporządkuje tekst w składniki z gramaturami, kroki i czas (do AI idzie wklejony tekst bez linków). Ilości (gramy, ml, łyżki, szklanki) przelicza aplikacja z danych produktów; składniki z szacunków AI albo z internetu będą oznaczone „!”. " +
                "Dostaniesz szkic do poprawki; niczego nie zapisuję bez Twojego potwierdzenia. Zrzuty ekranu — później.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = text, onValueChange = { text = it; error = null }, label = { Text("Tekst przepisu") },
            modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp)
        )
        Text(
            "${text.length} znaków" + if (tooLong) " — do AI pójdzie tylko pierwsze ${RecipePrompts.MAX_TEXT}; skróć tekst (np. bez komentarzy), żeby nie stracić kroków." else "",
            style = MaterialTheme.typography.labelSmall, color = if (tooLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (lang != RecipeLang.PL) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Tekst nie jest po polsku (${if (lang == RecipeLang.EN) "angielski" else "inny język"}). Po kliknięciu „Uporządkuj” tytuł, kroki i nazwy składników zostaną przetłumaczone przez AI — tekst idzie do dostawcy AI. " +
                        "Ilości i jednostki (oz, lb, cups, łyżki, °F, cale) przeliczy aplikacja, nie AI. Oryginał zobaczysz w szkicu („Pokaż oryginał”).",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CupSystem.values().forEach { c -> FilterChip(selected = cup == c, onClick = { cup = c }, label = { Text(c.label) }) }
                }
                if (cupHint != null) Text("Adres źródła sugeruje ${cupHint.label} — ustawiono automatycznie, możesz zmienić.", style = MaterialTheme.typography.labelSmall)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 4) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Button(
                enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).weight(1f),
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        when (val r = deps.importService.structure(text, ImportOptions(cup))) {
                            is RecipeImportResult.Draft -> onDraft(RecipeFormState.fromImport(r.draft))
                            is RecipeImportResult.Failed -> error = r.message
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) "Porządkuję…" else "Uporządkuj") }
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wstecz") }
        }
    }
}

/** Import przepisu z linku: pole adresu, pobranie TYLKO po kliknięciu, podgląd do poprawy; tekst strony do AI wyłącznie po potwierdzeniu. */
@Composable
private fun LinkRecipeScreen(deps: DishUiDeps, initial: String, onDraft: (RecipeFormState) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsAi by remember { mutableStateOf<com.bioos.data.dishes.LinkImportResult.NeedsAi?>(null) }
    var cup by remember { mutableStateOf(CupSystem.US) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    LaunchedEffect(input) { CupSystem.suggestFor(com.bioos.domain.dishes.LinkPolicy.firstUrl(input))?.let { cup = it } }
    fun handle(r: com.bioos.data.dishes.LinkImportResult) {
        when (r) {
            is com.bioos.data.dishes.LinkImportResult.Draft -> onDraft(RecipeFormState.fromImport(r.draft))
            is com.bioos.data.dishes.LinkImportResult.NeedsAi -> needsAi = r
            is com.bioos.data.dishes.LinkImportResult.Failed -> error = r.message
        }
    }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Import przepisu z linku", style = MaterialTheme.typography.titleLarge)
        Text(
            "Pobieram jedną stronę, tylko po kliknięciu (https, do ok. 2 MB). Jeśli strona ma dane przepisu (schema.org), układam je w kodzie — nic nie idzie do AI. " +
                "W przeciwnym razie zapytam, czy wysłać tekst strony do dostawcy AI. Instagram, TikTok i Facebook wymagają logowania — tam wklej opis albo tekst przepisu.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(input, { input = it; error = null; needsAi = null }, label = { Text("Adres strony (https://…)") }, modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 4)
        TextButton(onClick = { clipboard.getText()?.text?.let { input = it; error = null; needsAi = null } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wklej ze schowka") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CupSystem.values().forEach { c -> FilterChip(selected = cup == c, onClick = { cup = c }, label = { Text(c.label) }) }
        }
        needsAi?.let { n ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(n.reason, style = MaterialTheme.typography.bodySmall)
                    Text("Wysyłany tekst: ${n.text.length} znaków (do AI pójdzie najwyżej ${RecipePrompts.MAX_TEXT}).", style = MaterialTheme.typography.labelSmall)
                    Button(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                        busy = true; error = null
                        scope.launch { handle(deps.linkImport.confirmAi(n, ImportOptions(cup))); busy = false; if (error == null) needsAi = null }
                    }) { Text(if (busy) "Porządkuję…" else "Wyślij tekst do AI") }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 6) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Button(enabled = !busy && input.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp).weight(1f), onClick = {
                busy = true; error = null; needsAi = null
                scope.launch { handle(deps.linkImport.fetchAndParse(input, ImportOptions(cup))); busy = false }
            }) { Text(if (busy) "Pobieram…" else "Pobierz przepis") }
            OutlinedButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text("Wstecz") }
        }
    }
}
