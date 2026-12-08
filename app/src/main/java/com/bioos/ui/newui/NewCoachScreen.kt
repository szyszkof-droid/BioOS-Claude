package com.bioos.ui.newui

import android.util.JsonReader
import android.util.JsonToken
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiErrorClassifier
import com.bioos.domain.profile.Goal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private val coachTopics = listOf(
    "Regeneracja HRV" to "Jak zmienia się regeneracja na podstawie porannych pomiarów HRV?",
    "Objętość treningu" to "Jak ocenić objętość ostatnich treningów?",
    "Sen i gotowość" to "Jak sen wiąże się z poranną gotowością?"
)

private enum class CoachPage { QUESTION, PREVIEW, REPLY }

private fun previewObject(text: String): JSONObject? = runCatching {
    JsonReader(text.reader()).use { reader ->
        require(reader.peek() == JsonToken.BEGIN_OBJECT)
        reader.skipValue()
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
    JSONObject(text)
}.getOrNull()

@Composable
internal fun NewCoachScreen(
    recipients: List<String>, prepare: suspend () -> String, send: suspend (String, String) -> String,
    disclosure: @Composable () -> Unit
) {
    var page by remember { mutableStateOf(CoachPage.QUESTION) }
    var question by rememberSaveable { mutableStateOf("") }
    // The reviewed health data and the reply stay in memory for this consultation.
    var json by remember { mutableStateOf<String?>(null) }
    var reply by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    val payload = remember(json) { json?.let(::previewObject) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    fun editQuestion() {
        page = CoachPage.QUESTION
        error = null
    }
    BackHandler(enabled = page != CoachPage.QUESTION && !busy) { editQuestion() }

    fun next() {
        if (busy) return
        focus.clearFocus()
        error = null
        when (page) {
            CoachPage.QUESTION -> {
                if (question.isBlank()) return
                if (json != null) { page = CoachPage.PREVIEW; return }
                busy = true
                scope.launch {
                    try {
                        val prepared = prepare()
                        check(previewObject(prepared)?.has("error_type") == false)
                        json = prepared
                        page = CoachPage.PREVIEW
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = "Nie udało się przygotować podglądu. Można spróbować ponownie." }
                    finally { busy = false }
                }
            }
            CoachPage.PREVIEW -> {
                val approved = json ?: return
                if (recipients.isEmpty() || payload == null || question.isBlank()) return
                val prompt = question
                busy = true
                scope.launch {
                    try {
                        reply = send(prompt, approved)
                        check(reply.isNotBlank()) { "Dostawca zwrócił pustą odpowiedź." }
                        page = CoachPage.REPLY
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = AiErrorClassifier.classify(e).message }
                    finally { busy = false }
                }
            }
            CoachPage.REPLY -> {
                question = ""
                json = null
                reply = ""
                raw = false
                editQuestion()
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        key(page) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when (page) {
                    CoachPage.QUESTION -> "Trener AI"
                    CoachPage.PREVIEW -> "Podgląd przed wysyłką"
                    CoachPage.REPLY -> "Odpowiedź trenera"
                }, style = MaterialTheme.typography.headlineSmall)
                if (page == CoachPage.QUESTION) {
                    Text("Podgląd powstaje na urządzeniu. Wysyłka następuje po zatwierdzeniu pytania i danych.",
                        color = BioTokens.TextSecondary)
                    BioCard {
                        BioSectionLabel("Pytanie do trenera")
                        OutlinedTextField(question, { question = it; error = null },
                            Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("coach_question"),
                            enabled = !busy, minLines = 2, maxLines = 5, label = { Text("Pytanie lub cel konsultacji") })
                        BioChipRow { coachTopics.forEach { (topic, prompt) ->
                            BioChip(topic, { question = prompt; error = null }, tone = BioTone.NEUTRAL, enabled = !busy)
                        } }
                    }
                    BioButton(if (privacy) "Ukryj zakres danych" else "Jakie dane idą do AI?", { privacy = !privacy },
                        Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
                    if (privacy) disclosure()
                } else {
                    BioCard {
                        BioSectionLabel("Pytanie do trenera")
                        Text(question, Modifier.padding(top = 6.dp))
                    }
                    if (page == CoachPage.PREVIEW) {
                        BioCard {
                            BioSectionLabel("Odbiorca i zakres danych")
                            if (recipients.isEmpty()) Text("! Do wysyłki potrzebny jest klucz i model tekstowy w Ustawieniach.",
                                color = BioTokens.Warn)
                            else recipients.forEach { Text(it, style = MaterialTheme.typography.titleSmall) }
                            Text("Rozmiar JSON: ${json.orEmpty().toByteArray(Charsets.UTF_8).size} B",
                                color = BioTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            payload?.let { PayloadSummary(it) }
                            BioButton(if (raw) "Zwiń JSON" else "Pokaż i edytuj pełny JSON", { raw = !raw },
                                Modifier.fillMaxWidth().padding(top = 8.dp), kind = BioButtonKind.OUTLINED, enabled = !busy)
                            if (raw) OutlinedTextField(json.orEmpty(), { json = it; error = null },
                                Modifier.fillMaxWidth().testTag("coach_json"), label = { Text("Dane do wysłania (JSON)") },
                                minLines = 4, maxLines = 12, enabled = !busy, isError = payload == null,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                            if (payload == null) Text("! Do wysyłki potrzebny jest poprawny obiekt JSON.", color = BioTokens.Warn)
                        }
                        BioButton("Wróć do pytania", ::editQuestion, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST, enabled = !busy)
                    } else BioCard(tone = BioTone.OK) { SelectionContainer { Text(reply) } }
                }
            }
        }
        BioBottomActionBar(solid = true) {
            error?.let { Text("! $it", color = BioTokens.Warn, style = MaterialTheme.typography.bodySmall) }
            val action = when (page) {
                CoachPage.QUESTION -> if (busy) "Przygotowywanie…" else if (json == null) "Przygotuj podgląd danych" else "Przejrzyj dane"
                CoachPage.PREVIEW -> if (busy) "Oczekiwanie na odpowiedź…" else "Zatwierdź i wyślij do AI"
                CoachPage.REPLY -> "Nowe pytanie"
            }
            BioButton(action, ::next, Modifier.fillMaxWidth().testTag("coach_action"),
                enabled = !busy && question.isNotBlank() && (page != CoachPage.PREVIEW || (recipients.isNotEmpty() && payload != null)))
        }
    }
}

@Composable
private fun PayloadSummary(data: JSONObject) {
    val profile = data.optJSONObject("profile")
    if (profile != null) {
        val weight = profile.optDouble("currentWeightKg").takeIf { it.isFinite() }?.let { "${fmt(it)} kg" } ?: "—"
        val goal = Goal.entries.firstOrNull { it.name == profile.optString("goal") }?.label ?: "—"
        Text("Profil i cel: $weight · $goal", Modifier.padding(top = 8.dp))
    }
    data.optJSONObject("nutritionToday")?.let { day ->
        val hasNutrients = listOf("eatenKcal", "eatenProteinG", "eatenCarbsG", "eatenFatG").any { day.optDouble(it) > 0 }
        if (hasNutrients) {
            val kcal = day.optDouble("eatenKcal").takeIf { it.isFinite() }?.let { "${fmt(it)} kcal" } ?: "—"
            val protein = day.optDouble("eatenProteinG").takeIf { it.isFinite() }?.let { "${fmt(it)} g" } ?: "—"
            Text("Dieta dziś: $kcal · białko: $protein")
        } else Text("Dieta dziś: —", color = BioTokens.TextSecondary)
    }
    for ((field, label) in listOf("recentSessions" to "Sesje treningowe i pomiarowe", "morningReadiness" to "Wpisy poranne",
        "bodyMeasurements" to "Pomiary obwodów", "recentWeights" to "Wpisy wagi")) {
        data.optJSONArray(field)?.let { Text("$label: ${if (it.length() == 0) "brak wpisów" else it.length().toString()}") }
    }
}
