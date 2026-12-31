package com.bioos.ui.dishes

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import com.bioos.data.dishes.RecipeSaveResult
import com.bioos.data.dishes.SaveDishResult
import com.bioos.domain.dishes.RecipeCard
import com.bioos.domain.dishes.RecipeLibrary
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.dishes.RecipeStatus
import com.bioos.domain.dishes.RecipeYield
import kotlinx.coroutines.launch

@Composable
private fun recipeNavigation() = com.bioos.ui.draftSaver<RNav>(
    encode = { route ->
        when (route) {
            is RNav.Form -> recipeFields(route.state).apply { putBoolean("form", true) }
            is RNav.Cook -> route.recipe.let { recipe ->
                androidx.core.os.bundleOf(
                    "name" to recipe.name, "portions" to (recipe.portions ?: 0),
                    "ingredients" to com.bioos.domain.dishes.IngredientsJson.encode(recipe.ingredients),
                    "steps" to ArrayList(recipe.steps), "weight" to (recipe.cookedWeightG ?: 0.0)
                )
            }
            else -> null
        }
    },
    decode = { data ->
        val ingredients = com.bioos.domain.dishes.IngredientsJson.decode(data.getString("ingredients"))
        val steps = data.getStringArrayList("steps")
        if (data.getBoolean("form")) RNav.Form(readRecipeFields(data))
        else if (ingredients == null || steps.isNullOrEmpty()) null
        else RNav.Cook(RecipeSnapshot(data.getString("name").orEmpty(),
            data.getInt("portions").takeIf { it > 0 }, ingredients, steps, data.getDouble("weight").takeIf { it > 0 }))
    }
)

private sealed class RNav {
    object List : RNav()
    data class Form(val state: RecipeFormState) : RNav()
    object Paste : RNav()
    data class Link(val initial: String) : RNav()
    data class Cook(val recipe: RecipeSnapshot) : RNav()
}

/**
 * „Moje przepisy”: przepis (miary z przepisu + gramy w nawiasie, kroki, czas, temperatura, sztuki, źródło) jest OSOBNYM obiektem od dania. Akcje: Gotuj, Otwórz w Kuchni,
 * „Zrobiłem” (z wagi, ml albo liczby sztuk powstaje DANIE w „Moje dania”), edycja, duplikat. Import (link/tekst) zapisuje szkic OD PIERWSZEGO PODGLĄDU — widać go na liście jako „szkic importu”.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipesScreen(deps: DishUiDeps, newUi: Boolean = com.bioos.ui.newui.defaultNewUi()) {
    val scope = rememberCoroutineScope()
    val cards by deps.recipes.cards().collectAsState(initial = emptyList())
    var nav by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = recipeNavigation()) { mutableStateOf<RNav>(RNav.List) }
    var message by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<RecipeCard?>(null) }
    var made by remember { mutableStateOf<RecipeCard?>(null) }
    var kitchenChoice by remember { mutableStateOf<Pair<RecipeCard, List<com.bioos.domain.kitchen.Conversation>>?>(null) }

    // udostępnienie z przeglądarki (ACTION_SEND) otwiera import z linku; pobieranie dopiero po kliknięciu
    val shared by deps.shared.collectAsState()
    androidx.compose.runtime.LaunchedEffect(shared, nav is RNav.List) {
        if (nav is RNav.List) shared?.let { nav = RNav.Link(it); deps.shared.value = null }
    }
    BackHandler(enabled = nav !is RNav.List) { nav = RNav.List }

    /** Pierwszy podgląd importu → szkic zapisany w bazie (DRAFT) i od razu widoczny na liście; formularz edytuje ten wiersz. */
    fun openDraft(state: RecipeFormState) {
        scope.launch {
            when (val r = deps.recipes.save(state.toWrite(RecipeStatus.DRAFT))) {
                is RecipeSaveResult.Saved -> nav = RNav.Form(state.copy(editId = r.id, draftSaved = true))
                is RecipeSaveResult.Rejected -> { message = r.message; nav = RNav.Form(state) }
            }
        }
    }

    when (val n = nav) {
        is RNav.Form -> { RecipeFormScreen(n.state, deps, onDone = { msg -> if (msg != null) message = msg; nav = RNav.List }); return }
        is RNav.Link -> { LinkRecipeScreen(deps, n.initial, onDraft = { openDraft(it) }, onBack = { nav = RNav.List }); return }
        RNav.Paste -> { PasteRecipeScreen(deps, onDraft = { openDraft(it) }, onBack = { nav = RNav.List }); return }
        is RNav.Cook -> { com.bioos.ui.cooking.CookingModeScreen(n.recipe, onClose = { nav = RNav.List }); return }
        RNav.List -> {}
    }

    val onCook: (RecipeCard) -> Unit = { c -> scope.launch {
        val snap = deps.recipes.snapshot(c.id)
        when {
            snap == null -> message = "Tego przepisu nie da się ugotować w trybie gotowania (brak składników)."
            snap.steps.isEmpty() -> message = "„${c.name}” nie ma kroków — dodaj je w „Edytuj”."
            else -> { deps.recipes.markOpened(c.id); nav = RNav.Cook(snap) }
        }
    } }
    val onKitchen: (RecipeCard) -> Unit = { c -> scope.launch {
        val convs = deps.recipeKitchen.conversationsFor(c.id)
        if (convs.isEmpty()) { deps.recipeKitchen.open(c.id)?.let { deps.openKitchen(it) } ?: run { message = "Tego przepisu nie da się otworzyć w Kuchni (brak składników)." } }
        else kitchenChoice = c to convs
    } }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null }, title = { Text("Usunąć „${c.name}”?") },
            text = { Text("Dania utworzone z tego przepisu i wpisy w dzienniku zostają bez zmian.") },
            confirmButton = { TextButton(onClick = { scope.launch { message = if (deps.recipes.delete(c.id)) "Usunięto przepis." else "Nie ma już tego przepisu." }; toDelete = null }) { Text("Usuń") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Anuluj") } }
        )
    }
    kitchenChoice?.let { (c, convs) ->
        AlertDialog(
            onDismissRequest = { kitchenChoice = null }, title = { Text("Otwórz w Kuchni: ${c.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Rozmowy o tym przepisie (${convs.size}):", style = MaterialTheme.typography.bodySmall)
                    convs.take(5).forEachIndexed { i, conv ->
                        TextButton(onClick = { kitchenChoice = null; deps.openKitchen(conv.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text((if (i == 0) "Wznów ostatnią • " else "") + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.forLanguageTag("pl-PL")).format(java.util.Date(conv.updatedAtMs)))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { kitchenChoice = null; scope.launch { deps.recipeKitchen.open(c.id, forceNew = true)?.let { deps.openKitchen(it) } } }) { Text("Nowa rozmowa") } },
            dismissButton = { TextButton(onClick = { kitchenChoice = null }) { Text("Anuluj") } }
        )
    }
    made?.let { c ->
        MadeDialog(c, onDismiss = { made = null }) { yield, name ->
            scope.launch {
                message = when (val r = deps.recipes.madeDish(c.id, yield, name)) {
                    is SaveDishResult.Saved -> "Utworzono danie „${name.ifBlank { c.name }}” z przepisu (Produkty → Moje dania): ${"%.0f".format(r.calculation.totals.macros.kcal)} kcal razem."
                    is SaveDishResult.Unknown -> "Brak wartości odżywczych dla: ${r.ingredients.joinToString()}."
                    is SaveDishResult.Rejected -> r.messages.joinToString(" ")
                }
            }
            made = null
        }
    }

    val shown = remember(cards, query, favoritesOnly) { RecipeLibrary.apply(cards, query, favoritesOnly) }
    if (newUi) {
        com.bioos.ui.newui.NewRecipesList(
            message = message, onDismissMessage = { message = null }, cardsEmpty = cards.isEmpty(), shown = shown, query = query, onQuery = { query = it }, favoritesOnly = favoritesOnly,
            onFavorites = { favoritesOnly = !favoritesOnly }, onImportLink = { nav = RNav.Link("") }, onImportText = { nav = RNav.Paste }, onNew = { nav = RNav.Form(RecipeFormState.emptyRecipe()) },
            card = { c ->
                com.bioos.ui.newui.NewRecipeCardView(
                    c, onFavorite = { scope.launch { deps.recipes.toggleFavorite(c.id) } }, onCook = { onCook(c) }, onKitchen = { onKitchen(c) }, onMade = { made = c },
                    onEdit = { nav = RNav.Form(RecipeFormState.fromRecipe(c)) }, onDelete = { toDelete = c },
                    onDuplicate = { scope.launch { message = when (val r = deps.recipes.duplicate(c.id, cards.map { it.name })) { is RecipeSaveResult.Saved -> "Utworzono kopię przepisu."; is RecipeSaveResult.Rejected -> r.message } } }
                )
            }
        )
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp)) }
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
                Button(onClick = { nav = RNav.Link("") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Importuj z linku") }
                OutlinedButton(onClick = { nav = RNav.Paste }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Importuj z tekstu") }
                OutlinedButton(onClick = { nav = RNav.Form(RecipeFormState.emptyRecipe()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Nowy przepis") }
            }
        }
        item { OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Szukaj (nazwa, tag, składnik)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item { FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly }, label = { Text("Ulubione") }, modifier = Modifier.heightIn(min = 48.dp)) }
        if (shown.isEmpty()) item {
            Text(
                if (cards.isEmpty()) "Nie masz jeszcze przepisów. Zaimportuj przepis z linku (albo udostępnij stronę z przeglądarki do BioOS), wklej jego tekst albo dodaj nowy."
                else "Nic nie pasuje do filtrów.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        items(shown, key = { it.id }) { c ->
            RecipeCardView(
                c, onFavorite = { scope.launch { deps.recipes.toggleFavorite(c.id) } }, onCook = { onCook(c) }, onKitchen = { onKitchen(c) }, onMade = { made = c },
                onEdit = { nav = RNav.Form(RecipeFormState.fromRecipe(c)) }, onDelete = { toDelete = c },
                onDuplicate = { scope.launch { message = when (val r = deps.recipes.duplicate(c.id, cards.map { it.name })) { is RecipeSaveResult.Saved -> "Utworzono kopię przepisu."; is RecipeSaveResult.Rejected -> r.message } } }
            )
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.height(120.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeCardView(
    c: RecipeCard, onFavorite: () -> Unit, onCook: () -> Unit, onKitchen: () -> Unit, onMade: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onDuplicate: () -> Unit
) {
    var expanded by remember(c.id) { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = if (c.favorite) FontWeight.Bold else FontWeight.Normal)
                    Text(
                        buildList {
                            c.yieldText?.let { add(it) }
                            c.prepMinutes?.let { add("$it min") }
                            c.tempC?.let { add("$it °C") }
                            add(com.bioos.domain.format.PolishNumbers.ingredients(c.ingredients.size))
                            add(com.bioos.domain.format.PolishNumbers.steps(c.steps.size))
                        }.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (c.isDraft) Text("Szkic importu — dokończ i zapisz", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    if (c.tags.isNotEmpty()) Text(c.tags.joinToString(" · ") { "#$it" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                if (!c.isDraft) IconButton(onClick = onFavorite, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(if (c.favorite) Icons.Default.Star else Icons.Default.StarBorder, contentDescription = if (c.favorite) "Usuń z ulubionych" else "Dodaj do ulubionych")
                }
            }
            c.sourceUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                TextButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Źródło: ${com.bioos.domain.dishes.LinkPolicy.host(url) ?: url}")
                }
            }
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (expanded) "Ukryj składniki i kroki" else "Pokaż składniki i kroki") }
            if (expanded) {
                c.ingredients.forEach { i -> Text("• ${i.display()}", style = MaterialTheme.typography.bodySmall) }
                c.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall) }
                if (c.notes.isNotBlank()) Text("Notatki: ${c.notes}", style = MaterialTheme.typography.bodySmall)
            }
            com.bioos.ui.common.ButtonRow {
                if (c.isDraft) Button(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dokończ szkic") }
                else {
                    if (c.hasIngredients) Button(onClick = onCook, modifier = Modifier.heightIn(min = 48.dp)) { Text("Gotuj") }
                    if (c.hasIngredients) OutlinedButton(onClick = onKitchen, modifier = Modifier.heightIn(min = 48.dp)) { Text("Otwórz w Kuchni") }
                    OutlinedButton(onClick = onMade, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zrobione") }
                    OutlinedButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text("Edytuj") }
                    OutlinedButton(onClick = onDuplicate, modifier = Modifier.heightIn(min = 48.dp)) { Text("Duplikuj") }
                }
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
            }
        }
    }
}

/** „Zrobiłem”: podajesz, ile wyszło (waga g, objętość ml albo liczba sztuk/porcji) — powstaje danie z gramami/ml/porcjami. */
@Composable
private fun MadeDialog(c: RecipeCard, onDismiss: () -> Unit, onConfirm: (RecipeYield, String) -> Unit) {
    var weight by remember { mutableStateOf("") }
    var ml by remember { mutableStateOf("") }
    var count by remember { mutableStateOf((c.pieces ?: c.portions)?.toString().orEmpty()) }
    var name by remember { mutableStateOf(c.name) }
    var error by remember { mutableStateOf<String?>(null) }
    fun num(s: String) = s.trim().replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zrobione: ${c.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Ile wyszło? Wystarczy jedna wartość. Z przepisu powstanie DANIE (gramy, ml, porcje) w „Moje dania”; składniki liczone są z produktów.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { name = it }, label = { Text("Nazwa dania") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(weight, { weight = it; error = null }, label = { Text("Waga gotowego dania (g)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(ml, { ml = it; error = null }, label = { Text("albo objętość (ml, liczone jak g)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(count, { count = it; error = null }, label = { Text("Liczba sztuk / porcji") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val y = RecipeYield(weightG = num(weight), volumeMl = num(ml), count = count.trim().toIntOrNull())
                val bad = y.validate()
                if (bad != null || (weight.isNotBlank() && y.weightG == null) || (ml.isNotBlank() && y.volumeMl == null)) error = bad ?: "Wpisz liczbę."
                else onConfirm(y, name)
            }) { Text("Utwórz danie") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } }
    )
}
