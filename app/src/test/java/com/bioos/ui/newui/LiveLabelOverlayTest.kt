package com.bioos.ui.newui

import android.graphics.Matrix
import com.bioos.domain.products.PosLine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveLabelOverlayTest {
    private fun line(s: String, y: Int, x: Int = 0) =
        PosLine(s, x.toFloat(), y.toFloat(), x + 50f, y + 10f)

    @Test fun combinesColumnsAtSameHeightAndKeepsBasis() {
        val rows = liveLabelRows(listOf(line("W 100 ml", 0), line("Białko", 30),
            line("2,5 g", 31, 90), line("Tłuszcz 0 g", 60), line("w tym nasycone 0 g", 85)))
        assertEquals(listOf("Białko 2,5 g / 100 ml", "Tłuszcz 0 g / 100 ml"), rows.map { it.box.text })
        assertEquals(140f, rows.first().box.right, 0.01f)
    }

    @Test fun onlyAnnotatesUnambiguousRowsAndUnits() {
        val rows = liveLabelRows(listOf(line("na porcję", 0), line("Energia 9 kcal", 20),
            line("Tłuszcz 1 g", 40), line("Tłuszcz 2 g", 60), line("Białko <0,5 g", 80)))
        assertEquals(listOf("Energia 9 kcal / porcję"), rows.map { it.box.text })
        assertEquals("Energia 9 kcal", liveLabelRows(listOf(line("Energia 9 kcal", 20))).single().box.text)
        assertTrue(liveLabelRows(emptyList()).isEmpty())
    }

    @Test fun mapsUprightCoordinatesThroughSensorCropAtAllFourRotations() {
        val buffer = Matrix().apply { setScale(0.5f, 0.5f) }
        val preview = Matrix().apply { setTranslate(-10f, -20f) }
        // Raw (20, 10) in an 80 x 60 buffer corresponds to sensor (40, 20).
        val upright = listOf(20f to 10f, 50f to 20f, 60f to 50f, 10f to 60f)
        for ((quarterTurns, point) in upright.withIndex()) {
            val transform = labelToPreview(80, 60, quarterTurns * 90, buffer, preview)!!
            val xy = floatArrayOf(point.first, point.second)
            transform.mapPoints(xy)
            assertArrayEquals(floatArrayOf(30f, 0f), xy, 0.001f)
        }
        assertTrue(previewRows(liveLabelRows(listOf(line("Energia 9 kcal", 80))), Matrix(), 80, 60).isEmpty())
    }

    @Test fun rejectsImpossibleMassAndDoesNotReuseOldPositionsOrSingleFrameValues() {
        assertTrue(liveLabelRows(listOf(line("na 100 g", 0), line("Białko 709 g", 20))).isEmpty())
        val history = LiveLabelHistory()
        val initial = liveLabelRows(listOf(line("na 100 g", 0), line("Białko 7 g", 20))).single()
        val moved = initial.copy(box = line(initial.box.text, 60))
        assertTrue(history.confirm(listOf(initial), 1000).isEmpty())
        assertEquals(listOf(moved), history.confirm(listOf(moved), 1700))
        assertTrue(history.confirm(listOf(moved.copy(reading = moved.reading.copy(value = 9.0))), 2400).isEmpty())
        assertTrue(history.confirm(listOf(initial), 3100).isEmpty())
        assertTrue(history.confirm(listOf(initial), 7000).isEmpty())
    }
}
