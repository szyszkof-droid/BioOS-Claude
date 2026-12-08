package com.bioos.sensors

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PolishSpeechState { STARTING, AVAILABLE, MISSING_LANGUAGE, FAILED }

class VoiceCueHelper(private val context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lastSpokenMs = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("biogem_tts_prefs", Context.MODE_PRIVATE)

    private val utteranceSeq = AtomicInteger(0)
    @Volatile
    private var activeUtteranceId: String? = null
    private var pendingAfterSpeakCallback: (() -> Unit)? = null

    var engineStatusNote: String = "Inicjalizacja TTS..."
        private set
    private val speechState = MutableStateFlow(PolishSpeechState.STARTING)
    val polishSpeechState = speechState.asStateFlow()
    val activeVoiceName: String? get() = tts?.voice?.name

    init {
        val googleInstalled = runCatching {
            context.packageManager.getPackageInfo("com.google.android.tts", 0)
            true
        }.getOrDefault(false)

        tts = if (googleInstalled) {
            TextToSpeech(context.applicationContext, this, "com.google.android.tts")
        } else {
            TextToSpeech(context.applicationContext, this)
        }
    }

    override fun onInit(status: Int) {
        val engineName = tts?.defaultEngine ?: "nieznany"
        if (status == TextToSpeech.SUCCESS) {
            val pl = Locale("pl", "PL")
            val res = tts?.setLanguage(pl) ?: TextToSpeech.LANG_NOT_SUPPORTED
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                engineStatusNote = "UWAGA: Silnik ($engineName) nie ma polskiego pakietu głosowego!"
                ready = true
                speechState.value = PolishSpeechState.MISSING_LANGUAGE
            } else {
                val savedVoiceName = prefs.getString("selected_pl_voice", null)
                val plVoices = getAvailablePolishVoices()
                val chosen = plVoices.firstOrNull { it.name == savedVoiceName }
                    ?: plVoices.maxByOrNull { it.quality }
                if (chosen != null) {
                    tts?.voice = chosen
                }
                tts?.setSpeechRate(1.02f)
                tts?.setPitch(1.0f)
                ready = true
                engineStatusNote = "Silnik OK ($engineName) • Głos: ${chosen?.name ?: "domyślny PL"}"
                speechState.value = PolishSpeechState.AVAILABLE
            }

            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId != null && utteranceId == replyUtteranceId) replyOnStart?.invoke()
                }

                override fun onDone(utteranceId: String?) {
                    finishReply(utteranceId)
                    // Wywolaj callback TYLKO dla najnowszej nieprzerwanej wypowiedzi!
                    if (utteranceId != null && utteranceId == activeUtteranceId) {
                        val cb = pendingAfterSpeakCallback
                        pendingAfterSpeakCallback = null
                        activeUtteranceId = null
                        if (cb != null) mainHandler.postDelayed({ cb.invoke() }, 300L)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    finishReply(utteranceId)
                    if (utteranceId != null && utteranceId == activeUtteranceId) {
                        val cb = pendingAfterSpeakCallback
                        pendingAfterSpeakCallback = null
                        activeUtteranceId = null
                        if (cb != null) mainHandler.postDelayed({ cb.invoke() }, 300L)
                    }
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (!interrupted && utteranceId != null && utteranceId == activeUtteranceId) {
                        val cb = pendingAfterSpeakCallback
                        pendingAfterSpeakCallback = null
                        activeUtteranceId = null
                        if (cb != null) mainHandler.postDelayed({ cb.invoke() }, 300L)
                    }
                }
            })
        } else {
            engineStatusNote = "Błąd inicjalizacji TTS (status=$status)"
            speechState.value = PolishSpeechState.FAILED
        }
    }

    // ---------- odpowiedź czytana w rozmowie głosowej (Kuchnia, V2-4): z wywołaniem przy pierwszym dźwięku i przy końcu; bez sygnałów ----------
    @Volatile private var replyUtteranceId: String? = null
    private var replyOnStart: (() -> Unit)? = null
    private var replyOnDone: (() -> Unit)? = null

    private fun finishReply(utteranceId: String?) {
        if (utteranceId == null || utteranceId != replyUtteranceId) return
        val cb = replyOnDone
        replyUtteranceId = null; replyOnStart = null; replyOnDone = null
        if (cb != null) mainHandler.post { cb.invoke() }
    }

    /** Czyta [message] polskim głosem. [onStart] = pierwszy dźwięk, [onDone] = koniec albo błąd (nie po [stopSpeaking]). Bez wibracji i bez ograniczenia częstotliwości. */
    fun speakReply(message: String, onStart: () -> Unit, onDone: () -> Unit) {
        if (!ready || message.isBlank()) { mainHandler.post { onDone() }; return }
        val uid = "biogem_voice_${utteranceSeq.incrementAndGet()}"
        replyUtteranceId = uid; replyOnStart = onStart; replyOnDone = onDone
        val res = tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, uid)
        if (res != TextToSpeech.SUCCESS) finishReply(uid)
    }

    /** Przerywa czytanie odpowiedzi bez wywoływania [onDone] (kto przerywa, sam zmienia stan). */
    fun stopSpeaking() {
        replyUtteranceId = null; replyOnStart = null; replyOnDone = null
        tts?.stop()
    }

    fun getAvailablePolishVoices(): List<Voice> {
        return runCatching {
            tts?.voices?.filter {
                it.locale.language.equals("pl", ignoreCase = true) ||
                    it.locale.isO3Language.equals("pol", ignoreCase = true)
            }?.sortedByDescending { it.quality } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun selectPolishVoice(voiceName: String) {
        val match = getAvailablePolishVoices().firstOrNull { it.name == voiceName } ?: return
        tts?.voice = match
        prefs.edit().putString("selected_pl_voice", voiceName).apply()
        engineStatusNote = "Wybrano polski głos: $voiceName"
    }

    fun speakCue(message: String, enabled: Boolean = true, minIntervalMs: Long = 20_000L, vibrate: Boolean = true) {
        val now = System.currentTimeMillis()
        if (now - lastSpokenMs < minIntervalMs) return
        lastSpokenMs = now
        if (vibrate) vibratePulse()
        if (enabled && ready) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "biogem_cue_${utteranceSeq.incrementAndGet()}")
        }
    }

    fun speakAndThenListen(message: String, onFinished: () -> Unit) {
        if (!ready || message.isBlank()) {
            mainHandler.postDelayed({ onFinished() }, 200L)
            return
        }
        val uid = "biogem_reply_${utteranceSeq.incrementAndGet()}"
        activeUtteranceId = uid
        pendingAfterSpeakCallback = onFinished
        val res = tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, uid)
        if (res != TextToSpeech.SUCCESS) {
            if (activeUtteranceId == uid) {
                pendingAfterSpeakCallback = null
                activeUtteranceId = null
            }
            mainHandler.postDelayed({ onFinished() }, 300L)
        }
    }

    fun testSpeakNow(message: String = "Test polskiego głosu w aplikacji BioOS. Druga strefa tętna jest w normie.") {
        vibratePulse(150L)
        if (ready) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "biogem_test")
        }
    }

    fun vibratePulse(durationMs: Long = 250L) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun shutdown() {
        pendingAfterSpeakCallback = null
        activeUtteranceId = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
