package com.bioos.ui.newui

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.ExactMacroSums
import com.bioos.domain.nutrition.LogEditHeader
import com.bioos.domain.products.ProductData
import com.bioos.modules.nutrition.DiaryDeletions
import kotlinx.coroutines.delay

@Composable
internal fun DiaryDeleteDialog(entry: NutritionLogEntity, day: List<NutritionLogEntity>, busy: Boolean,
                              error: String?, onCancel: () -> Unit, onConfirm: () -> Unit,
                              productsById: Map<Long, ProductData> = emptyMap(),
                              todayKey: String = com.bioos.domain.nutrition.DayKeys.of(System.currentTimeMillis())) {
    val remaining = day.filter { it.id != entry.id }
    val kcalBefore = ExactMacroSums.sum(day, productsById).kcal
    val kcalAfter = ExactMacroSums.sum(remaining, productsById).kcal
    val sameMeal = remaining.count { MealType.fromId(it.mealType) == MealType.fromId(entry.mealType) }
    fun delta(amount: Int) = if (amount == 0) "0" else "−$amount"
    AlertDialog(onDismissRequest = { if (!busy) onCancel() }, containerColor = BioTokens.Surface,
        title = { Text("Usunąć wpis z posiłku?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.mealDescription, style = MaterialTheme.typography.titleMedium)
                Text(LogEditHeader.subtitle(entry.mealType, entry.timestampMs, entry.dayKey, todayKey), color = BioTokens.TextSecondary)
                BioSectionLabel("Wpływ na bilans dnia · ${entry.dayKey}")
                Text("${delta(entry.calories)} kcal", color = BioTokens.Danger, style = MaterialTheme.typography.headlineSmall)
                Text("Białko ${delta(entry.proteinG)} g · Tłuszcz ${delta(entry.fatG)} g · Węglowodany ${delta(entry.carbsG)} g")
                Text("Spożycie po usunięciu: $kcalBefore → $kcalAfter kcal")
                Text(if (sameMeal == 0) "Po usunięciu posiłek będzie pusty." else "Pozostałe wpisy w posiłku: $sameMeal.")
                Text("Wpis można przywrócić przez ${DiaryDeletions.UNDO_SECONDS} s.", color = BioTokens.TextSecondary)
                error?.let { Text(it, color = BioTokens.Warn) }
            }
        },
        confirmButton = { BioButton("Usuń wpis", onConfirm, Modifier.testTag("diary_confirm_delete"), kind = BioButtonKind.DANGER, enabled = !busy) },
        dismissButton = { TextButton(onCancel, enabled = !busy) { Text("Anuluj") } })
}

@Composable
internal fun DiaryUndoNotice(removed: DiaryDeletions.Removed, onUndo: () -> Unit) {
    DiaryUndoNotice("Usunięto wpis", "${removed.entry.dayKey} · ${removed.entry.mealDescription}", removed.expiresAt, onUndo)
}

@Composable
internal fun DiaryUndoNotice(title: String, details: String, expiresAt: Long, onUndo: () -> Unit) {
    var seconds by remember(expiresAt) { mutableIntStateOf(0) }
    LaunchedEffect(expiresAt) {
        do {
            val left = (expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            seconds = ((left + 999) / 1000).toInt()
            if (left > 0) delay((left - (seconds - 1) * 1000L).coerceAtLeast(1))
        } while (left > 0)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Text(details, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onUndo, enabled = seconds > 0) { Text("Cofnij ($seconds s)") }
    }
}
