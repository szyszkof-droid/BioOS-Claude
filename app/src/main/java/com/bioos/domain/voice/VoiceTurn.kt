package com.bioos.domain.voice

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Uprawnienia jednej wypowiedzi. Pozostają widoczne również wewnątrz sekcji NonCancellable. */
internal class VoiceTurn(
    val owner: Long?,
    val active: () -> Boolean,
    val chatAllowed: () -> Boolean,
    val sessionId: Any? = null,
    val finishRecording: () -> Unit = {},
    val reviewed: (String, List<AddedRef>) -> Unit
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<VoiceTurn>

    fun checkOwner(conversationId: Long? = owner) {
        if (!active() || owner != conversationId) throw CancellationException("Wypowiedź nie należy już do aktywnej sesji.")
    }
}

internal suspend fun checkVoiceTurn() = currentCoroutineContext()[VoiceTurn]?.checkOwner()
internal suspend fun checkVoiceTurn(id: Long) = currentCoroutineContext()[VoiceTurn]?.checkOwner(id)
internal suspend fun voiceChatAllowed(): Boolean = currentCoroutineContext()[VoiceTurn]?.chatAllowed?.invoke() ?: true
