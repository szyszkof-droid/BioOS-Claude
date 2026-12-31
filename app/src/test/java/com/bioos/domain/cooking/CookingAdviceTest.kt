package com.bioos.domain.cooking

import com.bioos.domain.cooking.CookingConversation.Status
import com.bioos.domain.voice.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CookingAdviceTest {
    @Test fun receivedButNotPlayedIsNotHeard() {
        val c = TestCook()
        c.say("Czym zastąpić masło?")
        val send = c.answers.streams.single()
        send("Zacznij", false)
        send("od małej ilości", true)
        assertEquals(1, c.audio.buffered.size)
        c.say("Ile masła potrzeba teraz?")
        val next = c.answers.sent.last()
        assertNull(next.previousQuestion)
        assertNull(next.previousAnswer)
        assertNull(c.audio.playing)
        assertTrue(c.audio.buffered.isEmpty())
    }

    @Test fun recognizerWrappersAndSilenceGoThroughTheRealRouter() = runBlocking {
        val c = TestCook()
        var raw = ""
        val provider = object : SpeechToText {
            override val source = SttSource.GROQ_WHISPER
            override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>) = SttResult.Ok(raw)
        }
        val router = SttRouter(
            { VoiceSettings(sttSource = provider.source, consentGiven = true) },
            { SttAvailability(true, true, true, true) },
            mapOf(provider.source to provider), permitted = { c.listener.current() }
        )
        suspend fun input(s: String) = run {
            raw = s
            router.transcribe(AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)).result
        }
        val q = input("Transkrypcja: „Czym   zagęścić zupę.” [cisza]") as SttResult.Ok
        assertEquals("Czym zagęścić zupę.", q.text)
        assertEquals(Status.REJECTED, c.command(q.text).status)
        assertEquals(q.text, c.answers.sent.single().text)
        assertEquals(SttResult.Empty, input("[muzyka]"))
        val local = input("Transkrypcja: „dalej”") as SttResult.Ok
        assertEquals(Status.APPLIED, c.command(local.text).status)
        assertEquals(1, c.answers.sent.size)
    }

    @Test fun newCookingQuestionsAcceptPunctuationVariants() {
        for (text in listOf("Ile minut piec chleb", "Jak zagęścić sos", "Czego użyć zamiast śmietany",
            "W jakiej temperaturze piec warzywa", "Kiedy dodać sól", "Czy da się zastąpić mąkę skrobią")) {
            for (ending in listOf("", "?", ".")) {
                val c = TestCook()
                assertEquals(Status.REJECTED, c.command(text + ending).status)
                assertEquals(text, 1, c.answers.sent.size)
                assertTrue(c.controller.timers.isEmpty())
            }
        }
    }

    @Test fun ambiguousRequestsStayLocalEvenWithAQuestionMark() {
        val c = TestCook()
        c.pair()
        val timers = c.controller.timers
        for (text in listOf("Może następny krok", "Cytuję: „anuluj minutnik”", "Nie ustawiaj minutnika",
            "Zapisz danie w dzienniku", "Zapisz połowę do Diety", "Wyłącz może timer",
            "Czy zapisać ten posiłek do Diety", "Czy jutro pada", "Ile kosztuje samochód",
            "Anuluj stoper albo jednak nie", "Co powiedział Tomek", "„następny krok”")) {
            for (suffix in listOf("", ".", "?")) {
                assertEquals(text, Status.REJECTED, c.command(text + suffix).status)
                assertTrue(text, c.answers.sent.isEmpty())
            }
        }
        assertEquals(timers, c.controller.timers)
        assertTrue(c.cancelled.isEmpty())
        assertEquals(0, c.controller.stepIndex)
        assertTrue(c.chat.showingIngredients)
    }

    @Test fun onlyAllPlayedPartsOfThisTurnMayBecomeContext() {
        val c = TestCook()
        c.say("Czym zastąpić masło?")
        val send = c.answers.streams.single()
        send("Potrzeba ", false)
        send("odrobiny oliwy", true)
        val late = c.audio.finishOne()
        late()
        c.say("Ile masła?")
        assertNull(c.answers.sent.last().previousAnswer)
        val current = c.answers.streams.last()
        current("Pierwszy ", false)
        current("drugi", true)
        late()
        c.audio.finishAll()
        c.say("A ile tego")
        assertEquals("Pierwszy drugi", c.answers.sent.last().previousAnswer)
        assertEquals("Ile masła?", c.answers.sent.last().previousQuestion)
    }

    @Test fun followUpNeedsTheCurrentViewEvenAfterARoundTrip() {
        val c = TestCook()
        c.command("dalej")
        c.say("Czym zastąpić masło?")
        c.answers.streams.single()("Oliwą", true)
        c.audio.finishAll()
        c.controller.handle(CookingCommand.Next)
        c.controller.handle(CookingCommand.Previous)
        c.say("Ile masła?")
        assertEquals(2, c.answers.sent.size)
        assertNull(c.answers.sent.last().previousQuestion)
    }

    @Test fun reconnectBeforeStartKeepsIngredientsAndRejectsLateAudioAndCalls() {
        val c = TestCook()
        c.say("Ile masła?")
        val send = c.answers.streams.single()
        val old = c.say("timer 12 minut")
        c.chat.close()
        val fresh = CookingConversation(c.session.listen { c.mic }, c.timers, c.answers, c.audio,
            { c.consent }, { c.notify }, false)
        assertTrue(fresh.showingIngredients)
        assertFalse(c.controller.startedCooking)
        assertEquals(Status.REJECTED, fresh.local(old).status)
        send("Późna odpowiedź", true)
        assertTrue(c.audio.accepted.isEmpty())
        assertTrue(c.controller.timers.isEmpty())
        c.consent = false
        assertNull(fresh.capture(CookingConversation.Source.USER, CaptureEvent.SpeechStarted))
        assertEquals(1, c.answers.sent.size)
    }
}
