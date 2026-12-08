package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.domain.history.Rank
import com.bioos.domain.history.SeriesCard
import com.bioos.domain.history.SeriesRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeriesBadgeCollection(rows: List<SeriesRow>, onClose: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(rows.first().kind) }
    val index = rows.indexOfFirst { it.kind == selected }.coerceAtLeast(0)
    val row = rows[index]
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BioTokens.Surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Kolekcja odznak", style = MaterialTheme.typography.titleLarge, color = BioTokens.Text)
            BioSegmentedTabs(rows.map { it.kind.label }, index, { selected = rows[it].kind })
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.fillMaxWidth().background(BioTokens.SurfaceRaised, BioTokens.shapes.small).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Aktualna ranga: ${row.rank?.label ?: "brak"}", style = MaterialTheme.typography.titleMedium, color = BioTokens.Text)
                    Text(row.headline, style = MaterialTheme.typography.bodyMedium, color = BioTokens.TextSecondary)
                    val next = row.nextRank
                    val remaining = row.daysToNext
                    val progress = if (next != null && remaining != null)
                        "Do następnej rangi (${next.label}): ${SeriesCard.days(remaining)} serii"
                    else "Najwyższa ranga"
                    Text(progress, style = MaterialTheme.typography.bodyMedium, color = BioTokens.Accent)
                }
                Rank.entries.forEach { rank ->
                    val reached = row.rank != null && rank <= row.rank
                    val status = when {
                        rank == row.rank -> "Aktualna"
                        reached -> "Osiągnięta"
                        rank == row.nextRank -> "Następna"
                        else -> "Do zdobycia"
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Verified, null, tint = if (reached) BioTokens.Accent else BioTokens.TextSecondary)
                        Column(Modifier.weight(1f)) {
                            Text(rank.label, style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                            Text("${rank.days} dni serii", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                        }
                        Text(status, style = MaterialTheme.typography.labelMedium, color = if (reached) BioTokens.Accent else BioTokens.TextSecondary)
                    }
                }
            }
            BioButton("Wróć do serii", onClose, Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("series_collection_close"))
        }
    }
}
