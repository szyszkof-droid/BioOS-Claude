package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.domain.voice.SessionPhase
import com.bioos.domain.voice.SessionState

/** „mm:ss” z milisekund. */
fun formatSessionTime(ms: Long): String { val s = (ms.coerceAtLeast(0L) / 1000).toInt(); return "%02d:%02d".format(s / 60, s % 60) }

/** Tekst okna słuchania: wartość (bez suwaka w głównej karcie — zmiana w oknie po stuknięciu). */
fun windowLabel(sec: Int?): String = if (sec == null) "ciągły" else "$sec s"

/**
 * Karta sesji kuchennej (plansza „Kuchnia: słucham”): czytelny stan (Słucham / Przetwarzam N / Wstrzymany), czas sesji, okno słuchania (sama wartość), cytat ostatniej wypowiedzi.
 * Komponent tylko pokazuje stan sesji; start, wznowienie i zmiana okna to wywołania zwrotne (logika zostaje w sesji).
 */
@Composable
fun SessionStatusCard(st: SessionState, windowSec: Int?, sessionElapsedMs: Long, onStart: () -> Unit, onResume: () -> Unit, onWindow: () -> Unit, modifier: Modifier = Modifier, reviewPending: Boolean = false, counters: KitchenCounters? = null) {
    val active = st.phase != SessionPhase.OFF
    val pendingN = st.queued + if (st.processing) 1 else 0
    BioCard(modifier.testTag("session_status")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!active) {
                Text(if (st.busy) com.bioos.domain.voice.ProcessingText.of(pendingN, st.stage, plural(pendingN)) else "Tryb kuchenny wyłączony", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text)
                Text(if (st.busy) "Trwa przetwarzanie nagranych wypowiedzi." else "Po uruchomieniu mikrofonu składniki z mowy trafiają do szkicu.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                if (!st.busy) BioButton("Start", onStart, Modifier.fillMaxWidth(), height = BioTokens.ActionHeight, icon = Icons.Outlined.Mic)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val listening = st.phase == SessionPhase.LISTENING
                    Box(Modifier.size(40.dp).background(if (listening) BioTokens.AccentContainer else BioTokens.SurfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (listening) Icons.Outlined.Mic else Icons.Outlined.MicOff, null, tint = if (listening) BioTokens.Accent else BioTokens.Warn)
                    }
                    Column(Modifier.weight(1f)) {
                        val (title, sub) = phaseTexts(st)
                        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (st.phase == SessionPhase.PAUSED) BioTokens.Warn else BioTokens.Accent, modifier = Modifier.testTag("session_phase"))
                        Text(sub, fontSize = 12.sp, color = BioTokens.TextSecondary)
                    }
                    Text("sesja ${formatSessionTime(sessionElapsedMs)}", color = BioTokens.Accent, style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("session_time"))
                }
                if (st.phase == SessionPhase.PAUSED) BioButton("WZNÓW", onResume, Modifier.fillMaxWidth().padding(top = 8.dp), height = BioTokens.ActionHeight)
                Row(Modifier.fillMaxWidth().background(BioTokens.Background, BioTokens.shapes.small).heightIn(min = BioTokens.MinTouch)
                    .clickable(role = Role.Button, onClickLabel = "Zmień okno słuchania", onClick = onWindow).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Timer, null, tint = BioTokens.TextSecondary, modifier = Modifier.size(18.dp))
                    Text("Okno słuchania", Modifier.weight(1f), fontSize = 12.sp, color = BioTokens.TextSecondary)
                    Text(windowLabel(windowSec), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.testTag("session_window"))
                    Text("zmień", fontSize = 12.sp, color = BioTokens.Accent, fontWeight = FontWeight.Bold)
                }
                if (reviewPending && pendingN == 0) Text("Wypowiedź czeka na sprawdzenie", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Warn, modifier = Modifier.testTag("session_review_waiting"))
                if (pendingN > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(com.bioos.domain.voice.ProcessingText.of(pendingN, st.stage, plural(pendingN)), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.testTag("session_processing"))
                }
            }
            st.heard.lastOrNull()?.let { h ->
                Text(
                    "Usłyszano: „${h.text}” → ${h.note}",
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    color = BioTokens.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("session_last_heard")
                )
            }
            if (st.notice == null && st.skipped.isNotEmpty()) {
                Text(
                    "Pominięte: ${st.skipped.last()}",
                    fontSize = 12.sp,
                    color = BioTokens.Warn,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("session_last_skipped")
                )
            }
            counters?.let { CounterBar(it, listeningSession = active || st.busy) }
        }
    }
}

private fun plural(n: Int) = if (n == 1) "wypowiedź" else "wypowiedzi"

internal fun phaseTexts(st: SessionState): Pair<String, String> = when (st.phase) {
    SessionPhase.LISTENING -> when {
        st.speaking -> "Słyszę wypowiedź…" to "Mów dalej. Koniec po chwili ciszy."
        !st.ready -> "Uruchamianie mikrofonu…" to "Trwa przygotowanie nasłuchu."
        else -> ("Słucham" + (st.remainingMs?.let { " · ${(it + 999) / 1000} s" } ?: "")) to "Mów. Okno zamknie się po ciszy."
    }
    SessionPhase.PAUSED -> "Wstrzymany" to "Mikrofon wyłączony. Dotknij „WZNÓW”."
    SessionPhase.OFF -> "Tryb kuchenny" to ""
}

/** Dolny pasek akcji sesji (kciuk): Odrzuć (pyta o potwierdzenie), Stop (kończy nagrywanie, nic nie odrzuca), Wyślij (główna akcja). */
@Composable
fun SessionActionsBar(onStop: () -> Unit, onDiscard: () -> Unit, recording: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("session_actions")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            BioButton("Odrzuć", onDiscard, Modifier.weight(1f), kind = BioButtonKind.DANGER, height = BioTokens.ActionHeight)
            BioButton("Zakończ nasłuch", onStop, Modifier.weight(1.3f), enabled = recording, kind = BioButtonKind.OUTLINED, height = BioTokens.ActionHeight)
        }
        Box(Modifier.size(8.dp))
    }
}

/** Stały pasek „Usłyszano N · w szkicu M · do potwierdzenia K”. */
@Composable
fun CounterBar(counters: KitchenCounters, modifier: Modifier = Modifier, listeningSession: Boolean = false) {
    if (!counters.visible && !listeningSession) return
    Row(modifier.fillMaxWidth().testTag("counter_bar"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (listeningSession || counters.heard > 0) CounterCell("Usłyszano", counters.heard, BioTokens.Text, Modifier.weight(1f))
        CounterCell("W szkicu", counters.inDraft, BioTokens.Accent, Modifier.weight(1f))
        CounterCell("Do potwierdzenia", counters.toConfirm, if (counters.toConfirm > 0) BioTokens.Warn else BioTokens.TextSecondary, Modifier.weight(1f))
    }
}

@Composable
private fun CounterCell(label: String, value: Int, tint: Color, modifier: Modifier) {
    Column(modifier.background(BioTokens.SurfaceRaised, BioTokens.shapes.small).heightIn(min = 70.dp).semantics(mergeDescendants = true) {}
        .padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(value.toString(), style = MaterialTheme.typography.titleLarge, color = tint)
    }
}
