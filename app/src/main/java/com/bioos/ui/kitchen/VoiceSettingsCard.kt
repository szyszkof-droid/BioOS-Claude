package com.bioos.ui.kitchen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.SttChoice
import com.bioos.domain.voice.SttSelection
import com.bioos.domain.voice.SttSource
import com.bioos.domain.voice.VadParams

/** Ustawienia → Głos (Kuchnia): źródło rozpoznawania mowy, nazwy modeli (wpisuje użytkownik), cisza kończąca wypowiedź, czytanie odpowiedzi, diagnostyka. Zapis od razu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsCard(app: BioOsApp) {
    val s by app.voiceSettings.state.collectAsState()
    val store = app.voiceSettings
    val choice = SttSelection.choose(s.sttSource, store.availability(app.configRepository))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Głos w Kuchni (mikrofon na przycisk)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Mikrofon działa tylko po dotknięciu przycisku „Mów” w czacie Kuchni. Nagranie wypowiedzi idzie do wybranego dostawcy rozpoznawania mowy (z Twoim kluczem API) " +
                "i nie jest zapisywane w telefonie. Ustawienia z tej sekcji zapisują się od razu.",
            style = MaterialTheme.typography.bodySmall
        )
        Text("Źródło rozpoznawania mowy", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SttSource.entries.forEach { src ->
                FilterChip(selected = s.sttSource == src, modifier = Modifier.heightIn(min = 48.dp), label = { Text(src.label) }, onClick = { store.modify { it.copy(sttSource = src) } })
            }
        }
        OutlinedTextField(
            value = s.geminiSttModel, onValueChange = { v -> store.modify { it.copy(geminiSttModel = v.filterNot { c -> c.isWhitespace() }) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Model Gemini do rozpoznawania (pusty = model tekstowy z listy Gemini)") }
        )
        OutlinedTextField(
            value = s.groqSttModel, onValueChange = { v -> store.modify { it.copy(groqSttModel = v.filterNot { c -> c.isWhitespace() }) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Nazwa modelu Whisper w Groq (wpisz dokładnie jak u dostawcy)") }
        )
        Text(
            when (choice) {
                is SttChoice.Ready -> choice.note ?: "Gotowe: ${choice.source.label}."
                is SttChoice.Unavailable -> choice.message
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (choice is SttChoice.Unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        MyWordsEditor(app)
        Text("Źródło dźwięku z mikrofonu", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CaptureSource.entries.forEach { src ->
                FilterChip(selected = s.audioSource == src, modifier = Modifier.heightIn(min = 48.dp), label = { Text(src.label) }, onClick = { store.modify { it.copy(audioSource = src) } })
            }
        }
        Text("Czułość wykrywania mowy: ×${"%.2f".format(java.util.Locale.US, s.sensitivity)} (1,00 = domyślna; wyższa = łatwiej wykrywa cichą mowę)", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = s.sensitivity.toFloat(), onValueChange = { v -> store.modify { it.copy(sensitivity = (Math.round(v * 20) / 20.0)) } },
            valueRange = VadParams.MIN_SENSITIVITY.toFloat()..VadParams.MAX_SENSITIVITY.toFloat()
        )
        Text("Cisza kończąca wypowiedź: ${s.silenceMs} ms", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = s.silenceMs.toFloat(), onValueChange = { v -> store.modify { it.copy(silenceMs = (v / 50).toInt() * 50) } },
            valueRange = VadParams.MIN_SILENCE_MS.toFloat()..VadParams.MAX_SILENCE_MS.toFloat()
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = s.speakReplies, onCheckedChange = { v -> store.modify { it.copy(speakReplies = v) } })
            Text("Czytaj krótkie odpowiedzi głosem (polski głos telefonu)", Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = s.diagnostics, onCheckedChange = { v -> store.modify { it.copy(diagnostics = v) } })
            Text("Tryb diagnostyczny: poziom dźwięku na żywo (dBFS), próg VAD i szum, odsłuch ostatniego nagrania, czas do pierwszego dźwięku odpowiedzi", Modifier.weight(1f))
        }
        if (s.diagnostics) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var probe by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
            androidx.compose.material3.OutlinedButton(onClick = { probe = com.bioos.data.voice.MicProbe.read(ctx).text() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sprawdź mikrofon (uprawnienie, zajętość)") }
            probe?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                "Jeśli „VAD nie wykrył mowy”: (1) na vivo/OriginOS filtr szumu i „poprawa głosu” w systemie albo wyciszone źródło VOICE_RECOGNITION mogą dawać bardzo cichy sygnał — zmień źródło na MIC i zwiększ czułość; " +
                    "(2) mikrofon może zajmować asystent głosowy (np. „Hej Jovi”) albo inna aplikacja — wyłącz je i sprawdź „aktywne nagrywania”; (3) słuchawki Bluetooth: mikrofon telefonu bywa wtedy nieużywany; " +
                    "(4) po nagraniu użyj „Odtwórz” w czacie, żeby usłyszeć, co faktycznie zarejestrował mikrofon.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** „Moje słowa” (marki, dania): lista edytowalna; używana jako dodatkowa podpowiedź dla rozpoznawania mowy i do dopasowania fonetycznego po rozpoznaniu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyWordsEditor(app: BioOsApp) {
    val words by app.myWords.words.collectAsState()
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
