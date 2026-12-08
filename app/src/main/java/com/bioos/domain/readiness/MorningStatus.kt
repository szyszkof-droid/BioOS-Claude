package com.bioos.domain.readiness

import com.bioos.domain.nutrition.WeightEntry
import java.time.Instant
import java.time.ZoneId

/**
 * Co z dzisiejszego poranka jest już zapisane (czysta funkcja, bez Androida): waga (`weight_log`, wpis z dnia), sen i gotowość (`morning_readiness`, wiersz z dnia).
 * Dzień wyznacza klucz dnia podany przez wywołującego (zapis po północy trafia na NOWY dzień, więc poprzedni dzień nie liczy się jako „zapisany”).
 * Z tego powstaje zwinięta karta na Dziś („Poranek zapisany ✓ · Zmień”) i etykieta przycisku („Zapisz poranek” / „Zaktualizuj poranek”).
 */
data class MorningStatus(val weight: Boolean, val sleep: Boolean, val readiness: Boolean) {
    /** Zapisano co najmniej jedną z trzech rzeczy. */
    val saved: Boolean get() = weight || sleep || readiness

    /** „Poranek zapisany ✓ · waga, sen, gotowość” (lista tego, co faktycznie zapisano) albo null, gdy nic. */
    fun line(): String? {
        if (!saved) return null
        val parts = listOfNotNull("waga".takeIf { weight }, "sen".takeIf { sleep }, "gotowość".takeIf { readiness })
        return "Poranek zapisany ✓ · " + parts.joinToString(", ")
    }

    fun saveLabel(): String = if (saved) "Zaktualizuj poranek" else "Zapisz poranek"

    companion object {
        fun of(dayKey: String, record: MorningRecord?, weights: List<WeightEntry>): MorningStatus = MorningStatus(
            weight = weights.any { it.dayKey == dayKey },
            sleep = record?.dayKey == dayKey && record.sleepHours != null,
            readiness = record?.dayKey == dayKey && record.readiness != null
        )

        /** Ile milisekund do najbliższej północy (lokalnej) po [nowMs] — kiedy trzeba przeliczyć „dziś”. Zawsze > 0. */
        fun msToNextMidnight(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            val now = Instant.ofEpochMilli(nowMs).atZone(zone)
            val next = now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return (next - nowMs).coerceAtLeast(1L)
        }
    }
}
