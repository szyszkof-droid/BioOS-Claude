package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bioos.data.db.NutritionLogEntity
import android.os.SystemClock
import androidx.compose.runtime.saveable.rememberSaveable
import com.bioos.domain.nutrition.DiaryEnergy
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.Estimates
import com.bioos.domain.nutrition.LogEdit
import kotlinx.coroutines.delay
import com.bioos.domain.products.ProductSource
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiaryEntryRow(item: NutritionLogEntity, loadProductSource: suspend (Long) -> String?, onEdit: (() -> Unit)? = null,
                 onEnergyChange: ((NutritionLogEntity) -> Unit)? = null) {
    val portion = remember(item.mealDescription) { LogEdit.parse(item.mealDescription) }
    val source = rememberDiaryProductSource(item, loadProductSource)
    val label = when (source) {
        ProductSource.OFF -> "OFF"
        ProductSource.USDA -> "USDA"
        ProductSource.MATVARE -> "Matvaretabellen"
        ProductSource.CIQUAL -> "CIQUAL"
        null -> when (item.estimateSource) {
            EstimateSource.AI -> "Szacunek AI"
            EstimateSource.OFFLINE -> "Katalog offline"
            EstimateSource.USER -> "Wpis ręczny"
            EstimateSource.DATABASE -> "Baza produktów"
            else -> "Źródło: —"
        }
        else -> ProductSource.label(source)
    }
    val pending = Estimates.needsConfirmation(item.estimateSource, item.estimateConfirmed)
    var showOffInfo by remember(item.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(portion?.name ?: item.mealDescription, style = MaterialTheme.typography.titleSmall, color = BioTokens.Text)
                val badgeMod = Modifier
                    .background(BioTokens.SurfaceRaised, BioTokens.shapes.small)
                    .let { m -> if (source == ProductSource.OFF) m.clickable { showOffInfo = !showOffInfo } else m }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                Text(if (pending) "! $label" else label,
                    badgeMod,
                    style = MaterialTheme.typography.labelSmall,
                    color = when { pending -> BioTokens.Warn; source == ProductSource.OFF -> BioTokens.DataBlue; else -> BioTokens.TextSecondary })
            }
            if (showOffInfo && source == ProductSource.OFF) {
                Text("OFF = Open Food Facts, dane społeczności — warto porównać z opakowaniem.",
                    style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
            }
            val amount = portion?.let {
                if (it.unit == LogEdit.Unit.GRAMS) "${LogEdit.fmt(it.amount)} g · " else "Liczba porcji: ${LogEdit.fmt(it.amount)} · "
            }.orEmpty()
            if (pending) Text("Szacunek do potwierdzenia", style = MaterialTheme.typography.labelSmall, color = BioTokens.Warn)
            Text("$amount${item.calories} kcal · B: ${item.proteinG} g · T: ${item.fatG} g · W: ${item.carbsG} g",
                style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
            DiaryLabelWarning(item, source, onEnergyChange)
        }
        if (onEdit != null) IconButton(onClick = onEdit) {
            Icon(Icons.Outlined.Edit, "Edytuj wpis: ${portion?.name ?: item.mealDescription}", tint = BioTokens.TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun rememberDiaryProductSource(item: NutritionLogEntity, load: suspend (Long) -> String?): String? {
    val productId = remember(item.estimateSource, item.ingredientsJson) {
        DiaryEnergy.productId(item)
    }
    return key(productId, load) {
        produceState<String?>(null) { if (productId != null) value = load(productId) }.value
    }
}

@Composable
internal fun DiaryLabelWarning(item: NutritionLogEntity, source: String?, onEnergyChange: ((NutritionLogEntity) -> Unit)? = null) {
    val original = remember(item) { DiaryEnergy.original(item) }
    var undoUntil by rememberSaveable(item.id) { mutableLongStateOf(0L) }
    if (original != null) {
        Text("Przeliczono z makro · ${item.calories} kcal", style = MaterialTheme.typography.labelMedium, color = BioTokens.Accent)
        Text("Z etykiety: $original kcal", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
        if (onEnergyChange != null) {
            var seconds by remember(undoUntil) { mutableIntStateOf(0) }
            LaunchedEffect(undoUntil) {
                do {
                    val left = (undoUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    seconds = ((left + 999) / 1000).toInt()
                    if (left > 0) delay(minOf(left, 1000L))
                } while (left > 0)
            }
            TextButton(onClick = { onEnergyChange(item) }) {
                Text(if (seconds > 0) "Cofnij ($seconds s)" else "Przywróć $original kcal z etykiety")
            }
        }
        return
    }
    if (!DiaryEnergy.isLabel(source)) return
    val macroKcal = DiaryEnergy.mismatch(item)?.roundToInt() ?: return
    Text("! Niespójne dane etykiety", style = MaterialTheme.typography.labelMedium, color = BioTokens.Warn)
    Text("Zapisano ${item.calories} kcal · z makro porcji ok. $macroKcal kcal",
        style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    if (onEnergyChange != null) TextButton(onClick = {
        undoUntil = SystemClock.elapsedRealtime() + 10_000L
        onEnergyChange(item)
    }) { Text("Przelicz z makro ($macroKcal kcal)") }
}
