package com.bioos.domain.cardio

import com.bioos.domain.format.PolishDates
import java.time.ZoneId
import java.util.Locale

/** Wiersz listy „Ostatnie sesje” w Cardio (etap 3.7b); [endedAtMs] = null oznacza sesję TRWAJĄCĄ (nie wolno jej usunąć). */
data class CardioSessionRow(val id: Long, val startedAtMs: Long, val endedAtMs: Long?, val distanceMeters: Double) {
    val active: Boolean get() = endedAtMs == null
}

object CardioSessionText {
    const val DELETE_CONFIRM = "Usunąć sesję i jej ślad GPS? Tej operacji nie można cofnąć."
    const val EMPTY = "Brak zapisanych sesji."
    const val NOT_DELETED = "Nie usunięto: sesja trwa albo jej już nie ma."

    fun duration(ms: Long): String {
        val min = (ms / 60_000L).coerceAtLeast(0)
        return when {
            min < 1 -> "< 1 min"
            min < 60 -> "$min min"
            else -> "${min / 60} h ${min % 60} min"
        }
    }

    fun km(meters: Double): String = String.format(Locale.forLanguageTag("pl-PL"), "%.2f km", meters / 1000.0)

    /** „28.11.2026 09:15 • 12 min • 3,21 km” albo „… • trwa” dla sesji w toku. */
    fun line(r: CardioSessionRow, zone: ZoneId = ZoneId.systemDefault()): String {
        val start = PolishDates.formatDateTime(r.startedAtMs, zone)
        val end = r.endedAtMs ?: return "$start • trwa"
        return "$start • ${duration(end - r.startedAtMs)} • ${km(r.distanceMeters)}"
    }
}
