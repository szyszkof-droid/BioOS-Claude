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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import com.bioos.ui.newui.BioTokens
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.data.profile.ProfileRepository
import com.bioos.domain.readiness.ReadinessMath
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.cardio.effectiveMaxHr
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

    private lateinit var readiness: ReadinessRepository
    private lateinit var training: com.bioos.data.strength.TrainingService
    private lateinit var navigateTo: (String) -> Unit

    override fun bind(deps: ModuleDeps) {
        bus = deps.bus
        dao = deps.dao
        configRepo = deps.configRepo
        profileRepo = deps.profileRepo
        readiness = deps.readiness
        training = deps.trainingService
        navigateTo = deps.navigateTo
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

        val redesigned = com.bioos.ui.newui.defaultNewUi()
        var session by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
        val activeSessionId = session?.id
        var loaded by remember { mutableStateOf(false) }
        var changing by remember { mutableStateOf(false) }
        var followGps by remember { mutableStateOf(true) }
        // „Ostatnie sesje” (3.7b): wspólna instancja w BioOsApp (F3), aby powrót na ekran w trakcie 60 s zbierania HRR60 widział odświeżoną pamięć podręczną
        val sessionService = remember { (context.applicationContext as? com.bioos.BioOsApp)?.cardioSessions ?: com.bioos.data.cardio.CardioSessionService(dao) }
        val hrr60Notice by sessionService.hrr60Status.collectAsState()
        val recentSessions by remember(config.zone2MinBpm, config.zone2MaxBpm) {
            sessionService.observeRecent(zone2 = config.zone2MinBpm..config.zone2MaxBpm)
        }.collectAsState(initial = emptyList())
        var showSessions by rememberSaveable { mutableStateOf(false) }
        var sessionsMessage by remember { mutableStateOf<String?>(null) }
        val locationGate = rememberPermissionGate(
            Perms.location(), "GPS potrzebuje dokładnej lokalizacji.", required = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
        ) { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
        val bleGate = rememberPermissionGate(Perms.ble(), "Bez zgody na Bluetooth nie połączę się z paskiem H9.") {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
        }
        var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

        LaunchedEffect(Unit) {
            session = dao.getActiveSession(SessionType.CARDIO_GPS)
            loaded = true
            while (true) {
                delay(1000L)
                nowMs = System.currentTimeMillis()
            }
        }

        val points by key(activeSessionId) {
            remember(activeSessionId) {
                if (activeSessionId != null) dao.observeTelemetryForSession(activeSessionId) else flowOf(emptyList())
            }.collectAsState(initial = emptyList())
        }

        val totalDistanceMeters = remember(points) { computeTotalDistance(points) }
        val isFresh = hr.isFresh(nowMs)
        val liveBpm = if (isFresh) hr.bpm else null
        val (karvonenMin, karvonenMax) = HeartRateZones.zone2Karvonen(profile.ageYears, config.restingBpm, profile.effectiveMaxHr(config.hrMaxFormula), profile.sex)

        var mapPanUnlocked by rememberSaveable { mutableStateOf(false) }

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
                    val panAllowed = mapPanUnlocked || event.pointerCount >= 2
                    v.parent?.requestDisallowInterceptTouchEvent(panAllowed)
                    if (panAllowed && (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE)) {
                        followGps = false
                    }
                    !panAllowed && event.actionMasked == MotionEvent.ACTION_MOVE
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

        LaunchedEffect(points, config.zone2MinBpm, config.zone2MaxBpm, redesigned) {
            mapView.overlays.clear()
            val gpsPoints = points.filter { it.latitude != null && it.longitude != null }
            for (i in 1 until gpsPoints.size) {
                val a = gpsPoints[i - 1]
                val b = gpsPoints[i]
                val seg = Polyline(mapView).apply {
                    setPoints(listOf(GeoPoint(a.latitude!!, a.longitude!!), GeoPoint(b.latitude!!, b.longitude!!)))
                    outlinePaint.strokeWidth = 11f
                    outlinePaint.color = if (redesigned) when (val bpm = b.bpm) {
                        null -> BioTokens.TextSecondary.toArgb()
                        in config.zone2MinBpm..config.zone2MaxBpm -> BioTokens.DataBlue.toArgb()
                        else -> if (bpm > config.zone2MaxBpm) BioTokens.Warn.toArgb() else BioTokens.Accent.toArgb()
                    } else when (val bpm = b.bpm) {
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

        fun changeSession() {
            if (!loaded || changing) return
            val sid = session?.id
            if (sid != null) {
                scope.launch {
                    if (session?.id != sid || changing) return@launch
                    changing = true
                    try {
                        val finishMs = System.currentTimeMillis()
                        val endHr = bus.heartRate.value
                        val endBpm = endHr.bpm
                        val hasEndHr = endHr.isFresh(finishMs) && endBpm != null && endBpm > 0
                        if (hasEndHr) {
                            runCatching {
                                dao.insertTelemetryPoint(
                                    TelemetryPointEntity(
                                        sessionId = sid,
                                        timestampMs = finishMs,
                                        bpm = endBpm,
                                        rmssdMs = endHr.rmssdMs,
                                        hrStatus = endHr.status.name
                                    )
                                )
                            }
                        }
                        GpsForegroundService.stop(context)
                        if (!hasEndHr) {
                            val st = bus.heartRate.value.status
                            if (st == com.bioos.core.bus.SensorStatus.SCANNING || st == com.bioos.core.bus.SensorStatus.CONNECTING) {
                                H9Control.stop(context)
                            }
                        }
                        val dbPts = dao.getTelemetryForSession(sid).asReversed()
                        val finalDistance = if (dbPts.any { it.latitude != null && it.longitude != null }) computeTotalDistance(dbPts) else totalDistanceMeters
                        dao.finishSession(sid, finishMs, finalDistance)
                        com.bioos.core.log.BioLog.i("Cardio GPS: zakończono sesję")
                        sessionService.invalidateSession(sid)
                        session = null
                        if (hasEndHr) {
                            val bgScope = (context.applicationContext as? com.bioos.BioOsApp)?.appScope ?: scope
                            bgScope.launch {
                                var savedInWindow = false
                                for (sec in 60 downTo 1) {
                                    sessionService.updateHrr60Status(
                                        "Pomiar spadku tętna po wysiłku (HRR60): stój spokojnie i nie zdejmuj pasa H9 (${sec} s)…"
                                    )
                                    delay(1_000L)
                                    val elapsed = 61 - sec
                                    if (elapsed % 15 == 0) {
                                        val now = System.currentTimeMillis()
                                        val snap = bus.heartRate.value
                                        val sampleBpm = snap.bpm
                                        if (snap.isFresh(now) && sampleBpm != null && sampleBpm > 0) {
                                            runCatching {
                                                dao.insertTelemetryPoint(
                                                    TelemetryPointEntity(
                                                        sessionId = sid,
                                                        timestampMs = now,
                                                        bpm = sampleBpm,
                                                        rmssdMs = snap.rmssdMs,
                                                        hrStatus = "HRR60"
                                                    )
                                                )
                                                if (elapsed >= 45) savedInWindow = true
                                                sessionService.invalidateSession(sid)
                                            }
                                        }
                                    }
                                }
                                sessionService.updateHrr60Status(
                                    if (savedInWindow) "Pomiar HRR60 zapisany w historii sesji ✓"
                                    else "Pomiar HRR60 niepełny: brak sygnału z pasa H9 po 45–60 s."
                                )
                                delay(8_000L)
                                sessionService.updateHrr60Status(null)
                            }
                        }
                    } finally { changing = false }
                }
                return
            }
            locationGate {
                scope.launch {
                    if (session != null || changing) return@launch
                    changing = true
                    try {
                        val row = WorkoutSessionEntity(type = SessionType.CARDIO_GPS, startedAtMs = System.currentTimeMillis())
                        val id = dao.insertSession(row)
                        if (!GpsForegroundService.start(context, id)) {
                            dao.finishSession(id, System.currentTimeMillis(), 0.0)
                            android.widget.Toast.makeText(context, "Nie uruchomiono GPS: brak zgody na dokładną lokalizację.", android.widget.Toast.LENGTH_LONG).show()
                            return@launch
                        }
                        com.bioos.core.log.BioLog.i("Cardio GPS: rozpoczęto sesję")
                        session = row.copy(id = id)
                        followGps = true
                        bleGate {
                            if (!H9Control.start(context)) android.widget.Toast.makeText(context, "Pas H9 nie został połączony (brak zgody Bluetooth).", android.widget.Toast.LENGTH_LONG).show()
                        }
                    } finally { changing = false }
                }
            }
        }
        fun applyZone() {
            configRepo.updateConfig(configRepo.config.value.copy(zone2MinBpm = karvonenMin, zone2MaxBpm = karvonenMax))
        }
        val sessions: @Composable (Boolean) -> Unit = { inline ->
            com.bioos.ui.cardio.CardioSessionsView(
                rows = recentSessions, message = sessionsMessage, embedded = inline,
                onDelete = { id ->
                    scope.launch {
                        val ok = sessionService.delete(id)
                        if (ok) com.bioos.core.log.BioLog.i("Cardio GPS: usunięto sesję")
                        sessionsMessage = if (ok) null else com.bioos.domain.cardio.CardioSessionText.NOT_DELETED
                    }
                }
            )
        }
        val routeMap: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { mapContainer },
                    modifier = Modifier.fillMaxSize()
                )
                com.bioos.ui.newui.BioChip(
                    text = if (mapPanUnlocked) "Przesuwanie mapy: wł." else "Przesuwaj mapę",
                    onClick = { mapPanUnlocked = !mapPanUnlocked },
                    tone = if (mapPanUnlocked) com.bioos.ui.newui.BioTone.OK else com.bioos.ui.newui.BioTone.NEUTRAL,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).testTag("cardio_map_pan_toggle")
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = { mapView.controller.zoomIn() },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Przybliż mapę" }
                    ) { Text("+") }
                    SmallFloatingActionButton(
                        onClick = { mapView.controller.zoomOut() },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = "Oddal mapę" }
                    ) { Text("−") }
                }
            }
        }
        if (redesigned) {
            val hasTrack = remember(points) { points.any { it.latitude != null && it.longitude != null } }
            val records by readiness.records.collectAsState()
            val today = com.bioos.ui.newui.rememberDayKey()
            val maximum = profile.effectiveMaxHr(config.hrMaxFormula)
            val (days, measuredRest) = remember(records, today, maximum) { ReadinessMath.cardioResting(records, today, maximum) }
            val resting = measuredRest ?: config.restingBpm
            val suggested = com.bioos.ui.newui.calculatedZone2(profile, resting, config.hrMaxFormula)?.let { it.first..it.second }
            val maxSource = config.hrMaxFormula?.let { "wzór ${it.label}" } ?: if (profile.hrMaxBpm != null) "z profilu" else "oszacowanie z wieku"
            val todayRecord = remember(records, today) { records.firstOrNull { it.dayKey == today } }
            val hrvBaseline = remember(records, today) { ReadinessMath.baseline(records, today) }
            val dayDecision = remember(todayRecord, hrvBaseline) {
                com.bioos.domain.readiness.DayDecider.decide(
                    com.bioos.domain.readiness.DayInputs(todayRecord?.rmssdMs, hrvBaseline?.meanMs, todayRecord?.sleepHours, todayRecord?.readiness)
                )
            }
            val planState by training.plan.collectAsState()
            var heavyLegsCheck by remember { mutableStateOf(com.bioos.domain.cardio.HeavyLegsInterference.CheckResult(false, 0, 0, null)) }
            LaunchedEffect(planState, activeSessionId) {
                val now24 = System.currentTimeMillis()
                val nextDayWorkout = runCatching {
                    val stored = (planState as? com.bioos.data.strength.PlanState.Ready)?.stored
                    if (stored != null) training.workoutFor(stored.nextDayIndex, null) else emptyList()
                }.getOrDefault(emptyList())
                val recentLegSets = runCatching {
                    dao.getSetsSince(now24 - 24L * 3600L * 1000L).count { set ->
                        val ref = com.bioos.domain.strength.ExerciseRef.fromStored(set.exerciseId, set.exerciseName)
                        com.bioos.domain.cardio.HeavyLegsInterference.isLegGroup(ref.exercise?.group)
                    }
                }.getOrDefault(0)
                heavyLegsCheck = com.bioos.domain.cardio.HeavyLegsInterference.check(nextDayWorkout, recentLegSets)
            }
            val cardioPlan = remember(profile, recentSessions, config.zone2MinBpm, config.zone2MaxBpm, dayDecision.plan, heavyLegsCheck) {
                com.bioos.domain.cardio.CardioProgression.recommend(
                    profile = profile,
                    recentSessions = recentSessions,
                    zone2Target = config.zone2MinBpm..config.zone2MaxBpm,
                    dayPlan = dayDecision.plan,
                    nowMs = System.currentTimeMillis(),
                    heavyLegsBlocked = heavyLegsCheck.blockHiit,
                    heavyLegsReason = heavyLegsCheck.reason
                )
            }
            var intervalMode by rememberSaveable { mutableStateOf(false) }
            var sessionRecentBpms by remember(activeSessionId) { mutableStateOf<List<Int>>(emptyList()) }
            var sessionRhythmBaseline by remember(activeSessionId) { mutableIntStateOf(hr.rhythmJumpsCount) }
            LaunchedEffect(activeSessionId, liveBpm, nowMs) {
                if (activeSessionId != null && liveBpm != null && liveBpm > 0) {
                    sessionRecentBpms = (sessionRecentBpms + liveBpm).takeLast(8)
                }
            }
            val sessionRhythmJumps = if (activeSessionId != null) (hr.rhythmJumpsCount - sessionRhythmBaseline).coerceAtLeast(0) else 0
            val safetyAlert = remember(activeSessionId, sessionRecentBpms, maximum, sessionRhythmJumps) {
                if (activeSessionId == null) null
                else com.bioos.domain.cardio.LiveCardioSafetyGuard.evaluate(sessionRecentBpms, maximum, sessionRhythmJumps)
            }
            val app = remember(context) { context.applicationContext as? com.bioos.BioOsApp }
            val ftmsScanner = remember(context) { com.bioos.sensors.TreadmillFtmsScanner(context) }
            val ftmsState by ftmsScanner.state.collectAsState()
            DisposableEffect(ftmsScanner) { onDispose { ftmsScanner.stop() } }
            val treadmillLogs = remember(config.treadmillLogsRaw) {
                com.bioos.domain.cardio.TreadmillAcsm.decodeLogs(config.treadmillLogsRaw)
            }
            var dfaNote by remember { mutableStateOf<String?>(null) }
            DisposableEffect(app, activeSessionId) {
                val hub = app?.heartRateHub
                if (hub == null || activeSessionId == null) {
                    dfaNote = null
                    onDispose {}
                } else {
                    val rrBuf = ArrayDeque<Double>()
                    val remove = hub.addListener { pkt ->
                        if (pkt.rrMs.isNotEmpty()) {
                            val snapshot = synchronized(rrBuf) {
                                pkt.rrMs.forEach { rrBuf.addLast(it) }
                                while (rrBuf.size > 180) rrBuf.removeFirst()
                                if (rrBuf.size >= 40) rrBuf.toList() else null
                            }
                            if (snapshot != null) {
                                val res = com.bioos.domain.hrv.DfaAlpha1.compute(snapshot)
                                dfaNote = res.summary
                            }
                        }
                    }
                    onDispose { remove() }
                }
            }
            com.bioos.ui.newui.NewCardioScreen(
                startedAt = session?.startedAtMs, now = nowMs, ready = loaded && !changing,
                distance = totalDistanceMeters.takeIf { hasTrack }, gps = gps, steps = steps, bpm = liveBpm,
                target = config.zone2MinBpm..config.zone2MaxBpm,
                calculated = suggested,
                onApply = {
                    suggested?.let { range ->
                        configRepo.updateConfig(configRepo.config.value.copy(restingBpm = resting, zone2MinBpm = range.first, zone2MaxBpm = range.last))
                    }
                }, follow = followGps, onFollow = { followGps = !followGps },
                restingSource = if (measuredRest != null) "Tętno spoczynkowe $resting bpm · mediana z porannych pomiarów ($days w ostatnich 7 dniach)."
                    else "Tętno spoczynkowe $resting bpm z ustawień. Poranki z pasem w ostatnich 7 dniach: $days z 3 potrzebnych do wyliczenia mediany.",
                maximumSource = "HRmax $maximum bpm · $maxSource", updateRest = measuredRest != null && resting != config.restingBpm,
                onMorning = { navigateTo(com.bioos.ui.nav.AppRoute.HRV.id) },
                sessionCount = recentSessions.size, showSessions = showSessions, onToggleSessions = { showSessions = !showSessions },
                onSessionAction = ::changeSession, routeMap = routeMap, sessions = { sessions(true) },
                planHeadline = cardioPlan.headline, planReason = cardioPlan.reason, hrr60Notice = hrr60Notice,
                dfaNote = dfaNote,
                safetyAlert = safetyAlert,
                intervalSection = if (profile.priorities.intervals > 0 || intervalMode) {
                    {
                        val workZone = com.bioos.domain.cardio.IntervalProtocol.workZone(maximum)
                        val easyZone = com.bioos.domain.cardio.IntervalProtocol.easyZone(maximum)
                        com.bioos.ui.newui.BioCard(
                            tone = if (heavyLegsCheck.blockHiit) com.bioos.ui.newui.BioTone.WARN else com.bioos.ui.newui.BioTone.NEUTRAL,
                            modifier = Modifier.testTag("cardio_interval_card")
                        ) {
                            com.bioos.ui.newui.BioSectionLabel("Interwały 4×4 · Protokół norweski")
                            Text("Cel pracy (85–95% HRmax): ${workZone.first}–${workZone.last} bpm · Odpoczynek: ${easyZone.first}–${easyZone.last} bpm",
                                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                            if (!cardioPlan.hiitAllowedToday) {
                                Text(
                                    heavyLegsCheck.reason ?: "Dziś interwały 4×4 są wstrzymane (gotowość / dryf) — wybierz spokojną Strefę 2.",
                                    style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !intervalMode,
                                    onClick = { intervalMode = false },
                                    label = { Text("Strefa 2") }
                                )
                                FilterChip(
                                    selected = intervalMode,
                                    onClick = { intervalMode = true },
                                    label = { Text("Tryb 4×4 (38 min)") }
                                )
                            }
                            if (intervalMode) {
                                val elapsedSec = session?.startedAtMs?.let { ((nowMs - it) / 1000L).coerceAtLeast(0L) } ?: 0L
                                val phase = com.bioos.domain.cardio.IntervalProtocol.phaseAt(elapsedSec, maximum)
                                val mm = phase.remainingSeconds / 60
                                val ss = phase.remainingSeconds % 60
                                Text("${phase.label} · pozostało %02d:%02d".format(java.util.Locale.ROOT, mm, ss),
                                    style = MaterialTheme.typography.titleMedium, color = if (phase.kind == com.bioos.domain.cardio.IntervalProtocol.PhaseKind.WORK) BioTokens.Warn else BioTokens.Accent)
                                LinearProgressIndicator(progress = { phase.progress }, modifier = Modifier.fillMaxWidth())
                                Text(phase.cue, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                            }
                        }
                    }
                } else null,
                treadmillSection = {
                    com.bioos.ui.cardio.TreadmillSectionCard(
                        ftmsState = ftmsState,
                        liveBpm = liveBpm,
                        weightKg = profile.weightKg,
                        zone2Target = config.zone2MinBpm..config.zone2MaxBpm,
                        restingBpm = resting,
                        recentLogs = treadmillLogs,
                        todayKey = today,
                        onToggleFtmsScan = {
                            if (ftmsState.active) {
                                ftmsScanner.stop()
                            } else {
                                bleGate { ftmsScanner.startScan() }
                            }
                        },
                        onSaveLog = { entry ->
                            val updated = listOf(entry) + treadmillLogs
                            configRepo.updateConfig(
                                configRepo.config.value.copy(
                                    treadmillLogsRaw = com.bioos.domain.cardio.TreadmillAcsm.encodeLogs(updated)
                                )
                            )
                            com.bioos.core.log.BioLog.i("Bieżnia: zapisano sesję")
                        },
                        onConnectFtmsDevice = { address ->
                            bleGate { ftmsScanner.connect(address) }
                        },
                        onDeleteLog = { idx ->
                            if (idx in treadmillLogs.indices) {
                                val updated = treadmillLogs.filterIndexed { i, _ -> i != idx }
                                configRepo.updateConfig(
                                    configRepo.config.value.copy(
                                        treadmillLogsRaw = com.bioos.domain.cardio.TreadmillAcsm.encodeLogs(updated)
                                    )
                                )
                                com.bioos.core.log.BioLog.i("Bieżnia: usunięto sesję")
                            }
                        }
                    )
                }
            )
            return
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
                Button(onClick = ::changeSession, enabled = loaded && !changing, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = if (session == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)) {
                    Text(if (session == null) "Start GPS" else "Zakończ GPS")
                }

                FilterChip(
                    selected = followGps,
                    onClick = { followGps = !followGps },
                    label = { Text(if (followGps) "Śledź: WŁ" else "Śledź GPS") }
                )

                if (config.zone2MinBpm != karvonenMin || config.zone2MaxBpm != karvonenMax) {
                    OutlinedButton(
                        onClick = ::applyZone
                    ) { Text("Ustaw $karvonenMin-$karvonenMax") }
                }
            }

            OutlinedButton(onClick = { showSessions = !showSessions }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (showSessions) "← Wróć do mapy" else "Ostatnie sesje (${recentSessions.size})")
            }
            if (showSessions) Box(Modifier.fillMaxWidth().weight(1f)) {
                sessions(false)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (showSessions) Modifier.height(0.dp) else Modifier.weight(1f))
                    .clip(RoundedCornerShape(12.dp))
                    .clipToBounds()
            ) {
                routeMap()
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
