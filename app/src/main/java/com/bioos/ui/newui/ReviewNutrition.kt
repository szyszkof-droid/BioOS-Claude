package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bioos.domain.kitchen.DraftEvaluation
import kotlin.math.roundToInt

@Composable
internal fun ReviewNutrition(ev: DraftEvaluation?) {
    val calc = ev?.calculation
    val macros = calc?.totals?.macros
    val fiber = calc?.totals?.micros?.fiberG
    val energy = macros?.let { it.proteinG * 4 + it.fatG * 9 + it.carbsG * 4 } ?: 0.0
    fun share(grams: Double?, factor: Int) = if (grams != null && energy > 0) grams * factor / energy else null
    val protein = share(macros?.proteinG, 4)
    val fat = share(macros?.fatG, 9)
    val carbs = share(macros?.carbsG, 4)
    BioCard {
        Text(if (ev?.partial == true) "! Suma częściowa szkicu" else "Cały posiłek",
            style = MaterialTheme.typography.labelMedium, color = if (ev?.partial == true) BioTokens.Warn else BioTokens.TextSecondary)
        Text(macros?.let { "${fmt(it.kcal)} kcal" } ?: "—", style = MaterialTheme.typography.headlineMedium)
        if (energy > 0) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(8.dp).clip(BioTokens.shapes.small)) {
            listOf(protein to BioTokens.DataBlue, fat to BioTokens.Warn, carbs to BioTokens.Accent).forEach { (fraction, color) ->
                if (fraction != null && fraction > 0) Spacer(Modifier.weight(fraction.toFloat()).fillMaxHeight().background(color))
            }
        }
        Text(calc?.let { "Masa ${if (it.weightApproximate) "ok. " else ""}${fmt(it.weightG)} g" } ?: "Masa —",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ReviewMacro("Białko", macros?.proteinG, protein, BioTokens.DataBlue)
            ReviewMacro("Tłuszcz", macros?.fatG, fat, BioTokens.Warn)
            ReviewMacro("Węgle", macros?.carbsG, carbs, BioTokens.Accent)
            ReviewMacro("Błonnik", fiber?.takeIf { it.complete }?.value, null, BioTokens.Text)
        }
        if (ev?.aiEstimateNames?.isNotEmpty() == true || fiber?.ai == true) Text("! Wartości zawierają szacunki AI.", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
        else if (calc?.allProductsConfirmed == false) Text("! Wartości zawierają dane niepotwierdzone.", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
    }
}

@Composable
private fun RowScope.ReviewMacro(label: String, grams: Double?, energyShare: Double?, tint: Color) {
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
        Text(grams?.let { "${fmt(it)} g" } ?: "—", style = MaterialTheme.typography.titleSmall, color = tint)
        energyShare?.let { Text("${(100 * it).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary) }
    }
}
