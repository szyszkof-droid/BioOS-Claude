package com.bioos.audit

import com.bioos.data.kitchen.*
import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SeparatedKitchenMeasureTest {
    private fun draft(text: String, spoken: Boolean, expectedId: Long, grams: Double) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val catalog = Kit.FakeCatalog(mutableListOf(
                Kit.product(41, "Mleko 2%", n = Kit.rice).copy(densityGPerMl = 1.03),
                Kit.product(42, "Mleko 3,2%", n = Kit.rice).copy(densityGPerMl = 1.03),
                Kit.product(43, "Kefir 1,8%", n = Kit.rice).copy(densityGPerMl = 1.03)
            ))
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
            val result = repo.draft(id)
            assertEquals(0, llm.calls.size)
            assertTrue(writer.meals.isEmpty())
            assertEquals(text, 1, result.ingredients.size)
            val item = result.ingredients.single()
            assertEquals(expectedId, item.productId)
            assertEquals(text, grams, item.grams, 0.0001)
            assertTrue(result.pendingQuantities.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test fun textWithPercentage() = draft("mleko 3,2%, 250 ml", false, 42, 257.5)
    @Test fun textWithSpacedDecimal() = draft("mleko 3, 2%, 250 ml", false, 42, 257.5)
    @Test fun textWithOtherProduct() = draft("kefir 1,8%, 250 ml", false, 43, 257.5)
    @Test fun dictationWithPercentage() = draft("mleko 3,2%, 250 ml", true, 42, 257.5)
    @Test fun dictationWithSpacedDecimal() = draft("mleko 3, 2%, 250 ml", true, 42, 257.5)
    @Test fun dictationWithOtherProduct() = draft("kefir 1,8%, 180 ml", true, 43, 185.4)
    @Test fun massControl() = draft("kefir 1,8% 125 g", false, 43, 125.0)
    @Test fun leadingVolumeControl() = draft("100 ml mleka 2%", true, 41, 103.0)
}
