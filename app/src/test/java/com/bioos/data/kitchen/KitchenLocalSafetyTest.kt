package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.data.products.ProductRepository
import com.bioos.data.products.ProductStore
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private class LocalProducts : ProductStore {
    val rows = Kit.catalogProducts().apply {
        add(Kit.product(20, "Makaron", "Społem", Kit.rice))
        add(Kit.product(21, "Cebula", n = Kit.cottage))
        add(Kit.product(22, "Kasztany jadalne", n = Kit.rice))
    }
    var writes = 0
    override fun observeAll() = MutableStateFlow(rows.toList())
    override suspend fun get(id: Long) = rows.firstOrNull { it.id == id }
    override suspend fun byBarcode(code: String) = rows.firstOrNull { it.barcode == code }
    override suspend fun insert(product: ProductData, nowMs: Long): Long = error("unexpected insertion")
    override suspend fun delete(id: Long) = error("unexpected removal")
    override suspend fun update(product: ProductData, nowMs: Long) {
        rows[rows.indexOfFirst { it.id == product.id }] = product
        writes++
    }
}

private const val WEIGHT = """{"gramy_na_sztuke":54,"pewnosc":"srednia"}"""

private class Conversation {
    val store = LocalProducts()
    val llm = FakeLlm()
    val writer = Kit.FakeWriter()
    val catalog = RoomProductCatalog(store, ProductRepository(store, { error("external lookup") }), estimator = llm)
    private val memory = FakeKitchenStore()
    private val repo = KitchenRepository(memory)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    lateinit var controller: KitchenChatController
    val draft get() = controller.state.value.draft

    suspend fun start() {
        val id = repo.newConversation()
        memory.saveDraft(id, KitchenDraft(portions = 2), 1L)
        val brain = KitchenBrain(llm, repo, { n ->
            val drafts = RepoDraftStore(repo, n)
            KitchenSession(n, DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }, drafts, catalog)
        }, { emptyList() })
        controller = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope)
    }

    suspend fun send(text: String, ai: Boolean = false) {
        controller.send(text, askAi = ai)
        controller.join()
        assertNull(controller.state.value.error)
    }

    fun verify(expectedCalls: Int = 0) {
        assertEquals("model", expectedCalls, llm.calls.size)
        assertEquals("catalog", 0, store.writes)
        assertNull(store.rows.first().pieceWeightG)
        assertTrue(writer.meals.isEmpty() && writer.dishes.isEmpty())
    }

    fun close() = scope.cancel()
}

private fun conversation(expectedCalls: Int = 0, block: suspend Conversation.() -> Unit) = runBlocking {
    val c = Conversation()
    try {
        c.start()
        c.block()
        c.verify(expectedCalls)
    } finally { c.close() }
}

@RunWith(Parameterized::class)
class LocalCorrectionTurnsTest(private val initial: String, private val fix: String, private val grams: Double) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0} → {1}")
        fun cases(): List<Array<Any>> {
            val corrections = mapOf("jednak 3" to 165.0, "jednak 3 sztuki" to 165.0, "poprawka 3" to 165.0,
                "korekta 4" to 220.0, "jednak 1,5" to 82.5, "jednak 90 g" to 90.0,
                "poprawka 20 minut" to 110.0, "poprawka 200 stopni" to 110.0, "poprawka 3 flepy" to 110.0,
                "nie, to było [szum]" to 110.0, "poprawka" to 110.0, "poprawka 0 g" to 110.0)
            val prefixes = listOf("", "40 g ryżu", "50 g majonezu", "10 g makaronu", "10 g cebuli",
                "150 g ryżu i 30 g cebuli", "40 g majonezu i 90 g makaronu", "125 g ryżu i 32 g majonezu")
            return prefixes.flatMap { prefix -> corrections.map { (text, grams) -> arrayOf<Any>(prefix, text, grams) } }
        }
    }

    @Test fun previousUtteranceRemainsLocalAndOnlyChangesItsTarget() = conversation {
        llm.reply(WEIGHT)
        if (initial.isNotEmpty()) send(initial)
        val before = draft
        send("2 jajka")
        assertEquals(110.0, draft.ingredients.last().grams, 0.0)
        val eggs = draft.ingredients.last()
        assertEquals(1L, eggs.productId)
        val snapshot = draft
        send(fix)
        verify()
        assertEquals(snapshot.copy(ingredients = before.ingredients + eggs.copy(grams = grams)), draft)
    }
}

class KitchenLocalSafetyTest {
    private fun offline(recover: Boolean) = conversation(1) {
        llm.fail()
        if (recover) llm.reply(WEIGHT) else llm.fail()
        send("100 g ryżu i 2 jajka, daj przepis", ai = true)
        assertTrue(controller.state.value.offline)
        verify(1)
        assertEquals(listOf(2L, 1L), draft.ingredients.map { it.productId })
        assertEquals(listOf(100.0, 110.0), draft.ingredients.map { it.grams })
    }

    @Test fun permanentFailureDoesNotRetryForWeight() = offline(false)
    @Test fun recoveredNetworkCannotWriteAnEstimateInOfflineMode() = offline(true)

    @Test fun replacementUsesLocalWeight() = conversation {
        llm.reply(WEIGHT)
        send("120 g ryżu")
        send("zamień ryż na 3 jajka")
        assertEquals(165.0, draft.ingredients.single().grams, 0.0)
    }

    @Test fun validReplacementCommitsExactlyOneLine() = conversation {
        send("40 g majonezu i 100 g ryżu")
        send("nie, to było 3 jajka")
        assertEquals(listOf(3L to 40.0, 1L to 165.0), draft.ingredients.map { it.productId to it.grams })
    }

    @Test fun ambiguousOrImpossibleCorrectionIsNonDestructive() = conversation {
        send("40 g ryżu i 2 jajka")
        val snapshot = draft
        for (phrase in listOf("poprawka 30 g zzzxxx", "poprawka 2 kasztany jadalne", "poprawka 3 godziny",
            "poprawka 20 °C", "poprawka 12 kg ryżu", "poprawka 20 g mleka", "poprawka ???", "nie to było ...",
            "poprawka 5 sekund", "poprawka 100 funtów ryżu", "poprawka: ")) {
            send(phrase)
            assertEquals(phrase, snapshot, draft)
        }
    }

    @Test fun absurdInheritedKilosRequireClarification() = conversation {
        send("0,5 kg ryżu")
        send("jednak 250")
        assertEquals(500.0, draft.ingredients.single().grams, 0.0)
        assertTrue(controller.state.value.messages.last().text.contains("jednost", ignoreCase = true))
        send("jednak 250 g")
        assertEquals(250.0, draft.ingredients.single().grams, 0.0)
    }

    @Test fun commandsNeverBecomeIngredients() = conversation {
        send("100 g ryżu")
        val snapshot = draft
        for (s in listOf("zaproponuj szybki obiad z 200 g kurczaka i 100 g ryżu",
            "wymyśl lekką kolację białkową bez laktozy", "mam ochotę na coś słodkiego",
            "co mogę zrobić z dwóch jajek?", "zapisz", "zwiększ porcje dowolnie", "ile mam kalorii dziś", "pokaż sumy")) {
            send(s)
            assertEquals(s, snapshot, draft)
        }
    }

    @Test fun doublePortionsOnlyChangesQuantities() = conversation {
        send("100 g ryżu")
        val snapshot = draft
        send("zwiększ porcje dwukrotnie")
        assertEquals(snapshot.copy(portions = 4, ingredients = listOf(snapshot.ingredients.single().copy(grams = 200.0))), draft)
    }

    @Test fun assistantModeReceivesQuantitiesWhenRequested() = conversation(1) {
        llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"ryż","gramy":100}}],"ignored":[]}""")
        send("100 g ryżu", ai = true)
        assertEquals(100.0, draft.ingredients.single().grams, 0.0)
        assertTrue(llm.calls.single().second.contains("100 g ryżu"))
    }

    @Test fun renameDraftLocally() = conversation {
        send("nazwij szkic Placki")
        assertEquals("Placki", draft.name)
        assertTrue(draft.ingredients.isEmpty())
    }

    @Test fun listBrandWithoutChangingDraft() = conversation {
        send("pokaż produkty marki Społem")
        assertTrue(draft.ingredients.isEmpty())
        assertNotNull(controller.state.value.searchPanel)
    }

    @Test fun combinedSaveCommandOnlyRequestsConfirmation() = conversation {
        send("dodaj 100 g ryżu i zapisz obiad")
        assertEquals(2L, draft.ingredients.single().productId)
        assertNotNull(controller.state.value.confirm)
    }

    @Test fun mealContextIsSeparatedFromProduct() = conversation {
        send("100 g ryżu na obiad, zapisz")
        assertEquals(2L, draft.ingredients.single().productId)
        assertNotNull(controller.state.value.confirm)
    }

    @Test fun divideAndMultiplyPortions() = conversation {
        send("100 g ryżu")
        assertEquals(2, draft.portions)
        send("zmniejsz porcje razy 2")
        assertEquals(1, draft.portions)
        assertEquals(50.0, draft.ingredients.single().grams, 0.0)
        send("zwiększ porcje dwukrotnie")
        assertEquals(2, draft.portions)
        assertEquals(100.0, draft.ingredients.single().grams, 0.0)
    }
}

class UncertainKitchenEditTest {
    private fun rejected(text: String, typed: Boolean = false) = conversation {
        send("2 jajka i 100 g ryżu")
        val initial = draft
        assertEquals(2, initial.ingredients.size)
        if (typed) send(text) else {
            controller.submitDictation(text)
            controller.join()
        }
        assertEquals(text, initial, draft)
        val state = controller.state.value
        assertNull(state.pendingLocalEdit)
        assertNull(state.confirm)
        assertTrue(state.messages.last().text.contains("szkic", ignoreCase = true))
    }

    @Test fun missingTargetInRecognizerResult() = rejected("zamienisz na makaron")
    @Test fun indirectSubstitution() = rejected("podmienisz jajka na 50 g cebuli")
    @Test fun questionWithoutPunctuation() = rejected("usuniesz ryż", typed = true)
    @Test fun portionQuestion() = rejected("zwiększysz porcje dwukrotnie")
    @Test fun embeddedQuestion() = rejected("czy możesz zmienić ryż na makaron?")
    @Test fun incompleteImperative() = rejected("zamień na makaron")
    @Test fun unsupportedEditCannotBecomeSave() = rejected("zmienisz ilość i zapisz obiad")
    @Test fun aProductWithASimilarPrefixIsStillAnIngredient() = conversation {
        send("100 g zamiennika cukru")
        assertTrue(draft.ingredients.single().name.contains("zamiennika"))
    }
    @Test fun explicitChangeStillOffersReview() = conversation {
        send("100 g ryżu")
        val initial = draft
        controller.submitDictation("zamień ryż na makaron")
        controller.join()
        assertNotNull(controller.state.value.pendingLocalEdit)
        assertEquals(initial, draft)
    }
}
