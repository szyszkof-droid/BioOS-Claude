package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/**
 * SON-004 i SON-005. Prawdziwy kontroler i repozytorium z pamięciowym magazynem testowym.
 * Pokwitowania, Room oraz restart są w osobnym SonnetReceiptRoomTest.
 */
class Etap13DraftUndoTest {
    private val a = Kit.product(901L, "Kasza", n = Kit.rice)
    private val b = Kit.product(902L, "Makaron", n = Kit.rice)
    private val original = KitchenDraft("A", listOf(IngredientRef(a.id, a.name, 100.0)), portions = 2)
    private val newer = KitchenDraft("B", listOf(IngredientRef(b.id, b.name, 125.0)), portions = 3)
    private val products = object : ProductCatalog {
        override suspend fun all() = listOf(a, b)
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
            error("Test nie modyfikuje katalogu")
    }

    private fun exercise(block: suspend (KitchenChatController, KitchenRepository, Long) -> Unit) =
        runBlocking {
            val store = FakeKitchenStore()
            val repo = KitchenRepository(store)
            val id = repo.newConversation()
            repo.saveDraft(id, original)
            val llm = FakeLlm()
            val writer = Kit.FakeWriter()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val brain = KitchenBrain(llm, repo, { n ->
                    val drafts = RepoDraftStore(repo, n)
                    KitchenSession(n, DefaultKitchenToolExecutor(products, drafts, writer, Kit.FakeDiary()) { emptyList() }, drafts, products)
                }, { emptyList() })
                val c = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope)
                c.refresh()
                assertEquals(original, c.state.value.draft)
                block(c, repo, id)
                assertTrue(llm.calls.isEmpty())
                assertTrue(writer.meals.isEmpty() && writer.dishes.isEmpty())
            } finally { scope.cancel() }
        }

    private suspend fun clear(c: KitchenChatController, repo: KitchenRepository, id: Long) {
        c.requestNewDraft()
        assertEquals(1, checkNotNull(c.state.value.confirmNewDraftItems))
        c.confirmNewDraft()
        assertEquals(KitchenDraft(), repo.draft(id))
    }

    @Test fun clearAndUndoWithoutOtherActions() = exercise { c, repo, id ->
        clear(c, repo, id)
        c.undoNewDraft()
        assertEquals(original, repo.draft(id))
        assertEquals(original, c.state.value.draft)
        assertNull(c.state.value.undoDraftItems)
    }

    @Test fun staleUndoAfterAdditionFromSearch() = exercise { c, repo, id ->
        clear(c, repo, id)
        c.addFromSearch(b, "135")
        val edited = repo.draft(id)
        assertEquals(b.id, edited.ingredients.single().productId)
        assertEquals(135.0, edited.ingredients.single().grams, 0.0001)
        c.undoNewDraft()
        assertEquals(edited, repo.draft(id))
    }

    @Test fun staleUndoAfterUpdateOutsideScreen() = exercise { c, repo, id ->
        clear(c, repo, id)
        repo.saveDraft(id, newer)
        c.undoNewDraft()
        assertEquals(newer, repo.draft(id))
    }

    @Test fun staleClearAfterChangeWithEqualItemCount() = exercise { c, repo, id ->
        c.requestNewDraft()
        assertEquals(1, checkNotNull(c.state.value.confirmNewDraftItems))
        repo.saveDraft(id, newer)
        c.confirmNewDraft()
        assertEquals(newer, repo.draft(id))
    }

    @Test fun repeatedUndoCannotRevertLaterChange() = exercise { c, repo, id ->
        clear(c, repo, id)
        c.undoNewDraft()
        assertEquals(original, repo.draft(id))
        repo.saveDraft(id, newer)
        c.undoNewDraft()
        assertEquals(newer, repo.draft(id))
    }
}
