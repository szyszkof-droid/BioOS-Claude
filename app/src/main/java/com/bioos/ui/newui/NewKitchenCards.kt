package com.bioos.ui.newui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.data.kitchen.Question
import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.products.ProductData
import com.bioos.domain.voice.Unsure

private fun gramsOf(t: String): Double? = t.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }

/**
 * Krótka etykieta opcji: „Mleko 2% · 50 kcal/100 g”; produkt „typowy z OFF” dostaje JEDEN znacznik „· typowa OFF !” (bez powtórzonego dopisku z nazwy),
 * produkt niepotwierdzony z OFF — „!”. Pełne dane (marka, źródło) są pod „Więcej” po wyborze.
 */
internal fun kcalLabel(p: ProductData): String {
    val base = p.displayName.replace(" — ${com.bioos.domain.ingredients.TypicalSet.MARK}", "").replace(com.bioos.domain.ingredients.TypicalSet.MARK, "").trim().trimEnd('—', '-', ' ')
    val mark = when { p.source == com.bioos.domain.products.ProductSource.OFF_TYPICAL -> " · typowa OFF !"; !p.confirmed && p.source == com.bioos.domain.products.ProductSource.OFF -> " !"; else -> "" }
    return "$base · ${Math.round(p.nutrients.kcal)} kcal/100 g$mark"
}

/**
 * Karta pozycji szkicu wymagającej decyzji (plansza „Do potwierdzenia”): nazwa i ilość, powód (status), opcje jako chipy (★ = „Moje domyślne”, nic nie jest zaznaczone), „Wpisz inny…”,
 * gramy, Pomiń/Przywróć/Usuń. Komponent tylko pokazuje stan kolejki; każda akcja to wywołanie istniejącej logiki.
 */
@Composable
fun PendingLineCard(
    item: PendingItem, defaultRef: String?, refOf: (ProductData) -> String,
    onResolve: (ProductData) -> Unit, onAmount: (Double) -> Unit, onSkip: () -> Unit, onRestore: () -> Unit, onRemove: () -> Unit, onPickOther: () -> Unit,
    modifier: Modifier = Modifier,
    /** Produkt pozycji (gdy już wybrany) — do przeliczania jednostek w polu ilości (gęstość, waga sztuki). */
    product: ProductData? = null, onCheckOff: (() -> Unit)? = null, onScan: (() -> Unit)? = null
) {
    val tone = if (item.status == PendingStatus.SKIPPED) BioTone.NEUTRAL else BioTone.WARN
    val displayTitle = product?.displayName ?: item.name
    BioCard(modifier.testTag("pending_${item.id}"), tone = tone) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(displayTitle + if (item.grams > 0) ", ${Math.round(item.grams)} g" else "", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
            Text(ConfirmModel.statusLabel(item), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (item.status == PendingStatus.NEEDS_AMOUNT || item.status == PendingStatus.UNKNOWN) BioTokens.Danger else BioTokens.Warn)
        }
        ConfirmModel.reason(item)?.let { Text(it, fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 2.dp)) }
        if (item.status == PendingStatus.NEEDS_CHOICE) {
            // lista opcji: max ok. 40% wysokości ekranu (przewijana wewnątrz) — przy otwartej klawiaturze nie wypycha pola ilości i szkicu
            val maxOptionsHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.4f).dp
            Box(Modifier.padding(top = 8.dp).heightIn(max = maxOptionsHeight).verticalScroll(rememberScrollState()).testTag("options_${item.id}")) {
                BioChipRow {
                    item.options.take(3).forEach { p -> BioChip((if (defaultRef != null && refOf(p) == defaultRef) "★ " else "") + kcalLabel(p), { onResolve(p) }, tone = BioTone.WARN) }
                    BioChip("Wpisz inny…", onPickOther, tone = BioTone.NEUTRAL)
                }
            }
        } else if (item.status == PendingStatus.UNKNOWN) {
            BioChipRow(Modifier.padding(top = 8.dp)) { BioChip("Wpisz inny…", onPickOther, tone = BioTone.NEUTRAL) }
        } else if (item.status == PendingStatus.NEEDS_AMOUNT) {
            BioChip("Zmień produkt", onPickOther, tone = BioTone.NEUTRAL)
        }
        if (item.status == PendingStatus.UNKNOWN || item.status == PendingStatus.NEEDS_CHOICE) {
            BioChipRow {
                onCheckOff?.let { BioChip("Sprawdź w Open Food Facts", it, tone = BioTone.OK) }
                onScan?.let { BioChip("Zeskanuj kod", it, tone = BioTone.NEUTRAL) }
            }
        }
        if (item.status == PendingStatus.NEEDS_AMOUNT || item.status == PendingStatus.UNKNOWN || (item.status == PendingStatus.NEEDS_CHOICE && item.grams <= 0)) {
            com.bioos.ui.common.AmountField(
                product, displayTitle, onAmount, Modifier.fillMaxWidth().padding(top = 6.dp), tag = "grams_${item.id}", label = "ilość",
                button = { enabled, click, l -> BioButton(l, click, enabled = enabled) }
            )
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (item.open) BioButton("Pomiń", onSkip, kind = BioButtonKind.GHOST)
            if (item.status == PendingStatus.SKIPPED) BioButton("Przywróć", onRestore, kind = BioButtonKind.OUTLINED)
            if (item.status != PendingStatus.RESOLVED) BioButton("Usuń", onRemove, kind = BioButtonKind.GHOST)
        }
    }
}

/** Karta pominiętej wypowiedzi z mowy: tekst, powód i jedna akcja główna („Potwierdź i dodaj”), obok „Usuń”. */
@Composable
fun SkippedUtteranceCard(u: Unsure, onAdd: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    BioCard(modifier.testTag("unsure_${u.seq}"), tone = BioTone.WARN) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("„${u.text}”", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Italic, color = BioTokens.Text)
            Text("pominięte", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = BioTokens.Warn)
        }
        Text("Nie rozpoznano produktu albo to nie było polecenie.", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 2.dp))
        BioChipRow(Modifier.padding(top = 8.dp)) {
            BioChip("Potwierdź i dodaj", onAdd)
            BioChip("Usuń", onDismiss, tone = BioTone.NEUTRAL)
        }
    }
}

/** Karta „brak wagi sztuki”: chipy z wagami jajek (dane USDA, tylko dla jajek) albo pole liczbowe. */
@Composable
fun PieceWeightCard(q: Question.PieceWeight, onWeight: (String) -> Unit, modifier: Modifier = Modifier) {
    var gramsText by remember(q) { mutableStateOf("") }
    val chips = ConfirmModel.eggChips(q.product.name)
    BioCard(modifier.testTag("pieceweight"), tone = BioTone.WARN) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(q.product.displayName, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
            Text("brak wagi sztuki", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = BioTokens.Danger)
        }
        Text(q.text, fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 2.dp))
        if (chips != null) {
            BioChipRow(Modifier.padding(top = 8.dp)) { chips.forEach { (label, g) -> BioChip(label, { onWeight(g.toString()) }) } }
            Text("Wagi bez skorupki z danych USDA, rozmiar wg oznaczenia UE — przybliżone !", fontSize = 11.sp, color = BioTokens.Warn, modifier = Modifier.padding(top = 4.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = gramsText, onValueChange = { gramsText = it }, label = { Text("Waga 1 szt. (g)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            BioButton("Zapisz i dodaj", { gramsOf(gramsText)?.let { onWeight(it.toString()) } }, enabled = gramsOf(gramsText) != null)
        }
    }
}
