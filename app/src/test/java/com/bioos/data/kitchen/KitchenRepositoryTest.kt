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

    @Test fun `pierwsza wiadomosc uzytkownika NIE nadaje tytulu - rozmowa zostaje Nowy szkic do jawnej nazwy`() = runBlocking {
        val r = repo()
        val id = r.newConversation()
        assertEquals(ConversationTitle.DEFAULT, r.conversation(id)!!.title)
        r.append(id, ChatRole.ASSISTANT, "Cześć")
        assertEquals(ConversationTitle.DEFAULT, r.conversation(id)!!.title) // odpowiedź asystenta nie tytułuje
        r.append(id, ChatRole.USER, "dodaję 200 g serka wiejskiego Piątnica, 10 g kakao")
        r.append(id, ChatRole.USER, "jeszcze coś innego")
        assertEquals("brak automatycznej nazwy od pierwszego składnika", ConversationTitle.DEFAULT, r.conversation(id)!!.title)
        assertEquals("Nowy szkic", ConversationTitle.display(r.conversation(id)!!.title))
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

    // ---------- puste rozmowy „Nowa rozmowa” znikają, rozmowy z treścią nigdy ----------

    @Test fun `pusta rozmowa znika, a rozmowa z wiadomoscia zostaje`() = runBlocking {
        val r = repo(); val empty = r.newConversation(); val withMsg = r.newConversation()
        r.append(withMsg, ChatRole.USER, "200 g serka wiejskiego")
        assertEquals(1, r.purgeEmpty())
        assertNull(r.conversation(empty)); assertTrue(r.conversation(withMsg) != null)
    }

    @Test fun `rozmowa bez wiadomosci ale z trescia szkicu zostaje`() = runBlocking {
        val r = repo(); val a = r.newConversation(); val b = r.newConversation(); val c = r.newConversation(); val blank = r.newConversation()
        r.saveDraft(a, KitchenDraft(name = "Sernik"))
        r.saveDraft(b, KitchenDraft(ingredients = listOf(IngredientRef(1L, "Serek", 100.0))))
        r.saveDraft(c, KitchenDraft(steps = listOf("Wymieszaj")))
        r.saveDraft(blank, KitchenDraft())          // zapisany, ale pusty szkic nie chroni rozmowy
        assertEquals(1, r.purgeEmpty())
        assertTrue(r.conversation(a) != null && r.conversation(b) != null && r.conversation(c) != null); assertNull(r.conversation(blank))
    }

    @Test fun `rozmowa powiazana z przepisem nigdy nie jest usuwana jako pusta`() = runBlocking {
        val r = repo(); val rid = r.newRecipeConversation(7L, "Bułki"); r.newConversation()
        assertEquals(1, r.purgeEmpty())
        assertTrue(r.conversation(rid) != null)
    }

    @Test fun `granica wieku - 24 h dokladnie usuwa, 24 h minus 1 ms jeszcze nie`() = runBlocking {
        val store = FakeKitchenStore(); now = 0L
        val r = KitchenRepository(store) { now }
        val id = r.newConversation()                            // updatedAt = 0
        val day = 24L * 3_600_000L
        now = day - 1; assertEquals(0, r.purgeEmpty(day)); assertTrue(r.conversation(id) != null)
        now = day; assertEquals(1, r.purgeEmpty(day)); assertNull(r.conversation(id))
    }

    @Test fun `otwarta rozmowa jest wylaczona z czyszczenia, a rozmowa z trescia nie znika takze po latach`() = runBlocking {
        val store = FakeKitchenStore(); now = 0L
        val r = KitchenRepository(store) { now }
        val open = r.newConversation(); val kept = r.newConversation(); r.append(kept, ChatRole.USER, "jajka")
        assertEquals(0, r.purgeEmpty(0L, exceptId = open)); assertTrue(r.conversation(open) != null)
        now = 1_000L * 24 * 3_600_000L
        assertEquals(1, r.purgeEmpty(24L * 3_600_000L)); assertTrue(r.conversation(kept) != null); assertNull(r.conversation(open))
    }

    @Test fun `po usunieciu pustych rozmow kolejne czyszczenie nic nie robi`() = runBlocking {
        val r = repo(); r.newConversation(); r.newConversation()
        assertEquals(2, r.purgeEmpty()); assertEquals(0, r.purgeEmpty())
    }
}
