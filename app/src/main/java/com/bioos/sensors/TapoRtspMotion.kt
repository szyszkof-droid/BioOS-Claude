package com.bioos.sensors

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.CameraMotionSnapshot
import com.bioos.core.bus.SensorStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

class TapoRtspMotion(
    private val context: Context,
    private val bus: BioEventBus,
    private val scope: CoroutineScope
) {
    private var exoPlayer: ExoPlayer? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var handlerThread: HandlerThread? = null
    private var sampleJob: Job? = null
    private var retryJob: Job? = null
    private var prevGrid: IntArray? = null
    private var useTcp = true

    @OptIn(UnstableApi::class)
    fun start(rawIp: String, rawUser: String, rawPass: String) {
        val cleanIp = rawIp.trim()
            .removePrefix("rtsp://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":554")
            .trim()
        val user = rawUser.trim()
        val pass = rawPass

        if (cleanIp.isBlank() || user.isBlank() || pass.isEmpty()) {
            bus.updateCameraMotion(
                CameraMotionSnapshot(
                    status = SensorStatus.DISCONNECTED,
                    statusNote = "Wpisz IP, login i haslo Konta Kamery Tapo w Opcjach"
                )
            )
            return
        }

        stopInternal(clearRetry = true)
        connectStream(cleanIp, user, pass, forceTcp = useTcp)
    }

    @OptIn(UnstableApi::class)
    private fun connectStream(cleanIp: String, user: String, pass: String, forceTcp: Boolean) {
        val safeUser = Uri.encode(user)
        val safePass = Uri.encode(pass)
        val rtspUrl = "rtsp://$safeUser:$safePass@$cleanIp:554/stream2"

        bus.updateCameraMotion(
            CameraMotionSnapshot(
                status = SensorStatus.CONNECTING,
                statusNote = "Laczenie z Tapo $cleanIp:554 (${if (forceTcp) "TCP" else "UDP"})..."
            )
        )

        val thread = HandlerThread("TapoPixelCopyThread").apply { start() }
        handlerThread = thread
        val copyHandler = Handler(thread.looper)

        // SurfaceTexture + Surface to natywna powierzchnia wideo Androida (100% kompatybilna ze Snapdragonem)
        val st = SurfaceTexture(0).apply { setDefaultBufferSize(320, 180) }
        surfaceTexture = st
        val surf = Surface(st)
        videoSurface = surf

        scope.launch(Dispatchers.Main) {
            val player = ExoPlayer.Builder(context).build()
            exoPlayer = player
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()
            player.volume = 0f
            player.setVideoSurface(surf)

            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        bus.updateCameraMotion(
                            CameraMotionSnapshot(
                                status = SensorStatus.LIVE,
                                motionPercent = 0f,
                                timestampMs = System.currentTimeMillis(),
                                statusNote = "Tapo RTSP Polaczono (${if (forceTcp) "TCP" else "UDP"})"
                            )
                        )
                        startPeriodicPixelSampling(surf, copyHandler, forceTcp)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    val detail = error.cause?.message ?: error.errorCodeName
                    bus.updateCameraMotion(
                        CameraMotionSnapshot(
                            status = SensorStatus.ERROR,
                            statusNote = "Blad Tapo (${if (forceTcp) "TCP" else "UDP"}): $detail — przelaczam tryb za 8s..."
                        )
                    )
                    retryJob?.cancel()
                    retryJob = scope.launch {
                        delay(8_000L)
                        useTcp = !forceTcp
                        stopInternal(clearRetry = false)
                        connectStream(cleanIp, user, pass, forceTcp = useTcp)
                    }
                }
            })

            val source = RtspMediaSource.Factory()
                .setForceUseRtpTcp(forceTcp)
                .setTimeoutMs(8_000L)
                .createMediaSource(MediaItem.fromUri(Uri.parse(rtspUrl)))
            player.setMediaSource(source)
            player.prepare()
            player.playWhenReady = true
        }
    }

    private fun startPeriodicPixelSampling(surf: Surface, copyHandler: Handler, forceTcp: Boolean) {
        sampleJob?.cancel()
        sampleJob = scope.launch(Dispatchers.IO) {
            while (isActive && surf.isValid) {
                delay(2500L)
                if (!surf.isValid) break
                runCatching {
                    val bmp = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
                    PixelCopy.request(surf, bmp, { copyResult ->
                        try {
                            if (copyResult == PixelCopy.SUCCESS) {
                                val grid = IntArray(16 * 9)
                                var idx = 0
                                for (gy in 0 until 9) {
                                    val y = gy * 4
                                    for (gx in 0 until 16) {
                                        val x = gx * 4
                                        val px = bmp.getPixel(x, y)
                                        grid[idx++] = (Color.red(px) * 3 + Color.green(px) * 6 + Color.blue(px)) / 10
                                    }
                                }
                                val previous = prevGrid
                                prevGrid = grid
                                val motionPct = if (previous != null) {
                                    var changed = 0
                                    for (i in grid.indices) {
                                        if (abs(grid[i] - previous[i]) > 15) changed++
                                    }
                                    (changed * 100f) / grid.size.toFloat()
                                } else 0f

                                bus.updateCameraMotion(
                                    CameraMotionSnapshot(
                                        status = SensorStatus.LIVE,
                                        motionPercent = motionPct,
                                        timestampMs = System.currentTimeMillis(),
                                        statusNote = "Tapo Aktywne (${if (forceTcp) "TCP" else "UDP"} • ruch: ${"%.1f".format(motionPct)}%)"
                                    )
                                )
                            }
                        } catch (_: Throwable) {
                        } finally {
                            runCatching { bmp.recycle() }
                        }
                    }, copyHandler)
                }
            }
        }
    }

    private fun stopInternal(clearRetry: Boolean) {
        if (clearRetry) {
            retryJob?.cancel()
            retryJob = null
        }
        sampleJob?.cancel()
        sampleJob = null
        val player = exoPlayer
        exoPlayer = null
        if (player != null) {
            scope.launch(Dispatchers.Main) {
                runCatching {
                    player.setVideoSurface(null)
                    player.release()
                }
            }
        }
        runCatching { videoSurface?.release() }
        videoSurface = null
        runCatching { surfaceTexture?.release() }
        surfaceTexture = null
        runCatching { handlerThread?.quitSafely() }
        handlerThread = null
        prevGrid = null
    }

    fun stop() {
        stopInternal(clearRetry = true)
        bus.updateCameraMotion(CameraMotionSnapshot(status = SensorStatus.DISCONNECTED, statusNote = "RTSP wylaczony"))
    }
}