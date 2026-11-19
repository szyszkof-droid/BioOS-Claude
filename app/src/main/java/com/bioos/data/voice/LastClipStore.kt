package com.bioos.data.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.ClipSink
import com.bioos.domain.voice.Wav
import java.io.File

/**
 * Ostatnie nagranie z mikrofonu do DIAGNOZY (tylko w trybie diagnostycznym): plik WAV w pamięci podręcznej aplikacji (nie w galerii, nie w bazie), z możliwością odsłuchu.
 * Kasowany przy zamknięciu ekranu rozmowy ([clear]) i przy starcie aplikacji; nigdzie nie jest wysyłany poza zwykłym rozpoznawaniem mowy.
 */
class LastClipStore(context: Context) : ClipSink {
    private val file = File(context.applicationContext.cacheDir, "voice_last.wav")
    @Volatile private var track: AudioTrack? = null

    init { clear() }   // start aplikacji: żadne stare nagranie nie zostaje

    val exists: Boolean get() = file.exists()

    override fun save(clip: AudioClip) {
        stop()
        file.writeBytes(Wav.encode(clip.pcm, clip.sampleRate))
    }

    override fun clear() { stop(); runCatching { file.delete() } }

    /** Odtwarza ostatnie nagranie (do odsłuchu, czy mikrofon w ogóle słyszy głos). @return false, gdy nagrania nie ma albo odtwarzanie się nie udało. */
    fun play(): Boolean {
        if (!file.exists()) return false
        return runCatching {
            stop()
            val bytes = file.readBytes()
            val pcm = bytes.copyOfRange(44.coerceAtMost(bytes.size), bytes.size)
            val rate = 16_000
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(pcm.size.coerceAtLeast(4))
                .setTransferMode(AudioTrack.MODE_STATIC).build()
            t.write(pcm, 0, pcm.size)
            t.play()
            track = t
            true
        }.getOrDefault(false)
    }

    fun stop() {
        track?.let { runCatching { it.stop() }; runCatching { it.release() } }
        track = null
    }
}
