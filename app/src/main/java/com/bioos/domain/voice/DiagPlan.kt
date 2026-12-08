package com.bioos.domain.voice

/**
 * Plan sesji nagrań testowych (diagnostyka mikrofonu; 2026-11-25, 29 pozycji w kolejności nagrywania): W01–W20 („Hej Bajo” z różnych odległości i w różnych warunkach), WK01–WK05 („Hej Bajo” + krótka komenda: bramka i koniec wypowiedzi),
 * N03–N05 (tło bez słowa wywołującego: telewizor, rozmowa obok, garnki i szuflady) oraz C01 (ok. 3 min ciągłej mowy wg scenariusza na ekranie). Nagrania służą WYŁĄCZNIE do testów ścieżki audio i nigdzie nie są wysyłane.
 * Każda pozycja ma wszystko, co użytkownik ma zobaczyć na ekranie: dokładny tekst do powiedzenia, odległość od telefonu, warunek, odliczanie przed startem (czas na odejście na odległość) i sposób zakończenia.
 */
enum class DiagKind(val prefix: String, val maxSeconds: Int, val autoStopSeconds: Int?, val stopOnSpeechEnd: Boolean) {
    /** „Hej Bajo”: koniec po wykryciu końca mowy (cisza kończąca z ustawień) albo po limicie. */
    WAKE("W", 8, null, true),
    /** „Hej Bajo” + komenda: jak WAKE, dłuższy limit i dłuższa cisza kończąca (bez ucięcia po haśle). */
    COMMAND("WK", 12, null, true),
    /** Tło bez słowa wywołującego: kończy się samo po zadanym czasie. */
    NOISE("N", 90, 60, false),
    /** Ciągła mowa wg scenariusza: kończy się samo po 3 min. */
    CONTINUOUS("C", 300, 180, false)
}

data class DiagItem(
    val name: String,
    val kind: DiagKind,
    /** Dokładny tekst do powiedzenia; null = nic nie mówić (tło) albo scenariusz na ekranie (C01). */
    val say: String?,
    /** Odległość od telefonu z podpowiedzią. */
    val distance: String,
    /** Warunek: okap, telewizor, cisza… */
    val condition: String,
    /** Odliczanie przed startem nagrywania w sekundach (czas na odejście na odległość). */
    val countdownSec: Int,
    val note: String? = null,
    /** Cisza kończąca wypowiedź dla tej pozycji (ms); null = z ustawień. */
    val silenceMsOverride: Int? = null
) {
    /** Opis do pliku `<nazwa>_opis.txt`. */
    val instruction: String
        get() = buildString {
            append(if (say != null) "Powiedz: „$say” " else "Bez słów użytkownika ")
            append("• odległość: $distance • warunek: $condition")
            kind.autoStopSeconds?.let { append(" • czas: $it s") }
            note?.let { append(" • $it") }
        }
    val autoStopSec: Int? get() = kind.autoStopSeconds
}

object DiagPlan {
    const val DISTANCE_HINT = "Długość ramienia = ok. 0,5 m, dwie wyciągnięte ręce = ok. 1 m."
    private const val QUIET = "okap wyłączony, cisza w pomieszczeniu"
    private const val HEJ = "Hej Bajo."

    private val commands = listOf(
        "Hej Bajo, dodaj dwa jajka.", "Hej Bajo, dodaj sto gramów twarogu.", "Hej Bajo, szklanka mleka.",
        "Hej Bajo, dodaj dwie łyżki oliwy.", "Hej Bajo, dodaj dwieście gramów jogurtu naturalnego."
    )

    val items: List<DiagItem> = buildList {
        // W01–W20: 5× 0,5 m, 5× 1 m, 4× 1,5 m, 3× 2 m (okap wyłączony), 2× 1 m przy włączonym okapie, 1× 3 m cicho w cichym pomieszczeniu
        fun w(n: Int, distance: String, condition: String, countdown: Int, note: String? = "Mów normalnie. Po wypowiedzeniu ok. 1 s ciszy.") =
            add(DiagItem("W%02d".format(n), DiagKind.WAKE, HEJ, distance, condition, countdown, note))
        for (i in 1..5) w(i, "ok. 0,5 m (długość ramienia)", QUIET, 2)
        for (i in 6..10) w(i, "ok. 1 m (dwie wyciągnięte ręce)", QUIET, 4)
        for (i in 11..14) w(i, "ok. 1,5 m (ramię i pół; dwa kroki od telefonu)", QUIET, 6)
        for (i in 15..17) w(i, "ok. 2 m (trzy kroki od telefonu)", QUIET, 7)
        for (i in 18..19) w(i, "ok. 1 m (dwie wyciągnięte ręce)", "okap WŁĄCZONY (typowy bieg)", 4)
        w(20, "ok. 3 m (cztery–pięć kroków od telefonu)", "cichy pokój, okap wyłączony", 9, "Mów CICHO (jak wieczorem). Po wypowiedzeniu ok. 1 s ciszy.")
        commands.forEachIndexed { i, t ->
            add(DiagItem("WK%02d".format(i + 1), DiagKind.COMMAND, t, "ok. 1 m (dwie wyciągnięte ręce)", QUIET, 4, "Mów płynnie, bez przerwy po „Hej Bajo”.", silenceMsOverride = 1000))
        }
        add(DiagItem("N03", DiagKind.NOISE, null, "telefon ok. 2 m od telewizora", "telewizor WŁĄCZONY (zwykły program z mową, głośność jak do oglądania); nic nie mów", 5, "Nagranie trwa 60 s i kończy się samo."))
        add(DiagItem("N04", DiagKind.NOISE, null, "telefon na blacie, rozmowa 1–2 m od niego", "rozmowa obok o czymś niezwiązanym z gotowaniem (dwie osoby albo podcast); Ty nic nie mów", 5, "Nagranie trwa 60 s i kończy się samo. Nikt nie mówi „Hej Bajo”."))
        add(DiagItem("N05", DiagKind.NOISE, null, "telefon na blacie, hałas 0,5–1 m od niego", "garnki, pokrywki, szuflady, nóż na desce — BEZ ŻADNYCH SŁÓW", 5, "Nagranie trwa 60 s i kończy się samo."))
        add(DiagItem("C01", DiagKind.CONTINUOUS, null, "ok. 1 m (dwie wyciągnięte ręce)", QUIET, 4, "Czytaj na głos tekst, który pojawia się na ekranie (scenariusz ok. 3 min). Nagranie kończy się samo."))
    }

    fun byName(name: String): DiagItem? = items.firstOrNull { it.name == name }
    fun indexOf(name: String): Int = items.indexOfFirst { it.name == name }
}

/** Rodzaj wskazówki w scenariuszu C01. */
enum class CueKind(val label: String) {
    DICTATE("DO ASYSTENTA — powiedz:"), ASIDE("ROZMOWA OBOK (nie do telefonu) — powiedz do kogoś:"), CORRECTION("POPRAWKA — powiedz:"), WAIT("PRZERWA — poczekaj, nic nie mów"), END("KONIEC — nic nie mów do końca nagrania")
}

data class Cue(val atSec: Int, val kind: CueKind, val text: String)

/** Stan scenariusza w danej sekundzie: bieżąca wskazówka (null przed pierwszą), numer, sekundy do następnej. */
data class CueState(val current: Cue?, val index: Int, val total: Int, val nextInSec: Int?, val next: Cue?)

/**
 * Scenariusz C01 (ok. 3 min): 8 wypowiedzi ze składnikami (przerwy 5–10 s po wypowiedzi), dwie rozmowy „obok” niezwiązane z jedzeniem i jedna poprawka w trakcie.
 * Użytkownik czyta tekst, który się pojawia na ekranie; czas wskazówek jest sztywny (wizualnie, bez dźwięków).
 */
object C01Scenario {
    const val DURATION_SEC = 180

    val cues: List<Cue> = listOf(
        Cue(2, CueKind.DICTATE, "Dodaj sto gramów twarogu półtłustego."),
        Cue(14, CueKind.DICTATE, "Dwie łyżki oliwy z oliwek."),
        Cue(26, CueKind.DICTATE, "Jajka M, trzy sztuki."),
        Cue(38, CueKind.ASIDE, "Kochanie, gdzie są kluczyki od samochodu?"),
        Cue(52, CueKind.DICTATE, "Sto pięćdziesiąt gramów cebuli."),
        Cue(64, CueKind.DICTATE, "Szklanka mleka."),
        Cue(76, CueKind.CORRECTION, "Nie, to było mleko dwa procent."),
        Cue(90, CueKind.ASIDE, "Zaraz wracam, tylko odbiorę telefon."),
        Cue(104, CueKind.DICTATE, "Dodaj jeszcze kakao Deco Moreno, dziesięć gramów."),
        Cue(118, CueKind.DICTATE, "Dwieście gramów jogurtu naturalnego Bakoma."),
        Cue(132, CueKind.DICTATE, "Pół szklanki mąki pszennej."),
        Cue(146, CueKind.DICTATE, "Usuń cebulę."),
        Cue(158, CueKind.DICTATE, "Ile to razem?"),
        Cue(170, CueKind.END, "Nic nie mów do końca nagrania.")
    )

    fun stateAt(elapsedSec: Int): CueState {
        val idx = cues.indexOfLast { it.atSec <= elapsedSec }
        val next = cues.getOrNull(idx + 1)
        return CueState(cues.getOrNull(idx), idx, cues.size, next?.let { (it.atSec - elapsedSec).coerceAtLeast(0) }, next)
    }
}

/** Postęp sesji: pierwsza pozycja bez nagrania i bez „Pomiń”, podsumowanie. Czyste funkcje (testowane). */
object DiagSession {
    fun firstPending(done: Set<String>, skipped: Set<String>, items: List<DiagItem> = DiagPlan.items): Int =
        items.indexOfFirst { it.name !in done && it.name !in skipped }.let { if (it < 0) items.size else it }

    fun doneCount(done: Set<String>, items: List<DiagItem> = DiagPlan.items): Int = items.count { it.name in done }

    fun summary(done: Set<String>, skipped: Set<String>, items: List<DiagItem> = DiagPlan.items): String {
        val d = doneCount(done, items); val s = items.count { it.name in skipped && it.name !in done }
        return "Gotowe: $d z ${items.size}" + if (s > 0) " (pominięte: $s)" else ""
    }

    /** Nagrywanie ma się zakończyć samo: po zadanym czasie albo po wykryciu końca mowy. */
    fun shouldAutoStop(item: DiagItem, elapsedMs: Long, speechStarted: Boolean, speechEnded: Boolean): Boolean {
        val timeMs = item.kind.autoStopSeconds?.let { it * 1000L } ?: item.kind.maxSeconds * 1000L
        if (elapsedMs >= timeMs) return true
        return item.kind.stopOnSpeechEnd && speechStarted && speechEnded
    }
}

/** Kontrola ustawień przed sesją: źródło MIC, czułość i cisza kończąca domyślne nowego detektora. */
object DiagPrecheck {
    fun problems(s: VoiceSettings): List<String> = buildList {
        if (s.audioSource != CaptureSource.MIC) add("Źródło dźwięku to ${s.audioSource.name}, a do sesji ma być MIC.")
        if (Math.abs(s.sensitivity - 1.0) > 1e-6) add("Czułość to ×${"%.2f".format(java.util.Locale.US, s.sensitivity)}, a ma być ×1,00 (domyślna).")
        if (s.silenceMs != VadParams.DEFAULT_SILENCE_MS) add("Cisza kończąca to ${s.silenceMs} ms, a ma być ${VadParams.DEFAULT_SILENCE_MS} ms (domyślna).")
    }

    fun fixed(s: VoiceSettings): VoiceSettings = s.copy(audioSource = CaptureSource.MIC, sensitivity = 1.0, silenceMs = VadParams.DEFAULT_SILENCE_MS)
}
