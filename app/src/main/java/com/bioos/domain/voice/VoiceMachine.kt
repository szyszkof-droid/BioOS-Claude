package com.bioos.domain.voice

/**
 * Maszyna stanów rozmowy głosowej „na przycisk” (push-to-talk). Czysta funkcja: (stan, zdarzenie) → (nowy stan, efekty do wykonania).
 * Nie zna Androida ani sieci — wykonanie efektów robi silnik ([VoiceEngine]), dzięki czemu cała logika jest testowalna na JVM
 * i ten sam automat posłuży późniejszemu silnikowi Live/Realtime (V2-4b).
 */
enum class VoicePhase {
    /** Mikrofon wyłączony. */
    IDLE,
    /** Mikrofon włączony, czekamy na początek mowy. */
    LISTENING,
    /** Wykryto mowę, nagrywamy do końca wypowiedzi (cisza ustawialnej długości). */
    CAPTURING,
    /** Nagranie wysłane do rozpoznawania mowy. */
    TRANSCRIBING,
    /** Transkrypt jest u asystenta (KitchenBrain: narzędzia, szkic). */
    THINKING,
    /** Odpowiedź czytana głosem (TTS telefonu). */
    SPEAKING
}

/** Powód utraty mikrofonu/dźwięku w trakcie rozmowy. */
enum class AudioLossReason(val message: String) {
    PHONE_CALL("Rozmowa przerwana: trwa połączenie telefoniczne albo dzwoni telefon."),
    MIC_TAKEN("Rozmowa przerwana: mikrofon zajęła inna aplikacja (albo system go wyciszył)."),
    HEADSET_CHANGED("Rozmowa przerwana: zmieniły się słuchawki lub mikrofon (podłączenie/odłączenie). Dotknij mikrofon, by zacząć od nowa."),
    NO_PERMISSION("Brak zgody na mikrofon. Zezwól w: Ustawienia → Aplikacje → BioOS → Uprawnienia."),
    APP_BACKGROUND("Rozmowa przerwana: aplikacja przestała być na ekranie (mikrofon działa tylko przy widocznej aplikacji)."),
    READ_ERROR("Rozmowa przerwana: błąd odczytu z mikrofonu.")
}

sealed interface VoiceEvent {
    /** Dotknięcie przycisku mikrofonu (znaczenie zależy od fazy). */
    data object Tap : VoiceEvent
    data object SpeechStarted : VoiceEvent
    /** Koniec wypowiedzi (cisza albo limit długości) — nagranie gotowe do wysłania. */
    data object SpeechEnded : VoiceEvent
    /** Nie padło żadne słowo w limicie czasu (VAD nie wykrył mowy); [detail] = poziomy z nagrania (dBFS) do komunikatu. */
    data class NoSpeech(val detail: String = "") : VoiceEvent
    data class Transcript(val text: String) : VoiceEvent
    /** Rozpoznawanie zwróciło pustkę (cisza, szum). */
    data object TranscriptEmpty : VoiceEvent
    data class TranscriptFailed(val message: String) : VoiceEvent
    /** Asystent skończył turę; [spoken] to krótki tekst do przeczytania (pusty = nic nie czytamy). */
    data class ReplyReady(val spoken: String) : VoiceEvent
    data class ReplyFailed(val message: String) : VoiceEvent
    data object SpeechOutputDone : VoiceEvent
    data class AudioLost(val reason: AudioLossReason) : VoiceEvent
    /** Wymuszone zatrzymanie (np. zamknięcie ekranu). */
    data object Cancel : VoiceEvent
    /** Jawne odrzucenie nagrania/pracy („Anuluj”, „Usuń nagranie”) — jedyna droga do utraty nagrania poza sukcesem rozpoznawania. */
    data object Discard : VoiceEvent
    /** Nagranie trafiło do kolejki zamiast do żywej próby (starsze nagrania jeszcze czekają) — mikrofon wolny, [message] mówi, ile czeka. */
    data class ClipQueued(val message: String) : VoiceEvent
    /** Start mikrofonu odrzucony (zgoda, zajęty, rozmowa) — nic nie nagrano. */
    data class StartRefused(val reason: AudioLossReason) : VoiceEvent
    /** Nagranie po „Stop”/utracie dźwięku jest za krótkie albo ciche — komunikat zamiast pustego wyniku, nic nie wysłano. */
    data class ClipRejected(val message: String) : VoiceEvent
}

sealed interface VoiceEffect {
    data object StartCapture : VoiceEffect
    data object StopCapture : VoiceEffect
    /** Wyślij nagranie do rozpoznawania mowy. */
    data object Transcribe : VoiceEffect
    /** Zatrzymaj mikrofon i weź to, co dotąd nagrano (flush); [note] = komunikat dla użytkownika (np. powód utraty dźwięku). */
    data class StopAndTranscribe(val note: String? = null) : VoiceEffect
    /** Jawne odrzucenie nagrania będącego w żywej próbie rozpoznawania: skasuj plik z kolejki. */
    data object DiscardLive : VoiceEffect
    data class SendToBrain(val text: String) : VoiceEffect
    data class Speak(val text: String) : VoiceEffect
    data object StopSpeaking : VoiceEffect
    /** Anuluj trwające rozpoznawanie albo turę (sieć/model). */
    data object CancelWork : VoiceEffect
    /** Potwierdzenie dotykowe (bez dźwięku). */
    data object Vibrate : VoiceEffect
    data class Notify(val message: String, val isError: Boolean) : VoiceEffect
}

data class VoiceStep(val phase: VoicePhase, val effects: List<VoiceEffect> = emptyList())

/** Rozróżnione komunikaty: „VAD nie wykrył mowy” (mikrofon/próg) ≠ „rozpoznawanie zwróciło pusty tekst” (dostawca) ≠ błąd sieci/klucza (osobny tekst z klasyfikatora błędów). */
object Messages {
    fun vadNoSpeech(detail: String) = "VAD nie wykrył mowy$detail. Dotknij mikrofon i powiedz polecenie; jeśli to się powtarza, zwiększ czułość albo zmień źródło dźwięku w Ustawieniach → Głos (tryb diagnostyczny pokazuje poziom na żywo i pozwala odsłuchać nagranie)."
    const val EMPTY_TRANSCRIPT = "Rozpoznawanie mowy zwróciło pusty tekst — nagranie było, ale dostawca nic nie rozpoznał. Spróbuj mówić głośniej i bliżej albo zmień źródło rozpoznawania w Ustawieniach → Głos."
}

object VoiceMachine {
    fun reduce(phase: VoicePhase, event: VoiceEvent): VoiceStep {
        // zdarzenia „twarde” działają w każdej fazie
        when (event) {
            is VoiceEvent.AudioLost -> return lost(phase, event.reason)
            VoiceEvent.Cancel -> return if (phase == VoicePhase.IDLE) VoiceStep(phase) else abort(phase, null, error = false)
            VoiceEvent.Discard -> return discard(phase)
            else -> Unit
        }
        return when (phase) {
            VoicePhase.IDLE -> when (event) {
                VoiceEvent.Tap -> VoiceStep(VoicePhase.LISTENING, listOf(VoiceEffect.StartCapture, VoiceEffect.Vibrate))
                else -> VoiceStep(phase) // spóźnione zdarzenia po anulowaniu są ignorowane
            }
            VoicePhase.LISTENING -> when (event) {
                VoiceEvent.SpeechStarted -> VoiceStep(VoicePhase.CAPTURING)
                is VoiceEvent.NoSpeech -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.StopCapture, VoiceEffect.Notify(Messages.vadNoSpeech(event.detail), false)))
                is VoiceEvent.StartRefused -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(event.reason.message, true)))
                // „Stop” = zakończ i wyślij to, co jest (także bez wykrytej mowy: VAD mógł nie zadziałać przy cichym głosie); za krótkie/cisza → komunikat
                VoiceEvent.Tap -> VoiceStep(VoicePhase.TRANSCRIBING, listOf(VoiceEffect.Vibrate, VoiceEffect.StopAndTranscribe()))
                else -> VoiceStep(phase)
            }
            VoicePhase.CAPTURING -> when (event) {
                VoiceEvent.SpeechEnded -> VoiceStep(VoicePhase.TRANSCRIBING, listOf(VoiceEffect.StopCapture, VoiceEffect.Vibrate, VoiceEffect.Transcribe))
                VoiceEvent.Tap -> VoiceStep(VoicePhase.TRANSCRIBING, listOf(VoiceEffect.Vibrate, VoiceEffect.StopAndTranscribe())) // „Stop” w trakcie mowy: wyślij dotychczasowe nagranie
                else -> VoiceStep(phase)
            }
            VoicePhase.TRANSCRIBING -> when (event) {
                is VoiceEvent.Transcript -> {
                    val t = event.text.trim()
                    if (t.isEmpty()) VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(Messages.EMPTY_TRANSCRIPT, false)))
                    else VoiceStep(VoicePhase.THINKING, listOf(VoiceEffect.SendToBrain(t)))
                }
                VoiceEvent.TranscriptEmpty -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(Messages.EMPTY_TRANSCRIPT, false)))
                // sieć/API: nagranie jest już w kolejce (ponawianie samo albo decyzja użytkownika) — mikrofon wolny, nic nie blokuje
                is VoiceEvent.TranscriptFailed -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(event.message, true)))
                is VoiceEvent.ClipQueued -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(event.message, false)))
                is VoiceEvent.ClipRejected -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(event.message, false)))
                // dotknięcie mikrofonu nie odrzuca już nagrania w trakcie rozpoznawania: do tego służy jawne „Anuluj” (Discard)
                else -> VoiceStep(phase)
            }
            VoicePhase.THINKING -> when (event) {
                is VoiceEvent.ReplyReady ->
                    if (event.spoken.isBlank()) VoiceStep(VoicePhase.IDLE) else VoiceStep(VoicePhase.SPEAKING, listOf(VoiceEffect.Speak(event.spoken)))
                // błąd tury (brak sieci, klucz…) pokazuje czat; tu tylko wracamy do stanu spoczynku
                is VoiceEvent.ReplyFailed -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.Notify(event.message, true)))
                VoiceEvent.Tap -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.CancelWork))
                else -> VoiceStep(phase)
            }
            VoicePhase.SPEAKING -> when (event) {
                VoiceEvent.SpeechOutputDone -> VoiceStep(VoicePhase.IDLE)
                VoiceEvent.Tap -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.StopSpeaking)) // przerwanie odpowiedzi
                else -> VoiceStep(phase)
            }
        }
    }

    /** Utrata dźwięku: w trakcie nagrywania NIE odrzucamy tego, co jest — flush do rozpoznawania; poza nagrywaniem mikrofon nie jest używany, więc trwające rozpoznawanie biegnie dalej. */
    private fun lost(phase: VoicePhase, reason: AudioLossReason): VoiceStep = when (phase) {
        VoicePhase.IDLE, VoicePhase.TRANSCRIBING, VoicePhase.THINKING -> VoiceStep(phase)
        VoicePhase.LISTENING, VoicePhase.CAPTURING ->
            if (reason == AudioLossReason.NO_PERMISSION) abort(phase, reason.message, error = true)
            else VoiceStep(VoicePhase.TRANSCRIBING, listOf(VoiceEffect.StopAndTranscribe(note = reason.message)))
        VoicePhase.SPEAKING -> abort(phase, reason.message, error = true)
    }

    /** Jawne odrzucenie („Anuluj”): nagrywanie lub żywa próba rozpoznawania. Potwierdzenie przy dłuższym nagraniu robi UI. Nagrania w kolejce usuwa osobne „Usuń nagranie”. */
    private fun discard(phase: VoicePhase): VoiceStep = when (phase) {
        VoicePhase.IDLE -> VoiceStep(phase)
        VoicePhase.LISTENING, VoicePhase.CAPTURING -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.StopCapture))
        VoicePhase.TRANSCRIBING -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.CancelWork, VoiceEffect.DiscardLive))
        VoicePhase.THINKING -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.CancelWork))
        VoicePhase.SPEAKING -> VoiceStep(VoicePhase.IDLE, listOf(VoiceEffect.StopSpeaking))
    }

    private fun abort(phase: VoicePhase, message: String?, error: Boolean): VoiceStep {
        val effects = buildList {
            when (phase) {
                VoicePhase.LISTENING, VoicePhase.CAPTURING -> add(VoiceEffect.StopCapture)
                VoicePhase.TRANSCRIBING, VoicePhase.THINKING -> add(VoiceEffect.CancelWork)
                VoicePhase.SPEAKING -> add(VoiceEffect.StopSpeaking)
                VoicePhase.IDLE -> Unit
            }
            if (message != null) add(VoiceEffect.Notify(message, error))
        }
        return VoiceStep(VoicePhase.IDLE, effects)
    }
}
