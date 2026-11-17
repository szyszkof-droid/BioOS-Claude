package com.bioos.data.kitchen

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.Conversation
import com.bioos.domain.kitchen.ConversationTitle
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.KitchenSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Atrapa z kaskadą jak w Room (kaskadę w prawdziwym SQLite sprawdza Migration19To20Test). Stan trzyma store, nie repozytorium. */
class FakeKitchenStore : KitchenStore {
    val conversations = linkedMapOf<Long, Conversation>()
    val messages = mutableListOf<ChatMessage>()
    val summaries = mutableMapOf<Long, KitchenSummary>()
    val drafts = mutableMapOf<Long, KitchenDraft>()
    private var nextConv = 1L
    private var nextMsg = 1L
    override fun observeConversations(): Flow<List<Conversation>> = MutableStateFlow(conversations.values.sortedByDescending { it.updatedAtMs })
    override fun observeMessages(conversationId: Long): Flow<List<ChatMessage>> = MutableStateFlow(messages.filter { it.conversationId == conversationId })
    override suspend fun conversation(id: Long) = conversations[id]
    override suspend fun insertConversation(c: Conversation): Long { val id = nextConv++; conversations[id] = c.copy(id = id); return id }
    override suspend fun updateConversation(c: Conversation) { conversations[c.id] = c }
    override suspend fun deleteConversation(id: Long) {
        conversations.remove(id); messages.removeAll { it.conversationId == id }; summaries.remove(id); drafts.remove(id)
    }
    override suspend fun messages(conversationId: Long) = messages.filter { it.conversationId == conversationId }.sortedBy { it.id }
    override suspend fun insertMessage(m: ChatMessage): Long { val id = nextMsg++; messages += m.copy(id = id); return id }
    override suspend fun deleteMessages(conversationId: Long) { messages.removeAll { it.conversationId == conversationId } }
    override suspend fun summary(conversationId: Long) = summaries[conversationId]
    override suspend fun saveSummary(conversationId: Long, s: KitchenSummary, nowMs: Long) { summaries[conversationId] = s }
    override suspend fun deleteSummary(conversationId: Long) { summaries.remove(conversationId) }
    override suspend fun draft(conversationId: Long) = drafts[conversationId]
    override suspend fun saveDraft(conversationId: Long, d: KitchenDraft, nowMs: Long) { drafts[conversationId] = d }
}

class KitchenRepositoryTest {
    private var now = 1_000L
    private fun repo(store: KitchenStore = FakeKitchenStore()) = KitchenRepository(store) { now++ }

    @Test fun `pierwsza wiadomosc uzytkownika nadaje tytul, kolejne go nie zmieniaja`() = runBlocking {
        val r = repo()
        val id = r.newConversation()
        assertEquals(ConversationTitle.DEFAULT, r.conversation(id)!!.title)
        r.append(id, ChatRole.ASSISTANT, "Cześć")
        assertEquals(ConversationTitle.DEFAULT, r.conversation(id)!!.title) // odpowiedź asystenta nie tytułuje
        r.append(id, ChatRole.USER, "dodaję 200 g serka wiejskiego Piątnica, 10 g kakao")
        r.append(id, ChatRole.USER, "jeszcze coś innego")
        assertEquals("Dodaję 200 g serka wiejskiego Piątnica…", r.conversation(id)!!.title)
    }

    @Test fun `wznowienie po restarcie - nowy obiekt repozytorium widzi wiadomosci, streszczenie i szkic`() = runBlocking {
        val store = FakeKitchenStore()
        val first = repo(store)
        val id = first.newConversation()
        first.append(id, ChatRole.USER, "2 jajka")
        first.append(id, ChatRole.ASSISTANT, "Dodałem jajka", detailsJson = "{\"added\":[\"jajka\"]}")
        first.saveSummary(id, KitchenSummary("Użytkownik robi omlet.", coversUpToMessageId = 1))
        first.saveDraft(id, KitchenDraft("Omlet", listOf(IngredientRef(1, "Jajko", 110.0)), portions = 2))

        val afterRestart = repo(store) // nowa instancja, ten sam magazyn
        assertEquals(listOf("2 jajka", "Dodałem jajka"), afterRestart.messages(id).map { it.text })
        assertEquals("{\"added\":[\"jajka\"]}", afterRestart.messages(id)[1].detailsJson)
        assertEquals("Użytkownik robi omlet.", afterRestart.summary(id)!!.text)
        assertEquals(KitchenDraft("Omlet", listOf(IngredientRef(1, "Jajko", 110.0)), portions = 2), afterRestart.draft(id))
    }

    @Test fun `kolejnosc rozmow - ostatnio uzywana pierwsza`() = runBlocking {
        val store = FakeKitchenStore()
        val r = repo(store)
        val a = r.newConversation(); val b = r.newConversation()
        r.append(a, ChatRole.USER, "starsza, ale odświeżona")
        assertEquals(listOf(a, b), r.observeConversations().first().map { it.id })
    }

    @Test fun `usuniecie rozmowy kasuje transkrypty, streszczenie i szkic, inne rozmowy zostaja`() = runBlocking {
        val store = FakeKitchenStore()
        val r = repo(store)
        val a = r.newConversation(); val b = r.newConversation()
        r.append(a, ChatRole.USER, "x"); r.append(b, ChatRole.USER, "y")
        r.saveSummary(a, KitchenSummary("s", 1)); r.saveDraft(a, KitchenDraft("d"))
        r.deleteConversation(a)
        assertNull(r.conversation(a)); assertTrue(r.messages(a).isEmpty()); assertNull(r.summary(a))
        assertEquals(KitchenDraft(), r.draft(a))
        assertEquals(listOf("y"), r.messages(b).map { it.text })
    }

    @Test fun `czyszczenie transkryptu zostawia rozmowe i szkic`() = runBlocking {
        val r = repo()
        val a = r.newConversation()
        r.append(a, ChatRole.USER, "x"); r.saveSummary(a, KitchenSummary("s", 1)); r.saveDraft(a, KitchenDraft("Omlet"))
        r.clearTranscript(a)
        assertTrue(r.messages(a).isEmpty()); assertNull(r.summary(a))
        assertEquals("Omlet", r.draft(a).name); assertTrue(r.conversation(a) != null)
    }

    @Test fun `dopisanie do nieistniejacej rozmowy nic nie zapisuje`() = runBlocking {
        val store = FakeKitchenStore()
        assertNull(repo(store).append(999, ChatRole.USER, "x"))
        assertTrue(store.messages.isEmpty())
    }
}
