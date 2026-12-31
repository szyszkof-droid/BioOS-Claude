package com.bioos.audit

import com.bioos.data.kitchen.FakeKitchenStore
import com.bioos.data.kitchen.KitchenRepository
import com.bioos.data.kitchen.KitchenStore
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.KitchenSummary
import com.bioos.domain.kitchen.OptionRef
import com.bioos.domain.kitchen.Quantity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DraftCleanupTest {
    private fun retains(draft: KitchenDraft) = runBlocking {
        val repo = KitchenRepository(FakeKitchenStore())
        val conversation = repo.newConversation()
        repo.saveDraft(conversation, draft)
        val empty = repo.newConversation()
        repo.saveDraft(empty, KitchenDraft())
        assertEquals(1, repo.purgeEmpty())
        assertNull(repo.conversation(empty))
        assertEquals(draft, repo.draft(conversation))
        assertNotNull(repo.conversation(conversation))
    }

    @Test fun recipeServingsBeforeIngredients() = retains(KitchenDraft(portions = 2))
    @Test fun singleServingIsStillAChoice() = retains(KitchenDraft(portions = 1))
    @Test fun finishedWeightEnteredFirst() = retains(KitchenDraft(cookedWeightG = 775.5))
    @Test fun delayedProductSelection() = retains(KitchenDraft(
        options = mapOf("kefir" to listOf(OptionRef(643, "Kefir 3%")))
    ))
    @Test fun pendingMeasureSurvivesNavigation() = retains(KitchenDraft(
        pendingQuantities = mapOf("strąk" to Quantity(pieces = 1.5))
    ))

    @Test fun recoverableSummarySurvivesMissingMessages() = runBlocking {
        val repo = KitchenRepository(FakeKitchenStore())
        val id = repo.newConversation()
        val summary = KitchenSummary("Pominąć ziemniaki", 12L)
        repo.saveSummary(id, summary)
        assertEquals(0, repo.purgeEmpty())
        assertEquals(summary, repo.summary(id))
    }

    @Test fun newDraftDuringReadCannotBeDeletedUsingStaleEmptySnapshot() = runBlocking {
        val store = FakeKitchenStore()
        val next = KitchenDraft(name = "Pierogi z bobem")
        val interleaving = object : KitchenStore by store {
            override suspend fun draft(conversationId: Long): KitchenDraft? {
                val value = store.draft(conversationId)
                if (value == null) store.saveDraft(conversationId, next, 10L)
                return value
            }
        }
        val repo = KitchenRepository(interleaving)
        val id = repo.newConversation()
        assertEquals(0, repo.purgeEmpty())
        assertNotNull(repo.conversation(id))
        assertEquals(next, store.draft(id))
    }

    @Test fun emptyDraftCanStillBeCleanedUp() = runBlocking {
        val repo = KitchenRepository(FakeKitchenStore())
        val id = repo.newConversation()
        repo.saveDraft(id, KitchenDraft())
        assertEquals(1, repo.purgeEmpty())
        assertNull(repo.conversation(id))
    }

    @Test fun activeConversationIsNeverCleanedUp() = runBlocking {
        val repo = KitchenRepository(FakeKitchenStore())
        val id = repo.newConversation()
        assertEquals(0, repo.purgeEmpty(exceptId = id))
        assertNotNull(repo.conversation(id))
    }
}
