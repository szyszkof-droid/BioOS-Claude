package com.bioos.domain.nutrition

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Klucze dni "yyyy-MM-dd" (ten sam format co `nutrition_logs.dayKey`) i arytmetyka dat. Czysty Kotlin. */
object DayKeys {
    fun of(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().toString()

    fun parse(key: String): LocalDate = LocalDate.parse(key)

    fun plusDays(key: String, days: Long): String = parse(key).plusDays(days).toString()

    /** Liczba dni od [from] do [to] (dodatnia, gdy [to] jest późniejsze). */
    fun daysBetween(from: String, to: String): Long = ChronoUnit.DAYS.between(parse(from), parse(to))
}

/** Jeden wpis wagi na dzień (seria do trendu i adaptacyjnego TDEE). */
data class WeightEntry(val dayKey: String, val weightKg: Float)

/** Suma zalogowanych kalorii z jednego dnia. */
data class DayIntake(val dayKey: String, val kcal: Int)
