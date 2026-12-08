package com.bioos.ui.newui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.domain.history.SeriesRow
import com.bioos.domain.history.SeriesRowState
import com.bioos.domain.history.SeriesKind
import com.bioos.domain.history.Rank
import com.bioos.domain.history.StreakParams
import com.bioos.domain.history.UsedShield
import com.bioos.domain.history.SeriesCard
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.AdaptiveParams

/**
 * Karta „Serie” na Dziś (2h): po jednym wierszu na serię („Waga rano”, „Kompletne wpisy”), odznaka rangi dopiero od Brązu, „do następnej”, stan tarczy.
 * „Szczegóły” rozwija w miejscu ostatnią wpadkę z powodem (bez nowych tras). Wszystko gotowe z kodu (`SeriesCard`) — ekran niczego nie liczy.
 */
/** Bieżący dzień nie jest oceniany (decyzja 2h) — karta mówi to wprost. */
const val SERIES_TODAY_NOTE = "Dziś w toku — liczą się dni do wczoraj"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewSeriesCard(rows: List<SeriesRow>) {
    var open by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var showBadges by rememberSaveable { mutableStateOf(false) }
    var shieldSeries by rememberSaveable { mutableStateOf<SeriesKind?>(null) }
    BioCard(modifier = Modifier.testTag("series_card")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BioSectionLabel("Serie nawyków", Modifier.weight(1f))
            Icon(Icons.Outlined.Verified, null, tint = BioTokens.Warn, modifier = Modifier.size(20.dp))
        }
        rows.forEach { r ->
            Column(Modifier.fillMaxWidth().padding(top = 8.dp).background(BioTokens.SurfaceRaised, BioTokens.shapes.small)
                .padding(10.dp).testTag("series_row_${r.kind.name}")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(36.dp).background(BioTokens.Surface, BioTokens.shapes.small), contentAlignment = Alignment.Center) {
                        Icon(if (r.kind == SeriesKind.WEIGHT_LOG) Icons.Outlined.MonitorWeight else Icons.Outlined.CheckCircle,
                            null, tint = BioTokens.Accent, modifier = Modifier.size(20.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(r.kind.label, style = MaterialTheme.typography.labelLarge, color = BioTokens.Text)
                        Text(r.headline, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.testTag("series_headline_${r.kind.name}"))
                    }
                    if (r.state == SeriesRowState.ACTIVE && r.rank != null && r.badge != null) {
                        Surface(color = BioTokens.Surface, shape = BioTokens.shapes.small, border = BorderStroke(1.dp, BioTokens.Outline)) {
                            Text(r.badge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp).testTag("series_badge_${r.kind.name}"),
                                style = MaterialTheme.typography.labelSmall, color = BioTokens.Text)
                        }
                    }
                }
                if (r.state == SeriesRowState.ACTIVE) {
                    FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (r.rank == null && r.badge != null) Text(r.badge, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.testTag("series_badge_${r.kind.name}"))
                        r.nextText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.testTag("series_next_${r.kind.name}")) }
                        r.shieldText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.testTag("series_shield_${r.kind.name}")) }
                    }
                    if (open) r.detail?.let { Text(it, fontSize = BioTokens.Helper, color = BioTokens.Warn, modifier = Modifier.padding(top = 2.dp).testTag("series_detail_${r.kind.name}")) }
                    if (r.usedShield != null) {
                        BioButton("Szczegóły tarczy", { shieldSeries = r.kind },
                            Modifier.fillMaxWidth().padding(top = 4.dp).testTag("series_used_shield_${r.kind.name}"), kind = BioButtonKind.OUTLINED)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).background(BioTokens.Background, BioTokens.shapes.small).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Insights, null, tint = BioTokens.Accent, modifier = Modifier.size(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(SERIES_TODAY_NOTE, style = MaterialTheme.typography.bodySmall, color = BioTokens.Text, modifier = Modifier.testTag("series_today_note"))
                rows.mapNotNull { it.message }.distinct().forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary) }
            }
        }
        if (rows.any { it.detail != null }) {
            BioButton(if (open) "Ukryj szczegóły" else "Szczegóły", { open = !open }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("series_details"), kind = BioButtonKind.OUTLINED)
        }
        if (rows.isNotEmpty()) {
            BioButton("Kolekcja odznak", { showBadges = true }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("series_collection"), kind = BioButtonKind.OUTLINED)
        }
        BioButton("Zasady serii i tarczy", { showRules = true }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("series_rules"), kind = BioButtonKind.OUTLINED)
    }
    if (showRules) SeriesRulesSheet { showRules = false }
    if (showBadges && rows.isNotEmpty()) SeriesBadgeCollection(rows) { showBadges = false }
    val selected = rows.firstOrNull { it.kind == shieldSeries }
    selected?.usedShield?.let { UsedShieldSheet(selected.kind, it) { shieldSeries = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UsedShieldSheet(kind: SeriesKind, shield: UsedShield, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BioTokens.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Zużyta tarcza · ${kind.label}", style = MaterialTheme.typography.titleLarge, color = BioTokens.Text)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SeriesRule("Dzień użycia tarczy", PolishDates.format(shield.use.date))
                SeriesRule("Powód", shield.use.reason)
                SeriesRule("Seria po użyciu tarczy", SeriesCard.days(shield.use.streakAfter))
                shield.subsequentFailure?.let { failure ->
                    SeriesRule("Kolejna wpadka · ${PolishDates.format(failure.date)}",
                        "${failure.reason}. Seria ${failure.streakBefore} → ${failure.streakAfter}. Od tego dnia termin powrotu liczy się od nowa.")
                }
                SeriesRule("Powrót tarczy", "${PolishDates.format(shield.returnsOn)} · za ${SeriesCard.days(shield.daysRemaining)}")
                Text("Termin obowiązuje, jeśli do tego dnia nie wystąpi kolejna wpadka w tej serii.",
                    style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            }
            BioButton("Wróć do serii", onClose, Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("series_shield_close"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeriesRulesSheet(onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BioTokens.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Zasady serii i tarczy", style = MaterialTheme.typography.titleLarge, color = BioTokens.Text)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("series_rules_content"),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Każda seria jest liczona osobno, do wczoraj włącznie. Zaliczenie dnia wydłuża ją o jeden dzień. Dzień bez zapisanej wagi i wpisów w dzienniku pomija się przy ocenie.",
                    style = MaterialTheme.typography.bodyMedium, color = BioTokens.TextSecondary)
                SeriesRule(SeriesKind.WEIGHT_LOG.label,
                    "Przez pierwsze ${StreakParams.GATHER_DAYS} dni od aktywacji trwa zbieranie danych. Później dzień jest zaliczony, jeśli waga była zapisana przez co najmniej ${StreakParams.WEIGHT_MIN_DAYS_PER_WEEK} z ostatnich 7 dni, łącznie z ocenianym dniem.")
                SeriesRule(SeriesKind.ENTRIES_COMPLETE.label,
                    "Dzień jest zaliczony, gdy suma wpisów w dzienniku wynosi co najmniej ${groupDigits(AdaptiveParams().minLoggedDayKcal)} kcal. To próg kompletności zapisu.")
                SeriesRule("Jak działa tarcza",
                    "Pierwszą wpadkę pokrywa tarcza. Długość serii i ranga zostają zachowane. Kolejna wpadka przed upływem ${StreakParams.SHIELD_WINDOW_DAYS} dni od poprzedniej skraca serię o połowę, z zaokrągleniem w dół. Z rozpoczętej serii zostaje co najmniej jeden dzień.")
                SeriesRule("Kiedy tarcza wraca",
                    "Tarcza jest ponownie gotowa, gdy od ostatniej wpadki tej serii minie ${StreakParams.SHIELD_WINDOW_DAYS} dni. Każda następna wpadka rozpoczyna odliczanie od nowa.")
                SeriesRule("Progi rang", Rank.entries.joinToString(" · ") { "${it.label} od ${it.days} dni" })
            }
            BioButton("Wróć do serii", onClose, Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("series_rules_close"))
        }
    }
}

@Composable
private fun SeriesRule(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = BioTokens.TextSecondary)
    }
}
