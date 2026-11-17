package com.bioos.modules.cardio_gps

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.location.Location
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.data.db.TelemetryPointEntity
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.TrainingService
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.ui.profile.WeeklySplitCard
import com.bioos.ui.profile.collectProfile
import com.bioos.sensors.GpsForegroundService
import com.bioos.sensors.H9Control
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline

class CardioGpsModule : BioModule {
    override val id = "cardio_gps"
    override val title = "GPS/Kroki"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository

    override fun bind(deps: ModuleDeps) = attach(deps.bus, deps.dao, deps.configRepo, deps.profileRepo, deps.calorieTargets, deps.trainingService)

    private fun attach(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, trainingService: TrainingService) {
        this.bus = bus
        this.dao = dao
        this.configRepo = configRepo
        this.profileRepo = profileRepo
    }

    @SuppressLint("ClickableViewAccessibility")
    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        val scope = rememberCoroutineScope()

        val hr by bus.heartRate.collectAsState()
        val gps by bus.gps.collectAsState()
        val steps by bus.steps.collectAsState()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return

        var activeSessionId by remember { mutableStateOf<Long?>(null) }
        var followGps by remember { mutableStateOf(true) }
        val locationGate = rememberPermissionGate(
            Perms.location(), "GPS potrzebuje dokładnej lokalizacji.", required = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
        ) { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
        val bleGate = rememberPermissionGate(Perms.ble(), "Bez zgody na Bluetooth nie połączę się z paskiem H9.") {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
        }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

        LaunchedEffect(Unit) {
            activeSessionId = dao.getActiveSession(SessionType.CARDIO_GPS)?.id
            while (true) {
                delay(1000L)
                nowMs = System.currentTimeMillis()
            }
        }

        val points by remember(activeSessionId) {
            val sid = activeSessionId
            if (sid != null) dao.observeTelemetryForSession(sid) else flowOf(emptyList())
        }.collectAsState(initial = emptyList())

        val totalDistanceMeters = remember(points) { computeTotalDistance(points) }
        val isFresh = hr.isFresh(nowMs)
        val liveBpm = if (isFresh) hr.bpm else null
        val (karvonenMin, karvonenMax) = HeartRateZones.zone2Karvonen(profile.ageYears, config.restingBpm, profile.hrMaxBpm, profile.sex)

        val mapView = remember {
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                setMultiTouchControls(true)
                isHorizontalMapRepetitionEnabled = false
                isVerticalMapRepetitionEnabled = false
                controller.setZoom(16.0)
                controller.setCenter(GeoPoint(52.2297, 21.0122))
                setOnTouchListener { v, event ->
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                        followGps = false
                    }
                    false
                }
            }
        }

        val mapContainer = remember(mapView) {
            FrameLayout(context).apply {
                clipChildren = true
                clipToPadding = true
                clipToOutline = true
                addView(
                    mapView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
        }

        LaunchedEffect(points.size, config.zone2MinBpm, config.zone2MaxBpm) {
            mapView.overlays.clear()
            val gpsPoints = points.filter { it.latitude != null && it.longitude != null }
            for (i in 1 until gpsPoints.size) {
                val a = gpsPoints[i - 1]
                val b = gpsPoints[i]
                val seg = Polyline(mapView).apply {
                    setPoints(listOf(GeoPoint(a.latitude!!, a.longitude!!), GeoPoint(b.latitude!!, b.longitude!!)))
                    outlinePaint.strokeWidth = 11f
                    outlinePaint.color = when (val bpm = b.bpm) {
                        null -> AndroidColor.GRAY
                        in config.zone2MinBpm..config.zone2MaxBpm -> AndroidColor.GREEN
                        else -> if (bpm > config.zone2MaxBpm) AndroidColor.RED else AndroidColor.CYAN
                    }
                }
                mapView.overlays.add(seg)
            }
            if (followGps) {
                gpsPoints.lastOrNull()?.let { last ->
                    mapView.controller.setCenter(GeoPoint(last.latitude!!, last.longitude!!))
                }
            }
            mapView.invalidate()
        }

        LaunchedEffect(gps.latitude, gps.longitude, followGps) {
            val lat = gps.latitude
            val lon = gps.longitude
            if (followGps && lat != null && lon != null) {
                mapView.controller.setCenter(GeoPoint(lat, lon))
            }
        }

        DisposableEffect(lifecycleOwner, mapView) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WeeklySplitCard(profile)
            // 4 czytelne wiersze o stałej wysokości — brak ucinania tekstu i brak skakania mapy
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Kroki dziś: ${steps.stepsToday} (~${"%.2f".format(steps.estimatedMetersToday / 1000.0)} km) | Trasa GPS: ${"%.2f".format(totalDistanceMeters / 1000.0)} km",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Tętno: ${liveBpm?.let { "$it BPM" } ?: "Brak"} | Prędkość: ${"%.1f".format(gps.speedMps * 3.6f)} km/h",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Cel Strefy 2: ${config.zone2MinBpm}–${config.zone2MaxBpm} BPM (Karvonen wg RHR: $karvonenMin–$karvonenMax BPM)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    val zoneLabel = when {
                        !isFresh || liveBpm == null -> "Brak aktualnego sygnału z pasa Polar H9"
                        liveBpm > config.zone2MaxBpm -> "POWYŻEJ STREFY 2 ($liveBpm > ${config.zone2MaxBpm} BPM) — zwolnij krok!"
                        liveBpm in config.zone2MinBpm..config.zone2MaxBpm -> "IDEALNA STREFA 2 ($liveBpm BPM) — budujesz wydolność"
                        else -> "Poniżej Strefy 2 ($liveBpm < ${config.zone2MinBpm} BPM)"
                    }
                    val zoneColor = when {
                        !isFresh || liveBpm == null -> Color(0xFF9CA3AF)
                        liveBpm > config.zone2MaxBpm -> Color(0xFFFF6B6B)
                        liveBpm in config.zone2MinBpm..config.zone2MaxBpm -> Color(0xFF4ADE80)
                        else -> Color(0xFF60A5FA)
                    }
                    Text(
                        text = zoneLabel,
                        color = zoneColor,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (activeSessionId == null) {
                    Button(
                        onClick = {
                            // zgoda na dokładną lokalizację jest proszona dopiero tutaj; bez niej sesja nie startuje (z komunikatem)
                            locationGate {
                                scope.launch {
                                    val sid = dao.insertSession(
                                        WorkoutSessionEntity(type = SessionType.CARDIO_GPS, startedAtMs = System.currentTimeMillis())
                                    )
                                    if (!GpsForegroundService.start(context, sid)) {
                                        dao.finishSession(sid, System.currentTimeMillis(), 0.0)
                                        android.widget.Toast.makeText(context, "Nie uruchomiono GPS: brak zgody na dokładną lokalizację.", android.widget.Toast.LENGTH_LONG).show()
                                        return@launch
                                    }
                                    activeSessionId = sid
                                    followGps = true
                                    // tętno z H9 jest dodatkiem: bez zgody Bluetooth GPS działa, a użytkownik dostaje wyjaśnienie
                                    bleGate {
                                        if (!H9Control.start(context)) android.widget.Toast.makeText(context, "Pas H9 nie został połączony (brak zgody Bluetooth).", android.widget.Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Start GPS") }
                } else {
                    Button(
                        onClick = {
                            val sid = activeSessionId ?: return@Button
                            scope.launch {
                                GpsForegroundService.stop(context)
                                dao.finishSession(sid, System.currentTimeMillis(), totalDistanceMeters)
                                activeSessionId = null
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        modifier = Modifier.weight(1f)
                    ) { Text("Zakończ GPS") }
                }

                FilterChip(
                    selected = followGps,
                    onClick = { followGps = !followGps },
                    label = { Text(if (followGps) "Śledź: WŁ" else "Śledź GPS") }
                )

                if (config.zone2MinBpm != karvonenMin || config.zone2MaxBpm != karvonenMax) {
                    OutlinedButton(
                        onClick = {
                            configRepo.updateConfig(config.copy(zone2MinBpm = karvonenMin, zone2MaxBpm = karvonenMax))
                        }
                    ) { Text("Ustaw $karvonenMin-$karvonenMax") }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clipToBounds()
            ) {
                AndroidView(
                    factory = { mapContainer },
                    modifier = Modifier.fillMaxSize()
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = { mapView.controller.zoomIn() }
                    ) { Text("+") }
                    SmallFloatingActionButton(
                        onClick = { mapView.controller.zoomOut() }
                    ) { Text("−") }
                }
            }
        }
    }

    private fun computeTotalDistance(points: List<TelemetryPointEntity>): Double {
        val valid = points.filter { it.latitude != null && it.longitude != null }
        var total = 0.0
        val res = FloatArray(1)
        for (i in 1 until valid.size) {
            Location.distanceBetween(
                valid[i - 1].latitude!!,
                valid[i - 1].longitude!!,
                valid[i].latitude!!,
                valid[i].longitude!!,
                res
            )
            total += res[0]
        }
        return total
    }
}