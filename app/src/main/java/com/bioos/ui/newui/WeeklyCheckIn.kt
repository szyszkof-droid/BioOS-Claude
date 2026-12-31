package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.MeasurementSeries
import com.bioos.domain.body.Site
import com.bioos.domain.body.WeightSeries
import com.bioos.domain.checkin.*
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.Goal
import com.bioos.domain.readiness.MorningRecord
import com.bioos.domain.readiness.ReadinessMath
import com.bioos.ui.charts.ChartPoint
import com.bioos.ui.charts.TrendChart
import java.time.temporal.IsoFields

internal fun LazyListScope.weeklyCheckInItems(
    stored: StoredReport?, goal: Goal, weights: List<WeightEntry>, measurements: List<BodyMeasurement>,
    morningRecords: List<MorningRecord>, busy: Boolean, onGenerate: () -> Unit,
    onDecide: (Int, Boolean) -> Unit, weightNote: @Composable () -> Unit
) {
    val today = DayKeys.of(System.currentTimeMillis())
    val date = stored?.dayKey ?: today
    val report = stored?.report
    /** Raport policzony dla innego celu żywieniowego niż obecny w profilu: jego korekt nie można przyjąć (blokuje to też [com.bioos.data.checkin.CheckInService.decide]). */
    val outdated = report != null && (report.goal != goal || !report.currentSignals)
    item(key = "weekly_header") {
        Column {
            Text("Check-in tygodniowy", style = MaterialTheme.typography.headlineSmall)
            Text("Tydzień ${DayKeys.parse(date).get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)} · ${PolishDates.formatDayKey(date)} · ${(report?.goal ?: goal).label}",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            if (stored != null && stored.decisions.isNotEmpty()) {
                val decided = stored.decisions.count { it.status != DecisionStatus.PENDING }
                Text("Rozpatrzone korekty: $decided z ${stored.decisions.size}", style = MaterialTheme.typography.labelLarge,
                    color = if (decided == stored.decisions.size) BioTokens.Accent else BioTokens.TextSecondary)
                if (stored.anyDecided && decided < stored.decisions.size) {
                    Text("Po zmianie dnia lub danych otwarta propozycja może wygasnąć. ${stored.nextReportHint}",
                        style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                }
            }
        }
    }
    item(key = "weekly_verdict") {
        val tone = when (report?.verdictKind) {
            VerdictKind.IDEAL -> BioTone.OK
            VerdictKind.DELOAD, VerdictKind.SAFETY_HOLD, VerdictKind.ADHERENCE_FIRST -> BioTone.WARN
            else -> BioTone.NEUTRAL
        }
        BioCard(tone = tone) {
            BioSectionLabel("Werdykt tygodnia", tone = tone)
            val verdict = if (report?.verdictKind == VerdictKind.DELOAD)
                "Spadek HRV i krótki sen wskazują na potrzebę tygodnia regeneracyjnego."
            else report?.verdict ?: "Brak raportu na ten tydzień."
            Text(verdict, Modifier.padding(vertical = 6.dp),
                style = MaterialTheme.typography.titleMedium)
            if (report == null) {
                Text("Po uzupełnieniu pomiarów w zakładce Ciało można porównać postępy z celem i przejrzeć proponowane korekty.",
                    style = MaterialTheme.typography.bodyMedium, color = BioTokens.TextSecondary)
                BioButton(if (busy) "Generowanie…" else "Wygeneruj raport tygodnia", onGenerate,
                    Modifier.fillMaxWidth().padding(top = 12.dp), enabled = !busy)
            } else {
                report.intakeWarning?.let {
                    Text(it, Modifier.testTag("weekly_intake_warning"), color = BioTokens.Warn)
                }
                Text(WeeklyCorrection.FLUCTUATION_NOTE, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                weightNote()
            }
        }
    }
    if (outdated && report != null) {
        item(key = "weekly_outdated") {
            BioCard(tone = BioTone.WARN) {
                BioSectionLabel("! Raport nieaktualny", tone = BioTone.WARN)
                if (!report.currentSignals) Text("Starszy raport wymaga ponownego sprawdzenia aktualności pomiarów. Podjęte decyzje pozostają w historii.")
                else Text("Raport policzono dla celu „${report.goal.label}”, a obecny cel to „${goal.label}”. Korekt z tego raportu nie można przyjąć — " +
                    "kalorie i plan zostają bez zmian.", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
                if (report.currentSignals || stored?.anyDecided == false) BioButton(if (busy) "Generowanie…" else "Wygeneruj raport dla obecnego celu", onGenerate,
                    Modifier.fillMaxWidth().padding(top = 8.dp).testTag("weekly_regenerate_goal"), enabled = !busy)
            }
        }
    }
    if (stored != null && report != null) {
        item { Text("Proponowane korekty", style = MaterialTheme.typography.titleMedium) }
        if (report.changes.isEmpty()) item { Text("Brak proponowanych korekt.", color = BioTokens.TextSecondary) }
        report.changes.forEachIndexed { index, change ->
            item(key = "weekly_change_$index") {
                ChangeCard(change, index, stored.decisions.getOrNull(index), busy, onDecide, canAccept = !outdated)
            }
        }
        weeklyNotes("Odłożone korekty", report.deferred.map { "${it.text} — ${it.reason}" })
        weeklyNotes("Zalecenia", report.advice)
        weeklyNotes("Co zostaje i dlaczego", report.unchanged)
        weeklyNotes("Dane użyte w raporcie", report.trends.filterNot { it == report.intakeWarning })
        if (stored.sleepHours != null) item { Text("Średni sen w raporcie: ${fmt(stored.sleepHours)} h", color = BioTokens.TextSecondary) }
        if (!stored.anyDecided && !outdated) item {
            BioButton("Przelicz raport ponownie", onGenerate, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = !busy)
        }
    }
    item(key = "weekly_trends") {
        BioCard {
            Text("Trend wagi i obwodów", style = MaterialTheme.typography.titleMedium)
            var history by rememberSaveable { mutableStateOf(false) }
            val recent = remember(weights, history, today) {
                if (history) weights.takeLast(60) else weights.filter { it.dayKey in DayKeys.plusDays(today, -6)..today }
            }
            val points = remember(weights, recent) {
                val days = recent.mapTo(mutableSetOf()) { it.dayKey }
                WeightSeries.movingAverage(weights.takeLast(66)).filter { it.first in days }.map { ChartPoint(it.first, it.second) }
            }
            val raw = remember(recent) { recent.map { ChartPoint(it.dayKey, it.weightKg.toDouble()) } }
            val weightTitle = if (history) "Średnia 7-dniowa (historia)" else "Średnia 7-dniowa (ostatnie 7 dni)"
            if (!history && raw.isEmpty() && weights.isNotEmpty()) {
                val lastWeight = weights.last()
                Text(
                    "Brak wpisów wagi z ostatnich 7 dni. Ostatni wpis: ${PolishDates.formatDayKey(lastWeight.dayKey)} · ${com.bioos.domain.format.PolishNumbers.kg(lastWeight.weightKg)}.",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = BioTokens.TextSecondary
                )
            } else {
                TrendChart(weightTitle, "kg", points, secondary = raw, lineColor = BioTokens.Accent, secondaryColor = BioTokens.TextSecondary)
            }
            if (weights.size > recent.size || history) BioButton(if (history) "Ostatnie 7 dni" else "Historia wagi",
                { history = !history }, kind = BioButtonKind.GHOST)
            var details by rememberSaveable { mutableStateOf(false) }
            BioButton(if (details) "Zwiń obwody" else "Pokaż obwody", { details = !details }, kind = BioButtonKind.GHOST)
            if (details) listOf(Site.WAIST, Site.BICEPS, Site.CHEST).forEach { site ->
                val series = remember(site, measurements) { MeasurementSeries.series(site, measurements).map { ChartPoint(it.first, it.second) } }
                TrendChart(site.label, "cm", series, lineColor = BioTokens.Accent)
            }
        }
    }
    item {
        val first = DayKeys.plusDays(today, -20)
        val hrv = morningRecords.count { it.rmssdMs != null && it.dayKey in first..today }
        val sleep = ReadinessMath.averageSleep(morningRecords, today)
        val entries = ReadinessMath.sleepEntries(morningRecords, today)
        BioCard {
            Text("Regeneracja", style = MaterialTheme.typography.titleMedium)
            Text("Pomiary HRV z 21 dni: $hrv")
            Text("Średni sen z 7 dni: ${sleep?.let { "${fmt(it)} h" } ?: "—"}")
            if (sleep == null) Text("Wpisy snu: $entries z 3 potrzebnych do oceny.", color = BioTokens.TextSecondary)
        }
    }
}

private fun LazyListScope.weeklyNotes(title: String, lines: List<String>) {
    if (lines.isEmpty()) return
    item(key = title) {
        BioCard {
            Text(title, style = MaterialTheme.typography.titleMedium)
            lines.forEach { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ChangeCard(change: Change, index: Int, decision: ChangeDecision?, busy: Boolean, onDecide: (Int, Boolean) -> Unit, canAccept: Boolean = true) {
    val pending = decision?.status == DecisionStatus.PENDING
    BioCard(tone = if (pending) BioTone.WARN else BioTone.NEUTRAL) {
        val label = when (change) {
            is Change.KcalOffset -> "Podaż kalorii"
            is Change.Volume -> "Objętość treningowa"
            is Change.Deload -> "Tydzień regeneracyjny"
            is Change.StepsAdvice -> "Kroki"
        }
        BioSectionLabel(when (decision?.status) {
            DecisionStatus.PENDING -> "! Wymaga decyzji"
            DecisionStatus.ACCEPTED -> "Przyjęto"
            DecisionStatus.REJECTED -> "Odrzucono"
            null -> "! Brak zapisu decyzji"
        }, tone = if (pending) BioTone.WARN else BioTone.NEUTRAL)
        val amount = when (change) {
            is Change.KcalOffset -> if (change.deltaKcal > 0) "+${change.deltaKcal} kcal" else "${change.deltaKcal} kcal"
            is Change.Volume -> "+${change.extraSets} ser./tydz."
            is Change.StepsAdvice -> "+${change.extraSteps} kroków/dz."
            is Change.Deload -> null
        }
        Text(listOfNotNull(label, amount).joinToString(" · "), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.titleMedium)
        Text(change.text, style = MaterialTheme.typography.bodyMedium)
        decision?.note?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.padding(top = 6.dp), color = BioTokens.TextSecondary) }
        if (pending) Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BioButton("Odrzuć", { onDecide(index, false) }, Modifier.weight(1f).testTag("weekly_reject_$index"),
                kind = BioButtonKind.OUTLINED, enabled = !busy, height = 56.dp)
            BioButton("Przyjmij", { onDecide(index, true) }, Modifier.weight(1f).testTag("weekly_accept_$index"),
                enabled = !busy && canAccept, height = 56.dp)
        }
    }
}
