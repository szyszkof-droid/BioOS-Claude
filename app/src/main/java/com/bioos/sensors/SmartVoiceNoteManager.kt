package com.bioos.sensors

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoiceNoteState {
    OFF,
    KITCHEN_CONTINUOUS_LISTEN,
    SPEAKING_REPLY,
    PROCESSING
}

/**
 * Bezgłośny Asystent Kuchenny z bramka "HEJ" + 10-sekundowym oknem nagrywania:
 * - Wycisza systemowe "pikanie" mikrofonu Google podczas nasluchu w petli.
 * - Sygnalizuje otwarcie okna po "HEJ" pojedyncza wibracja (250ms),
 *   a zamkniecie okna po 10s ciszy podwojna krotka wibracja (100ms + 100ms).
 */
class SmartVoiceNoteManager(
    private val context: Context,
    private val voiceCue: VoiceCueHelper,
    private val onUtteranceReceived: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var recognizer: SpeechRecognizer? = null
    private var isBeepMuted = false

    private val _state = MutableStateFlow(VoiceNoteState.OFF)
    val state: StateFlow<VoiceNoteState> = _state.asStateFlow()

    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript.asStateFlow()

    private val accumulatedBuffer = StringBuilder()
    private var sessionActive = false
    private var isWindowOpenAfterHej = false
    private var lastSpeechActivityMs = 0L
    private var lastQuickCommandMs = 0L

    @Volatile
    var isRecipeActive: Boolean = false

    private val wakeWordRegex = Regex("\\b(hej|ej|hejka|halo)\\b", RegexOption.IGNORE_CASE)
    private val finishPhrases = listOf("to wszystko", "koniec notatki", "koniec notowania", "wyślij do ai", "wyslij do ai", "policz to")
    private val quickNextWords = listOf("dalej", "co dalej", "następny krok", "nastepny krok", "przygotowałem", "przygotowalem", "gotowe", "kolejny krok")
    private val quickRepeatWords = listOf("powtórz", "powtorz", "jeszcze raz", "powtórz krok", "powtorz krok")
    private val quickPrevWords = listOf("poprzedni krok", "cofnij", "wróć", "wroc")

    private fun setRecognizerBeepMuted(mute: Boolean) {
        val am = audioManager ?: return
        if (isBeepMuted == mute) return
        val dir = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, dir, 0) }
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, dir, 0) }
        isBeepMuted = mute
    }

    private fun vibrateDoubleClose() {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        runCatching {
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 100L, 110L, 100L), -1))
        }
    }

    // Zegar sprawdzajacy 10-sekundowe okno po ostatnim wypowiedzianym slowie
    private val windowTicker = object : Runnable {
        override fun run() {
            if (!sessionActive) return
            if (!isRecipeActive && isWindowOpenAfterHej && _state.value == VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN) {
                val elapsed = System.currentTimeMillis() - lastSpeechActivityMs
                val remainingSec = ((10_000L - elapsed) / 1000L).toInt()
                if (remainingSec <= 0) {
                    isWindowOpenAfterHej = false
                    vibrateDoubleClose()
                    val savedSoFar = accumulatedBuffer.toString().ifBlank { "brak" }
                    _liveTranscript.value = "⏸ Czekam na 'HEJ'... | Zapisano: \"$savedSoFar\" (powiedz 'Hej, to wszystko', aby wysłać)"
                } else {
                    val savedSoFar = accumulatedBuffer.toString()
                    _liveTranscript.value = "🔴 NAGRYWAM (okno otwarte jeszcze ${remainingSec}s): \"$savedSoFar\"..."
                }
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    fun startKitchenSession(customOpeningMessage: String? = null) {
        mainHandler.post {
            sessionActive = true
            isWindowOpenAfterHej = false
            accumulatedBuffer.clear()
            stopRecognizerOnly()
            mainHandler.removeCallbacks(windowTicker)
            mainHandler.postDelayed(windowTicker, 1000L)

            if (customOpeningMessage != null) {
                // Jesli startujemy czytanie przepisu, przeczytaj Krok 1 przy odciszonej glosnosci, a potem wycisz pikanie
                setRecognizerBeepMuted(false)
                _state.value = VoiceNoteState.SPEAKING_REPLY
                _liveTranscript.value = "Asystent: $customOpeningMessage"
                voiceCue.speakAndThenListen(customOpeningMessage) {
                    if (sessionActive) {
                        _state.value = VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN
                        _liveTranscript.value = "Tryb Przepisu: powiedz 'dalej', 'powtórz' lub 'zamknij przepis'..."
                        setRecognizerBeepMuted(true)
                        startRecognizerInternal()
                    }
                }
            } else {
                // W zwyklym trybie kuchennym startujemy od razu cicho (sama wibracja, zero pikania!)
                voiceCue.vibratePulse(180L)
                _state.value = VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN
                _liveTranscript.value = "⏸ Czekam na słowo 'HEJ'... (pikanie mikrofonu wyciszone)"
                setRecognizerBeepMuted(true)
                startRecognizerInternal()
            }
        }
    }

    fun finishAndSendAccumulatedNow() {
        mainHandler.post {
            val fullText = accumulatedBuffer.toString().trim()
            accumulatedBuffer.clear()
            isWindowOpenAfterHej = false
            sessionActive = false
            mainHandler.removeCallbacks(windowTicker)
            stopRecognizerOnly()
            setRecognizerBeepMuted(false)

            if (fullText.isNotEmpty()) {
                _state.value = VoiceNoteState.PROCESSING
                _liveTranscript.value = "Wysyłam do AI: \"$fullText\"..."
                vibrateDoubleClose()
                onUtteranceReceived(fullText)
                _state.value = VoiceNoteState.OFF
            } else {
                _state.value = VoiceNoteState.OFF
                _liveTranscript.value = "Nie zapisano żadnych składników po słowie 'Hej'."
            }
        }
    }

    fun speakReplyAndResumeListening(replyText: String) {
        mainHandler.post {
            if (!sessionActive) sessionActive = true
            stopRecognizerOnly()
            setRecognizerBeepMuted(false)
            _state.value = VoiceNoteState.SPEAKING_REPLY
            _liveTranscript.value = "Asystent: $replyText"
            voiceCue.speakAndThenListen(replyText) {
                if (sessionActive) {
                    _state.value = VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN
                    _liveTranscript.value = if (isRecipeActive) {
                        "Tryb Przepisu: 'dalej', 'powtórz', 'zamknij przepis'..."
                    } else {
                        "⏸ Czekam na słowo 'HEJ'..."
                    }
                    setRecognizerBeepMuted(true)
                    startRecognizerInternal()
                }
            }
        }
    }

    fun stopAll() {
        mainHandler.post {
            sessionActive = false
            isWindowOpenAfterHej = false
            accumulatedBuffer.clear()
            mainHandler.removeCallbacks(windowTicker)
            _state.value = VoiceNoteState.OFF
            _liveTranscript.value = ""
            stopRecognizerOnly()
            setRecognizerBeepMuted(false)
        }
    }

    private fun stopRecognizerOnly() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun startRecognizerInternal() {
        if (!sessionActive || _state.value != VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN) return
        setRecognizerBeepMuted(true)
        runCatching {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext).apply {
                    setRecognitionListener(listener)
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
            }
            recognizer?.startListening(intent)
        }.onFailure {
            mainHandler.postDelayed({ if (sessionActive) startRecognizerInternal() }, 900L)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (!sessionActive || _state.value != VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN) return
            mainHandler.postDelayed({
                if (sessionActive && _state.value == VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN) {
                    stopRecognizerOnly()
                    startRecognizerInternal()
                }
            }, 300L)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!sessionActive || _state.value != VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN) return
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
            if (partial.isBlank()) return

            if (isRecipeActive) {
                _liveTranscript.value = "Słyszę: \"$partial\"..."
                val lower = partial.lowercase(Locale("pl", "PL"))
                val now = System.currentTimeMillis()
                if (now - lastQuickCommandMs < 1800L) return

                val quickCmd = when {
                    quickRepeatWords.any { lower == it || lower.endsWith(" $it") } -> "powtórz"
                    quickPrevWords.any { lower == it || lower.endsWith(" $it") } -> "poprzedni krok"
                    quickNextWords.any { lower == it || lower.endsWith(" $it") } && lower.length <= 28 -> "dalej"
                    else -> null
                }
                if (quickCmd != null) {
                    lastQuickCommandMs = now
                    stopRecognizerOnly()
                    _state.value = VoiceNoteState.PROCESSING
                    onUtteranceReceived(quickCmd)
                }
                return
            }

            val now = System.currentTimeMillis()
            if (!isWindowOpenAfterHej && wakeWordRegex.containsMatchIn(partial)) {
                isWindowOpenAfterHej = true
                lastSpeechActivityMs = now
                // Pojedyncza wyraźna wibracja (250ms) na otwarcie okna po slowie HEJ
                voiceCue.vibratePulse(250L)
            }

            if (isWindowOpenAfterHej) {
                lastSpeechActivityMs = now
                val cleanPreview = partial.replace(wakeWordRegex, "").trim()
                val combined = (accumulatedBuffer.toString() + " " + cleanPreview).trim()
                _liveTranscript.value = "🔴 NAGRYWAM (+10s): \"$combined\"..."
            }
        }

        override fun onResults(results: Bundle?) {
            if (!sessionActive || _state.value != VoiceNoteState.KITCHEN_CONTINUOUS_LISTEN) return
            val segment = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
            if (segment.isBlank()) {
                mainHandler.postDelayed({ startRecognizerInternal() }, 250L)
                return
            }

            if (isRecipeActive) {
                stopRecognizerOnly()
                _state.value = VoiceNoteState.PROCESSING
                onUtteranceReceived(segment)
                return
            }

            val now = System.currentTimeMillis()
            val hasWakeWord = wakeWordRegex.containsMatchIn(segment)

            if (!isWindowOpenAfterHej && !hasWakeWord) {
                mainHandler.postDelayed({ startRecognizerInternal() }, 250L)
                return
            }

            if (!isWindowOpenAfterHej && hasWakeWord) {
                isWindowOpenAfterHej = true
                voiceCue.vibratePulse(250L)
            }

            lastSpeechActivityMs = now

            val relevantPart = if (hasWakeWord) {
                val match = wakeWordRegex.find(segment)
                if (match != null) segment.substring(match.range.last + 1).trim() else segment
            } else {
                segment.trim()
            }

            val lower = relevantPart.lowercase(Locale("pl", "PL"))
            val matchedFinish = finishPhrases.firstOrNull { it in lower }

            if (matchedFinish != null) {
                val finishIdx = lower.indexOf(matchedFinish)
                val beforeFinish = relevantPart.substring(0, finishIdx).trim().trim(',', '.')
                if (beforeFinish.isNotEmpty()) {
                    if (accumulatedBuffer.isNotEmpty()) accumulatedBuffer.append(", ")
                    accumulatedBuffer.append(beforeFinish)
                }
                finishAndSendAccumulatedNow()
            } else {
                val cleaned = relevantPart.trim(',', ' ')
                if (cleaned.isNotEmpty()) {
                    if (accumulatedBuffer.isNotEmpty()) accumulatedBuffer.append(", ")
                    accumulatedBuffer.append(cleaned)
                }
                _liveTranscript.value = "🔴 NAGRYWAM (okno otwarte jeszcze 10s): \"${accumulatedBuffer}\"..."
                mainHandler.postDelayed({ startRecognizerInternal() }, 250L)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}