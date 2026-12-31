package com.bioos.data.voice

import android.content.Context
import com.bioos.domain.voice.ClipQueueStore
import com.bioos.domain.voice.StoredClip
import com.bioos.domain.voice.Wav
import java.io.File

/**
 * Pliki kolejki nagrań: jeden WAV na nagranie w katalogu `voice_queue` w pamięci podręcznej aplikacji (cacheDir: poza galerią, poza bazą, poza kopią zapasową Androida —
 * `allowBackup=false` plus jawne reguły w `data_extraction_rules.xml`). Zapis atomowy (plik tymczasowy + zmiana nazwy), więc przerwany zapis nie zostawia uszkodzonego nagrania.
 * Nazwa = `<id 10 cyfr>_<rozmowa>.wav` (starsze pliki nie mają właściciela), dzięki czemu kolejność plików = kolejność nagrań.
 */
class ClipQueueFiles(private val dir: File, private val nowMs: () -> Long = { System.currentTimeMillis() }) : ClipQueueStore {
    constructor(context: Context) : this(File(context.applicationContext.cacheDir, "voice_queue"))

    init { dir.mkdirs() }

    private fun stem(id: Long, conversationId: Long?) =
        "%010d".format(java.util.Locale.ROOT, id) + (conversationId?.let { "_$it" } ?: "")

    override fun save(id: Long, clip: com.bioos.domain.voice.AudioClip, conversationId: Long?) {
        dir.mkdirs()
        val name = stem(id, conversationId)
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(Wav.encode(clip.pcm, clip.sampleRate))
        val target = File(dir, "$name.wav")
        if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) { "Nie udało się zapisać nagrania w kolejce" } }
    }

    override fun loadAll(): List<StoredClip> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") } ?: emptyArray()).sortedBy { it.name }.mapNotNull { f ->
            val parts = f.nameWithoutExtension.split('_', limit = 2)
            val id = parts.first().toLongOrNull() ?: return@mapNotNull null
            val owner = if (parts.size == 1) null else parts.last().toLongOrNull() ?: return@mapNotNull null
            val clip = runCatching { Wav.decode(f.readBytes()) }.getOrNull() ?: return@mapNotNull null
            StoredClip(id, clip, f.lastModified(), owner)
        }

    // The atomic rename is the durable claim. Only unclaimed WAVs participate in restore.
    override fun claim(id: Long, conversationId: Long?) {
        val name = stem(id, conversationId)
        val file = File(dir, "$name.wav")
        check(file.renameTo(File(dir, "$name.claimed"))) { "Nagranie niedostępne lub już obsłużone." }
    }

    override fun markConsumed(id: Long, conversationId: Long?) {
        val name = stem(id, conversationId)
        val audio = File(dir, "$name.wav")
        // Atomowa zmiana nazwy w tym samym katalogu. Po restarcie odczytujemy wyłącznie .wav.
        if (audio.exists()) check(audio.renameTo(File(dir, "$name.done"))) {
            "Nie udało się oznaczyć przetworzonego nagrania."
        }
    }

    override fun delete(id: Long, conversationId: Long?) {
        val name = stem(id, conversationId)
        for (ext in listOf("done", "claimed", "wav", "tmp")) {
            val file = File(dir, "$name.$ext")
            check(file.delete() || !file.exists()) { "Nie udało się usunąć klipu z kolejki" }
        }
    }

    override fun purgeStale(maxAgeMs: Long): Int {
        var purged = 0
        val files = dir.listFiles() ?: return 0
        for (f in files) {
            val stale = nowMs() - f.lastModified() > maxAgeMs
            if (f.name.endsWith(".claimed") && !stale) continue
            val valid = f.name.endsWith(".wav") && runCatching { Wav.decode(f.readBytes()) }.getOrNull() != null
            when {
                !valid -> f.delete()                         // uszkodzony/tymczasowy/obcy plik: sprzątamy cicho (to nie jest nagranie)
                stale -> { if (f.delete()) purged++ }        // poprawne, ale zbyt stare nagranie: usuwamy i ZGŁASZAMY liczbę
            }
        }
        return purged
    }

    /** Wszystko do kasacji na życzenie użytkownika (np. „Usuń wszystkie nagrania”). */
    fun deleteAll() { (dir.listFiles() ?: emptyArray()).forEach { runCatching { it.delete() } } }
}
