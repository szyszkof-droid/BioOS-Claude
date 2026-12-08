package com.bioos.data.kitchen

import com.bioos.domain.kitchen.KitchenDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Nowa rozmowa” zaczyna z PUSTYM szkicem: szkic jest zapisany per rozmowa, więc nic z poprzedniej nie przechodzi (decyzja 97: powtórzone wypowiedzi sumują się tylko w obrębie jednej rozmowy). */
class NewConversationDraftTest {
    @Test fun `nowa rozmowa ma pusty szkic, stara zachowuje swoj`() = runBlocking {
        var t = 1_000L
        val repo = KitchenRepository(FakeKitchenStore()) { t++ }
        val first = repo.newConversation()
        repo.saveDraft(first, KitchenDraft(name = "Szkic A"))
        val second = repo.newConversation()
        assertTrue("szkic nowej rozmowy", repo.draft(second).let { it.name.isEmpty() && it.ingredients.isEmpty() })
        assertEquals("Szkic A", repo.draft(first).name)
        repo.saveDraft(second, KitchenDraft(name = "Szkic B"))
        assertEquals("Szkic A", repo.draft(first).name)
    }
}
