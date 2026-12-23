package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.IngredientRef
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

class Stage8ChannelsTest {
    private class Chat(val catalog: Kit.FakeCatalog = Kit.FakeCatalog()) {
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
        var duringStt: () -> Unit = {}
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
            ui = KitchenChatController(id, brain, repo, { emptyList() }, { LookupResult.Failed("test") }, scope)
            ui.join()
            listener = ListeningSession(scope, cap, { sttCalls++; duringStt(); response },
                ui.voicePort(),
                object : Haptics { override fun tick() = Unit }, { VadParams() to CaptureSource.MIC },
                { SessionConfig() }, { now }, knownProduct = { ui.knownWordPredicate() }, wallMs = { spokenAt },
                isDictation = { com.bioos.BuildConfig.BUILD_TYPE == "gpt" && brain.isDictation(it) })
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

        suspend fun localHistory() {
            for (g in 10..90 step 10) turn("$g g ryżu")
            assertEquals(0, llm.calls.size)
        }

        suspend fun turn(text: String, mic: Boolean = false, ai: Boolean = false): KitchenDraft {
            if (mic) ui.dictate(text) else ui.send(text, askAi = ai)
            ui.join()
            assertNull(text, ui.state.value.error)
            return repo.draft(id)
        }
    }

    private fun chat(expectedCalls: Int = 0, block: suspend Chat.() -> Unit) {
        runBlocking {
            val chat = Chat()
            try {
                chat.start()
                chat.block()
                assertEquals("Liczba wywołań modelu", expectedCalls, chat.llm.calls.size)
                assertTrue(chat.writer.meals.isEmpty() && chat.writer.dishes.isEmpty())
            } finally {
                chat.scope.cancel()
            }
        }
    }

    private fun grams(draft: KitchenDraft, expected: Double) {
        assertEquals(1, draft.ingredients.size)
        assertEquals(expected, draft.ingredients.single().grams, 0.001)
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

    @Test fun continuousSilence() = chat {
        localHistory()
        val before = repo.draft(id)
        assertEquals(before, listen(SttResult.Empty))
    }
    @Test fun continuousAuthFailure() = chat {
        localHistory()
        listen(SttResult.Failed(SttFailure.AUTH, "test"))
        assertEquals(1, sttCalls)
    }
    @Test fun continuousRetry() = chat {
        localHistory()
        listen(SttResult.Failed(SttFailure.NETWORK, "test"))
        assertEquals(2, sttCalls)
    }
    @Test fun continuousUncertain() = chat {
        localHistory()
        listen(SttResult.Ok("gdzie są kluczyki"))
        assertEquals(1, listener.state.value.unsure.size)
    }
    @Test fun continuousLocalByDefault() = chat {
        grams(listen(SttResult.Ok("100 g ryżu")), 100.0)
    }
    @Test fun continuousNoChatConsent() = chat {
        listener.setChatEnabled(false)
        localHistory()
        val before = repo.draft(id)
        assertEquals(before, listen(SttResult.Ok("ile kalorii ma jabłko")))
    }
    @Test fun continuousExplicitChat() = chat(1) {
        listener.setChatEnabled(true)
        llm.reply("""{"reply":"Propozycja","actions":[],"ignored":[]}""")
        listen(SttResult.Ok("ile kalorii ma jabłko"))
        assertEquals(1, listener.state.value.heard.size)
    }
    @Test fun continuousExplicitContext() = chat(2) {
        localHistory()
        listener.setChatEnabled(true)
        llm.reply("""{"reply":"Propozycja","actions":[],"ignored":[]}""")
        llm.reply("Podsumowanie testowe.")
        listen(SttResult.Ok("ile kalorii ma jabłko"))
        assertEquals(1, llm.chatCalls.size)
        assertEquals(1, llm.calls.count { it.first.contains("STRESZCZENIE_ROZMOWY") })
        assertNotNull(repo.summary(id))
    }

    @Test fun continuousRevokedInFlight() = chat(1) {
        localHistory()
        listener.setChatEnabled(true)
        llm.custom { _, _ ->
            listener.setChatEnabled(false)
            Result.success("""{"reply":"Propozycja","actions":[],"ignored":[]}""")
        }
        listen(SttResult.Ok("ile kalorii ma jabłko"))
        assertEquals(1, llm.chatCalls.size)
        assertNull(repo.summary(id))
    }

    @Test fun continuousConsentAfterCaptureIsNotRetroactive() = chat {
        localHistory()
        duringStt = { listener.setChatEnabled(true) }
        listen(SttResult.Ok("ile kalorii ma jabłko"))
    }

    @Test fun continuousReconsentDoesNotReleaseOldClip() = chat {
        localHistory()
        listener.setChatEnabled(true)
        duringStt = {
            listener.setChatEnabled(false)
            listener.setChatEnabled(true)
        }
        listen(SttResult.Ok("ile kalorii ma jabłko"))
    }

    @Test fun continuousRestartRequiresNewConsent() = chat {
        localHistory()
        listener.setChatEnabled(true)
        listener.stop()
        listener.start()
        assertFalse(listener.state.value.chatEnabled)
        listen(SttResult.Ok("ile kalorii ma jabłko"))
    }

    @Test fun continuousUndoTwoBatches() = chat {
        val original = turn("90 g ryżu")
        listen(SttResult.Ok("35 g masła"))
        val after = listen(SttResult.Ok("40 g ryżu"))
        assertEquals(3, after.ingredients.size)
        listener.undoLast()
        withTimeout(5000) { listener.state.first { it.items.isEmpty() } }
        assertEquals(original, repo.draft(id))
    }

    @Test fun continuousUndoPendingChoice() = chat {
        val original = turn("90 g ryżu")
        val after = listen(SttResult.Ok("100 g mleka"))
        assertEquals(2, after.ingredients.size)
        assertTrue(ui.state.value.pending.any { it.open })
        listener.undoLast()
        withTimeout(5000) { listener.state.first { it.items.isEmpty() } }
        assertEquals(original, repo.draft(id))
        assertFalse(ui.state.value.pending.any { it.open })
    }

    @Test fun continuousResumeLocal() = chat {
        localHistory()
        listener.setChatEnabled(true)
        listener.setChatEnabled(false)
        now = 20_000
        listener.tick()
        assertEquals(SessionPhase.PAUSED, listener.state.value.phase)
        listener.resume(ResumeSource.TAP)
        listen(SttResult.Empty)
        assertEquals(SessionPhase.LISTENING, listener.state.value.phase)
        listen(SttResult.Ok("ile kalorii ma jabłko"))
    }
    @Test fun continuousUndoScale() = chat {
        turn("75 g ryżu i 25 g masła")
        val scaled = listen(SttResult.Ok("podwój porcje"))
        assertEquals(4, scaled.portions)
        listener.undoLast()
        assertEquals(scaled, repo.draft(id))
    }
    @Test fun continuousUndoDuplicate() = chat {
        val original = turn("75 g ryżu")
        val doubled = listen(SttResult.Ok("75 g ryżu"))
        assertEquals(2, doubled.ingredients.size)
        listener.undoLast()
        assertEquals(original.ingredients, repo.draft(id).ingredients)
    }
    @Test fun continuousUndoAfterManualChange() = chat {
        val after = listen(SttResult.Ok("35 g ryżu"))
        grams(after, 35.0)
        val edited = after.copy(portions = 6)
        repo.saveDraft(id, edited)
        listener.undoLast()
        assertEquals(edited, repo.draft(id))
    }
    @Test fun continuousUndoAfterManualRecreation() = chat {
        val after = listen(SttResult.Ok("35 g ryżu"))
        grams(after, 35.0)
        repo.saveDraft(id, KitchenDraft())
        repo.saveDraft(id, after)
        listener.undoLast()
        assertEquals(after, repo.draft(id))
    }
    @Test fun continuousLateOrdinal() = chat {
        val before = turn("25 g mleka")
        spokenAt = 1L
        assertEquals(before, listen(SttResult.Ok("drugi")))
        assertTrue(ui.state.value.pending.any { it.open })
    }
    @Test fun continuousOrdinal() = chat {
        turn("25 g mleka", mic = true)
        val selected = listen(SttResult.Ok("drugi"))
        assertEquals(9L, selected.ingredients.single().productId)
        assertEquals(0, listener.state.value.unsure.size)
    }
    @Test fun continuousGrams() = chat {
        turn("ryż")
        grams(listen(SttResult.Ok("45 g")), 45.0)
    }

    @Test fun dictateGramsAfterText() = chat {
        turn("kakao")
        grams(turn("12 g", mic = true), 12.0)
    }
    @Test fun dictateFirstAfterText() = chat {
        turn("90 g mleka")
        assertEquals(8L, turn("pierwszy", mic = true).ingredients.single().productId)
    }
    @Test fun textAfterDictation() = chat {
        turn("ryż", mic = true)
        grams(turn("63 g"), 63.0)
    }
    @Test fun dictateSizeAfterRestart() = chat {
        grams(turn("2 jajka XL", true), 126.0)
        start()
        grams(turn("jednak 4 sztuki", true), 252.0)
        grams(turn("jednak 5"), 315.0)
    }
    @Test fun textSizeOverriddenByGrams() = chat {
        turn("2 jajka M", true)
        grams(turn("jednak 87 g"), 87.0)
    }
    @Test fun textSizeLimitCorrection() = chat {
        val original = turn("1 jajko XL")
        assertEquals(original.ingredients, turn("jednak 170 sztuk").ingredients)
    }
    @Test fun textAmbiguousRemoval() = chat {
        val d = KitchenDraft(ingredients = listOf(IngredientRef(8, "Mleko 2%", 100.0), IngredientRef(9, "Mleko 3,2%", 30.0)))
        repo.saveDraft(id, d)
        assertEquals(d, turn("usuń mleko"))
        assertEquals(8L, turn("usuń mleko 3,2%").ingredients.single().productId)
    }
    @Test fun textRemoveByNumber() = chat {
        turn("30 g ryżu i 40 g majonezu")
        grams(turn("usuń 1"), 40.0)
    }
    @Test fun textProtectCompound() = chat {
        val p = Kit.product(60, "Sok z jabłek", n = Kit.cottage)
        catalog.products.add(p)
        val d = KitchenDraft(ingredients = listOf(IngredientRef(p.id, p.name, 75.0)))
        repo.saveDraft(id, d)
        assertEquals(d, turn("zamień jabłka na masło"))
    }
    @Test fun textProtectExclusion() = chat {
        val p = Kit.product(61, "Ciastka bez jajek", n = Kit.cottage)
        catalog.products.add(p)
        val d = KitchenDraft(ingredients = listOf(IngredientRef(p.id, p.name, 65.0)))
        repo.saveDraft(id, d)
        assertEquals(d, turn("usuń jajka"))
    }
    @Test fun textPlAndEnList() = chat {
        assertEquals(listOf(1250.0, 3.5), turn("1¼ kg ryżu, 3.5 g kakao").ingredients.map { it.grams })
    }
    @Test fun dictateSpaceFraction() = chat { grams(turn("1 ¾ kg ryżu", true), 1750.0) }
    @Test fun textOfflineList() = chat(1) {
        llm.fail()
        val r = turn("1 ¼ kg ryżu, 3,5 g kakao", ai = true)
        assertTrue(ui.state.value.offline)
        assertEquals(listOf(1250.0, 3.5), r.ingredients.map { it.grams })
    }
}
