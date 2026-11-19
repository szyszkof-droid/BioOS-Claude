package com.bioos.domain.format

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Daty w całej aplikacji: dd.mm.rrrr (z godziną: dd.mm.rrrr HH:mm). Wewnętrznie dni to klucze „rrrr-mm-dd” ([com.bioos.domain.nutrition.DayKeys]) — tu jest jedyne
 * miejsce zamiany na zapis dla użytkownika i z powrotem (pole tekstowe z maską). Czysty Kotlin.
 */
object PolishDates {
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)
    private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm")

    fun format(date: LocalDate): String = DAY.format(date)
    fun formatDayKey(dayKey: String): String = runCatching { format(LocalDate.parse(dayKey)) }.getOrDefault(dayKey)
    fun format(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String = DAY.format(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate())
    fun formatDateTime(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String = DAY_TIME.format(Instant.ofEpochMilli(epochMs).atZone(zone))

    /** „dd.mm.rrrr” → klucz dnia „rrrr-mm-dd”; null, gdy tekst nie jest prawdziwą datą (np. 31.02.2026, 5.3.26). */
    fun parseToDayKey(text: String): String? = runCatching { LocalDate.parse(text.trim(), DAY).toString() }.getOrNull()

    /**
     * Maska pola tekstowego: zostawia tylko cyfry (maks. 8) i wstawia kropki po dniu i miesiącu — wpisywanie „05032026” daje „05.03.2026”.
     * Wpisane już kropki i inne znaki są ignorowane, więc kasowanie i wklejanie działają.
     */
    fun mask(input: String): String {
        val d = input.filter { it.isDigit() }.take(8)
        return buildString {
            d.forEachIndexed { i, c -> if (i == 2 || i == 4) append('.'); append(c) }
        }
    }

    /** Komunikat o błędzie w polu daty albo null, gdy pole jest poprawne albo jeszcze puste. */
    fun error(text: String): String? = when {
        text.isBlank() -> null
        text.length < 10 -> "Wpisz datę w formacie dd.mm.rrrr (np. 05.03.2026)."
        parseToDayKey(text) == null -> "To nie jest prawdziwa data (format dd.mm.rrrr)."
        else -> null
    }
}
