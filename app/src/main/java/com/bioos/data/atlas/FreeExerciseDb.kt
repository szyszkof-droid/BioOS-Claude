package com.bioos.data.atlas

import kotlin.math.max

/** Wpis z bazy free-exercise-db (angielskie nazwy, zdjęcia faz ruchu). */
data class FreeDbExerciseEntry(
    val id: String,
    val name: String,
    val primaryMuscles: String,
    val equipment: String,
    val imagePaths: List<String>,
    val instructionsEn: List<String>,
    val secondaryMuscles: List<String> = emptyList()
)

/** Czyste funkcje Atlasu (bez Androida) — testowane na JVM. */
object AtlasLogic {

    /**
     * Dopasowanie do bazy po nazwach angielskich zapisanych W KATALOGU ćwiczeń (nie po polskich podciągach):
     * najpierw dokładna nazwa lub id, potem — jako ostatnia deska ratunku — nazwa zawierająca frazę.
     */
    fun matchFreeDb(freeDbNames: List<String>, db: List<FreeDbExerciseEntry>): FreeDbExerciseEntry? {
        if (db.isEmpty()) return null
        for (n in freeDbNames) {
            db.firstOrNull { it.name.equals(n, ignoreCase = true) || it.id.equals(n, ignoreCase = true) }?.let { return it }
        }
        for (n in freeDbNames) {
            val q = n.lowercase()
            db.firstOrNull { q in it.name.lowercase() }?.let { return it }
        }
        return null
    }

    /** Wyszukiwanie w pełnej bazie po nazwie lub mięśniu (min. 2 znaki). */
    fun search(query: String, db: List<FreeDbExerciseEntry>, limit: Int = 15): List<FreeDbExerciseEntry> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return db.filter { it.name.contains(q, ignoreCase = true) || it.primaryMuscles.contains(q, ignoreCase = true) }.take(limit)
    }

    /**
     * Potęga dwójki dla BitmapFactory.Options.inSampleSize: największa, przy której obraz nadal
     * ma co najmniej [reqWidth] × [reqHeight] (zdjęcia z Atlasu nie muszą być dekodowane w pełnej rozdzielczości).
     */
    fun inSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
        var sample = 1
        while (srcWidth / (sample * 2) >= reqWidth && srcHeight / (sample * 2) >= reqHeight) sample *= 2
        return max(1, sample)
    }
}
