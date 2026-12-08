package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.core.config.ConfigRepository
import com.bioos.core.config.UserProfileConfig
import com.bioos.domain.cardio.effectiveMaxHr
import com.bioos.domain.cardio.referenceZones
import com.bioos.domain.profile.UserProfile

@Composable
internal fun WorkoutZoneSettings(cfg: UserProfileConfig, profile: UserProfile, repo: ConfigRepository) {
    val fifth = referenceZones(profile.effectiveMaxHr(cfg.hrMaxFormula), cfg.restingBpm, cfg.referenceZonesUseReserve).lastOrNull()
    BioCard {
        BioSectionLabel("Sygnalizacja podczas treningu")
        ZoneSwitch("Alert Z5 podczas treningu siłowego", cfg.zone5AlertEnabled) {
            repo.updateConfig(repo.config.value.copy(zone5AlertEnabled = it))
        }
        Text(fifth?.let { "Od ${it.first} bpm · powtarzana wibracja telefonu i ostrzeżenie w aktywnej serii." }
            ?: "! Do wyznaczenia Z5 potrzebne są prawidłowe parametry tętna.",
            color = if (fifth == null) BioTokens.Warn else BioTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
        ZoneSwitch("Wyjście z Z2 podczas cardio", cfg.cardioZone2PulseEnabled) {
            repo.updateConfig(repo.config.value.copy(cardioZone2PulseEnabled = it))
        }
        Text("Jeden impuls po opuszczeniu zakresu treningowego ${cfg.zone2MinBpm}–${cfg.zone2MaxBpm} bpm w sesji GPS.",
            color = BioTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Text("Zwłoka alertów stref", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            listOf(5, 10, 15).forEach { seconds ->
                val selected = cfg.zoneAlertDelaySeconds == seconds
                Row(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton) {
                    repo.updateConfig(repo.config.value.copy(zoneAlertDelaySeconds = seconds))
                }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, onClick = null)
                    Spacer(Modifier.width(4.dp))
                    Text("$seconds s")
                }
            }
        }
        Text("Zwłoka wymaga kolejnych odczytów z pasa. Ręczny próg alarmowy działa osobno.",
            color = BioTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ZoneSwitch(label: String, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(enabled, null)
    }
}
