package com.bioos.data.voice

import android.content.Context
import com.bioos.core.ai.VoiceModels
import com.bioos.core.config.AiProvider
import com.bioos.core.config.ConfigRepository
import com.bioos.domain.voice.BrainReply
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.ClipSink
import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.Haptics
import com.bioos.domain.voice.VadSettingsMigration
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
    private val cache = context.applicationContext.cacheDir
    val epoch: Long get() = prefs.getLong("permission_epoch", 0L)
    fun permits(source: SttSource, expected: Long): Boolean =
        source != SttSource.LOCAL_ONLY && epoch == expected && prefs.getBoolean("consent_given", false) &&
            prefs.getString("consent_source", null) == source.name && !prefs.getBoolean("purge_pending", false)

    data class ConsentRequest(val source: SttSource, val epoch: Long)

    fun requestConsent(source: SttSource) = ConsentRequest(source, epoch)

    /** Zgoda dotyczy dokładnie tego dostawcy i stanu, który pokazano przy otwarciu okna. */
    fun grant(request: ConsentRequest): Boolean = synchronized(prefs) {
        val current = load()
        if (request.source == SttSource.LOCAL_ONLY || request.source != current.sttSource ||
            request.epoch != epoch || prefs.getBoolean("purge_pending", false)) return@synchronized false
        update(current.copy(consentGiven = true))
        permits(request.source, request.epoch)
    }

    // Zmiana samego ustawienia przy pustej kolejce nie wymaga potwierdzania usunięcia nagrania.
    fun selectWithoutRevocation(source: SttSource): Boolean = synchronized(prefs) {
        val current = load()
        if (current.consentGiven || prefs.getBoolean("purge_pending", false) ||
            java.io.File(cache, "voice_last.wav").exists() ||
            listOf("voice_queue", "session_segments").any { name ->
                val dir = java.io.File(cache, name)
                dir.exists() && dir.list()?.isEmpty() != true
            }) return@synchronized false
        update(current.copy(sttSource = source, consentGiven = false))
        true
    }

    private fun clearPendingClips(): Boolean = synchronized(prefs) {
        var complete = true
        for (name in listOf("voice_queue", "session_segments")) {
            val dir = java.io.File(cache, name)
            if (!dir.exists()) continue
            val files = dir.listFiles() ?: return@synchronized false
            for (file in files) {
                if (file.isFile && file.name.matches(Regex("""-?\d+(?:_-?\d+)?\.(?:wav|tmp|claimed|done)"""))) {
                    if (!file.delete() && file.exists()) complete = false
                }
            }
        }
        val last = java.io.File(cache, "voice_last.wav")
        complete && (!last.exists() || last.delete())
    }

    fun forDiagnostics(sink: com.bioos.domain.voice.ClipSink, expected: Long) =
        object : com.bioos.domain.voice.ClipSink by sink {
            override fun save(clip: com.bioos.domain.voice.AudioClip) = synchronized(prefs) {
                if (permits(state.value.sttSource, expected)) sink.save(clip)
            }
        }

    /** A session prepared before revocation cannot retain new clips under a later grant. */
    fun forSession(store: com.bioos.domain.voice.ClipQueueStore, expected: Long) =
        object : com.bioos.domain.voice.ClipQueueStore by store {
            override fun save(id: Long, clip: com.bioos.domain.voice.AudioClip, conversationId: Long?) =
                synchronized(prefs) {
                    check(permits(state.value.sttSource, expected))
                    store.save(id, clip, conversationId)
                }
        }

    private val prefs = context.applicationContext.getSharedPreferences("voice_settings", Context.MODE_PRIVATE)
    init { if (prefs.all["vad_notice"] !is String) prefs.edit().remove("vad_notice").apply(); migrateVad() }
    init {
        if (prefs.getBoolean("purge_pending", false) && clearPendingClips()) finishPurge()
    }

    private fun finishPurge() {
        // commit(false) can already have removed the flag from the in-process map.
        if (!prefs.edit().remove("purge_pending").commit()) {
            prefs.edit().putBoolean("purge_pending", true).apply()
        }
    }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<VoiceSettings> = _state.asStateFlow()
    private val _vadNotice = MutableStateFlow(prefs.all[KEY_VAD_NOTICE] as? String)
    /** Informacja o jednorazowej migracji ustawień wykrywania mowy (do zamknięcia w Ustawienia → Głos); null = brak. */
    val vadNotice: StateFlow<String?> = _vadNotice.asStateFlow()
    fun dismissVadNotice() { prefs.edit().remove(KEY_VAD_NOTICE).apply(); _vadNotice.value = null }

    /** Migracje ustawień wykrywania mowy i źródła dźwięku (patrz [VadSettingsMigration]). */
    private fun migrateVad() {
        val stored = prefs.getInt(KEY_VAD_VERSION, 0)
        val src = runCatching { CaptureSource.valueOf(prefs.getString("audio_source", null) ?: "") }.getOrDefault(CaptureSource.VOICE_RECOGNITION)
        val m = VadSettingsMigration.apply(stored, prefs.getFloat("sensitivity", 1.0f).toDouble(), prefs.getInt("silence_ms", VadParams.DEFAULT_SILENCE_MS), src)
        if (m.version == stored) return
        val e = prefs.edit().putInt(KEY_VAD_VERSION, m.version).putFloat("sensitivity", m.sensitivity.toFloat()).putInt("silence_ms", m.silenceMs).putString("audio_source", m.audioSource.name)
        if (m.message != null) e.putString(KEY_VAD_NOTICE, m.message)
        e.apply()
    }

    private fun load() = VoiceSettings(
        sttSource = runCatching { SttSource.valueOf(prefs.getString("stt_source", null) ?: "") }.getOrDefault(SttSource.GEMINI),
        geminiSttModel = prefs.getString("stt_gemini_model", "").orEmpty(),
        groqSttModel = prefs.getString("stt_groq_model", "").orEmpty(),
        silenceMs = VadParams.clampSilence(prefs.getInt("silence_ms", VadParams.DEFAULT_SILENCE_MS)),
        speakReplies = prefs.getBoolean("speak_replies", true),
        diagnostics = prefs.getBoolean("diagnostics", false),
        consentGiven = prefs.getString("stt_source", null) != SttSource.LOCAL_ONLY.name &&
            prefs.getBoolean("consent_given", false) && !prefs.getBoolean("purge_pending", false) &&
            prefs.getString("consent_source", null) == prefs.getString("stt_source", ""),
        audioSource = runCatching { CaptureSource.valueOf(prefs.getString("audio_source", null) ?: "") }.getOrDefault(CaptureSource.MIC),
        sensitivity = VadParams.clampSensitivity(prefs.getFloat("sensitivity", 1.0f).toDouble()),
        normalizeLevel = prefs.getBoolean("normalize_level", true)
    )

    fun update(s: VoiceSettings) = synchronized(prefs) {
        val old = load()
        val revoke = s.sttSource != old.sttSource || (old.consentGiven && !s.consentGiven)
        val grant = s.sttSource != SttSource.LOCAL_ONLY && !revoke && s.consentGiven && !prefs.getBoolean("purge_pending", false)
        val c = s.copy(consentGiven = grant, geminiSttModel = s.geminiSttModel.trim(), groqSttModel = s.groqSttModel.trim(), silenceMs = VadParams.clampSilence(s.silenceMs), sensitivity = VadParams.clampSensitivity(s.sensitivity))
        val editor = prefs.edit()
            .putString("consent_source", if (grant) c.sttSource.name else null)
            .putString("stt_source", c.sttSource.name).putString("stt_gemini_model", c.geminiSttModel).putString("stt_groq_model", c.groqSttModel)
            .putInt("silence_ms", c.silenceMs).putBoolean("speak_replies", c.speakReplies).putBoolean("diagnostics", c.diagnostics)
            .putBoolean("consent_given", c.consentGiven).putString("audio_source", c.audioSource.name).putFloat("sensitivity", VadParams.clampSensitivity(c.sensitivity).toFloat()).putBoolean("normalize_level", c.normalizeLevel)
        if (revoke) {
            val revoked = editor.putLong("permission_epoch", epoch + 1).putBoolean("purge_pending", true).commit()
            val purged = clearPendingClips()
            if (!revoked) {
                // Keep the gate closed across a failed flush. Retry persistence without regranting consent.
                prefs.edit().putBoolean("consent_given", false).putBoolean("purge_pending", true).apply()
            } else if (purged) finishPurge()
        } else editor.apply()
        _state.value = c
    }

    fun modify(f: (VoiceSettings) -> VoiceSettings) = synchronized(prefs) { update(f(load())) }

    private companion object { const val KEY_VAD_VERSION = "vad_version"; const val KEY_VAD_NOTICE = "vad_notice_text" }

    /** Model Gemini do rozpoznawania: wpisany w ustawieniach głosu albo — gdy pusty — model tekstowy wybrany w ustawieniach AI. */
    fun effectiveGeminiModel(config: ConfigRepository): String =
        _state.value.geminiSttModel.ifBlank { config.config.value.geminiModel }.trim()

    fun availability(config: ConfigRepository): SttAvailability {
        if (_state.value.sttSource == SttSource.LOCAL_ONLY) return SttAvailability(false, false, false, false)
        val gm = effectiveGeminiModel(config)
        return SttAvailability(
            geminiKey = config.getApiKey(AiProvider.GEMINI).isNotBlank(),
            geminiModel = gm.isNotEmpty(),
            groqKey = config.getApiKey(AiProvider.GROQ).isNotBlank(),
            groqModel = _state.value.groqSttModel.isNotBlank(),
            geminiModelIsVoice = gm.isNotEmpty() && VoiceModels.looksVoice(gm)
        )
    }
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
