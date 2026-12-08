package com.bioos.ui.newui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PieChartOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import com.bioos.domain.dishes.MealType

// ---------------------------------------------------------------------------------------------------------------------------------------------------------
// Transza 2, etap 2a: komponenty wspólne (tylko prezentacja; logika i zapisy zostają po stronie wywołującego). Plansze: Dziś, Dieta, Produkty, Edycja wpisu.
// ---------------------------------------------------------------------------------------------------------------------------------------------------------

/**
 * Suwak gotowości 1–10 ze skokiem 1 (plansze „Dziś” i „Check-in”). [value] = null → „nie wybrano” (suwak stoi na środku, wybór dopiero po dotknięciu); każda zmiana wywołuje [onChange] z liczbą 1–10.
 * Nie zapisuje niczego sam — zapis to istniejąca logika wywołującego (tabela `morning_readiness`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadinessSlider(value: Int?, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    var local by remember(value) { mutableStateOf(value) }
    val shown = local
    Column(modifier.fillMaxWidth().testTag("readiness_slider_box")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text("Gotowość do treningu", fontSize = BioTokens.Small, color = BioTokens.Text)
            Text(if (shown == null) "nie wybrano" else "$shown z 10", fontSize = BioTokens.Small, color = if (shown == null) BioTokens.TextSecondary else BioTokens.Accent, modifier = Modifier.testTag("readiness_value"))
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp).height(BioTokens.MinTouch)
            .background(BioTokens.SurfaceRaised, BioTokens.shapes.small).testTag("readiness_slider"), contentAlignment = Alignment.Center) {
            val cellWidth = maxWidth / 10
            Row(Modifier.fillMaxWidth().semantics { invisibleToUser() }, verticalAlignment = Alignment.CenterVertically) {
                (1..10).forEach { level ->
                    val active = level == shown
                    Box(Modifier.weight(1f).height(36.dp).background(if (active) BioTokens.Accent else Color.Transparent, BioTokens.shapes.small),
                        contentAlignment = Alignment.Center) {
                        Text("$level", color = if (active) BioTokens.OnAccent else BioTokens.Text,
                            fontSize = BioTokens.Small, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Slider(
                value = (shown ?: 5).toFloat(), onValueChange = { v ->
                    val next = v.roundToInt().coerceIn(1, 10)
                    if (next != local) { local = next; onChange(next) }
                },
                onValueChangeFinished = { if (local == null) { local = 5; onChange(5) } },
                valueRange = 1f..10f, steps = 8,
                thumb = { Spacer(Modifier.width(cellWidth).height(1.dp)) },
                track = { Spacer(Modifier.fillMaxWidth().height(1.dp)) },
                modifier = Modifier.matchParentSize().testTag("readiness_slider_input").semantics {
                    contentDescription = "Gotowość od 1 do 10"
                    stateDescription = shown?.let { "$it z 10" } ?: "nie wybrano"
                    if (shown == null) setProgress { requested ->
                        val next = requested.roundToInt().coerceIn(1, 10)
                        local = next
                        onChange(next)
                        true
                    }
                }
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("wyczerpany", fontSize = BioTokens.Caption, color = BioTokens.TextSecondary); Text("pełen sił", fontSize = BioTokens.Caption, color = BioTokens.TextSecondary)
        }
    }
}

/** Dane makro do paska: [value] spożyte, [target] cel (g). */
data class MacroBar(val label: String, val value: Int?, val target: Int, val color: Color)

/** Ułamek wypełnienia pierścienia/paska (0–1); cel ≤ 0 albo brak wartości = 0 (nigdy dzielenia przez zero). */
fun ringFraction(value: Int?, target: Int): Float = if (value == null || target <= 0) 0f else (value.toFloat() / target).coerceIn(0f, 1f)

/**
 * Karta „kcal + makro” (Dziś, Dieta): pierścień „1 240 z 2 100 kcal” i trzy paski (białko, tłuszcz, węglowodany). Liczby przychodzą z kodu (cel z `DailyTargets`, spożycie z dziennika);
 * [eatenKcal] = null → „—” (brak danych, nie 0). Komponent niczego nie liczy.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalorieRingCard(
    eatenKcal: Int?, targetKcal: Int, macros: List<MacroBar>, modifier: Modifier = Modifier,
    goalLabel: String? = null, estimateNote: String? = null
) {
    BioCard(modifier.testTag("calorie_ring_card")) {
        goalLabel?.let {
            FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.PieChartOutline, null, tint = BioTokens.TextSecondary, modifier = Modifier.size(18.dp))
                    BioSectionLabel("Bilans dobowy")
                }
                Text("Cel na dziś: $it", fontSize = BioTokens.Small, color = BioTokens.Accent, modifier = Modifier.testTag("today_goal"))
            }
        }
        val ringSize = 112.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.3f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ringSize).semantics { contentDescription = "Spożyto ${eatenKcal ?: "brak danych"} z $targetKcal kilokalorii" }, contentAlignment = Alignment.Center) {
                val frac = ringFraction(eatenKcal, targetKcal)
                Canvas(Modifier.matchParentSize()) {
                    val sw = 9.dp.toPx(); val inset = sw / 2
                    drawArc(BioTokens.Outline, 0f, 360f, false, Offset(inset, inset), Size(size.width - sw, size.height - sw), style = Stroke(sw))
                    if (frac > 0f) drawArc(BioTokens.Accent, -90f, 360f * frac, false, Offset(inset, inset), Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(eatenKcal?.let { groupDigits(it) } ?: "—", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.testTag("ring_eaten"))
                    Text("z ${groupDigits(targetKcal)} kcal", fontSize = BioTokens.Caption, color = BioTokens.TextSecondary, modifier = Modifier.testTag("ring_target"))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                macros.forEach { m ->
                    Column(Modifier.testTag("macro_${m.label}")) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(m.label, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary)
                            Text("${m.value ?: "—"} / ${m.target} g", fontSize = BioTokens.Helper, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(7.dp).background(BioTokens.Outline, RoundedCornerShape(4.dp))) {
                            Box(Modifier.fillMaxWidthFraction(ringFraction(m.value, m.target)).height(7.dp).background(m.color, RoundedCornerShape(4.dp)))
                        }
                    }
                }
            }
        }
        estimateNote?.let {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                EstimateMark()
                Text(it, color = BioTokens.TextSecondary, fontSize = BioTokens.Helper)
            }
        }
    }
}

private fun Modifier.fillMaxWidthFraction(f: Float): Modifier = this.fillMaxWidth(f.coerceIn(0f, 1f))

/** Liczba ze spacją jako separatorem tysięcy („1 240”). */
fun groupDigits(n: Int): String { val s = Math.abs(n).toString(); val out = StringBuilder(); s.reversed().forEachIndexed { i, c -> if (i > 0 && i % 3 == 0) out.append(' '); out.append(c) }; return (if (n < 0) "-" else "") + out.reverse().toString() }

/**
 * Nagłówek dnia ‹ Dziś › (Dieta): przyciski dnia poprzedniego i następnego ≥ 44 dp. [canNext] = false dla dnia bieżącego (nie ma przyszłości). Niczego nie zmienia w danych — tylko nawigacja po dniach.
 */
@Composable
fun DayNavigator(label: String, canPrev: Boolean, canNext: Boolean, onPrev: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier, dateLabel: String? = null) {
    Row(
        modifier.background(BioTokens.Surface, RoundedCornerShape(16.dp)).border(1.dp, BioTokens.Outline, RoundedCornerShape(16.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.TextButton(onPrev, Modifier.size(48.dp).testTag("day_prev").semantics { contentDescription = "Poprzedni dzień" }, enabled = canPrev, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("‹", fontSize = 20.sp, color = if (canPrev) BioTokens.Text else BioTokens.Outline) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 56.dp).testTag("day_label"))
            dateLabel?.let { Text(it, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary) }
        }
        androidx.compose.material3.TextButton(onNext, Modifier.size(48.dp).testTag("day_next").semantics { contentDescription = "Następny dzień" }, enabled = canNext, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("›", fontSize = 20.sp, color = if (canNext) BioTokens.Text else BioTokens.Outline) }
    }
}


/**
 * Przycisk akcji kciuka (FAB) w dolnej prawej strefie: [primary] = rozszerzony 64 dp (np. „Dodaj głosem”), inaczej okrągły/pigułka 52 dp z etykietą (np. „Skan kodu”). Cele ≥ 48 dp.
 * Układ całej kolumny FAB-ów robi wywołujący (`Column(Modifier.align(BottomEnd))`).
 */
@Composable
fun BioFab(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false, contentDescription: String? = null) {
    val sem = if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier
    if (primary) {
        Button(
            onClick, modifier.then(sem).heightIn(min = BioTokens.PrimaryActionHeight), shape = RoundedCornerShape(32.dp),
            colors = ButtonDefaults.buttonColors(containerColor = BioTokens.Accent, contentColor = BioTokens.OnAccent)
        ) {
            if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp)); Box(Modifier.width(10.dp)) }
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        OutlinedButton(
            onClick, modifier.then(sem).heightIn(min = 52.dp), shape = RoundedCornerShape(26.dp), border = BorderStroke(1.dp, BioTokens.Outline),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color(0xFF1F2630), contentColor = BioTokens.Text)
        ) {
            if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp)); Box(Modifier.width(8.dp)) }
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Znacznik na karcie produktu/dania: tekst + ton (np. „! typowy z 28 produktów OFF” żółty, „USDA” zielony, „dane niespójne w OFF” czerwony). */
data class ProductTag(val text: String, val tone: BioTone)

/**
 * Karta produktu/dania (Produkty, Przepisy): nazwa i wartość po prawej, znaczniki źródła/ostrzeżeń w drugim wierszu, opcjonalnie opis. Ton karty ([tone]) koloruje obrys
 * (czerwony = dane niespójne). Komponent niczego nie liczy — liczby dostaje gotowe.
 */
@Composable
fun ProductCard(
    title: String, value: String, tags: List<ProductTag>, modifier: Modifier = Modifier, subtitle: String? = null, note: String? = null,
    tone: BioTone = BioTone.NEUTRAL, onClick: (() -> Unit)? = null, actions: @Composable () -> Unit = {}
) {
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    BioCard(modifier.then(click).testTag("product_card"), tone = tone) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                subtitle?.let { Text(it, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 2.dp)) }
            }
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.padding(start = 10.dp))
        }
        if (tags.isNotEmpty() || note != null) BioChipRow(Modifier.padding(top = 6.dp)) {
            tags.forEach { t -> Text(t.text, fontSize = BioTokens.Helper, color = t.tone.fg(), modifier = Modifier.border(1.dp, t.tone.line(), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) }
            note?.let { Text(it, fontSize = BioTokens.Helper, color = BioTokens.TextSecondary) }
        }
        actions()
    }
}

/** Wybór typu posiłku (Edycja wpisu, przegląd): chipy ze śniadanie/obiad/kolacja/przekąska; wybrany w akcencie. Tylko widok — zmianę obsługuje wywołujący. */
@Composable
fun MealTypeChips(selected: MealType, onSelect: (MealType) -> Unit, modifier: Modifier = Modifier) {
    BioChipRow(modifier.testTag("meal_chips")) {
        MealType.entries.forEach { t -> BioChip(t.label.replaceFirstChar { it.uppercase() }, { onSelect(t) }, tone = if (t == selected) BioTone.OK else BioTone.NEUTRAL) }
    }
}
