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

class RecordingRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    private class Chat(
        val catalog: Kit.FakeCatalog = Kit.FakeCatalog(),
        val words: VoiceTerms = VoiceTerms(names = catalog.products.map { it.name }, myWords = listOf("pitaję", "pietruszkę", "kalarepę")),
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

    private fun Chat.ptt(store: ClipQueueStore) = RecordingQueue(
        scope, store, QueueParams(), { now },
        { sttCalls++; SttResult.Ok("87 g ryżu") }, {}, {}, { _, _ -> }, id
    )

    private fun legacy(origin: String?) = chat {
        repo.append(id, ChatRole.USER, "Skąd pochodzi to danie?", origin)
        llm.ok()
        brain.retryLast(id)
        assertTrue(llm.calls.isEmpty())
        assertEquals(ChatRole.USER, repo.messages(id).last().role)
    }
    @Test fun noSource() = legacy(null)
    @Test fun unsupportedSource() = legacy("""{"input":"older"}""")
    @Test fun explicitRequest() = chat {
        llm.fail()
        ui.send("Jak użyć pietruszki?", askAi = true)
        ui.join()
        llm.ok()
        ui.retry()
        ui.join()
        assertEquals(2, llm.chatCalls.size)
    }

    private fun retryVoice(request: String) = chat {
        listener.setChatEnabled(true)
        llm.fail()
        listen(SttResult.Ok(request))
        assertEquals(1, llm.chatCalls.size)
        llm.ok()
        ui.retry()
        settle()
        assertEquals(2, llm.chatCalls.size)
        listener.stop()
        assertTrue(clipStore.loadAll().isEmpty())
    }
    @Test fun retrySpokenRequest() = retryVoice("dodaj pietruszkę")
    @Test fun retrySpokenIngredient() = retryVoice("dodaj kalarepę")

    private fun brokenFs(text: String) = chat {
        listener.stop()
        val backing = clipStore
        clipStore = object : ClipQueueStore by backing {
            override fun markConsumed(id: Long, conversationId: Long?) { throw IOException() }
            override fun delete(id: Long, conversationId: Long?) { throw IOException() }
        }
        newListener()
        val expected = listen(SttResult.Ok(text))
        assertEquals(1, expected.ingredients.size)
        listener.stop()
        clipStore = backing
        start()
        settle()
        assertEquals(expected.ingredients, repo.draft(id).ingredients)
        assertEquals(1, sttCalls)
    }
    @Test fun cleanupFaultSmall() = brokenFs("57 g ryżu")
    @Test fun cleanupFaultLarge() = brokenFs("153 g ryżu")

    private fun saveFails(cause: SttFailure) = chat {
        listener.stop()
        clipStore = object : ClipQueueStore by clipStore {
            override fun save(id: Long, clip: AudioClip, conversationId: Long?) { throw IOException() }
        }
        newListener()
        listen(SttResult.Failed(cause, "test"))
        assertTrue(listener.state.value.noticeIsError)
        val message = (listener.state.value.skipped + listOfNotNull(listener.state.value.notice)).joinToString(" ")
        assertFalse(message, message.contains("zostaje w pamięci"))
        assertTrue(message, "zapis" in message || "utrac" in message || "nagraj" in message)
        assertTrue(clipStore.loadAll().isEmpty())
    }
    @Test fun saveAndConnectionFault() = saveFails(SttFailure.NETWORK)
    @Test fun saveAndConfigurationFault() = saveFails(SttFailure.CONFIG)

    private fun pending(discard: Boolean, duration: Int) = chat {
        val real = clipStore
        val queue = ptt(object : ClipQueueStore by real {
            override fun delete(id: Long, conversationId: Long?) { throw IOException() }
        })
        val key = queue.addLive(VoiceEngineTest.loud(duration))
        if (discard) queue.liveDiscarded(key) else queue.liveSucceeded(key)
        queue.close()
        val restored = ptt(real)
        assertEquals(0, restored.restore())
        assertEquals(0, sttCalls)
        restored.close()
    }
    @Test fun discardedShort() = pending(true, 980)
    @Test fun discardedLong() = pending(true, 2100)
    @Test fun recognizedShort() = pending(false, 940)
    @Test fun recognizedLong() = pending(false, 2200)
    @Test fun trulyPending() = chat {
        val queue = ptt(clipStore)
        queue.persistOnly(VoiceEngineTest.loud(1500))
        queue.close()
        val next = ptt(clipStore)
        assertEquals(1, next.restore())
        assertEquals(0, sttCalls)
        next.close()
    }

    private fun editor(replace: Boolean, commit: Boolean = true, stale: Boolean = false) = chat {
        ui.submitLocalInput("100 g ryżu i 2 jajka")
        ui.join()
        val before = repo.draft(id)
        val line = ui.state.value.evaluation!!.lines.first { it.product?.id == 2L }
        val count = catalog.products.size
        val pick = catalog.products.single { it.id == 1L }.copy(id = 0L, name = "Płatki jaglane")
        if (replace) ui.requestProductChange(line.index, line.name, pick)
        else ui.requestRemoval(line.index)
        val plan = checkNotNull(ui.state.value.pendingLocalEdit)
        assertTrue(plan.summary.contains(line.name))
        if (replace) assertTrue(plan.summary.contains(pick.name))
        assertEquals(before, repo.draft(id))
        assertEquals(count, catalog.products.size)
        if (!commit) ui.cancelEdit(plan)
        if (stale) {
            repo.saveDraft(id, before.copy(portions = 5))
            repo.saveDraft(id, before)
        }
        ui.confirmEdit(plan)
        ui.join()
        val after = repo.draft(id)
        val size = count + if (commit && !stale && replace) 1 else 0
        assertEquals(size, catalog.products.size)
        when {
            !commit || stale -> assertEquals(before, after)
            replace -> {
                val newId = catalog.products.single { it.name == pick.name }.id
                assertEquals(newId, after.ingredients.first().productId)
                assertEquals(100.0, after.ingredients.first().grams, 0.001)
                assertEquals(before.ingredients.drop(1), after.ingredients.drop(1))
            }
            else -> assertEquals(before.ingredients.drop(1), after.ingredients)
        }
        ui.confirmEdit(plan)
        ui.join()
        assertEquals(after, repo.draft(id))
        assertEquals(size, catalog.products.size)
        assertNull(ui.state.value.pendingLocalEdit)
        assertTrue(llm.chatCalls.isEmpty())
    }

    @Test fun declineRemovalInEditor() = editor(false, false)
    @Test fun declinePickerBeforeAdoption() = editor(true, false)
    @Test fun approveRemovalOnlyOnce() = editor(false)
    @Test fun approvePickerOnlyOnce() = editor(true)
    @Test fun removalCannotFollowRecreatedDraft() = editor(false, stale = true)
    @Test fun pickerCannotFollowRecreatedDraft() = editor(true, stale = true)

    @Test fun oldRowNumberAfterAnEditCannotTargetAnotherIngredient() = chat {
        ui.submitLocalInput("100 g ryżu i 2 jajka")
        ui.join()
        val lines = ui.state.value.evaluation!!.lines
        ui.removeIngredient(1)
        val after = repo.draft(id)
        ui.requestProductChange(1, lines.first().name, catalog.products.last())
        assertNull(ui.state.value.pendingLocalEdit)
        assertEquals(after, repo.draft(id))
        assertEquals(1L, after.ingredients.single().productId)
    }

    @Test fun delayedRemovalDoesNotConfirmReplacementAtSameIndex() = chat {
        ui.submitLocalInput("120 g ryżu")
        ui.join()
        val line = ui.state.value.evaluation!!.lines.single()
        ui.requestRemoval(line.index)
        val previous = checkNotNull(ui.state.value.pendingLocalEdit)
        ui.cancelEdit(previous)
        ui.requestProductChange(line.index, line.name, catalog.products.first())
        val active = checkNotNull(ui.state.value.pendingLocalEdit)
        ui.cancelEdit(previous)
        ui.confirmEdit(previous)
        ui.join()
        assertSame(active, ui.state.value.pendingLocalEdit)
        assertEquals(2L, repo.draft(id).ingredients.single().productId)
        ui.confirmEdit(active)
        ui.join()
        assertEquals(1L, repo.draft(id).ingredients.single().productId)
        assertTrue(llm.chatCalls.isEmpty())
    }

    private fun review(command: String, spoken: Boolean, commit: Boolean, stale: Boolean = false) = chat {
        ui.send("2 jajka i 100 g ryżu", askAi = false)
        ui.join()
        val before = repo.draft(id)
        assertEquals(2, before.ingredients.size)
        if (spoken) ui.submitDictation(command) else ui.submitLocalInput(command)
        ui.join()
        val plan = checkNotNull(ui.state.value.pendingLocalEdit)
        assertTrue(plan.summary.isNotBlank())
        assertEquals(before, repo.draft(id))
        val expected = if (stale) before.copy(portions = 5).also { repo.saveDraft(id, it) } else before
        if (!commit) ui.cancelEdit(plan)
        ui.confirmEdit(plan)
        ui.join()
        val after = repo.draft(id)
        if (commit && !stale) {
            assertNotEquals(before, after)
            assertEquals(if (command.startsWith("Usuń")) 1 else 2, after.ingredients.size)
        } else assertEquals(expected, after)
        ui.confirmEdit(plan)
        ui.join()
        assertNull(ui.state.value.pendingLocalEdit)
        assertEquals(after, repo.draft(id))
        assertTrue(llm.chatCalls.isEmpty())
    }

    @Test fun cancelSpokenDeletion() = review("Usuń ryż", true, false)
    @Test fun confirmTypedDeletionOnce() = review("Usuń jajka", false, true)
    @Test fun cancelReplacement() = review("Zamień ryż na makaron", false, false)
    @Test fun cancelLastIngredientCorrection() = review("Poprawka 50 g mleka", true, false)
    @Test fun applyPortionsOnce() = review("Podwój porcje", true, true)
    @Test fun laterEditsInvalidatePlan() = review("Podwój porcje", false, true, true)
    @Test fun localIngredientDoesNotPrompt() = chat {
        ui.submitDictation("100 g ryżu")
        ui.join()
        assertNull(ui.state.value.pendingLocalEdit)
        assertEquals(100.0, repo.draft(id).ingredients.single().grams, 0.001)
        assertTrue(llm.chatCalls.isEmpty())
    }
}
