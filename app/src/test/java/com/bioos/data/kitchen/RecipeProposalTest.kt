package com.bioos.data.kitchen

import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.DishSpec
import com.bioos.data.dishes.DishStore
import com.bioos.data.dishes.ExecutorIngredientMatcher
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.dishes.SaveDishResult
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.kitchen.DaySums
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ProposalFit
import com.bioos.domain.kitchen.RecipeIntent
import com.bioos.domain.kitchen.RecipeProposalPrompts
import com.bioos.domain.kitchen.RecipeProposalText
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tryb „zaproponuj przepis” w czacie Kuchni: przełączenie trybu, wynik strukturalny, miary → gramy, wartości liczone przez kod, brak liczb odżywczych od AI, wykluczenia, dopasowanie do celu. */
class RecipeProposalTest {
    // ---------- świat testu: produkty z danymi (liczby umowne), prawdziwe DefaultProposalTools z atrapami zapisu ----------
    private val oats = Kit.product(201, "Płatki owsiane", n = Nutrients100(370.0, 13.0, 7.0, 60.0), aliases = listOf("płatki owsiane", "płatki"))
    private val milk = Kit.product(202, "Mleko 2%", n = Nutrients100(50.0, 3.4, 2.0, 4.8), aliases = listOf("mleko")).copy(densityGPerMl = 1.03)
    private val honey = Kit.product(203, "Miód", n = Nutrients100(320.0, 0.3, 0.0, 80.0), aliases = listOf("miód")).copy(tbspG = 21.0)
    private val banana = Kit.product(204, "Banan", n = Nutrients100(90.0, 1.0, 0.3, 20.0), piece = 120.0, aliases = listOf("banan", "banany"))
    private val salt = Kit.product(205, "Sól", n = Nutrients100(0.0, 0.0, 0.0, 0.0), aliases = listOf("sól"))
    private val water = Kit.product(206, "Woda", n = Nutrients100(0.0, 0.0, 0.0, 0.0), aliases = listOf("woda")).copy(densityGPerMl = 1.0)
    private val all = listOf(oats, milk, honey, banana, salt, water)

    private class Products(rows: List<ProductData>) : ProductStore {
        val map = rows.associateBy { it.id }.toMutableMap()
        override fun observeAll(): Flow<List<ProductData>> = MutableStateFlow(map.values.toList())
        override suspend fun byBarcode(code: String) = map.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = map[id]
        override suspend fun insert(product: ProductData, nowMs: Long) = 0L
        override suspend fun update(product: ProductData, nowMs: Long) {}
        override suspend fun delete(id: Long) {}
    }
    private class Dishes : DishStore {
        override suspend fun getDish(id: Long): SavedDishEntity? = null
        override suspend fun insertDish(dish: SavedDishEntity) = 1L
        override suspend fun updateDish(dish: SavedDishEntity) {}
        override suspend fun insertLog(log: NutritionLogEntity) = 1L
        override suspend fun getLog(id: Long): NutritionLogEntity? = null
        override suspend fun deleteLog(id: Long) {}
    }

    private class World(val all: List<ProductData>, var exclusions: List<FoodExclusion> = emptyList(), targets: Pair<Int, Int>? = 2400 to 150) {
        val store = FakeKitchenStore(); val llm = FakeLlm()
        val catalog = Kit.FakeCatalog(all.toMutableList()); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary()
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var targetsNow = targets
        val saved = mutableListOf<DishSpec>()
        private var clock = 1_000L
        private val okCalc = com.bioos.domain.dishes.DishCalc.compute(com.bioos.domain.dishes.DishDraft("x", listOf(com.bioos.domain.dishes.Ingredient(201, "Płatki", 100.0, all.first().nutrients, true, emptyMap(), "OWN")), null, portions = null)) as com.bioos.domain.dishes.DishCalculation.Ok
        fun repo() = KitchenRepository(store) { clock++ }
        val tools = DefaultProposalTools(
            RecipeImportService(null, ExecutorIngredientMatcher({ val e = Kit.Env(Kit.FakeCatalog(all.toMutableList()), exclusions = exclusions); e.executor to e.drafts }, { all })),
            DishService(Dishes(), Products(all)) { 1L }, diary, { targetsNow }
        )
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }, drafts, catalog)
            }, { exclusions }, tools)
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long, brain: KitchenBrain = brain()) = KitchenChatController(
            id, brain, repo(), { exclusions }, { com.bioos.data.products.LookupResult.Failed("atrapa") }, scope,
            recipeSaver = { spec -> saved += spec; SaveDishResult.Saved(1L, okCalc) }
        )
    }

    @Test fun creativeRequestIncludesCurrentDraftEvenAfterRestart() = runBlocking {
        val w = World(all)
        val id = w.conversation()
        w.brain().dictate(id, "125 g banana")
        val draft = w.repo().draft(id)
        assertEquals(204L, draft.ingredients.single().productId)
        w.store.saveDraft(id, draft.copy(ingredients = listOf(draft.ingredients.single().copy(grams = 172.0))), 5L)
        w.llm.reply(oatmeal)
        val result = w.brain().send(id, "zaproponuj szybki obiad")
        assertNotNull(result.proposal)
        val prompt = w.llm.calls.single().second
        assertTrue(prompt, prompt.contains("Banan") && prompt.contains("172 g"))
        assertEquals(172.0, w.repo().draft(id).ingredients.single().grams, 0.0)
    }

    private val oatmeal = """{"name":"Owsianka bananowa","servings":2,"time_min":15,
        "ingredients":[{"name":"płatki owsiane","amount":80,"unit":"g"},{"name":"mleko","amount":250,"unit":"ml"},{"name":"miód","amount":2,"unit":"łyżka"},
                       {"name":"banan","amount":1,"unit":"szt"},{"name":"sól","amount":null,"unit":null}],
        "steps":["Zagotuj mleko w rondelku na średnim ogniu (ok. 3 minuty).","Wsyp płatki i gotuj 5 minut, mieszając, aż zgęstnieją.","Dodaj miód i pokrojonego banana, wymieszaj i podawaj od razu."],
        "tips":["Dla kremowej konsystencji gotuj na małym ogniu.","Banan może być zamrożony."]}"""

    // ---------- rozpoznanie intencji ----------
    @Test fun `prosba o przepis jest rozpoznana, lista skladnikow i polecenia nie`() {
        for (t in listOf("Daj przepis na owsiankę bardzo dobra", "Podaj przepis na naleśniki", "zaproponuj coś na kolację", "co zrobić z kurczakiem", "jak zrobić omlet", "pomysł na obiad", "Chcę przepis na szybkie śniadanie", "przepis na pizzę"))
            assertTrue(t, RecipeIntent.detect(t))
        for (t in listOf("dodaję 200 g serka wiejskiego Piątnica, 2 jajka", "100 g ryżu i 2 jajka, daj przepis", "dodaj banana", "podmień jajka na tofu", "zapisz danie", "ile mam kalorii dziś"))
            assertFalse(t, RecipeIntent.detect(t))
    }

    @Test fun `intencja - przymiotniki miedzy czasownikiem a posilkiem, a prosba o propozycje na poczatku wygrywa z iloscia skladnikow`() {
        for (t in listOf(
            "zaproponuj szybki obiad z kurczakiem", "wymyśl lekką kolację", "Zaproponuj mi jakieś proste śniadanie",
            "zaproponuj obiad z 200 g kurczaka i 100 g ryżu", "Wymyśl szybką kolację z 2 jajek i 50 g szpinaku", "Przepis na omlet z 3 jajek i 50 g sera"
        )) assertTrue(t, RecipeIntent.detect(t))
        for (t in listOf(
            "100 g ryżu i 2 jajka, daj przepis", "200 g kurczaka i 100 g ryżu, zaproponuj obiad",
            "zaproponuj zamiennik dla 100 g masła i 50 g cukru", "dodaj 200 g ryżu i 2 jajka, zaproponuj obiad"
        )) assertFalse(t, RecipeIntent.detect(t))
    }

    // ---------- tura: tryb propozycji ----------
    @Test fun `prosba o przepis przelacza na prompt tworczy, wynik strukturalny, miary na gramy, wartosci z kodu`() = runBlocking {
        val w = World(all); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(oatmeal)
        val r = brain.send(id, "Daj przepis na owsiankę bardzo dobra")
        assertNull(r.error); assertEquals("jedno zapytanie — prompt twórczy, nie tryb szkicu", 1, w.llm.calls.size)
        assertTrue(w.llm.calls[0].first.startsWith(RecipeProposalPrompts.MARKER)); assertFalse(w.llm.calls[0].first.contains("NARZĘDZIA (nazwa"))
        val view = r.proposal!!
        assertEquals("Owsianka bananowa", view.proposal.name); assertEquals(2, view.proposal.servings); assertEquals(15, view.proposal.minutes)
        assertEquals(5, view.proposal.ingredients.size); assertEquals(3, view.proposal.steps.size); assertEquals(2, view.proposal.tips.size)
        val g = view.lines.map { it.grams!! }
        assertEquals(80.0, g[0], 0.0); assertEquals(250 * 1.03, g[1], 1e-9); assertEquals(2 * 21.0, g[2], 1e-9); assertEquals(120.0, g[3], 0.0)
        assertEquals(com.bioos.domain.dishes.RecipeQtyParams.TO_TASTE_G, g[4], 0.0)
        assertTrue(view.lines.all { it.ready })
        // wartości na porcję liczy DishCalc: (296 + 128,75 + 134,4 + 108 + 0) / 2 porcje
        assertEquals((80 * 3.7 + 257.5 * 0.5 + 42 * 3.2 + 120 * 0.9) / 2, view.totals!!.servingKcal, 1e-6)
        assertFalse(view.totals!!.partial)
        assertTrue("sól do smaku = przybliżenie z „!”", view.text().contains("!"))
        // czytelny przepis: oznaczenie AI, nagłówki, listy, wartości z kodu
        val t = r.assistantText
        assertTrue(t, t.startsWith(RecipeProposalText.BADGE)); assertTrue(t.contains("Składniki")); assertTrue(t.contains("• 80 g płatki owsiane")); assertTrue(t.contains("2 łyżki miód (≈ 42 g)"))
        assertTrue(t.contains("Kroki")); assertTrue(t.contains("1. Zagotuj mleko")); assertTrue(t.contains("Wskazówki")); assertTrue(t.contains("liczy aplikacja z bazy produktów (nie AI)"))
        assertEquals(listOf("USER", "ASSISTANT"), w.repo().messages(id).map { it.role.name })
        assertTrue("nic nie trafia do dziennika ani do szkicu bez kliknięcia", w.writer.meals.isEmpty() && w.writer.dishes.isEmpty() && w.repo().draft(id).ingredients.isEmpty())
    }

    @Test fun `model sam zglasza intencje przepis - przelaczenie po drugim zapytaniu`() = runBlocking {
        val w = World(all); val brain = w.brain(); val id = w.conversation()
        w.llm.reply("""{"reply":"","actions":[],"ignored":[],"intent":"przepis"}""").reply(oatmeal)
        val r = brain.send(id, "mam ochotę na coś słodkiego i sycącego rano")
        assertEquals(2, w.llm.calls.size); assertTrue(w.llm.calls[1].first.startsWith(RecipeProposalPrompts.MARKER)); assertNotNull(r.proposal)
    }

    @Test fun `lista skladnikow zostaje w trybie budowania szkicu`() = runBlocking {
        val w = World(all); val brain = w.brain(); val id = w.conversation()
        w.llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"płatki owsiane","gramy":80}}],"ignored":[]}""").reply("Dodano płatki.")
        val r = brain.send(id, "dodaję 80 g płatków owsianych i 250 ml mleka")
        assertNull(r.proposal); assertFalse(w.llm.calls.first().first.startsWith(RecipeProposalPrompts.MARKER)); assertTrue(w.llm.calls.first().first.contains("NARZĘDZIA"))
        // niezmiennik listy (decyzja 103): model pominął mleko, więc dodaje je kod — nic z wypowiedzi nie znika
        assertEquals(listOf(201L, 202L), w.repo().draft(id).ingredients.map { it.productId })
    }

    @Test fun `brak liczb odzywczych w tekscie - kalorie i bialko od modelu sa usuwane, ilosci czasy i temperatury zostaja`() = runBlocking {
        val w = World(all); val brain = w.brain(); val id = w.conversation()
        w.llm.reply(oatmeal.replace("podawaj od razu.", "podawaj od razu. Całość to ok. 350 kcal i 12 g białka.").replace("Banan może być zamrożony.", "Porcja ma 30 g białka, a piekarnik 180°C przez 15 minut."))
        val r = brain.send(id, "Daj przepis na owsiankę")
        val t = r.assistantText
        assertFalse(t, t.contains("350 kcal")); assertFalse(t, t.contains("12 g białka")); assertFalse(t, t.contains("30 g białka"))
        assertTrue(t.contains("(wartości odżywcze podaje szkic")); assertTrue(r.numbersRemoved >= 2)
        assertTrue(t.contains("80 g płatki")); assertTrue(t, t.contains("gotuj 5 minut")); assertTrue(t.contains("Czas: ok. 15 min"))
        assertTrue("wartości z kodu zostają (to nie liczby od AI)", t.contains("kcal • B "))
    }

    @Test fun `wykluczenia z Profilu - propozycja z wykluczonym skladnikiem jest ponawiana, a po trzech probach odrzucana`() = runBlocking {
        val w = World(all, exclusions = listOf(FoodExclusion("nie jem", "mleko"))); val brain = w.brain(); val id = w.conversation()
        val noMilk = oatmeal.replace("""{"name":"mleko","amount":250,"unit":"ml"}""", """{"name":"woda","amount":250,"unit":"ml"}""")
        w.llm.reply(oatmeal).reply(noMilk)
        val ok = brain.send(id, "Daj przepis na owsiankę")
        assertEquals(2, w.llm.calls.size); assertTrue("ponowienie niesie zakaz", w.llm.calls[1].second.contains("wykluczeń") && w.llm.calls[1].second.contains("mleko"))
        assertTrue(ok.proposal!!.proposal.ingredients.none { it.name.contains("mleko") }); assertTrue(w.llm.calls[0].first.contains("WYKLUCZENIA użytkownika"))
        // cały czas wykluczony składnik → brak propozycji, jasny komunikat
        val w2 = World(all, exclusions = listOf(FoodExclusion("nie jem", "mleko"))); val b2 = w2.brain(); val id2 = w2.conversation()
        w2.llm.reply(oatmeal).reply(oatmeal).reply(oatmeal)
        val bad = b2.send(id2, "Daj przepis na owsiankę")
        assertNull(bad.proposal); assertTrue(bad.assistantText, bad.assistantText.contains("wykluczeń")); assertEquals(3, w2.llm.calls.size)
    }

    @Test fun `zly JSON - jedno ponowienie, potem komunikat bez propozycji`() = runBlocking {
        val w = World(all); val brain = w.brain(); val id = w.conversation()
        w.llm.reply("to nie jest json").reply(oatmeal)
        assertNotNull(brain.send(id, "Daj przepis na owsiankę").proposal); assertTrue(w.llm.calls[1].second.contains("nie była poprawnym obiektem JSON"))
        val w2 = World(all); w2.llm.reply("x").reply("y").reply("z")
        val r = w2.brain().send(w2.conversation(), "Daj przepis na owsiankę")
        assertNull(r.proposal); assertTrue(r.assistantText.contains("Nie udało się odczytać przepisu"))
    }

    // ---------- przyciski: dodaj do szkicu, zapisz jako przepis, dopasuj do celu ----------
    private suspend fun controllerWithProposal(w: World): Pair<KitchenChatController, Long> {
        val id = w.conversation(); val c = w.controller(id)
        w.llm.reply(oatmeal); c.send("Daj przepis na owsiankę bardzo dobra", askAi = true); c.join()
        assertNotNull(c.state.value.proposal)
        return c to id
    }

    @Test fun `dodaj do szkicu - nazwa, porcje, skladniki z produktami i kroki istniejacymi narzedziami`() = runBlocking {
        val w = World(all); val (c, id) = controllerWithProposal(w)
        assertTrue(c.addProposalToDraft())
        val d = w.repo().draft(id)
        assertEquals("Owsianka bananowa", d.name); assertEquals(2, d.portions); assertEquals(3, d.steps.size)
        assertEquals(listOf(201L, 202L, 203L, 204L, 205L), d.ingredients.map { it.productId })
        assertEquals(listOf(80.0, 257.5, 42.0, 120.0, 1.0), d.ingredients.map { it.grams })
        // drugi raz do niepustego szkicu — odmowa z komunikatem
        assertFalse(c.addProposalToDraft()); assertTrue(c.state.value.notices.any { it.text.contains("Szkic ma już składniki") })
    }

    @Test fun `zapisz jako przepis - tylko po kliknieciu, z krokami, porcjami i zrodlem CHAT, a nierozpoznany skladnik blokuje`() = runBlocking {
        val w = World(all); val (c, _) = controllerWithProposal(w)
        assertTrue("nic nie zapisano samo", w.saved.isEmpty())
        assertNull(c.saveProposalAsRecipe())
        val spec = w.saved.single()
        assertEquals("Owsianka bananowa", spec.name); assertEquals(2, spec.portions); assertEquals(3, spec.meta.steps.size); assertEquals(15, spec.meta.prepMinutes); assertEquals(DishOrigin.CHAT, spec.meta.origin)
        assertEquals(5, spec.ingredients.size); assertTrue(spec.meta.notes.contains("Banan może być zamrożony"))
        val w2 = World(all); val id2 = w2.conversation(); val c2 = w2.controller(id2)
        w2.llm.reply(oatmeal.replace("""{"name":"sól","amount":null,"unit":null}""", """{"name":"kardamon","amount":1,"unit":"szczypta"}""")); c2.send("Daj przepis na owsiankę", askAi = true); c2.join()
        val err = c2.saveProposalAsRecipe()
        assertNotNull(err); assertTrue(err!!, err.contains("kardamon")); assertTrue(w2.saved.isEmpty())
    }

    @Test fun `przyprawa do smaku bez dopasowania nie blokuje zapisu ani szkicu - trafia do notatek`() = runBlocking {
        // „pieprz kajeński” bez ilości i jednostki, a w bazie go nie ma
        val withPepper = oatmeal.replace("""{"name":"sól","amount":null,"unit":null}""", """{"name":"sól","amount":null,"unit":null},{"name":"pieprz kajeński","amount":null,"unit":null}""")
        val w = World(all); val id = w.conversation(); val c = w.controller(id)
        // askAi = true: jak przycisk „Zapytaj AI” — w buildzie gpt zwykłe „Wyślij” to wpisywanie produktów bez AI (bez propozycji przepisu)
        w.llm.reply(withPepper); c.send("Daj przepis na owsiankę", askAi = true); c.join()
        val view = c.state.value.proposal!!
        assertEquals(6, view.lines.size)
        assertTrue(view.isOptionalSeasoning(5)); assertFalse(view.isOptionalSeasoning(4))   // sól jest w bazie — zwykły składnik
        assertTrue(view.allReady); assertTrue(view.unresolved.isEmpty())
        assertEquals(listOf("pieprz kajeński"), view.skippedSeasonings)

        assertNull(c.saveProposalAsRecipe())
        val spec = w.saved.single()
        assertEquals(5, spec.ingredients.size)                               // bez przyprawy
        assertTrue(spec.meta.notes, spec.meta.notes.contains("Do smaku") && spec.meta.notes.contains("pieprz kajeński"))
        assertTrue(spec.meta.notes, spec.meta.notes.contains("Banan może być zamrożony"))   // wskazówki zostają

        assertTrue(c.addProposalToDraft())
        assertEquals(listOf(201L, 202L, 203L, 204L, 205L), w.repo().draft(id).ingredients.map { it.productId })   // przyprawa nie wchodzi jako nieznany składnik
        assertTrue(c.state.value.notices.any { it.text.contains("pieprz kajeński") })
    }

    @Test fun `B09 - glowny skladnik bez ilosci (filet z dorsza) blokuje zapis, a przyprawa bez ilosci (oregano, pieprz) nadal jest opcjonalna`() = runBlocking {
        val json = oatmeal.replace("""{"name":"sól","amount":null,"unit":null}""",
            """{"name":"sól","amount":null,"unit":null},{"name":"filet z dorsza","amount":null,"unit":null},{"name":"oregano","amount":null,"unit":null},{"name":"pieprz","amount":null,"unit":null}""")
        val w = World(all); val id = w.conversation(); val c = w.controller(id)
        w.llm.reply(json); c.send("Daj przepis na owsiankę", askAi = true); c.join()
        val view = c.state.value.proposal!!
        val names = view.proposal.ingredients.map { it.name }
        assertFalse(view.isOptionalSeasoning(names.indexOf("filet z dorsza")))
        assertTrue(view.isOptionalSeasoning(names.indexOf("oregano")))
        assertTrue(view.isOptionalSeasoning(names.indexOf("pieprz")))
        assertFalse(view.allReady)
        assertTrue(view.unresolved.joinToString { it.parsedName }, view.unresolved.any { "dorsz" in it.parsedName })
        val err = c.saveProposalAsRecipe()
        assertNotNull(err); assertTrue(err!!, "dorsz" in err); assertTrue(w.saved.isEmpty())

        // „do smaku” tylko dla przypraw; główny składnik bez ilości zostaje „podaj ilość”
        assertEquals("filet z dorsza", com.bioos.domain.kitchen.ProposalIngredient("filet z dorsza", null, null).line())
        assertEquals("oregano do smaku", com.bioos.domain.kitchen.ProposalIngredient("oregano", null, null).line())
        assertEquals("filet z dorsza (podaj ilość)", com.bioos.domain.kitchen.ProposalIngredient("filet z dorsza", null, null).display())
        val s = com.bioos.domain.kitchen.Seasonings
        assertTrue(s.isSeasoning("sól morska")); assertTrue(s.isSeasoning("świeża bazylia")); assertTrue(s.isSeasoning("liść laurowy"))
        assertTrue(s.isSeasoning("papryka słodka mielona")); assertTrue(s.isSeasoning("czosnek granulowany")); assertTrue(s.isSeasoning("gałka muszkatołowa"))
        assertFalse(s.isSeasoning("papryka czerwona")); assertFalse(s.isSeasoning("pierś z kurczaka")); assertFalse(s.isSeasoning("ryż")); assertFalse(s.isSeasoning("czosnek"))
    }

    @Test fun `dopasuj do mojego celu - porcja skalowana do kalorii, ktore zostaly, roznice liczy kod`() = runBlocking {
        val w = World(all, targets = 1000 to 100); w.diary.sums = DaySums(750, 20, 10, 100, 5, 2, 0)      // zostało 250 kcal, 80 g białka
        val (c, id) = controllerWithProposal(w)
        val perBefore = (80 * 3.7 + 257.5 * 0.5 + 42 * 3.2 + 120 * 0.9) / 2
        c.fitProposalToGoal()
        val fit = ProposalFit.compute(perBefore, (80 * 0.13 + 257.5 * 0.034 + 42 * 0.003 + 120 * 0.01) / 2, 250, 80)!!
        assertTrue(fit.changed); assertEquals(250.0 / perBefore, fit.factor, 1e-9)
        val d = w.repo().draft(id)
        assertEquals(listOf(80.0, 257.5, 42.0, 120.0, 1.0).map { ProposalFit.scaled(it, fit.factor) }, d.ingredients.map { it.grams })
        val msg = c.state.value.proposalFit!!
        assertTrue(msg, msg.contains("zmniejszona")); assertTrue(msg, msg.contains("zostało 250 kcal")); assertTrue(msg.contains("zostało 80 g"))
        // po dopasowaniu porcja mieści się w pozostałych kcal (z tolerancją zaokrągleń gramatur)
        val perAfter = c.state.value.evaluation!!.calculation!!.perPortion!!.macros.kcal
        assertTrue("po: $perAfter", perAfter in 235.0..265.0)
    }

    @Test fun `dopasowanie - porcja mieszczaca sie nie jest zmieniana, brak kalorii i brak profilu to komunikaty, bez zmian w szkicu`() = runBlocking {
        val w = World(all, targets = 3000 to 150); val (c, id) = controllerWithProposal(w)
        c.fitProposalToGoal()
        assertTrue(c.state.value.proposalFit!!.let { it.contains("mieści się") || it.contains("powiększona") })
        // nic nie zostało
        val w2 = World(all, targets = 800 to 100); w2.diary.sums = DaySums(900, 50, 20, 100, 5, 3, 0)
        val (c2, id2) = controllerWithProposal(w2); c2.fitProposalToGoal()
        assertTrue(c2.state.value.proposalFit!!.contains("nie zostało kalorii")); assertEquals(listOf(80.0, 257.5, 42.0, 120.0, 1.0), w2.repo().draft(id2).ingredients.map { it.grams })
        // brak profilu
        val w3 = World(all, targets = null); val (c3, _) = controllerWithProposal(w3); c3.fitProposalToGoal()
        assertTrue(c3.state.value.notices.any { it.text.contains("Brak profilu") }); assertNull(c3.state.value.proposalFit); assertNotNull(id)
    }

    @Test fun `ProposalFit - granice wspolczynnika, pasmo bez zmian, niskie bialko`() {
        assertEquals(0.5, ProposalFit.compute(800.0, 40.0, 100, 50)!!.factor, 0.0)               // dolna granica
        assertEquals(1.5, ProposalFit.compute(300.0, 20.0, 2000, 50)!!.factor, 0.0)              // górna granica
        assertFalse(ProposalFit.compute(500.0, 30.0, 510, 50)!!.changed)                          // w paśmie ±5%
        assertTrue(ProposalFit.compute(500.0, 10.0, 500, 100)!!.proteinLow)
        assertFalse(ProposalFit.compute(500.0, 60.0, 500, 100)!!.proteinLow)
        assertNull(ProposalFit.compute(0.0, 0.0, 500, 50))
        assertEquals(60.0, ProposalFit.scaled(79.9, 0.75), 0.0); assertEquals(195.0, ProposalFit.scaled(257.5, 0.75), 0.0)
    }

    @Test fun `wznowienie rozmowy - propozycja wraca z przyciskami`() = runBlocking {
        val w = World(all); val id = w.conversation(); val c = w.controller(id)
        w.llm.reply(oatmeal); c.send("Daj przepis na owsiankę", askAi = true); c.join()
        val again = w.controller(id, w.brain()); again.start(); kotlinx.coroutines.delay(50)
        assertEquals("Owsianka bananowa", again.state.value.proposal?.proposal?.name); assertTrue(again.state.value.proposal!!.allReady)
    }
}
