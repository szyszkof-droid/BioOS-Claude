package com.bioos.data.voice

import android.content.Context
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.domain.voice.BrainReply
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.ClipSink
import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.Haptics
import com.bioos.domain.voice.SpeechOutput
import com.bioos.domain.voice.SttAvailability
import com.bioos.domain.voice.SttSource
import com.bioos.domain.voice.VadParams
import com.bioos.domain.voice.VoiceSettings
import com.bioos.sensors.VoiceCueHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Ustawienia głosu (bez sekretów — klucze są w ConfigRepository). Nazwy modeli podaje użytkownik; puste = jawny błąd przy użyciu. */
class VoiceSettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("voice_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<VoiceSettings> = _state.asStateFlow()

    private fun load() = VoiceSettings(
        sttSource = runCatching { SttSource.valueOf(prefs.getString("stt_source", null) ?: "") }.getOrDefault(SttSource.GEMINI),
        geminiSttModel = prefs.getString("stt_gemini_model", "").orEmpty(),
        groqSttModel = prefs.getString("stt_groq_model", "").orEmpty(),
        silenceMs = VadParams.clampSilence(prefs.getInt("silence_ms", VadParams.DEFAULT_SILENCE_MS)),
        speakReplies = prefs.getBoolean("speak_replies", true),
        diagnostics = prefs.getBoolean("diagnostics", false),
        consentGiven = prefs.getBoolean("consent_given", false),
        audioSource = runCatching { CaptureSource.valueOf(prefs.getString("audio_source", null) ?: "") }.getOrDefault(CaptureSource.VOICE_RECOGNITION),
        sensitivity = VadParams.clampSensitivity(prefs.getFloat("sensitivity", 1.0f).toDouble())
    )

    fun update(s: VoiceSettings) {
        val c = s.copy(geminiSttModel = s.geminiSttModel.trim(), groqSttModel = s.groqSttModel.trim(), silenceMs = VadParams.clampSilence(s.silenceMs), sensitivity = VadParams.clampSensitivity(s.sensitivity))
        prefs.edit()
            .putString("stt_source", c.sttSource.name).putString("stt_gemini_model", c.geminiSttModel).putString("stt_groq_model", c.groqSttModel)
            .putInt("silence_ms", c.silenceMs).putBoolean("speak_replies", c.speakReplies).putBoolean("diagnostics", c.diagnostics)
            .putBoolean("consent_given", c.consentGiven).putString("audio_source", c.audioSource.name).putFloat("sensitivity", VadParams.clampSensitivity(c.sensitivity).toFloat()).apply()
        _state.value = c
    }

    fun modify(f: (VoiceSettings) -> VoiceSettings) = update(f(_state.value))

    /** Model Gemini do rozpoznawania: wpisany w ustawieniach głosu albo — gdy pusty — model tekstowy wybrany w ustawieniach AI. */
    fun effectiveGeminiModel(config: ConfigRepository): String =
        _state.value.geminiSttModel.ifBlank { config.config.value.geminiModel }.trim()

    fun availability(config: ConfigRepository): SttAvailability = SttAvailability(
        geminiKey = config.getApiKey(AiProvider.GEMINI).isNotBlank(),
        geminiModel = effectiveGeminiModel(config).isNotEmpty(),
        groqKey = config.getApiKey(AiProvider.GROQ).isNotBlank(),
        groqModel = _state.value.groqSttModel.isNotBlank()
    )
}

/** Czytanie odpowiedzi telefonem (VoiceCueHelper, polski głos) — bez sygnałów dźwiękowych. */
class TtsSpeechOutput(private val helper: VoiceCueHelper) : SpeechOutput {
    override fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit) = helper.speakReply(text, onStart, onDone)
    override fun stop() = helper.stopSpeaking()
}

/** Potwierdzenie dotykowe (wibracja) zamiast dźwięku. */
class VibrationHaptics(private val helper: VoiceCueHelper) : Haptics {
    override fun tick() = helper.vibratePulse(60L)
}
