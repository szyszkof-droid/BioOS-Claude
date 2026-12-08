package com.bioos.data.voice

import android.content.Context
import com.bioos.domain.voice.ClipQueueStore
import com.bioos.domain.voice.StoredClip
import com.bioos.domain.voice.Wav
import java.io.File

/**
 * Pliki kolejki nagrań: jeden WAV na nagranie w katalogu `voice_queue` w pamięci podręcznej aplikacji (cacheDir: poza galerią, poza bazą, poza kopią zapasową Androida —
 * `allowBackup=false` plus jawne reguły w `data_extraction_rules.xml`). Zapis atomowy (plik tymczasowy + zmiana nazwy), więc przerwany zapis nie zostawia uszkodzonego nagrania.
 * Nazwa = `<id 10 cyfr>.wav`, dzięki czemu kolejność plików = kolejność nagrań.
 */
class ClipQueueFiles(private val dir: File, private val nowMs: () -> Long = { System.currentTimeMillis() }) : ClipQueueStore {
    constructor(context: Context) : this(File(context.applicationContext.cacheDir, "voice_queue"))

    init { dir.mkdirs() }

    private fun file(id: Long) = File(dir, "%010d.wav".format(id))

    override fun save(id: Long, clip: com.bioos.domain.voice.AudioClip) {
        dir.mkdirs()
        val tmp = File(dir, "%010d.tmp".format(id))
        tmp.writeBytes(Wav.encode(clip.pcm, clip.sampleRate))
        val target = file(id)
        if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) { "Nie udało się zapisać nagrania w kolejce" } }
    }

    override fun loadAll(): List<StoredClip> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") } ?: emptyArray()).sortedBy { it.name }.mapNotNull { f ->
            val id = f.name.removeSuffix(".wav").toLongOrNull() ?: return@mapNotNull null
            val clip = runCatching { Wav.decode(f.readBytes()) }.getOrNull() ?: return@mapNotNull null
            StoredClip(id, clip, f.lastModified())
        }

    override fun delete(id: Long) { runCatching { file(id).delete() }; runCatching { File(dir, "%010d.tmp".format(id)).delete() } }

    override fun purgeStale(maxAgeMs: Long): Int {
        var purged = 0
        val files = dir.listFiles() ?: return 0
        for (f in files) {
            val stale = nowMs() - f.lastModified() > maxAgeMs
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
