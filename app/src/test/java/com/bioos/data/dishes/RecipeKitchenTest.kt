package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.kitchen.FakeKitchenStore
import com.bioos.data.kitchen.KitchenRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.cooking.CookingCommand
import com.bioos.domain.cooking.CookingController
import com.bioos.domain.cooking.TimerHints
import com.bioos.domain.dishes.IngredientChangeKind
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeDiffer
import com.bioos.domain.dishes.RecipeMeta
import com.bioos.domain.dishes.RecipeScaling
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.dishes.RecipeVariants
import com.bioos.domain.dishes.StepChange
import com.bioos.domain.dishes.StepChangeKind
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ParsedCall
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolCallParser
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przepis w Kuchni: powiązanie rozmowy, różnica względem oryginału, brak nadpisania bez potwierdzenia, wariant, skalowanie porcji, tryb gotowania. */
class RecipeKitchenTest {
    // ---------- atrapy ----------
    private class Store : DishStore, DishLibraryStore {
        val rows = linkedMapOf<Long, SavedDishEntity>()
        private val flow = MutableStateFlow<List<SavedDishEntity>>(emptyList())
        private var next = 1L
        private fun push() { flow.value = rows.values.toList() }
        override fun observeAll(): Flow<List<SavedDishEntity>> = flow
        override suspend fun getDish(id: Long) = rows[id]
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insertDish(dish: SavedDishEntity): Long { val id = next++; rows[id] = dish.copy(id = id); push(); return id }
        override suspend fun insert(e: SavedDishEntity) = insertDish(e)
        override suspend fun updateDish(dish: SavedDishEntity) { rows[dish.id] = dish; push() }
        override suspend fun update(e: SavedDishEntity) = updateDish(e)
        override suspend fun delete(id: Long) { rows.remove(id); push() }
        override suspend fun insertLog(log: NutritionLogEntity) = 1L
        override suspend fun getLog(id: Long): NutritionLogEntity? = null
        override suspend fun deleteLog(id: Long) {}
    }

    private class RStore : RecipeStore {
        val rows = linkedMapOf<Long, com.bioos.data.db.RecipeEntity>()
        private val flow = MutableStateFlow<List<com.bioos.data.db.RecipeEntity>>(emptyList())
        private var next = 1L
        private fun push() { flow.value = rows.values.toList() }
        override fun observeAll(): Flow<List<com.bioos.data.db.RecipeEntity>> = flow
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(e: com.bioos.data.db.RecipeEntity): Long { val id = next++; rows[id] = e.copy(id = id); push(); return id }
        override suspend fun update(e: com.bioos.data.db.RecipeEntity) { rows[e.id] = e; push() }
        override suspend fun delete(id: Long) { rows.remove(id); push() }
        override suspend fun markOpened(id: Long, ms: Long) { rows[id]?.let { rows[id] = it.copy(lastOpenedAtMs = ms); push() } }
        override suspend fun markUsed(id: Long, ms: Long) { rows[id]?.let { rows[id] = it.copy(lastUsedAtMs = ms); push() } }
    }

    private class Products : ProductStore {
        val rows = linkedMapOf<Long, ProductData>()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = rows.size + 1L; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private class Env {
        val store = Store(); val products = Products()
        var now = 1_000L
        val dishService = DishService(store, products) { now }
        val rstore = RStore()
        val recipes = RecipeService(rstore, dishService) { now }
        val kitchenStore = FakeKitchenStore()
        val kitchen = KitchenRepository(kitchenStore) { now++ }
        val service = RecipeKitchenService(kitchen, recipes, dishService)
        init {
            products.rows[1] = ProductData(1, "Jajko", null, null, emptyList(), Nutrients100(140.0, 12.0, 10.0, 1.0), ProductSource.OWN, true)
            products.rows[2] = ProductData(2, "Ryż", null, null, emptyList(), Nutrients100(360.0, 7.0, 1.0, 80.0), ProductSource.OWN, true)
            products.rows[3] = ProductData(3, "Majonez", null, null, emptyList(), Nutrients100(700.0, 1.0, 75.0, 2.0), ProductSource.OWN, true)
        }
        suspend fun recipe(name: String = "Jajka z ryżem", portions: Int? = 2, steps: List<String> = listOf("Ugotuj ryż 15 minut.", "Usmaż jajka.", "Podaj.")): Long =
            (recipes.save(com.bioos.domain.dishes.RecipeWrite(
                name, listOf(com.bioos.domain.dishes.RecipeIngredient(1, "Jajko", 100.0, "2 jajka"), com.bioos.domain.dishes.RecipeIngredient(2, "Ryż", 100.0, "100 g ryżu")), steps, 20, null, portions, null, null, "nota", listOf("obiad")
            )) as RecipeSaveResult.Saved).id
    }

    private fun snap(portions: Int? = 2, steps: List<String> = listOf("a", "b", "c"), ings: List<IngredientRef> = listOf(IngredientRef(1, "Jajko", 100.0), IngredientRef(2, "Ryż", 100.0))) =
        RecipeSnapshot("Zupa", portions, ings, steps, null)

    // ---------- skalowanie porcji ----------

    @Test fun `skalowanie porcji - gramatury proporcjonalnie, 0,1 g precyzji, granice i brak porcji`() {
        val s = RecipeScaling.scale(snap(2, ings = listOf(IngredientRef(1, "Jajko", 100.0), IngredientRef(2, "Sól", 1.5))), 3)!!
        assertEquals(3, s.portions); assertEquals(150.0, s.ingredients[0].grams, 0.0); assertEquals(2.3, s.ingredients[1].grams, 1e-9)   // 1,5·1,5 = 2,25 → 2,3
        assertEquals(25.0, RecipeScaling.scale(snap(4), 1)!!.ingredients[0].grams, 0.0)
        assertNull(RecipeScaling.scale(snap(portions = null), 2)); assertNull(RecipeScaling.scale(snap(2), 0)); assertNull(RecipeScaling.scale(snap(2), 51))
        assertEquals(snap(2).ingredients, RecipeScaling.scale(snap(2), 2)!!.ingredients)                               // te same porcje = bez zmian
        assertEquals(300.0, RecipeScaling.scale(RecipeSnapshot("x", 2, emptyList(), emptyList(), 200.0), 3)!!.cookedWeightG!!, 0.0)
    }

    // ---------- różnica względem oryginału ----------

    @Test fun `diff skladnikow - dodany, usuniety, zmieniona ilosc, bez zmian nic`() {
        val old = listOf(IngredientRef(1, "Jajko", 100.0), IngredientRef(2, "Ryż", 100.0))
        assertTrue(RecipeDiffer.ingredientChanges(old, old).isEmpty())
        val ch = RecipeDiffer.ingredientChanges(old, listOf(IngredientRef(1, "Jajko", 150.0), IngredientRef(3, "Majonez", 20.0)))
        assertEquals(3, ch.size)
        assertTrue(ch.any { it.kind == IngredientChangeKind.AMOUNT_CHANGED && it.name == "Jajko" && it.oldGrams == 100.0 && it.newGrams == 150.0 })
        assertTrue(ch.any { it.kind == IngredientChangeKind.REMOVED && it.name == "Ryż" })
        assertTrue(ch.any { it.kind == IngredientChangeKind.ADDED && it.name == "Majonez" && it.newGrams == 20.0 })
        assertTrue(RecipeDiffer.ingredientChanges(old, listOf(IngredientRef(1, "Jajko", 100.04), IngredientRef(2, "Ryż", 100.0))).isEmpty())   // drobiazg poniżej 0,05 g
    }

    @Test fun `diff krokow - zmieniony krok, dodany, usuniety, wstawiony w srodku nie psuje reszty`() {
        val old = listOf("Ugotuj ryż.", "Usmaż jajka.", "Podaj.")
        assertTrue(RecipeDiffer.stepChanges(old, old).isEmpty())
        assertEquals(listOf(StepChange(StepChangeKind.CHANGED, 2, "Usmaż jajka.", "Usmaż jajka na maśle.")), RecipeDiffer.stepChanges(old, listOf("Ugotuj ryż.", "Usmaż jajka na maśle.", "Podaj.")))
        assertEquals(listOf(StepChange(StepChangeKind.ADDED, 4, null, "Posyp szczypiorkiem.")), RecipeDiffer.stepChanges(old, old + "Posyp szczypiorkiem."))
        assertEquals(listOf(StepChange(StepChangeKind.REMOVED, 1, "Ugotuj ryż.", null)), RecipeDiffer.stepChanges(old, old.drop(1)))
        assertEquals(listOf(StepChange(StepChangeKind.ADDED, 2, null, "Dopraw.")), RecipeDiffer.stepChanges(old, listOf("Ugotuj ryż.", "Dopraw.", "Usmaż jajka.", "Podaj.")))   // wstawienie, reszta nietknięta
    }

    @Test fun `diff - nazwa, porcje i makro z kodu, pusty gdy brak zmian`() {
        val a = snap(); val b = a.copy(name = "Zupa 2", portions = 4)
        val d = RecipeDiffer.diff(a, b, com.bioos.domain.dishes.Macros4(500.0, 19.0, 11.0, 81.0), com.bioos.domain.dishes.Macros4(1000.0, 38.0, 22.0, 162.0))
        assertEquals("Zupa" to "Zupa 2", d.nameChanged); assertEquals(2, d.oldPortions); assertEquals(4, d.newPortions)
        assertEquals(500.0, d.macroDelta!!.kcal, 0.0); assertEquals(19.0, d.macroDelta!!.proteinG, 0.0); assertFalse(d.isEmpty)
        assertTrue(RecipeDiffer.diff(a, a, null, null).isEmpty); assertNull(RecipeDiffer.diff(a, a, null, null).macroDelta)
        assertEquals("Zupa (wariant)", RecipeVariants.name("Zupa", listOf("Zupa"))); assertEquals("Zupa (wariant 2)", RecipeVariants.name("Zupa (wariant)", listOf("Zupa", "Zupa (wariant)")))
    }

    // ---------- powiązanie rozmowy z przepisem, brak nadpisania, wariant ----------

    @Test fun `otworz w Kuchni - rozmowa powiazana z przepisem, szkic z skladnikami i krokami, wznowienie ostatniej, nowa na zadanie`() = runBlocking {
        val e = Env(); val id = e.recipe()
        val c1 = e.service.open(id)!!
        val conv = e.kitchen.conversation(c1)!!
        assertEquals(id, conv.recipeId); assertTrue(conv.title.startsWith("Przepis: Jajka z ryżem"))
        val d = e.kitchen.draft(c1)
        assertEquals(2, d.ingredients.size); assertEquals(2, d.portions); assertEquals(3, d.steps.size); assertEquals("Jajka z ryżem", d.name)
        assertNotNull(e.rstore.rows[id]!!.lastOpenedAtMs)                                       // ostatnie otwarcie zapisane
        assertEquals(c1, e.service.open(id))                                                    // wznowienie ostatniej rozmowy
        val c2 = e.service.open(id, forceNew = true)!!
        assertNotEquals(c1, c2)
        assertEquals(listOf(c2, c1), e.service.conversationsFor(id).map { it.id })              // lista rozmów o przepisie, najnowsza pierwsza
        assertTrue(e.service.conversationsFor(999).isEmpty())
        e.rstore.rows[50] = com.bioos.data.db.RecipeEntity(50, "Stare AI", steps = "a")
        assertNull(e.service.open(50))                                                          // bez składników z bazy nie da się otworzyć
        assertNull(e.service.open(777))
    }

    @Test fun `zmiany w rozmowie sa tylko propozycja - oryginal nietkniety do potwierdzenia, diff pokazuje roznice z makro z kodu`() = runBlocking {
        val e = Env(); val id = e.recipe()
        val conv = e.service.open(id)!!
        assertTrue(e.service.diff(conv)!!.isEmpty)
        val before = e.rstore.rows[id]!!
        // „model” zmienia szkic (ten sam zapis, co wykonawca narzędzi): więcej jajek, dodatkowy majonez, zmieniony krok
        val d = e.kitchen.draft(conv)
        e.kitchen.saveDraft(conv, d.copy(ingredients = listOf(IngredientRef(1, "Jajko", 200.0), IngredientRef(2, "Ryż", 100.0), IngredientRef(3, "Majonez", 20.0)), steps = listOf("Ugotuj ryż 15 minut.", "Usmaż jajka na maśle.", "Podaj.")))
        assertEquals(before, e.rstore.rows[id])                                                  // oryginał bez zmian
        val diff = e.service.diff(conv)!!
        assertFalse(diff.isEmpty)
        assertEquals(setOf(IngredientChangeKind.AMOUNT_CHANGED, IngredientChangeKind.ADDED), diff.ingredients.map { it.kind }.toSet())
        assertEquals(1, diff.steps.size); assertEquals(StepChangeKind.CHANGED, diff.steps[0].kind)
        assertEquals(500.0, diff.oldMacros!!.kcal, 1e-9)                                        // 140 + 360
        assertEquals(500.0 + 140.0 + 140.0, diff.newMacros!!.kcal, 1e-9)                        // + 100 g jajka + 20 g majonezu (140 kcal)
        assertEquals(280.0, diff.macroDelta!!.kcal, 1e-9)
        // „Odrzuć” przywraca oryginał, a oryginał dalej nietknięty
        assertTrue(e.service.discard(conv)); assertTrue(e.service.diff(conv)!!.isEmpty); assertEquals(before, e.rstore.rows[id])
    }

    @Test fun `zapisz zmiany nadpisuje oryginal zachowujac tagi, czas, notatki i ulubione`() = runBlocking {
        val e = Env(); val id = e.recipe()
        e.recipes.toggleFavorite(id)
        val conv = e.service.open(id)!!
        e.kitchen.saveDraft(conv, e.kitchen.draft(conv).copy(ingredients = listOf(IngredientRef(1, "Jajko", 300.0), IngredientRef(2, "Ryż", 100.0)), steps = listOf("Jedyny krok.")))
        val r = e.service.saveChanges(conv)
        assertTrue(r is RecipeSaveResult.Saved && r.id == id)
        val row = e.rstore.rows[id]!!
        assertEquals("Jedyny krok.", row.steps)
        val ings = com.bioos.domain.dishes.RecipeIngredientsJson.decode(row.ingredientsJson)
        assertEquals(listOf(300.0, 100.0), ings.map { it.grams }); assertNull(ings[0].measure); assertEquals("100 g ryżu", ings[1].measure)   // miara zostaje tylko tam, gdzie gramatura się nie zmieniła
        assertEquals(20, row.prepMinutes); assertEquals("nota", row.notes); assertEquals("obiad", row.tags); assertTrue(row.favorite)
        assertTrue(e.service.diff(conv)!!.isEmpty)                                              // po zapisie szkic = oryginał
        assertEquals(1, e.rstore.rows.size)
    }

    @Test fun `wariant - nowy przepis, oryginal bez zmian, rozmowa przechodzi na wariant, unikalna nazwa`() = runBlocking {
        val e = Env(); val id = e.recipe()
        val conv = e.service.open(id)!!
        val original = e.rstore.rows[id]!!
        e.kitchen.saveDraft(conv, e.kitchen.draft(conv).copy(ingredients = listOf(IngredientRef(1, "Jajko", 100.0), IngredientRef(3, "Majonez", 10.0)), steps = listOf("Wariant krok.")))
        val r = e.service.saveVariant(conv) as RecipeSaveResult.Saved
        assertNotEquals(id, r.id)
        assertEquals(original, e.rstore.rows[id])                                                // oryginał nietknięty
        val variant = e.rstore.rows[r.id]!!
        assertEquals("Jajka z ryżem (wariant)", variant.name); assertEquals("Wariant krok.", variant.steps); assertEquals("obiad", variant.tags); assertFalse(variant.favorite)
        assertEquals(r.id, e.kitchen.conversation(conv)!!.recipeId)                             // rozmowa dotyczy teraz wariantu
        assertTrue(e.service.diff(conv)!!.isEmpty)
        // drugi wariant z tego samego oryginału dostaje kolejną nazwę
        val conv2 = e.service.open(id, forceNew = true)!!
        e.kitchen.saveDraft(conv2, e.kitchen.draft(conv2).copy(steps = listOf("Inny.")))
        assertEquals("Jajka z ryżem (wariant 2)", e.rstore.rows[(e.service.saveVariant(conv2) as RecipeSaveResult.Saved).id]!!.name)
        // zapis bez kroków albo ze zwykłej rozmowy jest odrzucony
        val plain = e.kitchen.newConversation()
        assertTrue(e.service.saveChanges(plain) is RecipeSaveResult.Rejected); assertTrue(e.service.saveVariant(plain) is RecipeSaveResult.Rejected)
        assertNull(e.service.diff(plain))
    }

    // ---------- narzędzia rozmowy: porcje i kroki ----------

    @Test fun `narzedzia - skaluj porcje przelicza gramatury, a kroki mozna edytowac, dodawac i usuwac z walidacja`() = runBlocking {
        val env = Kit.Env()
        env.drafts.draft = com.bioos.domain.kitchen.KitchenDraft("Przepis", listOf(IngredientRef(1, "Jajko", 100.0)), null, 2, listOf("Pierwszy.", "Drugi."))
        val ex = env.executor
        assertTrue(ex.execute(ToolCall.ScalePortions(4)) is ToolResult.Ok)
        assertEquals(200.0, env.drafts.draft.ingredients[0].grams, 0.0); assertEquals(4, env.drafts.draft.portions)
        assertTrue(ex.execute(ToolCall.ScalePortions(0)) is ToolResult.Rejected)
        env.drafts.draft = env.drafts.draft.copy(portions = null)
        assertTrue(ex.execute(ToolCall.ScalePortions(2)).message.contains("liczby porcji"))      // bez porcji nie skalujemy
        assertTrue(ex.execute(ToolCall.EditStep(2, "Drugi inaczej.")) is ToolResult.Ok); assertEquals("Drugi inaczej.", env.drafts.draft.steps[1])
        assertTrue(ex.execute(ToolCall.EditStep(5, "x")) is ToolResult.Rejected); assertTrue(ex.execute(ToolCall.EditStep(1, "  ")) is ToolResult.Rejected)
        assertTrue(ex.execute(ToolCall.AddStep("Trzeci.", null)) is ToolResult.Ok); assertEquals(listOf("Pierwszy.", "Drugi inaczej.", "Trzeci."), env.drafts.draft.steps)
        assertTrue(ex.execute(ToolCall.AddStep("Zerowy.", 0)) is ToolResult.Ok); assertEquals("Zerowy.", env.drafts.draft.steps[0])
        assertTrue(ex.execute(ToolCall.AddStep("x", 99)) is ToolResult.Rejected)
        assertTrue(ex.execute(ToolCall.RemoveStep(1)) is ToolResult.Ok); assertEquals(3, env.drafts.draft.steps.size)
        assertTrue(ex.execute(ToolCall.RemoveStep(9)) is ToolResult.Rejected)
    }

    @Test fun `parser narzedzi przepisu`() {
        fun parse(n: String, json: String) = ToolCallParser.parse(n, JSONObject(json))
        assertEquals(ToolCall.ScalePortions(4), (parse("skaluj_porcje", "{\"porcje\":4}") as ParsedCall.Ok).call)
        assertEquals(ToolCall.EditStep(2, "Nowy."), (parse("ustaw_krok", "{\"numer\":2,\"tekst\":\"Nowy.\"}") as ParsedCall.Ok).call)
        assertEquals(ToolCall.AddStep("Kolejny.", 1), (parse("dodaj_krok", "{\"tekst\":\"Kolejny.\",\"po_kroku\":1}") as ParsedCall.Ok).call)
        assertEquals(ToolCall.RemoveStep(3), (parse("usun_krok", "{\"numer\":3}") as ParsedCall.Ok).call)
        assertTrue(parse("ustaw_krok", "{\"tekst\":\"x\"}") is ParsedCall.Invalid); assertTrue(parse("skaluj_porcje", "{}") is ParsedCall.Invalid)
    }

    // ---------- tryb gotowania ----------

    @Test fun `tryb gotowania - nawigacja krok po kroku, granice, powtorz, przejdz do`() {
        val c = CookingController(snap(steps = listOf("Jeden.", "Dwa.", "Trzy.")))
        assertEquals("Jeden.", c.currentStep); assertTrue(c.isFirst); assertFalse(c.handle(CookingCommand.Previous).ok)
        assertEquals("Krok 2 z 3: Dwa.", c.handle(CookingCommand.Next).speech)
        assertEquals("Krok 2 z 3: Dwa.", c.handle(CookingCommand.Repeat).speech)
        c.handle(CookingCommand.Next); assertTrue(c.isLast); assertFalse(c.handle(CookingCommand.Next).ok)
        assertTrue(c.handle(CookingCommand.GoTo(1)).ok); assertEquals(0, c.stepIndex); assertFalse(c.handle(CookingCommand.GoTo(9)).ok)
        assertFalse(CookingController(snap(steps = emptyList())).handle(CookingCommand.Next).ok)
    }

    @Test fun `tryb gotowania - skalowanie porcji w locie nie zmienia przepisu, brak porcji i zakres`() {
        val s = snap(2)
        val c = CookingController(s)
        assertEquals(100.0, c.ingredients()[0].grams, 0.0)
        assertTrue(c.handle(CookingCommand.ScalePortions(6)).ok); assertEquals(300.0, c.ingredients()[0].grams, 0.0); assertEquals(6, c.portions)
        assertEquals(100.0, s.ingredients[0].grams, 0.0)                                          // oryginał (migawka) bez zmian
        assertFalse(c.handle(CookingCommand.ScalePortions(0)).ok); assertEquals(6, c.portions)
        val noPortions = CookingController(snap(portions = null))
        assertFalse(noPortions.handle(CookingCommand.ScalePortions(3)).ok); assertEquals(100.0, noPortions.ingredients()[0].grams, 0.0)
    }

    @Test fun `tryb gotowania - minutniki lokalne z zegarem, podpowiedz z tekstu kroku, zakonczenie`() {
        var now = 0L
        val c = CookingController(snap(steps = listOf("Gotuj 15 minut.", "Smaż 2–3 min.", "Odstaw na godzinę.", "Bez czasu.")), { now })
        assertEquals(15.0, c.timerHint()!!, 0.0)
        assertTrue(c.handle(CookingCommand.StartTimer(c.timerHint()!!)).ok)
        assertEquals(1, c.timers.size); assertEquals("Krok 1", c.timers[0].label)
        now = 14 * 60_000L; assertTrue(c.collectFinished().isEmpty()); assertEquals(60_000L, c.timers[0].remainingMs(now))
        now = 15 * 60_000L; assertEquals(1, c.collectFinished().size); assertTrue(c.timers.isEmpty())
        c.handle(CookingCommand.Next); assertEquals(3.0, c.timerHint()!!, 0.0)                     // górna wartość przedziału
        c.handle(CookingCommand.Next); assertEquals(60.0, c.timerHint()!!, 0.0)
        c.handle(CookingCommand.Next); assertNull(c.timerHint())
        assertFalse(c.handle(CookingCommand.StartTimer(0.0)).ok); assertFalse(c.handle(CookingCommand.StartTimer(99999.0)).ok)
        val id = c.timers.let { c.handle(CookingCommand.StartTimer(5.0)); c.timers.last().id }
        assertTrue(c.handle(CookingCommand.CancelTimer(id)).ok); assertFalse(c.handle(CookingCommand.CancelTimer(id)).ok)
        assertEquals(0.5, TimerHints.minutesIn("Smaż 30 sekund.")!!, 1e-9); assertEquals(90.0, TimerHints.minutesIn("Piecz 1,5 godz.")!!, 1e-9)
        assertNull(TimerHints.minutesIn("Wymieszaj dokładnie."))
    }

    @Test fun `prompt Kuchni - skladniki i kroki bez wartosci odzywczych, a zasady pracy nad przepisem sa w systemie`() {
        val plan = com.bioos.domain.kitchen.ContextWindow.plan(emptyList(), null)
        val user = com.bioos.domain.kitchen.KitchenPrompts.user(plan, listOf("1. Jajko — 100 g", "2. Ryż — 100 g"), "zrób na 4 porcje", listOf("1. Ugotuj ryż.", "2. Usmaż jajka."), "Jajka z ryżem")
        assertTrue(user.contains("Kroki przepisu „Jajka z ryżem”") && user.contains("1. Ugotuj ryż.") && user.contains("Jajko — 100 g"))
        assertFalse(Regex("(?i)kcal|białk|tłuszcz|węglowodan").containsMatchIn(user.replace("Aktualny szkic dania (bez wartości odżywczych)", "")))
        val sys = com.bioos.domain.kitchen.KitchenPrompts.system(emptyList())
        assertTrue(sys.contains("skaluj_porcje") && sys.contains("ustaw_krok") && sys.contains("PROPOZYCJE") && sys.contains(com.bioos.domain.micro.PlanningPriorities.HEADER))
        assertTrue(com.bioos.domain.kitchen.ToolSpecs.ALL.map { it.name }.containsAll(listOf("skaluj_porcje", "ustaw_krok", "dodaj_krok", "usun_krok")))
        assertFalse(com.bioos.domain.kitchen.KitchenPrompts.user(plan, listOf("1. Jajko — 100 g"), "x").contains("Kroki przepisu"))   // zwykły szkic bez kroków
    }
}
