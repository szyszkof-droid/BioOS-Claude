package com.bioos.domain.voice

import java.io.ByteArrayOutputStream

/** Czyszczenie wyniku rozpoznawania mowy: usuwa opakowanie modelu (cudzysłowy, „Transkrypcja:”, znaczniki ciszy) i znane „halucynacje” Whispera na ciszy. */
object TranscriptCleanup {
    private val PREFIX = Regex("^\\s*(transkrypcja|transkrypt|tekst|rozpoznany tekst|transcript|transcription)\\s*[:\\-–]\\s*", RegexOption.IGNORE_CASE)
    private val BRACKETS = Regex("[\\[(][^\\])]{0,40}(cisza|muzyka|szum|silence|music|noise|brak mowy)[^\\])]{0,40}[\\])]", RegexOption.IGNORE_CASE)

    /** Zdania, które Whisper często „dopisuje” do ciszy/szumu (po polsku i angielsku). Porównanie po normalizacji, tylko gdy to CAŁY wynik. */
    private val HALLUCINATIONS = setOf(
        "dziękuję za uwagę", "dziękuję za obejrzenie", "dziękuję za oglądanie", "dzięki za oglądanie", "dziękuję",
        "napisy stworzone przez społeczność amara.org", "napisy stworzone przez społeczność amara org", "napisy wykonane przez społeczność amara.org",
        "tłumaczenie i napisy", "subskrybuj", "do zobaczenia", "do zobaczenia w następnym odcinku", "cześć",
        "thanks for watching", "thank you for watching", "thank you", "subtitles by the amara.org community"
    )

    /** @return czysty tekst albo null, gdy to cisza/halucynacja/nic. */
    fun clean(raw: String): String? {
        var t = raw.trim()
        t = PREFIX.replace(t, "")
        t = BRACKETS.replace(t, " ")
        t = t.trim().trim('"', '„', '”', '“', '«', '»', '\'').trim()
        t = t.replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return null
        val norm = t.lowercase().trimEnd('.', '!', '?', ',', ' ')
        if (norm in HALLUCINATIONS) return null
        if (norm.all { !it.isLetterOrDigit() }) return null
        return t
    }
}

/**
 * Tekst do przeczytania głosem: krótko, bez szkicu i liczb. Cały szczegół jest na ekranie (czat + szkic); głos daje tylko sedno.
 * Liczby odżywcze nie dochodzą tu w ogóle (NumberGuard), a ilości składników nie są czytane (zdania z ≥ 2 liczbami są pomijane).
 */
object SpokenReply {
    const val MAX_CHARS = 220
    const val PROPOSAL_PREFIX = "Propozycja przepisu"

    fun forProposal(name: String): String = "$PROPOSAL_PREFIX: ${name.trim()}. Szczegóły i przyciski są na ekranie."

    fun from(reply: String): String {
        val noApp = reply.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("Z aplikacji", ignoreCase = true) && !it.startsWith("•") && !it.startsWith("-") && !it.startsWith("*") && !it.startsWith("#") }
            .joinToString(" ")
        val plain = noApp.replace(Regex("[*_`>#]+"), "").replace(Regex("\\s+"), " ").trim()
        if (plain.isEmpty()) return ""
        val sentences = plain.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        val kept = sentences.filter { numberCount(it) < 2 }
        val out = StringBuilder()
        for (s in kept) {
            if (out.isNotEmpty() && out.length + 1 + s.length > MAX_CHARS) break
            if (out.isEmpty() && s.length > MAX_CHARS) { out.append(s.take(MAX_CHARS).substringBeforeLast(' ')); break }
            if (out.isNotEmpty()) out.append(' ')
            out.append(s)
        }
        return out.toString().trim()
    }

    private fun numberCount(s: String) = Regex("\\d+([.,]\\d+)?").findAll(s).count()
}

/** Zapis PCM 16-bit mono do pliku WAV w pamięci (nagrania nie są zapisywane na dysku). */
object Wav {
    fun encode(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun int(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF) }
        fun short(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        out.write("RIFF".toByteArray()); int(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); int(16); short(1); short(1); int(sampleRate); int(sampleRate * 2); short(2); short(16)
        out.write("data".toByteArray()); int(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }

    /** Odczyt pliku zapisanego przez [encode] (nagłówek 44 B, PCM 16-bit mono); null = uszkodzony/obcy plik. */
    fun decode(bytes: ByteArray): AudioClip? {
        if (bytes.size < 46 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        val rate = (bytes[24].toInt() and 0xFF) or ((bytes[25].toInt() and 0xFF) shl 8) or ((bytes[26].toInt() and 0xFF) shl 16) or ((bytes[27].toInt() and 0xFF) shl 24)
        if (rate !in 8_000..48_000) return null
        val pcm = bytes.copyOfRange(44, bytes.size - (bytes.size - 44) % 2)
        return AudioClip(pcm, rate)
    }
}

/** Podpowiedź słownikowa dla rozpoznawania mowy: polskie nazwy produktów (z bazy użytkownika), bez duplikatów, w limicie długości. */
object SttVocabulary {
    const val MAX_TERMS = 120
    const val MAX_CHARS = 1400

    fun build(productNames: List<String>): List<String> {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        var chars = 0
        for (n in productNames) {
            val t = n.trim()
            if (t.length < 3 || t.length > 40 || !seen.add(t.lowercase())) continue
            if (out.size >= MAX_TERMS || chars + t.length + 2 > MAX_CHARS) break
            out += t; chars += t.length + 2
        }
        return out
    }

    fun asPrompt(terms: List<String>): String =
        if (terms.isEmpty()) "Dodaj składniki: jajka, twaróg półtłusty, płatki owsiane, mleko 2%, masło orzechowe, pierś z kurczaka, ryż basmati."
        else "Dodaj składniki: " + terms.joinToString(", ") + "."
}

/** Stan mikrofonu z systemu (bez nagrywania) do panelu diagnostycznego i opisu możliwych przyczyn braku wykrycia mowy. */
data class MicProbeInfo(val permissionGranted: Boolean, val audioMode: String, val activeRecordings: Int, val micMuted: Boolean, val inputs: List<String>) {
    /** Czy coś już teraz blokuje albo utrudnia nagrywanie (uprawnienie, rozmowa, wyciszenie). */
    val problems: List<String>
        get() = buildList {
            if (!permissionGranted) add("brak zgody na mikrofon (Ustawienia → Aplikacje → BioOS → Uprawnienia)")
            if (audioMode.startsWith("rozmowa") || audioMode.startsWith("dzwonek") || audioMode.startsWith("komunikator")) add("trwa rozmowa lub dzwoni telefon (tryb dźwięku: $audioMode)")
            if (micMuted) add("mikrofon jest wyciszony w systemie")
            if (activeRecordings > 0) add("w systemie jest już $activeRecordings aktywne nagrywanie (inna aplikacja lub asystent głosowy może zajmować mikrofon)")
        }

    fun text(): String = buildString {
        append("Uprawnienie: ${if (permissionGranted) "jest" else "BRAK"} • tryb dźwięku: $audioMode • aktywne nagrywania: ${if (activeRecordings < 0) "nieznane" else activeRecordings.toString()}")
        append(" • mikrofon wyciszony: ${if (micMuted) "TAK" else "nie"} • wejścia: ${inputs.ifEmpty { listOf("brak danych") }.joinToString()}")
        if (problems.isNotEmpty()) append("\nMożliwe przeszkody: ${problems.joinToString("; ")}.")
    }
}
