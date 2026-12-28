package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishLibrary
import com.bioos.domain.dishes.DishSort
import com.bioos.domain.dishes.LinkPolicy
import com.bioos.domain.dishes.RecipeCard
import com.bioos.domain.dishes.RecipeReview

// ---------------------------------------------------------------------------------------------------------------------------------------------------------
// Transza 2, etap 2d: „Moje dania” i „Moje przepisy” w nowym interfejsie (tylko prezentacja; stan, dialogi i zapisy zostają w DishLibraryScreen / RecipesScreen).
// ---------------------------------------------------------------------------------------------------------------------------------------------------------

/** Pole szukania + wiersz „Ulubione” (wspólne dla dań i przepisów). */
@Composable
private fun SearchAndFavorites(query: String, onQuery: (String) -> Unit, favoritesOnly: Boolean, onFavorites: () -> Unit, extra: @Composable () -> Unit = {}) {
    OutlinedTextField(
        value = query, onValueChange = onQuery, label = { Text("Szukaj (nazwa, tag, składnik)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("list_search")
    )
    BioChipRow(Modifier.padding(top = 8.dp)) {
        BioChip("Ulubione", onFavorites, tone = if (favoritesOnly) BioTone.OK else BioTone.NEUTRAL)
        extra()
    }
}

@Composable
private fun MessageCard(m: String, onDismiss: () -> Unit) {
    BioCard(tone = BioTone.WARN) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(m, Modifier.weight(1f), fontSize = 14.sp, color = BioTokens.Text)
            BioChip("OK", onDismiss, tone = BioTone.NEUTRAL)
        }
    }
}

/** Karta dania: kcal i białko z zapisanych sum, porcje, czas, znaczniki, składniki, kroki rozwijane; akcje „Zjedzone / Edytuj / Duplikuj / Usuń”. */
@Composable
fun NewDishCardView(c: DishCard, onFavorite: () -> Unit, onLog: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember(c.id) { mutableStateOf(false) }
    val sub = buildString {
        append("B ${c.proteinG} g")
        c.energyBasis?.let { append(" • $it") }
        c.portions?.let {
            val kcalPer = kotlin.math.round(c.kcal.toDouble() / it.coerceAtLeast(1)).toInt()
            append(" • ${com.bioos.domain.format.PolishNumbers.portions(it)} ($kcalPer kcal, B ${"%.0f".format(c.proteinPerPortionG)} g/porcję)")
        }
        c.prepMinutes?.let { append(" • $it min") }
    }
    val tags = buildList {
        if (c.isRecipe) add(ProductTag("z krokami", BioTone.OK))
        if (!c.estimateConfirmed) add(ProductTag("wartości do potwierdzenia !", BioTone.WARN))
        c.tags.forEach { add(ProductTag("#$it", BioTone.NEUTRAL)) }
    }
    ProductCard(
        title = c.name, value = "${c.kcal} kcal", subtitle = sub, tags = tags, note = c.ingredientsSummary.takeIf { it.isNotBlank() },
        tone = if (!c.estimateConfirmed) BioTone.WARN else BioTone.NEUTRAL, modifier = Modifier.testTag("dish_card")
    ) {
        if (expanded) Column(Modifier.padding(top = 6.dp)) {
            c.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 13.sp, color = BioTokens.TextSecondary) }
            if (c.notes.isNotBlank()) Text("Notatki: ${c.notes}", fontSize = 13.sp, color = BioTokens.TextSecondary)
        }
        BioChipRow(Modifier.padding(top = 8.dp)) {
            BioChip("Zjedzone", onLog, tone = BioTone.OK, showStatusMarker = false)
            BioChip("Edytuj", onEdit, tone = BioTone.NEUTRAL)
            BioChip("Duplikuj", onDuplicate, tone = BioTone.NEUTRAL)
            BioChip(if (c.favorite) "★ Ulubione" else "☆ Ulubione", onFavorite, tone = if (c.favorite) BioTone.OK else BioTone.NEUTRAL)
            if (c.steps.isNotEmpty() || c.notes.isNotBlank()) BioChip(if (expanded) "Ukryj kroki" else "Pokaż kroki (${c.steps.size})", { expanded = !expanded }, tone = BioTone.NEUTRAL)
            BioChip("Usuń", onDelete, tone = BioTone.NEUTRAL)
        }
    }
}

/** Plansza „Moje dania”: wyszukiwanie, filtry (ulubione, czas, białko), sortowanie i sekcje bez powtórzeń; FAB „Nowe danie”. */
@Composable
fun NewDishesList(
    message: String?, onDismissMessage: () -> Unit, isEmpty: Boolean, query: String, onQuery: (String) -> Unit, favoritesOnly: Boolean, onFavorites: () -> Unit,
    maxMinutes: Int?, onMaxMinutes: (Int?) -> Unit, minProtein: Int?, onMinProtein: (Int?) -> Unit, sort: DishSort, onSort: (DishSort) -> Unit,
    sections: DishLibrary.Sections, shownCount: Int, card: @Composable (DishCard) -> Unit, onNew: () -> Unit
) {
    Box(Modifier.fillMaxSize().imePadding().testTag("new_dishes")) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = FabZone.BOTTOM_SPACE_2), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Moje dania", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text) }
            message?.let { m -> item { MessageCard(m, onDismissMessage) } }
            item {
                Column {
                    SearchAndFavorites(query, onQuery, favoritesOnly, onFavorites) {
                        listOf(15, 30, 45).forEach { m -> BioChip("do $m min", { onMaxMinutes(if (maxMinutes == m) null else m) }, tone = if (maxMinutes == m) BioTone.OK else BioTone.NEUTRAL) }
                        listOf(20, 30, 40).forEach { p -> BioChip("B ≥ $p g/porcję", { onMinProtein(if (minProtein == p) null else p) }, tone = if (minProtein == p) BioTone.OK else BioTone.NEUTRAL) }
                    }
                    BioChipRow(Modifier.padding(top = 8.dp)) {
                        DishSort.entries.forEach { s -> BioChip(s.label, { onSort(s) }, tone = if (sort == s) BioTone.OK else BioTone.NEUTRAL) }
                    }
                }
            }
            if (sections.opened.isNotEmpty()) {
                item { BioSectionLabel("Ostatnio otwierane") }
                items(sections.opened, key = { "o-${it.id}" }) { card(it) }
            }
            if (sections.recent.isNotEmpty()) {
                item { BioSectionLabel("Ostatnio użyte") }
                items(sections.recent, key = { "r-${it.id}" }) { card(it) }
            }
            if (sections.hasPreview && sections.rest.isNotEmpty()) item { BioSectionLabel("Pozostałe (${sections.rest.size})") }
            if (shownCount == 0) item {
                Text(
                    if (isEmpty) "Nie masz jeszcze dań. Zapisz danie z czatu Kuchni („Zapisz jako danie”), dodaj nowe albo zrób je z przepisu („Moje przepisy” → Zrobione)." else "Nic nie pasuje do filtrów.",
                    fontSize = 14.sp, color = BioTokens.TextSecondary
                )
            }
            items(sections.rest, key = { it.id }) { card(it) }
        }
        FabColumn { BioFab("Nowe danie", onNew, icon = Icons.Default.Add, primary = true, contentDescription = "Dodaj nowe danie") }
    }
}

/** Karta przepisu: miary z przepisu, czas/temperatura/porcje, źródło, stan „N składników do sprawdzenia → Przejrzyj składniki”, rozwijane składniki i kroki. */
@Composable
fun NewRecipeCardView(
    c: RecipeCard, onFavorite: () -> Unit, onCook: () -> Unit, onKitchen: () -> Unit, onMade: () -> Unit, onEdit: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit
) {
    var expanded by remember(c.id) { mutableStateOf(false) }
    val ctx = LocalContext.current
    val host = c.sourceUrl?.takeIf { it.startsWith("https://") }?.let { LinkPolicy.host(it) ?: it }
    val tags = buildList {
        if (c.isDraft) add(ProductTag("szkic importu — dokończ i zapisz", BioTone.WARN))
        host?.let { add(ProductTag("źródło: $it", BioTone.NEUTRAL)) }
        c.tags.forEach { add(ProductTag("#$it", BioTone.NEUTRAL)) }
    }
    val sub = buildList {
        c.prepMinutes?.let { add("$it min") }; c.tempC?.let { add("$it °C") }
        add(com.bioos.domain.format.PolishNumbers.ingredients(c.ingredients.size)); add(com.bioos.domain.format.PolishNumbers.steps(c.steps.size))
    }.joinToString(" • ")
    val review = RecipeReview.stateText(c)
    ProductCard(
        title = c.name, value = c.yieldText.orEmpty(), subtitle = sub, tags = tags, tone = if (c.isDraft || review != null) BioTone.WARN else BioTone.NEUTRAL, modifier = Modifier.testTag("recipe_card")
    ) {
        if (review != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(review, Modifier.weight(1f).testTag("recipe_review_state"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Warn)
            BioChip(RecipeReview.REVIEW_ACTION, onEdit, tone = BioTone.WARN, showStatusMarker = false)
        }
        if (expanded) Column(Modifier.padding(top = 6.dp)) {
            c.ingredients.forEach { i -> Text("• ${i.display()}", fontSize = 13.sp, color = BioTokens.TextSecondary) }
            c.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 13.sp, color = BioTokens.TextSecondary) }
            if (c.notes.isNotBlank()) Text("Notatki: ${c.notes}", fontSize = 13.sp, color = BioTokens.TextSecondary)
        }
        BioChipRow(Modifier.padding(top = 8.dp)) {
            if (c.isDraft) BioChip("Dokończ szkic", onEdit, tone = BioTone.OK, showStatusMarker = false)
            else {
                if (c.hasIngredients) BioChip("Gotuj", onCook, tone = BioTone.OK, showStatusMarker = false)
                if (c.hasIngredients) BioChip("Otwórz w Kuchni", onKitchen, tone = BioTone.NEUTRAL)
                BioChip("Zrobione", onMade, tone = BioTone.NEUTRAL)
                BioChip("Edytuj", onEdit, tone = BioTone.NEUTRAL)
                BioChip("Duplikuj", onDuplicate, tone = BioTone.NEUTRAL)
                BioChip(if (c.favorite) "★ Ulubione" else "☆ Ulubione", onFavorite, tone = if (c.favorite) BioTone.OK else BioTone.NEUTRAL)
            }
            BioChip(if (expanded) "Ukryj składniki i kroki" else "Pokaż składniki i kroki", { expanded = !expanded }, tone = BioTone.NEUTRAL)
            if (host != null) BioChip("Otwórz źródło", {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(c.sourceUrl)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }, tone = BioTone.NEUTRAL)
            BioChip("Usuń", onDelete, tone = BioTone.NEUTRAL)
        }
    }
}

/** Plansza „Moje przepisy” (Dieta: moje przepisy): wyszukiwanie, ulubione, karty; zwijany FAB „Dodaj przepis” z opcjami „Z tekstu”, „Nowy przepis” i „Importuj z linku” (N5). */
@Composable
fun NewRecipesList(
    message: String?, onDismissMessage: () -> Unit, cardsEmpty: Boolean, shown: List<RecipeCard>, query: String, onQuery: (String) -> Unit, favoritesOnly: Boolean, onFavorites: () -> Unit,
    card: @Composable (RecipeCard) -> Unit, onImportLink: () -> Unit, onImportText: () -> Unit, onNew: () -> Unit
) {
    var fabExpanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().imePadding().testTag("new_recipes")) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (fabExpanded) FabZone.BOTTOM_SPACE_3 else FabZone.BOTTOM_SPACE_1), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Moje przepisy", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text) }
            message?.let { m -> item { MessageCard(m, onDismissMessage) } }
            item { Column { SearchAndFavorites(query, onQuery, favoritesOnly, onFavorites) } }
            val drafts = shown.count { it.isDraft }
            if (drafts > 0) item { BioSectionLabel("Szkice importu ($drafts) — do dokończenia", tone = BioTone.WARN) }
            if (shown.isEmpty()) item {
                Text(
                    if (cardsEmpty) "Nie masz jeszcze przepisów. Zaimportuj przepis z linku (albo udostępnij stronę z przeglądarki do BioOS), wklej jego tekst albo dodaj nowy." else "Nic nie pasuje do filtrów.",
                    fontSize = 14.sp, color = BioTokens.TextSecondary
                )
            }
            items(shown, key = { it.id }) { card(it) }
        }
        if (fabExpanded) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.56f)).clickable { fabExpanded = false })
        }
        FabColumn {
            if (fabExpanded) {
                BioFab("Z tekstu", { fabExpanded = false; onImportText() }, contentDescription = "Importuj przepis z wklejonego tekstu")
                BioFab("Nowy przepis", { fabExpanded = false; onNew() }, contentDescription = "Dodaj nowy przepis ręcznie")
                BioFab("Importuj z linku", { fabExpanded = false; onImportLink() }, contentDescription = "Importuj przepis z linku")
            }
            BioFab(
                text = if (fabExpanded) "Zamknij" else "Dodaj przepis",
                onClick = { fabExpanded = !fabExpanded },
                modifier = Modifier.testTag("recipes_fab_toggle"),
                icon = if (fabExpanded) Icons.Default.Close else Icons.Default.Add,
                primary = true,
                contentDescription = if (fabExpanded) "Zamknij menu dodawania przepisu" else "Dodaj przepis"
            )
        }
    }
}
