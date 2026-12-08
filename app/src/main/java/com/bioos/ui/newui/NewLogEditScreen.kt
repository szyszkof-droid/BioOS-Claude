package com.bioos.ui.newui

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.RadioButton
import com.bioos.data.dishes.PortionEnergySource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.data.dishes.LogEditPreview
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult

/**
 * Dodawanie składnika do edytowanego wpisu (2e3): [draft] = wybrany produkt + pole ilości z jednostkami ([result] = wynik parsowania z danymi produktu), [onStart] otwiera wspólny pasek wyboru.
 * „Dodaj do wpisu” jest aktywne dopiero, gdy produkt jest wybrany JAWNIE i ilość poprawna ([canAdd]); [atLimit] = limit składników; [name]/[text] to pola szkicu.
 */
class NewLogAdd(
    val name: String?, val text: String, val result: AmountResult?, val canAdd: Boolean, val atLimit: Boolean,
    val onStart: () -> Unit, val onText: (String) -> Unit, val onChangeProduct: () -> Unit, val onConfirm: () -> Unit, val onCancel: () -> Unit
)

/** Typ posiłku i godzina wpisu (2e2): wybór typu (w tym „bez typu”), pole godziny gg:mm i komunikat o błędzie (godzina tylko z dzisiaj, nie późniejsza niż teraz). */
class NewLogMeta(val mealTypeId: String?, val onMealType: (String?) -> Unit, val timeText: String, val onTimeText: (String) -> Unit, val error: String?)

/**
 * Plansza „Dziennik: edycja wpisu” (2e1; tylko z flagą „Nowy interfejs”): składniki wpisu z polem ilości z jednostkami, „Zmień produkt” (wspólny pasek wyboru), „Usuń składnik”,
 * „Razem po zmianach” (sumy z silnika dań, bez zapisu) i przyciski „Zapisz” / „Anuluj” / „Usuń wpis”. Ekran jest bezstanowy: stan i zapisy trzyma [com.bioos.ui.nutrition.LogIngredientsDialog].
 * Pasek akcji nie zasłania pól przy klawiaturze (rośnie nad klawiaturą, a przy otwartej klawiaturze jest zwinięty do jednej linii).
 */
@Composable
fun NewLogEditScreen(
    title: String, subtitle: String, loaded: Boolean, missing: Boolean, names: List<String>, known: List<Boolean>, texts: List<String>, results: List<AmountResult?>,
    preview: LogEditPreview?, error: String?, saving: Boolean, canSave: Boolean, pickerOpen: Boolean,
    onText: (Int, String) -> Unit, onChangeProduct: (Int) -> Unit, onRemove: (Int) -> Unit, onSave: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit,
    picker: @Composable BoxScope.() -> Unit, meta: NewLogMeta? = null, add: NewLogAdd? = null,
    selectedEnergy: PortionEnergySource? = null, onEnergyChoice: (PortionEnergySource) -> Unit = {}, otherDayKcal: Int? = null
) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Box(Modifier.fillMaxSize().imePadding().testTag("new_log_edit")) {
      Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column {
                    Text("Edycja wpisu", fontSize = 13.sp, color = BioTokens.TextSecondary)
                    Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.testTag("edit_title"))
                    Text(subtitle, fontSize = 13.sp, color = BioTokens.TextSecondary, modifier = Modifier.testTag("edit_subtitle"))
                }
            }
            if (meta != null) item {
                BioCard(modifier = Modifier.testTag("edit_meta")) {
                    BioSectionLabel("Posiłek")
                    BioChipRow(Modifier.padding(top = 6.dp)) {
                        com.bioos.domain.dishes.MealType.entries.forEach { t ->
                            BioChip(t.label.replaceFirstChar { it.uppercase() }, { meta.onMealType(t.id) }, tone = if (meta.mealTypeId == t.id) BioTone.OK else BioTone.NEUTRAL, modifier = Modifier.testTag("meal_${t.id}"))
                        }
                        BioChip("Bez typu", { meta.onMealType(null) }, tone = if (meta.mealTypeId == null) BioTone.OK else BioTone.NEUTRAL, modifier = Modifier.testTag("meal_NONE"))
                    }
                    OutlinedTextField(
                        value = meta.timeText, onValueChange = meta.onTimeText, label = { Text("Godzina (gg:mm)") }, singleLine = true, isError = meta.error != null,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("log_time")
                    )
                    Text(
                        meta.error ?: "Tylko dziś, nie później niż teraz. Zmiana typu przenosi wpis do innej grupy; kalorie i sumy zostają.", fontSize = 12.sp,
                        color = if (meta.error != null) BioTokens.Danger else BioTokens.TextSecondary, modifier = Modifier.testTag(if (meta.error != null) "log_time_error" else "log_time_hint")
                    )
                }
            }
            item { Text("Zmień ilość (g, ml, łyżka, szt.) albo wybierz inny produkt. Liczby przeliczy aplikacja z bazy produktów — nie wpisujesz ich ręcznie.", fontSize = 12.sp, color = BioTokens.TextSecondary) }
            if (loaded && missing) item {
                BioCard(tone = BioTone.WARN) { Text("Ten wpis nie ma zapisanych składników (wpis ręczny, szacunek AI albo sprzed tej funkcji) — użyj „Popraw liczby” albo „Edytuj” na liście.", fontSize = 13.sp, color = BioTokens.Text) }
            }
            itemsIndexed(names) { i, name ->
                val ok = known.getOrNull(i) != false
                val res = results.getOrNull(i)
                BioCard(tone = if (!ok || res is AmountResult.Bad) BioTone.DANGER else BioTone.NEUTRAL, modifier = Modifier.testTag("edit_line_$i")) {
                    Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                    if (!ok) Text("produktu nie ma już w bazie — wybierz inny", fontSize = 12.sp, color = BioTokens.Danger)
                    OutlinedTextField(
                        value = texts.getOrElse(i) { "" }, onValueChange = { onText(i, it) }, label = { Text("Ilość") }, placeholder = { Text(AmountInput.PLACEHOLDER) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("log_amount_$i")
                    )
                    when (res) {
                        is AmountResult.Ok -> Text(res.label.ifBlank { "" }, fontSize = 12.sp, color = if (res.assumed) BioTokens.Warn else BioTokens.TextSecondary, modifier = Modifier.testTag("log_amount_label_$i"))
                        is AmountResult.Bad -> Text(res.message, fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.testTag("log_amount_error_$i"))
                        null -> Text("Wpisz ilość.", fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.testTag("log_amount_error_$i"))
                    }
                    BioChipRow(Modifier.padding(top = 8.dp)) {
                        BioChip("Zmień produkt", { onChangeProduct(i) }, tone = BioTone.NEUTRAL)
                        BioChip("Usuń składnik", { onRemove(i) }, tone = BioTone.NEUTRAL)
                    }
                }
            }
            if (preview is LogEditPreview.Ok && preview.energyOptions != null && selectedEnergy != null) item {
                val options = preview.energyOptions
                BioCard {
                    BioSectionLabel("Źródło kcal dla porcji")
                    Column(Modifier.selectableGroup()) {
                        for (source in PortionEnergySource.entries) {
                            val active = selectedEnergy == source
                            val label = if (source == PortionEnergySource.LABEL) "Z etykiety" else "Z makroskładników"
                            Row(Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton, onClick = { onEnergyChoice(source) })
                                .heightIn(min = BioTokens.MinTouch), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = active, onClick = null)
                                Text("$label · ${options.kcalFor(source)} kcal", Modifier.padding(start = 10.dp), color = BioTokens.Text)
                            }
                        }
                    }
                    if (otherDayKcal != null) Text("Suma dnia po zapisie: ${otherDayKcal + preview.kcal} kcal",
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, color = BioTokens.Text)
                }
            }
            if (add != null) item {
                if (add.name != null) BioCard(tone = BioTone.WARN, modifier = Modifier.testTag("edit_add_card")) {
                    BioSectionLabel("Nowy składnik")
                    Text(add.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.padding(top = 4.dp).testTag("add_name"))
                    OutlinedTextField(
                        value = add.text, onValueChange = add.onText, label = { Text("Ilość") }, placeholder = { Text(AmountInput.PLACEHOLDER) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("add_amount")
                    )
                    when (val r = add.result) {
                        is AmountResult.Ok -> Text(r.label, fontSize = 12.sp, color = if (r.assumed) BioTokens.Warn else BioTokens.TextSecondary, modifier = Modifier.testTag("add_amount_label"))
                        is AmountResult.Bad -> Text(r.message, fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.testTag("add_amount_error"))
                        null -> Text("Wpisz ilość, aby dodać składnik.", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.testTag("add_amount_hint"))
                    }
                    BioChipRow(Modifier.padding(top = 8.dp)) {
                        BioChip("Dodaj do wpisu", add.onConfirm, tone = BioTone.OK, enabled = add.canAdd, modifier = Modifier.testTag("add_confirm"))
                        BioChip("Zmień produkt", add.onChangeProduct, tone = BioTone.NEUTRAL)
                        BioChip("Anuluj", add.onCancel, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("add_cancel"))
                    }
                    Text("Zapis wpisu jest możliwy po dodaniu albo anulowaniu nowego składnika.", fontSize = 11.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 6.dp))
                } else if (add.atLimit) Text("Wpis ma już maksymalną liczbę składników.", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.testTag("edit_add_limit"))
                else BioButton("+ Dodaj składnik", add.onStart, Modifier.fillMaxWidth().testTag("edit_add"), kind = BioButtonKind.OUTLINED)
            }
            error?.let { e -> item { Text(e, fontSize = 13.sp, color = BioTokens.Danger, modifier = Modifier.testTag("edit_error")) } }
            item { TotalsCard(preview) }
        }
        if (!pickerOpen) BioBottomActionBar(solid = true) {
            if (imeVisible) Row(Modifier.fillMaxWidth().testTag("edit_bar_compact"), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Razem po zmianach", fontSize = 12.sp, color = BioTokens.TextSecondary)
                    Text(totalsText(preview), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text)
                }
                BioButton(if (saving) "Zapisuję…" else "Zapisz", onSave, Modifier.testTag("edit_save"), enabled = canSave && !saving, height = BioTokens.ActionHeight)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Text("Razem po zmianach", fontSize = 13.sp, color = BioTokens.TextSecondary)
                    Text(totalsText(preview), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.testTag("edit_total"))
                }
                BioButton(if (saving) "Zapisuję…" else "Zapisz", onSave, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("edit_save"), enabled = canSave && !saving, height = BioTokens.ActionHeight)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BioButton("Anuluj", onCancel, Modifier.weight(1f).testTag("edit_cancel"), kind = BioButtonKind.OUTLINED)
                    BioButton("Usuń wpis", onDelete, Modifier.weight(1f).testTag("edit_delete"), kind = BioButtonKind.DANGER)
                }
            }
        }
      }
        picker()
    }
}

/** „kcal po zmianach” z podglądu silnika dań albo „—” (pola niepoprawne / brak podglądu). */
internal fun totalsText(p: LogEditPreview?): String = when (p) { is LogEditPreview.Ok -> "${p.kcal} kcal"; else -> "—" }

@Composable
private fun TotalsCard(preview: LogEditPreview?) {
    BioCard(tone = if (preview is LogEditPreview.Rejected) BioTone.WARN else BioTone.NEUTRAL, modifier = Modifier.testTag("edit_totals_card")) {
        BioSectionLabel("Razem po zmianach")
        when (preview) {
            is LogEditPreview.Ok -> {
                Text("${preview.kcal} kcal" + if (preview.kcal != preview.kcalBefore) "  (było ${preview.kcalBefore})" else "  (bez zmian)", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text, modifier = Modifier.padding(top = 2.dp))
                Text("B ${preview.proteinG} g · T ${preview.fatG} g · W ${preview.carbsG} g", fontSize = 13.sp, color = BioTokens.TextSecondary)
            }
            is LogEditPreview.Rejected -> Text(preview.message, fontSize = 13.sp, color = BioTokens.Warn)
            null -> Text("— (popraw ilości, aby zobaczyć sumę)", fontSize = 13.sp, color = BioTokens.TextSecondary)
        }
    }
}
