package com.bioos.domain.cooking

import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.EndReason

/**
 * One explicitly opened conversation for one recipe. No production transport.
 * The owner forwards access/context changes and closes on disconnect or exit.
 * Answer and playback ports enqueue work without waiting for a callback.
 */
internal class CookingConversation(
    private val listener: CookingVoiceSession.Listen,
    private val timers: CookingTimerActions,
    private val answers: Answers,
    private val playback: Playback,
    private val consent: () -> Boolean,
    private val notifications: () -> Boolean,
    private var readAloud: Boolean
) {
    interface Answers {
        fun ask(question: Question, reply: (text: String, last: Boolean) -> Unit)
        fun cancel()
    }

    interface Playback {
        // Confirm only a fully drained fragment. A flush must not confirm it.
        fun enqueue(text: String, onPlayed: () -> Unit = {})
        fun stopAndClear()
    }

    // Only the current step, scaled amounts and one completed exchange leave the controller.
    class Ingredient(val name: String, val grams: Double)
    class Question(
        val text: String, val step: String, val portions: Int?, val ingredients: List<Ingredient>,
        val previousQuestion: String?, val previousAnswer: String?
    )

    enum class Source { USER, ASSISTANT, READER }
    class Turn internal constructor()
    class Call(val id: String?, val name: String, val args: Map<String, Double> = emptyMap())
    enum class Status { APPLIED, NO_CHANGE, REJECTED, DUPLICATE, SELECT_TIMER, DISPLAY_ONLY }
    class Result(val status: Status, val step: Int? = null, val timerId: Int? = null, val deadlineMs: Long? = null)

    private enum class Phase { SPEAKING, SEGMENT, COMPLETE, FINAL }

    private class Pending(controller: CookingController) {
        val token = Turn()
        var revision = controller.viewRevision
        var phase = Phase.SPEAKING
        var speech: CookingVoiceSession.Speech? = null
        var delivery: CookingVoiceSession.Delivery? = null
        var consumed = false
        var question: String? = null
        var generated = false
        val waitingForPlayback = mutableSetOf<Any>()
        val answer = StringBuilder()
    }

    private val controller = timers.controller
    private var active: Pending? = null
    private class Exchange(val revision: Any, val question: String, val answer: String)
    private var previous: Exchange? = null
    private val calls = mutableMapOf<String, Turn>()
    private var closed = false
    val showingIngredients: Boolean get() = controller.showingIngredients

    init {
        listener.onStop = ::close
    }

    private fun interrupt() {
        val answering = active?.let { it.question != null && !it.generated } == true
        active = null // invalidate even a callback made synchronously during cancellation
        playback.stopAndClear()
        if (answering) answers.cancel()
    }

    @Synchronized fun close() {
        if (closed) return
        closed = true
        listener.onStop = null
        listener.end()
        previous = null
        calls.clear()
        interrupt()
    }

    @Synchronized fun accessChanged() {
        if (!listener.current() || !consent() || controller.currentStep.isNullOrBlank()) {
            close()
            return
        }
        if (previous?.revision !== controller.viewRevision) previous = null
        val pending = active ?: return
        if (pending.revision !== controller.viewRevision) interrupt()
    }

    @Synchronized fun capture(source: Source, event: CaptureEvent, turn: Turn? = null): Turn? {
        if (closed || source != Source.USER) return null
        accessChanged()
        if (closed) return null
        if (event == CaptureEvent.SpeechStarted) {
            listener.captureSpeech(event, controller)
            interrupt()
            return Pending(controller).also { active = it }.token
        }
        if (event is CaptureEvent.Lost) {
            close()
            return null
        }
        val pending = active?.takeIf { it.token === turn } ?: return null
        when (event) {
            is CaptureEvent.Segment -> if (pending.phase == Phase.SPEAKING) {
                pending.speech = listener.captureSpeech(event, controller)
                pending.phase = Phase.SEGMENT
            }
            is CaptureEvent.SpeechEnded -> {
                listener.captureSpeech(event, controller)
                if (event.reason != EndReason.SILENCE || pending.phase != Phase.SEGMENT) interrupt()
                else pending.phase = Phase.COMPLETE
            }
            is CaptureEvent.NoSpeech, CaptureEvent.Ready -> {
                listener.captureSpeech(event, controller)
                interrupt()
            }
            else -> Unit
        }
        return null
    }

    private fun current(turn: Turn): Pending? {
        if (active?.token !== turn) return null
        accessChanged()
        return active
    }

    @Synchronized fun transcript(turn: Turn, text: String, final: Boolean) {
        val pending = current(turn) ?: return
        if (!final || pending.phase != Phase.COMPLETE) return
        pending.phase = Phase.FINAL
        val action = CookingVoiceCommands.parse(text)
        if (action != null) {
            pending.delivery = CookingVoiceSession.Delivery(listener, text, action, pending.speech)
            return
        }
        if (!CookingQuestions.accepts(text, previous != null, controller)) return
        val context = previous
        previous = null
        pending.question = text
        val request = Question(
            text, controller.currentStep ?: return, controller.portions,
            controller.ingredients().map { Ingredient(it.name, it.grams) },
            context?.question, context?.answer
        )
        answers.ask(request) { part, last -> answer(turn, part, last) }
    }

    @Synchronized private fun answer(turn: Turn, text: String, last: Boolean) {
        val pending = current(turn) ?: return
        if (pending.question == null || pending.generated) return
        pending.answer.append(text)
        pending.generated = last
        if (text.isNotBlank()) {
            val fragment = Any()
            pending.waitingForPlayback += fragment
            playback.enqueue(text) { played(turn, fragment) }
        }
        rememberIfHeard(pending)
    }

    @Synchronized private fun played(turn: Turn, fragment: Any) {
        val pending = current(turn) ?: return
        if (!pending.waitingForPlayback.remove(fragment)) return
        rememberIfHeard(pending)
    }

    private fun rememberIfHeard(pending: Pending) {
        val question = pending.question ?: return
        if (active !== pending || !pending.generated || pending.waitingForPlayback.isNotEmpty()) return
        pending.question = null
        if (pending.answer.isNotBlank()) {
            previous = Exchange(pending.revision, question, pending.answer.toString())
        }
    }

    fun local(turn: Turn): Result = dispatch(turn, null)
    fun propose(turn: Turn, call: Call): Result = dispatch(turn, call)

    /** Both paths execute only the action parsed locally from a final user segment. */
    @Synchronized private fun dispatch(turn: Turn, call: Call?): Result {
        val rejected = Result(Status.REJECTED)
        val pending = current(turn) ?: return rejected
        val delivery = pending.delivery ?: return rejected
        if (call != null) {
            val id = call.id?.takeIf { it.isNotBlank() } ?: return rejected
            if (!call.matches(delivery.action) || calls.getOrPut(id) { turn } !== turn) return rejected
        }
        if (pending.consumed) return Result(Status.DUPLICATE)
        pending.consumed = true
        var result = rejected
        delivery.deliver { command ->
            result = when (command) {
                CookingVoiceAction.Close -> rejected
                is CookingVoiceAction.StartTimer -> {
                    if (!notifications()) return@deliver
                    val start = timers.start(command.minutes)
                    val timer = start.timer ?: return@deliver
                    Result(
                        if (start.scheduled) Status.APPLIED else Status.DISPLAY_ONLY,
                        timerId = timer.id, deadlineMs = timer.startedAtMs + timer.durationMs
                    )
                }
                CookingVoiceAction.ChooseTimer, CookingVoiceAction.CancelTimer -> {
                    val event = timers.cancel(delivery)
                    if (event?.ok == true) Result(Status.APPLIED, timerId = pending.speech?.timer?.id)
                    else Result(Status.SELECT_TIMER)
                }
                CookingVoiceAction.PauseSpeech -> {
                    readAloud = false
                    playback.stopAndClear()
                    Result(Status.APPLIED)
                }
                else -> {
                    val nav = controller.navigate(command, readAloud) ?: return@deliver
                    val changed = pending.revision !== controller.viewRevision
                    pending.revision = controller.viewRevision
                    if (changed) previous = null
                    val read = nav.readNow ?: controller.stepSpeech()?.takeIf { readAloud && nav.enteredStep }
                    if (read != null) playback.enqueue(read)
                    Result(if (changed || read != null) Status.APPLIED else Status.NO_CHANGE, controller.stepIndex + 1)
                }
            }
        }
        return result
    }

    private fun Call.matches(action: CookingVoiceAction): Boolean = when (action) {
        CookingVoiceAction.Next -> name == "next" && args.isEmpty()
        CookingVoiceAction.Previous -> name == "previous" && args.isEmpty()
        CookingVoiceAction.CancelTimer -> name == "cancel_timer" && args.isEmpty()
        is CookingVoiceAction.GoToStep -> name == "go_to" && action.step in 1..controller.stepCount &&
            args == mapOf("step" to action.step.toDouble())
        is CookingVoiceAction.StartTimer -> name == "start_timer" &&
            action.minutes > 0 && action.minutes <= CookingController.MAX_TIMER_MINUTES &&
            args == mapOf("minutes" to action.minutes)
        else -> false
    }
}
