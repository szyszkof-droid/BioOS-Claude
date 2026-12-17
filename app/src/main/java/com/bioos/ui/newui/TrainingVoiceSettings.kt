package com.bioos.ui.newui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bioos.sensors.PolishSpeechState
import com.bioos.sensors.VoiceCueHelper

@Composable
internal fun TrainingVoiceSettings(saved: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit,
    onSave: () -> Unit, message: String?) {
    val context = LocalContext.current
    val helper = remember(context) { VoiceCueHelper(context) }
    DisposableEffect(helper) { onDispose { helper.shutdown() } }
    val state by helper.polishSpeechState.collectAsState()
    val available = state == PolishSpeechState.AVAILABLE
    var expanded by rememberSaveable { mutableStateOf(false) }
    BioCard {
        BioSectionLabel("Trening")
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(enabled, role = Role.Switch, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Komunikaty głosowe", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Switch(enabled, null)
        }
        Text("Lektor odczytuje wskazówki treningowe. Wibracje sygnalizują alert również przy wyłączonym głosie.",
            style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        if (saved != enabled) Text("Zmiana czeka na zapis.", color = BioTokens.Warn)
        BioButton("Zapisz ustawienia lektora", onSave, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = saved != enabled)
        message?.let { Text(it, color = BioTokens.Accent) }
    }
    BioCard {
        BioSectionLabel("Polski głos telefonu")
        Text(when (state) {
            PolishSpeechState.STARTING -> "Trwa uruchamianie silnika mowy…"
            PolishSpeechState.AVAILABLE -> "Polski głos dostępny"
            PolishSpeechState.MISSING_LANGUAGE -> "! Brak polskiego pakietu mowy"
            PolishSpeechState.FAILED -> "! Nie udało się uruchomić silnika mowy"
        }, color = if (state == PolishSpeechState.MISSING_LANGUAGE || state == PolishSpeechState.FAILED) BioTokens.Warn else BioTokens.Text)
        if (available) {
            val voices = remember(helper, state) { helper.getAvailablePolishVoices().map { it.name } }
            var active by remember(helper) { mutableStateOf(helper.activeVoiceName) }
            val activeIndex = active?.let { a -> voices.indexOf(a).takeIf { it >= 0 }?.plus(1) }
            Text("Wybrany głos: ${active?.let { friendlyPolishVoiceLabel(it, activeIndex) } ?: "—"}", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            if (voices.isNotEmpty()) {
                BioButton(if (expanded) "Ukryj listę głosów" else "Wybierz głos", { expanded = !expanded },
                    Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST)
                if (expanded) voices.forEachIndexed { idx, name ->
                    val isSelected = name == active
                    val label = friendlyPolishVoiceLabel(name, idx + 1) + if (isSelected) " · wybrany" else ""
                    BioButton(label, {
                        helper.selectPolishVoice(name)
                        active = helper.activeVoiceName
                        expanded = false
                        helper.testSpeakNow("Test polskiego głosu w aplikacji BioOS.")
                    }, Modifier.fillMaxWidth(), kind = if (isSelected) BioButtonKind.PRIMARY else BioButtonKind.OUTLINED)
                }
            }
        }
        BioButton("Testuj polski głos", { helper.testSpeakNow("Test polskiego głosu w aplikacji BioOS.") },
            Modifier.fillMaxWidth().padding(top = 8.dp), kind = BioButtonKind.OUTLINED, enabled = available)
    }
}

internal fun friendlyPolishVoiceLabel(raw: String, index: Int? = null): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return "—"
    val lower = clean.lowercase()
    val mode = when {
        lower.endsWith("-local") || lower.contains("local") -> "offline"
        lower.endsWith("-network") || lower.contains("network") -> "sieciowy"
        else -> null
    }
    val codeMatch = Regex("""(?:pl[-_]pl[-_]x[-_])([a-z0-9]+)""", RegexOption.IGNORE_CASE).find(clean)
    val shortCode = codeMatch?.groupValues?.getOrNull(1)?.uppercase()
    val numPrefix = index?.let { "Głos polski #$it" } ?: "Głos polski"
    return when {
        shortCode != null && mode != null -> "$numPrefix ($mode · $shortCode)"
        shortCode != null -> "$numPrefix ($shortCode)"
        mode != null -> "$numPrefix ($mode)"
        else -> "$numPrefix ($clean)"
    }
}
