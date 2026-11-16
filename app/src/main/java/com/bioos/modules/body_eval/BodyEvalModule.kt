package com.bioos.modules.body_eval

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.ConfigRepository
import com.bioos.core.module.BioModule
import com.bioos.data.db.BioDao
import com.bioos.data.db.BodyMeasurementEntity
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.strength.TrainingService
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.ui.profile.collectProfile
import com.bioos.sensors.BioForegroundService
import com.bioos.sensors.BodyReminderReceiver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class BodyEvalModule : BioModule {
    override val id = "body_eval"
    override val title = "Ciało/Ewal."

    private lateinit var bus: BioEventBus
    private lateinit var dao: BioDao
    private lateinit var configRepo: ConfigRepository
    private lateinit var profileRepo: ProfileRepository

    override fun bind(bus: BioEventBus, dao: BioDao, configRepo: ConfigRepository, profileRepo: ProfileRepository, calorieTargets: CalorieTargetService, trainingService: TrainingService) {
        this.bus = bus
        this.dao = dao
        this.configRepo = configRepo
        this.profileRepo = profileRepo
    }

    @Composable
    override fun RenderScreen() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val hr by bus.heartRate.collectAsState()
        val config by configRepo.config.collectAsState()
        val profile = profileRepo.collectProfile() ?: return
        val currentAdjustmentKcal = DailyTargets.adjustmentFor(profile.goal, config.calorieAdjustmentKcal)
        val history by dao.observeBodyMeasurements(limit = 20).collectAsState(initial = emptyList())

        val remPrefs = remember { context.getSharedPreferences("biogem_reminders", Context.MODE_PRIVATE) }
        var reminderEnabled by remember { mutableStateOf(remPrefs.getBoolean("enabled", false)) }
        var reminderDays by remember { mutableIntStateOf(remPrefs.getInt("days", 7)) }
        var reminderHourText by remember { mutableStateOf(remPrefs.getInt("hour", 7).toString()) }
        var reminderMinText by remember { mutableStateOf(remPrefs.getInt("minute", 30).toString()) }
        var reminderStatus by remember { mutableStateOf("") }

        var weightText by remember(profile.weightKg) { mutableStateOf(profile.weightKg.toString()) }
        var waistText by remember { mutableStateOf("84.0") }
        var chestText by remember { mutableStateOf("104.0") }
        var bicepsText by remember { mutableStateOf("38.0") }

        var evalRunning by remember { mutableStateOf(false) }
        var evalSecondsLeft by remember { mutableIntStateOf(0) }
        var evalMeasuredRhr by remember { mutableStateOf<Int?>(null) }
        var evalMeasuredRmssd by remember { mutableStateOf<Float?>(null) }

        LaunchedEffect(history) {
            history.firstOrNull()?.let { latest ->
                waistText = latest.waistCm.toString()
                chestText = latest.chestCm.toString()
                bicepsText = latest.bicepsCm.toString()
            }
        }

        LaunchedEffect(evalRunning) {
            if (!evalRunning) return@LaunchedEffect
            val bpmSamples = mutableListOf<Int>()
            val rmssdSamples = mutableListOf<Double>()
            evalSecondsLeft = 90
            while (evalSecondsLeft > 0 && evalRunning) {
                delay(1000L)
                evalSecondsLeft--
                val snap = bus.heartRate.value
                if (snap.isFresh()) {
                    snap.bpm?.let { bpmSamples.add(it) }
                    snap.rmssdMs?.let { rmssdSamples.add(it) }
                }
            }
            if (bpmSamples.isNotEmpty()) {
                evalMeasuredRhr = bpmSamples.sorted().take((bpmSamples.size / 2).coerceAtLeast(1)).average().roundToInt()
            }
            if (rmssdSamples.isNotEmpty()) {
                evalMeasuredRmssd = rmssdSamples.average().toFloat()
            }
            evalRunning = false
        }

        val recompositionAudit = remember(history, currentAdjustmentKcal, profile.targetWeightKg) {
            if (history.size < 2) {
                "Zapisz minimum 2 pomiary wagi i obwodów (np. co tydzień rano na czczo), aby aktywować automatyczny audyt Tłuszcz vs Mięśnie."
            } else {
                val newest = history.first()
                val older = history.last()
                val days = ((newest.timestampMs - older.timestampMs) / (1000.0 * 3600.0 * 24.0)).coerceAtLeast(1.0)
                val weeklyKg = ((newest.weightKg - older.weightKg) / days) * 7.0
                val waistDiff = newest.waistCm - older.waistCm
                val muscleDiff = (newest.chestCm - older.chestCm) + (newest.bicepsCm - older.bicepsCm)

                when {
                    weeklyKg > 0.45 || (waistDiff >= 1.0f && muscleDiff <= 0.2f) ->
                        "ALARM REKOMPOZYCJI: Waga rośnie za szybko (${"%.2f".format(weeklyKg)} kg/tydz.) lub obwód pasa wzrósł o +${"%.1f".format(waistDiff)} cm bez wzrostu klatki/bicepsa! Odkłada się tłuszcz — kliknij poniżej, aby obciąć dietę o -200 kcal."
                    weeklyKg in 0.12..0.40 && waistDiff < 0.8f ->
                        "IDEALNY PROGRES: Tempo +${"%.2f".format(weeklyKg)} kg/tydz., pas stabilny (${"%.1f".format(waistDiff)} cm), obwody mięśniowe +${"%.1f".format(muscleDiff)} cm."
                    weeklyKg < 0.05 ->
                        "STAGNACJA MASY (${"%.2f".format(weeklyKg)} kg/tydz.): Jeśli chcesz iść w górę${profile.targetWeightKg?.let { " do $it kg" } ?: ""}, możesz dołożyć +150 kcal."
                    else ->
                        "Tempo zmiany wagi: ${"%.2f".format(weeklyKg)} kg/tydz. | Zmiana pasa: ${"%.1f".format(waistDiff)} cm."
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Ciało, Obwody & Ewaluacja Standardu", style = MaterialTheme.typography.titleLarge)
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("1. Poranny Test Ewaluacji (90s leżąc z Polar H9)", style = MaterialTheme.typography.titleSmall)
                        Text("Twój zapisany Standard (Baseline): RHR ${config.restingBpm} BPM | HRV ${"%.1f".format(config.baselineRmssdMs)} ms")
                        if (evalRunning) {
                            Text("Trwa pomiar spoczynkowy... Pozostało: ${evalSecondsLeft}s", color = Color(0xFF4ADE80))
                        }
                        evalMeasuredRhr?.let { rhr ->
                            val rmssd = evalMeasuredRmssd ?: config.baselineRmssdMs
                            val diffHr = rhr - config.restingBpm
                            val readiness = when {
                                diffHr >= 6 -> "Niska gotowość (RHR +$diffHr BPM) — zrób dziś lżejszy trening"
                                diffHr <= -2 -> "Wysoka superkompensacja (RHR $diffHr BPM) — świetny dzień na progresję!"
                                else -> "Optymalna gotowość (RHR w normie: $rhr BPM)"
                            }
                            Text("Wynik testu: RHR $rhr BPM | HRV ${"%.1f".format(rmssd)} ms -> $readiness", color = Color(0xFF60A5FA))
                            TextButton(
                                onClick = {
                                    val updated = config.copy(restingBpm = rhr, baselineRmssdMs = rmssd)
                                    val (z2Min, z2Max) = HeartRateZones.zone2Karvonen(profile.ageYears, updated.restingBpm, profile.hrMaxBpm)
                                    configRepo.updateConfig(updated.copy(zone2MinBpm = z2Min, zone2MaxBpm = z2Max))
                                }
                            ) {
                                Text("Zapisz jako mój nowy Standard (Baseline) i przelicz Strefę 2")
                            }
                        }

                        Button(
                            onClick = {
                                if (!evalRunning) {
                                    ContextCompat.startForegroundService(
                                        context,
                                        Intent(context, BioForegroundService::class.java).apply {
                                            action = BioForegroundService.ACTION_START_BLE
                                        }
                                    )
                                    evalRunning = true
                                } else {
                                    evalRunning = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (evalRunning) "Zatrzymaj test" else "Start 90s Ewaluacji Spoczynkowej z H9")
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Strażnik Czystej Masy (Korekta kalorii: $currentAdjustmentKcal kcal)", style = MaterialTheme.typography.titleSmall)
                        Text(recompositionAudit, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    configRepo.updateConfig(config.copy(calorieAdjustmentKcal = currentAdjustmentKcal - 200))
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Korekta -200 kcal (Tnij tłuszcz)") }
                            OutlinedButton(
                                onClick = {
                                    configRepo.updateConfig(config.copy(calorieAdjustmentKcal = currentAdjustmentKcal + 150))
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Korekta +150 kcal (Masa)") }
                        }
                    }
                }
            }

            item {
                Text("2. Zapisz dzisiejszą wagę i obwody (cm):", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it },
                        label = { Text("Waga (kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = waistText,
                        onValueChange = { waistText = it },
                        label = { Text("Pas/Talia (cm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = chestText,
                        onValueChange = { chestText = it },
                        label = { Text("Klatka (cm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = bicepsText,
                        onValueChange = { bicepsText = it },
                        label = { Text("Biceps (cm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = {
                        val w = weightText.replace(",", ".").toFloatOrNull() ?: profile.weightKg
                        val waist = waistText.replace(",", ".").toFloatOrNull() ?: 84f
                        val chest = chestText.replace(",", ".").toFloatOrNull() ?: 104f
                        val bic = bicepsText.replace(",", ".").toFloatOrNull() ?: 38f
                        scope.launch {
                            dao.insertBodyMeasurement(
                                BodyMeasurementEntity(
                                    timestampMs = System.currentTimeMillis(),
                                    weightKg = w,
                                    waistCm = waist,
                                    chestCm = chest,
                                    bicepsCm = bic,
                                    morningRestingBpm = evalMeasuredRhr ?: hr.bpm,
                                    morningRmssdMs = evalMeasuredRmssd ?: hr.rmssdMs?.toFloat()
                                )
                            )
                            // Waga trafia do serii wagi (jedyne źródło trendu); waga w profilu = najnowszy wpis.
                            profileRepo.recordWeight(w)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Zapisz pomiary ciała i przelicz kalorie") }
            }

            // 3. Przypomnienie na telefon o pomiarze wagi i obwodów
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("3. Przypomnienie na telefon (Waga i Obwody)", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to "Codziennie", 3 to "Co 3 dni", 7 to "Co 7 dni").forEach { (days, label) ->
                                FilterChip(
                                    selected = reminderDays == days,
                                    onClick = { reminderDays = days },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = reminderHourText,
                                onValueChange = { reminderHourText = it },
                                label = { Text("Godzina (0-23)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = reminderMinText,
                                onValueChange = { reminderMinText = it },
                                label = { Text("Minuta (0-59)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    val h = (reminderHourText.toIntOrNull() ?: 7).coerceIn(0, 23)
                                    val m = (reminderMinText.toIntOrNull() ?: 30).coerceIn(0, 59)
                                    BodyReminderReceiver.scheduleReminder(context, reminderDays, h, m)
                                    reminderEnabled = true
                                    reminderStatus = "Ustawiono przypomnienie co $reminderDays dni o %02d:%02d".format(h, m)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (reminderEnabled) "Zaktualizuj alarm" else "Włącz przypomnienie")
                            }
                            if (reminderEnabled) {
                                OutlinedButton(
                                    onClick = {
                                        BodyReminderReceiver.cancelReminder(context)
                                        reminderEnabled = false
                                        reminderStatus = "Wyłączono przypomnienia"
                                    }
                                ) { Text("Wyłącz") }
                            }
                        }
                        TextButton(onClick = { BodyReminderReceiver.postReminderNotification(context) }) {
                            Text("Testuj powiadomienie teraz")
                        }
                        if (reminderStatus.isNotEmpty()) {
                            Text(reminderStatus, style = MaterialTheme.typography.bodySmall, color = Color(0xFF4ADE80))
                        }
                    }
                }
            }

            if (history.isNotEmpty()) {
                item { Text("Historia obwodów i wagi:", style = MaterialTheme.typography.titleSmall) }
                val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                items(history.take(8)) { b ->
                    Text("• ${fmt.format(Date(b.timestampMs))}: ${b.weightKg} kg | Pas: ${b.waistCm} cm | Klatka: ${b.chestCm} cm | Biceps: ${b.bicepsCm} cm")
                }
            }
        }
    }
}