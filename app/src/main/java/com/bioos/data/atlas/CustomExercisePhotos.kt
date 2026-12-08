package com.bioos.data.atlas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.math.roundToInt

internal enum class MovementPhase(val fileSuffix: String) {
    // The original single photo stays accessible under its existing filename.
    START(""), END("-end")
}

internal class CustomExercisePhotos(private val context: Context, private val phase: MovementPhase) {
    private val directory = File(context.filesDir, "custom-exercise-photos")

    private fun fileFor(exerciseKey: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(exerciseKey.toByteArray(Charsets.UTF_8))
        val name = hash.joinToString("") { "%02x".format(it) }
        return File(directory, "$name${phase.fileSuffix}.jpg")
    }

    fun read(exerciseKey: String): Bitmap? {
        val file = fileFor(exerciseKey)
        return if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }

    fun remove(exerciseKey: String) {
        Files.deleteIfExists(fileFor(exerciseKey).toPath())
    }

    fun save(exerciseKey: String, uri: Uri) {
        val target = fileFor(exerciseKey)
        directory.mkdirs()
        val temp = File.createTempFile("import-", ".tmp", directory)
        try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val size = info.size
                val scale = 1280.0 / maxOf(size.width, size.height)
                if (scale < 1) decoder.setTargetSize(
                    (size.width * scale).roundToInt().coerceAtLeast(1),
                    (size.height * scale).roundToInt().coerceAtLeast(1)
                )
            }
            try {
                temp.outputStream().use { out ->
                    if (!image.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw IOException("JPEG")
                    out.fd.sync()
                }
            } finally {
                image.recycle()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }
}
