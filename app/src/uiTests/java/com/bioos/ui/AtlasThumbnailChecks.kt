package com.bioos.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.bioos.data.atlas.ExerciseAtlasRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/** Miniatury listy Atlasu (3.2): wyłącznie z cache dyskowego (bez pobierania), z downsamplingiem i cache w pamięci. */
abstract class AtlasThumbnailChecks {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    /** Repozytorium jest singletonem z kontekstem pierwszego użycia — w Robolectric każdy test ma własny katalog cache, więc przed testem zerujemy instancję. */
    @org.junit.Before fun resetSingleton() {
        ExerciseAtlasRepository::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    private fun cachedImage(rel: String, size: Int) {
        val dir = File(ctx.cacheDir, "atlas_imgs").apply { mkdirs() }
        val rnd = java.util.Random(7)   // szum: jednolity obraz kompresuje się do < 500 B, a to poniżej progu „zdjęcie jest na telefonie”
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b -> for (x in 0 until size step 3) for (y in 0 until size step 3) b.setPixel(x, y, rnd.nextInt() or (0xFF shl 24)) }
        val out = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        File(dir, rel.replace("/", "_")).writeBytes(out.toByteArray())
    }

    @Test fun brakZdjeciaNaTelefonieToNullBezPobierania() = runBlocking {
        val repo = ExerciseAtlasRepository.get(ctx)
        assertNull("zdjęcia nie ma w cache — miniatura nie wywołuje sieci (nie ma jak jej tu pobrać)", repo.thumbnailIfCached("Brak_Zdjecia/0.jpg"))
    }

    @Test fun miniaturaZCacheJestZmniejszonaIPonownieZPamieci() = runBlocking {
        cachedImage("Test_Exercise/0.jpg", 960)
        val repo = ExerciseAtlasRepository.get(ctx)
        val a = repo.thumbnailIfCached("Test_Exercise/0.jpg", 120)
        assertNotNull("miniatura null; plik ${File(File(ctx.cacheDir, "atlas_imgs"), "Test_Exercise_0.jpg").let { it.exists().toString() + " " + it.length() }} B", a); assertTrue("downsampling: ${a!!.width}", a.width in 120..480)
        val b = repo.thumbnailIfCached("Test_Exercise/0.jpg", 120)
        assertEquals("drugi odczyt z pamięci (ta sama bitmapa)", a.hashCode(), b.hashCode())
    }

    @Test fun zbytMalyPlikToNull() = runBlocking {
        File(File(ctx.cacheDir, "atlas_imgs").apply { mkdirs() }, "Maly_0.jpg").writeBytes(ByteArray(100))
        assertNull(ExerciseAtlasRepository.get(ctx).thumbnailIfCached("Maly/0.jpg"))
    }
}
