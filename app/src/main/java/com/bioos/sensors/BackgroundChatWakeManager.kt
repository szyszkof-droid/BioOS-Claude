package com.bioos.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.log10
import kotlin.math.sqrt

enum class BgChatWakeState {
    DISABLED,
    VAD_SILENCE_GATE,
    WAKE_VERIFY_LISTEN,
    ACTIVE_CHAT_WINDOW,
    AI_THINKING_SPEAKING
}

data class PersistentChatMessage(
    val role: String,
    val content: String,
    val timestampMs: Long = System.currentTimeMillis()
)

class BackgroundChatWakeManager(
    private val context: Context,
    private val voiceCue: VoiceCueHelper,
    private val onUserTurnReady: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var vadJob: Job? = null
    private var recognizer: SpeechRecognizer? = null
    private var isBeepMuted = false

    @Volatile
    var vadThresholdDbfs: Double = -36.0 // -36 dBFS (Dom) lub -26 dBFS (Gwarne Biuro)

    private val _state = MutableStateFlow(BgChatWakeState.DISABLED)
    val state: StateFlow<BgChatWakeState> = _state.asStateFlow()

    private val _statusText = MutableStateFlow("Wyłączony")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private var enabled = false
    private var inConversationWindow = false
    private var lastActivityMs = 0L
    private val wakeRegex = Regex("\\b(hej|ej|hejka|halo|bio|czat)\\b", RegexOption.IGNORE_CASE)

    private fun setBeepMuted(mute: Boolean) {
        val am = audioManager ?: return
        if (isBeepMuted == mute) return
        val dir = if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, dir, 0) }
        runCatching { am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, dir, 0) }
        isBeepMuted = mute
    }

    @SuppressLint("WakelockTimeout")
    fun startBackgroundAssistant() {
        if (enabled) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _statusText.value = "Brak uprawnień mikrofonu"
            return
        }
        enabled = true
        inConversationWindow = false
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BIOGem:BgChatVadLock")?.apply {
                setReferenceCounted(false)
                acquire(10 * 60 * 60 * 1000L)
            }
        }
        voiceCue.vibratePulse(180L)
        enterStage1VadGate()
    }

    fun stopBackgroundAssistant() {
        enabled = false
        inConversationWindow = false
        vadJob?.cancel()
        vadJob = null
        mainHandler.post {
            stopRecognizerInternal()
            setBeepMuted(false)
            _state.value = BgChatWakeState.DISABLED
            _statusText.value = "Wyłączony"
        }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
    }

    @SuppressLint("MissingPermission")
    private fun enterStage1VadGate() {
        if (!enabled) return
        mainHandler.post {
            stopRecognizerInternal()
            setBeepMuted(false)
            _state.value = BgChatWakeState.VAD_SILENCE_GATE
            _statusText.value = "🟢 Bramka Ciszy VAD aktywna (działa na wygaszonym ekranie — powiedz 'Hej...')"
        }

        vadJob?.cancel()
        vadJob = scope.launch {
            delay(350L)
            val sampleRate = 16_000
            val bufSize = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            }.getOrNull() ?: return@launch

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@launch
            }

            val pcm = ShortArray(1024)
            var voiceHits = 0
            recorder.startRecording()

            try {
                while (isActive && enabled && _state.value == BgChatWakeState.VAD_SILENCE_GATE) {
                    val read = recorder.read(pcm, 0, pcm.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val norm = pcm[i].toDouble() / 32768.0
                            sumSq += norm * norm
                        }
                        val rms = sqrt(sumSq / read)
                        val dbfs = if (rms > 1e-5) 20.0 * log10(rms) else -90.0

                        if (dbfs >= vadThresholdDbfs) {
                            voiceHits++
                            if (voiceHits >= 2) break
                        } else {
                            voiceHits = 0
                        }
                    }
                    delay(120L)
                }
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }

            if (enabled && _state.value == BgChatWakeState.VAD_SILENCE_GATE) {
                enterStage2SpeechListener()
            }
        }
    }

    private fun enterStage2SpeechListener() {
        if (!enabled) return
        mainHandler.post {
            _state.value = if (inConversationWindow) BgChatWakeState.ACTIVE_CHAT_WINDOW else BgChatWakeState.WAKE_VERIFY_LISTEN
            _statusText.value = if (inConversationWindow) {
                "🔴 Okno rozmowy otwarte (+10s) — mów do tego samego czatu..."
            } else {
                "🟡 Wykryto głos — sprawdzam hasło 'HEJ'..."
            }
            setBeepMuted(true)
            startRecognizerInternal()
        }
    }

    fun speakAiReplyAndKeepWindowOpen(replyText: String) {
        mainHandler.post {
            stopRecognizerInternal()
            setBeepMuted(false)
            _state.value = BgChatWakeState.AI_THINKING_SPEAKING
            _statusText.value = "🤖 AI: $replyText"
            voiceCue.speakAndThenListen(replyText) {
                if (enabled) {
                    inConversationWindow = true
                    lastActivityMs = System.currentTimeMillis()
                    enterStage2SpeechListener()
                }
            }
        }
    }

    private fun startRecognizerInternal() {
        if (!enabled) return
        setBeepMuted(true)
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
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            }
            recognizer?.startListening(intent)
        }.onFailure {
            enterStage1VadGate()
        }
    }

    private fun stopRecognizerInternal() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (!enabled) return
            val now = System.currentTimeMillis()
            if (inConversationWindow && (now - lastActivityMs) < 10_000L) {
                mainHandler.postDelayed({
                    if (enabled) {
                        stopRecognizerInternal()
                        startRecognizerInternal()
                    }
                }, 250L)
            } else {
                if (inConversationWindow) {
                    inConversationWindow = false
                    voiceCue.vibratePulse(90L)
                }
                enterStage1VadGate()
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!enabled) return
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
            if (partial.isBlank()) return

            if (!inConversationWindow && wakeRegex.containsMatchIn(partial)) {
                inConversationWindow = true
                lastActivityMs = System.currentTimeMillis()
                voiceCue.vibratePulse(220L)
            }
            if (inConversationWindow) {
                lastActivityMs = System.currentTimeMillis()
                _statusText.value = "🔴 Słyszę w czacie: \"$partial\"..."
            }
        }

        override fun onResults(results: Bundle?) {
            if (!enabled) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
            if (text.isBlank()) {
                enterStage1VadGate()
                return
            }

            val hasWake = wakeRegex.containsMatchIn(text)
            if (!inConversationWindow && !hasWake) {
                enterStage1VadGate()
                return
            }

            if (!inConversationWindow && hasWake) {
                inConversationWindow = true
                voiceCue.vibratePulse(220L)
            }

            val cleanedPrompt = if (hasWake) {
                val m = wakeRegex.find(text)
                if (m != null) text.substring(m.range.last + 1).trim().ifEmpty { text } else text
            } else text

            val lower = cleanedPrompt.lowercase(Locale("pl", "PL"))
            if (listOf("koniec rozmowy", "idź spać", "idz spac", "zamknij czat").any { it in lower }) {
                inConversationWindow = false
                voiceCue.vibratePulse(100L)
                enterStage1VadGate()
                return
            }

            stopRecognizerInternal()
            setBeepMuted(false)
            _state.value = BgChatWakeState.AI_THINKING_SPEAKING
            _statusText.value = "Wysyłam do wspólnego czatu: \"$cleanedPrompt\"..."
            onUserTurnReady(cleanedPrompt)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}