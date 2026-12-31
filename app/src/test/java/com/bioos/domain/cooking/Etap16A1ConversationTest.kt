package com.bioos.domain.cooking

import com.bioos.domain.cooking.CookingConversation.Source
import com.bioos.domain.cooking.CookingConversation.Status
import com.bioos.domain.voice.*
import org.junit.Assert.*
import org.junit.Test

/** Korzysta z TestCook, TestAnswers i TestPlayback z CookingConversationTest.kt na 53df3b3. */
class Etap16A1ConversationTest {
    private val questions = listOf(
        "Czym zastąpić masło",
        "Ile potrzebuję mąki",
        "Czy mogę użyć oliwy zamiast masła",
        "Jak długo mam mieszać sos",
        "Co zrobić jeśli sos jest za gęsty",
        "A ile tego do dwóch porcji"
    )

    private fun expectQuestions(suffix: String) {
        val misses = mutableListOf<String>()
        for (q in questions) {
            val c = TestCook(read = false)
            if (q == questions.last()) {
                c.say("Czym zastąpić masło?")
                c.answers.streams.single()("Oliwą", true)
                c.audio.finishAll()
            }
            val before = c.answers.sent.size
            val turn = c.say(q + suffix)
            assertEquals(Status.REJECTED, c.chat.local(turn).status)
            if (c.answers.sent.size != before + 1) misses += q + suffix
            else if (q == questions.last()) assertEquals("Oliwą", c.answers.sent.last().previousAnswer)
            assertTrue(c.controller.timers.isEmpty())
            assertEquals(0, c.controller.stepIndex)
        }
        assertTrue("Pytania bez dokładnie jednej wysyłki do atrapy: $misses", misses.isEmpty())
    }

    @Test fun explicitQuestions() = expectQuestions("?")
    @Test fun clearQuestionsWithoutPunctuation() = expectQuestions("")
    @Test fun clearQuestionsWithPeriod() = expectQuestions(".")

    @Test fun unknownStatementsAndNegationsStayLocal() {
        val c = TestCook(read = false)
        c.pair()
        val before = c.controller.timers
        for (s in listOf("yhm", "nie wyłączaj minutnika", "rozmawiam z Tomkiem",
            "mąka leży na blacie", "nie, jednak zostaw", "zapisz połowę przepisu do Diety")) {
            assertEquals(s, Status.REJECTED, c.command(s).status)
        }
        assertEquals(before, c.controller.timers)
        assertTrue(c.answers.sent.isEmpty())
        assertTrue(c.cancelled.isEmpty())
    }

    @Test fun localTemperatureQuestionNeedsNoProvider() {
        val c = TestCook(read = false)
        assertEquals(Status.APPLIED, c.command("jaka jest temperatura?").status)
        assertTrue(c.answers.sent.isEmpty())
        assertEquals(1, c.audio.accepted.size)
    }

    @Test fun lossOfConsentBeforeFinalBlocksQuestionWithoutPunctuation() {
        val c = TestCook(read = false)
        val t = c.start()
        c.segment(t)
        c.consent = false
        c.chat.transcript(t, questions.first(), final = true)
        assertTrue(c.answers.sent.isEmpty())
        assertFalse(c.listener.current())
    }

    private fun finishQuestionThenCutNextTurn(c: TestCook) {
        c.say("Ile masła?")
        c.answers.streams.single()("20 g", true)
        c.audio.finishAll()
        val cut = c.start()
        val segment = CaptureEvent.Segment(AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000))
        c.chat.capture(Source.USER, segment, cut)
        c.chat.capture(Source.USER, CaptureEvent.SpeechEnded(EndReason.MAX_LENGTH), cut)
        c.chat.transcript(cut, "anuluj stoper", final = true)
        assertEquals(Status.REJECTED, c.chat.local(cut).status)
    }

    @Test fun noStalePortionContextBetweenTurns() {
        val c = TestCook(read = false)
        finishQuestionThenCutNextTurn(c)
        assertTrue(c.controller.handle(CookingCommand.ScalePortions(6)).ok)
        c.chat.accessChanged()
        c.say("Ile masła potrzeba teraz?")
        assertEquals(2, c.answers.sent.size)
        val request = c.answers.sent.last()
        assertEquals(6, request.portions)
        assertEquals(30.0, request.ingredients.single().grams, 0.0)
        assertNull(request.previousAnswer)
        assertNull(request.previousQuestion)
    }

    @Test fun noStaleStepContextBetweenTurns() {
        val c = TestCook(read = false)
        c.command("dalej")
        finishQuestionThenCutNextTurn(c)
        assertTrue(c.controller.handle(CookingCommand.Next).ok)
        c.chat.accessChanged()
        c.say("Co mam teraz zrobić?")
        assertEquals(2, c.answers.sent.size)
        val request = c.answers.sent.last()
        assertEquals(c.recipe.steps[1], request.step)
        assertNull(request.previousAnswer)
        assertNull(request.previousQuestion)
    }

    private fun reconnect(c: TestCook): CookingConversation {
        c.chat.close()
        return CookingConversation(c.session.listen { c.mic }, c.timers, c.answers, c.audio,
            { c.consent }, { c.notify }, false)
    }

    private fun nextAfterReconnect(c: TestCook): Int? {
        val chat = reconnect(c)
        val t = checkNotNull(chat.capture(Source.USER, CaptureEvent.SpeechStarted))
        val clip = AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)
        chat.capture(Source.USER, CaptureEvent.Segment(clip), t)
        chat.capture(Source.USER, CaptureEvent.SpeechEnded(EndReason.SILENCE), t)
        chat.transcript(t, "dalej", final = true)
        val result = chat.local(t)
        assertEquals(Status.APPLIED, result.status)
        assertFalse(chat.showingIngredients)
        return result.step
    }

    @Test fun resumeStepTwoThenGoToThreeByVoice() {
        val c = TestCook(read = false)
        assertEquals(1, c.command("dalej").step)
        assertEquals(2, c.command("dalej").step)
        assertFalse(c.chat.showingIngredients)
        c.pair()
        val before = c.controller.timers
        assertEquals(3, nextAfterReconnect(c))
        assertEquals(2, c.controller.stepIndex)
        assertEquals(before, c.controller.timers)
    }

    @Test fun resumeFirstStepWithoutGoingBackToIngredients() {
        val c = TestCook(read = false)
        assertEquals(1, c.command("dalej").step)
        assertFalse(c.chat.showingIngredients)
        assertEquals(2, nextAfterReconnect(c))
        assertEquals(1, c.controller.stepIndex)
    }

    @Test fun resumeActualIngredientsAtStepTwo() {
        val c = TestCook(read = false)
        c.command("dalej")
        c.command("dalej")
        c.command("pokaż składniki")
        assertTrue(c.chat.showingIngredients)
        assertEquals(2, nextAfterReconnect(c))
        assertEquals(1, c.controller.stepIndex)
    }
}
