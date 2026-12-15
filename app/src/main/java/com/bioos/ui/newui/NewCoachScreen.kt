package com.bioos.ui.newui

import android.util.JsonReader
import android.util.JsonToken
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.bioos.core.ai.AiErrorClassifier
import com.bioos.core.ai.CoachHistoryEntry
import com.bioos.core.ai.CoachInlineSpan
import com.bioos.core.ai.CoachReplyGuard
import com.bioos.core.ai.CoachTextBlock
import com.bioos.core.log.BioLog
import com.bioos.domain.format.PolishDates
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

/** Pamięć bieżącej otwartej konsultacji podczas przełączania zakładek aplikacji (tylko gdy przekazywana z MainActivity). */
internal class CoachActiveViewState {
    var activeQuestion: String = ""
    var activeReply: String = ""
}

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
    disclosure: @Composable () -> Unit,
    history: List<CoachHistoryEntry> = emptyList(),
    onSaveHistory: (question: String, reply: String) -> Unit = { _, _ -> },
    onDeleteHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    activeView: CoachActiveViewState? = null
) {
    val restoredReply = activeView?.activeReply.orEmpty()
    val restoredQuestion = activeView?.activeQuestion.orEmpty()
    var page by remember { mutableStateOf(if (restoredReply.isNotBlank()) CoachPage.REPLY else CoachPage.QUESTION) }
    var question by rememberSaveable { mutableStateOf(if (restoredReply.isNotBlank()) restoredQuestion else "") }
    // The reviewed health data and the reply stay in memory for this consultation.
    var json by remember { mutableStateOf<String?>(null) }
    var reply by remember { mutableStateOf(restoredReply) }
    var error by remember { mutableStateOf<String?>(null) }
    var copiedNotice by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    val payload = remember(json) { json?.let(::previewObject) }
    val guard = remember(reply) { CoachReplyGuard.analyze(reply) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current

    fun editQuestion() {
        page = CoachPage.QUESTION
        error = null
        copiedNotice = false
        activeView?.activeReply = ""
    }
    BackHandler(enabled = page != CoachPage.QUESTION && !busy) { editQuestion() }

    var confirmDeleteEntry by remember { mutableStateOf<CoachHistoryEntry?>(null) }
    confirmDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmDeleteEntry = null },
            containerColor = BioTokens.Surface,
            title = { Text("Usunąć konsultację?") },
            text = { Text("Zapisana odpowiedź na pytanie „${entry.question.take(80)}” zostanie trwale usunięta.") },
            confirmButton = {
                BioButton("Usuń", {
                    confirmDeleteEntry = null
                    onDeleteHistory(entry.id)
                }, kind = BioButtonKind.DANGER)
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteEntry = null }) { Text("Anuluj") }
            }
        )
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            containerColor = BioTokens.Surface,
            title = { Text("Wyczyścić historię konsultacji?") },
            text = { Text("Wszystkie zapisane odpowiedzi Trenera AI (${history.size}) zostaną usunięte z urządzenia.") },
            confirmButton = {
                BioButton("Wyczyść", {
                    confirmClearHistory = false
                    onClearHistory()
                }, kind = BioButtonKind.DANGER)
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Anuluj") }
            }
        )
    }

    fun refreshPayload() {
        if (busy) return
        focus.clearFocus()
        error = null
        busy = true
        scope.launch {
            try {
                val prepared = prepare()
                check(previewObject(prepared)?.has("error_type") == false)
                json = prepared
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                BioLog.e("Trener AI: błąd odświeżenia podglądu danych", e)
                error = "Nie udało się przygotować podglądu. Można spróbować ponownie."
            } finally { busy = false }
        }
    }

    fun next() {
        if (busy) return
        focus.clearFocus()
        error = null
        copiedNotice = false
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
                    catch (e: Exception) {
                        BioLog.e("Trener AI: błąd przygotowania podglądu danych", e)
                        error = "Nie udało się przygotować podglądu. Można spróbować ponownie."
                    } finally { busy = false }
                }
            }
            CoachPage.PREVIEW -> {
                val approved = json ?: return
                if (recipients.isEmpty() || payload == null || question.isBlank()) return
                val prompt = question
                busy = true
                scope.launch {
                    try {
                        val received = send(prompt, approved)
                        check(received.isNotBlank()) { "Dostawca zwrócił pustą odpowiedź." }
                        reply = received
                        activeView?.activeQuestion = prompt
                        activeView?.activeReply = received
                        onSaveHistory(prompt, received)
                        BioLog.i("Trener AI: otrzymano odpowiedź (${received.length} znaków)")
                        page = CoachPage.REPLY
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        BioLog.e("Trener AI: błąd wysyłki zapytania", e)
                        error = AiErrorClassifier.classify(e).message
                    } finally { busy = false }
                }
            }
            CoachPage.REPLY -> {
                question = ""
                json = null
                reply = ""
                raw = false
                activeView?.activeQuestion = ""
                activeView?.activeReply = ""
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
                    if (history.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            BioSectionLabel("Historia konsultacji (${history.size})")
                            TextButton(onClick = { confirmClearHistory = true }, enabled = !busy) {
                                Text("Wyczyść historię")
                            }
                        }
                        history.forEach { entry ->
                            key(entry.id) {
                                BioCard(
                                    Modifier.clickable(enabled = !busy) {
                                        question = entry.question
                                        reply = entry.reply
                                        activeView?.activeQuestion = entry.question
                                        activeView?.activeReply = entry.reply
                                        copiedNotice = false
                                        error = null
                                        page = CoachPage.REPLY
                                    }
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (entry.timestampMs > 0L) {
                                                Text(
                                                    PolishDates.format(entry.timestampMs),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = BioTokens.TextSecondary
                                                )
                                            }
                                            Text(
                                                entry.question,
                                                style = MaterialTheme.typography.titleSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val previewLine = remember(entry.reply) {
                                                CoachReplyGuard.analyze(entry.reply).plainText
                                            }
                                            Text(
                                                previewLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = BioTokens.TextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(
                                            onClick = { confirmDeleteEntry = entry },
                                            enabled = !busy
                                        ) {
                                            Icon(
                                                Icons.Outlined.Delete,
                                                contentDescription = "Usuń konsultację",
                                                tint = BioTokens.TextSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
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
                            if (raw) {
                                OutlinedTextField(json.orEmpty(), { json = it; error = null },
                                    Modifier.fillMaxWidth().testTag("coach_json"), label = { Text("Dane do wysłania (JSON)") },
                                    minLines = 4, maxLines = 12, enabled = !busy, isError = payload == null,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                                BioButton(
                                    "Przywróć dane z aplikacji",
                                    ::refreshPayload,
                                    Modifier.fillMaxWidth().padding(top = 6.dp).testTag("coach_reset_json"),
                                    kind = BioButtonKind.GHOST,
                                    enabled = !busy,
                                    icon = Icons.Outlined.Refresh
                                )
                            }
                            if (payload == null) Text("! Do wysyłki potrzebny jest poprawny obiekt JSON.", color = BioTokens.Warn)
                        }
                        BioButton("Wróć do pytania", ::editQuestion, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST, enabled = !busy)
                    } else {
                        if (guard.warnings.isNotEmpty()) {
                            BioCard(tone = BioTone.WARN) {
                                BioSectionLabel("Uwaga do odpowiedzi AI", tone = BioTone.WARN)
                                guard.warnings.forEach { warn ->
                                    Text("! $warn", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
                                }
                            }
                        }
                        BioCard(tone = BioTone.OK) {
                            SelectionContainer {
                                CoachFormattedReply(guard.blocks, fallback = reply)
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BioButton(
                                    text = if (copiedNotice) "Skopiowano" else "Kopiuj odpowiedź",
                                    onClick = {
                                        clipboard.setText(AnnotatedString(guard.plainText.ifBlank { reply }))
                                        copiedNotice = true
                                    },
                                    modifier = Modifier.weight(1f).testTag("coach_copy"),
                                    kind = BioButtonKind.OUTLINED,
                                    icon = Icons.Outlined.ContentCopy
                                )
                            }
                        }
                        BioButton("Wróć do pytań i historii", ::editQuestion, Modifier.fillMaxWidth(), kind = BioButtonKind.GHOST, enabled = !busy)
                    }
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
private fun CoachFormattedReply(blocks: List<CoachTextBlock>, fallback: String) {
    if (blocks.isEmpty()) {
        Text(fallback)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is CoachTextBlock.Heading -> Text(
                    block.text,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = BioTokens.Accent
                )
                is CoachTextBlock.Bullet -> Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text("•", style = MaterialTheme.typography.bodyMedium, color = BioTokens.Accent)
                    Text(styledSpans(block.spans), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
                is CoachTextBlock.Numbered -> Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(block.number, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = BioTokens.Accent)
                    Text(styledSpans(block.spans), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
                is CoachTextBlock.Paragraph -> Text(
                    styledSpans(block.spans),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

private fun styledSpans(spans: List<CoachInlineSpan>): AnnotatedString = buildAnnotatedString {
    spans.forEach { s ->
        when {
            s.bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(s.text) }
            s.italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.text) }
            else -> append(s.text)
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
