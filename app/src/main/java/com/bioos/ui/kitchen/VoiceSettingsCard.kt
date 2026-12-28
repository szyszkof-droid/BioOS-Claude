package com.bioos.ui.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bioos.ui.newui.BioSectionLabel
import com.bioos.ui.newui.BioTokens
import com.bioos.BioOsApp
import com.bioos.core.ai.VoiceModels
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.SttChoice
import com.bioos.domain.voice.SttSelection
import com.bioos.domain.voice.SttSource
import com.bioos.domain.voice.VadParams

/** Ustawienia → Głos (Kuchnia): źródło rozpoznawania mowy, nazwy modeli (wpisuje użytkownik), cisza kończąca wypowiedź, czytanie odpowiedzi, diagnostyka. Zapis od razu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsCard(app: BioOsApp, grouped: Boolean = false) {
    val s by app.voiceSettings.state.collectAsState()
    val store = app.voiceSettings
    val choice = SttSelection.selected(s.sttSource, store.availability(app.configRepository))
    var revokeFor by remember { mutableStateOf<SttSource?>(null) }
    revokeFor?.let { provider ->
        AlertDialog(
            onDismissRequest = { revokeFor = null },
            title = { Text("Wycofać zgodę i usunąć nagrania?") },
            text = { Text("Sesja zakończy się, a aplikacja usunie z telefonu oczekujące nagrania obu kolejek. Zmiana dostawcy wymaga osobnej zgody przy następnym nagraniu.") },
            confirmButton = { TextButton(onClick = {
                revokeFor = null
                store.modify { it.copy(sttSource = provider, consentGiven = false) }
                app.kitchenSessionHost.discard()
                app.lastClip.clear()
            }) { Text("Wycofaj i usuń") } },
            dismissButton = { TextButton(onClick = { revokeFor = null }) { Text("Anuluj") } }
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (grouped) {
            BioSectionLabel("Głos w Kuchni")
            Text("Zmiany w Kuchni zapisują się od razu. Przy wyborze usługi sieciowej nagrania trafiają do dostawcy po udzieleniu zgody.",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        } else {
            Text("Głos w Kuchni (mikrofon na przycisk)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Mikrofon działa tylko po dotknięciu przycisku „Mów” w czacie Kuchni. Nagranie wypowiedzi idzie do wybranego dostawcy rozpoznawania mowy (z Twoim kluczem API) " +
                    "i może czekać na przetworzenie w pamięci telefonu.",
                style = MaterialTheme.typography.bodySmall
            )
        }
        Text("Po udanym rozpoznaniu nagranie znika z kolejki. Przy otwarciu kolejki aplikacja usuwa nagrania starsze niż 24 godziny.",
            style = MaterialTheme.typography.bodySmall)
        if (s.consentGiven) TextButton(onClick = { revokeFor = s.sttSource }) {
            Text("Wycofaj zgodę i usuń oczekujące nagrania")
        }
        val recognition = when (choice) {
            is SttChoice.Ready -> (if (choice.fellBack) "! Źródło zapasowe · " else "") + choice.source.label
            is SttChoice.Unavailable -> if (s.sttSource == SttSource.LOCAL_ONLY) "Tylko lokalnie · brak modelu" else "! Brak konfiguracji"
        }
        VoiceSection(grouped, "Rozpoznawanie mowy", recognition) {
            Text("Źródło rozpoznawania mowy", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SttSource.entries.forEach { src ->
                    FilterChip(selected = s.sttSource == src, modifier = Modifier.heightIn(min = 48.dp), label = { Text(src.label) }, onClick = {
                        if (s.sttSource != src && !store.selectWithoutRevocation(src)) revokeFor = src
                    })
                }
            }
            if (s.sttSource == SttSource.LOCAL_ONLY && choice is SttChoice.Unavailable) {
                Text(choice.message, style = MaterialTheme.typography.bodySmall)
                Text("Blokada dotyczy nagrywania w Kuchni i gotowaniu. Systemowe dyktowanie w Diecie działa osobno i może używać sieci.",
                    style = MaterialTheme.typography.bodySmall)
                return@VoiceSection
            }
            val liveModelEntered = s.geminiSttModel.isNotBlank() && VoiceModels.looksVoice(s.geminiSttModel)
            OutlinedTextField(
                value = s.geminiSttModel,
                onValueChange = { v -> store.modify { it.copy(geminiSttModel = v.filterNot { c -> c.isWhitespace() }) } },
                singleLine = true,
                isError = liveModelEntered,
                supportingText = if (liveModelEntered) {
                    { Text("Model Live nie obsługuje rozpoznawania mowy — wyczyść to pole (użyje modelu tekstowego z czatu) albo wpisz zwykły model tekstowy z dźwiękiem na wejściu.") }
                } else null,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Model Gemini do rozpoznawania (pusty = model tekstowy z listy Gemini)") }
            )
            if (liveModelEntered) {
                TextButton(
                    onClick = { store.modify { it.copy(geminiSttModel = "") } },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Wyczyść pole (użyj modelu z czatu)") }
            }
            OutlinedTextField(
                value = s.groqSttModel, onValueChange = { v -> store.modify { it.copy(groqSttModel = v.filterNot { c -> c.isWhitespace() }) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Nazwa modelu Whisper w Groq (wpisz dokładnie jak u dostawcy)") }
            )
            Text(
                when (choice) {
                    is SttChoice.Ready -> choice.note?.let { "! $it" } ?: "Gotowe: ${choice.source.label}."
                    is SttChoice.Unavailable -> "! ${choice.message}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (choice is SttChoice.Unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        val words by app.myWords.words.collectAsState()
        VoiceSection(grouped, "Moje słowa", "Zapisane nazwy: ${words.size}") {
            MyWordsEditor(app, words)
        }
        VoiceSection(grouped, "Mikrofon i odpowiedzi", "${s.audioSource.label.substringBefore(" (")} · cisza ${s.silenceMs} ms") {
            Text("Źródło dźwięku z mikrofonu", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CaptureSource.entries.forEach { src ->
                    FilterChip(selected = s.audioSource == src, modifier = Modifier.heightIn(min = 48.dp), label = { Text(src.label) }, onClick = { store.modify { it.copy(audioSource = src) } })
                }
            }
            val vadNotice by store.vadNotice.collectAsState()
            vadNotice?.let { msg ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(msg, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { store.dismissVadNotice() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("OK") }
                }
            }
            Text("Czułość wykrywania mowy: ×${"%.2f".format(java.util.Locale.forLanguageTag("pl-PL"), s.sensitivity)} (1,00 = domyślna). Wyższa wartość ułatwia wykrycie cichej mowy.", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = s.sensitivity.toFloat(), onValueChange = { v -> store.modify { it.copy(sensitivity = (Math.round(v * 20) / 20.0)) } },
                valueRange = VadParams.MIN_SENSITIVITY.toFloat()..VadParams.MAX_SENSITIVITY.toFloat(),
                modifier = Modifier.semantics { contentDescription = "Czułość wykrywania mowy" }
            )
            Text("Cisza kończąca wypowiedź: ${s.silenceMs} ms", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = s.silenceMs.toFloat(), onValueChange = { v -> store.modify { it.copy(silenceMs = (v / 50).toInt() * 50) } },
                valueRange = VadParams.MIN_SILENCE_MS.toFloat()..VadParams.MAX_SILENCE_MS.toFloat(),
                modifier = Modifier.semantics { contentDescription = "Cisza kończąca wypowiedź" }
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = s.normalizeLevel, onCheckedChange = { v -> store.modify { it.copy(normalizeLevel = v) } },
                    modifier = Modifier.semantics { contentDescription = "Wyrównanie głośności nagrania" })
                Text("Wyrównaj głośność nagrania programowo (wzmacnia cichą mowę przed rozpoznawaniem, max +30 dB; nie odszumia). Efekt porównasz w trybie diagnostycznym: wyłącz, nagraj to samo zdanie, włącz.", Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = s.speakReplies, onCheckedChange = { v -> store.modify { it.copy(speakReplies = v) } },
                    modifier = Modifier.semantics { contentDescription = "Odczyt odpowiedzi w Kuchni" })
                Text("Czytaj krótkie odpowiedzi głosem (polski głos telefonu)", Modifier.weight(1f))
            }
        }
        VoiceSection(grouped, "Diagnostyka mikrofonu", if (s.diagnostics) "Włączona" else "Wyłączona") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = s.diagnostics, onCheckedChange = { v -> store.modify { it.copy(diagnostics = v) } },
                    modifier = Modifier.semantics { contentDescription = "Tryb diagnostyczny mikrofonu" })
                Text("Tryb diagnostyczny: poziom dźwięku na żywo (dBFS), próg VAD i szum, odsłuch ostatniego nagrania, czas do pierwszego dźwięku odpowiedzi", Modifier.weight(1f))
            }
            if (s.diagnostics) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var probe by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
                androidx.compose.material3.OutlinedButton(onClick = { probe = com.bioos.data.voice.MicProbe.read(ctx).text() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sprawdź mikrofon (uprawnienie, zajętość)") }
                probe?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                DiagRecorderCard()
                Text(
                    "Jeśli „VAD nie wykrył mowy”: (1) na vivo/OriginOS filtr szumu i „poprawa głosu” w systemie albo wyciszone źródło VOICE_RECOGNITION mogą dawać bardzo cichy sygnał — zmień źródło na MIC i zwiększ czułość; " +
                        "(2) mikrofon może zajmować asystent głosowy (np. „Hej Jovi”) albo inna aplikacja — wyłącz je i sprawdź „aktywne nagrywania”; (3) słuchawki Bluetooth: mikrofon telefonu bywa wtedy nieużywany; " +
                        "(4) po nagraniu użyj „Odtwórz” w czacie, żeby usłyszeć, co faktycznie zarejestrował mikrofon.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun VoiceSection(grouped: Boolean, title: String, summary: String, content: @Composable () -> Unit) {
    if (grouped) com.bioos.ui.newui.SettingsDisclosure(title, summary, content) else content()
}

/** „Moje słowa” (marki, dania): lista edytowalna; używana jako dodatkowa podpowiedź dla rozpoznawania mowy i do dopasowania fonetycznego po rozpoznaniu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MyWordsEditor(app: BioOsApp, words: List<String>) {
    var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var error by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Moje słowa (marki, dania)", style = MaterialTheme.typography.labelLarge)
        Text("Wpisz marki i nazwy, które często mówisz (np. Piątnica, Deco Morreno). Trafiają do podpowiedzi dla rozpoznawania mowy i do sprawdzania transkryptu — nigdy nie podmieniają tekstu po cichu.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = text, onValueChange = { text = it; error = null }, singleLine = true, modifier = Modifier.weight(1f), label = { Text("Marka lub nazwa") }, isError = error != null)
            androidx.compose.material3.Button(onClick = { error = app.myWords.add(text); if (error == null) text = "" }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj") }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            words.forEach { w -> androidx.compose.material3.AssistChip(onClick = { app.myWords.remove(w) }, label = { Text("$w  ✕") }, modifier = Modifier.heightIn(min = 48.dp)) }
        }
        if (words.isNotEmpty()) Text("Dotknij słowa, żeby je usunąć.", style = MaterialTheme.typography.labelSmall)
    }
}
