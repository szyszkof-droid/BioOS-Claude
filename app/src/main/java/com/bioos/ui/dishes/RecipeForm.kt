package com.bioos.ui.dishes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import com.bioos.ui.newui.BioTokens
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.bioos.data.dishes.DishSpec
import com.bioos.data.dishes.LineStatus
import com.bioos.data.dishes.LibraryResult
import com.bioos.data.dishes.RecipeDraft
import com.bioos.data.dishes.SaveDishResult
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeMeta
import com.bioos.domain.dishes.RecipeMetaCodec
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Składnik w formularzu: produkt z bazy (albo jeszcze nie wybrany) i gramy jako tekst. [note] = status dopasowania (np. „szacunek AI !”). */
data class FormLine(val productId: Long?, val label: String, val grams: String, val note: String? = null, val warn: Boolean = false, val candidates: List<ProductData> = emptyList(),
    /** „opcjonalnie” w przepisie: [included] = false → poza sumami i zapisem (przełącznik). */
    val optional: Boolean = false, val included: Boolean = true,
    /** Alternatywy („olej lub masło”): inne produkty z tą samą gramaturą; „Zamień na” zmienia produkt jednym stuknięciem. */
    val alternatives: List<ProductData> = emptyList(),
    /** Fragment tekstu źródłowego, z którego pochodzi składnik (kontrola, że składnik nie jest wymyślony). */
    val source: String? = null,
    /** Inne warianty tego samego produktu (np. twaróg innych marek) — „Inny wariant” zamienia jednym stuknięciem (zapis produktu przy wyborze). */
    val variants: List<ProductData> = emptyList(),
    /** Alternatywy z tekstu („lub mieszanki nasion”), dla których nie ma produktu: nie znikają — można dodać je jako osobny składnik i wybrać produkt. */
    val unlinkedAlts: List<String> = emptyList(),
    /** Miara z przepisu („2 łyżki słonecznika”); gramy z danych pokazujemy w nawiasie. */
    val measure: String? = null, val estimated: Boolean = false, val role: String? = null,
    /** Fraza składnika z przepisu (klucz pamięci wyborów) i ilość z linii (gramy po wyborze produktu). */
    val phrase: String? = null, val qty: com.bioos.domain.dishes.LineQuantity? = null,
    /** CHOOSE = „do wyboru”, UNKNOWN = „nieznane” — wymagają decyzji przed zapisem (wybór, wyszukanie albo pominięcie); null = produkt przypisany. */
    val kind: String? = null, val remembered: Boolean = false,
    /** Składnik świadomie pominięty przez użytkownika: widoczny, poza sumami i zapisem, nie blokuje zapisu. */
    val skipped: Boolean = false,
    /** Przypisanie produktu zatwierdzone przez użytkownika („Zatwierdź pewne” albo wybór ręczny). Pozycje z importu startują jako niezatwierdzone; zapis przepisu wymaga zatwierdzenia. */
    val approved: Boolean = true,
    /** Alternatywa „A lub B” ze wspólną ilością: [qtyOk] = użytkownik potwierdził ilość (bez tego zapis jest zablokowany). */
    val altQty: Boolean = false, val qtyOk: Boolean = true, val choiceNames: List<String> = emptyList())

private fun FormLine.positiveGrams(): Double? =
    grams.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }

private fun editableGrams(value: Double): String =
    if (value.isFinite()) java.math.BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',') else ""

/** Stan formularza dania/przepisu — ten sam dla dodawania ręcznego, edycji i szkicu z wklejonego tekstu albo z czatu. */
data class RecipeFormState(
    val editId: Long?,
    val name: String = "",
    val portions: String = "",
    val minutes: String = "",
    val tags: String = "",
    val notes: String = "",
    val steps: String = "",
    val lines: List<FormLine> = emptyList(),
    val origin: String = DishOrigin.MANUAL,
    /** false = starsze danie bez składników z bazy: edytujemy tylko opis (sumy zostają). */
    val ingredientsEditable: Boolean = true,
    /** Składniki istniejącego dania trzeba jeszcze wczytać. */
    val needsLoad: Boolean = false,
    val cookedWeightG: Double? = null,
    val recipeMode: Boolean = false,
    val banner: String? = null,
    /** Źródło przepisu (pierwszy link z wklejonego tekstu); zapisywane w notatkach jako „Źródło: …”. */
    val source: String = "",
    /** Oryginalny tekst (przepis obcojęzyczny) do podglądu i niezgodności po tłumaczeniu do poprawy. */
    val original: String = "",
    val warnings: List<String> = emptyList(),
    /** Składniki odrzucone przez kontrolę pokrycia w tekście źródłowym („odrzucono: nie ma w tekście: X”). */
    val rejected: List<String> = emptyList(),
    /** true = PRZEPIS (tabela `recipes`: miary + gramy, kroki, temperatura, sztuki); false = danie (tylko gramy). */
    val recipe: Boolean = false,
    /** Szkic importu zapisany w bazie jako DRAFT (edycja = ten sam wiersz). */
    val draftSaved: Boolean = false,
    val tempC: String = "",
    val pieces: String = ""
) {
    /** Formularz → zapis przepisu (pozycje bez produktu albo gramatury zostają jako „do uzupełnienia”, nic nie ginie). */
    fun toWrite(status: String): com.bioos.domain.dishes.RecipeWrite {
        return com.bioos.domain.dishes.RecipeWrite(
            name = name, steps = RecipeMetaCodec.decodeSteps(steps), prepMinutes = minutes.trim().toIntOrNull(), tempC = tempC.trim().toIntOrNull(),
            portions = portions.trim().toIntOrNull(), pieces = pieces.trim().toIntOrNull(), sourceUrl = source.trim().takeIf { it.isNotEmpty() }, notes = notes,
            tags = RecipeMetaCodec.parseTags(tags), origin = origin, status = status,
            ingredients = lines.map { l -> com.bioos.domain.dishes.RecipeIngredient(l.productId, l.label, l.positiveGrams() ?: 0.0, l.measure, l.estimated || (l.altQty && !l.qtyOk), l.optional, l.included && !l.skipped, l.role, l.source) }
        )
    }

    companion object {
        fun empty(recipeMode: Boolean) = RecipeFormState(null, recipeMode = recipeMode)

        fun emptyRecipe() = RecipeFormState(null, recipeMode = true, recipe = true)

        fun fromRecipe(c: com.bioos.domain.dishes.RecipeCard) = RecipeFormState(
            editId = c.id, name = c.name, portions = c.portions?.toString().orEmpty(), minutes = c.prepMinutes?.toString().orEmpty(), tags = c.tags.joinToString(", "),
            notes = c.notes, source = c.sourceUrl.orEmpty(), steps = c.steps.joinToString("\n"), origin = c.origin, recipeMode = true, recipe = true, draftSaved = c.isDraft,
            tempC = c.tempC?.toString().orEmpty(), pieces = c.pieces?.toString().orEmpty(),
            banner = if (c.isDraft) "Szkic importu — sprawdź składniki i kliknij „Zapisz”. Szkic zostaje na liście przepisów, dopóki go nie zapiszesz albo nie usuniesz." else null,
            lines = c.ingredients.map { i ->
                val qty = listOfNotNull(i.measure, i.source, i.name)
                    .map(com.bioos.domain.dishes.QuantityParser::parse).firstOrNull { it.hasAmount }
                val options = listOfNotNull(i.measure, i.name, i.source).map(com.bioos.domain.dishes.Alternatives::ingredientOptions).firstOrNull { it.size >= 2 }.orEmpty()
                val shared = options.size >= 2
                FormLine(
                    i.productId, i.name, if (i.grams > 0.0) editableGrams(i.grams) else "",
                    note = if (i.productId == null) "bez produktu — wybierz „Zmień produkt”" else if (i.estimated) "gramatura z szacunku !" else null, warn = i.productId == null || i.estimated,
                    optional = i.optional, included = i.included, source = i.source, measure = i.measure, estimated = i.estimated, role = i.role,
                    choiceNames = options, qty = qty, altQty = shared, qtyOk = !shared || (i.productId != null && i.grams > 0 && !i.estimated)
                )
            }
        )

        fun from(c: DishCard) = RecipeFormState(
            editId = c.id, name = c.name, portions = c.portions?.toString().orEmpty(), minutes = c.prepMinutes?.toString().orEmpty(), tags = c.tags.joinToString(", "),
            notes = c.notes.lines().filterNot { it.startsWith("Źródło: ") }.joinToString("\n"), source = c.notes.lines().firstOrNull { it.startsWith("Źródło: ") }?.removePrefix("Źródło: ").orEmpty(),
            steps = c.steps.joinToString("\n"), origin = c.origin, ingredientsEditable = c.hasIngredients, needsLoad = c.hasIngredients, recipeMode = c.isRecipe
        )

        fun fromImport(d: RecipeDraft) = RecipeFormState(
            editId = null, name = d.recipe.name, portions = d.recipe.portions?.toString().orEmpty(), minutes = d.recipe.prepMinutes?.toString().orEmpty(),
            tags = d.recipe.tags.joinToString(", "), steps = d.recipe.steps.joinToString("\n"), origin = DishOrigin.PASTE, recipeMode = true, recipe = true,
            lines = d.lines.map { l ->
                FormLine(
                    l.product?.id, l.product?.displayName ?: l.parsedName, l.grams?.let(::editableGrams).orEmpty(),
                    note = if (l.status == LineStatus.MATCHED) null else listOfNotNull(l.status.label, l.note).joinToString(" — "),
                    warn = l.status != LineStatus.MATCHED, candidates = l.candidates,
                    optional = l.optional, included = !l.optional,
                    alternatives = l.alternatives.mapNotNull { it.product }, source = l.source, variants = l.variants,
                    unlinkedAlts = l.alternatives.filter { it.product == null }.map { it.parsedName },
                    measure = l.measure, estimated = l.status == LineStatus.APPROX || l.status == LineStatus.AI_ESTIMATE || l.note?.contains("!") == true, role = l.role,
                    phrase = l.phrase ?: l.parsedName, qty = l.qty, remembered = l.remembered, approved = l.product == null, altQty = l.altGroup, qtyOk = !l.altGroup,
                    kind = when { l.product != null -> null; l.status == LineStatus.AMBIGUOUS -> "CHOOSE"; l.status == LineStatus.UNKNOWN -> "UNKNOWN"; else -> null }
                )
            },
            source = d.recipe.source.orEmpty(), original = d.recipe.originalText.orEmpty(), warnings = d.recipe.warnings, rejected = d.rejected.map { it.message },
            banner = (if (d.via.isNotEmpty()) d.via + " " else "") + "Szkic importu jest zapisany na liście przepisów — sprawdź składniki i gramatury, a potem kliknij „Zapisz”."
        )

    }
}

/** Formularz dania/przepisu: nazwa, składniki z wyszukiwarką produktów i gramaturą, kroki, porcje, czas, tagi, notatki. Zapis tylko po kliknięciu „Zapisz”; sumy liczy DishCalc. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeFormScreen(initial: RecipeFormState, deps: DishUiDeps, onDone: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    val fields = com.bioos.ui.draftSaver(::recipeFields, ::readRecipeFields)
    var st by androidx.compose.runtime.saveable.rememberSaveable(initial.editId, stateSaver = fields) { mutableStateOf(initial) }
    var baseline by remember(initial) { mutableStateOf(initial) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // pasek wyboru produktu (wspólny komponent): stan (wpisany tekst, wybrany składnik) przeżywa obrót ekranu, okno uprawnień i powrót z aparatu
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var pickTarget by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(PICK_NONE) }   // PICK_NONE = zamknięty, PICK_NEW = nowy składnik, ≥ 0 = indeks składnika
    val picker = remember { com.bioos.data.products.ProductPickerController(deps.catalog, scope) }
    var scanning by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf<com.bioos.ui.products.LabelStart?>(null) }
    val cameraGate = com.bioos.ui.permissions.rememberPermissionGate(listOf(android.Manifest.permission.CAMERA), "Bez zgody na aparat nie zeskanuję kodu — wpisz nazwę albo zrób zdjęcia etykiety.") { error = it }
    fun startPick(target: Int) {
        pickTarget = target
        picker.open(if (target >= 0) st.lines.getOrNull(target)?.label ?: "składnik" else "nowy składnik", query)
    }
    fun closePick() { picker.close(); pickTarget = PICK_NONE; query = "" }
    /** Po wyborze produktu dla składnika z przepisu: gramy z ilości w tekście (gdy puste), koniec „do wyboru” i ZAPIS w pamięci wyborów (ta sama fraza następnym razem). */
    fun afterPick(i: Int, saved: com.bioos.domain.products.ProductData) {
        // dziennik poprawek: użytkownik wybrał produkt dla składnika (pierwotny stan: pewne / do wyboru / nieznane); wybór NIE zapisuje się już po cichu jako domyślny — propozycja po ≥ 2 takich samych poprawkach (Ustawienia → Moje domyślne)
        st.lines.getOrNull(i)?.let { l -> l.phrase?.let { ph -> com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.IMPORT, ph,
            when { l.kind == "CHOOSE" -> com.bioos.domain.quality.OriginalStatus.CHOOSE; l.kind == "UNKNOWN" || l.productId == null -> com.bioos.domain.quality.OriginalStatus.UNKNOWN; else -> com.bioos.domain.quality.OriginalStatus.SURE },
            l.productId, null, com.bioos.domain.quality.ChosenKind.PRODUCT, saved.id, saved.source, com.bioos.domain.ingredients.ProductRefs.of(saved), saved.name, originalName = l.label) } }
        st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k == i) FormLines.select(x, saved).copy(kind = null, remembered = false, approved = true, skipped = false, included = if (x.skipped) !x.optional else x.included) else x })
    }
    /** Podstawienie wybranego produktu: ILOŚĆ (gramy, miara z przepisu) zostaje; zmienia się tylko produkt. */
    fun applyPick(p: com.bioos.domain.products.ProductData) {
        val flag = if (p.source == com.bioos.domain.products.ProductSource.AI_ESTIMATE) "szacunek AI !" else if (!p.confirmed) "do potwierdzenia !" else null
        val t = pickTarget
        if (t in st.lines.indices) afterPick(t, p)
        else st = st.copy(lines = st.lines + FormLine(p.id, p.displayName, "", note = flag, warn = flag != null))
        closePick()
    }
    // po obrocie ekranu kontroler jest nowy, a zapisany cel i tekst zostają: otwieramy pasek ponownie
    LaunchedEffect(Unit) { if (pickTarget != PICK_NONE && !picker.state.value.open) picker.open(if (pickTarget >= 0) st.lines.getOrNull(pickTarget)?.label ?: "składnik" else "nowy składnik", query) }
    var saving by remember { mutableStateOf(false) }
    var undoApprove by remember { mutableStateOf<List<Int>>(emptyList()) }
    val products by remember(deps.products) {
        deps.products.observeAll().map { list -> list.filterNot { it.portionBased } }
    }.collectAsState(initial = emptyList())

    LaunchedEffect(initial.editId) {
        if (st != initial) return@LaunchedEffect
        if (initial.recipe && initial.editId != null) {
            val linked = initial.lines.filter { it.grams.isBlank() && it.qty != null }.mapNotNull { it.productId }.distinct()
                .associateWith { deps.products.get(it) }
            if (st != initial) return@LaunchedEffect
            st = st.copy(lines = st.lines.map { line ->
                if (line.grams.isBlank()) linked[line.productId]?.let { FormLines.regram(line, it) } ?: line else line
            })
        }
        baseline = st
        initial.lines.forEachIndexed { index, line ->
            if (line.choiceNames.size >= 2 && line.candidates.isEmpty()) {
                val options = deps.importService.alternativeProducts(line.choiceNames)
                val unchanged = st == baseline
                st = st.copy(lines = st.lines.mapIndexed { i, current ->
                    if (i == index && current.source == line.source && current.choiceNames == line.choiceNames) current.copy(candidates = options) else current
                })
                if (unchanged) baseline = st
            }
        }
    }

    // wyjście z formularza: szkic importu (przepis DRAFT) zapisuje bieżący stan i zostaje na liście; inne formularze — bez zapisu
    fun leave() {
        if (st.recipe && st.draftSaved) scope.launch {
            val r = deps.recipes.save(st.toWrite(com.bioos.domain.dishes.RecipeStatus.DRAFT), st.editId)
            onDone(if (r is com.bioos.data.dishes.RecipeSaveResult.Saved) "Szkic importu zostaje na liście przepisów — dokończ go i kliknij „Zapisz”." else (r as com.bioos.data.dishes.RecipeSaveResult.Rejected).message)
        } else onDone(null)
    }
    val hasUnsavedChanges = !(st.recipe && st.draftSaved) && st != baseline && (
        st.name.isNotBlank() || st.lines.isNotEmpty() || st.steps.isNotBlank() || st.notes.isNotBlank() ||
            st.portions.isNotBlank() || st.minutes.isNotBlank() || st.tags.isNotBlank() || st.editId != null
    )
    BackHandler(enabled = pickTarget == PICK_NONE) {
        if (hasUnsavedChanges) confirmDiscard = true else leave()
    }
    BackHandler(enabled = pickTarget != PICK_NONE) { closePick() }

    if (confirmDiscard) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Odrzucić niezapisane zmiany?") },
            text = { Text("Wprowadzone dane nie zostały jeszcze zapisane.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; leave() }) { Text("Odrzuć") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Zostań") }
            }
        )
    }

    LaunchedEffect(initial.editId) {
        if (st.needsLoad && initial.editId != null) {
            val data = deps.library.editData(initial.editId)
            val loaded = data?.first?.map { r -> FormLine(r.productId, r.productId?.let { deps.products.get(it)?.displayName } ?: r.name, editableGrams(r.grams)) }
            fun withData(form: RecipeFormState) = if (loaded == null) form.copy(needsLoad = false, ingredientsEditable = false)
                else form.copy(needsLoad = false, cookedWeightG = data.second, lines = loaded)
            baseline = withData(initial)
            st = if (st.lines == initial.lines) withData(st) else st.copy(needsLoad = false)
        }
    }

    fun refs(): List<IngredientRef> = st.lines.filter { it.included }.mapNotNull { l -> val g = l.positiveGrams(); if (l.productId != null && g != null) IngredientRef(l.productId, l.label, g) else null }
    // Zmiana liczby porcji dzieli te same składniki, bez kolejnego odczytu produktów z bazy.
    val previewRefs = remember(st.lines) { refs() }
    var ingredients by remember(previewRefs, deps.dishService) { mutableStateOf(emptyList<Ingredient>()) }
    LaunchedEffect(previewRefs, deps.dishService) {
        if (previewRefs.isNotEmpty()) ingredients = deps.dishService.resolve(previewRefs)
    }
    val portions = st.portions.trim().toIntOrNull()?.takeIf { it in 1..50 }
    val preview = remember(ingredients, st.cookedWeightG, portions, st.name) {
        if (ingredients.isEmpty()) null else when (val c = DishCalc.compute(DishDraft(st.name, ingredients, st.cookedWeightG, portions = portions))) {
            is DishCalculation.Ok -> {
                val m = c.totals.macros
                "Razem: ${"%.0f".format(m.kcal)} kcal • B ${"%.0f".format(m.proteinG)} g • T ${"%.0f".format(m.fatG)} g • W ${"%.0f".format(m.carbsG)} g" +
                    (c.perPortion?.let { p -> " — na porcję: ${"%.0f".format(p.macros.kcal)} kcal, B ${"%.0f".format(p.macros.proteinG)} g" } ?: "") +
                    if (c.totals.micros.incomplete) " (mikro: niekompletne)" else ""
            }
            is DishCalculation.Unknown -> "Brak wartości dla: ${c.ingredients.joinToString()}."
            is DishCalculation.Invalid -> null
        }
    }

    fun save() {
        error = null
        val name = st.name.trim()
        if (name.length < 2) { error = "Podaj nazwę (min. 2 znaki)."; return }
        if (st.portions.isNotBlank() && portions == null) { error = "Porcje: liczba od 1 do 50."; return }
        val minutes = st.minutes.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull()?.takeIf { m -> m in 1..1440 } ?: run { error = "Czas: minuty od 1 do 1440."; return } }
        val invalidAmount = st.lines.firstOrNull { it.included && !it.skipped && it.grams.isNotBlank() && it.positiveGrams() == null }
        if (invalidAmount != null) { error = "${invalidAmount.label} — wpisz ilość w gramach większą od zera."; return }
        val steps = RecipeMetaCodec.decodeSteps(st.steps)
        if (st.recipeMode && steps.isEmpty()) { error = "Przepis musi mieć co najmniej jeden krok."; return }
        if (st.recipe) {
            // PRZEPIS: „do wyboru” i „nieznane” wymagają decyzji (wybór, wyszukanie albo pominięcie) PRZED zapisem; pozycje bez gramatury zostają „do uzupełnienia”
            val undecided = st.lines.filter { it.included && !it.skipped && it.productId == null }
            if (undecided.isNotEmpty()) { error = "Zdecyduj o składnikach (wybierz produkt, wyszukaj albo pomiń): ${undecided.joinToString { it.phrase ?: it.label }}."; return }
            val unapproved = st.lines.filter { it.included && !it.skipped && it.productId != null && !it.approved }
            if (unapproved.isNotEmpty()) {
                val n = unapproved.size
                val pWord = if (n == 1) "pozycja czeka" else if (n % 10 in 2..4 && n % 100 !in 12..14) "pozycje czekają" else "pozycji czeka"
                error = "Zatwierdź przypisania produktów („Zatwierdź pewne” u góry listy albo zmień produkt): $n $pWord na zatwierdzenie."
                return
            }
            val qtyUnconfirmed = st.lines.filter { it.included && !it.skipped && it.altQty && !it.qtyOk }
            if (qtyUnconfirmed.isNotEmpty()) { error = "Potwierdź ilość wspólną dla opcji „lub” przy: ${qtyUnconfirmed.joinToString { it.phrase ?: it.label }}."; return }
            saving = true
            scope.launch {
                val missing = st.lines.count { it.included && (it.productId == null || it.positiveGrams() == null) }
                when (val r = deps.recipes.save(st.toWrite(com.bioos.domain.dishes.RecipeStatus.READY), st.editId)) {
                    is com.bioos.data.dishes.RecipeSaveResult.Saved -> onDone("Zapisano przepis: $name." + if (missing > 0) " Uwaga: $missing składników bez produktu lub gramatury — uzupełnij je przed „Zrobione”." else "")
                    is com.bioos.data.dishes.RecipeSaveResult.Rejected -> error = r.message
                }
                saving = false
            }
            return
        }
        val notesOut = (if (st.source.isNotBlank()) "Źródło: ${st.source.trim()}" + (if (st.notes.isNotBlank()) "\n" else "") else "") + st.notes
        val meta = RecipeMeta(steps, minutes, notesOut, RecipeMetaCodec.parseTags(st.tags), st.origin)
        saving = true
        scope.launch {
            if (!st.ingredientsEditable && st.editId != null) {
                when (val r = deps.library.updateDescription(st.editId!!, name, portions, meta)) {
                    is LibraryResult.Ok -> onDone("Zapisano: $name.")
                    is LibraryResult.Rejected -> error = r.message
                }
            } else {
                val bad = st.lines.filter { it.included }.filter { l -> l.productId == null || l.positiveGrams() == null }
                if (st.lines.isEmpty()) error = "Dodaj co najmniej jeden składnik."
                else if (bad.isNotEmpty()) error = "Uzupełnij produkt i gramy dla: ${bad.joinToString { it.label }}."
                else when (val r = deps.dishService.saveDish(DishSpec(name, refs(), st.cookedWeightG, portions, meta), st.editId)) {
                    is SaveDishResult.Saved -> onDone("Zapisano: $name.")
                    is SaveDishResult.Unknown -> error = "Brak wartości odżywczych dla: ${r.ingredients.joinToString()}."
                    is SaveDishResult.Rejected -> error = r.messages.joinToString(" ")
                }
            }
            saving = false
        }
    }

    if (scanning) {
        com.bioos.ui.products.BarcodeScanner(
            onCode = { code ->
                scanning = false
                scope.launch {
                    when (val r = deps.products.lookupBarcode(code)) {
                        is com.bioos.data.products.LookupResult.Local -> applyPick(r.product)
                        is com.bioos.data.products.LookupResult.Fetched -> applyPick(r.product)
                        is com.bioos.data.products.LookupResult.NotFound -> { error = "Kodu $code nie ma w bazach — dodaj produkt (plus) albo zrób zdjęcia etykiety."; picker.showMessage("Kodu $code nie ma w bazach.") }
                        is com.bioos.data.products.LookupResult.Incomplete -> { error = "Produkt „${r.name}” z kodu $code ma niepełne dane — zrób zdjęcia etykiety."; picker.showMessage("Niepełne dane dla kodu $code.") }
                        is com.bioos.data.products.LookupResult.Failed -> { error = r.message; picker.showMessage(r.message) }
                    }
                }
            },
            onClose = { scanning = false }
        )
        return
    }
    photos?.let { start ->
        com.bioos.ui.products.LabelPhotosScreen(deps.products, deps.configProvider(), start, onSaved = { id -> scope.launch { deps.products.get(id)?.let { applyPick(it) } } }) { msg -> photos = null; msg?.let { error = it } }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(error) {
        if (error != null && listState.layoutInfo.totalItemsCount > 0) listState.scrollToItem(listState.layoutInfo.totalItemsCount - 1)
    }
    Column(Modifier.fillMaxSize()) {
    if (pickTarget == PICK_NONE) LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp), state = listState, contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text(if (st.draftSaved) "Szkic importu" else if (st.editId == null) (if (st.recipeMode) "Nowy przepis" else "Nowe danie") else "Edycja: ${initial.name}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp)) }
        st.banner?.let { b -> item { Text(b, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) } }
        if (st.warnings.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                st.warnings.forEach { w -> Text("! $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
        if (st.rejected.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Pominięto składniki, których nie ma w tekście źródłowym:", style = MaterialTheme.typography.labelMedium)
                st.rejected.forEach { w -> Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
        if (st.original.isNotBlank()) item {
            var show by remember { mutableStateOf(false) }
            Column {
                TextButton(onClick = { show = !show }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (show) "Ukryj oryginał" else "Pokaż oryginał") }
                if (show) Card(Modifier.fillMaxWidth()) { Text(st.original, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp)) }
            }
        }
        item { OutlinedTextField(st.name, { st = st.copy(name = it) }, label = { Text("Nazwa") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(st.portions, { st = st.copy(portions = it) }, label = { Text("Porcje") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(st.minutes, { st = st.copy(minutes = it) }, label = { Text("Czas (min)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
        }
        if (st.recipe) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(st.pieces, { st = st.copy(pieces = it) }, label = { Text("Sztuki") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                OutlinedTextField(st.tempC, { st = st.copy(tempC = it) }, label = { Text("Temperatura (°C)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            }
        }
        item { OutlinedTextField(st.tags, { st = st.copy(tags = it) }, label = { Text("Tagi (po przecinku)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        if (st.source.isNotBlank() || st.origin == DishOrigin.PASTE) item { OutlinedTextField(st.source, { st = st.copy(source = it) }, label = { Text("Źródło (link)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        if (st.source.startsWith("https://")) item { val ctx = androidx.compose.ui.platform.LocalContext.current; TextButton(onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(st.source.trim())).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Otwórz źródło w przeglądarce") } }

        item { Text("Składniki", style = MaterialTheme.typography.titleMedium) }
        if (!st.ingredientsEditable) item { Text("To starsze danie z szacunków AI — składników nie da się edytować, ale możesz zmienić opis.", style = MaterialTheme.typography.bodySmall) }
        if (st.needsLoad) item { Text("Wczytuję składniki…", style = MaterialTheme.typography.bodySmall) }
        if (st.ingredientsEditable && st.recipe) item {
            val pending = st.lines.indices.filter { i -> val x = st.lines[i]; x.productId != null && !x.approved && x.kind == null && !x.skipped }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (pending.isNotEmpty()) Button(onClick = {
                    com.bioos.domain.quality.CorrectionRecorder.confirmedUnchanged(pending.size)   // licznik, bez zdarzeń
                    undoApprove = pending
                    error = null
                    st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k in pending) x.copy(approved = true) else x })
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zatwierdź pewne (${pending.size})") }
                if (undoApprove.isNotEmpty()) OutlinedButton(onClick = {
                    val back = undoApprove; undoApprove = emptyList()
                    st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k in back) x.copy(approved = false) else x })
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cofnij zatwierdzenie") }
            }
        }
        if (st.ingredientsEditable) {
            itemsIndexed(st.lines) { i, l ->
                // edytowany składnik: kolorowa ramka i etykieta, pozostałe przygaszone
                val editing = pickTarget == i
                Card(
                    modifier = Modifier.fillMaxWidth().then(if (editing) Modifier.border(3.dp, BioTokens.Accent, MaterialTheme.shapes.medium) else if (pickTarget != PICK_NONE) Modifier.alpha(0.45f) else Modifier),
                    colors = CardDefaults.cardColors(containerColor = BioTokens.Surface),
                    border = BorderStroke(1.dp, if (l.productId == null || (st.recipe && l.estimated)) BioTokens.Warn.copy(alpha = 0.6f) else BioTokens.Outline)
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (editing) Text("Edytujesz: ${l.label}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        if (st.recipe && l.measure != null) {
                            val g = l.positiveGrams()
                            Text(com.bioos.domain.dishes.RecipeIngredient(l.productId, l.label, g ?: 0.0, l.measure, l.estimated, l.optional, l.included, l.role).display(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            Text("Produkt: ${l.label}", style = MaterialTheme.typography.labelMedium)
                        } else Text(l.label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        l.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = if (l.warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (l.skipped) Text("POMINIĘTY — poza sumami i zapisem (możesz przywrócić)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else if (l.kind == "CHOOSE") Text("DO WYBORU — wybierz jeden produkt, wyszukaj inny albo pomiń składnik", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        else if (l.kind == "UNKNOWN") Text("NIEZNANE — wyszukaj produkt („Zmień produkt”) albo pomiń składnik", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        else if (st.recipe && l.productId != null && !l.approved) Text("przypisano automatycznie — niezatwierdzone; jeśli się nie zgadza, dotknij „Zmień produkt”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (l.altQty) {
                            Text("ilość wspólna dla opcji „lub” (przepis nie podaje osobnych ilości) — sprawdź gramy" + if (l.qtyOk) " ✓ potwierdzona" else " i potwierdź", style = MaterialTheme.typography.labelMedium, color = if (l.qtyOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                        }
                        if (st.recipe && l.included && !l.skipped) {
                            val reviewBadge = when {
                                l.productId == null -> "Do sprawdzenia: wybierz produkt"
                                l.positiveGrams() == null -> "Do sprawdzenia: wpisz gramaturę"
                                l.estimated -> "Do sprawdzenia: ilość przybliżona — sprawdź i potwierdź"
                                else -> null
                            }
                            reviewBadge?.let { Text("! $it", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = BioTokens.Warn) }
                        }
                        if (st.recipe && (!l.qtyOk || l.estimated) && l.productId != null) {
                            TextButton(enabled = l.positiveGrams() != null, onClick = {
                                st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k == i) x.copy(qtyOk = true, estimated = false, note = null, warn = false) else x })
                            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Potwierdzam ilość") }
                        }
                        l.source?.let { Text("Z tekstu: „$it”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (l.optional) Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(l.included, { v -> st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k == i) x.copy(included = v) else x }) })
                            Text("  opcjonalny — ${if (l.included) "wliczony do sum" else "poza sumami"}", style = MaterialTheme.typography.labelMedium)
                        }
                        if (l.altQty && l.candidates.isEmpty() && l.choiceNames.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            l.choiceNames.forEach { option ->
                                AssistChip(onClick = { query = option; startPick(i) }, label = { Text("Wybierz: $option") })
                            }
                        }
                        if (l.candidates.isNotEmpty() && (l.altQty || l.productId == null)) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (if (l.altQty) l.candidates else l.candidates.take(3)).forEach { cand ->
                                AssistChip(onClick = { scope.launch {
                                    val saved: ProductData? = if (cand.id != 0L) cand else when (val r = deps.products.adoptOnline(cand)) {
                                        is com.bioos.data.products.AdoptResult.Added -> r.product; is com.bioos.data.products.AdoptResult.Existing -> r.product; is com.bioos.data.products.AdoptResult.Rejected -> null
                                    }
                                    if (saved == null) error = "Nie udało się zapisać produktu „${cand.name}” — dane są niespójne."
                                    else afterPick(i, saved) } }, label = { Text(cand.displayName) })
                            }
                        }
                        if (l.variants.isNotEmpty() && l.productId != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Inny wariant:", style = MaterialTheme.typography.labelMedium)
                            l.variants.take(6).forEach { v ->
                                AssistChip(onClick = { scope.launch {
                                    val saved: ProductData? = if (v.id != 0L) v else when (val r = deps.products.adoptOnline(v)) {
                                        is com.bioos.data.products.AdoptResult.Added -> r.product; is com.bioos.data.products.AdoptResult.Existing -> r.product; is com.bioos.data.products.AdoptResult.Rejected -> null
                                    }
                                    if (saved == null) error = "Nie udało się zapisać produktu „${v.name}” — dane są niespójne."
                                    else afterPick(i, saved)
                                } }, label = { Text("${v.displayName} • ${"%.0f".format(v.nutrients.kcal)} kcal") })
                            }
                        }
                        if (l.unlinkedAlts.isNotEmpty()) l.unlinkedAlts.forEach { alt ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("lub: $alt — brak w bazie", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    // alternatywa nie znika: osobny składnik (poza sumami), do którego wybierasz produkt przyciskiem „Zmień produkt”
                                    st = st.copy(lines = st.lines.map { x -> if (x === l) x.copy(unlinkedAlts = x.unlinkedAlts - alt) else x } +
                                        FormLine(null, alt, l.grams, note = "alternatywa z tekstu — wybierz produkt albo usuń", warn = true, optional = true, included = false, source = l.source))
                                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj jako osobny składnik") }
                            }
                        }
                        if (l.alternatives.isNotEmpty() && l.productId != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("lub:", style = MaterialTheme.typography.labelMedium)
                            l.alternatives.forEach { alt ->
                                AssistChip(onClick = {
                                    // zamiana jednym stuknięciem: poprzedni produkt zostaje na liście alternatyw (można wrócić)
                                    val old = products.firstOrNull { it.id == l.productId }
                                    st = st.copy(lines = st.lines.mapIndexed { k, x ->
                                        if (k == i) FormLines.select(x, alt).copy(
                                            alternatives = (listOfNotNull(old) + x.alternatives).filter { it.id != alt.id }) else x
                                    })
                                }, label = { Text("Zamień na: ${alt.displayName}") })
                            }
                        }
                        OutlinedTextField(l.grams, { v -> st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k == i) {
                            val valid = v.trim().replace(',', '.').toDoubleOrNull()?.let { it.isFinite() && it > 0.0 } == true
                            val clearMissing = valid && x.note?.contains("wpisz gramy") == true
                            x.copy(grams = v, qtyOk = !x.altQty, note = if (clearMissing) null else x.note, warn = if (clearMissing) false else x.warn)
                        } else x }) }, label = { Text("Gramy") }, singleLine = true,
                            isError = l.included && !l.skipped && l.grams.isNotBlank() && l.positiveGrams() == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { query = ""; startPick(i) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zmień produkt") }
                            if (l.productId == null && !l.skipped) TextButton(onClick = {
                                l.phrase?.let { ph -> com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.IMPORT, ph, if (l.kind == "CHOOSE") com.bioos.domain.quality.OriginalStatus.CHOOSE else com.bioos.domain.quality.OriginalStatus.UNKNOWN, null, null, com.bioos.domain.quality.ChosenKind.SKIPPED, originalName = l.label) }
                                st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k == i) x.copy(skipped = true, included = false) else x }) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pomiń składnik") }
                            if (l.skipped) TextButton(onClick = { st = st.copy(lines = st.lines.mapIndexed { k, x -> if (k == i) x.copy(skipped = false, included = !x.optional) else x }) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Przywróć") }
                            TextButton(onClick = { st = st.copy(lines = st.lines.filterIndexed { k, _ -> k != i }) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń") }
                        }
                    }
                }
            }
            item { OutlinedButton(onClick = { query = ""; startPick(PICK_NEW) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Dodaj składnik") } }
            preview?.let { p -> item { Text(p, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) } }
        }

        item { OutlinedTextField(st.steps, { st = st.copy(steps = it) }, label = { Text(if (st.recipeMode) "Kroki (jeden na linię) — wymagane" else "Kroki (opcjonalnie, jeden na linię)") }, minLines = 4, modifier = Modifier.fillMaxWidth()) }
        item { OutlinedTextField(st.notes, { st = st.copy(notes = it) }, label = { Text("Notatki") }, minLines = 2, modifier = Modifier.fillMaxWidth()) }
    }
    if (pickTarget == PICK_NONE) {
            error?.let { e -> Text(e, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) }
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { save() }, enabled = !saving && !st.needsLoad, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (saving) "Zapisuję…" else "Zapisz") }
                OutlinedButton(onClick = { leave() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (st.recipe && st.draftSaved) "Zostaw szkic" else "Anuluj") }
                if (st.recipe && st.draftSaved && st.editId != null) TextButton(onClick = { scope.launch { deps.recipes.delete(st.editId!!); onDone("Szkic importu usunięty.") } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Usuń szkic") }
            }
    }
    com.bioos.ui.products.ProductPickerBar(
        controller = picker, repo = deps.products, query = query, onQueryChange = { query = it }, onPicked = { applyPick(it) }, onClose = { closePick() },
        onScan = { cameraGate { scanning = true } }, onPhotos = { photos = com.bioos.ui.products.LabelStart(name = query.trim()) },
        expanded = pickTarget != PICK_NONE,
        modifier = if (pickTarget != PICK_NONE) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth()
    )
    }
}

internal const val PICK_NONE = -2
internal const val PICK_NEW = -1

/** Podstawianie produktu w składniku formularza (czysta funkcja, testowana): ilość i miara zostają, zmienia się produkt i jego oznaczenia. */
object FormLines {
    fun withProduct(l: FormLine, p: com.bioos.domain.products.ProductData): FormLine {
        val flag = if (p.source == com.bioos.domain.products.ProductSource.AI_ESTIMATE) "szacunek AI !" else if (!p.confirmed) "do potwierdzenia !" else null
        return l.copy(productId = p.id, label = p.displayName, note = flag, warn = flag != null, candidates = emptyList())
    }

    fun select(line: FormLine, product: ProductData): FormLine {
        val changed = line.productId != product.id && line.altQty
        val selected = withProduct(line, product).let { if (line.altQty) it.copy(candidates = line.candidates) else it }
        return regram(if (changed) selected.copy(grams = if (line.qty?.needsProduct == true) "" else line.grams, qtyOk = false) else selected, product)
    }

    /** Gramy po wyborze produktu: gdy pole jest puste, a linia miała ilość (miara domowa, ml, sztuki), liczy je KOD z danych wybranego produktu lub założonych miar płynów/sztuk. */
    fun regram(l: FormLine, p: com.bioos.domain.products.ProductData): FormLine {
        if (l.grams.isNotBlank() || l.qty == null) return l
        val q = l.qty
        // plaster, kromka, ząbek, puszka…: waga TEJ jednostki (jak w Kuchni i w imporcie), nigdy masa całej sztuki/opakowania; bez niej — pytanie o gramy
        val unit = q.pieceUnit
        if (q.grams == null && q.pieces != null && unit != null && unit != com.bioos.domain.ingredients.PieceUnit.PIECE) {
            return when (val r = com.bioos.domain.kitchen.MeasureResolver.resolveParsed(q, l.measure ?: l.source ?: l.label, p, l.label)) {
                is com.bioos.domain.kitchen.MeasureOutcome.Grams ->
                    l.copy(grams = editableGrams(r.grams), estimated = l.estimated || r.warn, note = r.note, warn = l.warn || r.warn)
                is com.bioos.domain.kitchen.MeasureOutcome.Unresolved -> l.copy(note = r.question, warn = true)
            }
        }
        val resolved = com.bioos.domain.dishes.QuantityResolver.gramsWithAssumed(q, p, l.source ?: l.label)
        // zapisana waga sztuki, o ile wiarygodna (2 g dla banana to pomyłka): inaczej bezpieczne założenie kulinarne z „!”
        val storedPiece = p.pieceWeightG?.takeIf { !com.bioos.domain.kitchen.AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(p) }
        val assumedPiece = if (q.pieces != null && storedPiece == null) com.bioos.domain.kitchen.AssumedCulinaryMeasures.pieceWeight(p) else null
        val g: Double? = when {
            q.grams != null -> q.grams
            q.pieces != null && storedPiece != null -> q.pieces * storedPiece
            q.pieces != null && assumedPiece != null -> q.pieces * assumedPiece.grams
            q.needsProduct -> resolved?.grams
            else -> null
        }
        if (g == null || g <= 0.0) {
            val reason = when {
                q.pieces != null -> "podano sztuki, a nie znam wagi sztuki — wpisz gramy"
                q.needsProduct -> "nie znam gęstości produktu — wpisz gramy"
                else -> null
            }
            return if (reason != null) l.copy(note = reason, warn = true) else l
        }
        val note = when {
            assumedPiece != null -> "przyjęto: ${assumedPiece.what} (${"%.0f".format(assumedPiece.grams)} g/szt.) !"
            resolved != null -> resolved.note
            else -> "Gramatura z danych produktu"
        }
        val est = l.estimated || resolved?.warn == true || assumedPiece != null
        return l.copy(grams = editableGrams(g), estimated = est, note = note, warn = l.warn || est)
    }
}
