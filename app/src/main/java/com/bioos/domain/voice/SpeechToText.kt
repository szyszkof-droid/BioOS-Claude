package com.bioos.domain.voice

/** Źródło rozpoznawania mowy. Nazwy modeli NIE są wpisane w kodzie — podaje je użytkownik w Ustawieniach (decyzja 24). */
enum class SttSource(val label: String) {
    GEMINI("Gemini (model tekstowy z dźwiękiem na wejściu)"),
    GROQ_WHISPER("Whisper w Groq"),
    LOCAL_ONLY("Tylko lokalnie · blokuj wysyłkę")
}

/** Nagranie gotowe do wysłania: PCM 16-bit mono, [sampleRate] Hz. */
class AudioClip(val pcm: ByteArray, val sampleRate: Int) {
    val durationMs: Long get() = pcm.size / 2L * 1000L / sampleRate
}

sealed interface SttResult {
    data class Ok(val text: String) : SttResult
    /** Brak mowy w nagraniu (cisza/szum) — nie jest błędem. */
    data object Empty : SttResult
    data class Failed(val kind: SttFailure, val message: String, val details: String? = null) : SttResult
}

enum class SttFailure { CONFIG, NETWORK, AUTH, LIMIT, OTHER }

/** Wymienne źródło rozpoznawania mowy. [vocabulary] = polskie nazwy produktów pomagające w rozpoznaniu (nie zmieniają wyniku, tylko podpowiadają). */
interface SpeechToText {
    val source: SttSource
    suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult
}

/** Źródło dźwięku z mikrofonu (AudioSource): różne źródła mają różną obróbkę systemową (filtr szumu, wzmocnienie) — na części telefonów jedno z nich jest zbyt ciche. */
enum class CaptureSource(val label: String) {
    VOICE_RECOGNITION("VOICE_RECOGNITION (do rozpoznawania mowy)"),
    MIC("MIC (zwykły mikrofon)"),
    UNPROCESSED("UNPROCESSED (bez obróbki systemu)"),
    /** Tryb jak w aplikacjach do rozmów: system włącza automatyczną regulację głośności, tłumienie szumu i echa (może zmienić zachowanie VAD i rozpoznawania — mierzyć, nie zakładać poprawy). */
    VOICE_COMMUNICATION("VOICE_COMMUNICATION (jak rozmowa: AGC, tłumienie szumu i echa)")
}

/** Ustawienia głosu (Ustawienia → Głos). Pola z nazwami modeli są puste, dopóki użytkownik ich nie poda. */
data class VoiceSettings(
    val sttSource: SttSource = SttSource.GEMINI,
    /** Gemini: pusty = użyj modelu tekstowego wybranego w ustawieniach AI. */
    val geminiSttModel: String = "",
    /** Groq Whisper: nazwa modelu rozpoznawania mowy podana przez użytkownika (pusty = jawny błąd). */
    val groqSttModel: String = "",
    val silenceMs: Int = VadParams.DEFAULT_SILENCE_MS,
    /** Czytaj odpowiedzi głosem (TTS telefonu). */
    val speakReplies: Boolean = true,
    /** Tryb diagnostyczny: pomiar czasu od końca wypowiedzi do pierwszego dźwięku odpowiedzi. */
    val diagnostics: Boolean = false,
    /** Użytkownik raz potwierdził, że dźwięk idzie do dostawcy AI. */
    val consentGiven: Boolean = false,
    /** Źródło dźwięku (diagnostyka: gdy VAD nie wykrywa mowy, spróbuj innego). */
    val audioSource: CaptureSource = CaptureSource.MIC,
    /** Czułość wykrywania mowy (mnożnik, 1,0 = domyślna; patrz [VadParams.forSettings]). */
    val sensitivity: Double = 1.0,
    /** Programowe wyrównanie głośności nagrania przed rozpoznawaniem ([ClipNormalizer]); do porównania A/B w trybie diagnostycznym. */
    val normalizeLevel: Boolean = true
)

/** Co jest skonfigurowane do rozpoznawania mowy (bez ujawniania kluczy). */
data class SttAvailability(
    val geminiKey: Boolean,
    val geminiModel: Boolean,
    val groqKey: Boolean,
    val groqModel: Boolean,
    val geminiModelIsVoice: Boolean = false
) {
    fun usable(s: SttSource): Boolean = when (s) {
        SttSource.GEMINI -> geminiKey && geminiModel && !geminiModelIsVoice
        SttSource.GROQ_WHISPER -> groqKey && groqModel
        SttSource.LOCAL_ONLY -> false
    }
}

sealed interface SttChoice {
    /** [fellBack] = wybrane w Ustawieniach źródło nie jest gotowe, użyto drugiego (użytkownik dostaje o tym informację). */
    data class Ready(val source: SttSource, val fellBack: Boolean, val note: String?) : SttChoice
    data class Unavailable(val message: String) : SttChoice
}

object SttSelection {
    /** The settings screen and capture paths cannot grant a fallback provider access. */
    fun selected(preferred: SttSource, availability: SttAvailability): SttChoice {
        val option = choose(preferred, availability)
        if (option is SttChoice.Ready && option.source != preferred) {
            return SttChoice.Unavailable("Skonfiguruj ${preferred.label} albo wybierz inne źródło w Ustawieniach → Głos.")
        }
        return option
    }

    fun choose(preferred: SttSource, a: SttAvailability): SttChoice {
        // Samo żądanie offline w usłudze systemowej nie gwarantuje lokalności klipu.
        if (preferred == SttSource.LOCAL_ONLY) return SttChoice.Unavailable(
            "Brak lokalnego modelu polskiej mowy dla nagrań z Kuchni i gotowania. " +
                "Mikrofon pozostaje wyłączony. Możesz użyć klawiatury lub przycisków."
        )
        if (a.usable(preferred)) return SttChoice.Ready(preferred, false, null)
        val other = SttSource.entries.first { it != preferred }
        if (a.usable(other)) return SttChoice.Ready(other, true, "Źródło „${preferred.label}” nie jest skonfigurowane (${missing(preferred, a)}) — użyto „${other.label}”.")
        return SttChoice.Unavailable(
            "Rozpoznawanie mowy nie jest skonfigurowane. Brakuje: ${missing(preferred, a)}. " +
                "Uzupełnij w Ustawieniach → Głos (klucz API wpisujesz w Ustawieniach AI)."
        )
    }

    private fun missing(s: SttSource, a: SttAvailability): String = when (s) {
        SttSource.GEMINI -> listOfNotNull(
            "klucz Gemini".takeIf { !a.geminiKey },
            "model Gemini".takeIf { !a.geminiModel },
            "zwykły model tekstowy zamiast modelu Live (wyczyść pole lub wpisz model tekstowy z dźwiękiem na wejściu)".takeIf { a.geminiModel && a.geminiModelIsVoice }
        ).joinToString(", ")
        SttSource.LOCAL_ONLY -> "lokalny model języka polskiego"
        SttSource.GROQ_WHISPER -> listOfNotNull("klucz Groq".takeIf { !a.groqKey }, "nazwa modelu Whisper w Groq".takeIf { !a.groqModel }).joinToString(", ")
    }.ifEmpty { "nic" }
}
