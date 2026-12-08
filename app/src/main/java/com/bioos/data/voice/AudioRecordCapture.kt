package com.bioos.data.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.AudioLossReason
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.EndpointDetector
import com.bioos.domain.voice.SpeechDetectors
import com.bioos.domain.voice.TrackedEndpointDetector
import com.bioos.domain.voice.MicCapture
import com.bioos.domain.voice.VadEvent
import com.bioos.domain.voice.VadParams
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Własne przechwytywanie dźwięku (AudioRecord, 16 kHz mono) z VAD na telefonie. BEZ systemowego SpeechRecognizer, więc bez sygnałów dźwiękowych.
 * Dźwięk żyje tylko w pamięci; nic nie jest zapisywane na dysku. Mikrofon działa wyłącznie między [start] a [stop] (dotknięcie w widocznej aplikacji).
 *
 * Obsługa przerwań: fokus audio (połączenie, inna aplikacja), tryb połączenia (dzwoni telefon), zmiana urządzeń wejściowych (słuchawki),
 * wyciszenie nagrywania przez system (inna aplikacja zajęła mikrofon), błąd odczytu.
 */
class AudioRecordCapture(private val context: Context) : MicCapture {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    @Volatile private var record: AudioRecord? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var clip: AudioClip? = null
    @Volatile private var speechStartMs = -1.0
    /** Wszystko nagrane od dotknięcia (oddawane przez [stopAndTake] po „Stop” w trakcie mowy albo utracie dźwięku). */
    @Volatile private var captured: ByteArrayOutputStream? = null
    @Volatile private var capturedRate = 16_000
    private var focus: AudioFocusRequest? = null
    private var deviceCb: AudioDeviceCallback? = null
    private var recCb: AudioManager.AudioRecordingCallback? = null
    private var lossSent = AtomicBoolean(false)

    override fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = startInternal(vad, source, true, true, onEvent)

    override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = startInternal(vad, source, continuous, false, onEvent)

    @SuppressLint("MissingPermission")
    private fun startInternal(vad: VadParams, source: CaptureSource, continuous: Boolean, segmented: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? {
        if (running.get()) stop()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return AudioLossReason.NO_PERMISSION
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION || audio.mode == AudioManager.MODE_RINGTONE) return AudioLossReason.PHONE_CALL

        val minBuf = AudioRecord.getMinBufferSize(vad.sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return AudioLossReason.MIC_TAKEN
        val frame = vad.sampleRate / 50 // 20 ms
        val bufSize = maxOf(minBuf, frame * 2 * 8)
        fun open(src: Int): AudioRecord? = try {
            val r = AudioRecord(src, vad.sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            if (r.state == AudioRecord.STATE_INITIALIZED) r else { r.release(); null }
        } catch (e: Exception) { null }
        val wanted = when (source) {
            CaptureSource.VOICE_RECOGNITION -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            CaptureSource.MIC -> MediaRecorder.AudioSource.MIC
            CaptureSource.UNPROCESSED -> MediaRecorder.AudioSource.UNPROCESSED
            CaptureSource.VOICE_COMMUNICATION -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
        }
        // wybrane źródło niedostępne na tym telefonie (np. UNPROCESSED): zwykły MIC; dopiero gdy i on zawiedzie — mikrofon zajęty
        val rec = open(wanted) ?: (if (wanted != MediaRecorder.AudioSource.MIC) open(MediaRecorder.AudioSource.MIC) else null) ?: return AudioLossReason.MIC_TAKEN

        lossSent.set(false); clip = null; speechStartMs = -1.0; captured = null; capturedRate = vad.sampleRate
        synchronized(timeline) { timeline.clear() }
        // fokus audio: połączenie albo inna aplikacja przejmująca dźwięk kończy rozmowę (bez zagłuszania innych na stałe)
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) lose(AudioLossReason.PHONE_CALL, onEvent)
            }.build()
        if (audio.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) { rec.release(); return AudioLossReason.PHONE_CALL }
        focus = req

        val inputsAtStart = inputIds()
        deviceCb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { if (inputIds() != inputsAtStart) lose(AudioLossReason.HEADSET_CHANGED, onEvent) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { if (inputIds() != inputsAtStart) lose(AudioLossReason.HEADSET_CHANGED, onEvent) }
        }.also { audio.registerAudioDeviceCallback(it, main) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            recCb = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    val mine = configs?.firstOrNull { it.clientAudioSessionId == rec.audioSessionId }
                    if (mine != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mine.isClientSilenced) lose(AudioLossReason.MIC_TAKEN, onEvent)
                }
            }.also { audio.registerAudioRecordingCallback(it, main) }
        }

        record = rec
        running.set(true)
        try { rec.startRecording() } catch (e: Exception) { cleanup(); return AudioLossReason.MIC_TAKEN }
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { cleanup(); return AudioLossReason.MIC_TAKEN }

        thread = Thread({ loop(rec, vad, frame, continuous, segmented, onEvent) }, "bioos-voice-capture").also { it.start() }
        return null
    }

    /** Znaczniki VAD z nagrania ciągłego (diagnostyka): linie „ms \t zdarzenie \t poziomy”. */
    private val timeline = ArrayList<String>()

    override fun takeTimeline(): List<String> = synchronized(timeline) { timeline.toList().also { timeline.clear() } }

    private fun loop(rec: AudioRecord, vad: VadParams, frame: Int, continuous: Boolean, segmented: Boolean, onEvent: (CaptureEvent) -> Unit) {
        var det = SpeechDetectors.create(vad)
        var samplesRead = 0L
        // tryb segmentów: bufor trzyma tylko bieżącą wypowiedź z zapasem (cisza jest obcinana); [bufBase] = indeks próbki pierwszego bajtu bufora, [detBase] = próbka, od której liczy bieżący detektor
        var bufBase = 0L; var detBase = 0L
        fun mark(ev: String) = synchronized(timeline) {
            timeline += "%d\t%s\tpoziom %.0f dBFS, próg %.0f dBFS, szum %.0f dBFS".format(samplesRead * 1000 / vad.sampleRate, ev, VadParams.dbfs(det.levelRms), VadParams.dbfs(det.threshold), VadParams.dbfs(det.noise))
        }
        val buf = ShortArray(frame)
        var all = ByteArrayOutputStream()
        captured = all
        val keepBytes = (PRE_ROLL_MS * vad.sampleRate / 1000.0).toInt() * 2 + vad.sampleRate * 2
        fun trimBuffer(upTo: Long) {   // zostaw ostatni zapas przed próbką [upTo]
            val bytes = all.toByteArray(); val startByte = ((upTo - bufBase) * 2).toInt().coerceIn(0, bytes.size)
            val from = (startByte - (PRE_ROLL_MS * vad.sampleRate / 1000.0).toInt() * 2).coerceAtLeast(0).let { it - it % 2 }
            val n = ByteArrayOutputStream(); n.write(bytes, from, bytes.size - from); all = n; captured = n; bufBase += from / 2
        }
        // utrzymujemy cały przebieg od dotknięcia (z początkiem mowy z zapasem); limit pamięci = maksymalna wypowiedź + oczekiwanie
        val limitBytes = if (segmented) 3 * 60 * vad.sampleRate * 2 else if (continuous) 6 * 60 * vad.sampleRate * 2 else (vad.noSpeechTimeoutMs + vad.maxUtteranceMs + 2_000) / 1000 * vad.sampleRate * 2
        var zeroReads = 0
        var readySent = false
        var lastLoudSample = 0L
        var meterAccMs = 0.0
        val frameMs = frame * 1000.0 / vad.sampleRate
        try {
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n < 0) { lose(AudioLossReason.READ_ERROR, onEvent); return }
                if (n == 0) { if (++zeroReads > 100) { lose(AudioLossReason.MIC_TAKEN, onEvent); return }; continue }
                zeroReads = 0
                samplesRead += n
                for (i in 0 until n) { all.write(buf[i].toInt() and 0xFF); all.write((buf[i].toInt() shr 8) and 0xFF) }
                if (segmented && !det.speaking && all.size() > keepBytes) trimBuffer(samplesRead)   // cisza: pamięć nie rośnie
                if (all.size() > limitBytes) { lose(AudioLossReason.READ_ERROR, onEvent); return }
                val frameRms = EndpointDetector.rms(buf, n)
                onEvent(CaptureEvent.Level((frameRms / 6000.0).coerceIn(0.0, 1.0).toFloat()))
                val ev0 = det.feed(buf, n)
                if (!readySent && det.ready) { readySent = true; onEvent(CaptureEvent.Ready) }   // jednorazowo po kalibracji (nowy detektor po segmencie nie zeruje gotowości)
                if (det.speaking && det.levelRms >= det.threshold) lastLoudSample = samplesRead   // diagnostyka: ostatnia głośna ramka
                meterAccMs += frameMs
                if (meterAccMs >= 100.0) {   // pomiar na żywo (dBFS) ok. 10 razy na sekundę — pokazywany tylko w trybie diagnostycznym
                    meterAccMs = 0.0
                    onEvent(CaptureEvent.Meter(VadParams.dbfs(det.levelRms), VadParams.dbfs(det.threshold), VadParams.dbfs(det.noise)))   // poziom w tej samej skali co próg i szum (w paśmie przy detektorze śledzącym)
                }
                when (val e = ev0) {
                    VadEvent.None -> Unit
                    VadEvent.SpeechStarted -> { speechStartMs = (det as? TrackedEndpointDetector)?.speechStartMs ?: -1.0; if (continuous) mark("POCZĄTEK MOWY"); onEvent(CaptureEvent.SpeechStarted) }
                    is VadEvent.SpeechEnded -> if (segmented) {
                        // sesja kuchenna: wypowiedź (z zapasem przed początkiem) idzie jako segment, mikrofon i bufor działają dalej, detektor startuje od nowa
                        val startSample = if (speechStartMs >= 0) detBase + (speechStartMs * vad.sampleRate / 1000.0).toLong() else samplesRead - frame
                        val bytes = all.toByteArray(); val from = (((startSample - bufBase) * 2).toInt() - (PRE_ROLL_MS * vad.sampleRate / 1000.0).toInt() * 2).coerceIn(0, bytes.size).let { it - it % 2 }
                        val seg = AudioClip(bytes.copyOfRange(from, bytes.size), vad.sampleRate)
                        com.bioos.domain.diag.Timing.log("mowa", "vad_ogon_ciszy_do_wykrycia_konca", (samplesRead - lastLoudSample) * 1000 / vad.sampleRate)
                        onEvent(CaptureEvent.Segment(seg)); onEvent(CaptureEvent.SpeechEnded(e.reason))
                        det = SpeechDetectors.create(vad); detBase = samplesRead; speechStartMs = -1.0; trimBuffer(samplesRead)
                    } else if (continuous) {
                        // nagranie ciągłe: tylko znacznik (nic nie kończymy); kolejny detektor łapie następną wypowiedź
                        mark("KONIEC MOWY (${e.reason})"); onEvent(CaptureEvent.SpeechEnded(e.reason)); det = SpeechDetectors.create(vad)
                    } else {
                        clip = AudioClip(trimLeading(all.toByteArray(), vad.sampleRate, speechStartMs), vad.sampleRate)
                        running.set(false)
                        onEvent(CaptureEvent.SpeechEnded(e.reason))
                        return
                    }
                    VadEvent.NoSpeech -> if (segmented) {
                        det = SpeechDetectors.create(vad); detBase = samplesRead; trimBuffer(samplesRead)   // ciągłe słuchanie: brak mowy to nie koniec sesji
                    } else if (continuous) {
                        mark("BRAK MOWY (limit oczekiwania)"); det = SpeechDetectors.create(vad)
                    } else {
                        // całe nagranie zostaje do diagnozy (odsłuch w trybie diagnostycznym): co faktycznie słyszał mikrofon
                        clip = AudioClip(all.toByteArray(), vad.sampleRate)
                        running.set(false)
                        onEvent(CaptureEvent.NoSpeech(VadParams.dbfs(det.peakRms), VadParams.dbfs(det.threshold), VadParams.dbfs(det.noise)))
                        return
                    }
                }
            }
        } catch (e: Exception) {
            if (running.get()) lose(AudioLossReason.READ_ERROR, onEvent)
        }
    }

    /**
     * Odcina długą ciszę z początku nagrania — mniej danych do wysłania. Gdy detektor podał początek mowy ([speechStartMs]), zostaje [PRE_ROLL_MS] zapasu przed nim
     * (detektor dźwięczności zgłasza początek z opóźnieniem 150–400 ms, a cicha mowa nie przekracza stałego progu 900 RMS); bez niego: ok. 300 ms przed pierwszą głośną ramką.
     */
    private fun trimLeading(pcm: ByteArray, rate: Int, speechStartMs: Double = -1.0): ByteArray {
        if (speechStartMs >= 0) {
            val from = ((speechStartMs - PRE_ROLL_MS).coerceAtLeast(0.0) * rate / 1000.0).toInt() * 2
            return pcm.copyOfRange(from.coerceAtMost(pcm.size).let { it - it % 2 }, pcm.size)
        }
        val frameBytes = rate / 50 * 2
        var firstLoud = -1
        var i = 0
        while (i + frameBytes <= pcm.size) {
            val s = ShortArray(frameBytes / 2) { k -> ((pcm[i + 2 * k + 1].toInt() shl 8) or (pcm[i + 2 * k].toInt() and 0xFF)).toShort() }
            if (EndpointDetector.rms(s) > 900.0) { firstLoud = i; break }
            i += frameBytes
        }
        if (firstLoud < 0) return pcm
        val keepFrom = maxOf(0, firstLoud - rate * 2 * 3 / 10).let { it - it % 2 }
        return pcm.copyOfRange(keepFrom, pcm.size)
    }

    private fun lose(reason: AudioLossReason, onEvent: (CaptureEvent) -> Unit) {
        if (!lossSent.compareAndSet(false, true)) return
        running.set(false)
        onEvent(CaptureEvent.Lost(reason))
    }

    private fun inputIds(): Set<Int> = audio.getDevices(AudioManager.GET_DEVICES_INPUTS).map { it.id }.toSet()

    override fun takeClip(): AudioClip? = clip.also { clip = null }

    override fun stopAndTake(): AudioClip? {
        running.set(false)
        thread?.let { if (it !== Thread.currentThread()) runCatching { it.join(500) } }
        thread = null
        // gotowe nagranie wypowiedzi (SpeechEnded) ma pierwszeństwo; inaczej oddajemy cały dotychczasowy bufor
        val ready = clip; clip = null
        val bytes = captured?.toByteArray()
        captured = null
        cleanup()
        if (ready != null) return ready
        if (bytes == null || bytes.size < 2) return null
        return AudioClip(trimLeading(bytes, capturedRate), capturedRate)
    }

    override fun stop() {
        running.set(false)
        thread?.let { if (it !== Thread.currentThread()) runCatching { it.join(300) } }
        thread = null
        cleanup()
    }

    private fun cleanup() {
        running.set(false)
        record?.let { runCatching { it.stop() }; runCatching { it.release() } }
        record = null
        deviceCb?.let { audio.unregisterAudioDeviceCallback(it) }; deviceCb = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) recCb?.let { audio.unregisterAudioRecordingCallback(it) }
        recCb = null
        focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null
    }

    private companion object { const val PRE_ROLL_MS = 700.0 }
}
