package com.bioos.data.body

import com.bioos.domain.body.PhotoAngle
import java.io.File

/**
 * Zdjęcia sylwetki w PRYWATNYM katalogu aplikacji (`filesDir/photos`) — poza galerią i bez dostępu innych aplikacji.
 * Zdjęcia robi systemowy aparat przez FileProvider do pliku z [newFile].
 */
class PhotoStorage(private val baseDir: File) {
    val dir: File get() = File(baseDir, DIR_NAME).apply { mkdirs() }

    fun newFile(angle: PhotoAngle, dayKey: String, nowMs: Long): File = File(dir, "${dayKey}_${angle.name}_$nowMs.jpg")

    fun file(fileName: String): File = File(dir, File(fileName).name) // .name: bez wyjścia poza katalog

    /** Zdjęcie jest poprawne, gdy plik istnieje i nie jest pusty (aparat anulowany zostawia pusty/nieistniejący plik). */
    fun isValid(file: File): Boolean = file.exists() && file.length() > 0L

    fun delete(fileName: String): Boolean = runCatching { file(fileName).delete() }.getOrDefault(false)

    companion object {
        const val DIR_NAME = "photos"
    }
}
