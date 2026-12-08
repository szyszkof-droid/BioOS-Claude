package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.domain.cardio.HrMaxFormula
import com.bioos.domain.cardio.referenceZones
import com.bioos.domain.profile.UserProfile

@Composable
internal fun HrMaxFormulaScreen(profile: UserProfile, resting: Int, active: HrMaxFormula?,
                                onSave: (HrMaxFormula) -> Unit, onCancel: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(active ?: HrMaxFormula.TANAKA) }
    val maximum = selected.estimate(profile.ageYears)
    BioCard {
        BioSectionLabel("Oszacowanie z wieku")
        Text("Wiek w profilu · ${profile.ageYears} lat")
        Text("Wpis własny · ${profile.hrMaxBpm?.let { "$it bpm" } ?: "—"}", color = BioTokens.TextSecondary)
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HrMaxFormula.entries.forEach { formula ->
            val checked = selected == formula
            BioCard(Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton) { selected = formula },
                tone = if (checked) BioTone.OK else BioTone.NEUTRAL) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(checked, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(formula.label, style = MaterialTheme.typography.titleMedium)
                        Text(formula.equation, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    }
                    Text("${formula.estimate(profile.ageYears)} bpm", color = if (checked) BioTokens.Accent else BioTokens.Text)
                }
            }
        }
    }
    BioCard {
        BioSectionLabel("Wybrany wzór")
        Text("${selected.label} · $maximum bpm", style = MaterialTheme.typography.titleLarge)
        val validRest = resting.takeIf { it in 1 until maximum }
        Text("Tętno spoczynkowe w ustawieniach · ${validRest?.let { "$it bpm" } ?: "—"}")
        Text("Rezerwa tętna · ${validRest?.let { "${maximum - it} bpm" } ?: "—"}")
        profile.hrMaxBpm?.let { manual ->
            val delta = maximum - manual
            Text("Różnica względem wpisu własnego · ${if (delta > 0) "+" else ""}$delta bpm", color = BioTokens.TextSecondary)
        }
    }
    ZoneRanges(maximum, resting, true)
    Text("! To oszacowanie HRmax. Rzeczywista wartość może się różnić.", color = BioTokens.Warn)
    BioButton("Ustaw HRmax $maximum bpm", { onSave(selected) }, Modifier.fillMaxWidth())
    BioButton("Anuluj bez zmian", onCancel, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
}

@Composable
internal fun ZoneRanges(maximum: Int, resting: Int?, useReserve: Boolean, changeMethod: ((Boolean) -> Unit)? = null) {
    val ranges = referenceZones(maximum, resting, useReserve)
    val unit = if (useReserve) "HRR" else "HRmax"
    BioCard {
        BioSectionLabel("Pięć stref tętna")
        Text(
            "Orientacyjna tabela 5 stref (Z5 wyznacza próg alarmu w treningu siłowym). Twój cel cardio Strefy 2 używa Karvonena 50–62% HRR.",
            style = MaterialTheme.typography.bodySmall,
            color = BioTokens.TextSecondary
        )
        if (changeMethod != null) {
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                listOf(true to "Rezerwa (HRR)", false to "% HRmax").forEach { (reserve, label) ->
                    Row(Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(reserve == useReserve, role = Role.RadioButton) { changeMethod(reserve) },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(reserve == useReserve, onClick = null)
                        Spacer(Modifier.width(4.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        listOf("Regeneracja", "Baza tlenowa", "Tempo", "Próg", "Maksymalna").forEachIndexed { index, name ->
            val range = ranges.getOrNull(index)?.takeUnless { it.isEmpty() }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Z${index + 1} · $name")
                    Text("${50 + 10 * index}–${60 + 10 * index}% $unit", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                }
                Text(range?.let { "${it.first}–${it.last} bpm" } ?: "—", color = if (index == 1) BioTokens.DataBlue else BioTokens.Text)
            }
        }
    }
}
