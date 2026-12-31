package com.bioos.domain.cardio

import com.bioos.data.db.TelemetryPointEntity

internal object GpsTimeline {
    const val INTERRUPTED_NOTE = "Pomiar został przerwany. Czas zatrzymano na ostatniej próbce. Zakończ GPS, aby zachować ten odcinek. Kolejny start rozpocznie nową trasę."

    /** Osierocona sesja bez próbek nie daje minut do celu. */
    fun end(id: Long, start: Long, now: Long, samples: List<TelemetryPointEntity>, running: Boolean): Long {
        if (running) return maxOf(start, now)
        return samples.asReversed().firstOrNull {
            it.sessionId == id && it.timestampMs in start..now && it.hrStatus != "HRR60"
        }?.timestampMs ?: start
    }
}
