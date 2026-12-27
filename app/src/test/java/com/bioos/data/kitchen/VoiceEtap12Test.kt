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
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import com.bioos.data.voice.ClipQueueFiles
import com.bioos.domain.kitchen.ChatRole
import java.io.IOException

import com.bioos.domain.voice.*
import com.bioos.domain.voice.KitchenSession as ListeningSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout


/** Etap 12. Sterowane STT i LLM, rzeczywiste pliki WAV w TemporaryFolder. Bez sieci i mikrofonu. */
class VoiceEtap12Test {
    @get:Rule val folder = TemporaryFolder()

    private class Chat(
        val catalog: Kit.FakeCatalog = Kit.FakeCatalog(),
        val words: VoiceTerms = VoiceTerms(names = catalog.products.map { it.name }, myWords = listOf("pitaję")),
        var clipStore: ClipQueueStore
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
            listener = ListeningSession(scope, cap, { sttCalls++; response },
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


    }

    private fun chat(block: suspend Chat.() -> Unit) {
        runBlocking {
            val chat = Chat(clipStore = ClipQueueFiles(folder.newFolder()))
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

    private suspend fun Chat.settle() {
        withTimeout(5000) { listener.state.first { !it.busy } }
        ui.join()
    }

    private fun FakeLlm.ok() = reply("""{"reply":"Która odmiana?","actions":[],"ignored":[]}""")

    private suspend fun Chat.failedSpeech() {
        listener.setChatEnabled(true)
        llm.fail()
        listen(SttResult.Ok("dodaj pitaję"))
        assertEquals(1, llm.chatCalls.size)
        assertEquals(ErrorKind.NETWORK, ui.state.value.error?.kind)
        assertEquals(ChatRole.USER, repo.messages(id).last().role)
    }

    // Etap 10 zapisywał zarówno tekst, jak i mowę jako USER bez detailsJson.
    // Samo otwarcie nie odtwarza błędu UI. Bezpośrednie retry sprawdza zabezpieczenie kontrolera.
    @Test fun upgradeDoesNotAutomaticallyTransmitUnknownOrigin() = chat {
        repo.append(id, ChatRole.USER, "opowiedz o pitai")
        listener.stop()
        start()
        ui.refresh()
        assertTrue(llm.calls.isEmpty())
        assertNull(ui.state.value.error)
        assertEquals("opowiedz o pitai", ui.state.value.messages.last().text)
    }

    @Test fun legacyPendingMessageNeedsExplicitDecisionBeforeGenericRetry() = chat {
        repo.append(id, ChatRole.USER, "opowiedz o pitai")
        listener.stop()
        start()
        ui.refresh()
        assertFalse(listener.state.value.chatEnabled)
        llm.ok()
        ui.retry()
        settle()
        assertTrue("Po migracji brak oznaczenia źródła. Liczba wywołań modelu: ${llm.calls.size}", llm.calls.isEmpty())
    }

    @Test fun legacyIngredientInputRemainsLocalOnRetry() = chat {
        repo.append(id, ChatRole.USER, "73 g ryżu", """{"input":"ingredients"}""")
        brain.retryLast(id)
        assertTrue(llm.calls.isEmpty())
        assertEquals(listOf(73.0), repo.draft(id).ingredients.map { it.grams })
    }

    @Test fun currentTypedQuestionMayBeRetriedInSameController() = chat {
        llm.fail()
        ui.send("opowiedz o pitai", askAi = true)
        ui.join()
        assertEquals(1, llm.chatCalls.size)
        llm.ok()
        ui.retry()
        ui.join()
        assertEquals(2, llm.chatCalls.size)
    }

    @Test fun failedVoiceCanBeRetriedUnderSameConsentWithoutSecondStt() = chat {
        failedSpeech()
        llm.ok()
        ui.retry()
        settle()
        assertEquals(2, llm.chatCalls.size)
        assertEquals(1, sttCalls)
    }

    @Test fun successfulRetryMustRetireOriginalAudioBeforeStartingAnotherSession() = chat {
        failedSpeech()
        llm.ok()
        ui.retry()
        settle()
        assertEquals(2, llm.chatCalls.size)
        assertNull(ui.state.value.error)
        listener.stop()
        response = SttResult.Ok("100 g ryżu") // hipotetyczna inna transkrypcja ponowionego WAV
        start()
        settle()
        assertEquals("Po udanym Ponów ten sam klip ponownie przekazano do STT", 1, sttCalls)
        assertTrue(repo.draft(id).ingredients.isEmpty())
    }

    @Test fun reEnablingDoesNotRenewConsentForFailedVoice() = chat {
        failedSpeech()
        listener.setChatEnabled(false)
        listener.setChatEnabled(true)
        llm.ok()
        ui.retry()
        settle()
        assertEquals(1, llm.chatCalls.size)
    }

    @Test fun stoppedSessionDoesNotAuthorizeEarlierSpeechInAnotherSession() = chat {
        failedSpeech()
        listener.stop()
        response = SttResult.Failed(SttFailure.CONFIG, "test")
        newListener()
        settle()
        listener.setChatEnabled(true)
        llm.ok()
        ui.retry()
        settle()
        assertEquals(1, llm.chatCalls.size)
    }

    @Test fun refusedRetryPreservesLocalHistoryAndDoesNotTriggerSummary() = chat {
        failedSpeech()
        val previous = repo.messages(id)
        listener.setChatEnabled(false)
        ui.retry()
        settle()
        assertEquals(previous, repo.messages(id))
        assertEquals(1, llm.calls.size)
        assertNull(repo.summary(id))
    }

    @Test fun freshExplicitTypedChatDoesNotReceiveAnotherConversationsVoice() = chat {
        failedSpeech()
        listener.setChatEnabled(false)
        val other = repo.newConversation()
        llm.ok()
        brain.send(other, "opowiedz o fasoli")
        assertEquals(2, llm.chatCalls.size)
        assertFalse(llm.chatCalls.last().second.contains("pitaję", ignoreCase = true))
    }

    @Test fun bothMarkAndDeleteFailingMustNotDuplicateAnAppliedSegment() = chat {
        listener.stop()
        val real = clipStore
        clipStore = object : ClipQueueStore by real {
            override fun markConsumed(id: Long, conversationId: Long?) { throw IOException("rename") }
            override fun delete(id: Long, conversationId: Long?) { throw IOException("delete") }
        }
        newListener()
        listen(SttResult.Ok("100 g ryżu"))
        assertEquals(listOf(100.0), repo.draft(id).ingredients.map { it.grams })
        listener.stop()
        clipStore = real
        start()
        settle()
        val amounts = repo.draft(id).ingredients.map { it.grams }
        assertEquals("Po błędzie oznaczenia i usuwania, STT=$sttCalls", listOf(100.0), amounts)
    }

    @Test fun failedLocalSaveAndFailedSttMustNotPromiseRecovery() = chat {
        listener.stop()
        val real = clipStore
        clipStore = object : ClipQueueStore by real {
            override fun save(id: Long, clip: AudioClip, conversationId: Long?) { throw IOException("save") }
        }
        newListener()
        listen(SttResult.Failed(SttFailure.NETWORK, "brak sieci"))
        assertTrue(real.loadAll().isEmpty())
        val s = listener.state.value
        val message = (s.skipped + listOfNotNull(s.notice)).joinToString(" ")
        assertFalse(message, message.contains("zostaje w pamięci", ignoreCase = true))
        assertTrue(message, s.noticeIsError && ("zapis" in message || "utrac" in message || "nagraj" in message))
    }

    @Test fun localSaveAndFailedSttCanRecoverOnNextStart() = chat {
        listen(SttResult.Failed(SttFailure.NETWORK, "brak sieci"))
        assertEquals(1, clipStore.loadAll().size)
        listener.stop()
        response = SttResult.Ok("87 g ryżu")
        start()
        settle()
        assertEquals(listOf(87.0), repo.draft(id).ingredients.map { it.grams })
        assertTrue(clipStore.loadAll().isEmpty())
    }

    // Alternatywna kolejka PushToTalkEngine. Przywracanie czeka na użytkownika.
    // Badamy stan domeny, nie widoczność starego interfejsu w wariancie GPT.
    private fun Chat.ptt(store: ClipQueueStore) = RecordingQueue(
        scope, store, QueueParams(), { now },
        { sttCalls++; SttResult.Ok("87 g ryżu") }, {}, {}, { _, _ -> }, id
    )

    @Test fun pushToTalkFailedDeleteAfterSuccessCannotRequeueConsumedRecording() = chat {
        val real = clipStore
        val q = ptt(object : ClipQueueStore by real {
            override fun delete(id: Long, conversationId: Long?) { throw IOException("delete") }
        })
        val key = q.addLive(VoiceEngineTest.loud(1200))
        q.liveSucceeded(key)
        q.close()
        val after = ptt(real)
        val count = after.restore()
        after.retryAll()
        assertEquals("Już rozpoznany plik wrócił wśród oczekujących nagrań", 0, count)
        assertEquals(0, sttCalls)
    }

    @Test fun pushToTalkExplicitDiscardSurvivesFailedDelete() = chat {
        val real = clipStore
        val q = ptt(object : ClipQueueStore by real {
            override fun delete(id: Long, conversationId: Long?) { throw IOException("delete") }
        })
        val key = q.addLive(VoiceEngineTest.loud(1200))
        q.liveDiscarded(key)
        q.close()
        val after = ptt(real)
        assertEquals("Odrzucony plik wrócił wśród oczekujących nagrań", 0, after.restore())
        assertEquals(0, sttCalls)
    }

    @Test fun pushToTalkRestoredItemRequiresUsersRetry() = chat {
        val q = ptt(clipStore)
        q.persistOnly(VoiceEngineTest.loud(1200))
        q.close()
        val restored = ptt(clipStore)
        assertEquals(1, restored.restore())
        assertEquals(0, sttCalls)
        assertTrue(restored.snapshot().needsDecision)
        restored.retryAll()
        assertEquals(1, sttCalls)
        assertTrue(clipStore.loadAll().isEmpty())
    }
}
