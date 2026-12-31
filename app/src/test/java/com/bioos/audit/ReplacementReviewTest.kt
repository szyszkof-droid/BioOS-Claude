package com.bioos.audit

import com.bioos.data.kitchen.*
import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReplacementReviewTest {
    private fun review(words: String, expectPlan: Boolean) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val model = FakeLlm()
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val draft = KitchenDraft(ingredients = listOf(IngredientRef(1L, "Jajka", 100.0)))
            repo.saveDraft(id, draft)
            val kit = Kit.Env()
            val brain = KitchenBrain(model, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(kit.catalog, drafts, kit.writer, kit.diary) { emptyList() }
                KitchenSession(n, tools, drafts, kit.catalog)
            }, { emptyList() }, bgScope = scope)
            val ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("offline") }, scope)
            ui.join()
            ui.submitDictation(words)
            ui.join()
            assertEquals(words, draft, repo.draft(id))
            assertTrue(model.calls.isEmpty())
            assertEquals(words, expectPlan, ui.state.value.pendingLocalEdit != null)
            if (!expectPlan) assertTrue(words, ui.state.value.notices.isNotEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test fun duration() = review("poprawka 20 minut", false)
    @Test fun spokenDuration() = review("poprawka pięć sekund", false)
    @Test fun ovenSetting() = review("poprawka 180 stopni", false)
    @Test fun ordinaryProduct() = review("poprawka makaron", true)
    @Test fun realMealWithGrams() = review("poprawka 110 g ryżu", true)
    @Test fun variantPercent() = review("poprawka mleko 3,2%", true)
}
