package com.bioos.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import com.bioos.domain.micro.HighlightedMicros
import com.bioos.domain.micro.MicroChip
import com.bioos.domain.micro.MicroSummary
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
    if (r.percent != null && r.norm != null) append(" • ${"%.0f".format(Locale.forLanguageTag("pl-PL"), r.percent)}% normy (${formatMicro(r.micro, r.norm.amount)}, ${r.norm.kind.name})")
    else if (r.norm != null) append(" (${r.norm.kind.name} ${formatMicro(r.micro, r.norm.amount)} — ${r.norm.kind.label}; nie limit i nie cel, tylko informacja)")
    else append(" • brak normy w źródle")
    if (r.incomplete) append(" • niekompletne")
    if (r.micro == Micro.VITAMIN_E) append(" • wartość przybliżona (w bazach głównie alfa-tokoferol, a norma jest w mg α-TE)")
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

internal fun lowText(f: LowFlag) =
    "Nisko od ${f.days} dni: średnio ${"%.0f".format(Locale.forLanguageTag("pl-PL"), f.averagePercent)}% normy" + (if (f.uncertain) " (dane niekompletne — może być więcej)" else "") + if (f.ai) " !" else ""

/** Mikroelementy dziś: domyślnie zwinięte — jeden wiersz podsumowania i chipy z % normy dla WYRÓŻNIONYCH składników; po rozwinięciu pełna lista (wyróżnione pogrubione, „ważne dla Ciebie”). Tylko informacja. */
@Composable
fun MicroTodayList(rows: List<MicroRow>, hasEntries: Boolean, sex: Sex?, highlighted: Set<Micro> = emptySet()) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val summary = MicroSummary.build(rows, highlighted)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text("Mikroelementy dziś", style = MaterialTheme.typography.titleSmall)
                Text(if (hasEntries) summary.text else "brak wpisów", style = MaterialTheme.typography.bodySmall, color = if (summary.aiCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (expanded) "Zwiń" else "Rozwiń")
        }
        if (hasEntries && summary.chips.isNotEmpty()) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                summary.chips.forEach { c -> AssistChip(onClick = { expanded = true }, label = { Text(chipText(c, rows.firstOrNull { it.micro == c.micro }), fontWeight = FontWeight.Bold) }) }
            }
        }
        if (expanded) {
            rows.forEach { r ->
                val important = r.micro in highlighted
                val color = if (r.low != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                Text(microLine(r), style = MaterialTheme.typography.bodySmall, color = color, fontWeight = if (important) FontWeight.Bold else FontWeight.Normal)
                if (important) Text("ważne dla Ciebie", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                r.low?.let { Text(lowText(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
            }
            Text(
                "Norma: ${PolishNorms.SOURCE}; dorośli, RDA albo AI wg tabel źródła (typ normy przy każdym składniku w README). „niekompletne” = któryś produkt nie ma tej wartości (suma i % to dolna granica), " +
                    "„!” = w sumie są szacunki AI. ${HighlightedMicros.DISCLAIMER}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            MicroNorms.DEFAULT.sexNote(sex)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

private fun chipText(c: MicroChip, row: MicroRow?): String {
    // składnik bez celu procentowego (sód): „Sód 1830 mg (AI 1500 mg)” zamiast procentu
    val value = if (c.percent == null && row?.norm != null) "${formatMicro(c.micro, row.value)} (${row.norm.kind.name} ${formatMicro(c.micro, row.norm.amount)})"
    else c.percent?.let { "%.0f%%".format(Locale.forLanguageTag("pl-PL"), it) } ?: "—"
    return c.micro.label + " " + value + (if (c.incomplete) " (niekompl.)" else "") + if (c.ai) " !" else ""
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

/** Mikro w jednej linii wpisu/posiłku: „brak danych”, gdy wartość nie jest znana (zapisane 0 NIE jest wartością). */
fun entryMicroLine(e: com.bioos.data.db.NutritionLogEntity): String {
    val l = com.bioos.data.micro.LogMicroMapper.toLogged(e)
    fun v(m: Micro, value: String) = if (l.isMissing(m)) "brak danych" else value
    return "K:${v(Micro.POTASSIUM, "${e.potassiumMg}mg")} Mg:${v(Micro.MAGNESIUM, "${e.magnesiumMg}mg")} " +
        "Zn:${v(Micro.ZINC, "%.1fmg".format(Locale.US, e.zincMg))} Se:${v(Micro.SELENIUM, "${e.seleniumMcg}ug")}"
}

/** Mikro pozycji jadłospisu z AI: to, czego AI nie podało, jest „brak danych”. */
fun menuMicroLine(dm: com.bioos.core.ai.GeneratedDayMeal): String {
    fun v(m: Micro, value: String) = if (m in dm.missingMicro) "brak danych" else value
    return "K:${v(Micro.POTASSIUM, "${dm.potassiumMg}mg")} Mg:${v(Micro.MAGNESIUM, "${dm.magnesiumMg}mg")} Zn:${v(Micro.ZINC, "%.1fmg".format(Locale.US, dm.zincMg))}"
}

/** Mikro z wyniku sesji kuchennej (AI): braki oznaczone. */
fun kitchenResultMicroLine(r: com.bioos.core.ai.KitchenExtractionResult): String {
    fun v(m: Micro, value: String) = if (m in r.missingMicro) "brak danych" else value
    return "Mikro: Potas ${v(Micro.POTASSIUM, "${r.potassiumMg}mg")} | Magnez ${v(Micro.MAGNESIUM, "${r.magnesiumMg}mg")} | Cynk ${v(Micro.ZINC, "%.1fmg".format(Locale.US, r.zincMg))} | " +
        "Selen ${v(Micro.SELENIUM, "${r.seleniumMcg}µg")} | Wit.D ${v(Micro.VITAMIN_D, "${r.vitaminDIu}IU")} | Omega-3 ${v(Micro.OMEGA3, "${r.omega3Mg}mg")}"
}
