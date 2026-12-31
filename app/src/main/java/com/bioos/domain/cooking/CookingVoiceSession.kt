package com.bioos.domain.cooking

import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.ClipCheck
import com.bioos.domain.voice.ClipNormalizer
import com.bioos.domain.voice.SttFailure
import com.bioos.domain.voice.SttResult
import com.bioos.domain.voice.SttRouter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One owner per recipe. Capture can run off the UI thread. Dispatch runs on the UI thread.
 * A consent epoch can span several openings of the microphone.
 */
internal class CookingVoiceSession {
    @Volatile private var active: Listen? = null
    private var reading: Any? = null
    var disposed = false
        private set

    fun listen(permitted: () -> Boolean): Listen {
        check(!disposed && reading == null)
        stop()
        return Listen(permitted).also { active = it }
    }

    fun stop() {
        val previous = active
        active = null
        previous?.onStop?.invoke()
    }

    fun reading(): Any {
        stop()
        return Any().also { reading = it }
    }

    fun finishReading(id: Any): Boolean {
        if (reading !== id || disposed) return false
        reading = null
        return true
    }

    fun interruptReading() { reading = null }

    fun dispose() {
        disposed = true
        stop()
        interruptReading()
    }

    /** Do not conflate equal consecutive commands. Check ownership again on dispatch and after permission UI. */
    class Delivery internal constructor(
        private val owner: Listen,
        val transcript: String,
        internal val action: CookingVoiceAction,
        private val timerTarget: CookingController.TimerTarget?
    ) {
        private var delivered = false
        fun current() = owner.current()

        fun cancellationTarget(controller: CookingController): CookingTimer? {
            if (action != CookingVoiceAction.CancelTimer || !current()) return null
            return controller.resolveVoiceTimer(timerTarget)
        }

        fun deliver(perform: (CookingVoiceAction) -> Unit) {
            if (delivered || !current()) return
            delivered = true
            perform(action)
        }
    }

    inner class Listen internal constructor(private val permitted: () -> Boolean) {
        private val inOrder = Mutex()
        internal var onStop: (() -> Unit)? = null
        fun end() { if (active === this) stop() }
        fun current() = active === this && permitted()

        private var speechOpen = false
        private var startedTimer: CookingController.TimerTarget? = null

        fun bindCapture(
            controller: CookingController,
            receive: (CaptureEvent, CookingController.TimerTarget?) -> Unit
        ): (CaptureEvent) -> Unit = { event -> receive(event, captureTimer(event, controller)) }

        // Bind before posting to Main and before waiting on STT. A segment consumes
        // its own start exactly once. Missing or overlapping starts cannot cancel.
        @Synchronized
        fun captureTimer(event: CaptureEvent, controller: CookingController): CookingController.TimerTarget? {
            if (active !== this) return null
            when (event) {
                CaptureEvent.SpeechStarted -> {
                    startedTimer = if (speechOpen) null else controller.voiceTimerTarget()
                    speechOpen = true
                }
                is CaptureEvent.Segment -> {
                    val candidate = startedTimer
                    clearSpeech()
                    return candidate?.takeIf { controller.resolveVoiceTimer(it) != null }
                }
                CaptureEvent.Ready, is CaptureEvent.Lost, is CaptureEvent.NoSpeech,
                is CaptureEvent.SpeechEnded -> clearSpeech()
                is CaptureEvent.Level, is CaptureEvent.Meter -> Unit
            }
            return null
        }

        private fun clearSpeech() {
            startedTimer = null
            speechOpen = false
        }

        suspend fun processVoiceClip(
            router: SttRouter,
            clip: AudioClip,
            normalizeLevel: Boolean,
            timerTarget: CookingController.TimerTarget? = null,
            onBusy: (Boolean) -> Unit,
            onStatus: (String) -> Unit,
            onError: (String) -> Unit,
            onConfigFailure: () -> Unit,
            onAction: (Delivery) -> Unit
        ) = inOrder.withLock {
            if (!current()) return@withLock
            val problem = ClipCheck.problem(clip)
            if (problem != null) {
                onStatus("Pominięto nagranie: $problem")
                return@withLock
            }
            onBusy(true)
            val result = try {
                val prepared = if (normalizeLevel) ClipNormalizer.normalize(clip).clip else clip
                router.transcribe(prepared).result
            } finally {
                if (current()) onBusy(false)
            }
            if (!current()) return@withLock
            when (result) {
                is SttResult.Ok -> {
                    val command = CookingVoiceCommands.parse(result.text)
                    if (command != null) onAction(Delivery(this, result.text, command, timerTarget))
                    else onStatus("Usłyszano „${result.text}”. $HINT")
                }
                SttResult.Empty -> onStatus("Nie rozpoznano słów. $HINT")
                is SttResult.Failed -> {
                    onError(result.message)
                    if (result.kind == SttFailure.CONFIG || result.kind == SttFailure.AUTH) {
                        onConfigFailure()
                    } else onStatus("Błąd rozpoznawania. Słucham poleceń…")
                }
            }
        }
    }

    companion object {
        const val HINT = "Powiedz np. „poprzedni krok”."
    }
}
