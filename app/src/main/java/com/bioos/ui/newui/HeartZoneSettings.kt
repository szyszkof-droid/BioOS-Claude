package com.bioos.ui.newui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.cardio.HrMaxFormula
import com.bioos.domain.cardio.effectiveMaxHr
import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.UserProfile

internal fun heartRateFormula(sex: Sex?) = if (sex == Sex.FEMALE) "wzór Gulati" else "wzór Tanaki"

@Composable
internal fun HeartParameters(profile: UserProfile, low: Int, high: Int, formula: HrMaxFormula?, onTest: () -> Unit, onFormula: () -> Unit, onUseProfile: () -> Unit, onEdit: () -> Unit) {
    val maximum = profile.effectiveMaxHr(formula)
    BioCard {
        BioSectionLabel("Tętno maksymalne")
        Text("$maximum bpm", style = MaterialTheme.typography.headlineMedium)
        if (formula != null) {
            Text("! Oszacowanie z wieku · ${formula.label}", color = BioTokens.Warn)
        } else if (profile.hrMaxBpm == null) {
            Text("! Oszacowanie z wieku · ${heartRateFormula(profile.sex)}", color = BioTokens.Warn)
        } else {
            Text("Wartość wpisana w profilu", color = BioTokens.TextSecondary)
        }
        BioButton("Test wysiłkowy", onTest, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        BioButton("Wybierz wzór HRmax", onFormula, Modifier.fillMaxWidth())
        if (formula != null) BioButton("Użyj HRmax z profilu", onUseProfile, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
        BioButton("Edytuj HRmax w profilu", onEdit, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
    }
    BioCard {
        BioSectionLabel("Zapisany zakres cardio (cel tlenowy)")
        Text("$low–$high bpm", style = MaterialTheme.typography.headlineSmall, color = BioTokens.DataBlue)
    }
}

internal fun calculatedZone2(profile: UserProfile, restingBpm: Int?, formula: HrMaxFormula? = null): Pair<Int, Int>? {
    val maximum = profile.effectiveMaxHr(formula)
    return restingBpm?.takeIf { it in 1 until maximum }?.let { resting ->
        HeartRateZones.zone2Karvonen(profile.ageYears, resting, maximum, profile.sex)
            .takeIf { it.second <= maximum }
    }
}

@Composable
internal fun Zone2Preview(profile: UserProfile, restingText: String, formula: HrMaxFormula? = null, onApply: (Int, Int) -> Unit) {
    val range = calculatedZone2(profile, restingText.toIntOrNull(), formula)
    Text("Zakres treningowy · Karvonen 50–62% HRR", style = MaterialTheme.typography.titleMedium)
    Text(range?.let { "${it.first}–${it.second} bpm" } ?: "—",
        style = MaterialTheme.typography.headlineSmall, color = BioTokens.DataBlue)
    Text(if (range == null) "! Sprawdź tętno spoczynkowe i HRmax. Brak zakresu do zastosowania."
        else "Wyliczone progi celu tlenowego można przenieść do pól poniżej.",
        style = MaterialTheme.typography.bodySmall, color = if (range == null) BioTokens.Warn else BioTokens.TextSecondary)
    BioButton("Użyj wyliczonych progów", { range?.let { onApply(it.first, it.second) } },
        Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = range != null)
}
