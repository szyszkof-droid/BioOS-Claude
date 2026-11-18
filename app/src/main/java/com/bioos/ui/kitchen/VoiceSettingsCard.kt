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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.BioOsApp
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
            Text("Tryb diagnostyczny: pokaż czas od końca wypowiedzi do pierwszego dźwięku odpowiedzi", Modifier.weight(1f))
        }
    }
}
