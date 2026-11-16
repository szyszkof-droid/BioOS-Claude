package com.bioos.modules.sleep_lab

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bioos.core.bus.AudioEventType
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.data.db.TelemetryPointEntity
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.sensors.BioForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SleepLabModule : BioModule {
    override val id = "sleep_lab"
    override val title = "Sen/Graf"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository

    override fun bind(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository) {
        this.bus = bus; this.dao = dao; this.configRepo = configRepo
    }

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        val hr by bus.heartRate.collectAsState()
        val audio by bus.audio.collectAsState()
        val camera by bus.cameraMotion.collectAsState()
        val sleepSessions by dao.observeSessionsByType(SessionType.SLEEP).collectAsState(initial = emptyList())

        var activeSleepId by remember { mutableStateOf<Long?>(null) }
        var selectedSessionId by remember { mutableStateOf<Long?>(null) }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

        LaunchedEffect(Unit) {
            val active = dao.getActiveSession(SessionType.SLEEP)
            activeSleepId = active?.id
            selectedSessionId = active?.id
            while (true) {
                delay(1000L)
                nowMs = System.currentTimeMillis()
            }
        }

        LaunchedEffect(sleepSessions, activeSleepId) {
            if (selectedSessionId == null) {
                selectedSessionId = activeSleepId ?: sleepSessions.firstOrNull()?.id
            }
        }

        val timeline by remember(selectedSessionId) {
            val sid = selectedSessionId
            if (sid != null) dao.observeTelemetryForSession(sid) else flowOf(emptyList())
        }.collectAsState(initial = emptyList())

        val minSessionBpm = timeline.mapNotNull { it.bpm }.minOrNull()
        val avgSessionRmssd = timeline.mapNotNull { it.rmssdMs }.takeIf { it.isNotEmpty() }?.average()
        val snoreCandidates = timeline.count { it.audioEventType == AudioEventType.SNORE_CANDIDATE.name }
        val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
        val dateFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }

        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Nocny Graf Chrapania, Tetna i Kamery", style = MaterialTheme.typography.titleLarge)

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val liveBpm = if (hr.isFresh(nowMs)) "${hr.bpm} BPM" else "Brak (${hr.statusNote})"
                    Text("H9: $liveBpm | Mikrofon: ${if (audio.active) "${"%.1f".format(audio.relativeDbfs)} dBFS (${audio.eventType.name})" else audio.statusNote}")
                    Text("Kamera Tapo C260: ${camera.statusNote}")
                    Text("Min RHR nocy: ${minSessionBpm ?: "—"} BPM | Sr. HRV: ${avgSessionRmssd?.let { "${"%.1f".format(it)} ms" } ?: "—"} | Epizody chrapania: $snoreCandidates")
                }
            }

            if (activeSleepId == null) {
                Button(
                    onClick = {
                        scope.launch {
                            val sid = dao.insertSession(WorkoutSessionEntity(type = SessionType.SLEEP, startedAtMs = System.currentTimeMillis()))
                            activeSleepId = sid
                            selectedSessionId = sid
                            ContextCompat.startForegroundService(
                                context,
                                Intent(context, BioForegroundService::class.java).apply {
                                    action = BioForegroundService.ACTION_START_SLEEP
                                    putExtra(BioForegroundService.EXTRA_SESSION_ID, sid)
                                }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Start monitoringu nocy (Mikrofon + H9 / Tapo)") }
            } else {
                Button(
                    onClick = {
                        val sid = activeSleepId ?: return@Button
                        scope.launch {
                            ContextCompat.startForegroundService(
                                context,
                                Intent(context, BioForegroundService::class.java).apply { action = BioForegroundService.ACTION_STOP_SLEEP }
                            )
                            dao.finishSession(sid, System.currentTimeMillis())
                            activeSleepId = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Zakoncz nocna sesje i zapisz wykres") }
            }

            // Poziome przewijanie wszystkich sesji snu (nigdy nie lamie tekstu pionowo!)
            if (sleepSessions.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sleepSessions.take(14).forEach { ses ->
                        FilterChip(
                            selected = selectedSessionId == ses.id,
                            onClick = { selectedSessionId = ses.id },
                            label = { Text(dateFmt.format(Date(ses.startedAtMs)), maxLines = 1) }
                        )
                    }
                }
            }

            Text("Wykres nocy (Zielony: HR | Czerwony: Chrapanie | Blekit: Ruch Tapo):", style = MaterialTheme.typography.bodySmall)
            SleepCanvasChart(points = timeline)

            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(timeline.reversed().take(60)) { pt ->
                    val ts = timeFmt.format(Date(pt.timestampMs))
                    val hrPart = pt.bpm?.let { "$it BPM" } ?: "BRAK"
                    val audPart = pt.audioEventType?.let { " | $it (${"%.0f".format(pt.audioDbfs ?: -90.0)} dBFS)" } ?: ""
                    val camPart = pt.cameraMotionPercent?.let { " | Ruch: ${"%.0f".format(it)}%" } ?: ""
                    Text("[$ts] $hrPart$audPart$camPart", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun SleepCanvasChart(points: List<TelemetryPointEntity>) {
    Box(modifier = Modifier.fillMaxWidth().height(140.dp).background(Color(0xFF161B22)).padding(6.dp)) {
        if (points.isEmpty()) {
            Text("Brak probek w wybranej sesji — uruchom monitoring snu.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val n = points.size.coerceAtLeast(2)
                val stepX = size.width / (n - 1).toFloat()
                val barW = (size.width / n.toFloat()).coerceAtLeast(3f)

                points.forEachIndexed { i, pt ->
                    val x = i * stepX
                    val dbfs = (pt.audioDbfs ?: -90.0).toFloat()
                    val normAudio = ((dbfs + 90f) / 70f).coerceIn(0f, 1f)
                    val audioH = normAudio * size.height * 0.85f
                    val audioCol = when (pt.audioEventType) {
                        AudioEventType.SNORE_CANDIDATE.name -> Color(0xFFFF5252)
                        AudioEventType.OTHER_SOUND.name -> Color(0xFFFFB74D)
                        else -> Color(0x3390A4AE)
                    }
                    drawRect(color = audioCol, topLeft = Offset(x, size.height - audioH), size = Size(barW, audioH))

                    pt.cameraMotionPercent?.let { mot ->
                        val motH = (mot.coerceIn(0f, 100f) / 100f) * (size.height * 0.5f)
                        drawRect(color = Color(0x8838BDF8), topLeft = Offset(x, size.height - motH), size = Size(barW, motH))
                    }
                }

                val hrPath = Path()
                var started = false
                points.forEachIndexed { i, pt ->
                    val bpm = pt.bpm ?: return@forEachIndexed
                    val x = i * stepX
                    val normHr = ((bpm - 40f) / 90f).coerceIn(0f, 1f)
                    val y = size.height - (normHr * size.height)
                    if (!started) { hrPath.moveTo(x, y); started = true } else hrPath.lineTo(x, y)
                }
                if (started) drawPath(path = hrPath, color = Color(0xFF4ADE80), style = Stroke(width = 3.5f))
            }
        }
    }
}