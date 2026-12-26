package com.bioos.data.voice

import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.Wav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Pliki kolejki nagrań: kolejność, kasowanie, czyszczenie starych/uszkodzonych oraz konfiguracja kopii zapasowej Androida. */
class ClipQueueFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun clip(seed: Int, ms: Int = 600) = AudioClip(ByteArray(16 * ms * 2) { (it + seed).toByte() }, 16_000)
    private fun store(now: () -> Long = { System.currentTimeMillis() }) = ClipQueueFiles(File(tmp.root, "voice_queue"), now)
    private val dir get() = File(tmp.root, "voice_queue")

    @Test fun conversationAndLegacyFilesDoNotOverwriteEachOther() {
        val s = store()
        s.save(1, clip(1))
        s.save(1, clip(2), 42L)
        s.save(1, clip(3), 43L)
        val restored = store().loadAll().associateBy { it.conversationId }
        assertEquals(setOf(null, 42L, 43L), restored.keys)
        assertTrue(restored[42L]!!.clip.pcm.contentEquals(clip(2).pcm))
        s.delete(1, 42L)
        assertEquals(setOf(null, 43L), store().loadAll().map { it.conversationId }.toSet())
    }

    @Test fun `zapis i odczyt zachowuja kolejnosc nagran i tresc`() {
        val s = store()
        s.save(12, clip(2)); s.save(3, clip(1)); s.save(40, clip(3))
        val all = s.loadAll()
        assertEquals(listOf(3L, 12L, 40L), all.map { it.id })
        assertTrue(clip(1).pcm.contentEquals(all[0].clip.pcm)); assertEquals(16_000, all[0].clip.sampleRate)
        assertTrue("brak plikow tymczasowych po zapisie", dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun `kasowanie po sukcesie albo odrzuceniu usuwa plik`() {
        val s = store(); s.save(1, clip(1)); s.save(2, clip(2))
        s.delete(1)
        assertEquals(listOf(2L), s.loadAll().map { it.id }); assertFalse(File(dir, "0000000001.wav").exists())
        s.delete(2); s.delete(99)                                       // nieistniejące nie rzuca
        assertTrue(s.loadAll().isEmpty()); assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun `usuwanie na prosbe uzytkownika - wszystkie nagrania`() {
        val s = store(); s.save(1, clip(1)); s.save(2, clip(2))
        s.deleteAll()
        assertTrue(s.loadAll().isEmpty()); assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun `zbyt stare nagrania sa usuwane i liczone, uszkodzone i tymczasowe sprzatane po cichu`() {
        val s = store(now = { 10L * 24 * 3600 * 1000 })
        s.save(1, clip(1)); s.save(2, clip(2))
        File(dir, "0000000001.wav").setLastModified(10L * 24 * 3600 * 1000 - 25L * 3600 * 1000)   // 25 h temu
        File(dir, "0000000002.wav").setLastModified(10L * 24 * 3600 * 1000 - 1L * 3600 * 1000)    // 1 h temu
        File(dir, "0000000003.wav").writeBytes(ByteArray(20))                                      // uszkodzony
        File(dir, "0000000004.tmp").writeBytes(Wav.encode(clip(4).pcm, 16_000))                    // przerwany zapis
        File(dir, "0000000003.wav").setLastModified(10L * 24 * 3600 * 1000)
        val purged = s.purgeStale(24L * 3600 * 1000)
        assertEquals("liczone tylko poprawne, stare nagrania", 1, purged)
        assertEquals(listOf(2L), s.loadAll().map { it.id })
        assertEquals(listOf("0000000002.wav"), dir.listFiles()!!.map { it.name })
    }

    @Test fun `uszkodzony plik nie przerywa odczytu pozostalych`() {
        val s = store(); s.save(1, clip(1)); File(dir, "0000000002.wav").writeBytes(ByteArray(10)); s.save(3, clip(3))
        assertEquals(listOf(1L, 3L), s.loadAll().map { it.id })
    }

    // ---------- kopia zapasowa Androida ----------

    @Test fun `nagrania nie trafiaja do kopii zapasowej - allowBackup wylaczone i jawne reguly ekstrakcji`() {
        val manifest = File("src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        assertTrue("allowBackup=false", Regex("""android:allowBackup="false"""").containsMatchIn(manifest))
        assertTrue("reguly ekstrakcji podpiete", manifest.contains("""android:dataExtractionRules="@xml/data_extraction_rules""""))
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText(Charsets.UTF_8)
        for (section in listOf("cloud-backup", "device-transfer")) {
            val body = Regex("""<$section>(.*?)</$section>""", RegexOption.DOT_MATCHES_ALL).find(rules)?.groupValues?.get(1)
            assertTrue("sekcja $section ma wykluczenie calej aplikacji", body != null && body.contains("""<exclude domain="root" path="."""") )
        }
    }

    @Test fun `katalog kolejki jest w pamieci podrecznej aplikacji`() {
        val src = File("src/main/java/com/bioos/data/voice/ClipQueueFiles.kt").readText(Charsets.UTF_8)
        assertTrue(src.contains("cacheDir") && src.contains("\"voice_queue\""))
        assertFalse("nie filesDir ani zewnetrzny", src.contains("filesDir") || src.contains("getExternalFilesDir") || src.contains("MediaStore"))
    }
}
