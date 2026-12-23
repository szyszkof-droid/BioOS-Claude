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
        override fun save(id: Long, clip: AudioClip, conversationId: Long?) {
            clips[id] = StoredClip(id, clip, System.currentTimeMillis(), conversationId)
        }
        override fun delete(id: Long, conversationId: Long?) { clips.remove(id) }
        override fun loadAll() = clips.values.toList()
        override fun purgeStale(maxAgeMs: Long) = 0
    }

    @Test fun controlDiscardAfterCaptureBeforeStt() = chat {
        val original = seedRice()
        val late = cap.emit
        listener.discard()
        listener.start()
        response = SttResult.Ok("usuń ryż")
        late(CaptureEvent.Segment(VoiceEngineTest.loud(1200)))
        assertEquals(0, sttCalls)
        assertEquals(original, repo.draft(id))
    }

    @Test fun controlDiscardCurrentAndQueuedBeforeRetry() = chat {
        val release = CompletableDeferred<Unit>()
        duringStt = { release.await() }
        response = SttResult.Failed(SttFailure.NETWORK, "test")
        repeat(3) { cap.segment() }
        assertEquals(3, listener.pendingCount)
        listener.discard()
        release.complete(Unit)
        assertEquals(0, listener.pendingCount)
        assertEquals(1, sttCalls)
        assertTrue(clipStore.loadAll().isEmpty())
    }

    @Test fun controlDiscardDuringModelResponse() = chat(Chat(words = VoiceTerms(myWords = listOf("pitaję")))) {
        val original = seedRice()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        listener.setChatEnabled(true)
        llm.custom { _, _ ->
            entered.complete(Unit)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { release.await() }
            Result.success("""{"reply":"Usuwam.","actions":[{"tool":"usun_skladnik","args":{"skladnik":"ryż"}}],"ignored":[]}""")
        }
        response = SttResult.Ok("dodaj pitaję")
        cap.segment()
        withTimeout(5000) { entered.await() }
        listener.discard()
        release.complete(Unit)
        withTimeout(5000) { ui.state.first { !it.busy } }
        assertEquals(original, repo.draft(id))
        assertTrue(clipStore.loadAll().isEmpty())
        assertEquals(1, llm.calls.size)
    }

    @Test fun controlRecoveryOnlyInOriginalConversation() = chat {
        val first = id
        val rice = seedRice()
        finishDuringStt(SttResult.Failed(SttFailure.NETWORK, "test"), discard = false)
        val before = sttCalls
        id = repo.newConversation()
        repo.saveDraft(id, rice)
        response = SttResult.Ok("usuń ryż")
        start()
        assertEquals(before, sttCalls)
        assertEquals(rice, repo.draft(id))
        listener.stop()
        id = first
        start()
        withTimeout(5000) { listener.state.first { !it.busy } }
        assertEquals(before + 1, sttCalls)
        assertTrue(repo.draft(first).ingredients.isEmpty())
        assertTrue(clipStore.loadAll().isEmpty())
    }

    @Test fun controlUnownedClipIsNeverExecutedByController() = chat {
        val original = seedRice()
        listener.stop()
        clipStore.save(1L, VoiceEngineTest.loud(1200))
        response = SttResult.Ok("usuń ryż")
        start()
        assertEquals(0, sttCalls)
        assertEquals(original, repo.draft(id))
    }

    @Test fun controlNewConsentCannotAuthorizePreviousSearch() {
        val cat = TestCatalog()
        chat(Chat(cat, VoiceTerms(myWords = listOf("pitaję")))) {
            cat.online = true
            cat.onSearch = { listener.setChatEnabled(false); listener.setChatEnabled(true) }
            listener.setChatEnabled(true)
            llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"pitaja","gramy":100}}],"ignored":[]}""")
            listen(SttResult.Ok("dodaj pitaję"))
            assertTrue(listener.state.value.chatEnabled)
            assertEquals(1, llm.calls.size)
            assertEquals(listOf("pitaja"), cat.searched)
            assertTrue(cat.estimator.calls.isEmpty())
        }
    }

    @Test fun controlChatDoesNotForwardOtherConversationHistory() = chat(Chat(words = VoiceTerms(myWords = listOf("pitaję")))) {
        repo.append(repo.newConversation(), com.bioos.domain.kitchen.ChatRole.USER, "marker-poprzedniej-rozmowy")
        listener.setChatEnabled(true)
        llm.reply("""{"reply":"Podaj ilość.","actions":[],"ignored":[]}""")
        listen(SttResult.Ok("dodaj pitaję"))
        assertTrue(llm.chatCalls.single().second.contains("pitaję"))
        assertFalse(llm.calls.any { it.second.contains("marker-poprzedniej-rozmowy") })
    }

    @Test fun controlMultipleReviewCardsKeepOrderAndManualChange() = chat(Chat(words = VoiceTerms())) {
        listen(SttResult.Ok("2 jajka"))
        listen(SttResult.Ok("75 g majonezu"))
        assertEquals("2 jajka", ui.state.value.voiceReview?.text)
        ui.sendVoiceReview()
        ui.join()
        assertEquals("75 g majonezu", ui.state.value.voiceReview?.text)
        ui.sendVoiceReview()
        ui.join()
        assertEquals(listOf(110.0, 75.0), repo.draft(id).ingredients.map { it.grams })
        ui.setAmount(2, 85.0, null)
        listener.undoLast()
        withTimeout(5000) { listener.state.first { it.items.isEmpty() } }
        assertEquals(listOf(110.0, 85.0), repo.draft(id).ingredients.map { it.grams })
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun controlDismissReviewAdvancesWithoutAdding() = chat(Chat(words = VoiceTerms())) {
        for (text in listOf("100 g kurczaka", "100 g łososia")) {
            listen(SttResult.Ok(text))
            // Debug najpierw zatrzymuje nazwę spoza małego katalogu na bramce mowy.
            listener.state.value.unsure.singleOrNull()?.let { held ->
                assertEquals(text, held.text)
                listener.addAnyway(held.seq)
                withTimeout(5000) { listener.state.first { !it.busy } }
            }
        }
        assertEquals("100 g kurczaka", ui.state.value.voiceReview?.text)
        ui.dismissVoiceReview()
        assertEquals("100 g łososia", ui.state.value.voiceReview?.text)
        ui.dismissVoiceReview()
        assertNull(ui.state.value.voiceReview)
        assertTrue(repo.draft(id).ingredients.isEmpty())
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun controlDiscardDuringToolExecution() {
        val cat = TestCatalog()
        chat(Chat(cat, VoiceTerms(myWords = listOf("pitaję")))) {
            val original = seedRice()
            cat.online = true
            cat.onSearch = { listener.discard() }
            listener.setChatEnabled(true)
            llm.reply("""{"reply":"Dodaję.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"pitaja","gramy":100}}],"ignored":[]}""")
            listen(SttResult.Ok("dodaj pitaję"))
            withTimeout(5000) { ui.state.first { !it.busy } }
            assertEquals(listOf("pitaja"), cat.searched)
            assertEquals(original, repo.draft(id))
            assertTrue(cat.estimator.calls.isEmpty())
            assertTrue(clipStore.loadAll().isEmpty())
            assertEquals(1, llm.calls.size)
        }
    }

    @Test fun controlIndexedVariantsStaySelectableDespiteCommunityHit() {
        val choices = Kit.catalogProducts().filter { it.name.startsWith("Mleko") }
        val cat = object : Kit.FakeCatalog(mutableListOf()) {
            override suspend fun previewShared(phrase: String) =
                com.bioos.domain.kitchen.SharedResolution.Choose(choices.map { it.copy(id = 0L) }, verifiedByIndex = true)
            override suspend fun resolveShared(phrase: String) = previewShared(phrase)
        }
        cat.communityFn = { listOf(choices.first().copy(id = 0L)) }
        chat(Chat(cat)) {
            ui.dictate("100 g mleka")
            ui.join()
            val item = ui.state.value.pending.single()
            assertEquals(choices.map { it.name }, item.options.map { it.name })
            ui.dictate("drugi")
            ui.join()
            assertEquals(choices.last().name, ui.state.value.evaluation!!.lines.single().product!!.name)
            assertEquals(100.0, repo.draft(id).ingredients.single().grams, 0.001)
            assertTrue(llm.calls.isEmpty())
        }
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
