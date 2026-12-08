package com.bioos.ui.newui

import android.graphics.Matrix
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.domain.products.LabelEdit
import com.bioos.domain.products.CaptureBasis
import com.bioos.domain.products.CaptureValue
import com.bioos.domain.products.LabelPlausibility
import com.bioos.domain.products.LabelTable
import com.bioos.domain.products.OcrRows
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.PosLine

// OCR uses the upright analysis image. Preview and analysis can have different sensor crops.
internal fun labelToPreview(width: Int, height: Int, rotation: Int, sensorToBuffer: Matrix, sensorToView: Matrix): Matrix? {
    val upright = Matrix().apply { setRotate(rotation.toFloat()) }
    val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
    upright.mapRect(bounds)
    upright.postTranslate(-bounds.left, -bounds.top)
    val sensorToUpright = Matrix().apply { setConcat(upright, sensorToBuffer) }
    val uprightToSensor = Matrix()
    if (!sensorToUpright.invert(uprightToSensor)) return null
    return Matrix().apply { setConcat(sensorToView, uprightToSensor) }
}

internal data class LiveLabelRow(val box: PosLine, val reading: CaptureValue)

internal fun liveLabelRows(lines: List<PosLine>): List<LiveLabelRow> {
    val rows = OcrRows.group(lines)
    val byField = rows.groupBy { LabelTable.fieldFor(PolishText.fold(it.text)) }
    val reading = LabelTable.parse(rows.joinToString("\n") { it.text })
    val invalid = if (!reading.columnsAssumed && reading.per100Unit == "g")
        LabelPlausibility.check(reading.per100).map { it.field }.toSet() else emptySet()
    return byField.mapNotNull { (field, matches) ->
        if (field == null || !field.required || field in invalid) return@mapNotNull null
        val row = matches.singleOrNull() ?: return@mapNotNull null
        if (row.text.none(Char::isDigit) || row.text.any { it in "<≤>" }) return@mapNotNull null
        val hundred = reading.per100[field]
        val portion = reading.perPortion[field]
        val value = hundred ?: portion ?: return@mapNotNull null
        val basis = when {
            reading.columnsAssumed -> CaptureBasis.UNKNOWN
            hundred != null -> if (reading.per100Unit == "ml") CaptureBasis.ML else CaptureBasis.GRAMS
            reading.explicitPortionHeader -> CaptureBasis.PORTION
            else -> CaptureBasis.UNKNOWN
        }
        val suffix = if (basis == CaptureBasis.UNKNOWN) "" else " / ${basis.label}"
        LiveLabelRow(row.copy(text = "${field.label} ${LabelEdit.fmt(value)} ${field.unit}$suffix"), CaptureValue(field, value, basis))
    }
}

/** Use current positions only, after the same value and basis appeared twice in succession. */
internal class LiveLabelHistory {
    private var previous = emptySet<CaptureValue>()
    private var lastFrame = 0L

    fun confirm(rows: List<LiveLabelRow>, timeMs: Long): List<LiveLabelRow> {
        val confirmed = if (timeMs - lastFrame in 1..1800) rows.filter { it.reading in previous } else emptyList()
        previous = rows.mapTo(mutableSetOf()) { it.reading }
        lastFrame = timeMs
        return confirmed
    }
}

internal fun previewRows(rows: List<LiveLabelRow>, matrix: Matrix, width: Int, height: Int): List<LiveLabelRow> =
    rows.mapNotNull { item ->
        val row = item.box
        val rect = RectF(row.left, row.top, row.right, row.bottom)
        matrix.mapRect(rect)
        if (!rect.intersect(0f, 0f, width.toFloat(), height.toFloat())) return@mapNotNull null
        item.copy(box = PosLine(row.text, rect.left, rect.top, rect.right, rect.bottom))
    }.sortedBy { it.box.cy }

@Composable
internal fun LiveLabelOverlay(rows: List<PosLine>) {
    if (rows.isEmpty()) return
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = BioTokens.Text, fontSize = 13.sp)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = rows.joinToString(", ") { it.text } }) {
        val pad = 5.dp.toPx()
        var nextTop = 48.dp.toPx()
        val bottomLimit = size.height - 58.dp.toPx()
        for (row in rows) {
            val text = measurer.measure(row.text, style, softWrap = false)
            val w = text.size.width + 2 * pad
            val h = text.size.height + pad
            if (w + 2 * pad > size.width) continue
            val top = (row.cy - h / 2).coerceAtLeast(nextTop)
            if (top + h > bottomLimit) continue
            val left = (row.right + pad).coerceIn(pad, size.width - w - pad)
            val anchor = Offset(row.left.coerceIn(pad, size.width - pad), row.cy)
            drawLine(BioTokens.Accent, anchor, Offset(left, top + h / 2), 1.5.dp.toPx())
            drawCircle(BioTokens.Accent, 2.5.dp.toPx(), anchor)
            drawRoundRect(BioTokens.Background.copy(alpha = 0.94f), Offset(left, top), Size(w, h), CornerRadius(pad))
            drawText(text, topLeft = Offset(left + pad, top + pad / 2))
            nextTop = top + h + 2.dp.toPx()
        }
    }
}
