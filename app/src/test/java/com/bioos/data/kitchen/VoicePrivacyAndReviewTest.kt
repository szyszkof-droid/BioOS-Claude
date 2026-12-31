package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.voice.VoiceTerms
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class VoicePrivacyAndReviewTest {
    private val llm = FakeLlm()
    private val repo = KitchenRepository(FakeKitchenStore())
    private val catalog = Kit.FakeCatalog()
    private fun brain() = KitchenBrain(llm, repo, { id ->
        val drafts = RepoDraftStore(repo, id)
        KitchenSession(id, DefaultKitchenToolExecutor(catalog, drafts, Kit.FakeWriter(), Kit.FakeDiary()) { emptyList() }, drafts, catalog)
    }, { emptyList() })

    @Test fun percentageReplyKeepsTheOriginalQuantity() = runBlocking {
        val id = repo.newConversation()
        val b = brain()
        val q = b.dictate(id, "125 g mleka 3 lub 2 procent")
        assertTrue(repo.draft(id).ingredients.isEmpty())
        assertTrue(q.assistantText.contains("procent"))
        b.dictate(id, "dwa procent")
        val milk = repo.draft(id).ingredients.single()
        assertEquals(8L, milk.productId)
        assertEquals(125.0, milk.grams, 0.001)
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun aPercentageAnswerExpiresAfterOtherInput() = runBlocking {
        val id = repo.newConversation()
        val b = brain()
        b.dictate(id, "90 g mleka 1 albo 2%")
        b.dictate(id, "40 g ryżu")
        b.dictate(id, "2%")
        assertEquals(listOf(2L), repo.draft(id).ingredients.map { it.productId })
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun anotherMeasuredPortionDoesNotChangeTheName() = runBlocking {
        val id = repo.newConversation()
        val b = brain()
        b.dictate(id, "80 g ryżu")
        b.dictate(id, "dorzuć jeszcze trzydzieści gramów ryżu")
        val lines = repo.draft(id).ingredients
        assertTrue(lines.all { it.productId == 2L })
        assertEquals(110.0, lines.sumOf { it.grams }, 0.001)
        assertTrue(llm.calls.isEmpty())
    }

    @Test fun revokedSpeechCannotRetryThroughBrain() = runBlocking {
        val id = repo.newConversation()
        val b = brain()
        var granted = true
        llm.fail()
        assertNotNull(b.send(id, "opowiedz o pitai", fromSpeech = true, chatAllowed = { granted }).error)
        assertEquals(1, llm.calls.size)
        granted = false
        b.retryLast(id)
        assertEquals(1, llm.calls.size)
    }

    @Test fun reopeningDoesNotGrantConsentToFailedSpeech() = runBlocking {
        val id = repo.newConversation()
        llm.fail()
        brain().send(id, "porozmawiajmy o gruszkach", fromSpeech = true, chatAllowed = { true })
        assertEquals(1, llm.calls.size)
        brain().retryLast(id)
        assertEquals(1, llm.calls.size)
    }

    @Test fun normalTypedQuestionCanStillBeRetried() = runBlocking {
        val id = repo.newConversation()
        llm.fail()
        brain().send(id, "opowiedz o fasoli")
        assertEquals(1, llm.calls.size)
        llm.reply("""{"reply":"Która odmiana?","actions":[],"ignored":[]}""")
        brain().retryLast(id)
        assertEquals(2, llm.chatCalls.size)
    }

    @Test fun reviewCallbackCannotConsumeIdenticalNextTranscript() = runBlocking {
        val id = repo.newConversation()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val ui = KitchenChatController(id, brain(), repo, { emptyList() }, { LookupResult.Failed("test") },
                scope, voiceTerms = { VoiceTerms() })
            ui.join()
            repeat(2) { ui.sendForVoice("75 g majonezu", askAi = false) }
            val late = ui.reviewActions().send
            ui.dismissVoiceReview()
            late()
            ui.join()
            assertTrue(repo.draft(id).ingredients.isEmpty())
            assertEquals("75 g majonezu", ui.state.value.voiceReview?.text)
            ui.sendVoiceReview()
            ui.join()
            assertEquals(listOf(75.0), repo.draft(id).ingredients.map { it.grams })
            assertTrue(llm.calls.isEmpty())
        } finally { scope.cancel() }
    }
}
