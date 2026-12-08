package com.bioos.ui.newui

import java.nio.ByteBuffer

/** Próbki z centrum obrazu YUV, bez kopiowania klatki ani zmiany pozycji bufora OCR. */
internal class LabelExposure {
    private var darkFrames = 0
    private var lowLight = false

    fun update(y: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): Boolean {
        var total = 0
        for (row in 0 until 16) {
            val py = height * (17 + 2 * row) / 64
            val start = y.position() + py * rowStride
            for (col in 0 until 16) {
                val px = width * (17 + 2 * col) / 64
                total += y.get(start + px * pixelStride).toInt() and 255
            }
        }
        val mean = total / 256
        when {
            mean < 48 -> {
                darkFrames = (darkFrames + 1).coerceAtMost(2)
                if (darkFrames == 2) lowLight = true
            }
            else -> {
                darkFrames = 0
                if (mean >= 64) lowLight = false
            }
        }
        return lowLight
    }
}
