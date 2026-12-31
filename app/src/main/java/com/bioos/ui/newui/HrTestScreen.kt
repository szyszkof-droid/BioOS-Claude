package com.bioos.ui.newui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.hr.HeartRateHub
import com.bioos.domain.cardio.*
import com.bioos.domain.profile.ProfileValidation
import com.bioos.domain.profile.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun HrTestScreen(hub: HeartRateHub, profile: UserProfile, config: UserProfileConfig,
                          status: String, linkAction: String, onToggleLink: () -> Unit,
                          onCancel: () -> Unit, onSave: suspend (HrTestResult) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val format = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    var protocol by rememberSaveable { mutableStateOf(HrTestProtocol.RAMP) }
    var day by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var value by rememberSaveable { mutableStateOf("") }
    var fromStrap by rememberSaveable { mutableStateOf(false) }
    var started by rememberSaveable { mutableStateOf<Long?>(null) }
    var measurementSource by rememberSaveable { mutableStateOf<String?>(null) }
    val interrupted = started != null && measurementSource != hub.instanceId
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val startTime = started.takeUnless { interrupted }
    val bpm = value.toIntOrNull()
    val valid = bpm != null && bpm in ProfileValidation.HR_MAX_RANGE
    val date = LocalDate.ofEpochDay(day)

    LaunchedEffect(hub, startTime) {
        if (startTime == null) return@LaunchedEffect
        val peakFilter = com.bioos.domain.cardio.SustainedHrPeakFilter()
        callbackFlow {
            val remove = hub.addListener { packet ->
                if (packet.timestampMs >= startTime && packet.bpm > 0) trySend(packet.bpm)
            }
            awaitClose { remove() }
        }.buffer(Channel.UNLIMITED).collect { sample ->
            val sustained = peakFilter.offer(sample)
            if (sustained != null && sustained > (value.toIntOrNull() ?: 0)) {
                value = sustained.toString()
            }
        }
    }

    BioCard {
        BioSectionLabel("Próba wysiłkowa")
        Text("Protokół pomiaru", style = MaterialTheme.typography.titleLarge)
        Column(Modifier.selectableGroup()) {
            HrTestProtocol.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(protocol == option, enabled = started == null && !saving, role = Role.RadioButton) { protocol = option },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(protocol == option, null)
                    Spacer(Modifier.width(8.dp))
                    Text(option.label)
                }
            }
        }
        config.lastHrTest?.let { last ->
            Text("Ostatnia próba · ${last.peak} bpm · ${last.date.format(format)}")
            Text("${last.protocol.label} · " + if (last.fromStrap) "Polar H9" else "Wpis ręczny", color = BioTokens.TextSecondary)
        }
    }
    BioCard {
        BioSectionLabel("Pomiar z pasa Polar H9")
        Text(status, color = BioTokens.TextSecondary)
        BioButton(linkAction, onToggleLink, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = !saving)
        if (started == null || interrupted) {
            if (interrupted) {
                val last = bpm?.let { " Ostatni częściowy odczyt to $it bpm." }.orEmpty()
                Text("Pomiar przerwany po ponownym uruchomieniu.$last Rozpocznij nową próbę lub anuluj bez zmian.",
                    color = BioTokens.Warn)
            }
            BioButton("Rozpocznij pomiar", {
                value = ""
                day = LocalDate.now().toEpochDay()
                fromStrap = true
                measurementSource = hub.instanceId
                started = System.currentTimeMillis()
            }, Modifier.fillMaxWidth(), enabled = !saving)
        } else {
            Text("Tętno szczytowe · " + (bpm?.let { "$it bpm" } ?: "—"), style = MaterialTheme.typography.headlineSmall)
            if (bpm == null) Text("Oczekiwanie na 3 spójne odczyty z pasa (filtr zakłóceń)", color = BioTokens.TextSecondary)
            BioButton("Zakończ pomiar", { started = null; measurementSource = null }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        }
    }
    if (started == null) {
        BioCard {
            BioSectionLabel("Wynik próby")
            SettingsNumber("Tętno szczytowe", "bpm", value) { value = it; fromStrap = false; error = false }
            Text("Źródło · " + when { value.isBlank() -> "—"; fromStrap -> "Polar H9"; else -> "Wpis ręczny" })
            BioButton("Data próby · " + date.format(format), {
                DatePickerDialog(context, { _, y, m, d ->
                    day = LocalDate.of(y, m + 1, d).toEpochDay()
                }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                    datePicker.maxDate = System.currentTimeMillis()
                }.show()
            }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = !fromStrap && !saving)
            if (value.isNotEmpty() && !valid) Text("! Zakres HRmax w profilu wynosi 120–230 bpm.", color = BioTokens.Warn)
        }
        if (valid && bpm != null) {
            BioCard {
                BioSectionLabel("Porównanie z oszacowaniem")
                HrMaxFormula.entries.forEach { formula ->
                    val estimate = formula.estimate(profile.ageYears)
                    val delta = estimate - bpm
                    Text("${formula.label} · $estimate bpm (${if (delta > 0) "+" else ""}$delta bpm)")
                }
            }
            ZoneRanges(bpm, config.restingBpm, config.referenceZonesUseReserve)
        }
        if (error) Text("! Nie zapisano wyniku. Można ponowić zapis.", color = BioTokens.Warn)
        BioButton(bpm?.takeIf { valid }?.let { "Ustaw HRmax $it bpm" } ?: "Ustaw HRmax", {
            if (valid && bpm != null && !saving) {
                val result = HrTestResult(bpm, protocol, date, fromStrap)
                saving = true
                scope.launch {
                    try { withContext(NonCancellable) { onSave(result) } }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = true }
                    finally { saving = false }
                }
            }
        }, Modifier.fillMaxWidth(), enabled = valid && !saving)
    }
    BioButton("Anuluj bez zmian", onCancel, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST, enabled = !saving)
}
