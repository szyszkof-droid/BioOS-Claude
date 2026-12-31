@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.bioos.modules.body_eval

import com.bioos.ui.rememberLoadedState
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoBitmaps
import com.bioos.data.db.BioDao
import com.bioos.data.profile.ProfileRepository
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.BodyPhoto
import com.bioos.domain.body.MeasurementRules
import com.bioos.domain.body.MeasurementSeries
import com.bioos.domain.body.PhotoAngle
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.body.WeightSeries
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.nutrition.DayKeys
import com.bioos.sensors.BioForegroundService
import com.bioos.ui.charts.ChartPoint
import com.bioos.ui.charts.TrendChart
import com.bioos.ui.profile.collectProfile
import com.bioos.ui.newui.NewBodyScreen
import com.bioos.ui.newui.defaultNewUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Ekran Ciało: protokół pomiaru, pełne obwody (każdy 2x → średnia), trend zamiast pojedynczych liczb, proporcje,
 * zdjęcia sylwetki w prywatnym katalogu z porównywarką, poranny test H9. Waga idzie WYŁĄCZNIE przez serię `weight_log`.
 */
class BodyEvalModule : BioModule {
    override val id = "body_eval"
    override val title = "Ciało"

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository
    private lateinit var body: BodyRepository

    override fun bind(deps: ModuleDeps) {
        bus = deps.bus; dao = deps.dao; configRepo = deps.configRepo; profileRepo = deps.profileRepo; body = deps.bodyRepository
    }

    private val pl = Locale.forLanguageTag("pl-PL")
    private fun f1(v: Double) = String.format(pl, "%.1f", v)
    private fun f2(v: Double) = String.format(pl, "%.2f", v)

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val hr by bus.heartRate.collectAsState()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return
        val measurements by body.measurements.collectAsState()
        val photos by body.photos.collectAsState()
        val weights by profileRepo.weights.collectAsState()

        // --- formularz pomiaru: pola puste (bez ukrytych wartości domyślnych), poprzednia średnia jako podpowiedź ---
        var weightText by rememberSaveable { mutableStateOf("") }
        val readingA = rememberSaveable(saver = readingsSaver) { mutableStateMapOf<Site, String>() }
        val readingB = rememberSaveable(saver = readingsSaver) { mutableStateMapOf<Site, String>() }
        var saving by remember { mutableStateOf(false) }
        var errors by remember { mutableStateOf<List<String>>(emptyList()) }
        var info by remember { mutableStateOf<String?>(null) }
        var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
        var showOptional by remember { mutableStateOf(false) }

        var chartSite by rememberSaveable { mutableStateOf(Site.WAIST.name) }
        val chartSiteEnum = Site.entries.first { it.name == chartSite }

        // --- zdjęcia ---
        var photoMessage by remember { mutableStateOf<String?>(null) }
        var pendingPhoto by rememberSaveable { mutableStateOf<Pair<PhotoAngle, File>?>(null) }
        val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val pending = pendingPhoto
            pendingPhoto = null
            if (pending == null) { photoMessage = "Aparat zwrócił wynik bez wybranego ujęcia — spróbuj ponownie."; return@rememberLauncherForActivityResult }
            val (angle, file) = pending
            scope.launch {
                if (!success) {
                    runCatching { file.delete() }
                    photoMessage = "Zdjęcie anulowane — nic nie zapisano."
                } else {
                    photoMessage = when (val r = body.registerPhoto(angle, file)) {
                        is BodyRepository.PhotoOutcome.Saved -> "Zapisano zdjęcie: ${angle.label}, ${r.photo.dayKey} (prywatny katalog aplikacji, nie galeria)."
                        is BodyRepository.PhotoOutcome.Failed -> r.message
                    }
                }
            }
        }

        val today = DayKeys.of(System.currentTimeMillis())
        val latest = measurements.lastOrNull()

        fun saveMeasurement() {
            if (saving) return
            val parsed = Site.entries.associateWith { s ->
                Reading(MeasurementRules.parseCm(readingA[s].orEmpty()), MeasurementRules.parseCm(readingB[s].orEmpty()))
            }
            val wTrim = weightText.trim().replace(',', '.')
            val weight = if (wTrim.isEmpty()) null else wTrim.toFloatOrNull()
            if (wTrim.isNotEmpty() && weight == null) {
                errors = listOf("Waga: to nie jest liczba."); warnings = emptyList(); info = null
                return
            }
            saving = true
            scope.launch {
                try {
                    when (val r = body.saveMeasurement(parsed, weight)) {
                        is BodyRepository.SaveOutcome.Saved -> {
                            errors = emptyList(); warnings = r.warnings
                            info = "Zapisano pomiar z ${com.bioos.domain.format.PolishDates.format(System.currentTimeMillis())}."
                            readingA.clear(); readingB.clear(); weightText = ""
                        }
                        is BodyRepository.SaveOutcome.Invalid -> { errors = r.errors; warnings = emptyList(); info = null }
                        is BodyRepository.SaveOutcome.Failed -> { errors = listOf(r.message); warnings = emptyList(); info = null }
                    }
                } finally { saving = false }
            }
        }

        fun takePhoto(angle: PhotoAngle) {
            val file = body.newPhotoFile(angle)
            try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                pendingPhoto = angle to file
                cameraLauncher.launch(uri)
            } catch (e: Exception) {
                pendingPhoto = null
                photoMessage = "Nie można uruchomić aparatu: ${e.message ?: e::class.java.simpleName}"
            }
        }

        if (defaultNewUi()) {
            fun clearFeedback() { errors = emptyList(); warnings = emptyList(); info = null }
            var requestedAngle by rememberSaveable { mutableStateOf<PhotoAngle?>(null) }
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
                val angle = requestedAngle
                requestedAngle = null
                if (allowed && angle != null) takePhoto(angle)
                else photoMessage = "! Brak dostępu do aparatu."
            }
            NewBodyScreen(today, measurements, weights, profile.heightCm, weightText, readingA, readingB,
                onWeight = { weightText = it; clearFeedback() },
                onReading = { site, first, text -> (if (first) readingA else readingB)[site] = text; clearFeedback() },
                saving = saving, errors = errors, warnings = warnings, info = info, onSave = ::saveMeasurement,
                photos = photos, photoFile = body::photoFile, onPhoto = { angle ->
                    val camera = android.Manifest.permission.CAMERA
                    if (ContextCompat.checkSelfPermission(context, camera) == android.content.pm.PackageManager.PERMISSION_GRANTED) takePhoto(angle)
                    else { requestedAngle = angle; permission.launch(camera) }
                }, photoMessage = photoMessage, weightNote = { com.bioos.ui.cycle.CycleWeightNote() },
                comparison = { PhotoSection(photos, body) { photoMessage = it } },
                onDeleteMeasurement = { dayKey ->
                    scope.launch {
                        val ok = body.deleteMeasurement(dayKey)
                        if (ok) {
                            errors = emptyList(); warnings = emptyList()
                            info = "Usunięto pomiar z ${com.bioos.domain.format.PolishDates.formatDayKey(dayKey)}."
                        } else {
                            errors = listOf("Nie udało się usunąć pomiaru."); warnings = emptyList(); info = null
                        }
                    }
                })
            return
        }

        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Ciało: pomiary, trend, zdjęcia", style = MaterialTheme.typography.titleLarge) }

            // ---------- protokół ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Protokół pomiaru (żeby liczby były porównywalne)", style = MaterialTheme.typography.titleSmall)
                        listOf(
                            "Rano, po toalecie, przed jedzeniem i treningiem — za każdym razem w tych samych warunkach.",
                            "Najlepiej ten sam dzień tygodnia (niedziela). Talia co tydzień; pozostałe obwody co 2 tygodnie.",
                            "Taśma krawiecka przylega, ale nie uciska („snug”); mierz po normalnym wydechu, nie wciągaj brzucha.",
                            "Talia: na wysokości pępka. Biceps: napięty. Zawsze ta sama (prawa) strona ciała.",
                            "Każdy pomiar wykonaj 2 razy i wpisz oba odczyty — aplikacja policzy średnią. Różnica > 1 cm = zmierz jeszcze raz.",
                            "Waga: rano, jedno ważenie dziennie (trend liczymy ze średniej 7-dniowej; jeden dzień nic nie znaczy)."
                        ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }

            // ---------- formularz ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Zapisz dzisiejszy pomiar", style = MaterialTheme.typography.titleSmall)
                        if (latest?.dayKey == today) {
                            Text("Dziś już zapisano pomiar — nowy zapis go zastąpi.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFACC15))
                        }
                        OutlinedTextField(
                            value = weightText, onValueChange = { weightText = it },
                            label = { Text("Waga (kg) — opcjonalnie, trafia do serii wagi") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                            supportingText = { weights.lastOrNull()?.let { Text("ostatni wpis: ${it.weightKg} kg (${com.bioos.domain.format.PolishDates.formatDayKey(it.dayKey)})") } },
                            modifier = Modifier.fillMaxWidth()
                        )
                        val sites = Site.entries.filter { !it.optional || showOptional }
                        sites.forEach { site ->
                            val prev = latest?.avg(site)
                            val a = MeasurementRules.parseCm(readingA[site].orEmpty())
                            val b = MeasurementRules.parseCm(readingB[site].orEmpty())
                            val avg = Reading(a?.takeUnless { it.isNaN() }, b?.takeUnless { it.isNaN() }).average
                            Text(
                                site.label + (if (site.weekly) " • co tydzień" else " • co 2 tyg.") +
                                    (avg?.let { " → średnia ${f1(it)} cm" } ?: "") +
                                    (prev?.let { " (poprzednio ${f1(it)})" } ?: ""),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = readingA[site].orEmpty(), onValueChange = { readingA[site] = it },
                                    label = { Text("Odczyt 1 (cm)") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = readingB[site].orEmpty(), onValueChange = { readingB[site] = it },
                                    label = { Text("Odczyt 2 (cm)") }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        TextButton(onClick = { showOptional = !showOptional }) { Text(if (showOptional) "Ukryj opcjonalne (kark, barki)" else "Pokaż opcjonalne (kark, barki)") }

                        errors.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        warnings.forEach { Text("⚠ $it", color = Color(0xFFFACC15), style = MaterialTheme.typography.bodySmall) }
                        info?.let { Text(it, color = Color(0xFF4ADE80), style = MaterialTheme.typography.bodySmall) }

                        Button(
                            enabled = !saving,
                            onClick = ::saveMeasurement,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (saving) "Zapisuję…" else "Zapisz pomiar") }
                    }
                }
            }

            // ---------- trend ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val weightPoints = weights.takeLast(60).map { ChartPoint(it.dayKey, it.weightKg.toDouble()) }
                        val avgPoints = WeightSeries.movingAverage(weights.takeLast(60)).map { ChartPoint(it.first, it.second) }
                        TrendChart("Waga (średnia 7 dni)", "kg", avgPoints, secondary = weightPoints)
                        com.bioos.ui.cycle.CycleWeightNote()
                        Text("Wybierz obwód:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Site.entries.forEach { s -> FilterChip(selected = chartSiteEnum == s, onClick = { chartSite = s.name }, label = { Text(s.label.substringBefore(" (")) }) }
                        }
                        TrendChart(chartSiteEnum.label, "cm", MeasurementSeries.series(chartSiteEnum, measurements).map { ChartPoint(it.first, it.second) })

                        // proporcje
                        val waistSeries = MeasurementSeries.series(Site.WAIST, measurements)
                        val ratioPoints = waistSeries.map { ChartPoint(it.first, MeasurementRules.waistToHeight(it.second, profile.heightCm)) }
                        if (ratioPoints.isNotEmpty()) {
                            val last = ratioPoints.last().value
                            Text(
                                "Talia / wzrost: ${f2(last)} " + if (last < 0.5) "(poniżej celu 0,5 ✓)" else "(cel < 0,5)",
                                style = MaterialTheme.typography.bodyMedium, color = if (last < 0.5) Color(0xFF4ADE80) else Color(0xFFFACC15)
                            )
                            TrendChart("Talia / wzrost", "", ratioPoints, decimals = 3)
                        }
                        val wb = measurements.mapNotNull { m ->
                            val w = m.avg(Site.WAIST); val b = m.avg(Site.BICEPS)
                            if (w != null && b != null) ChartPoint(m.dayKey, MeasurementRules.waistToBiceps(w, b)) else null
                        }
                        if (wb.isNotEmpty()) TrendChart("Talia / biceps (im niżej, tym lepsza proporcja)", "", wb, decimals = 2)
                    }
                }
            }

            // ---------- zdjęcia ----------
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Zdjęcia sylwetki (co 2–4 tygodnie, te same warunki)", style = MaterialTheme.typography.titleSmall)
                        Text("Zdjęcia są w prywatnym katalogu aplikacji — nie trafiają do galerii ani do chmury.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            PhotoAngle.entries.forEach { angle ->
                                OutlinedButton(
                                    onClick = { takePhoto(angle) },
                                    modifier = Modifier.weight(1f)
                                ) { Text(angle.label) }
                            }
                        }
                        photoMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF60A5FA)) }
                        PhotoSection(photos = photos, body = body, onMessage = { photoMessage = it })
                    }
                }
            }

            // ---------- przypomnienie: jedno miejsce konfiguracji w zakładce Check-in ----------
            item {
                Text(
                    "Poranny pomiar HRV (3 min, pas H9) i tętno spoczynkowe są w zakładce Dziś. Przypomnienie o pomiarach (niedziela 08:00) włączysz w zakładce Check-in.",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray
                )
            }

            // ---------- historia ----------
            if (measurements.isNotEmpty()) {
                item { Text("Historia pomiarów (średnie z 2 odczytów):", style = MaterialTheme.typography.titleSmall) }
                measurements.takeLast(8).reversed().forEach { m ->
                    item(key = m.dayKey) { Text("• ${com.bioos.domain.format.PolishDates.formatDayKey(m.dayKey)}: " + historyLine(m), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }

    private fun historyLine(m: BodyMeasurement): String =
        Site.entries.mapNotNull { s -> m.avg(s)?.let { "${s.label.substringBefore(" (")} ${f1(it)}" } }.joinToString(" | ").ifEmpty { "—" }

    /** Historia zdjęć + porównywarka z suwakiem (wcześniejsze „pod”, późniejsze odsłaniane suwakiem). */
    @Composable
    private fun PhotoSection(photos: List<BodyPhoto>, body: BodyRepository, onMessage: (String) -> Unit) {
        val scope = rememberCoroutineScope()
        var angle by rememberSaveable { mutableStateOf(PhotoAngle.FRONT.name) }
        val ang = PhotoAngle.entries.first { it.name == angle }
        val list = photos.filter { it.angle == ang }.sortedBy { it.timestampMs }
        var earlierId by rememberSaveable { mutableStateOf(-1L) }
        var laterId by rememberSaveable { mutableStateOf(-1L) }
        var slider by remember { mutableFloatStateOf(0.5f) }
        var confirmDeleteId by remember { mutableStateOf<Long?>(null) }

        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PhotoAngle.entries.forEach { a -> FilterChip(selected = ang == a, onClick = { angle = a.name }, label = { Text("${a.label} (${photos.count { it.angle == a }})") }) }
        }
        if (list.isEmpty()) {
            Text("Brak zdjęć dla ujęcia „${ang.label}”.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            return
        }
        val earlier = list.firstOrNull { it.id == earlierId } ?: list.first()
        val later = list.firstOrNull { it.id == laterId } ?: list.last()

        if (list.size >= 2) {
            Text("Porównaj (wcześniejsze → późniejsze):", style = MaterialTheme.typography.labelLarge)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { p -> FilterChip(selected = earlier.id == p.id, onClick = { earlierId = p.id }, label = { Text("A: ${com.bioos.domain.format.PolishDates.formatDayKey(p.dayKey)}") }) }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { p -> FilterChip(selected = later.id == p.id, onClick = { laterId = p.id }, label = { Text("B: ${com.bioos.domain.format.PolishDates.formatDayKey(p.dayKey)}") }) }
            }
            val bmpA by rememberLoadedState<android.graphics.Bitmap?>(null, earlier.id) { withContext(Dispatchers.IO) { PhotoBitmaps.decodeSampled(body.photoFile(earlier), 900) } }
            val bmpB by rememberLoadedState<android.graphics.Bitmap?>(null, later.id) { withContext(Dispatchers.IO) { PhotoBitmaps.decodeSampled(body.photoFile(later), 900) } }
            BoxWithConstraints(Modifier.fillMaxWidth().height(380.dp).background(Color.Black)) {
                val full = maxWidth
                bmpB?.let { Image(it.asImageBitmap(), contentDescription = "Późniejsze ${later.dayKey}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                Box(Modifier.fillMaxHeight().width(full * slider).clipToBounds()) {
                    bmpA?.let { Image(it.asImageBitmap(), contentDescription = "Wcześniejsze ${earlier.dayKey}", contentScale = ContentScale.Fit, modifier = Modifier.requiredWidth(full).fillMaxHeight()) }
                }
                Box(Modifier.offset(x = full * slider).fillMaxHeight().width(2.dp).background(Color.White))
                if (bmpA == null || bmpB == null) Text("Wczytuję zdjęcia…", color = Color.Gray, modifier = Modifier.align(Alignment.Center))
            }
            Slider(value = slider, onValueChange = { slider = it }, valueRange = 0f..1f)
            Text("Lewa strona: ${com.bioos.domain.format.PolishDates.formatDayKey(earlier.dayKey)} • prawa strona: ${com.bioos.domain.format.PolishDates.formatDayKey(later.dayKey)}. Przesuń suwak, aby porównać.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }

        Text("Zdjęcia (${ang.label}):", style = MaterialTheme.typography.labelLarge)
        list.reversed().forEach { p ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${com.bioos.domain.format.PolishDates.formatDayKey(p.dayKey)} • ${p.angle.label}", style = MaterialTheme.typography.bodySmall)
                if (confirmDeleteId == p.id) {
                    Row {
                        TextButton(onClick = {
                            scope.launch {
                                onMessage(if (body.deletePhoto(p)) "Usunięto zdjęcie ${p.dayKey}." else "Nie udało się usunąć zdjęcia.")
                                confirmDeleteId = null
                            }
                        }) { Text("Tak, usuń") }
                        TextButton(onClick = { confirmDeleteId = null }) { Text("Anuluj") }
                    }
                } else TextButton(onClick = { confirmDeleteId = p.id }) { Text("Usuń") }
            }
        }
    }
}

private val readingsSaver = androidx.compose.runtime.saveable.mapSaver(
    save = { map: androidx.compose.runtime.snapshots.SnapshotStateMap<Site, String> -> map.entries.associate { it.key.name to it.value } },
    restore = { values -> mutableStateMapOf<Site, String>().apply {
        values.forEach { (key, value) -> put(Site.valueOf(key), value as String) }
    } }
)
