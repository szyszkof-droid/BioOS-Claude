package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.AiConfigException
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.PendingAction
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KitchenChatControllerTest {

    private class Fixture(products: MutableList<ProductData> = Kit.catalogProducts(), var exclusions: List<FoodExclusion> = emptyList()) {
        val store = FakeKitchenStore()
        val catalog = Kit.FakeCatalog(products)
        val writer = Kit.FakeWriter()
        val diary = Kit.FakeDiary()
        val llm = FakeLlm()
        var lookup: suspend (String) -> LookupResult = { LookupResult.Failed("atrapa: brak odpowiedzi") }
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)

        fun repo() = KitchenRepository(store) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }, drafts, catalog)
            }, { exclusions })
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long, brain: KitchenBrain = brain()) =
            KitchenChatController(id, brain, repo(), { exclusions }, { lookup(it) }, scope)
    }

    private fun act(tool: String, args: String = "{}") = """{"tool":"$tool","args":$args}"""
    private fun json(reply: String, actions: List<String> = emptyList(), ignored: List<String> = emptyList()) =
        """{"reply":"$reply","actions":[${actions.joinToString(",")}],"ignored":[${ignored.joinToString(",") { "\"$it\"" }}]}"""


    // ---------- tura i pokazanie wyniku ----------

    @Test fun `wiadomosc - czat, szkic z sumami z kodu, lista dodano i zignorowano`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"jajka","gramy":100}"""), act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}""")), listOf("Umyłeś łazienkę?")))
        c.send("100 g jajek, 100 g ryżu. Umyłeś łazienkę?"); c.join()
        val s = c.state.value
        assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT), s.messages.map { it.role })
        assertEquals(500.0, s.evaluation!!.calculation!!.totals.macros.kcal, 1e-9)
        assertEquals(listOf("Umyłeś łazienkę?"), s.lastIgnored); assertEquals(2, s.lastActions.size)
        assertFalse(s.busy); assertNull(s.error); assertTrue(s.canSaveMeal)
    }

    @Test fun `nieznany produkt - pytanie ze skrotami, szkic oznaczony, zapis zablokowany`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"twaróg Tajemniczy","gramy":100}"""))))
        c.send("100 g twarogu Tajemniczy", askAi = true); c.join()
        val s = c.state.value
        assertTrue("nieznany z gramaturą trafia na kartę brakujących, bez osobnego pytania", s.questions.isEmpty())
        assertEquals(listOf("twaróg Tajemniczy"), s.missing.map { it.name })
        assertEquals(listOf("twaróg Tajemniczy"), s.evaluation!!.unknownNames)
        assertFalse(s.canSaveMeal); assertFalse(s.canSaveDish)
    }

    @Test fun `wieloznaczne trafienie - wybor przyciskiem dodaje dokladnie ten produkt`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json("Pytam.", listOf(act("dodaj_skladnik", """{"produkt":"mleko","gramy":200}"""))))
        c.send("200 g mleka"); c.join()
        val q = c.state.value.questions.single() as Question.Choose
        assertEquals(setOf(8L, 9L), q.candidates.map { it.id }.toSet())
        c.choose(q, q.candidates.first { it.id == 9L })
        assertEquals(listOf(9L to 200.0), c.state.value.draft.ingredients.map { it.productId to it.grams })
        assertTrue(c.state.value.questions.isEmpty())
    }

    // ---------- B10: polecenia w trybie wpisywania produktów (bez AI) ----------

    @Test fun `B10 - prosba o przepis doczepiona do listy i skalowanie porcji nie tworza skladnikow`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        c.dictate("100 g ryżu i 2 jajka, daj przepis"); c.join()
        val names = c.state.value.draft.ingredients.map { it.name.lowercase() }
        assertTrue(names.toString(), names.none { "przepis" in it })
        assertEquals(names.toString(), 2, c.state.value.draft.ingredients.size)                      // ryż 100 g i jajka
        assertTrue(c.state.value.draft.ingredients.all { it.grams > 0.0 })
        val reply = f.repo().messages(id).last { it.role == ChatRole.ASSISTANT }.text
        assertTrue(reply, "Zapytaj AI" in reply)                                                          // podpowiedź o trybie AI

        c.dictate("zwiększ porcje ×2"); c.join()                                                         // szkic bez liczby porcji: komunikat, bez składnika
        assertTrue(c.state.value.draft.ingredients.map { it.name.lowercase() }.none { "porcj" in it })
        assertEquals(2, c.state.value.draft.ingredients.size)
        assertTrue(f.repo().messages(id).last().text, "liczby porcji" in f.repo().messages(id).last().text)

        RepoDraftStore(f.repo(), id).let { s -> s.save(s.load().copy(portions = 2)) }                  // z liczbą porcji: przeliczenie gramatur ×2
        val before = f.repo().draft(id)!!.ingredients.map { it.grams }
        c.send("zwiększ porcje x2"); c.join()
        val after = f.repo().draft(id)!!
        assertEquals(4, after.portions)
        assertEquals(before.map { it * 2 }, after.ingredients.map { it.grams })
        assertEquals(2, after.ingredients.size)
    }

    // ---------- „do wyboru” z miarą: wybór kandydata przelicza miarę na gramy (błąd z telefonu: 0 g) ----------

    @Test fun `do wyboru z miara - wybor kandydata przelicza 2 plastry sera na 40 g i 3 zabki czosnku na 15 g`() = runBlocking {
        val gouda = Kit.product(301, "Ser żółty gouda", n = com.bioos.domain.products.Nutrients100(356.0, 25.0, 27.0, 2.0)).copy(source = "USDA", pieceWeightG = 300.0)
        val edam = Kit.product(302, "Ser żółty edam", n = com.bioos.domain.products.Nutrients100(357.0, 25.0, 28.0, 1.0)).copy(source = "USDA", pieceWeightG = 300.0)
        val garlicPl = Kit.product(303, "Czosnek polski", n = com.bioos.domain.products.Nutrients100(149.0, 6.4, 0.5, 33.0)).copy(source = "USDA", pieceWeightG = 50.0)
        val garlicEs = Kit.product(304, "Czosnek hiszpański", n = com.bioos.domain.products.Nutrients100(149.0, 6.4, 0.5, 33.0)).copy(source = "USDA", pieceWeightG = 50.0)
        val f = Fixture((Kit.catalogProducts() + listOf(gouda, edam, garlicPl, garlicEs)).toMutableList())
        f.catalog.sharedFn = { p ->
            val t = com.bioos.domain.products.PolishText.fold(p)
            when {
                "ser" in t -> com.bioos.domain.kitchen.SharedResolution.Choose(listOf(gouda, edam))
                "czosn" in t -> com.bioos.domain.kitchen.SharedResolution.Choose(listOf(garlicPl, garlicEs))
                else -> com.bioos.domain.kitchen.SharedResolution.Unknown
            }
        }
        val id = f.conversation(); val c = f.controller(id)
        c.dictate("2 plastry sera"); c.join()
        c.dictate("3 ząbki czosnku"); c.join()
        val parked = f.repo().draft(id)!!
        assertEquals(parked.ingredients.toString(), listOf(null, null), parked.ingredients.map { it.productId })   // obie pozycje „do wyboru”
        assertEquals(listOf(0.0, 0.0), parked.ingredients.map { it.grams })
        assertEquals(setOf("2 plastry", "3 ząbki"), parked.pendingQuantities.values.mapNotNull { it.measure }.toSet())  // miara zapamiętana
        // zapis w kolumnie opcji szkicu (Room bez zmian): przechodzi przez JSON, opcje bez zmian, stary zapis bez ilości = brak
        val stored = com.bioos.domain.kitchen.DraftOptionsJson.encode(parked.options, parked.pendingQuantities)
        assertEquals(parked.pendingQuantities, com.bioos.domain.kitchen.DraftOptionsJson.decodePending(stored))
        assertEquals(parked.options, com.bioos.domain.kitchen.DraftOptionsJson.decode(stored))
        assertTrue(com.bioos.domain.kitchen.DraftOptionsJson.decodePending(com.bioos.domain.kitchen.DraftOptionsJson.encode(parked.options)).isEmpty())

        val cheeseItem = c.state.value.pending.first { "ser" in com.bioos.domain.products.PolishText.fold(it.name) }
        c.resolvePending(cheeseItem.id, edam)
        val garlicItem = c.state.value.pending.first { "czosn" in com.bioos.domain.products.PolishText.fold(it.name) }
        c.resolvePending(garlicItem.id, garlicPl)
        val done = f.repo().draft(id)!!
        assertEquals(listOf(302L to 40.0, 303L to 15.0), done.ingredients.map { it.productId to it.grams })   // nie 0 g, nie 600 / 150 g
        assertTrue(done.pendingQuantities.isEmpty())
    }

    @Test fun `dyktowanie 3 zabki czosnku - Czosnek surowy z bazy, bez markowego duplikatu z polskiej bazy OFF`() = runBlocking {
        // błąd z telefonu 22.12.2026: rozstrzygacz zna „czosnek” na pewno (słownik → „Czosnek, surowy”), a dyktowanie dopisywało „Czosnek (Biedronka)” z bazy PL
        val garlicRaw = Kit.product(305, "Czosnek, surowy", n = com.bioos.domain.products.Nutrients100(149.0, 6.4, 0.5, 33.0)).copy(source = "USDA", pieceWeightG = 50.0)
        val garlicOff = ProductData(0, "Czosnek", "Biedronka", "5900000000017", emptyList(), com.bioos.domain.products.Nutrients100(149.0, 6.4, 0.5, 33.0), com.bioos.domain.products.ProductSource.OFF, false)
        val f = Fixture((Kit.catalogProducts() + garlicRaw).toMutableList())
        f.catalog.sharedFn = { p ->
            if ("czosn" in com.bioos.domain.products.PolishText.fold(p)) com.bioos.domain.kitchen.SharedResolution.Sure(garlicRaw)
            else com.bioos.domain.kitchen.SharedResolution.Unknown
        }
        f.catalog.communityResults["czosnku"] = listOf(garlicOff)
        val productsBefore = f.catalog.products.size
        val id = f.conversation(); val c = f.controller(id)
        c.dictate("3 ząbki czosnku"); c.join()
        val line = f.repo().draft(id)!!.ingredients.single()
        assertEquals(305L to 15.0, line.productId to line.grams)                                          // 3 × 5 g z „Czosnek, surowy”
        assertEquals(productsBefore, f.catalog.products.size)                                             // nic nie dopisano do bazy
        assertTrue(f.catalog.products.none { it.brand == "Biedronka" })

        // fraza, której rozstrzygacz NIE zna na pewno — wariant z bazy PL jak dotąd (zachowanie bez zmian)
        val cocoaOff = ProductData(0, "Kakao", "Wawel", "5900000000024", emptyList(), com.bioos.domain.products.Nutrients100(360.0, 20.0, 11.0, 12.0), com.bioos.domain.products.ProductSource.OFF, false)
        f.catalog.communityResults["kakao"] = listOf(cocoaOff)
        c.dictate("20 g kakao"); c.join()
        assertTrue(f.catalog.products.any { it.brand == "Wawel" })
    }

    @Test fun `waga sztuki - pole liczbowe, zla wartosc zostawia pytanie, dobra zapisuje wage i dodaje 2 sztuki`() = runBlocking {
        // produkt bez założenia kulinarnego (AssumedCulinaryMeasures): w trybie lokalnym (build gpt) też pada pytanie o wagę sztuki; jajka mają od Etapu 21 założenie 55 g
        val kiwi = Kit.product(12, "Kiwi", n = com.bioos.domain.products.Nutrients100(61.0, 1.1, 0.5, 14.7), aliases = listOf("kiwi"))
        val f = Fixture(Kit.catalogProducts().apply { add(kiwi) }); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json("Pytam.", listOf(act("dodaj_skladnik", """{"produkt":"kiwi","sztuki":2}"""))))
        c.send("2 kiwi"); c.join()
        val q = c.state.value.questions.single() as Question.PieceWeight
        c.answerPieceWeight(q, "abc")
        assertEquals(1, c.state.value.questions.size); assertTrue(c.state.value.notices.last().level == NoticeLevel.ERROR)
        assertTrue(c.state.value.draft.ingredients.isEmpty())
        c.answerPieceWeight(q, "55")
        assertEquals(110.0, c.state.value.draft.ingredients.single().grams, 1e-9)
        assertEquals(55.0, f.catalog.products.first { it.id == 12L }.pieceWeightG!!, 0.0)
        assertTrue(c.state.value.questions.isEmpty())
    }

    // ---------- informacje i diagnoza ----------

    @Test fun `NumberGuard - informacja ze liczby sa w szkicu, nic nie zostaje po cichu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż"}"""))))   // bez ilości = wynik niejednoznaczny, odpowiada model (faza 2)
        f.llm.reply("Ryż jest w szkicu. To około 450 kcal.")
        c.send("ryż", askAi = true); c.join()
        assertTrue(c.state.value.notices.any { "usunięto je z odpowiedzi" in it.text && "szkicu" in it.text })
        assertFalse(c.state.value.messages.last().text.contains("450"))
    }

    @Test fun `zly format odpowiedzi - jawny komunikat o regulach z kodu, nie cichy fallback`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply("nie json"); f.llm.reply("nadal nie")
        c.send("100 g ryżu", askAi = true); c.join()
        assertTrue(c.state.value.notices.any { it.level == NoticeLevel.WARN && "prostych reguł" in it.text })
        assertEquals(1, c.state.value.draft.ingredients.size)
    }

    @Test fun `surowa odpowiedz modelu - dostepna do diagnozy, przelacznik domyslnie wylaczony`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        val raw = json("OK")
        f.llm.reply(raw)
        c.send("cześć", askAi = true); c.join()
        assertFalse(c.state.value.showRaw); assertEquals(listOf(raw), c.state.value.rawResponses)
        c.setShowRaw(true); assertTrue(c.state.value.showRaw)
    }

    // ---------- błędy ----------

    @Test fun `brak klucza lub modelu - blad CONFIG z komunikatem`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.custom { _, _ -> Result.failure(AiConfigException("Brak klucza API dostawcy AI. Wpisz go w Ustawieniach.")) }
        c.send("100 g ryżu", askAi = true); c.join()
        val e = c.state.value.error!!
        assertEquals(ErrorKind.CONFIG, e.kind); assertTrue(e.message, "Ustawieniach" in e.message)
        assertFalse(c.state.value.busy)
    }

    @Test fun `brak sieci - blad NETWORK, ponow dziala i czysci blad`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.fail("timeout")
        c.send("dodaj coś ciepłego", askAi = true); c.join()
        assertEquals(ErrorKind.NETWORK, c.state.value.error!!.kind); assertTrue(c.state.value.canRetry)
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        c.retry(); c.join()
        assertNull(c.state.value.error); assertEquals(1, c.state.value.draft.ingredients.size)
        assertEquals(1, c.state.value.messages.count { it.role == ChatRole.USER })
    }

    @Test fun `anulowanie w trakcie - jawna informacja, wiadomosc zapisana, mozna ponowic`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        val started = CompletableDeferred<Unit>(); val never = CompletableDeferred<Result<String>>()
        f.llm.custom { _, _ -> started.complete(Unit); never.await() }
        c.send("100 g ryżu", askAi = true)
        withTimeout(2_000) { started.await() }
        assertTrue(c.state.value.busy)
        c.cancel(); c.join()
        val s = c.state.value
        assertFalse(s.busy); assertTrue(s.canRetry); assertTrue(s.notices.any { "Anulowano" in it.text })
        assertTrue(s.draft.ingredients.isEmpty() && f.writer.meals.isEmpty())
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        c.retry(); c.join()
        assertEquals(1, c.state.value.draft.ingredients.size)
    }

    @Test fun `wysylanie podczas trwajacej tury jest ignorowane`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        val started = CompletableDeferred<Unit>(); val gate = CompletableDeferred<Result<String>>()
        f.llm.custom { _, _ -> started.complete(Unit); gate.await() }
        c.send("pierwsza", askAi = true); withTimeout(2_000) { started.await() }
        c.send("druga", askAi = true)
        gate.complete(Result.success(json("OK"))); c.join()
        assertEquals(1, f.repo().messages(id).count { it.role == ChatRole.USER })
    }

    // ---------- zapis tylko z potwierdzenia, stan po zapisie, cofniecie ----------

    private fun riceRecipe(portions: Int) = KitchenDraft(
        name = "Danie", ingredients = listOf(IngredientRef(2, "Ryż", 300.0)), portions = portions
    )

    @Test fun wholeMealSurvivesReviewRoundTripAndSave() = runBlocking {
        val f = Fixture()
        val id = f.conversation()
        f.repo().saveDraft(id, riceRecipe(2))
        val c = f.controller(id)
        c.openReview()
        assertEquals("150", c.state.value.eatenGramsText)
        c.setEatenGrams("")
        c.closeReview()
        c.openReview()
        assertEquals("", c.state.value.eatenGramsText)
        assertTrue(f.writer.meals.isEmpty())
        c.setMealType(MealType.LUNCH)
        assertTrue(c.saveMealOneTap())
        assertEquals(300.0, f.writer.meals.single().eaten!!, 0.0)
    }

    @Test fun enteredGramsAndClearedAmountAreExplicitChoicesWithinOneDraft() = runBlocking {
        val f = Fixture()
        val id = f.conversation()
        f.repo().saveDraft(id, riceRecipe(3))
        val c = f.controller(id)
        c.openReview()
        assertEquals("100", c.state.value.eatenGramsText)
        for (entry in listOf("72,5", "0", "301", "")) {
            c.setEatenGrams(entry)
            c.closeReview()
            c.openReview()
            assertEquals(entry, c.state.value.eatenGramsText)
        }
        c.closeReview()
        c.newDraft()
        f.repo().saveDraft(id, riceRecipe(4))
        c.openReview()
        assertEquals("75", c.state.value.eatenGramsText)
        assertTrue(f.writer.meals.isEmpty())
    }

    private suspend fun Fixture.draftWith(c: KitchenChatController) {
        llm.reply(json("OK", listOf(act("dodaj_skladnik", """{"produkt":"jajka","gramy":100}"""), act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        c.send("100 g jajek i 100 g ryżu", askAi = true); c.join()
    }

    @Test fun `przycisk zapisu tylko zglasza prosbe, zapis dopiero po potwierdzeniu, potem stan zapisano i brak podwojnego zapisu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c)
        c.setMealType(MealType.BREAKFAST); c.setEatenGrams("150")
        c.requestSaveMeal()
        val ask = c.state.value.confirm!!
        assertTrue(ask.pending is PendingAction.SaveMeal && ask.text.contains("kcal"))
        assertTrue(f.writer.meals.isEmpty())
        assertFalse(c.state.value.canSaveMeal) // czeka na decyzję

        c.confirm()
        assertEquals(MealType.BREAKFAST, f.writer.meals.single().type); assertEquals(150.0, f.writer.meals.single().eaten!!, 0.0)
        val s = c.state.value
        assertNull(s.confirm); assertEquals(MealType.BREAKFAST, s.saved!!.info.mealType); assertTrue(s.saved!!.matchesDraft)
        assertFalse(s.canSaveMeal); assertTrue(s.canSaveDish); assertTrue(s.canUndo) // „Zapisz jako danie” nadal aktywne
        assertEquals(2, s.draft.ingredients.size) // szkic zostaje
    }

    @Test fun `anulowanie potwierdzenia nic nie zapisuje`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c)
        c.requestSaveMeal(); c.dismissConfirm()
        assertNull(c.state.value.confirm); assertTrue(f.writer.meals.isEmpty()); assertTrue(c.state.value.canSaveMeal)
    }

    @Test fun `prosba od modelu pojawia sie jako baner do potwierdzenia`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.llm.reply(json("Proszę o zapis.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""), act("zapisz_posilek", """{"typ":"obiad"}"""))))
        c.send("100 g ryżu na obiad, zapisz", askAi = true); c.join()
        assertTrue(c.state.value.confirm!!.pending is PendingAction.SaveMeal); assertTrue(f.writer.meals.isEmpty())
        c.confirm()
        assertEquals(1, f.writer.meals.size)
    }

    @Test fun `cofnij ostatni zapis - wpis usuniety, przycisk zapisu znow aktywny`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c); c.requestSaveMeal(); c.confirm()
        c.undoLastMeal()
        assertTrue(f.writer.meals.isEmpty()); assertEquals(1, f.writer.undone.size)
        val s = c.state.value
        assertNull(s.saved); assertTrue(s.canSaveMeal); assertFalse(s.canUndo)
        assertTrue(s.notices.last().level == NoticeLevel.OK)
    }

    @Test fun `nowy szkic czysci szkic i pytania, a zapis do cofniecia zostaje`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c); c.requestSaveMeal(); c.confirm()
        c.newDraft()
        val s = c.state.value
        assertTrue(s.draft.ingredients.isEmpty()); assertFalse(s.canSaveMeal); assertTrue(s.canUndo)
    }

    @Test fun `szkic z samymi krokami wymaga potwierdzenia i mozna go przywrocic`() = runBlocking {
        val f = Fixture()
        val id = f.conversation()
        val draft = com.bioos.domain.kitchen.KitchenDraft(steps = listOf("Wymieszać składniki"))
        f.repo().saveDraft(id, draft)
        val c = f.controller(id)
        c.requestNewDraft()
        assertEquals(0, c.state.value.confirmNewDraftItems)
        assertEquals(draft, f.repo().draft(id))
        c.confirmNewDraft()
        c.undoNewDraft()
        assertEquals(draft, f.repo().draft(id))
    }

    @Test fun `nieprawidlowa ilosc zjedzona i szkic niekompletny - jawne bledy zamiast zapisu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c)
        c.setEatenGrams("dużo"); c.requestSaveMeal()
        assertTrue(c.state.value.notices.last().level == NoticeLevel.ERROR); assertNull(c.state.value.confirm)
        c.setEatenGrams("900"); c.requestSaveMeal() // więcej niż całe danie (200 g)
        assertNull(c.state.value.confirm); assertTrue(c.state.value.notices.last().text.contains("większa"))
        assertTrue(f.writer.meals.isEmpty())
    }

    @Test fun `zapis dania przez przycisk - nazwa, potwierdzenie, danie zapisane`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c)
        c.requestSaveDish() // brak nazwy
        assertNull(c.state.value.confirm); assertTrue(c.state.value.notices.last().level == NoticeLevel.ERROR)
        c.setDishName("Jajka z ryżem"); c.requestSaveDish()
        assertTrue(c.state.value.confirm!!.pending is PendingAction.SaveDish)
        c.confirm()
        assertEquals(listOf("Jajka z ryżem"), f.writer.dishes)
    }

    @Test fun `usuniecie skladnika ze szkicu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.draftWith(c)
        c.removeIngredient(1)
        assertEquals(listOf(2L), c.state.value.draft.ingredients.map { it.productId })
    }

    // ---------- skaner ----------

    @Test fun `skan znanego produktu - pytanie o ilosc, po podaniu gramow produkt w szkicu`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        val off = f.catalog.products.first { it.id == 4L }.copy(confirmed = false)
        f.catalog.products[f.catalog.products.indexOfFirst { it.id == 4L }] = off
        f.lookup = { LookupResult.Fetched(off) }
        c.onScanned("4006381333931")
        val p = c.state.value.scanPrompt!!
        assertEquals(4L, p.product!!.id); assertTrue(p.note.contains("do potwierdzenia"))
        assertTrue(c.state.value.draft.ingredients.isEmpty()) // jeszcze bez ilości — nic w szkicu
        c.confirmScan("0"); assertNotNull(c.state.value.scanPrompt) // zła ilość: pytanie zostaje
        c.confirmScan("150")
        assertNull(c.state.value.scanPrompt)
        assertEquals(listOf(4L to 150.0), c.state.value.draft.ingredients.map { it.productId to it.grams })
        assertEquals(false, c.state.value.evaluation!!.lines.single().product!!.confirmed) // oznaczenie „do potwierdzenia”
    }

    @Test fun `skan nieznanego kodu - oznaczenie nieznany, propozycja etykiety, w szkicu jako nieznany po podaniu ilosci`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.lookup = { LookupResult.NotFound(it) }
        c.onScanned("5901234123457")
        val p = c.state.value.scanPrompt!!
        assertNull(p.product); assertTrue(p.note, "NIEZNANY" in p.note && "etykiety" in p.note)
        c.confirmScan("80")
        val ev = c.state.value.evaluation!!
        assertTrue(ev.partial && ev.unknownNames.single().contains("5901234123457")); assertFalse(c.state.value.canSaveMeal)
    }

    @Test fun `skan - blad wyszukiwania pokazany jawnie, bez okna ilosci`() = runBlocking {
        val f = Fixture(); val id = f.conversation(); val c = f.controller(id)
        f.lookup = { LookupResult.Failed("Brak połączenia z Open Food Facts.") }
        c.onScanned("4006381333931")
        assertNull(c.state.value.scanPrompt); assertTrue(c.state.value.notices.single().text.contains("Open Food Facts"))
        assertFalse(c.state.value.busy)
    }

    @Test fun `skan produktu z listy wykluczen - odrzucony w kodzie`() = runBlocking {
        val f = Fixture(exclusions = listOf(FoodExclusion("nie jem", "kakao"))); val id = f.conversation(); val c = f.controller(id)
        val cocoa = f.catalog.products.first { it.id == 6L }
        f.lookup = { LookupResult.Local(cocoa) }
        c.onScanned("4006381333931"); c.confirmScan("10")
        assertTrue(c.state.value.draft.ingredients.isEmpty())
        assertTrue(c.state.value.notices.last().text.contains("wykluczeń"))
    }

    // ---------- wznowienie ----------

    @Test fun `po restarcie nowy kontroler pokazuje wiadomosci, tytul i szkic`() = runBlocking {
        val f = Fixture(); val id = f.conversation()
        val c1 = f.controller(id); f.draftWith(c1)
        val c2 = f.controller(id) // nowy mózg i nowe obiekty na tym samym magazynie
        c2.refresh()
        val s = c2.state.value
        assertEquals(2, s.messages.size); assertEquals(2, s.draft.ingredients.size)
        assertEquals("brak automatycznej nazwy od pierwszej wypowiedzi", com.bioos.domain.kitchen.ConversationTitle.DEFAULT, s.title)
        assertTrue(s.evaluation!!.savable); assertNull(s.saved) // stan „zapisano” żyje w pamięci rozmowy (po restarcie nie cofamy)
    }

    // ---------- lista rozmow ----------

    private class FakePrefs(var ack: Boolean = false) : KitchenPrefs {
        override fun aiWarningAcknowledged() = ack
        override fun acknowledgeAiWarning() { ack = true }
    }

    @Test fun `lista rozmow - ostrzezenie przy pierwszym wejsciu tylko raz, tworzenie i usuwanie z transkryptami`() = runBlocking {
        val f = Fixture(); val prefs = FakePrefs()
        val list = KitchenListController(f.repo(), prefs)
        assertTrue(list.needsAiWarning()); list.acknowledgeAiWarning(); assertFalse(list.needsAiWarning())
        val a = list.create(); val b = list.create()
        f.repo().append(a, ChatRole.USER, "x"); f.repo().append(b, ChatRole.USER, "y")
        list.delete(a)
        assertTrue(f.repo().messages(a).isEmpty()); assertEquals(listOf("y"), f.repo().messages(b).map { it.text })
    }

    // ---------- „Zapisz jako przepis” ze szkicu ----------
    @Test fun `zapisz jako przepis - skladniki ze szkicu, kroki wymagane, zapis dopiero po kliknieciu`() = runBlocking {
        val f = Fixture(); val id = f.conversation()
        var saved: com.bioos.data.dishes.DishSpec? = null
        val c = KitchenChatController(id, f.brain(), f.repo(), { f.exclusions }, { f.lookup(it) }, f.scope, { spec -> saved = spec; com.bioos.data.dishes.SaveDishResult.Rejected(listOf("atrapa")) })
        f.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        f.llm.reply("Ryż w szkicu.")
        c.send("100 g ryżu"); c.join()
        assertNull(saved)                                                                   // samo układanie szkicu niczego nie zapisuje
        assertTrue(c.saveAsRecipe("Ryż", "", "", "")!!.contains("co najmniej jeden krok"))
        assertTrue(c.saveAsRecipe("Ryż", "Ugotuj.", "0", "")!!.contains("Czas"))
        assertTrue(c.saveAsRecipe("Ryż", "Ugotuj.", "", "99")!!.contains("Porcje"))
        assertNull(saved)
        assertEquals("atrapa", c.saveAsRecipe("Ryż", "Ugotuj ryż.\nPodaj.", "15", "2"))   // odrzucenie zapisu wraca jako komunikat
        val spec = saved!!
        assertEquals("Ryż", spec.name); assertEquals(1, spec.ingredients.size); assertEquals(2, spec.meta.steps.size)
        assertEquals(15, spec.meta.prepMinutes); assertEquals(2, spec.portions); assertEquals(com.bioos.domain.dishes.DishOrigin.CHAT, spec.meta.origin)
        assertFalse(KitchenChatController(id, f.brain(), f.repo(), { f.exclusions }, { f.lookup(it) }, f.scope).canSaveRecipe)
    }
}
