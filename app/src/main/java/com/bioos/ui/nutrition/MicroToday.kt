package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.db.BioDao
import com.bioos.data.micro.LogMicroMapper
import com.bioos.domain.micro.LowFlag
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroRow
import com.bioos.domain.nutrition.MicroNorms
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex
import java.util.Locale

/** Formatowanie wartości mikro: bez zbędnych miejsc po przecinku, z jednostką aplikacji. */
fun formatMicro(m: Micro, v: Double): String {
    val s = when {
        v >= 100 -> "%.0f".format(Locale.forLanguageTag("pl-PL"), v)
        v >= 10 -> "%.1f".format(Locale.forLanguageTag("pl-PL"), v)
        else -> "%.2f".format(Locale.forLanguageTag("pl-PL"), v)
    }
    return "$s ${m.unit}"
}

/** Jedna linia: „Żelazo: 8,2 mg • 82% normy (10 mg) • niekompletne • !”. */
fun microLine(r: MicroRow): String = buildString {
    append("${r.micro.label}: ${formatMicro(r.micro, r.value)}")
    if (r.percent != null && r.norm != null) append(" • ${"%.0f".format(Locale.forLanguageTag("pl-PL"), r.percent)}% normy (${formatMicro(r.micro, r.norm.amount)})")
    else append(" • brak normy w źródle")
    if (r.incomplete) append(" • niekompletne")
    if (r.ai) append(" • !")
}

/** Flagi „nisko od 3 dni” liczone z dziennika; odświeżają się przy zmianie [refreshKey] (np. liczby dzisiejszych wpisów). */
@Composable
fun rememberLowMicroFlags(dao: BioDao, todayKey: String, sex: Sex?, ageYears: Int, refreshKey: Any?): Map<Micro, LowFlag> {
    val state by produceState(initialValue = emptyMap<Micro, LowFlag>(), todayKey, sex, ageYears, refreshKey) {
        value = runCatching { LogMicroMapper.lowFlags(dao, todayKey, MicroNorms.DEFAULT, sex, ageYears) }.getOrDefault(emptyMap())
    }
    return state
}

private fun lowText(f: LowFlag) =
    "Nisko od ${f.days} dni: średnio ${"%.0f".format(Locale.forLanguageTag("pl-PL"), f.averagePercent)}% normy" + (if (f.uncertain) " (dane niekompletne — może być więcej)" else "") + if (f.ai) " !" else ""

/** Czytelna lista mikro na dziś (Dieta): wartość, % normy, „niekompletne”, „!” i flaga niskiego spożycia. */
@Composable
fun MicroTodayList(rows: List<MicroRow>, hasEntries: Boolean, sex: Sex?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Mikroelementy dziś", style = MaterialTheme.typography.titleSmall)
        if (!hasEntries) Text("Brak wpisów — nic do zsumowania.", style = MaterialTheme.typography.bodySmall)
        rows.forEach { r ->
            val color = if (r.low != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            Text(microLine(r), style = MaterialTheme.typography.bodySmall, color = color)
            r.low?.let { Text(lowText(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
        }
        Text(
            "Norma: ${PolishNorms.SOURCE_SHORT}, dorośli — RDA/AI wg tabel źródła. „niekompletne” = któryś produkt nie ma tej wartości (suma i % to dolna granica), " +
                "„!” = w sumie są szacunki AI.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MicroNorms.DEFAULT.sexNote(sex)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Karta do Check-inu: tylko składniki z flagą „nisko od 3 dni”. */
@Composable
fun LowMicroCard(low: Map<Micro, LowFlag>, sex: Sex?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Mikroelementy: nisko od 3 dni", style = MaterialTheme.typography.titleSmall)
            if (low.isEmpty()) Text("Żaden składnik nie jest poniżej progu przez 3 ostatnie pełne dni (albo brakuje wpisów z tych dni).", style = MaterialTheme.typography.bodySmall)
            low.forEach { (m, f) -> Row { Text("${m.label}: ${lowText(f)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
            Text(
                "Średnia z 3 ostatnich pełnych dni względem normy (${PolishNorms.SOURCE_SHORT}); próg 70% normy. To informacja o diecie, nie diagnoza — przy niepokojących objawach skonsultuj się z lekarzem.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MicroNorms.DEFAULT.sexNote(sex)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** Jedna miękka podpowiedź mikro pod propozycją posiłku/jadłospisu (liczona w kodzie; model jej nie widzi). Tylko gdy składnik jest „nisko od 3 dni” i nie łamie wykluczeń. */
@Composable
fun MicroHintLine(dao: BioDao, todayKey: String, profile: com.bioos.domain.profile.UserProfile, refreshKey: Any?) {
    val low = rememberLowMicroFlags(dao, todayKey, profile.sex, profile.ageYears, refreshKey)
    val hint = com.bioos.domain.micro.MicroHints.pick(low, com.bioos.domain.kitchen.ProfileExclusions.of(profile))
    if (hint != null) Text(hint.text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
