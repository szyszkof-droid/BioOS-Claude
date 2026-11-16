package com.bioos.data.body

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.bioos.core.log.BioLog
import com.bioos.data.atlas.AtlasLogic
import java.io.File

/** Dekodowanie zdjęć sylwetki z downsamplingiem (miniatury i porównywarka nie dekodują pełnej rozdzielczości aparatu). */
object PhotoBitmaps {
    fun decodeSampled(file: File, maxSidePx: Int): Bitmap? = runCatching {
        if (!file.exists() || file.length() == 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = AtlasLogic.inSampleSize(bounds.outWidth, bounds.outHeight, maxSidePx, maxSidePx)
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.onFailure { BioLog.e("Nie udało się zdekodować zdjęcia ${file.name}", it) }.getOrNull()
}
