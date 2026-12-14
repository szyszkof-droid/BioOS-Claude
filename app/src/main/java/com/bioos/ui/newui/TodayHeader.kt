package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.core.bus.StepSnapshot
import java.util.Locale

@Composable
fun TodayAppBar(onProfile: () -> Unit, modifier: Modifier = Modifier, title: String = "Dziś") {
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("BioOS", style = MaterialTheme.typography.titleLarge, color = BioTokens.Accent)
        Text("/", color = BioTokens.TextSecondary)
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        IconButton(onClick = onProfile) {
            Box(Modifier.size(34.dp).background(BioTokens.Accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PersonOutline, "Profil i ustawienia", tint = BioTokens.OnAccent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayHeader(
    dateText: String,
    steps: StepSnapshot,
    hr: HeartRateSnapshot,
    onToggleH9: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onFlushSteps: (() -> Unit)? = null
) {
    var showStepsInfo by rememberSaveable { mutableStateOf(false) }
    val count = if (steps.hasReading) groupDigits(steps.stepsToday) else "—"
    if (showStepsInfo) {
        AlertDialog(
            onDismissRequest = { showStepsInfo = false },
            containerColor = BioTokens.Surface,
            title = { Text("Kroki dziś: $count", color = BioTokens.Text) },
            text = {
                Text(
                    steps.note ?: if (steps.hasReading) {
                        "Odczyt ze sprzętowego licznika kroków telefonu (TYPE_STEP_COUNTER). Czujnik aktualizuje licznik przy kolejnych krokach."
                    } else {
                        "Oczekiwanie na pierwszy odczyt ze sprzętowego licznika kroków telefonu."
                    },
                    color = BioTokens.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { showStepsInfo = false }) { Text("OK", color = BioTokens.Accent) }
            },
            dismissButton = onFlushSteps?.let { flush ->
                {
                    TextButton(onClick = { flush(); showStepsInfo = false }) { Text("Odśwież") }
                }
            }
        )
    }
    val formattedDate = dateText.replaceFirstChar { it.titlecase(Locale.forLanguageTag("pl-PL")) }
    val date: @Composable () -> Unit = {
        Column {
            Text(
                formattedDate,
                style = MaterialTheme.typography.titleMedium,
                color = BioTokens.Text,
                modifier = Modifier.semantics { heading() }.testTag("today_date")
            )
        }
    }
    val controls: @Composable () -> Unit = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
            Box(
                Modifier.heightIn(min = BioTokens.MinTouch).clip(CircleShape).clickable(
                    role = Role.Button,
                    onClickLabel = "Szczegóły licznika kroków",
                    onClick = { showStepsInfo = true }
                ),
                contentAlignment = Alignment.Center
            ) {
                Row(Modifier.background(BioTokens.SurfaceRaised, CircleShape).heightIn(min = 36.dp)
                    .padding(horizontal = 8.dp).semantics(mergeDescendants = true) {
                        contentDescription = "Kroki dziś: $count"
                        if (steps.approximate && steps.hasReading) stateDescription = "Szacunkowa liczba kroków"
                    },
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, "Kroki", tint = BioTokens.Accent, modifier = Modifier.size(16.dp))
                    if (steps.approximate && steps.hasReading) EstimateMark()
                    Text(count, fontSize = BioTokens.Small, color = BioTokens.Text, modifier = Modifier.testTag("today_steps"))
                    Text("kr.", fontSize = BioTokens.Caption, color = BioTokens.Text)
                }
            }
            H9Status(hr, onToggleH9)
            IconButton(onClick = onSettings, modifier = Modifier.size(BioTokens.MinTouch)) {
                Box(Modifier.size(38.dp).background(BioTokens.Surface, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Settings, "Ustawienia aplikacji", tint = BioTokens.TextSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth < 345.dp || LocalDensity.current.fontScale > 1.1f) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { date(); controls() }
        } else {
            val controlsMaxWidth = maxWidth - 80.dp
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { date() }
                Box(Modifier.widthIn(max = controlsMaxWidth)) { controls() }
            }
        }
    }
}

@Composable
private fun H9Status(hr: HeartRateSnapshot, onToggle: () -> Unit) {
    val idle = hr.status == SensorStatus.DISCONNECTED || hr.status == SensorStatus.ERROR
    val fresh = hr.isFresh()
    val label = when (hr.status) {
        SensorStatus.DISCONNECTED -> "rozłączony"
        SensorStatus.SCANNING -> "wyszukiwanie"
        SensorStatus.CONNECTING -> "łączenie"
        SensorStatus.CONNECTED_NO_DATA, SensorStatus.STALE -> "brak sygnału"
        SensorStatus.LIVE -> if (fresh) "${hr.bpm} BPM" else "brak sygnału"
        SensorStatus.ERROR -> "błąd połączenia"
    }
    val tint = when {
        hr.status == SensorStatus.ERROR -> BioTokens.Danger
        fresh -> BioTokens.Accent
        else -> BioTokens.Warn
    }
    val actionDesc = if (idle) "Pas H9: $label. Stuknij, aby połączyć." else "Pas H9: $label. Stuknij, aby rozłączyć."
    Box(Modifier.heightIn(min = BioTokens.MinTouch).clip(CircleShape).clickable(
        role = Role.Button, onClickLabel = if (idle) "Połącz z paskiem" else "Rozłącz pas", onClick = onToggle
    ).semantics { contentDescription = actionDesc }.testTag("today_h9"), contentAlignment = Alignment.Center) {
        Row(Modifier.background(BioTokens.SurfaceRaised, CircleShape).heightIn(min = 36.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (idle) Icons.Outlined.BluetoothDisabled else Icons.Outlined.Bluetooth, null, tint = tint, modifier = Modifier.size(15.dp))
            Text("H9 · $label", fontSize = BioTokens.Caption, fontWeight = FontWeight.SemiBold, color = tint)
            Box(Modifier.size(5.dp).background(tint, CircleShape))
        }
    }
}
