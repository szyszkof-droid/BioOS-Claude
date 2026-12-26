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


/** Etap 11. Stanowisko z VoiceEtap10Test, nowe próby GPT i Debug. Sterowane STT i LLM, bez sieci, mikrofonu i plików. */
class VoiceEtap11Test {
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
            newListener()
        }

        // Host po Stop tworzy nowy obiekt, może przy tym zachować kontroler rozmowy.
        fun newListener() {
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
        var denyDelete = false
        var ageMs = 0L
        private val clips = linkedMapOf<Pair<Long?, Long>, StoredClip>()
        override fun save(id: Long, clip: AudioClip, conversationId: Long?) {
            clips[conversationId to id] = StoredClip(id, clip, System.currentTimeMillis() - ageMs, conversationId)
        }
        override fun delete(id: Long, conversationId: Long?) {
            if (denyDelete) throw java.io.IOException("Test awarii usuwania pliku")
            clips.remove(conversationId to id)
        }
        override fun loadAll() = clips.values.toList()
        override fun purgeStale(maxAgeMs: Long): Int {
            if (denyDelete) return 0 // ClipQueueFiles, gdy file.delete() zwraca false.
            val old = clips.filterValues { System.currentTimeMillis() - it.savedAtMs > maxAgeMs }
            old.keys.forEach { clips.remove(it) }
            return old.size
        }
    }

    /** Użytkownik naciska przycisk dopiero PO dwóch nieudanych próbach. */
    private suspend fun Chat.failAndDrain() {
        listen(SttResult.Failed(SttFailure.NETWORK, "test"))
        assertEquals(2, sttCalls)
        assertFalse(listener.state.value.busy)
        assertEquals(SessionPhase.LISTENING, listener.state.value.phase)
        assertEquals(1, clipStore.loadAll().count { it.conversationId == id })
    }

    private suspend fun Chat.settle() {
        withTimeout(5000) { listener.state.first { !it.busy } }
        ui.join()
    }

    private fun pitaya() = Chat(words = VoiceTerms(myWords = listOf("pitaję")))

    @Test fun consentGivenMidSpeechOnlyAppliesToNextUtterance() = chat(pitaya()) {
        response = SttResult.Ok("dodaj pitaję")
        llm.reply("""{"reply":"Proszę podać ilość.","actions":[],"ignored":[]}""")
        cap.emit(CaptureEvent.SpeechStarted)
        listener.setChatEnabled(true)
        cap.emit(CaptureEvent.Segment(VoiceEngineTest.loud(1200)))
        cap.emit(CaptureEvent.SpeechEnded(EndReason.SILENCE))
        settle()
        assertEquals(1, sttCalls)
        assertTrue(llm.calls.isEmpty())
        listen(response)
        assertEquals(1, llm.chatCalls.size)
    }

    @Test fun revokeAndGrantAgainWhileRecognizingDoesNotAuthorizeEarlierSpeech() = chat(pitaya()) {
        listener.setChatEnabled(true)
        duringStt = { listener.setChatEnabled(false); listener.setChatEnabled(true) }
        listen(SttResult.Ok("dodaj pitaję"))
        assertTrue(listener.state.value.chatEnabled)
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun failedClipThenCurrentAndQueuedDiscardIsConversationScoped() = chat {
        val rice = seedRice()
        failAndDrain()
        val b = repo.newConversation()
        val failed = clipStore.loadAll().single()
        clipStore.save(failed.id, failed.clip, b)
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        duringStt = { release.await() }
        response = SttResult.Ok("usuń ryż")
        repeat(2) { cap.segment() }
        assertEquals(2, listener.pendingCount)
        assertEquals(3, clipStore.loadAll().count { it.conversationId == id })
        listener.discard()
        release.complete(Unit)
        assertEquals(listOf(b), clipStore.loadAll().map { it.conversationId })
        newListener()
        settle()
        assertEquals(3, sttCalls)
        assertEquals(rice, repo.draft(id))
    }

    @Test fun wrongConversationCannotConsumeCorrectUndo() = chat {
        listen(SttResult.Ok("100 g ryżu"))
        val b = repo.newConversation()
        listener.undoLast(b)
        assertEquals(listOf(100.0), repo.draft(id).ingredients.map { it.grams })
        assertTrue(repo.draft(b).ingredients.isEmpty())
        listener.undoLast(id)
        withTimeout(5000) { listener.state.first { it.items.isEmpty() } }
        assertTrue(repo.draft(id).ingredients.isEmpty())
    }

    @Test fun discardReportsFailedDeletionAndCanRetry() = chat {
        failAndDrain()
        clipStore.denyDelete = true
        listener.discard()
        assertTrue(listener.state.value.noticeIsError)
        assertEquals(1, clipStore.loadAll().size)
        clipStore.denyDelete = false
        listener.discard()
        assertTrue(clipStore.loadAll().isEmpty())
    }

    @Test fun discardedReviewCannotWriteEvenIfCallbackArrivesBeforeRecomposition() = chat(Chat(words = VoiceTerms())) {
        listen(SttResult.Ok("2 jajka"))
        assertEquals("2 jajka", ui.state.value.voiceReview?.text)
        val lateSend = ui.reviewActions().send
        listener.discard()
        lateSend()
        settle()
        assertNull(ui.state.value.voiceReview)
        assertTrue(repo.draft(id).ingredients.isEmpty())
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun discardRemovesDeadReviewFromUiWithoutAnotherClick() = chat(Chat(words = VoiceTerms())) {
        listen(SttResult.Ok("2 jajka"))
        assertEquals("2 jajka", ui.state.value.voiceReview?.text)
        listener.discard()
        settle()
        assertTrue(listener.state.value.finished)
        assertNull("Po odrzuceniu nadal widać kartę bez działającej akcji Wyślij", ui.state.value.voiceReview)
    }

    @Test fun lateSendBoundToFirstReviewMustNotAcceptNextCard() = chat(Chat(words = VoiceTerms())) {
        listen(SttResult.Ok("2 jajka"))
        listen(SttResult.Ok("75 g majonezu"))
        assertEquals("2 jajka", ui.state.value.voiceReview?.text)
        // Dokładnie to powiązanie stosuje VoiceReviewCard. Symulacja starego callbacku.
        val lateSend = ui.reviewActions().send
        ui.dismissVoiceReview()
        assertEquals("75 g majonezu", ui.state.value.voiceReview?.text)
        lateSend()
        settle()
        assertEquals("Wysłano inną kartę", emptyList<Double>(), repo.draft(id).ingredients.map { it.grams })
        assertEquals("75 g majonezu", ui.state.value.voiceReview?.text)
    }

    @Test fun reviewAcceptedInNewSessionMustBeUndoableOrExplicitlyExpired() = chat(Chat(words = VoiceTerms())) {
        listen(SttResult.Ok("2 jajka"))
        assertEquals("2 jajka", ui.state.value.voiceReview?.text)
        val first = listener
        first.stop()
        newListener()
        assertNotSame(first, listener)
        ui.sendVoiceReview()
        settle()
        assertTrue(llm.calls.isEmpty())
        if (repo.draft(id).ingredients.isNotEmpty()) {
            assertEquals(110.0, repo.draft(id).ingredients.single().grams, 0.001)
            listener.undoLast(id)
            withTimeout(5000) { listener.state.first { it.items.isEmpty() } }
            assertTrue("Wpis z poprzedniej karty nie jest objęty Cofnij aktywnej sesji", repo.draft(id).ingredients.isEmpty())
        } else {
            assertNull(ui.state.value.voiceReview)
        }
    }

    @Test fun consumedClipMustNotBeAppliedTwiceWhenFileRemovalFails() = chat {
        clipStore.denyDelete = true
        listen(SttResult.Ok("100 g ryżu"))
        assertEquals(listOf(100.0), repo.draft(id).ingredients.map { it.grams })
        listener.stop()
        clipStore.denyDelete = false
        start()
        settle()
        assertEquals("Powtórne dodanie po awarii usuwania klipu, STT=$sttCalls",
            listOf(100.0), repo.draft(id).ingredients.map { it.grams })
    }

    @Test fun expiredClipMustNotRunWhenPurgeCannotDeleteFile() = chat {
        val rice = seedRice()
        listener.stop()
        clipStore.ageMs = 25L * 3_600_000L
        clipStore.save(1L, VoiceEngineTest.loud(1200), id)
        clipStore.denyDelete = true
        response = SttResult.Ok("usuń ryż")
        start()
        settle()
        assertEquals("Klip starszy niż 24 godziny. Wywołania STT=$sttCalls", rice, repo.draft(id))
        assertEquals(0, sttCalls)
    }

    // „Ponów” po ręcznym wyłączeniu AI to inna akcja niż ponowna zgoda.
    @Test fun genericRetryAfterExplicitRevocationMustNotResendVoiceHistoryToAi() = chat(pitaya()) {
        listener.setChatEnabled(true)
        llm.fail()
        listen(SttResult.Ok("dodaj pitaję"))
        assertEquals(1, llm.chatCalls.size)
        assertEquals(ErrorKind.NETWORK, ui.state.value.error?.kind)
        listener.setChatEnabled(false)
        assertFalse(listener.state.value.chatEnabled)
        if (ui.state.value.canRetry) {
            llm.reply("""{"reply":"Ile?","actions":[],"ignored":[]}""")
            ui.retry()
            settle()
        }
        assertEquals("Zwykłe Ponów wywołało model po wyłączeniu AI", 1, llm.chatCalls.size)
    }
}
