package com.bioos.modules.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Liczby wyświetlane w wyborze gotowości, rzędami (2 × 5 — w jednym rzędzie 10 pól było za wąskich i cyfry znikały). */
val READINESS_ROWS: List<List<Int>> = listOf((1..5).toList(), (6..10).toList())

/**
 * Wybór gotowości 1–10: duże pola (≥ 48 dp) z WIDOCZNĄ cyfrą i wyraźnym zaznaczeniem. Poprzedni wariant (10 `FilterChip` w jednym wierszu, po ok. 38 dp)
 * ściskał etykiety do zera — pola wyglądały na puste (zrzut z telefonu 2026-11-23).
 */
@Composable
fun ReadinessPicker(selected: Int?, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        READINESS_ROWS.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    val on = selected == n
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f).heightIn(min = 48.dp)
                            .clip(shape)
                            .background(if (on) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                            .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline), shape)
                            .selectable(selected = on, role = Role.RadioButton, onClick = { onPick(n) })
                            .semantics { contentDescription = "Gotowość $n z 10" },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$n", style = MaterialTheme.typography.titleMedium,
                            color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
