package com.bioos.data.kitchen

import com.bioos.data.db.BioDao
import com.bioos.data.db.KitchenConversationEntity
import com.bioos.data.db.KitchenDraftEntity
import com.bioos.data.db.KitchenMessageEntity
import com.bioos.data.db.KitchenSummaryEntity
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.Conversation
import com.bioos.domain.kitchen.ConversationStatus
import com.bioos.domain.kitchen.ConversationTitle
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.KitchenSummary
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Magazyn rozmów (Room w aplikacji, atrapa w testach). Usunięcie rozmowy kasuje kaskadowo jej wiadomości, streszczenie i szkic. */
interface KitchenStore {
    fun observeConversations(): Flow<List<Conversation>>
    fun observeMessages(conversationId: Long): Flow<List<ChatMessage>>
    suspend fun conversation(id: Long): Conversation?
    suspend fun insertConversation(c: Conversation): Long
    suspend fun updateConversation(c: Conversation)
    suspend fun deleteConversation(id: Long)
    suspend fun messages(conversationId: Long): List<ChatMessage>
    suspend fun insertMessage(m: ChatMessage): Long
    suspend fun deleteMessages(conversationId: Long)
    suspend fun summary(conversationId: Long): KitchenSummary?
    suspend fun saveSummary(conversationId: Long, s: KitchenSummary, nowMs: Long)
    suspend fun deleteSummary(conversationId: Long)
    suspend fun draft(conversationId: Long): KitchenDraft?
    suspend fun saveDraft(conversationId: Long, d: KitchenDraft, nowMs: Long)
}

class RoomKitchenStore(private val dao: BioDao) : KitchenStore {
    private fun KitchenConversationEntity.toDomain() = Conversation(id, title, createdAtMs, updatedAtMs, runCatching { ConversationStatus.valueOf(status) }.getOrDefault(ConversationStatus.ACTIVE), recipeId)
    private fun KitchenMessageEntity.toDomain() = ChatMessage(id, conversationId, runCatching { ChatRole.valueOf(role) }.getOrDefault(ChatRole.USER), text, timestampMs, detailsJson)

    override fun observeConversations() = dao.observeKitchenConversations().map { l -> l.map { it.toDomain() } }
    override fun observeMessages(conversationId: Long) = dao.observeKitchenMessages(conversationId).map { l -> l.map { it.toDomain() } }
    override suspend fun conversation(id: Long) = dao.getKitchenConversation(id)?.toDomain()
    override suspend fun insertConversation(c: Conversation) = dao.insertKitchenConversation(KitchenConversationEntity(0, c.title, c.createdAtMs, c.updatedAtMs, c.status.name, c.recipeId))
    override suspend fun updateConversation(c: Conversation) = dao.updateKitchenConversation(KitchenConversationEntity(c.id, c.title, c.createdAtMs, c.updatedAtMs, c.status.name, c.recipeId))
    override suspend fun deleteConversation(id: Long) = dao.deleteKitchenConversation(id)
    override suspend fun messages(conversationId: Long) = dao.getKitchenMessages(conversationId).map { it.toDomain() }
    override suspend fun insertMessage(m: ChatMessage) = dao.insertKitchenMessage(KitchenMessageEntity(0, m.conversationId, m.role.name, m.text, m.timestampMs, m.detailsJson))
    override suspend fun deleteMessages(conversationId: Long) = dao.deleteKitchenMessages(conversationId)
    override suspend fun summary(conversationId: Long) = dao.getKitchenSummary(conversationId)?.let { KitchenSummary(it.text, it.coversUpToMessageId) }
    override suspend fun saveSummary(conversationId: Long, s: KitchenSummary, nowMs: Long) = dao.upsertKitchenSummary(KitchenSummaryEntity(conversationId, s.text, s.coversUpToMessageId, nowMs))
    override suspend fun deleteSummary(conversationId: Long) = dao.deleteKitchenSummary(conversationId)
    override suspend fun draft(conversationId: Long): KitchenDraft? = dao.getKitchenDraft(conversationId)?.let {
        KitchenDraft(it.name, IngredientsJson.decode(it.ingredientsJson).orEmpty(), it.cookedWeightG, it.portions, com.bioos.domain.dishes.RecipeMetaCodec.decodeSteps(it.steps),
            com.bioos.domain.kitchen.DraftOptionsJson.decode(it.optionsJson), com.bioos.domain.kitchen.DraftOptionsJson.decodePending(it.optionsJson))
    }
    override suspend fun saveDraft(conversationId: Long, d: KitchenDraft, nowMs: Long) =
        dao.upsertKitchenDraft(KitchenDraftEntity(conversationId, d.name, IngredientsJson.encode(d.ingredients), d.cookedWeightG, d.portions, nowMs, com.bioos.domain.dishes.RecipeMetaCodec.encodeSteps(d.steps),
            com.bioos.domain.kitchen.DraftOptionsJson.encode(d.options, d.pendingQuantities)))
}

/**
 * Rozmowy „Kuchni Live”. Wszystko, co potrzebne do wznowienia po restarcie (wiadomości, streszczenie, szkic), żyje w bazie —
 * obiekt repozytorium nie trzyma stanu. Zapisujemy wyłącznie tekst, nigdy dźwięk.
 */
class KitchenRepository(private val store: KitchenStore, private val clock: () -> Long = System::currentTimeMillis) {
    fun observeConversations(): Flow<List<Conversation>> = store.observeConversations()
    fun observeMessages(conversationId: Long): Flow<List<ChatMessage>> = store.observeMessages(conversationId)

    suspend fun newConversation(): Long {
        val now = clock()
        return store.insertConversation(Conversation(0, ConversationTitle.DEFAULT, now, now, ConversationStatus.ACTIVE))
    }

    /** Rozmowa powiązana z przepisem: tytuł „Przepis: …” zostaje (pierwsza wiadomość go nie zmienia). */
    suspend fun newRecipeConversation(recipeId: Long, recipeName: String): Long {
        val now = clock()
        return store.insertConversation(Conversation(0, "Przepis: ${recipeName.trim().take(60)}", now, now, ConversationStatus.ACTIVE, recipeId))
    }

    /** Rozmowy o danym przepisie, od najnowszej aktywności. */
    suspend fun conversationsForRecipe(recipeId: Long): List<Conversation> =
        store.observeConversations().first().filter { it.recipeId == recipeId }.sortedByDescending { it.updatedAtMs }

    /** Dopisuje wiadomość. Pierwsza wiadomość użytkownika nadaje rozmowie tytuł automatycznie. */
    suspend fun append(conversationId: Long, role: ChatRole, text: String, detailsJson: String? = null, retitle: Boolean = false): Long? {
        com.bioos.domain.voice.checkVoiceTurn(conversationId)
        val conv = store.conversation(conversationId) ?: return null
        val now = clock()
        com.bioos.domain.voice.checkVoiceTurn(conversationId)
        val id = store.insertMessage(ChatMessage(0, conversationId, role, text, now, detailsJson))
        val doRetitle = retitle && role == ChatRole.USER && conv.title == ConversationTitle.DEFAULT   // decyzja 109: tytuł NIE powstaje automatycznie z pierwszej wypowiedzi (ani z mowy, ani z pisania) — tylko jawnie (nazwa szkicu)
        store.updateConversation(conv.copy(updatedAtMs = now, title = if (doRetitle) ConversationTitle.from(text) else conv.title))
        return id
    }

    suspend fun conversation(id: Long) = store.conversation(id)
    suspend fun updateConversation(c: Conversation) = store.updateConversation(c)
    suspend fun messages(conversationId: Long) = store.messages(conversationId)
    suspend fun summary(conversationId: Long) = store.summary(conversationId)
    suspend fun saveSummary(conversationId: Long, s: KitchenSummary) = store.saveSummary(conversationId, s, clock())
    suspend fun draft(conversationId: Long): KitchenDraft = store.draft(conversationId) ?: KitchenDraft()
    // Historia cofania jest sesyjna. Wersja wykrywa też usunięcie i odtworzenie identycznej linii.
    internal data class Snapshot(val draft: KitchenDraft, val version: Long)
    private val draftLock = Mutex()
    private val versions = mutableMapOf<Long, Long>()

    internal suspend fun snapshot(id: Long) = draftLock.withLock {
        Snapshot(draft(id), versions[id] ?: 0L)
    }

    private suspend fun writeDraft(id: Long, value: KitchenDraft) {
        com.bioos.domain.voice.checkVoiceTurn(id)
        store.saveDraft(id, value, clock())
        versions[id] = (versions[id] ?: 0L) + 1
    }

    suspend fun saveDraft(conversationId: Long, d: KitchenDraft) = draftLock.withLock {
        writeDraft(conversationId, d)
    }

    internal suspend fun restoreIfUnchanged(id: Long, expected: Snapshot, restore: KitchenDraft): Snapshot? =
        draftLock.withLock {
            if (versions[id] != expected.version || store.draft(id) != expected.draft) return@withLock null
            writeDraft(id, restore)
            Snapshot(restore, versions.getValue(id))
        }

    /** Usuwa rozmowę razem z transkryptami, streszczeniem i szkicem. */
    suspend fun deleteConversation(id: Long) = store.deleteConversation(id)

    /**
     * Usuwa PUSTE rozmowy („Nowa rozmowa” bez żadnej wiadomości): bez wiadomości, bez treści szkicu (nazwa, składniki, kroki) i niepowiązane z przepisem.
     * Rozmowa z jakąkolwiek treścią nigdy nie jest usuwana. [minAgeMs] = minimalny wiek od ostatniej aktywności (0 = od razu, np. przy wyjściu z ekranu; 24 h = sprzątanie na starcie).
     * @return liczba usuniętych rozmów.
     */
    suspend fun purgeEmpty(minAgeMs: Long = 0L, exceptId: Long? = null): Int {
        val now = clock()
        var removed = 0
        for (c in store.observeConversations().first()) {
            if (c.id == exceptId || c.recipeId != null || now - c.updatedAtMs < minAgeMs) continue
            if (store.messages(c.id).isNotEmpty()) continue
            val d = store.draft(c.id)
            if (d != null && (d.name.isNotBlank() || d.ingredients.isNotEmpty() || d.steps.isNotEmpty())) continue
            store.deleteConversation(c.id); removed++
        }
        return removed
    }

    /** Usuwa same transkrypty i streszczenie (rozmowa i szkic zostają). */
    suspend fun clearTranscript(conversationId: Long) {
        store.deleteMessages(conversationId)
        store.deleteSummary(conversationId)
    }
}
