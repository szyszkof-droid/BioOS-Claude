package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * GPT BioOS, audyt a061e9a. Wymaga pomocników JUnit z repozytorium.
 * Plik docelowy w app/src/test/java/com/bioos/data/kitchen/
 * Testy używają pamięci i atrap. Nie wywołują dostawców ani mikrofonu.
 * Nazwy produktów, gramatury i kody kreskowe są danymi testowymi.
 */
class BioOSEtap8Test {
    private class Chat(val catalog: Kit.FakeCatalog = Kit.FakeCatalog()) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val llm = FakeLlm()
        val writer = Kit.FakeWriter()
        val repo = KitchenRepository(FakeKitchenStore())
        var id = 0L
        lateinit var ui: KitchenChatController
        suspend fun start() {
            id = repo.newConversation()
            repo.saveDraft(id, KitchenDraft(portions = 2))
            val brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope)
        }
        suspend fun turn(text: String, mic: Boolean = false, ai: Boolean = false): KitchenDraft {
            if (mic) ui.dictate(text) else ui.send(text, askAi = ai)
            ui.join()
            assertNull(text, ui.state.value.error)
            return repo.draft(id)
        }
    }

    private fun chat(expectedCalls: Int = 0, block: suspend Chat.() -> Unit) {
        runBlocking {
            val chat = Chat()
            try {
                chat.start()
                chat.block()
                assertEquals("Liczba wywołań modelu", expectedCalls, chat.llm.calls.size)
                assertTrue(chat.writer.meals.isEmpty() && chat.writer.dishes.isEmpty())
            } finally {
                chat.scope.cancel()
            }
        }
    }

    private fun grams(draft: KitchenDraft, expected: Double) {
        assertEquals(1, draft.ingredients.size)
        assertEquals(expected, draft.ingredients.single().grams, 0.001)
    }

    @Test fun textAmount() = chat {
        turn("ryż")
        grams(turn("40 g"), 40.0)
    }
    @Test fun dictationAmount() = chat {
        turn("ryż", mic = true)
        grams(turn("40 g", mic = true), 40.0)
    }
    private fun milkChoice(mic: Boolean) = chat {
        turn("100 g mleka", mic = mic)
        val selected = turn("drugi", mic = mic)
        grams(selected, 100.0)
        assertEquals(9L, selected.ingredients.single().productId)
    }
    @Test fun textSecondMilk() = milkChoice(false)
    @Test fun dictationSecondMilk() = milkChoice(true)
    @Test fun noDeletionOnInvalidCorrection() = chat {
        val before = turn("2 jajka", mic = true)
        grams(before, 110.0)
        assertEquals(before, turn("poprawka 20 minut", mic = true))
    }
    @Test fun plainEggCorrection() = chat {
        grams(turn("2 jajka"), 110.0)
        grams(turn("jednak 3"), 165.0)
    }
    @Test fun sizeXLInOneTurn() = chat { grams(turn("2 jajka XL jednak 3", mic = true), 189.0) }
    @Test fun sizeXLInTwoTurns() = chat {
        grams(turn("2 jajka XL", mic = true), 126.0)
        grams(turn("jednak 3", mic = true), 189.0)
    }
    @Test fun sizeMInTwoTurns() = chat {
        grams(turn("2 jajka M", mic = true), 100.0)
        grams(turn("jednak 3", mic = true), 150.0)
    }
    @Test fun sizeXLDoesNotBypassLimit() = chat {
        val result = turn("1000 jajek XL")
        assertTrue("Przekroczony limit gramów w szkicu: $result",
            result.ingredients.none { it.grams > DefaultKitchenToolExecutor.MAX_GRAMS })
    }
    @Test fun noSilentKilogramGuess() = chat {
        grams(turn("0,5 kg ryżu"), 500.0)
        grams(turn("jednak 250"), 500.0)
        grams(turn("jednak 250 g"), 250.0)
    }

    private fun offline(text: String, expected: Double) = chat(expectedCalls = 1) {
        llm.fail()
        val after = turn(text, ai = true)
        assertTrue("Oczekiwano ścieżki offline", ui.state.value.offline)
        grams(after, expected)
    }
    @Test fun fallbackDecimalPoint() = offline("0.5 kg ryżu", 500.0)
    @Test fun fallbackDecimalComma() = offline("0,5 kg ryżu", 500.0)
    @Test fun fallbackFractionalEggs() = offline("1,5 jajka", 82.5)
    @Test fun fallbackCocoa() = offline("2,5 g kakao", 2.5)
    @Test fun fallbackTwoItems() = chat(expectedCalls = 1) {
        llm.fail()
        val result = turn("1,5 kg ryżu, 25 g masła", ai = true)
        assertEquals(listOf(1500.0, 25.0), result.ingredients.map { it.grams })
    }

    private fun protect(name: String, command: String) = chat {
        val p = Kit.product(90L, name, n = Kit.rice)
        catalog.products.add(p)
        val before = KitchenDraft(portions = 2, ingredients = listOf(IngredientRef(p.id, p.name, 100.0)))
        repo.saveDraft(id, before)
        assertEquals(command, before, turn(command))
    }
    @Test fun duckIsNotGroats() = protect("Kaczka", "usuń kaszę")
    @Test fun flourIsNotPoppy() = protect("Mąka pszenna", "usuń mak")
    @Test fun noSugarInCola() = protect("Cola bez cukru", "usuń cukier")
    @Test fun noFishInOilRemoval() = protect("Olej z łososia", "usuń łososia")
    @Test fun milkFatDeletion() = protect("Mleko 2%", "usuń mleko 3,2%")
    @Test fun milkFatReplacement() = protect("Mleko 2%", "zamień mleko 1% na ryż")
    @Test fun deleteRealRice() = chat {
        grams(turn("100 g ryżu"), 100.0)
        assertTrue(turn("usuń ryż").ingredients.isEmpty())
    }

    // Cofanie wyłącznie dodań nie może kasować zamian ani zmienionych gramatur.
    @Test fun scalingIsNotAdding() = chat {
        val original = turn("100 g ryżu i 50 g majonezu")
        assertEquals(2, original.ingredients.size)
        val spoken = ui.sendForVoice("podwój porcje")
        val scaled = repo.draft(id)
        assertEquals(4, scaled.portions)
        assertEquals(listOf(200.0, 100.0), scaled.ingredients.map { it.grams })
        if (spoken.added.isNotEmpty()) ui.undoSpeechAdds(spoken.added)
        val result = repo.draft(id)
        assertTrue("Po cofnięciu: $result", result == scaled || result == original)
    }
    @Test fun replacementIsNotAdding() = chat {
        val original = turn("100 g ryżu")
        val spoken = ui.sendForVoice("zamień ryż na majonez")
        val replaced = repo.draft(id)
        assertEquals("Majonez", replaced.ingredients.single().name)
        if (spoken.added.isNotEmpty()) ui.undoSpeechAdds(spoken.added)
        val result = repo.draft(id)
        assertTrue("Po cofnięciu: $result", result == replaced || result == original)
    }
    // Debug kieruje ten transkrypt do asystenta. GPT obsługuje go lokalnie.
    @Test fun undoOnlyNewEggs() = chat(expectedCalls = if (com.bioos.BuildConfig.BUILD_TYPE == "gpt") 0 else 1) {
        llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"jajka","gramy":100}}],"ignored":[]}""")
        val original = turn("100 g ryżu")
        val spoken = ui.sendForVoice("100 g jajka")
        assertEquals(1, spoken.added.size)
        assertEquals(1, ui.undoSpeechAdds(spoken.added))
        assertEquals(original.ingredients, repo.draft(id).ingredients)
    }

    private fun twoFoods(text: String, wanted: String, rival: String) = runBlocking {
        val good = ProductData(1L, wanted, nutrients = Kit.rice, source = ProductSource.OFF)
        val other = good.copy(id = 2L, name = rival, source = ProductSource.OWN)
        val catalog = Kit.FakeCatalog(mutableListOf(good, other))
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), catalog).single()
        assertTrue("$text -> ${row.product?.name} / ${row.localCandidates.map { it.name }}",
            row.product == good || (row.product == null && good in row.localCandidates))
    }
    @Test fun plainLactoseExclusion() = twoFoods("100 ml mleka bez laktozy", "Mleko bez laktozy", "Mleko z laktozą")
    @Test fun parenthesizedLactose() = twoFoods("200 ml mleka (bez laktozy)", "Mleko bez laktozy", "Mleko z laktozą")
    @Test fun plainRiceState() = twoFoods("100 g ryżu ugotowanego", "Ryż ugotowany", "Ryż surowy")
    @Test fun parenthesizedRiceState() = twoFoods("100 g ryżu (ugotowanego)", "Ryż ugotowany", "Ryż surowy")
    @Test fun riceIsNotChicken() = twoFoods("100 g ryżu", "Ryż", "Pierś z kurczaka z ryżem")
    @Test fun riceIsNotDinner() = twoFoods("100 g ryżu", "Ryż", "Kurczak i ryż")
    @Test fun chickenIsNotDinner() = twoFoods("100 g kurczaka", "Kurczak", "Kurczak z frytkami")
    @Test fun salmonIsNotSandwich() = twoFoods("100 g łososia", "Łosoś", "Kanapka łosoś i ser")
    @Test fun sugarQualifier() = twoFoods("100 g jogurtu z cukrem", "Jogurt z cukrem", "Jogurt bez dodatku cukru")
    @Test fun excludedSugarIsNotFood() {
        val items = DietaVoiceMatcher.parseVoiceItems("100 g jogurtu bez laktozy i cukru")
        assertEquals(items.map { it.rawText }.toString(), 1, items.size)
        assertTrue(items.single().rawText.contains("cukru"))
    }
    @Test fun separateSugarIsFood() {
        val items = DietaVoiceMatcher.parseVoiceItems("100 g jogurtu bez laktozy i 10 g cukru")
        assertEquals(2, items.size)
        assertEquals("10", items.last().gramsText)
    }
    private fun fraction(text: String, decimal: String) {
        fun parsed(input: String) = DietaVoiceMatcher.parseVoiceItems(input).map { it.gramsText }
        val reference = parsed(decimal)
        assertTrue(reference.isNotEmpty() && reference.all { it.isNotBlank() })
        assertEquals(text, reference, parsed(text))
    }
    @Test fun halfByItself() = fraction("½ kg ryżu", "0,5 kg ryżu")
    @Test fun mixedHalf() = fraction("1½ szklanki mleka", "1,5 szklanki mleka")
    @Test fun mixedQuarter() = fraction("2¼ łyżeczki cukru", "2,25 łyżeczki cukru")
    @Test fun mixedThreeQuarters() = fraction("1¾ kg ziemniaków", "1,75 kg ziemniaków")

    private class Local(private val row: ProductData) : ProductStore {
        override fun observeAll() = flowOf(listOf(row))
        override suspend fun byBarcode(code: String) = row.takeIf { it.barcode == code }
        override suspend fun get(id: Long) = row.takeIf { it.id == id }
        override suspend fun insert(product: ProductData, nowMs: Long): Long = error("Zapis w podglądzie")
        override suspend fun update(product: ProductData, nowMs: Long): Unit = error("Zmiana w podglądzie")
        override suspend fun delete(id: Long): Unit = error("Usunięcie w podglądzie")
    }
    private class Community(private val row: CommunityProduct) : CommunityStore {
        override suspend fun count() = 1
        override suspend fun importedAtMs() = 1L
        override suspend fun candidates(queryTerms: List<String>, limit: Int) = listOf(row)
        override suspend fun byCode(code: String) = row.takeIf { it.code == code }
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit): Unit =
            error("Import w podglądzie")
    }
    private fun byCode(portion: Boolean, same: Boolean) = runBlocking {
        val code = "5901234123457"
        val name = if (portion) "Baton kakaowy" else "Mleko bez laktozy"
        val off = if (portion) CommunityProduct(code, name, null, 400.0, 12.0, 16.0, 52.0, null, null, null, null)
            else CommunityProduct(code, name, null, 50.0, 3.0, 2.0, 5.0, null, null, null, null)
        val local = ProductData(id = 1L, name = if (portion) name else "Mleko z laktozą",
            barcode = if (same) code else "4006381333931",
            nutrients = if (portion) Nutrients100(120.0, 3.6, 4.8, 15.6) else Nutrients100(60.0, 3.5, 3.0, 4.9),
            source = ProductSource.OWN, portionBased = portion, portionLabel = if (portion) "1 batonik" else null)
        val store = Local(local)
        val catalog = RoomProductCatalog(store, ProductRepository(store, { error("Internet") }), community = Community(off))
        val text = if (portion) "30 g batonu kakaowego" else "200 ml mleka bez laktozy"
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), catalog).single()
        if (!same) {
            assertTrue(row.isDbMatched)
            assertEquals(name, row.product?.name)
        }
        if (row.isDbMatched) {
            assertEquals("Sprzeczna nazwa po uzgodnieniu EAN", name, row.product?.name)
            assertFalse("Dane na porcję podstawione w miejsce danych na 100 g", row.product!!.portionBased)
            if (portion) assertEquals(120, AiMenuIngredients.sumExactDbItems(listOf(row)).kcal)
        }
    }
    @Test fun differentCodes() = byCode(portion = false, same = false)
    @Test fun sameCodeDifferentNames() = byCode(portion = false, same = true)
    @Test fun sameCodeDifferentUnits() = byCode(portion = true, same = true)
}
