package com.bioos.audit

import com.bioos.data.db.TelemetryPointEntity
import com.bioos.domain.cardio.GpsTimeline
import com.bioos.modules.cardio_gps.RouteCursor
import org.junit.Assert.*
import org.junit.Test

class InterruptedTrackTest {
    private fun point(t: Long) = TelemetryPointEntity(sessionId = 8, timestampMs = t,
        latitude = 49.0, longitude = 20.0 + t / 1e7)

    @Test fun noSamplesGivesNoMinutes() {
        assertEquals(9000L, GpsTimeline.end(8, 9000L, 600000L, emptyList(), false))
    }

    @Test fun countOnlyCurrentSessionBeforeSignalLoss() {
        val samples = listOf(point(1000), point(11000), point(13000).copy(sessionId = 9),
            point(17000).copy(hrStatus = "HRR60"), point(9_000_000))
        assertEquals(11000L, GpsTimeline.end(8, 1000L, 1_300_000L, samples, false))
        assertEquals(1_300_000L, GpsTimeline.end(8, 1000L, 1_300_000L, samples, true))
    }

    @Test fun appendToLongTrackProcessesOnlyNewEdges() {
        val cursor = RouteCursor()
        val path = (1..10000L).map(::point)
        var calls = 0
        fun append(all: List<TelemetryPointEntity>) {
            cursor.append(all, { fail("unexpected reset") }) { _, _ -> calls++ }
        }
        append(path)
        assertEquals(9999, calls)
        calls = 0
        append(path.toList())
        append(path + point(10001))
        assertEquals(1, calls)
    }

    @Test fun correctionAndRemovalDiscardOldGeometry() {
        val cursor = RouteCursor()
        val edges = mutableListOf<Pair<Long,Long>>()
        fun replace(vararg samples: TelemetryPointEntity) {
            cursor.append(samples.toList(), { edges.clear() }) { a, b -> edges += a.timestampMs to b.timestampMs }
        }
        replace(point(1), point(2), point(3))
        replace(point(1), point(2).copy(latitude = null), point(4))
        assertEquals(listOf(1L to 4L), edges)
        replace()
        assertTrue(edges.isEmpty())
    }
}
