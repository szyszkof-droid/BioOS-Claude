package com.bioos.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.bioos.core.bus.AudioEventType
import com.bioos.core.bus.AudioSnapshot
import com.bioos.core.bus.BioEventBus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class AudioSleepAnalyzer(
    private val context: Context,
    private val bus: BioEventBus,
    private val scope: CoroutineScope
) {
    private var job: Job? = null

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startMonitoring(thresholdDbfsProvider: () -> Double) {
        if (job?.isActive == true) return
        if (!hasMicPermission()) {
            bus.updateAudio(AudioSnapshot(active = false, statusNote = "Brak uprawnien mikrofonu"))
            return
        }

        val sampleRate = 16_000
        val fftSize = 1024
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(fftSize * 2)

        job = scope.launch(Dispatchers.IO) {
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                bus.updateAudio(AudioSnapshot(active = false, statusNote = "Blad mikrofonu"))
                recorder.release()
                return@launch
            }

            val pcm = ShortArray(fftSize)
            val real = DoubleArray(fftSize)
            val imag = DoubleArray(fftSize)

            var currentBurstFrames = 0
            var currentBurstSnoreSpectrumFrames = 0
            var lastValidSnoreBurstEndMs = 0L
            var rhythmicSnoreChainCount = 0

            recorder.startRecording()
            bus.updateAudio(AudioSnapshot(active = true, statusNote = "Nasluch aktywny (filtr rytmu oddechowego)"))

            try {
                while (isActive) {
                    val read = recorder.read(pcm, 0, fftSize)
                    if (read == fftSize) {
                        var sumSq = 0.0
                        for (i in 0 until fftSize) {
                            val norm = pcm[i].toDouble() / 32768.0
                            sumSq += norm * norm
                            val hann = 0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))
                            real[i] = norm * hann
                            imag[i] = 0.0
                        }
                        val rms = sqrt(sumSq / fftSize)
                        val dbfs = if (rms > 1e-5) 20.0 * log10(rms) else -90.0

                        fftRadix2(real, imag)
                        val hzPerBin = sampleRate.toDouble() / fftSize.toDouble()
                        var snoreBandEnergy = 0.0
                        var speechBandEnergy = 0.0
                        var highNoiseEnergy = 0.0
                        var totalEnergy = 1e-12

                        for (bin in 1 until fftSize / 2) {
                            val freq = bin * hzPerBin
                            val magSq = real[bin] * real[bin] + imag[bin] * imag[bin]
                            totalEnergy += magSq
                            when {
                                freq in 70.0..450.0 -> snoreBandEnergy += magSq
                                freq in 600.0..2200.0 -> speechBandEnergy += magSq
                                freq in 2200.0..5000.0 -> highNoiseEnergy += magSq
                            }
                        }

                        val snoreRatio = snoreBandEnergy / totalEnergy
                        val speechRatio = speechBandEnergy / totalEnergy
                        val highRatio = highNoiseEnergy / totalEnergy
                        val threshold = thresholdDbfsProvider()
                        val now = System.currentTimeMillis()

                        val isLoud = dbfs >= threshold
                        val hasSnoreSpectrum = snoreRatio >= 0.52 && speechRatio <= 0.28 && highRatio <= 0.18
                        var classified = AudioEventType.QUIET

                        if (isLoud) {
                            currentBurstFrames++
                            if (hasSnoreSpectrum) currentBurstSnoreSpectrumFrames++

                            if (currentBurstFrames > 11) {
                                classified = AudioEventType.OTHER_SOUND
                                rhythmicSnoreChainCount = 0
                            } else if (currentBurstFrames in 2..10 && currentBurstSnoreSpectrumFrames >= (currentBurstFrames * 0.7).toInt()) {
                                if (rhythmicSnoreChainCount >= 1 && (now - lastValidSnoreBurstEndMs) in 1200L..7000L) {
                                    classified = AudioEventType.SNORE_CANDIDATE
                                } else {
                                    classified = AudioEventType.OTHER_SOUND
                                }
                            } else {
                                classified = AudioEventType.OTHER_SOUND
                            }
                        } else {
                            if (currentBurstFrames in 2..10 && currentBurstSnoreSpectrumFrames >= (currentBurstFrames * 0.65).toInt()) {
                                val pauseSinceLast = now - lastValidSnoreBurstEndMs
                                if (lastValidSnoreBurstEndMs == 0L || pauseSinceLast in 1200L..7500L) {
                                    rhythmicSnoreChainCount = (rhythmicSnoreChainCount + 1).coerceAtMost(10)
                                } else {
                                    rhythmicSnoreChainCount = 1
                                }
                                lastValidSnoreBurstEndMs = now
                            } else if (currentBurstFrames > 11) {
                                rhythmicSnoreChainCount = 0
                            }
                            currentBurstFrames = 0
                            currentBurstSnoreSpectrumFrames = 0

                            if (now - lastValidSnoreBurstEndMs > 9000L) {
                                rhythmicSnoreChainCount = 0
                            }
                            classified = AudioEventType.QUIET
                        }

                        bus.updateAudio(
                            AudioSnapshot(
                                active = true,
                                relativeDbfs = dbfs,
                                lowBandRatio = snoreRatio,
                                eventType = classified,
                                timestampMs = now,
                                statusNote = "Poziom: ${"%.1f".format(dbfs)} dBFS (Cykl chrapania: $rhythmicSnoreChainCount/2)"
                            )
                        )
                    }
                    delay(250L)
                }
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
                bus.updateAudio(AudioSnapshot(active = false, statusNote = "Nasluch zatrzymany"))
            }
        }
    }

    fun stopMonitoring() {
        job?.cancel()
        job = null
    }

    private fun fftRadix2(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenR = cos(ang)
            val wLenI = sin(ang)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until len / 2) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + len / 2] * wR - imag[i + k + len / 2] * wI
                    val vI = real[i + k + len / 2] * wI + imag[i + k + len / 2] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + len / 2] = uR - vR
                    imag[i + k + len / 2] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}