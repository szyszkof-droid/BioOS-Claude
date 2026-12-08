package com.bioos.ui.newui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val chartDate = DateTimeFormatter.ofPattern("dd.MM")

@Composable
internal fun WeeklySetsChart(
    group: String, weekStarts: List<LocalDate>, totals: List<Float>, selectedWeek: Int?, onWeekSelected: (Int) -> Unit
) {
    BioSectionLabel("Serie przeliczeniowe · 4 tygodnie", Modifier.padding(top = 8.dp))
    val accent = BioTokens.Accent
    val grid = BioTokens.Outline
    Canvas(Modifier.fillMaxWidth().height(96.dp).pointerInput(weekStarts, onWeekSelected) {
        detectTapGestures { position ->
            val index = (position.x / size.width * weekStarts.size).toInt().coerceIn(weekStarts.indices)
            onWeekSelected(index)
        }
    }.semantics {
        contentDescription = "Wykres serii · $group"
    }) {
        val inset = 6.dp.toPx()
        val baseline = size.height - inset
        val height = baseline - inset
        val max = totals.max().coerceAtLeast(1f)
        for (line in 0..2) {
            val y = baseline - line * height / 2
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        val points = totals.mapIndexed { index, value ->
            Offset((index + 0.5f) * size.width / totals.size, baseline - height * value / max)
        }
        points.zipWithNext().forEach { (from, to) -> drawLine(accent, from, to, strokeWidth = 2.dp.toPx()) }
        points.forEach { drawCircle(accent, radius = 3.5.dp.toPx(), center = it) }
        selectedWeek?.let { drawCircle(accent, radius = 5.dp.toPx(), center = points[it], style = Stroke(2.dp.toPx())) }
    }
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        weekStarts.forEachIndexed { index, start ->
            val end = start.plusDays(6)
            val chosen = selectedWeek == index
            Column(Modifier.weight(1f).heightIn(min = BioTokens.MinTouch)
                .selectable(selected = chosen, role = Role.RadioButton) { onWeekSelected(index) }
                .semantics { contentDescription = "$group · ${start.format(chartDate)}–${end.format(chartDate)} · serie: ${setKg(totals[index])}" },
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(setKg(totals[index]), color = BioTokens.Accent)
                Text(end.format(chartDate), fontSize = BioTokens.Helper, color = if (chosen) accent else BioTokens.TextSecondary,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
    Text("Daty zakończenia tygodni · wybierz tydzień", fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
}
