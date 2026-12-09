package com.bioos.domain.cardio

import com.bioos.domain.format.PolishDates
import java.time.ZoneId
import java.util.Locale

/** Wiersz listy „Ostatnie sesje” w Cardio (etap 3.7b); [endedAtMs] = null oznacza sesję TRWAJĄCĄ (nie wolno jej usunąć). */
data class CardioSessionRow(
    val id: Long,
    val startedAtMs: Long,
    val endedAtMs: Long?,
    val distanceMeters: Double,
    val avgBpm: Int? = null,
    val zone2Pct: Int? = null,
    val hrDriftPct: Double? = null,
    val driftKind: DriftKind = DriftKind.NONE,
    val metersPerBeat: Double? = null,
    val hrr60DropBpm: Int? = null
) {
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

    fun pace(durationMs: Long, meters: Double): String? {
        if (meters < 100.0 || durationMs < 30_000L) return null
        val secPerKm = ((durationMs / 1000.0) / (meters / 1000.0)).toInt()
        if (secPerKm <= 0 || secPerKm > 3600) return null
        return String.format(Locale.forLanguageTag("pl-PL"), "%d:%02d /km", secPerKm / 60, secPerKm % 60)
    }

    /** „28.11.2026 09:15 • 12 min • 3,21 km” (oraz średnie tętno / tempo / % w Z2 / dryf / wydajność / HRR60 z telemetrii) albo „… • trwa” dla sesji w toku. */
    fun line(r: CardioSessionRow, zone: ZoneId = ZoneId.systemDefault()): String {
        val start = PolishDates.formatDateTime(r.startedAtMs, zone)
        val end = r.endedAtMs ?: return "$start • trwa"
        val durMs = end - r.startedAtMs
        val pl = Locale.forLanguageTag("pl-PL")
        val base = "$start • ${duration(durMs)} • ${km(r.distanceMeters)}"
        val hrPart = r.avgBpm?.takeIf { it > 0 }?.let { " • śr. $it bpm" }.orEmpty()
        val pacePart = pace(durMs, r.distanceMeters)?.let { " • $it" }.orEmpty()
        val z2Part = r.zone2Pct?.let { " • Z2 $it%" }.orEmpty()
        val driftLabel = if (r.driftKind == DriftKind.PA_HR) "Pa:HR" else "dryf"
        val driftPart = r.hrDriftPct?.let { String.format(pl, " • $driftLabel %+.1f%%", it) }.orEmpty()
        val effPart = r.metersPerBeat?.let { String.format(pl, " • %.2f m/skurcz", it) }.orEmpty()
        val hrrPart = r.hrr60DropBpm?.let { " • HRR60 −$it bpm" }.orEmpty()
        return base + hrPart + pacePart + z2Part + driftPart + effPart + hrrPart
    }
}
