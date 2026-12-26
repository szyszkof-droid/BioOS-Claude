package com.bioos.data.kitchen

import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.KitchenSummary
import com.bioos.domain.kitchen.PendingAction
import com.bioos.domain.kitchen.ToolResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Atrapa modelu: kolejka odpowiedzi + zapis wszystkich wywołań (system, prompt). */
class FakeLlm : KitchenLlm {
    val queue = ArrayDeque<suspend (String, String) -> Result<String>>()
    val calls = mutableListOf<Pair<String, String>>()
    val chatCalls get() = calls.filter { !it.first.contains("STRESZCZENIE_ROZMOWY") && !it.first.contains("ODPOWIEDZ_KONCOWA") }
    val finalCalls get() = calls.filter { it.first.contains("ODPOWIEDZ_KONCOWA") }
    fun reply(json: String) = apply { queue.addLast { _, _ -> Result.success(json) } }
    fun fail(msg: String = "brak sieci") = apply { queue.addLast { _, _ -> Result.failure(IOException(msg)) } }
    fun custom(f: suspend (String, String) -> Result<String>) = apply { queue.addLast(f) }
    override suspend fun complete(system: String, prompt: String): Result<String> {
        calls += system to prompt
        val next = queue.removeFirstOrNull() ?: return Result.failure(IllegalStateException("atrapa: brak zaplanowanej odpowiedzi"))
        return next(system, prompt)
    }
}

class KitchenBrainTest {

    @Test fun dictationLeadingAmountCorrectionCanPrecedeNextIngredient() = runBlocking {
        val w = World()
        val id = w.newConversation()
        w.newBrain().dictate(id, "0,5 kg ryżu")
        w.newBrain().dictate(id, "poprawka: 0,25, 20 g masła")
        assertEquals(listOf(250.0, 20.0), w.draft(id).ingredients.map { it.grams })
        assertTrue(w.writer.meals.isEmpty())
    }

    @Test fun dictationInheritsSliceAcrossReopenAndRejectsStaleTarget() = runBlocking {
        val w = World(mutableListOf(Kit.product(31, "Chleb żytni", n = Kit.rice)))
        val id = w.newConversation()
        w.newBrain().dictate(id, "2 kromki chleba")
        w.newBrain().dictate(id, "poprawka: 3")
        assertEquals(listOf(105.0), w.draft(id).ingredients.map { it.grams })
        val draft = w.draft(id)
        w.store.saveDraft(id, draft.copy(ingredients = listOf(draft.ingredients.single().copy(grams = 88.0))), 25L)
        val turn = w.newBrain().dictate(id, "jednak 4")
        assertTrue(turn.ignored.isNotEmpty())
        assertEquals(listOf(88.0), w.draft(id).ingredients.map { it.grams })
        assertTrue(w.writer.meals.isEmpty())
    }

    @Test fun dictationNoUnitAsksThenAcceptsExplicitCorrection() = runBlocking {
        val w = World()
        val id = w.newConversation()
        w.newBrain().dictate(id, "ryż")
        val question = w.newBrain().dictate(id, "jednak 150")
        assertTrue(question.assistantText, question.ignored.any { "jednostk" in it })
        assertEquals(listOf(0.0), w.draft(id).ingredients.map { it.grams })
        w.newBrain().dictate(id, "jednak 150 g")
        assertEquals(listOf(150.0), w.draft(id).ingredients.map { it.grams })
    }

    @Test fun dictationInheritsOriginalKilogramsAcrossReopen() = runBlocking {
        val w = World()
        val id = w.newConversation()
        w.newBrain().dictate(id, "0,5 kg ryżu")
        val turn = w.newBrain().dictate(id, "jednak 0,25")
        assertTrue(turn.assistantText, turn.ignored.isEmpty())
        assertEquals(listOf(250.0), w.draft(id).ingredients.map { it.grams })
        w.newBrain().dictate(id, "poprawka 0,125")
        assertEquals(listOf(125.0), w.draft(id).ingredients.map { it.grams })
        assertTrue(w.writer.meals.isEmpty())
    }

    @Test fun dictationUsesMostRecentExplicitUnitAcrossReopen() = runBlocking {
        val w = World()
        val id = w.newConversation()
        w.newBrain().dictate(id, "20 g masła")
        w.newBrain().dictate(id, "jednak 15")
        assertEquals(listOf(15.0), w.draft(id).ingredients.map { it.grams })
        w.newBrain().dictate(id, "jednak 3 deko")
        w.newBrain().dictate(id, "jednak 4")
        assertEquals(listOf(40.0), w.draft(id).ingredients.map { it.grams })
        assertTrue(w.llm.calls.isEmpty())
    }

    @Test fun dictationWithoutPreviousTargetAsksAndDoesNotMutate() = runBlocking {
        val w = World()
        val id = w.newConversation()
        val correction = w.newBrain().dictate(id, "jednak 120")
        assertTrue(correction.assistantText, correction.ignored.isNotEmpty())
        assertTrue(w.draft(id).ingredients.isEmpty())
        assertTrue(w.writer.meals.isEmpty())
    }

    @Test fun dictationCorrectsPreviousTurnAcrossReopenWithoutLoggingMeal() = runBlocking {
        val w = World()
        val id = w.newConversation()
        w.newBrain().dictate(id, "50 gram masła")
        val corrected = w.newBrain().dictate(id, "a nie jednak 100 gram")
        assertTrue(corrected.assistantText, corrected.ignored.isEmpty())
        assertEquals(listOf(100.0), w.draft(id).ingredients.map { it.grams })
        assertTrue(w.writer.meals.isEmpty())
        assertTrue(w.llm.calls.isEmpty())
    }

    private fun act(tool: String, args: String = "{}") = """{"tool":"$tool","args":$args}"""
    private fun json(reply: String, actions: List<String> = emptyList(), ignored: List<String> = emptyList()) =
        """{"reply":"$reply","actions":[${actions.joinToString(",")}],"ignored":[${ignored.joinToString(",") { "\"$it\"" }}]}"""

    /** Wspólny „świat” testu: baza rozmów, katalog produktów i atrapy zapisu — trwają między „restartami” mózgu. */
    private class World(products: MutableList<com.bioos.domain.products.ProductData> = Kit.catalogProducts(), var exclusions: List<FoodExclusion> = emptyList()) {
        val store = FakeKitchenStore()
        val catalog = Kit.FakeCatalog(products)
        val writer = Kit.FakeWriter()
        val diary = Kit.FakeDiary()
        val llm = FakeLlm()
        private var clock = 1_000L

        /** Nowy mózg i nowe repozytorium na tym samym magazynie = „po restarcie aplikacji”. */
        fun newBrain(l: KitchenLlm = llm): KitchenBrain {
            val repo = KitchenRepository(store) { clock++ }
            return KitchenBrain(l, repo, { id ->
                val drafts = RepoDraftStore(repo, id)
                KitchenSession(id, com.bioos.domain.kitchen.DefaultKitchenToolExecutor(catalog, drafts, writer, diary) { exclusions }, drafts, catalog)
            }, { exclusions }, bgScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))   // streszczenie w tle: w testach bez wątku, deterministycznie
        }
        fun repo() = KitchenRepository(store) { clock++ }
        suspend fun newConversation(): Long = repo().newConversation()
        suspend fun draft(id: Long) = repo().draft(id)
    }

    private val userUtterance = "dodaję 200 g serka wiejskiego Piątnica, 10 g kakao Deco Moreno, 100 g masła, 2 jajka. Umyłeś już łazienkę?"

    private fun butterOnlyCatalog() = Kit.catalogProducts().filter { it.id != 11L }.toMutableList()

    // ---------- scenariusz z przykładu ----------

    @Test fun `dodaje skladniki z wypowiedzi, wtracenie o lazience jest zignorowane i nie trafia do szkicu, brak wagi sztuki - pyta`() = runBlocking {
        val w = World(butterOnlyCatalog())
        val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Dodaję składniki do szkicu.", listOf(
            act("dodaj_skladnik", """{"produkt":"serek wiejski Piątnica","gramy":200}"""),
            act("dodaj_skladnik", """{"produkt":"kakao Deco Moreno","gramy":10}"""),
            act("dodaj_skladnik", """{"produkt":"masło","gramy":100}"""),
            act("dodaj_skladnik", """{"produkt":"jajka","sztuki":2}""")
        ), listOf("Umyłeś już łazienkę?")))

        val r = brain.send(id, userUtterance)
        assertNull(r.error); assertFalse(r.usedFallback)
        val draft = w.draft(id)
        assertEquals(listOf(4L to 200.0, 6L to 10.0, 7L to 100.0), draft.ingredients.map { it.productId to it.grams }) // jajek jeszcze nie ma
        assertTrue(draft.ingredients.none { it.name.contains("łazienk", ignoreCase = true) })
        assertTrue(r.assistantText, "Pominięte (to nie jest składnik z ilością — rozmowa/komentarz): „Umyłeś już łazienkę?”" in r.assistantText)
        assertTrue(r.assistantText, "Dodano 3 składniki (3 z bazy)" in r.assistantText)
        assertTrue(r.assistantText, "Ile gramów waży jedna sztuka" in r.assistantText)
        assertTrue(w.writer.meals.isEmpty() && w.writer.dishes.isEmpty())
    }

    @Test fun `po podaniu wagi sztuki jajka trafiaja do szkicu jako 2 x 55 g, waga zapisana przy produkcie`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Pytam o wagę.", listOf(act("dodaj_skladnik", """{"produkt":"jajka","sztuki":2}"""))))
        assertTrue(brain.send(id, "2 jajka").actions.single().status == "NeedPieceWeight")
        w.llm.reply(json("Zapisuję wagę i dodaję.", listOf(
            act("ustaw_wage_sztuki", """{"produkt":"jajka","gramy":55}"""), act("dodaj_skladnik", """{"produkt":"jajka","sztuki":2}""")
        )))
        brain.send(id, "jedno jajko to 55 g")
        assertEquals(110.0, w.draft(id).ingredients.single().grams, 1e-9)
        assertEquals(55.0, w.catalog.products.first { it.id == 1L }.pieceWeightG!!, 0.0)
    }

    @Test fun `model dodaje cos bez ilosci albo smieciowa nazwe - jedna pozycja do uzupelnienia bez produktu i gramow (nic po cichu)`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("OK", listOf(act("dodaj_skladnik", """{"produkt":"łazienka"}"""), act("dodaj_skladnik", """{"produkt":"łazienka","sztuki":1}"""))))
        val r = brain.send(id, "umyłeś już łazienkę?")
        // pozycja nieznana trafia do szkicu jako „do uzupełnienia” (0 g, bez produktu), bez duplikatu; użytkownik ją pominie albo usunie na liście przeglądu
        val ing = w.draft(id).ingredients
        assertEquals(1, ing.size); assertEquals(0.0, ing.single().grams, 0.0); assertEquals(null, ing.single().productId); assertEquals(2, r.actions.size)
    }

    // ---------- nieznany produkt ----------

    @Test fun `nieznany produkt - zapytanie o skan lub etykiete, szkic oznacza go jako nieznany i blokuje zapis`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"twaróg Tajemniczy","gramy":100}"""))))
        val r = brain.send(id, "100 g twarogu Tajemniczy")
        assertTrue(r.assistantText, "Nie znaleziono (1): twaróg Tajemniczy" in r.assistantText && "akcje na karcie poniżej" in r.assistantText)
        w.llm.reply(json("Zapis.", listOf(act("zapisz_posilek", """{"typ":"obiad"}"""))))
        val save = brain.send(id, "zapisz")
        assertTrue(save.assistantText, "nieznane produkty" in save.assistantText); assertNull(save.pending)
        assertTrue(w.writer.meals.isEmpty())
        assertTrue(w.llm.chatCalls.last().second.contains("[NIEZNANY PRODUKT]")) // szkic z oznaczeniem trafia do kontekstu
    }

    // ---------- co jeśli ----------

    @Test fun `co jesli majonez zamiast jajek - roznica z kodu w odpowiedzi, szkic bez zmian`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"jajka","gramy":100}"""), act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        brain.send(id, "100 g jajek i 100 g ryżu")
        val before = w.draft(id)
        w.llm.reply(json("Liczę różnicę.", listOf(act("podmien_skladnik", """{"skladnik":"jajka","nowy_produkt":"majonez","gramy":100}"""))))
        val r = brain.send(id, "co jeśli majonez zamiast jajek?")
        assertTrue(r.assistantText, "+560 kcal" in r.assistantText && "białko −11 g" in r.assistantText && "tłuszcz +65 g" in r.assistantText)
        assertEquals(before, w.draft(id))
    }

    // ---------- odpowiedź bez narzędzia / zapis wymaga potwierdzenia ----------

    @Test fun `odpowiedz bez narzedzia nie zmienia szkicu ani dziennika`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Cześć! Co dziś gotujemy?"))
        val r = brain.send(id, "cześć")
        assertTrue(w.draft(id).ingredients.isEmpty() && w.writer.meals.isEmpty() && w.writer.dishes.isEmpty())
        assertEquals("Cześć! Co dziś gotujemy?", r.assistantText)   // pytanie bez zmian: sama odpowiedź, bez bloku „Z aplikacji” i bez „Zignorowane: nic”
        assertTrue(w.llm.finalCalls.isEmpty())                       // bez narzędzi nie ma drugiej fazy
    }

    @Test fun `model prosi o zapis - dziennik bez zmian do czasu potwierdzenia z UI`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Dodaję i proszę o zapis.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""), act("zapisz_posilek", """{"typ":"obiad"}"""))))
        val r = brain.send(id, "100 g ryżu na obiad, zapisz")
        val pending = r.pending as PendingAction.SaveMeal
        assertTrue(w.writer.meals.isEmpty())
        val done = brain.session(id).executor.confirm(pending)
        assertTrue(done is ToolResult.Committed)
        assertEquals(MealType.LUNCH, w.writer.meals.single().type)
    }

    @Test fun `liczby odzywcze w tekscie modelu sa usuwane, ilosci skladnikow zostaja`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        // wynik niejednoznaczny (ryż bez ilości → „brak ilości”) = odpowiada MODEL (faza 2), a jego tekst przechodzi przez NumberGuard; jednoznaczne dodanie składa odpowiedź kod (CodeReply)
        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż"}"""))))
        w.llm.reply("Ryż jest w szkicu. To będzie około 450 kcal i 30 g białka.")   // końcowa odpowiedź (faza 2) też przechodzi przez NumberGuard
        val r = brain.send(id, "ryż")
        assertFalse(r.assistantText, "450" in r.assistantText || "30 g białka" in r.assistantText)
        assertTrue(r.assistantText, "Ryż jest w szkicu" in r.assistantText && "BEZ ILOŚCI" in r.assistantText)
    }

    @Test fun `nieznane narzedzie od modelu jest pominiete i zgloszone`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("OK", listOf(act("usun_dziennik"))))
        val r = brain.send(id, "usuń dziennik")
        assertTrue(r.assistantText, "Pominięto polecenie" in r.assistantText)
    }

    // ---------- wykluczenia ----------

    @Test fun `alergia z Profilu jest egzekwowana w kodzie, nawet gdy model doda produkt, i trafia do promptu`() = runBlocking {
        val w = World(exclusions = listOf(FoodExclusion("alergia", "orzechy"))); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"orzechy włoskie","gramy":30}"""))))
        val r = brain.send(id, "30 g orzechów")
        assertTrue(w.draft(id).ingredients.isEmpty()); assertTrue(r.assistantText, "wykluczeń" in r.assistantText)
        assertTrue(w.llm.chatCalls.first().first.contains("alergia: orzechy"))
    }

    // ---------- błędy: sieć, zły JSON, anulowanie ----------

    @Test fun `blad sieci - wiadomosc zapisana, brak odpowiedzi asystenta i zmian, ponowienie dziala`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.fail("timeout")
        val r = brain.send(id, "dodaj coś ciepłego")
        assertTrue(r.error!!, "Brak połączenia" in r.error!! && "ponowić" in r.error!!); assertTrue(r.errorDetails!!, "timeout" in r.errorDetails!!)
        assertEquals(listOf(ChatRole.USER), w.repo().messages(id).map { it.role })
        assertTrue(w.draft(id).ingredients.isEmpty())

        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        val again = brain.retryLast(id)
        assertNull(again.error)
        assertEquals(1, w.repo().messages(id).count { it.role == ChatRole.USER }) // ponowienie nie dubluje wiadomości
        assertEquals(100.0, w.draft(id).ingredients.single().grams, 0.0)
    }

    @Test fun `zly JSON - jedno ponowienie, potem poprawna odpowiedz`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply("Jasne! Dodaję ryż.")
        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        val r = brain.send(id, "100 g ryżu")
        assertFalse(r.usedFallback); assertEquals(2, w.llm.chatCalls.size)
        assertTrue(w.llm.chatCalls[1].second.contains("nie była poprawnym obiektem JSON"))
        assertEquals(1, w.draft(id).ingredients.size)
    }

    @Test fun `zly JSON dwa razy - reguly z kodu, skladniki z iloscia dodane, reszta zignorowana`() = runBlocking {
        val w = World(butterOnlyCatalog()); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply("nie json"); w.llm.reply("nadal nie json")
        val r = brain.send(id, "200 g serka wiejskiego Piątnica, 10 g kakao Deco Moreno, 100 g masła, 2 jajka, umyłeś już łazienkę?")
        assertTrue(r.usedFallback)
        val d = w.draft(id)
        assertEquals(listOf(4L to 200.0, 6L to 10.0, 7L to 100.0), d.ingredients.map { it.productId to it.grams })
        assertTrue(r.ignored.any { "łazienk" in it }); assertTrue(d.ingredients.none { "łazienk" in it.name })
        assertTrue(r.assistantText, "prostych reguł" in r.assistantText && "Ile gramów waży jedna sztuka" in r.assistantText)
    }

    @Test fun `zly JSON, potem blad sieci przy ponowieniu - brak zmian i jasny komunikat`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply("śmieci"); w.llm.fail()
        val r = brain.send(id, "100 g ryżu")
        assertNotNull(r.error); assertTrue(w.draft(id).ingredients.isEmpty())
    }

    @Test fun `anulowanie w trakcie odpowiedzi - wiadomosc zapisana, zero zmian, pozniejsze ponowienie dziala`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        val started = CompletableDeferred<Unit>(); val never = CompletableDeferred<Result<String>>()
        w.llm.custom { _, _ -> started.complete(Unit); never.await() }
        val job = async(start = CoroutineStart.UNDISPATCHED) { brain.send(id, "100 g ryżu") }
        withTimeout(2_000) { started.await() }
        job.cancel()
        runCatching { job.await() }
        assertTrue(job.isCancelled)
        assertEquals(listOf(ChatRole.USER), w.repo().messages(id).map { it.role }) // bez odpowiedzi asystenta
        assertTrue(w.draft(id).ingredients.isEmpty() && w.writer.meals.isEmpty())

        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        assertNull(brain.retryLast(id).error)
        assertEquals(1, w.draft(id).ingredients.size)
    }

    // ---------- pamięć rozmowy ----------

    @Test fun `wznowienie po restarcie - nowy mozg widzi historie i szkic, a prompt je zawiera`() = runBlocking {
        val w = World(); val id = w.newConversation()
        val brain1 = w.newBrain()
        w.llm.reply(json("Dodaję.", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}"""))))
        brain1.send(id, "100 g ryżu na obiad")

        val brain2 = w.newBrain() // „restart”: nowe obiekty, ten sam magazyn
        w.llm.reply(json("Dołożyłem jajka.", listOf(act("dodaj_skladnik", """{"produkt":"jajka","gramy":100}"""))))
        val r = brain2.send(id, "dorzuć 100 g jajek")
        assertNull(r.error)
        val prompt = w.llm.chatCalls.last().second
        assertTrue(prompt, "Użytkownik: 100 g ryżu na obiad" in prompt && "1. Ryż — 100 g" in prompt)
        assertEquals(2, w.draft(id).ingredients.size)
        assertEquals(4, w.repo().messages(id).size)
    }

    @Test fun `dluga rozmowa - streszczenie powstaje W TLE po odpowiedzi, tura na nie nie czeka, streszczenie trafia do kolejnych promptow`() = runBlocking {
        val w = World(); val id = w.newConversation()
        val repo = w.repo()
        repeat(20) { i -> repo.append(id, if (i % 2 == 0) ChatRole.USER else ChatRole.ASSISTANT, "wiadomość $i") }
        val brain = w.newBrain()
        w.llm.reply(json("Cześć."))                                // tura: PIERWSZE wywołanie (bez czekania na streszczenie)
        w.llm.reply("Użytkownik układa szkic obiadu.")            // streszczenie w tle, po odpowiedzi
        brain.send(id, "dalej")
        assertFalse("pierwsze wywołanie to tura, nie streszczenie", w.llm.calls.first().first.contains("STRESZCZENIE_ROZMOWY"))
        assertEquals(1, w.llm.calls.count { it.first.contains("STRESZCZENIE_ROZMOWY") })
        val saved = repo.summary(id)!!
        assertEquals("Użytkownik układa szkic obiadu.", saved.text); assertEquals(10L, saved.coversUpToMessageId)   // 22 wiadomości po turze; okno = ostatnie 12, starsze (id 1..10) streszczone
        w.llm.reply(json("Jasne."))
        brain.send(id, "i jeszcze")
        assertTrue(w.llm.chatCalls.last().second.contains("Streszczenie wcześniejszej części rozmowy: Użytkownik układa szkic obiadu."))
        assertEquals("poniżej progu paczki: bez drugiego streszczenia", 1, w.llm.calls.count { it.first.contains("STRESZCZENIE_ROZMOWY") })
    }

    @Test fun `streszczenie w tle - wiadomosci jeszcze nieobjete trafiaja do modelu wprost, nic nie ginie`() = runBlocking {
        val w = World(); val id = w.newConversation(); val repo = w.repo()
        repeat(14) { i -> repo.append(id, if (i % 2 == 0) ChatRole.USER else ChatRole.ASSISTANT, "treść numer $i") }   // 2 starsze poza oknem (po turze 4 < paczki 6): bez streszczenia
        w.llm.reply(json("OK."))
        w.newBrain().send(id, "dalej")
        assertEquals(0, w.llm.calls.count { it.first.contains("STRESZCZENIE_ROZMOWY") })
        val prompt = w.llm.chatCalls.last().second
        assertTrue("najstarsza wiadomość jest w prompcie wprost", prompt.contains("treść numer 0") && prompt.contains("treść numer 13"))
    }

    @Test fun `blad streszczenia w tle nie psuje tury ani odpowiedzi`() = runBlocking {
        val w = World(); val id = w.newConversation(); val repo = w.repo()
        repeat(20) { repo.append(id, ChatRole.USER, "m$it") }
        w.llm.reply(json("OK")); w.llm.fail()          // tura OK, streszczenie w tle kończy się błędem
        assertNull(w.newBrain().send(id, "dalej").error)
        assertNull(repo.summary(id))
    }

    @Test fun `wspolbieznosc streszczenia - jedno naraz, tura nie czeka, zapis monotoniczny, szkic nietkniety`() = runBlocking {
        val w = World(); val id = w.newConversation(); val repo = w.repo()
        repeat(20) { repo.append(id, ChatRole.USER, "m$it") }
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var summaryCalls = 0
        val llm = KitchenLlm { system, _ ->
            if (system.contains("STRESZCZENIE_ROZMOWY")) { summaryCalls++; gate.await(); Result.success("Streszczenie A.") } else Result.success(json("OK."))
        }
        val bg = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job() + kotlinx.coroutines.Dispatchers.Default)
        val repo2 = w.repo()
        val brain = KitchenBrain(llm, repo2, { cid -> val d = RepoDraftStore(repo2, cid); KitchenSession(cid, com.bioos.domain.kitchen.DefaultKitchenToolExecutor(w.catalog, d, w.writer, w.diary) { emptyList() }, d, w.catalog) }, { emptyList() }, bgScope = bg)
        val before = repo.draft(id)
        val r1 = kotlinx.coroutines.withTimeout(5_000) { brain.send(id, "pierwsza") }    // odpowiedź wraca, mimo że streszczenie wisi na bramce
        assertNull(r1.error)
        repeat(5) { brain.summarizeLater(id) }                                            // kolejne próby (np. prefetch z mowy) nie startują drugiego streszczenia
        val r2 = kotlinx.coroutines.withTimeout(5_000) { brain.send(id, "druga") }
        assertNull(r2.error)
        kotlinx.coroutines.delay(100)
        assertEquals("tylko jedno streszczenie naraz", 1, summaryCalls)
        gate.complete(Unit)
        kotlinx.coroutines.withTimeout(5_000) { while (repo.summary(id) == null) kotlinx.coroutines.delay(20) }
        val s = repo.summary(id)!!
        assertEquals("Streszczenie A.", s.text)
        repo.saveSummary(id, KitchenSummary("nowsze", s.coversUpToMessageId + 5))
        brain.summarizeLater(id); kotlinx.coroutines.delay(200)
        assertTrue("zapis nie cofa pokrycia", repo.summary(id)!!.coversUpToMessageId >= s.coversUpToMessageId + 5)
        assertEquals("szkic nietknięty przez streszczenie", before, repo.draft(id))
        bg.coroutineContext[kotlinx.coroutines.Job]?.cancel(); Unit
    }

    @Test fun `pusta wiadomosc i nieistniejaca rozmowa`() = runBlocking {
        val w = World(); val brain = w.newBrain()
        assertNotNull(brain.send(w.newConversation(), "   ").error)
        assertNotNull(brain.send(999, "cześć").error)
        assertTrue(w.llm.calls.isEmpty())
        assertNotNull(brain.retryLast(w.newConversation()).error)
    }

    @Test fun `szczegoly akcji sa zapisane przy odpowiedzi asystenta do pokazania po wznowieniu`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply(json("OK", listOf(act("dodaj_skladnik", """{"produkt":"ryż","gramy":100}""")), listOf("pytanie domownika")))
        brain.send(id, "100 g ryżu")
        val details = w.repo().messages(id).last { it.role == ChatRole.ASSISTANT }.detailsJson!!
        assertTrue(details, "pytanie domownika" in details && "Dodano do szkicu" in details && "\"fallback\":false" in details)
    }

    @Test fun `wynik tury niesie strukturalne wyniki akcji, surowa odpowiedz i liczbe usunietych fragmentow`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        val raw = json("To około 450 kcal.", listOf(act("dodaj_skladnik", """{"produkt":"mleko","gramy":200}""")))
        w.llm.reply(raw); w.llm.reply("Mleko czeka na wybór. To około 450 kcal.")
        val r = brain.send(id, "200 g mleka")
        assertEquals(2, r.rawResponses.size); assertEquals(raw, r.rawResponses.first()); assertEquals(1, r.numbersRemoved)
        val line = r.actions.single()
        assertTrue(line.result is ToolResult.Ambiguous); assertTrue(line.call is com.bioos.domain.kitchen.ToolCall.AddIngredient)
        assertNull(r.errorKind)
    }

    @Test fun `zly format - surowe odpowiedzi z obu prob i flaga reguly z kodu`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.reply("śmieci 1"); w.llm.reply("śmieci 2")
        val r = brain.send(id, "100 g ryżu")
        assertTrue(r.usedFallback); assertEquals(listOf("śmieci 1", "śmieci 2"), r.rawResponses)
    }

    @Test fun `brak klucza lub modelu to blad CONFIG, a siec to blad NETWORK`() = runBlocking {
        val w = World(); val brain = w.newBrain(); val id = w.newConversation()
        w.llm.custom { _, _ -> Result.failure(com.bioos.domain.kitchen.AiConfigException("Brak klucza API dostawcy AI. Wpisz go w Ustawieniach.")) }
        val cfg = brain.send(id, "dodaj coś ciepłego")
        assertEquals(ErrorKind.CONFIG, cfg.errorKind); assertTrue(cfg.error!!, "Ustawieniach" in cfg.error!!)
        w.llm.fail("timeout")
        assertEquals(ErrorKind.NETWORK, brain.retryLast(id).errorKind)
        assertEquals(1, w.repo().messages(id).size) // jedna wiadomość użytkownika, bez dubli
    }
}
