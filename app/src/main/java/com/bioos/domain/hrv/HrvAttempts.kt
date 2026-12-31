package com.bioos.domain.hrv

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Projekcja sesji bez surowych odstępów R-R. Pora subiektywnej oceny snu może być inna. */
data class HrvAttempt(
    val id: Long, val startedAtMs: Long, val accepted: Boolean, val beatCount: Int, val validBeatCount: Int
)

data class HrvAttempts(val title: String?, val details: String?) {
    companion object {
        fun describe(
            attempts: List<HrvAttempt>, chosen: Long?, zone: ZoneId = ZoneId.systemDefault()
        ): HrvAttempts {
            if (attempts.isEmpty()) return HrvAttempts(null, null)
            val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
            fun HrvAttempt.time() = formatter.format(Instant.ofEpochMilli(startedAtMs))
            val selected = attempts.firstOrNull { it.id == chosen && it.accepted }
            val latest = attempts.maxWith(compareBy(HrvAttempt::startedAtMs, HrvAttempt::id))
            val unusable = attempts.count { !it.accepted }
            val note = buildList {
                add("Próby dzisiaj · ${attempts.size}")
                if (selected != null) {
                    add("HRV dnia z ${selected.time()} · poprawne uderzenia ${selected.validBeatCount}/${selected.beatCount}")
                } else add("Brak przyjętego wyniku dnia")
                if (unusable > 0) add("Odrzucone pomiary · $unusable")
                if (!latest.accepted) add("Ostatnia próba ${latest.time()} · niewystarczająca jakość sygnału, bez zmiany wyniku")
                if (selected == null || attempts.size > 1) add("Porównanie jest mniej pewne. Pojedynczy pomiar nie zmienia planu.")
            }.joinToString("\n")
            return HrvAttempts(selected?.let { "Pomiar dnia · ${it.time()}" }, note)
        }
    }
}
