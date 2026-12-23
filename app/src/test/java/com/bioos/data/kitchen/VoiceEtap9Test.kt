package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.data.products.ProductStore
import com.bioos.data.products.ProductRepository
import kotlinx.coroutines.flow.flowOf
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CompletableDeferred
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


/** Etap 9, GPT i Debug. Sterowane STT i LLM, bez sieci, mikrofonu i plików. */
class VoiceEtap9Test {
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

        suspend fun finishDuringStt(result: SttResult, discard: Boolean) {
            val release = CompletableDeferred<Unit>()
            duringStt = { release.await() }
            response = result
            cap.segment()
            assertTrue(listener.state.value.processing)
            assertFalse(listener.state.value.speaking)
            assertEquals(1, sttCalls)
            if (discard) listener.discard() else listener.stop()
            release.complete(Unit)
            withTimeout(5000) { listener.state.first { !it.busy } }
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

    private class Local(private val row: ProductData) : ProductStore {
        override fun observeAll() = flowOf(listOf(row))
        override suspend fun byBarcode(code: String) = row.takeIf { it.barcode == code }
        override suspend fun get(id: Long) = row.takeIf { it.id == id }
        override suspend fun insert(product: ProductData, nowMs: Long): Long = error("Zapis w podglądzie")
        override suspend fun update(product: ProductData, nowMs: Long): Unit = error("Zmiana w podglądzie")
        override suspend fun delete(id: Long): Unit = error("Usunięcie w podglądzie")
    }
    private class TestCatalog : Kit.FakeCatalog() {
        var onSearch: () -> Unit = {}
        val estimator = FakeLlm()
        private val store = Local(Kit.catalogProducts().first())
        private val adapter = RoomProductCatalog(store, ProductRepository(store, { error("Internet") }), estimator = estimator)
        override suspend fun estimateAi(name: String) = adapter.estimateAi(name)
        override suspend fun searchOnline(query: String): com.bioos.domain.kitchen.OnlineLookup {
            onSearch()
            return super.searchOnline(query)
        }
    }

    private class Store : ClipQueueStore {
        private val clips = linkedMapOf<Long, StoredClip>()
        override fun save(id: Long, clip: AudioClip) {
            clips[id] = StoredClip(id, clip, System.currentTimeMillis())
        }
        override fun delete(id: Long) { clips.remove(id) }
        override fun loadAll() = clips.values.toList()
        override fun purgeStale(maxAgeMs: Long) = 0
    }

    @Test fun discardBlocksLateRemoval() = chat {
        val original = seedRice()
        finishDuringStt(SttResult.Ok("usuń ryż"), discard = true)
        assertEquals(original, repo.draft(id))
        assertTrue(clipStore.loadAll().isEmpty())
    }

    @Test fun discardBlocksLateAddition() = chat {
        val original = seedRice()
        finishDuringStt(SttResult.Ok("100 g ryżu"), discard = true)
        assertEquals(original, repo.draft(id))
        assertTrue(clipStore.loadAll().isEmpty())
    }

    @Test fun discardPreventsRetryAndRecovery() = chat {
        finishDuringStt(SttResult.Failed(SttFailure.NETWORK, "test"), discard = true)
        assertEquals("Próby STT oraz pozostałe klipy", 1 to 0, sttCalls to clipStore.loadAll().size)
    }

    @Test fun stopProcessesAlreadyRecordedSpeech() = chat {
        seedRice()
        finishDuringStt(SttResult.Ok("100 g ryżu"), discard = false)
        assertEquals(listOf(50.0, 100.0), repo.draft(id).ingredients.map { it.grams })
        assertTrue(clipStore.loadAll().isEmpty())
    }

    @Test fun failedClipCannotMutateDifferentConversation() = chat {
        val firstId = id
        val original = seedRice()
        finishDuringStt(SttResult.Failed(SttFailure.NETWORK, "test"), discard = false)
        assertEquals(1, clipStore.loadAll().size)
        id = repo.newConversation()
        assertNotEquals(firstId, id)
        repo.saveDraft(id, original)
        response = SttResult.Ok("usuń ryż")
        start()
        withTimeout(5000) { listener.state.first { !it.busy } }
        assertEquals("Szkic B po starcie", original, repo.draft(id))
    }

    private fun estimate(revoke: Boolean) {
        val cat = TestCatalog()
        chat(Chat(cat, VoiceTerms(myWords = listOf("pitaję")))) {
            cat.online = true
            cat.onSearch = { if (revoke) listener.setChatEnabled(false) }
            listener.setChatEnabled(true)
            cat.estimator.reply("{}")
            llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"pitaja","gramy":100}}],"ignored":[]}""")
            listen(SttResult.Ok("dodaj pitaję"))
            assertEquals(1, llm.chatCalls.size)
            assertEquals(listOf("pitaja"), cat.searched)
            assertEquals(!revoke, listener.state.value.chatEnabled)
            assertEquals(if (revoke) 0 else 1, cat.estimator.calls.size)
        }
    }

    @Test fun revokingDuringSearchBlocksNewEstimate() = estimate(true)
    @Test fun validConsentAllowsEstimate() = estimate(false)

    @Test fun reviewedEggsRemainUndoable() = chat(Chat(words = VoiceTerms())) {
        val original = repo.draft(id)
        listen(SttResult.Ok("2 jajka"))
        assertEquals("2 jajka", ui.state.value.voiceReview?.text)
        ui.sendVoiceReview()
        ui.join()
        assertEquals(110.0, repo.draft(id).ingredients.single().grams, 0.001)
        listener.undoLast()
        withTimeout(5000) { listener.state.first { it.items.isEmpty() } }
        assertEquals(original, repo.draft(id))
    }
}
