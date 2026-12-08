package com.bioos.ui.kitchen

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.FilterChip
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext

@Composable
fun KitchenInputActions(enabled: Boolean, askAi: Boolean, onToggleAi: () -> Unit, onTranscript: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        DictationButton(enabled, onTranscript, Modifier.weight(1f))
        FilterChip(selected = askAi, onClick = onToggleAi, enabled = enabled, label = { Text("Zapytaj AI") })
    }
}

@Composable
private fun DictationButton(enabled: Boolean, onTranscript: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) onTranscript(text)
            else Toast.makeText(context, "Nie rozpoznano mowy. Spróbuj ponownie.", Toast.LENGTH_SHORT).show()
        }
    }
    Button(enabled = enabled, modifier = modifier, onClick = {
        try {
            launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Podyktuj składniki i ilości")
            })
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Wpisz składniki poniżej. Systemowe dyktowanie jest niedostępne.", Toast.LENGTH_LONG).show()
        }
    }) { Text("Dyktuj składniki") }
}
