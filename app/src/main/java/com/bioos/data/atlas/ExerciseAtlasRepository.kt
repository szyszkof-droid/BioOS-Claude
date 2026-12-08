package com.bioos.data.atlas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.bioos.core.log.BioLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

/** Wynik ładowania zdjęć: [failed] > 0 oznacza, że część zdjęć nie została pobrana (UI pokazuje komunikat, nie cisza). */
data class BitmapLoadResult(val bitmaps: List<Bitmap>, val failed: Int)

/**
 * Dostęp do free-exercise-db: pobranie i cache listy ćwiczeń oraz zdjęć.
 * Zdjęcia są dekodowane z downsamplingiem ([AtlasLogic.inSampleSize]) i trzymane w pamięci w [LruCache] ograniczonym
 * bajtami — poprzednio każde otwarcie dekodowało pełną rozdzielczość bez cache. Singleton, żeby cache był wspólny.
 */
class ExerciseAtlasRepository private constructor(private val appContext: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedDb: List<FreeDbExerciseEntry>? = null

    private val memory = object : LruCache<String, Bitmap>(MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Miniatury listy (osobny, mały cache): ~120 px, wiele pozycji na ekranie. */
    private val thumbs = object : LruCache<String, Bitmap>(THUMB_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun loadDatabase(): List<FreeDbExerciseEntry> = withContext(Dispatchers.IO) {
        cachedDb?.let { if (it.isNotEmpty()) return@withContext it }

        val cacheFile = File(appContext.filesDir, "free_exercise_db_v1.json")
        val jsonText = if (cacheFile.exists() && cacheFile.length() > 10_000L) {
            runCatching { cacheFile.readText() }.getOrNull()
        } else {
            runCatching {
                http.newCall(Request.Builder().url(DB_JSON_URL).build()).execute().use { resp ->
                    if (!resp.isSuccessful) null else resp.body?.string()
                }
            }.onFailure { BioLog.e("Atlas: nie udało się pobrać bazy ćwiczeń", it) }
                .getOrNull()?.also { downloaded -> runCatching { cacheFile.writeText(downloaded) } }
        } ?: return@withContext emptyList()

        val parsed = runCatching { parse(jsonText) }
            .onFailure { BioLog.e("Atlas: błędny JSON bazy ćwiczeń", it) }
            .getOrDefault(emptyList())
        cachedDb = parsed
        parsed
    }

    private fun parse(jsonText: String): List<FreeDbExerciseEntry> {
        val arr = JSONArray(jsonText)
        val list = ArrayList<FreeDbExerciseEntry>(arr.length())
        fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { optString(it) }
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                FreeDbExerciseEntry(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    primaryMuscles = o.optJSONArray("primaryMuscles").strings().joinToString(", "),
                    equipment = o.optString("equipment", ""),
                    imagePaths = o.optJSONArray("images").strings(),
                    instructionsEn = o.optJSONArray("instructions").strings(),
                    secondaryMuscles = o.optJSONArray("secondaryMuscles").strings()
                )
            )
        }
        return list
    }

    /** Max 2 zdjęcia (start/koniec ruchu), dekodowane do ok. [maxSidePx] px dłuższego boku. */
    suspend fun loadBitmaps(imagePaths: List<String>, maxSidePx: Int = 720): BitmapLoadResult = withContext(Dispatchers.IO) {
        val dir = File(appContext.cacheDir, "atlas_imgs").apply { mkdirs() }
        val out = mutableListOf<Bitmap>()
        var failed = 0
        for (rel in imagePaths.take(2)) {
            val key = "$rel@$maxSidePx"
            val cached = memory.get(key)
            if (cached != null) { out.add(cached); continue }

            val file = File(dir, rel.replace("/", "_"))
            if (!file.exists() || file.length() < 500L) {
                runCatching {
                    http.newCall(Request.Builder().url(IMG_BASE_URL + rel).build()).execute().use { resp ->
                        if (resp.isSuccessful) resp.body?.bytes()?.takeIf { it.isNotEmpty() }?.let { file.writeBytes(it) }
                    }
                }.onFailure { BioLog.e("Atlas: nie udało się pobrać zdjęcia $rel", it) }
            }
            val bmp = if (file.exists() && file.length() > 500L) decodeSampled(file, maxSidePx) else null
            if (bmp != null) { memory.put(key, bmp); out.add(bmp) } else failed++
        }
        BitmapLoadResult(out, failed)
    }

    /**
     * Miniatura dla listy Atlasu z cache DYSKOWEGO — BEZ pobierania z sieci (lista z kilkudziesięciu pozycji nie może odpalać kilkudziesięciu pobrań):
     * null, gdy tego zdjęcia nie ma jeszcze na telefonie (pobiera je dopiero otwarcie szczegółów przez [loadBitmaps]). Dekodowanie z downsamplingiem do ok. [sidePx] px.
     */
    suspend fun thumbnailIfCached(rel: String, sidePx: Int = 120): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$rel@$sidePx"
        thumbs.get(key)?.let { return@withContext it }
        val file = File(File(appContext.cacheDir, "atlas_imgs"), rel.replace("/", "_"))
        if (!file.exists() || file.length() < 500L) return@withContext null
        decodeSampled(file, sidePx)?.also { thumbs.put(key, it) }
    }

    private fun decodeSampled(file: File, maxSidePx: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = AtlasLogic.inSampleSize(bounds.outWidth, bounds.outHeight, maxSidePx, maxSidePx)
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.onFailure { BioLog.e("Atlas: nie udało się zdekodować ${file.name}", it) }.getOrNull()

    companion object {
        private const val DB_JSON_URL = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/dist/exercises.json"
        private const val IMG_BASE_URL = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/"
        private const val MEMORY_CACHE_BYTES = 24 * 1024 * 1024
        private const val THUMB_CACHE_BYTES = 4 * 1024 * 1024

        @Volatile
        private var instance: ExerciseAtlasRepository? = null

        fun get(context: Context): ExerciseAtlasRepository =
            instance ?: synchronized(this) {
                instance ?: ExerciseAtlasRepository(context.applicationContext).also { instance = it }
            }
    }
}
