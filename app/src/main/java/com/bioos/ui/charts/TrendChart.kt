package com.bioos.ui.charts

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import com.bioos.domain.nutrition.DayKeys
import java.util.Locale

/** Punkt wykresu: dzień ("yyyy-MM-dd") i wartość. */
data class ChartPoint(val dayKey: String, val value: Double)

/** Czyste obliczenia wykresu (testowane na JVM). */
object ChartMath {
    data class Bounds(val minX: Long, val maxX: Long, val minY: Double, val maxY: Double)

    /** Zakres osi z marginesem na wartościach (płaska seria dostaje sztuczne ±0,5, żeby linia nie leżała na krawędzi). */
    fun bounds(points: List<ChartPoint>, extra: List<ChartPoint> = emptyList()): Bounds? {
        val all = points + extra
        if (all.isEmpty()) return null
        val days = all.map { DayKeys.parse(it.dayKey).toEpochDay() }
        val ys = all.map { it.value }
        var lo = ys.min()
        var hi = ys.max()
        if (hi - lo < 1e-9) { lo -= 0.5; hi += 0.5 } else { val pad = (hi - lo) * 0.1; lo -= pad; hi += pad }
        return Bounds(days.min(), days.max(), lo, hi)
    }

    /** Współrzędne punktu na płótnie o wymiarach [w] × [h]. */
    fun toXY(p: ChartPoint, b: Bounds, w: Float, h: Float): Offset {
        val x = if (b.maxX == b.minX) w / 2f else (DayKeys.parse(p.dayKey).toEpochDay() - b.minX).toFloat() / (b.maxX - b.minX) * w
        val y = h - ((p.value - b.minY) / (b.maxY - b.minY)).toFloat() * h
        return Offset(x, y)
    }

    /** Zmiana między pierwszym a ostatnim punktem (null przy < 2 punktach). */
    fun change(points: List<ChartPoint>): Double? = if (points.size < 2) null else points.last().value - points.first().value
}

/**
 * Wykres trendu: linia z punktami (seria główna) i opcjonalna druga seria (np. surowe wagi pod średnią 7-dniową).
 * Zamiast pojedynczej liczby pokazuje przebieg w czasie, zakres osi i zmianę w okresie.
 */
@Composable
fun TrendChart(
    title: String,
    unit: String,
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    secondary: List<ChartPoint> = emptyList(),
    decimals: Int = 1,
    lineColor: Color = Color(0xFF4ADE80),
    secondaryColor: Color = Color(0xFF60A5FA)
) {
    val fmt = { v: Double -> String.format(Locale.forLanguageTag("pl-PL"), "%.${decimals}f", v) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val change = ChartMath.change(points)
        Text(
            title + (points.lastOrNull()?.let { " — ${fmt(it.value)} $unit" } ?: "") +
                (change?.let { " (${if (it >= 0) "+" else ""}${fmt(it)} $unit od ${points.first().dayKey})" } ?: ""),
            style = MaterialTheme.typography.titleSmall
        )
        val bounds = ChartMath.bounds(points, secondary)
        if (bounds == null || points.isEmpty()) {
            Text("Brak danych — wpisz pomiary, a pojawi się trend.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            return@Column
        }
        if (points.size < 2) {
            Text("Jeden punkt to jeszcze nie trend — potrzebny kolejny pomiar.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
        val gridColor = Color(0x33FFFFFF)
        val textColor = Color(0xFF9CA3AF).hashCode()
        Canvas(modifier = Modifier.fillMaxWidth().height(140.dp)) {
            val w = size.width
            val h = size.height
            for (i in 0..2) drawLine(gridColor, Offset(0f, h * i / 2f), Offset(w, h * i / 2f), strokeWidth = 1f)
            if (secondary.isNotEmpty()) {
                secondary.forEach { drawCircle(secondaryColor.copy(alpha = 0.55f), radius = 4f, center = ChartMath.toXY(it, bounds, w, h)) }
            }
            if (points.size >= 2) {
                val path = Path()
                points.forEachIndexed { i, p ->
                    val o = ChartMath.toXY(p, bounds, w, h)
                    if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(path, lineColor, style = Stroke(width = 5f))
            }
            points.forEach { drawCircle(lineColor, radius = 6f, center = ChartMath.toXY(it, bounds, w, h)) }
            drawIntoCanvas { canvas ->
                val paint = Paint().apply { color = textColor; textSize = 26f; isAntiAlias = true }
                canvas.nativeCanvas.drawText(fmt(bounds.maxY), 4f, 24f, paint)
                canvas.nativeCanvas.drawText(fmt(bounds.minY), 4f, h - 6f, paint)
            }
        }
        val unitLabel = com.bioos.domain.nutrition.HistoryView.plural(points.size, "pomiar", "pomiary", "pomiarów")
        Text("${com.bioos.domain.format.PolishDates.formatDayKey(points.first().dayKey)}  →  ${com.bioos.domain.format.PolishDates.formatDayKey(points.last().dayKey)}  (${points.size} $unitLabel)", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }
}
