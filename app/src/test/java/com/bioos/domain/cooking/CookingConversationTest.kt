package com.bioos.domain.cooking

import com.bioos.domain.cooking.CookingConversation.*
import com.bioos.domain.cooking.CookingConversation.Status.*
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.voice.*
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Modifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

internal class TestAnswers : Answers {
    val sent = mutableListOf<Question>()
    val streams = mutableListOf<(String, Boolean) -> Unit>()
    var cancelled = 0

    override fun ask(question: Question, reply: (String, Boolean) -> Unit) {
        sent += question
        streams += reply
    }

    override fun cancel() { cancelled++ }

    fun offer(chat: CookingConversation, turn: Turn, call: Call) = chat.propose(turn, call)
}

internal class TestPlayback : Playback {
    var playing: String? = null
    val buffered = mutableListOf<String>()
    val accepted = mutableListOf<String>()

    private val callbacks = ArrayDeque<() -> Unit>()

    fun finishOne(): () -> Unit {
        val confirm = callbacks.removeFirst()
        playing = if (buffered.isEmpty()) null else buffered.removeAt(0)
        confirm()
        return confirm
    }

    fun finishAll() { while (callbacks.isNotEmpty()) finishOne() }

    override fun enqueue(text: String, onPlayed: () -> Unit) {
        callbacks.addLast(onPlayed)
        accepted += text
        if (playing == null) playing = text else buffered += text
    }

    override fun stopAndClear() {
        playing = null
        buffered.clear()
        callbacks.clear()
    }
}

internal class TestCook(
    val recipe: RecipeSnapshot = RecipeSnapshot(
        "Zupa", 4, listOf(IngredientRef(75L, "Masło", 20.0)), List(18) { "Opis kroku ${it + 1}" }
    ),
    val answers: TestAnswers = TestAnswers(),
    val audio: TestPlayback = TestPlayback(),
    read: Boolean = true
) {
    var now = 0L
    var mic = true
    var consent = true
    var epoch = 0
    var notify = true
    var alarmAvailable = true
    val scheduled = mutableListOf<CookingTimer>()
    val cancelled = mutableListOf<Int>()
    val controller = CookingController(recipe) { now }
    val timers = CookingTimerActions(controller, { timer ->
        if (alarmAvailable) scheduled += timer
        alarmAvailable
    }, cancelled::add)
    val session = CookingVoiceSession()
    val listener = session.listen { epoch == 0 && mic }
    val chat = CookingConversation(listener, timers, answers, audio, { consent }, { notify }, read)

    fun start() = checkNotNull(chat.capture(Source.USER, CaptureEvent.SpeechStarted))
    fun segment(turn: Turn) {
        val clip = AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)
        chat.capture(Source.USER, CaptureEvent.Segment(clip), turn)
        chat.capture(Source.USER, CaptureEvent.SpeechEnded(EndReason.SILENCE), turn)
    }

    fun finish(turn: Turn, text: String) {
        segment(turn)
        chat.transcript(turn, text, final = true)
    }

    fun say(text: String): Turn = start().also { finish(it, text) }
    fun command(text: String) = chat.local(say(text))
    fun offer(turn: Turn, name: String, id: String? = "p", args: Map<String, Double> = emptyMap()) =
        answers.offer(chat, turn, Call(id, name, args))
    fun pair() {
        assertTrue(timers.start(12.0).scheduled)
        assertTrue(timers.start(0.5).scheduled)
    }
}

class CookingConversationTest {
    private val question = "Czym zastąpić masło?"
    private val twelve = mapOf("minutes" to 12.0)

    @Test fun recipeFromIngredientsThroughInterruptionToStepEighteen() {
        val c = TestCook()
        val recipe = c.recipe.copy(ingredients = c.recipe.ingredients.toList(), steps = c.recipe.steps.toList())
        assertTrue(c.chat.showingIngredients)
        assertEquals(1, c.command("następny krok").step)
        assertFalse(c.chat.showingIngredients)
        assertEquals(1, c.audio.accepted.size)
        c.say(question)
        val reply = c.answers.streams.single()
        reply("Początek", false)
        reply("Środek", false)
        assertEquals("Początek", c.audio.playing)
        assertEquals(listOf("Środek"), c.audio.buffered)
        val next = c.start()
        assertNull(c.audio.playing)
        assertTrue(c.audio.buffered.isEmpty())
        assertEquals(1, c.answers.cancelled)
        c.finish(next, "następny krok")
        assertEquals(2, c.chat.local(next).step)
        assertEquals(DUPLICATE, c.offer(next, "next").status)
        reply("Spóźniona końcówka", true)
        assertEquals(1, c.controller.stepIndex)
        assertEquals(4, c.audio.accepted.size)
        assertTrue(c.audio.playing!!.contains("Opis kroku 2"))
        assertTrue(c.audio.buffered.isEmpty())
        assertEquals(720_000L, c.command("ustaw timer na 12 minut").deadlineMs)
        assertEquals(30_000L, c.command("minutnik 30 sekund").deadlineMs)
        val both = c.controller.timers
        assertEquals(2, both.size)
        assertEquals(both, c.scheduled)
        for (number in 3..18) {
            assertEquals(number, c.command("dalej").step)
            assertEquals(number - 1, c.controller.stepIndex)
            assertEquals(both, c.controller.timers)
        }
        assertEquals(NO_CHANGE, c.command("dalej").status)
        assertEquals(17, c.controller.stepIndex)
        assertEquals(both, c.controller.timers)
        assertEquals(recipe, c.recipe)
        assertEquals(1, c.answers.sent.size)
    }

    @Test fun localReadingAndNavigationKeepScreenContract() {
        val c = TestCook()
        fun check(text: String, step: Int, reads: Int, ingredients: Boolean = false) {
            val result = c.command(text)
            assertEquals(text, step, result.step)
            assertEquals(text, step - 1, c.controller.stepIndex)
            assertEquals(text, reads, c.audio.accepted.size)
            assertEquals(text, ingredients, c.chat.showingIngredients)
        }
        check("wstecz", 1, 0, true)
        check("dalej", 1, 1)
        check("przeczytaj następny krok", 2, 2)
        check("powtórz", 2, 3)
        assertEquals(c.audio.accepted[1], c.audio.accepted[2])
        check("krok osiemnasty", 18, 4)
        check("krok 19", 18, 4)
        check("wróć do składników", 18, 5, true)
        assertTrue(c.audio.accepted.last().contains("Masło"))
        check("schowaj składniki", 18, 6)
        check("poprzedni krok", 17, 7)
        check("krok 1", 1, 8)
        check("wstecz", 1, 8, true)
        assertTrue(c.answers.sent.isEmpty())
    }

    @Test fun followUpUsesOnlyCurrentRecipeAndPreviousExchange() {
        val c = TestCook()
        c.say(question)
        c.answers.streams.single()("Próbny zamiennik", true)
        c.audio.finishAll()
        val next = "A ile tego do dwóch porcji?"
        c.say(next)
        val q = c.answers.sent.last()
        assertEquals(next, q.text)
        assertEquals(question, q.previousQuestion)
        assertEquals("Próbny zamiennik", q.previousAnswer)
        assertEquals("Opis kroku 1", q.step)
        assertEquals(4, q.portions)
        assertEquals(listOf("Masło"), q.ingredients.map { it.name })
        assertEquals(20.0, q.ingredients.single().grams, 0.0)
        fun checkFields(value: Any, expected: Set<String>) {
            val (metadata, payload) = value.javaClass.declaredFields.partition { Modifier.isStatic(it.modifiers) }
            // Compose can add a stability constant. No other static data or hidden instance fields.
            for (field in metadata) {
                assertEquals("\$stable", field.name)
                assertEquals(Int::class.javaPrimitiveType, field.type)
                assertTrue(Modifier.isFinal(field.modifiers))
            }
            assertEquals(expected, payload.map { it.name }.toSet())
        }
        checkFields(q, setOf("text", "step", "portions", "ingredients", "previousQuestion", "previousAnswer"))
        checkFields(q.ingredients.single(), setOf("name", "grams"))
        assertFalse(q.toString().contains(next))
        assertEquals(4, c.controller.portions)
        assertTrue(c.controller.timers.isEmpty())
    }

    @Test fun partialQuestionNegationAndAssistantAreNotAuthority() {
        val c = TestCook()
        c.pair()
        val before = c.controller.timers
        val turn = c.start()
        c.chat.transcript(turn, "anuluj stoper", final = false)
        assertEquals(REJECTED, c.offer(turn, "cancel_timer").status)
        c.finish(turn, "jednak zostaw")
        assertEquals(REJECTED, c.chat.local(turn).status)
        c.chat.transcript(turn, "anuluj stoper", final = true)
        assertEquals(REJECTED, c.chat.local(turn).status)
        assertEquals(REJECTED, c.command("nie wyłączaj minutnika").status)
        val ask = c.say("Czy muszę ustawić timer na 12 minut?")
        assertEquals(REJECTED, c.offer(ask, "start_timer", "q", twelve).status)
        c.answers.streams.single()("anuluj stoper", true)
        assertEquals(before, c.controller.timers)
        assertTrue(c.cancelled.isEmpty())
        assertEquals(2, c.scheduled.size)
    }

    @Test fun modelFirstAndLocalFirstHaveOnlyOneEffectPerUtterance() {
        for (localFirst in listOf(false, true)) {
            val c = TestCook()
            val turn = c.say("ustaw timer na 12 minut")
            fun local() = c.chat.local(turn)
            fun tool() = c.offer(turn, "start_timer", "a", twelve)
            val actual = if (localFirst) local() else tool()
            assertEquals(APPLIED, actual.status)
            assertEquals(c.controller.timers.single().id, actual.timerId)
            assertEquals(720_000L, actual.deadlineMs)
            assertEquals(DUPLICATE, (if (localFirst) tool() else local()).status)
            assertEquals(DUPLICATE, tool().status)
            assertEquals(DUPLICATE, c.offer(turn, "start_timer", "b", twelve).status)
            assertEquals(1, c.scheduled.size)
            val second = c.say("ustaw timer na 12 minut")
            assertEquals(REJECTED, c.offer(second, "start_timer", "a", twelve).status)
            assertEquals(APPLIED, c.chat.local(second).status)
            assertEquals(c.scheduled, c.controller.timers)
            assertEquals(2, c.scheduled.size)
            assertTrue(c.answers.sent.isEmpty())
        }
    }

    @Test fun simultaneousProposalsCannotDuplicateTheLocalTimer() {
        val c = TestCook()
        val turn = c.say("timer na 12 minut")
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(3)
        try {
            val statuses = (0..2).map { i ->
                pool.submit<CookingConversation.Status> {
                    start.await()
                    if (i == 0) c.chat.local(turn).status else c.offer(turn, "start_timer", "id$i", twelve).status
                }
            }
            start.countDown()
            val results = statuses.map { it.get() }
            assertEquals(1, results.count { it == APPLIED })
            assertEquals(2, results.count { it == DUPLICATE })
            assertEquals(1, c.scheduled.size)
            assertEquals(c.scheduled, c.controller.timers)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun noCancellationAfterDeadlineManualRemovalOrNewTimer() {
        for (mutation in listOf("expire", "touch", "add", "stable", "plural")) {
            val c = TestCook(read = false)
            c.pair()
            val (a, b) = c.controller.timers
            c.now = 29_500
            val turn = c.start()
            c.now = if (mutation == "expire") 30_100 else 29_600
            when (mutation) {
                "expire" -> assertEquals(listOf(b), c.controller.collectFinished())
                "touch" -> assertTrue(c.controller.handle(CookingCommand.CancelTimer(b.id)).ok)
                "add" -> assertTrue(c.timers.start(8.0).scheduled)
            }
            val expected = if (mutation == "stable") listOf(a) else c.controller.timers
            c.finish(turn, if (mutation == "plural") "anuluj timery" else "anuluj stoper")
            val result = c.chat.local(turn)
            assertEquals(if (mutation == "stable") APPLIED else SELECT_TIMER, result.status)
            assertNotEquals(APPLIED, c.offer(turn, "cancel_timer").status)
            assertEquals(expected, c.controller.timers)
            assertEquals(720_000L, a.startedAtMs + a.durationMs)
            assertEquals(if (mutation == "stable") listOf(b.id) else emptyList<Int>(), c.cancelled)
        }
    }

    @Test fun readerRecipeAndSpeakerNeverBecomeUserCommands() {
        val c = TestCook(TestCook().recipe.copy(steps = listOf("anuluj stoper", "następny krok")))
        c.pair()
        c.command("dalej")
        assertTrue(c.audio.accepted.last().contains("anuluj stoper"))
        val turn = c.say(question)
        c.answers.streams.single()("następny krok", false)
        for (origin in listOf(Source.ASSISTANT, Source.READER)) {
            assertNull(c.chat.capture(origin, CaptureEvent.SpeechStarted))
            assertNull(c.chat.capture(origin, CaptureEvent.Segment(AudioClip(ByteArray(32000), 16000)), turn))
        }
        assertEquals("następny krok", c.audio.playing)
        assertEquals(0, c.controller.stepIndex)
        assertEquals(2, c.controller.timers.size)
        assertTrue(c.cancelled.isEmpty())
        assertEquals(1, c.answers.sent.size)
    }

    @Test fun lostAccessAndScreenChangesInvalidateEvenBufferedParts() {
        for (cause in listOf("off", "consent", "mic", "epoch", "dispose", "network", "capture lost")) {
            val c = TestCook()
            c.pair()
            val old = c.say(question)
            val send = c.answers.streams.single()
            send("Początek", false)
            send("Kolejka", false)
            val before = c.controller.timers
            when (cause) {
                "off" -> c.session.stop()
                "consent" -> c.consent = false
                "mic" -> c.mic = false
                "epoch" -> c.epoch++
                "dispose" -> c.session.dispose()
                "network" -> c.chat.close()
                "capture lost" -> c.chat.capture(Source.USER, CaptureEvent.Lost(AudioLossReason.MIC_TAKEN))
            }
            c.chat.accessChanged()
            assertNull(c.audio.playing)
            assertTrue(c.audio.buffered.isEmpty())
            c.consent = true
            c.mic = true
            send("Stare", true)
            assertEquals(2, c.audio.accepted.size)
            assertEquals(1, c.answers.cancelled)
            assertEquals(REJECTED, c.offer(old, "cancel_timer").status)
            assertNull(c.chat.capture(Source.USER, CaptureEvent.SpeechStarted))
            assertFalse(c.listener.current())
            assertEquals(before, c.controller.timers)
            assertEquals(1, c.answers.sent.size)
            assertTrue(c.controller.handle(CookingCommand.Next).ok)
            assertEquals(1, c.controller.stepIndex)
        }
    }

    @Test fun sameAndDifferentRecipeReopenedCannotInheritStreamOrCall() {
        for (same in listOf(true, false)) {
            val old = TestCook()
            val turn = old.say(question)
            val send = old.answers.streams.single()
            send("Pierwszy", false)
            old.session.dispose()
            val snapshot = if (same) old.recipe else old.recipe.copy(steps = listOf("Zagotuj", "Odcedź"))
            val fresh = TestCook(snapshot, old.answers, old.audio)
            fresh.pair()
            fresh.say("Jak przygotować?")
            val request = fresh.answers.sent.last()
            assertNull(request.previousQuestion)
            assertNull(request.previousAnswer)
            assertEquals(snapshot.steps.first(), request.step)
            fresh.answers.streams.last()("Nowy", false)
            send("Stary", true)
            assertEquals("Nowy", fresh.audio.playing)
            assertTrue(fresh.audio.buffered.isEmpty())
            assertEquals(REJECTED, fresh.offer(turn, "cancel_timer").status)
            assertEquals(0, fresh.controller.stepIndex)
            assertEquals(2, fresh.controller.timers.size)
            assertFalse(old.listener.current())
        }
    }

    @Test fun lostAcknowledgementDoesNotRepeatAfterReconnect() {
        val c = TestCook()
        c.command("dalej")
        c.command("dalej")
        val t = c.say("timer 12 minut")
        assertEquals(APPLIED, c.offer(t, "start_timer", "once", twelve).status)
        val timers = c.controller.timers
        c.chat.close()
        assertEquals(REJECTED, c.offer(t, "start_timer", "once", twelve).status)
        val next = CookingConversation(c.session.listen { true }, c.timers, c.answers, c.audio, { true }, { true }, false)
        assertEquals(REJECTED, next.propose(t, Call("once", "start_timer", twelve)).status)
        assertEquals(1, c.controller.stepIndex)
        assertEquals(timers, c.controller.timers)
        assertTrue(c.controller.handle(CookingCommand.Next).ok)
        assertEquals(2, c.controller.stepIndex)
        assertEquals(1, c.scheduled.size)
        assertTrue(c.answers.sent.isEmpty())
    }

    @Test fun invalidProposalsCannotCreateOrConfirmAnything() {
        val c = TestCook()
        val t = c.say("timer 12 minut")
        for (call in listOf(
            Call(null, "start_timer", twelve), Call(" ", "start_timer", twelve),
            Call("a", "save_meal"), Call("b", "next"), Call("c", "start_timer"),
            Call("d", "start_timer", mapOf("minutes" to Double.NaN)),
            Call("e", "start_timer", mapOf("minutes" to -12.0)),
            Call("f", "start_timer", mapOf("minutes" to 13.0)),
            Call("g", "start_timer", twelve + ("other" to 1.0)),
            Call("h", "start_timer", mapOf("minutes" to Double.POSITIVE_INFINITY))
        )) assertEquals(REJECTED, c.chat.propose(t, call).status)
        assertTrue(c.controller.timers.isEmpty())
        assertTrue(c.audio.accepted.isEmpty())
        assertEquals(REJECTED, c.command("zakończ gotowanie").status)
        assertEquals(REJECTED, c.command("zapisz połowę przepisu do Diety").status)
        assertTrue(c.listener.current())
        assertEquals(0, c.controller.stepIndex)
        assertTrue(c.scheduled.isEmpty())
        assertTrue(c.answers.sent.isEmpty())
    }

    @Test fun noConsentNoDataAndNoContextNoAction() {
        for (c in listOf(TestCook().apply { consent = false }, TestCook().apply { mic = false },
            TestCook(TestCook().recipe.copy(steps = emptyList())))) {
            assertNull(c.chat.capture(Source.USER, CaptureEvent.SpeechStarted))
            assertTrue(c.answers.sent.isEmpty())
            assertTrue(c.audio.accepted.isEmpty())
            assertTrue(c.scheduled.isEmpty())
        }
        val c = TestCook()
        val t = c.start()
        c.segment(t)
        c.consent = false
        c.chat.transcript(t, question, final = true)
        assertTrue(c.answers.sent.isEmpty())
        assertFalse(c.listener.current())
    }

    @Test fun notificationPermissionAndSchedulingFailureHaveDifferentResults() {
        val c = TestCook()
        val t = c.say("timer 12 minut")
        c.notify = false
        assertEquals(REJECTED, c.offer(t, "start_timer", "a", twelve).status)
        c.notify = true
        assertNotEquals(APPLIED, c.chat.local(t).status)
        assertTrue(c.controller.timers.isEmpty())
        c.alarmAvailable = false
        val only = c.command("timer 12 minut")
        assertEquals(DISPLAY_ONLY, only.status)
        assertEquals(c.controller.timers.single().id, only.timerId)
        assertTrue(c.scheduled.isEmpty())
    }

    @Test fun shortPolishCommandsAndAnAmbiguousMention() {
        val c = TestCook(read = false)
        c.command("dalej")
        assertEquals(2, c.command("dalej").step)
        assertEquals(1, c.command("cofnij").step)
        c.pair()
        for (text in listOf("W przepisie pisze anuluj timer", "nie, anuluj stopper", "timer czy stoper")) {
            assertEquals(text, REJECTED, c.command(text).status)
        }
        assertEquals(2, c.controller.timers.size)
        assertTrue(c.cancelled.isEmpty())
        assertTrue(c.audio.accepted.isEmpty())
    }

    @Test fun staleFinalAndEarlyProposalCannotStealAnotherUtterance() {
        val c = TestCook()
        val old = c.start()
        c.segment(old)
        val fresh = c.start()
        assertEquals(REJECTED, c.offer(fresh, "start_timer", "early", twelve).status)
        c.chat.transcript(old, "ustaw timer na 12 minut", final = true)
        c.finish(fresh, "krok 4")
        assertEquals(REJECTED, c.chat.local(old).status)
        assertEquals(REJECTED, c.offer(fresh, "go_to", "bad", mapOf("step" to 4.1)).status)
        assertEquals(4, c.offer(fresh, "go_to", "good", mapOf("step" to 4.0)).step)
        assertEquals(DUPLICATE, c.chat.local(fresh).status)
        assertEquals(1, c.audio.accepted.size)
        assertTrue(c.scheduled.isEmpty())
    }

    @Test fun manualStepChangeInvalidatesLateAnswerAndRelativeCommand() {
        val c = TestCook()
        c.command("dalej")
        c.say(question)
        val answer = c.answers.streams.single()
        answer("Już odtwarzane", false)
        c.controller.handle(CookingCommand.Next)
        answer("Nieaktualne", true)
        assertNull(c.audio.playing)
        val t = c.say("następny krok")
        c.controller.handle(CookingCommand.Next)
        assertEquals(REJECTED, c.chat.local(t).status)
        assertEquals(2, c.controller.stepIndex)
        assertEquals(2, c.audio.accepted.size)
    }

    @Test fun toolCancellationRechecksAfterSegmentAndOnlyCancelsOnce() {
        for (manual in listOf(false, true)) {
            val c = TestCook()
            c.pair()
            val (a, b) = c.controller.timers
            val turn = c.start()
            c.segment(turn)
            if (manual) c.timers.start(2.0)
            val before = c.controller.timers
            c.chat.transcript(turn, "anuluj stoper", final = true)
            val result = c.offer(turn, "cancel_timer")
            assertEquals(if (manual) SELECT_TIMER else APPLIED, result.status)
            assertEquals(DUPLICATE, c.chat.local(turn).status)
            assertEquals(if (manual) before else listOf(a), c.controller.timers)
            assertEquals(if (manual) emptyList<Int>() else listOf(b.id), c.cancelled)
        }
    }

    @Test fun lateRevocationAndPartialTurnsCannotUseTheLocalPath() {
        val c = TestCook()
        c.pair()
        val before = c.controller.timers
        val t = c.start()
        c.chat.transcript(t, "anuluj stoper", final = true)
        assertEquals(REJECTED, c.chat.local(t).status)
        c.finish(t, "anuluj stoper")
        c.mic = false
        assertEquals(REJECTED, c.chat.local(t).status)
        c.mic = true
        assertEquals(REJECTED, c.offer(t, "cancel_timer").status)
        assertFalse(c.listener.current())
        assertEquals(before, c.controller.timers)
        assertTrue(c.cancelled.isEmpty())
    }

    @Test fun replacementListenerAndPortionChangeInvalidateOutput() {
        for (replace in listOf(false, true)) {
            val c = TestCook()
            c.say(question)
            val reply = c.answers.streams.single()
            reply("Porcja", false)
            if (replace) c.session.listen { true }
            else c.controller.handle(CookingCommand.ScalePortions(6))
            c.chat.accessChanged()
            assertNull(c.audio.playing)
            reply("Zaległa", true)
            assertEquals(listOf("Porcja"), c.audio.accepted)
            assertEquals(1, c.answers.cancelled)
            if (!replace) {
                c.say(question)
                assertEquals(6, c.answers.sent.last().portions)
                assertEquals(30.0, c.answers.sent.last().ingredients.single().grams, 0.0)
            }
        }
    }

    @Test fun truncatedClipCannotAuthorizeAnEarlyFinalOrAReplay() {
        val c = TestCook()
        c.pair()
        val before = c.controller.timers
        val t = c.start()
        c.chat.capture(Source.USER, CaptureEvent.Segment(AudioClip(ByteArray(32000), 16000)), t)
        c.chat.transcript(t, "anuluj stoper", final = true)
        assertEquals(REJECTED, c.offer(t, "cancel_timer").status)
        c.chat.capture(Source.USER, CaptureEvent.SpeechEnded(EndReason.MAX_LENGTH), t)
        c.chat.transcript(t, "anuluj stoper", final = true)
        assertEquals(REJECTED, c.chat.local(t).status)
        assertTrue(c.cancelled.isEmpty())
        assertEquals(before, c.controller.timers)
    }

    @Test fun interruptedAdviceIsNotTheContextForTheNextQuestion() {
        val c = TestCook()
        c.say(question)
        val old = c.answers.streams.single()
        old("Niedokończona odpowiedź", false)
        c.say("Czy można pominąć ten składnik?")
        old("stary koniec", true)
        val request = c.answers.sent.last()
        assertNull(request.previousQuestion)
        assertNull(request.previousAnswer)
        assertNull(c.audio.playing)
        val latest = c.answers.streams.last()
        latest("Nowa", true)
        latest("po końcu", true)
        assertEquals("Nowa", c.audio.playing)
        assertTrue(c.audio.buffered.isEmpty())
        assertEquals(1, c.answers.cancelled)
    }
}
