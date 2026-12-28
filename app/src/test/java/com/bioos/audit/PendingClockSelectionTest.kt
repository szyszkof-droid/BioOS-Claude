package com.bioos.audit

import com.bioos.data.kitchen.*
import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PendingClockSelectionTest {
    private fun resolve(text: String, allowed: Set<Double>, spoken: Boolean) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val catalog = Kit.FakeCatalog()
            val egg = catalog.setPieceWeight(1L, 52.0).getOrThrow()
            val writer = Kit.FakeWriter()
            val llm = FakeLlm()
            val brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            val ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("offline") }, scope)
            ui.join()
            if (spoken) ui.submitDictation(text) else ui.send(text, askAi = false)
            ui.join()
            val first = repo.draft(id)
            val item = first.ingredients.single()
            if (item.productId == null) {
                val pending = ui.state.value.pending.single()
                ui.resolvePending(pending.id, egg)
                ui.join()
            }
            val assigned = repo.draft(id).ingredients.single()
            assertEquals(egg.id, assigned.productId)
            assertTrue("$text -> $first -> $assigned", assigned.grams in allowed)
            assertTrue(repo.draft(id).pendingQuantities.isEmpty())
            assertTrue(writer.meals.isEmpty())
            assertEquals(0, llm.calls.size)
        } finally {
            scope.cancel()
        }
    }

    // Brak podanej ilości pozwala na pytanie o nią lub jedną sztukę.
    @Test fun breakfastAtNine() = resolve("o 9 zjadłam jajko", setOf(0.0, 52.0), false)
    @Test fun dinnerAtSix() = resolve("o 18 zjadłem jajko", setOf(0.0, 52.0), true)
    @Test fun hourWithMinutes() = resolve("o 17:20 zjadłem jajko", setOf(0.0, 52.0), true)
    @Test fun actualNineEggs() = resolve("9 jajek", setOf(468.0), true)
    @Test fun breakfastWithCount() = resolve("o 7 zjadłam 2 jajka", setOf(104.0), false)
    @Test fun massRemainsMass() = resolve("52 g jajka", setOf(52.0), false)
}
