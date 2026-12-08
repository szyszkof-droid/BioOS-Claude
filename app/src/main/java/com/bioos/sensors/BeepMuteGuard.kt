package com.bioos.sensors

import android.content.Context
import android.media.AudioManager
import com.bioos.core.log.BioLog

/** Dostęp do strumieni audio (w testach: atrapa). */
interface MuteableStreams {
    val streams: List<Int>
    fun isMuted(stream: Int): Boolean
    /** Zwraca false, gdy system odmówił (np. brak dostępu do trybu Nie przeszkadzać). */
    fun setMuted(stream: Int, muted: Boolean): Boolean
}

/** Trwały zapis strumieni wyciszonych PRZEZ NAS (przeżywa zabicie procesu). */
interface MuteLedgerStore {
    fun load(): Set<Int>
    fun save(streams: Set<Int>)
}

/**
 * Wyciszanie strumieni na czas nasłuchu z gwarancją przywrócenia.
 * Zapis idzie PRZED wyciszeniem, więc po zabiciu procesu [restore] wie, co oddać.
 * Strumienie, które użytkownik miał już wyciszone, nie są ruszane ani zapisywane (poprzedni stan = wyciszony → zostaje).
 */
class BeepMuteGuard(private val audio: MuteableStreams, private val store: MuteLedgerStore) {

    @Synchronized
    fun mute() {
        val ours = store.load().toMutableSet()
        for (s in audio.streams) {
            if (s in ours) continue
            if (audio.isMuted(s)) continue // użytkownik wyciszył sam — nie nasze
            ours.add(s)
            store.save(ours) // najpierw zapis, potem wyciszenie
            if (!audio.setMuted(s, true)) {
                ours.remove(s)
                store.save(ours)
            }
        }
    }

    /** Oddaje dźwięk strumieniom wyciszonym przez nas; bezpieczne do wielokrotnego wołania. */
    @Synchronized
    fun restore() {
        val ours = store.load().toMutableSet()
        if (ours.isEmpty()) return
        for (s in ours.toList()) {
            if (audio.setMuted(s, false) || !audio.isMuted(s)) ours.remove(s)
        }
        store.save(ours) // co się nie udało, zostaje do następnej próby
    }

    companion object {
        private const val PREFS = "bioos_beep_mute"
        private const val KEY = "muted_streams"

        fun from(context: Context): BeepMuteGuard {
            val app = context.applicationContext
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return BeepMuteGuard(
                audio = object : MuteableStreams {
                    override val streams = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)
                    override fun isMuted(stream: Int) = runCatching { am.isStreamMute(stream) }.getOrDefault(false)
                    override fun setMuted(stream: Int, muted: Boolean): Boolean = runCatching {
                        am.adjustStreamVolume(stream, if (muted) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
                    }.onFailure { BioLog.e("Zmiana wyciszenia strumienia $stream nie powiodła się", it) }.isSuccess
                },
                store = object : MuteLedgerStore {
                    override fun load(): Set<Int> = prefs.getStringSet(KEY, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
                    // commit(): zapis ma być na dysku, zanim wyciszymy
                    override fun save(streams: Set<Int>) { prefs.edit().putStringSet(KEY, streams.map { it.toString() }.toSet()).commit() }
                }
            )
        }

        /** Wołane przy starcie aplikacji i w onDestroy serwisu mikrofonu. */
        fun restoreIfNeeded(context: Context) {
            runCatching { from(context).restore() }.onFailure { BioLog.e("Przywracanie dźwięku nie powiodło się", it) }
        }
    }
}
