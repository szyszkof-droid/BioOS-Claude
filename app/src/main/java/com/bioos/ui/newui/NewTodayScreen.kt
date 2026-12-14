package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Stan karty „Poranek” (Dziś, 2b): pola, informacja o wadze, decyzja dnia i wynik ostatniego zapisu. Wszystko gotowe z kodu — ekran niczego nie liczy. */
class NewMorningState(
    val weightText: String, val onWeight: (String) -> Unit, val weightInfo: String,
    val sleepText: String, val onSleep: (String) -> Unit,
    val readiness: Int?, val onReadiness: (Int) -> Unit,
    val decisionTitle: String, val decisionTone: BioTone, val decisionReasons: List<String>,
    val saving: Boolean, val message: String?, val messageIsError: Boolean, val onSave: () -> Unit,
    /** 2g1: etykieta przycisku zapisu („Zapisz poranek” / „Zaktualizuj poranek”). */
    val saveLabel: String = "Zapisz poranek",
    /** 2g1: „Poranek zapisany ✓ · waga, sen” — gdy niepuste i jest [onChange], karta na Dziś zwija się do jednej linii z „Zmień” (otwiera pełny ekran today:checkin). */
    val savedLine: String? = null, val onChange: (() -> Unit)? = null,
    val missingReadings: Boolean = false,
    val weightError: Boolean = false,
    val sleepError: Boolean = false,
    val onDeleteToday: (() -> Unit)? = null,
    val deleteConfirmText: String? = null
)

/** Stan karty treningu: [summary] = opis dnia planu (null = brak planu), [hint] = podpowiedź decyzji dnia; „Zacznij” to PRZEJŚCIE do zakładki Trening (nie start sesji). */
class NewTrainingState(val summary: String?, val weekNote: String?, val hint: String?, val hintTone: BioTone, val loading: Boolean, val onOpen: () -> Unit, val sessionActive: Boolean = false)

/** Karta „Poranek”: waga, sen, suwak gotowości (1–10, „nie wybrano”), decyzja dnia i jeden przycisk „Zapisz poranek”. */
@Composable
fun NewMorningCard(s: NewMorningState) {
    val saveFailed = s.message != null && s.messageIsError
    if (s.savedLine != null && s.onChange != null && !s.saving && !saveFailed) {
        BioCard(tone = BioTone.OK, modifier = Modifier.testTag("morning_collapsed")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.savedLine, fontSize = 14.sp, color = BioTokens.Text, modifier = Modifier.weight(1f).testTag("morning_saved_line"))
                BioChip("Zmień", s.onChange, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("morning_change"))
            }
            if (s.message != null && !s.messageIsError) {
                Text(s.message, fontSize = BioTokens.Helper, color = BioTokens.Accent, modifier = Modifier.padding(top = 4.dp).testTag("morning_saved_confirm"))
            }
            Text(s.decisionTitle, style = MaterialTheme.typography.titleSmall, color = s.decisionTone.fg(), modifier = Modifier.padding(top = 6.dp).testTag("morning_collapsed_decision"))
            if (s.decisionReasons.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    s.decisionReasons.forEach { Text("• $it", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary) }
                }
            }
        }
        return
    }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete && s.onDeleteToday != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = BioTokens.Surface,
            title = { Text("Usunąć dzisiejszy wpis?", color = BioTokens.Text) },
            text = { Text(s.deleteConfirmText ?: "Usunięte zostaną dzisiejsze dane poranka (waga, sen i gotowość). Pomiar HRV pozostanie zapisany.", color = BioTokens.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; s.onDeleteToday.invoke() }) {
                    Text("Usuń", color = BioTokens.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Anuluj") }
            }
        )
    }
    BioCard(modifier = Modifier.testTag("morning_card")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BioSectionLabel("Poranek", Modifier.weight(1f))
            if (s.missingReadings) Text("Brak odczytów", color = BioTokens.Warn, style = MaterialTheme.typography.labelSmall)
        }
        Text(s.decisionTitle, style = MaterialTheme.typography.titleMedium,
            color = if (s.missingReadings) BioTokens.Accent else s.decisionTone.fg(),
            modifier = Modifier.padding(top = 4.dp).testTag("morning_decision"))
        if (s.decisionReasons.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp).background(BioTokens.Background, BioTokens.shapes.small)
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                s.decisionReasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary) }
            }
        }
        MorningField("Waga", "kg", s.weightText, s.onWeight, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("morning_weight"), isError = s.weightError)
        Text(s.weightInfo, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(start = 4.dp, top = 4.dp).testTag("morning_weight_info"))
        MorningField("Sen tej nocy", "godziny", s.sleepText, s.onSleep, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("morning_sleep"), isError = s.sleepError)
        Text("Czas snu podaje się ręcznie.", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        ReadinessSlider(s.readiness, s.onReadiness, Modifier.padding(top = 12.dp))
        val hasInput = s.weightText.isNotBlank() || s.sleepText.isNotBlank() || s.readiness != null
        if (!hasInput) Text("Do zapisu wystarczy waga, sen lub gotowość.", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 8.dp))
        BioButton(if (s.saving) "Zapisywanie…" else s.saveLabel, s.onSave, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("morning_save"),
            enabled = hasInput && !s.saving, height = BioTokens.ActionHeight, icon = Icons.Outlined.CheckCircle)
        if (s.onDeleteToday != null) {
            BioButton("Usuń dzisiejszy wpis", { confirmDelete = true }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("morning_delete_today"),
                enabled = !s.saving, kind = BioButtonKind.OUTLINED)
        }
        s.message?.let { Text(it, fontSize = BioTokens.Small, color = if (s.messageIsError) BioTokens.Danger else BioTokens.Accent, modifier = Modifier.padding(top = 6.dp).testTag("morning_message")) }
    }
}

@Composable
private fun MorningField(label: String, unit: String, value: String, onChange: (String) -> Unit, modifier: Modifier, isError: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier, singleLine = true, isError = isError,
        label = { Text(label) }, placeholder = { Text("—") },
        trailingIcon = { Text(unit, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = BioTokens.SurfaceRaised, unfocusedContainerColor = BioTokens.SurfaceRaised,
            errorContainerColor = BioTokens.SurfaceRaised,
            focusedBorderColor = BioTokens.Accent, unfocusedBorderColor = Color.Transparent,
            errorBorderColor = BioTokens.Danger, errorLabelColor = BioTokens.Danger, errorTrailingIconColor = BioTokens.Danger
        ),
        shape = BioTokens.shapes.small, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

/** Karta treningu dziś: dzień planu, podpowiedź decyzji dnia i „Zacznij” (przejście do zakładki Trening). */
@Composable
fun NewTrainingCard(t: NewTrainingState) {
    BioCard(modifier = Modifier.testTag("training_card")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            BioSectionLabel("Trening dziś", Modifier.weight(1f))
            if (!t.loading && t.summary != null) t.weekNote?.let {
                Text(it, color = BioTokens.Text, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f, fill = false).background(BioTokens.SurfaceRaised, BioTokens.shapes.small).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        when {
            t.loading -> Text("Wczytywanie planu…", fontSize = 14.sp, color = BioTokens.TextSecondary)
            t.summary == null -> Text("Brak planu siłowego. Plan można utworzyć w zakładce Trening.", fontSize = 14.sp, color = BioTokens.TextSecondary, modifier = Modifier.testTag("training_none"))
            else -> {
                Text(t.summary, style = MaterialTheme.typography.titleMedium, color = BioTokens.Text, modifier = Modifier.padding(top = 10.dp).testTag("training_summary"))
                t.hint?.let { Text(it, fontSize = BioTokens.Small, color = t.hintTone.fg(), modifier = Modifier.padding(top = 4.dp).testTag("training_hint")) }
            }
        }
        if (!t.loading && t.summary != null) Text("Decyzja dnia nie zmienia zapisanego planu.", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 4.dp))
        BioButton(when { t.sessionActive -> "Kontynuuj trening"; t.loading || t.summary == null -> "Otwórz trening"; else -> "Zacznij trening" }, t.onOpen,
            Modifier.fillMaxWidth().padding(top = 12.dp).testTag("training_start"), height = BioTokens.ActionHeight, icon = Icons.Outlined.PlayArrow)
    }
}

/**
 * Plansza „Dziś” (2b; tylko z flagą „Nowy interfejs”): pierścień kcal + paski makro (cel z `DailyTargets`, spożycie z dziennika; brak wpisów = „—”, nie 0), karta „Poranek”, poranny HRV (istniejąca karta),
 * karta treningu (bez FAB „Dodaj głosem”: Kuchnia jest w dolnym pasku, FAB zasłaniał suwak gotowości; FAB „Dodaj głosem” zostaje w Diecie). Narzędzia (H9, przypomnienia) pod „Więcej”. Chipy kroków/H9 i ikona ustawień są w górnym pasku.
 */
@Composable
fun NewTodayScreen(
    targetKcal: Int, eatenKcal: Int?, macros: List<MacroBar>, goalLabel: String,
    morning: NewMorningState, hrv: @Composable () -> Unit, training: NewTrainingState, more: @Composable () -> Unit,
    series: List<com.bioos.domain.history.SeriesRow> = emptyList(), estimateNote: String? = null,
    header: (@Composable () -> Unit)? = null
) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().imePadding().testTag("new_today"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (header != null) item(key = "header") { header() }
        item { CalorieRingCard(eatenKcal, targetKcal, macros, goalLabel = goalLabel, estimateNote = estimateNote) }
        item { NewMorningCard(morning) }
        item { hrv() }
        item { NewTrainingCard(training) }
        if (series.isNotEmpty()) item { NewSeriesCard(series) }
        item { BioButton(if (showMore) "Mniej" else "Więcej", { showMore = !showMore }, Modifier.fillMaxWidth().testTag("today_more"), kind = BioButtonKind.OUTLINED) }
        if (showMore) item { Column(Modifier.testTag("today_more_content"), verticalArrangement = Arrangement.spacedBy(10.dp)) { more() } }
    }
}
