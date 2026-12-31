package com.bioos.ui.newui

import com.bioos.ui.rememberLoadedState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bioos.data.body.PhotoBitmaps
import com.bioos.domain.body.*
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.ui.charts.ChartPoint
import com.bioos.ui.charts.TrendChart
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val primarySites = listOf(Site.WAIST, Site.CHEST, Site.BICEPS)
private fun cm(value: Double) = String.format(Locale.forLanguageTag("pl-PL"), "%.1f cm", value)

private enum class BodyHistoryRange(val label: String) {
    FOUR_WEEKS("4 tyg."), TWELVE_WEEKS("12 tyg."), SIX_MONTHS("6 mies."), ALL("Wszystko");

    fun measurementsInRange(rows: List<BodyMeasurement>, today: LocalDate): List<BodyMeasurement> {
        val start = when (this) {
            FOUR_WEEKS -> today.minusWeeks(4)
            TWELVE_WEEKS -> today.minusWeeks(12)
            SIX_MONTHS -> today.minusMonths(6)
            ALL -> return rows
        }
        val firstDay = start.plusDays(1).toString()
        val lastDay = today.toString()
        return rows.filter { it.dayKey in firstDay..lastDay }
    }
}

@Composable
internal fun NewBodyScreen(
    today: String, measurements: List<BodyMeasurement>, weights: List<WeightEntry>, heightCm: Int,
    weight: String, a: Map<Site, String>, b: Map<Site, String>,
    onWeight: (String) -> Unit, onReading: (Site, Boolean, String) -> Unit, saving: Boolean,
    errors: List<String>, warnings: List<String>, info: String?, onSave: () -> Unit,
    photos: List<BodyPhoto>, photoFile: (BodyPhoto) -> File, onPhoto: (PhotoAngle) -> Unit,
    photoMessage: String?, weightNote: @Composable () -> Unit, comparison: @Composable () -> Unit,
    onDeleteMeasurement: ((String) -> Unit)? = null
) {
    var protocol by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var range by rememberSaveable { mutableStateOf(BodyHistoryRange.TWELVE_WEEKS) }
    val visibleMeasurements = remember(today, measurements, range) { range.measurementsInRange(measurements, LocalDate.parse(today)) }
    var comparePhotos by rememberSaveable { mutableStateOf(false) }
    var showMessages by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteDayKey by rememberSaveable { mutableStateOf<String?>(null) }
    val messages = errors + warnings
    val liveWeightError = remember(weight) {
        val trimmed = weight.trim().replace(',', '.')
        if (trimmed.isEmpty()) null
        else {
            val parsed = trimmed.toFloatOrNull()
            when {
                parsed == null || !parsed.isFinite() -> "Waga: to nie jest liczba."
                parsed !in com.bioos.domain.profile.ProfileValidation.WEIGHT_MIN..com.bioos.domain.profile.ProfileValidation.WEIGHT_MAX ->
                    "Waga: ${com.bioos.domain.profile.ProfileValidation.WEIGHT_MIN.toInt()}–${com.bioos.domain.profile.ProfileValidation.WEIGHT_MAX.toInt()} kg."
                else -> null
            }
        }
    }
    val hasLiveReadingError = remember(a.toMap(), b.toMap()) {
        Site.entries.any { site ->
            val reading = Reading(MeasurementRules.parseCm(a[site].orEmpty()), MeasurementRules.parseCm(b[site].orEmpty()))
            !reading.isEmpty && !MeasurementRules.validate(mapOf(site to reading)).ok
        }
    }
    val hasLiveError = liveWeightError != null || hasLiveReadingError
    confirmDeleteDayKey?.let { dayKeyToDelete ->
        AlertDialog(
            onDismissRequest = { confirmDeleteDayKey = null },
            containerColor = BioTokens.Surface,
            title = { Text("Usunąć pomiar obwodów?") },
            text = { Text("Pomiar obwodów z dnia ${PolishDates.formatDayKey(dayKeyToDelete)} zostanie trwale usunięty. Zapis wagi pozostaje bez zmian.") },
            confirmButton = {
                BioButton("Usuń pomiar", {
                    confirmDeleteDayKey = null
                    onDeleteMeasurement?.invoke(dayKeyToDelete)
                }, kind = BioButtonKind.DANGER)
            },
            dismissButton = { TextButton(onClick = { confirmDeleteDayKey = null }) { Text("Anuluj") } }
        )
    }
    if (showMessages && messages.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showMessages = false },
            title = { Text(info ?: "Uwagi do pomiaru") },
            text = { LazyColumn { items(messages) { Text("! $it", Modifier.padding(vertical = 4.dp)) } } },
            confirmButton = { TextButton(onClick = { showMessages = false }) { Text("Zamknij") } }
        )
    }
    val hasReading = a.values.any { it.isNotBlank() } || b.values.any { it.isNotBlank() }
    val replaces = measurements.lastOrNull()?.dayKey == today
    Column(Modifier.fillMaxSize().imePadding().background(BioTokens.Background)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("body_content"),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                BioCard {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { protocol = !protocol },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Protokół pomiaru", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(if (protocol) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            if (protocol) "Zwiń protokół" else "Rozwiń protokół")
                    }
                    if (protocol) Text("Pomiary rano, po toalecie i przed posiłkiem lub treningiem. Przy każdym pomiarze ta sama strona ciała i ta sama pozycja. Taśma przylega bez ucisku. Talia na wysokości pępka, po normalnym wydechu. Biceps napięty, po prawej stronie. Dwa odczyty pozwalają obliczyć średnią.",
                        style = MaterialTheme.typography.bodyMedium, color = BioTokens.TextSecondary)
                }
            }
            item {
                BioCard {
                    BioSectionLabel(PolishDates.formatDayKey(today))
                    Text("Dzisiejszy pomiar", style = MaterialTheme.typography.titleLarge)
                    Text("Masa ciała", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
                    Text(weights.lastOrNull()?.let { "Ostatni wpis: ${com.bioos.domain.format.PolishNumbers.kg(it.weightKg)} · ${PolishDates.formatDayKey(it.dayKey)}" }
                        ?: "Ostatni wpis: —", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    OutlinedTextField(weight, onWeight, Modifier.fillMaxWidth().testTag("body_weight"), enabled = !saving, singleLine = true,
                        isError = liveWeightError != null,
                        label = { Text("Waga (opcjonalnie)") }, suffix = { Text("kg") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    if (liveWeightError != null) {
                        Text("! $liveWeightError", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                    } else {
                        Text("Samą wagę bez obwodów zapisuje się w Poranku (Dziś) lub w Diecie.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    }
                    val sites = if (more) Site.entries else primarySites
                    sites.forEach { site ->
                        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = BioTokens.Outline)
                        val previous = measurements.lastOrNull { it.avg(site) != null }?.avg(site)
                        ReadingFields(site, previous, a[site].orEmpty(), b[site].orEmpty(), !saving, onReading)
                    }
                    BioButton(if (more) "Zwiń pozostałe obwody" else "Pozostałe obwody", { more = !more }, kind = BioButtonKind.GHOST)
                }
            }
            item { BodyTrends(visibleMeasurements, weights, heightCm, range, { range = it }, weightNote) }
            item {
                BioCard {
                    Text("Fotografie sylwetki", style = MaterialTheme.typography.titleLarge)
                    Text("Zdjęcia w prywatnym katalogu aplikacji. Do porównań najlepiej utrzymać to samo oświetlenie i ustawienie.",
                        style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PhotoAngle.entries.forEach { angle ->
                            val latest = photos.filter { it.angle == angle }.maxByOrNull { it.timestampMs }
                            val bitmap by rememberLoadedState<android.graphics.Bitmap?>(null, latest?.id) {
                                latest?.let { withContext(Dispatchers.IO) { PhotoBitmaps.decodeSampled(photoFile(it), 240) } }
                            }
                            Column(Modifier.weight(1f).clip(BioTokens.shapes.small).background(BioTokens.Background)
                                .clickable(onClickLabel = "Dodaj zdjęcie: ${angle.label}") { onPhoto(angle) }.padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.fillMaxWidth().height(72.dp), contentAlignment = Alignment.Center) {
                                    val thumb = bitmap
                                    if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else Icon(Icons.Outlined.AddAPhoto, null, tint = BioTokens.Accent)
                                }
                                Text(angle.label, style = MaterialTheme.typography.labelLarge)
                                Text(latest?.let { PolishDates.formatDayKey(it.dayKey) } ?: "Brak zdjęcia",
                                    style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
                            }
                        }
                    }
                    photoMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (photos.isNotEmpty()) {
                        BioButton(if (comparePhotos) "Zwiń historię zdjęć" else "Historia i porównanie zdjęć", { comparePhotos = !comparePhotos }, kind = BioButtonKind.GHOST)
                        if (comparePhotos) comparison()
                    }
                }
            }
            item {
                BioButton(if (history) "Zwiń historię pomiarów" else "Historia pomiarów (${visibleMeasurements.size})",
                    { history = !history }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            }
            if (history) {
                if (visibleMeasurements.isEmpty()) item { Text("Brak pomiarów w wybranym okresie.", color = BioTokens.TextSecondary) }
                items(visibleMeasurements.asReversed(), key = { it.dayKey }) { measurement ->
                    BioCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(PolishDates.formatDayKey(measurement.dayKey), style = MaterialTheme.typography.titleMedium)
                            if (onDeleteMeasurement != null) {
                                IconButton(onClick = { confirmDeleteDayKey = measurement.dayKey }, enabled = !saving) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Usuń pomiar", tint = BioTokens.TextSecondary)
                                }
                            }
                        }
                        Site.entries.forEach { site -> measurement.avg(site)?.let {
                            Text("${site.label} · ${cm(it)}", style = MaterialTheme.typography.bodyMedium)
                        } }
                    }
                }
            }
            item {
                Text("Poranny pomiar HRV jest dostępny w zakładce Dziś. Przypomnienie o pomiarach można włączyć w Check-in.",
                    style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            }
        }
        BioBottomActionBar(solid = true) {
            // Keep the save action reachable even with several validation messages and the IME open.
            val feedback = if (messages.size > 1) null else errors.firstOrNull()?.let { "! $it" } ?: info?.let { message ->
                warnings.firstOrNull()?.let { "$message\n! $it" } ?: message
            }
            val hint = feedback ?: when {
                replaces && hasReading -> "! Zapis zastąpi dzisiejszy pomiar wszystkich obwodów."
                !hasReading && weight.isNotBlank() -> "Do zapisu potrzebny jest przynajmniej jeden obwód."
                else -> null
            }
            if (messages.size > 1) TextButton(onClick = { showMessages = true }) {
                Text(listOfNotNull(info, "! Pokaż uwagi (${messages.size})").joinToString(" "), color = BioTokens.Warn)
            } else hint?.let { Text(it, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = if (it.startsWith("!")) BioTokens.Warn else BioTokens.TextSecondary) }
            BioButton(if (saving) "Zapisywanie…" else if (replaces && hasReading) "Zastąp dzisiejszy pomiar" else "Zapisz pomiary",
                onSave, Modifier.fillMaxWidth().testTag("body_save"), enabled = hasReading && !saving && !hasLiveError, icon = Icons.Outlined.Check)
        }
    }
}

@Composable
private fun ReadingFields(site: Site, previous: Double?, a: String, b: String, enabled: Boolean, onReading: (Site, Boolean, String) -> Unit) {
    val reading = Reading(MeasurementRules.parseCm(a), MeasurementRules.parseCm(b))
    val check = if (reading.isEmpty) null else MeasurementRules.validate(mapOf(site to reading))
    Text(site.label, style = MaterialTheme.typography.titleMedium)
    Text("${if (site.weekly) "Co tydzień" else "Co 2 tygodnie"} · Poprzednio: ${previous?.let(::cm) ?: "—"}",
        style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (first in listOf(true, false)) {
            val index = if (first) 1 else 2
            OutlinedTextField(if (first) a else b, { onReading(site, first, it) }, Modifier.weight(1f).testTag("body_${site.name}_$index"),
                enabled = enabled, singleLine = true, label = { Text("Odczyt $index") }, suffix = { Text("cm") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
    }
    val avg = reading.average?.takeIf { check?.ok == true && it.isFinite() }
    Text("Średnia: ${avg?.let(::cm) ?: "—"}", Modifier.testTag("body_avg_${site.name}"),
        style = MaterialTheme.typography.labelLarge, color = if (avg == null) BioTokens.TextSecondary else BioTokens.Accent)
    (check?.errors.orEmpty() + check?.warnings.orEmpty()).forEach {
        Text("! $it", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
    }
}

@Composable
private fun BodyTrends(measurements: List<BodyMeasurement>, weights: List<WeightEntry>, heightCm: Int,
                       range: BodyHistoryRange, onRange: (BodyHistoryRange) -> Unit, weightNote: @Composable () -> Unit) {
    var site by rememberSaveable { mutableStateOf(Site.WAIST) }
    val recent = remember(weights) { weights.takeLast(60).map { ChartPoint(it.dayKey, it.weightKg.toDouble()) } }
    val avg = remember(weights) { WeightSeries.movingAverage(weights.takeLast(66)).takeLast(60).map { ChartPoint(it.first, it.second) } }
    val series = remember(site, measurements) { MeasurementSeries.series(site, measurements).map { ChartPoint(it.first, it.second) } }
    val waist = remember(measurements) { MeasurementSeries.series(Site.WAIST, measurements) }
    BioCard {
        Text("Trend wagi i obwodów", style = MaterialTheme.typography.titleLarge)
        TrendChart("Waga · średnia 7-dniowa", "kg", avg, secondary = recent, lineColor = BioTokens.Accent, secondaryColor = BioTokens.TextSecondary)
        weightNote()
        BioSectionLabel("Obwody", Modifier.padding(top = 12.dp))
        BioChipRow {
            BodyHistoryRange.entries.forEach { option ->
                BioChip(option.label, { onRange(option) }, Modifier.semantics { selected = option == range },
                    tone = if (option == range) BioTone.OK else BioTone.NEUTRAL)
            }
        }
        BioChipRow { Site.entries.forEach { s -> BioChip(s.label.substringBefore(" ("), { site = s }, tone = if (s == site) BioTone.OK else BioTone.NEUTRAL) } }
        if (series.isEmpty()) Text("Brak odczytów w wybranym okresie (${site.label}).",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        else TrendChart(site.label, "cm", series, lineColor = BioTokens.Accent)
        val ratios = remember(waist, heightCm) { if (heightCm > 0) waist.map { ChartPoint(it.first, MeasurementRules.waistToHeight(it.second, heightCm)) } else emptyList() }
        if (ratios.isNotEmpty()) TrendChart("Talia / wzrost · cel < 0,5", "", ratios, decimals = 3, lineColor = BioTokens.Accent)
        val biceps = remember(measurements) { measurements.mapNotNull { m ->
            val w = m.avg(Site.WAIST)
            val b = m.avg(Site.BICEPS)
            if (w != null && b != null && b > 0) ChartPoint(m.dayKey, MeasurementRules.waistToBiceps(w, b)) else null
        } }
        if (biceps.isNotEmpty()) TrendChart("Talia / biceps", "", biceps, decimals = 2, lineColor = BioTokens.Accent)
    }
}
