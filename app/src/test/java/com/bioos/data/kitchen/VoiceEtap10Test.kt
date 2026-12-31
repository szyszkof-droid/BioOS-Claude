package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

import com.bioos.domain.voice.*
import com.bioos.domain.voice.KitchenSession as ListeningSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout


/** Etap 10, GPT i Debug. Sterowane STT i LLM, bez sieci, mikrofonu i plików. */
class VoiceEtap10Test {
    private class Chat(
        val catalog: Kit.FakeCatalog = Kit.FakeCatalog(),
        val words: VoiceTerms = VoiceTerms(names = catalog.products.map { it.name }),
        val clipStore: Store = Store()
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val llm = FakeLlm()
        val writer = Kit.FakeWriter()
        val repo = KitchenRepository(FakeKitchenStore())
        var id = 0L
        lateinit var ui: KitchenChatController
        lateinit var brain: KitchenBrain
        var now = 0L
        var spokenAt = System.currentTimeMillis() + 5000
        var response: SttResult = SttResult.Empty
        var sttCalls = 0
        var duringStt: suspend () -> Unit = {}
        val cap = Capture()
        lateinit var listener: ListeningSession

        suspend fun start() {
            if (id == 0L) {
                id = repo.newConversation()
                repo.saveDraft(id, KitchenDraft(portions = 2))
            }
            brain = KitchenBrain(llm, repo, { n ->
                val drafts = RepoDraftStore(repo, n)
                val tools = DefaultKitchenToolExecutor(catalog, drafts, writer, Kit.FakeDiary()) { emptyList() }
                KitchenSession(n, tools, drafts, catalog)
            }, { emptyList() }, bgScope = scope)
            ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope,
                voiceTerms = { words })
            ui.join()
            listener = ListeningSession(scope, cap, { sttCalls++; duringStt(); response },
                ui.voicePort(),
                object : Haptics { override fun tick() = Unit }, { VadParams() to CaptureSource.MIC },
                { SessionConfig() }, { now }, knownProduct = { ui.knownWordPredicate() }, wallMs = { spokenAt },
                store = clipStore, isDictation = { com.bioos.BuildConfig.BUILD_TYPE == "gpt" && brain.isDictation(it) })
            listener.start()
        }

        suspend fun listen(result: SttResult): KitchenDraft {
            val before = sttCalls
            response = result
            cap.segment()
            withTimeout(5000) { listener.state.first { !it.busy } }
            assertTrue(sttCalls > before)
            return repo.draft(id)
        }


        suspend fun seedRice(): KitchenDraft {
            ui.send("50 g ryżu", askAi = false)
            ui.join()
            val draft = repo.draft(id)
            assertEquals(50.0, draft.ingredients.single().grams, 0.001)
            return draft
        }

    }

    private fun chat(chat: Chat = Chat(), block: suspend Chat.() -> Unit) {
        runBlocking {
            try {
                chat.start()
                chat.block()
                assertTrue(chat.writer.meals.isEmpty() && chat.writer.dishes.isEmpty())
            } finally {
                chat.scope.cancel()
            }
        }
    }

    private class Capture : MicCapture {
        lateinit var emit: (CaptureEvent) -> Unit
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit) =
            startSegments(vad, source, onEvent)
        override fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? {
            emit = onEvent
            return null
        }
        override fun stop() = Unit
        override fun takeClip(): AudioClip? = null
        override fun stopAndTake(): AudioClip? = null
        fun segment() {
            emit(CaptureEvent.SpeechStarted)
            emit(CaptureEvent.Segment(VoiceEngineTest.loud(1200)))
            emit(CaptureEvent.SpeechEnded(EndReason.SILENCE))
        }
    }

    private class Store : ClipQueueStore {
        private val clips = linkedMapOf<Pair<Long?, Long>, StoredClip>()
        override fun save(id: Long, clip: AudioClip, conversationId: Long?) {
            clips[conversationId to id] = StoredClip(id, clip, System.currentTimeMillis(), conversationId)
        }
        override fun delete(id: Long, conversationId: Long?) { clips.remove(conversationId to id) }
        override fun loadAll() = clips.values.toList()
        override fun purgeStale(maxAgeMs: Long) = 0
    }

    /** Użytkownik naciska przycisk dopiero PO dwóch nieudanych próbach. */
    private suspend fun Chat.failAndDrain() {
        listen(SttResult.Failed(SttFailure.NETWORK, "test"))
        assertEquals(2, sttCalls)
        assertFalse(listener.state.value.busy)
        assertEquals(SessionPhase.LISTENING, listener.state.value.phase)
        assertEquals(1, clipStore.loadAll().count { it.conversationId == id })
    }

    @Test fun discardAfterRetriesPurgesOnlyOwnFailure() = chat {
        failAndDrain()
        val secondId = repo.newConversation()
        val failed = clipStore.loadAll().single()
        clipStore.save(failed.id, failed.clip, secondId)
        listener.discard()
        assertTrue(listener.state.value.finished)
        assertEquals(listOf(secondId), clipStore.loadAll().map { it.conversationId })
    }

    @Test fun discardedFailureCannotRemoveRiceOnRestart() = chat {
        val rice = seedRice()
        failAndDrain()
        listener.discard()
        response = SttResult.Ok("usuń ryż")
        start()
        withTimeout(5000) { listener.state.first { !it.busy } }
        assertEquals("Szkic po wznowieniu. Liczba wywołań STT $sttCalls", rice, repo.draft(id))
        assertEquals(2, sttCalls)
    }

    @Test fun stopPreservesOwnFailureForRetry() = chat {
        seedRice()
        failAndDrain()
        listener.stop()
        response = SttResult.Ok("usuń ryż")
        start()
        withTimeout(5000) { listener.state.first { !it.busy } }
        assertEquals(3, sttCalls)
        assertTrue(repo.draft(id).ingredients.isEmpty())
        assertTrue(clipStore.loadAll().isEmpty())
    }

    private fun confirmAfterEnd(discard: Boolean) = chat {
        listen(SttResult.Ok("gdzie są kluczyki"))
        val seq = listener.state.value.unsure.single().seq
        if (discard) listener.discard() else listener.stop()
        // Karta mogła zostać ukryta albo użytkownik zdążył kliknąć jej poprzedni widok.
        listener.addAnyway(seq)
        if (listener.state.value.processing) withTimeout(5000) { listener.state.first { !it.busy } }
        assertTrue("Kolejka bez aktywnego zadania, queued=${listener.state.value.queued}", listener.state.value.finished)
        listener.start()
        assertEquals(SessionPhase.LISTENING, listener.state.value.phase)
    }

    @Test fun confirmationAfterDiscardCannotBlockNextSession() = confirmAfterEnd(discard = true)
    @Test fun confirmationAfterStopCannotBlockNextSession() = confirmAfterEnd(discard = false)
}
