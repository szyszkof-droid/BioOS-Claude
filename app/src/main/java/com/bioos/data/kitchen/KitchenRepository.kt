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
        KitchenDraft(it.name, IngredientsJson.decode(it.ingredientsJson).orEmpty(), it.cookedWeightG, it.portions, com.bioos.domain.dishes.RecipeMetaCodec.decodeSteps(it.steps))
    }
    override suspend fun saveDraft(conversationId: Long, d: KitchenDraft, nowMs: Long) =
        dao.upsertKitchenDraft(KitchenDraftEntity(conversationId, d.name, IngredientsJson.encode(d.ingredients), d.cookedWeightG, d.portions, nowMs, com.bioos.domain.dishes.RecipeMetaCodec.encodeSteps(d.steps)))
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
    suspend fun append(conversationId: Long, role: ChatRole, text: String, detailsJson: String? = null): Long? {
        val conv = store.conversation(conversationId) ?: return null
        val now = clock()
        val id = store.insertMessage(ChatMessage(0, conversationId, role, text, now, detailsJson))
        val retitle = role == ChatRole.USER && conv.title == ConversationTitle.DEFAULT
        store.updateConversation(conv.copy(updatedAtMs = now, title = if (retitle) ConversationTitle.from(text) else conv.title))
        return id
    }

    suspend fun conversation(id: Long) = store.conversation(id)
    suspend fun updateConversation(c: Conversation) = store.updateConversation(c)
    suspend fun messages(conversationId: Long) = store.messages(conversationId)
    suspend fun summary(conversationId: Long) = store.summary(conversationId)
    suspend fun saveSummary(conversationId: Long, s: KitchenSummary) = store.saveSummary(conversationId, s, clock())
    suspend fun draft(conversationId: Long): KitchenDraft = store.draft(conversationId) ?: KitchenDraft()
    suspend fun saveDraft(conversationId: Long, d: KitchenDraft) = store.saveDraft(conversationId, d, clock())

    /** Usuwa rozmowę razem z transkryptami, streszczeniem i szkicem. */
    suspend fun deleteConversation(id: Long) = store.deleteConversation(id)

    /** Usuwa same transkrypty i streszczenie (rozmowa i szkic zostają). */
    suspend fun clearTranscript(conversationId: Long) {
        store.deleteMessages(conversationId)
        store.deleteSummary(conversationId)
    }
}
