package com.bioos.domain.cooking

import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.ClipCheck
import com.bioos.domain.voice.ClipNormalizer
import com.bioos.domain.voice.EndReason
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

    class Speech(private val controller: CookingController) {
        private val revision = controller.manualRevision
        var timer = controller.voiceTimerTarget()
            private set

        fun current() = controller.manualRevision === revision

        fun finish() {
            timer = timer?.takeIf { controller.resolveVoiceTimer(it) != null }
        }
    }

    /** Do not conflate equal consecutive commands. Check ownership again on dispatch and after permission UI. */
    class Delivery internal constructor(
        private val owner: Listen,
        val transcript: String,
        internal val action: CookingVoiceAction,
        private val speech: Speech?
    ) {
        private var delivered = false
        fun current() = owner.current() && speech?.current() != false

        fun cancellationTarget(controller: CookingController): CookingTimer? {
            if (action != CookingVoiceAction.CancelTimer || !current()) return null
            return controller.resolveVoiceTimer(speech?.timer)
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
        @Volatile private var lost = false
        fun ownsSlot() = active === this
        fun current() = ownsSlot() && !lost && permitted()

        private var speechOpen = false
        private var started: Speech? = null

        // AudioRecord sends the clip first. Keep at most one segment on this
        // capture callback, never submit it until the corresponding endpoint.
        fun bindCapture(
            controller: CookingController,
            receive: (CaptureEvent, Speech?) -> Unit
        ): (CaptureEvent) -> Unit {
            var pending: Pair<CaptureEvent.Segment, Speech>? = null
            return capture@{ event ->
                if (!ownsSlot() || lost) return@capture
                if (event is CaptureEvent.Lost) lost = true
                val speech = captureSpeech(event, controller)
                when (event) {
                    is CaptureEvent.Segment -> pending = speech?.let { event to it }
                    is CaptureEvent.SpeechEnded -> {
                        val clip = pending
                        pending = null
                        receive(event, null)
                        if (clip != null && event.reason == EndReason.SILENCE && clip.second.current()) {
                            receive(clip.first, clip.second)
                        }
                    }
                    else -> {
                        if (event !is CaptureEvent.Level && event !is CaptureEvent.Meter) pending = null
                        receive(event, null)
                    }
                }
            }
        }

        // Snapshot on the recording thread, before the UI or the recognizer can run.
        @Synchronized
        fun captureSpeech(event: CaptureEvent, controller: CookingController): Speech? {
            if (!ownsSlot()) return null
            when (event) {
                CaptureEvent.SpeechStarted -> {
                    started = if (speechOpen) null else Speech(controller)
                    speechOpen = true
                }
                is CaptureEvent.Segment -> {
                    val candidate = started
                    clearSpeech()
                    return candidate?.also { it.finish() }
                }
                CaptureEvent.Ready, is CaptureEvent.Lost, is CaptureEvent.NoSpeech,
                is CaptureEvent.SpeechEnded -> clearSpeech()
                is CaptureEvent.Level, is CaptureEvent.Meter -> Unit
            }
            return null
        }

        private fun clearSpeech() {
            started = null
            speechOpen = false
        }

        suspend fun processVoiceClip(
            router: SttRouter,
            clip: AudioClip,
            normalizeLevel: Boolean,
            speech: Speech? = null,
            onBusy: (Boolean) -> Unit,
            onStatus: (String) -> Unit,
            onError: (String) -> Unit,
            onConfigFailure: () -> Unit,
            onAction: (Delivery) -> Unit
        ) = inOrder.withLock {
            if (!current() || speech?.current() == false) return@withLock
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
            if (!current() || speech?.current() == false) return@withLock
            when (result) {
                is SttResult.Ok -> {
                    val command = CookingVoiceCommands.parse(result.text)
                    if (command != null) onAction(Delivery(this, result.text, command, speech))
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
        const val TRUNCATED = "Polecenie zostało ucięte. Powtórz je krócej."
        const val HINT = "Powiedz np. „poprzedni krok”."
    }
}
