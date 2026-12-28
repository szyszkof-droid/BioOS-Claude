package com.bioos.audit

import com.bioos.data.kitchen.*
import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class DraftRevisionTest {
    private val item = Kit.product(411, "Owies", n = Kit.rice)
    private val d = KitchenDraft("Kasza", listOf(IngredientRef(item.id,item.name,70.5)), portions=4)
    private fun scenario(check:suspend KitchenChatController.(KitchenRepository,Long)->Unit)=runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val r=KitchenRepository(FakeKitchenStore())
        val conversation=r.newConversation()
        r.saveDraft(conversation,d)
        val catalog=object:ProductCatalog {
            override suspend fun all()=listOf(item)
            override suspend fun setPieceWeight(id:Long,grams:Double):Result<ProductData> = error("local")
        }
        val model=FakeLlm()
        val writer=Kit.FakeWriter()
        val brain=KitchenBrain(model,r,{id->
            val store=RepoDraftStore(r,id)
            val tools=DefaultKitchenToolExecutor(catalog,store,writer,Kit.FakeDiary()){emptyList()}
            KitchenSession(id,tools,store,catalog)
        },{emptyList()})
        try {
            val ctrl=KitchenChatController(conversation,brain,r,{emptyList()},{LookupResult.Failed("local")},scope)
            ctrl.refresh()
            ctrl.check(r,conversation)
            assertTrue(model.calls.isEmpty())
            assertTrue(writer.meals.isEmpty())
        } finally {scope.cancel()}
    }

    @Test fun dismissedQuestionCannotClearLaterDraft()=scenario { repo,id->
        requestNewDraft()
        dismissNewDraft()
        val later=d.copy(name="Nowy",portions=3)
        repo.saveDraft(id,later)
        confirmNewDraft()
        assertEquals(later,repo.draft(id))
    }
    @Test fun staleConfirmationAfterRecipeStepsChanged()=scenario { repo,id->
        requestNewDraft()
        val later=d.copy(steps=listOf("Wymieszaj z sosem."))
        repo.saveDraft(id,later)
        confirmNewDraft()
        assertEquals(later,repo.draft(id))
    }
    @Test fun staleConfirmationAfterFractionalEdit()=scenario { repo,id->
        requestNewDraft()
        val later=d.copy(ingredients=d.ingredients.map {it.copy(grams=70.25)})
        repo.saveDraft(id,later)
        confirmNewDraft()
        assertEquals(later,repo.draft(id))
    }
    @Test fun oldUndoCannotOverrideANewDraftWithNameOnly()=scenario { repo,id->
        requestNewDraft()
        confirmNewDraft()
        val next=KitchenDraft(name="Kolejne śniadanie")
        repo.saveDraft(id,next)
        undoNewDraft()
        assertEquals(next,repo.draft(id))
    }
    @Test fun parallelChangeInDifferentConversationDoesNotPreventUndo()=scenario { repo,id->
        val b=repo.newConversation()
        requestNewDraft()
        confirmNewDraft()
        assertEquals(KitchenDraft(),repo.draft(id))
        val next=d.copy(portions=6)
        repo.saveDraft(b,next)
        undoNewDraft()
        assertEquals(d,repo.draft(id))
        assertEquals(next,repo.draft(b))
    }
    @Test fun repeatedConfirmationCannotClearTheNextVersion()=scenario { repo,id->
        requestNewDraft()
        confirmNewDraft()
        val next=d.copy(cookedWeightG=56.0)
        repo.saveDraft(id,next)
        confirmNewDraft()
        assertEquals(next,repo.draft(id))
    }
}
