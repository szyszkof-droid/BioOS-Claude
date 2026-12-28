package com.bioos.modules.cardio_gps

import android.location.Location
import com.bioos.data.db.TelemetryPointEntity
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline

/** Room zwraca nową listę także po dopisaniu pojedynczej próbki. Korekta
 * w środku śladu wymaga ponownego zbudowania widoku od początku. */
internal class RouteCursor {
    private var previous = emptyList<TelemetryPointEntity>()
    private var last: TelemetryPointEntity? = null

    fun append(points: List<TelemetryPointEntity>, reset: () -> Unit,
               edge: (TelemetryPointEntity, TelemetryPointEntity) -> Unit): TelemetryPointEntity? {
        val offset = if (previous.size <= points.size && previous == points.subList(0, previous.size)) previous.size
        else {
            reset()
            last = null
            0
        }
        for (i in offset until points.size) {
            val p = points[i]
            if (p.latitude == null || p.longitude == null) continue
            last?.let { edge(it, p) }
            last = p
        }
        previous = points
        return last
    }
}

internal class RouteDistance {
    private val cursor = RouteCursor()
    private var total = 0.0
    fun calculate(points: List<TelemetryPointEntity>): Double {
        val result = FloatArray(1)
        cursor.append(points, { total = 0.0 }) { a, b ->
            Location.distanceBetween(a.latitude!!, a.longitude!!, b.latitude!!, b.longitude!!, result)
            total += result[0]
        }
        return total
    }
}

/** Kolor należy do końca odcinka. Łącz tylko kolejne odcinki tego samego koloru. */
internal class RouteLayer(private val map: MapView) {
    private val cursor = RouteCursor()
    private var tail: Polyline? = null
    private var count = 0
    private fun geo(p: TelemetryPointEntity) = GeoPoint(p.latitude!!, p.longitude!!)

    fun update(points: List<TelemetryPointEntity>, colorFor: (Int?) -> Int): GeoPoint? {
        val added = mutableListOf<Polyline>()
        val last = cursor.append(points, { map.overlays.clear(); tail = null }) { a, b ->
            val color = colorFor(b.bpm)
            val line = tail
            if (line == null || color != line.outlinePaint.color || count >= 128) {
                tail = Polyline(map).apply {
                    setPoints(listOf(geo(a), geo(b)))
                    outlinePaint.strokeWidth = 11f
                    outlinePaint.color = color
                    added.add(this)
                }
                count = 1
            } else {
                line.addPoint(geo(b))
                count++
            }
        }
        if (added.isNotEmpty()) map.overlays.addAll(added)
        return last?.let(::geo)
    }
}
