package com.bioos.ui.newui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.data.products.AiGate
import com.bioos.data.products.AiSendPlan
import com.bioos.data.products.PhotoStatus
import com.bioos.data.products.SessionState
import com.bioos.domain.products.LabelEdit
import com.bioos.domain.products.LabelField
import com.bioos.domain.products.LabelParams
import com.bioos.domain.products.LabelPlausibility
import com.bioos.domain.products.ReadOrigin
import com.bioos.ui.products.LabelViewActions

/**
 * Zakładka „Etykieta” planszy skanera (2f2; tylko z flagą „Nowy interfejs”): TA SAMA logika i te same teksty co [com.bioos.ui.products.LabelPhotosView] (OCR, AI po kliknięciu,
 * zapis produktu LABEL_PHOTO i warunek „Liczby sprawdzone z opakowaniem” bez zmian), nowy wygląd. Pole z listą przewija się, pasek z potwierdzeniem i przyciskami jest PRZYPIĘTY pod listą
 * (nie nakłada się na pola; przy klawiaturze lista się zmniejsza, a fokusowane pole jest przewijane do widoku).
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun NewLabelPhotosView(
    ui: SessionState, edit: LabelEdit, onEdit: (LabelEdit) -> Unit, thumb: (Int) -> Bitmap?,
    error: String?, saving: Boolean, existing: String?, a: LabelViewActions
) {
    var askAi by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var scrollToFields by remember { mutableStateOf(false) }
    val fields = remember { BringIntoViewRequester() }
    val showFields = manual || ui.photos.isNotEmpty()
    LaunchedEffect(scrollToFields) {
        if (scrollToFields) { fields.bringIntoView(); scrollToFields = false }
    }
    var confirmWarning by remember(edit, ui.merged) { mutableStateOf(false) }
    var showSkipped by remember { mutableStateOf(false) }
    val issues = edit.issues(ui.merged)
    val implausible = edit.plausibility(ui.merged)
    val cross = edit.crossCheck(ui.merged)
    val densityIssue = edit.densityIssue(ui.merged)
    val dec = LocalDecimalComma.current
    fun d(t: String) = if (dec) com.bioos.domain.format.PolishNumbers.commaDecimals(t) else t

    Column(Modifier.fillMaxSize().testTag("new_label_view")) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Zrób kilka zdjęć: przód (nazwa, marka), tabela wartości odżywczych (także w częściach), waga porcji lub opakowania, kod kreskowy. " +
                    "Odczyt idzie najpierw lokalnie na telefonie (bez internetu). Do AI zdjęcia trafiają tylko po Twoim kliknięciu i tylko te, których nie udało się odczytać. " +
                    "Zdjęcia nie są zapisywane — po zamknięciu ekranu znikają.",
                fontSize = 12.sp, color = BioTokens.TextSecondary
            )
            Text("Tabela owinięta wokół opakowania: zrób kilka zdjęć z nakładaniem, tak aby na każdym były nagłówki sekcji.", fontSize = 12.sp, color = BioTokens.Accent)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(ui.photos, key = { _, p -> p.id }) { index, p ->
                    BioCard {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(72.dp)) { thumb(p.id)?.let { Image(it.asImageBitmap(), contentDescription = "Zdjęcie ${index + 1}", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
                            Text("Zdjęcie ${index + 1}", fontSize = BioTokens.Helper, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.testTag("label_photo_number_$index"))
                            Text(when (p.status) { PhotoStatus.READING -> "czytam…"; PhotoStatus.FAILED -> "błąd"; PhotoStatus.DONE -> if (p.unreadable) "nieczytelne" else if (p.local?.isEmpty == false) "tabela" else "tekst" }, fontSize = 11.sp, color = BioTokens.TextSecondary)
                            BioChip("Usuń", { a.onRemovePhoto(p.id) }, tone = BioTone.NEUTRAL)
                        }
                    }
                }
            }
            BioChipRow {
                BioButton(
                    if (ui.photos.isEmpty()) "Zrób zdjęcie" else "Dodaj kolejne zdjęcie", { a.onTakePhoto() }, Modifier.testTag("label_take"),
                    enabled = ui.photos.size < LabelParams.MAX_PHOTOS, height = BioTokens.ActionHeight
                )
                BioButton("Z galerii", { a.onGallery() }, Modifier.testTag("label_gallery"), kind = BioButtonKind.OUTLINED, enabled = ui.photos.size < LabelParams.MAX_PHOTOS, height = BioTokens.ActionHeight)
                Text("${ui.photos.size}/${LabelParams.MAX_PHOTOS}", fontSize = 12.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 16.dp))
            }
            val missing = ui.merged.missingRequired
            if (!ui.busy && ui.photos.isNotEmpty() && missing.isNotEmpty()) BioCard(tone = BioTone.WARN) {
                Text(if (missing.size == LabelField.REQUIRED.size) "! Nie odczytano tabeli wartości odżywczych."
                    else "! Odczyt tabeli jest niepełny.", color = BioTokens.Warn, fontWeight = FontWeight.SemiBold)
                Text("Brak w odczycie: ${missing.joinToString { it.label.lowercase() }}. Można dodać ostre zdjęcie całej tabeli w równym świetle lub uzupełnić pola z opakowania.",
                    fontSize = 13.sp, color = BioTokens.Text)
            }
            if (!ui.busy && (ui.photos.isEmpty() || missing.isNotEmpty())) {
                BioButton("Wpisz wartości ręcznie", { manual = true; scrollToFields = true },
                    Modifier.testTag("label_manual"), kind = BioButtonKind.OUTLINED, height = BioTokens.ActionHeight)
            }
            existing?.let { msg ->
                BioCard(tone = BioTone.WARN) {
                    Text(msg, fontSize = 13.sp, color = BioTokens.Text)
                    BioChipRow(Modifier.padding(top = 6.dp)) { BioChip("Zamknij — produkt już jest", { a.onDone(msg) }, tone = BioTone.NEUTRAL) }
                }
            }
            ui.message?.let { Text(it, fontSize = 12.sp, color = BioTokens.Danger) }
            if (ui.busy) Text("Czytam zdjęcia…", fontSize = 12.sp, color = BioTokens.TextSecondary)

            if (ui.photos.isNotEmpty()) {
                val local = ui.merged.values.filter { it.value.origin != ReadOrigin.AI }.keys.joinToString { it.label }
                val aiF = ui.merged.values.filter { it.value.origin == ReadOrigin.AI }.keys.joinToString { it.label }
                BioCard {
                    Text("Lokalnie (OCR na telefonie): ${local.ifEmpty { "nic jeszcze" }}", fontSize = 12.sp, color = BioTokens.Text)
                    Text("Przez AI: ${aiF.ifEmpty { "nic" }}" + if (ui.sentToAi.isNotEmpty()) " — wysłano zdjęcia: ${AiSendPlan.positions(ui.sentToAi, ui.photos.map { it.id }).joinToString()}" else " — żadne zdjęcie nie zostało wysłane", fontSize = 12.sp, color = BioTokens.Text)
                    if (ui.merged.missingRequired.isNotEmpty()) Text("Brakuje: ${ui.merged.missingRequired.joinToString { it.label.lowercase() }}", fontSize = 12.sp, color = BioTokens.Danger)
                }
                val plan = AiSendPlan.of(ui)
                if (plan !is AiSendPlan.None) {
                    val gate = a.aiGate
                    val highlight = AiSendPlan.highlighted(ui)
                    BioCard(tone = if (highlight) BioTone.WARN else BioTone.NEUTRAL, modifier = Modifier.testTag("label_ai_card")) {
                        if (plan is AiSendPlan.AllInOne) Text("Lokalnie nie udało się złożyć kompletnych wierszy tabeli (nazwy i wartości mogą być na różnych zdjęciach). Mogę wysłać WSZYSTKIE ${ui.photos.size} zdjęcia w jednym zapytaniu do dostawcy AI.", fontSize = 12.sp, color = BioTokens.Text)
                        else if (plan is AiSendPlan.Incomplete) Text("OCR nie odczytał wszystkich pól z ${if (ui.aiCandidates.size == 1) "jednego zdjęcia" else "${ui.aiCandidates.size} zdjęć"}. Mogę wysłać je do dostawcy AI (Ty wybierasz klucz i model w Ustawieniach); dostawca zobaczy całe zdjęcie.", fontSize = 12.sp, color = BioTokens.Text)
                        else Text("Mogę wysłać zdjęcia do dostawcy AI, żeby odczytał etykietę (Ty wybierasz klucz i model w Ustawieniach). Dostawca zobaczy całe zdjęcie.", fontSize = 12.sp, color = BioTokens.Text)
                        Text(plan.describe(ui.photos.map { it.id }), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, modifier = Modifier.padding(top = 4.dp).testTag("label_ai_plan"))
                        BioButton(
                            "Wyślij do AI", { askAi = true }, Modifier.padding(top = 6.dp).testTag("label_ai"),
                            kind = if (highlight) BioButtonKind.PRIMARY else BioButtonKind.OUTLINED, enabled = gate is AiGate.Ready, height = BioTokens.ActionHeight
                        )
                        if (gate is AiGate.Blocked) Text(gate.reason, fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.padding(top = 4.dp).testTag("label_ai_reason"))
                    }
                }
                if (askAi && plan !is AiSendPlan.None) AlertDialog(
                    onDismissRequest = { askAi = false }, title = { Text(if (plan.oneRequest) "Wysłać wszystkie zdjęcia do AI?" else "Wysłać zdjęcia do AI?") },
                    text = { Text(if (plan.oneRequest) "Wszystkie ${ui.photos.size} zdjęcia (całe obrazy) zostaną wysłane w jednym zapytaniu do dostawcy AI wybranego w Ustawieniach. Zdjęcia nie są zapisywane na telefonie." else "Zdjęcia nr ${ui.aiCandidates.joinToString()} zostaną wysłane do dostawcy AI wybranego w Ustawieniach. Dostawca zobaczy całe zdjęcie. Pozostałe zdjęcia zostają na telefonie.") },
                    confirmButton = { TextButton(onClick = { askAi = false; a.onRunAi() }) { Text("Wyślij") } }, dismissButton = { TextButton(onClick = { askAi = false }) { Text("Anuluj") } }
                )

                if (ui.merged.pairs.isNotEmpty()) BioCard {
                    Text("Pary nazwa → wartość", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                    ui.merged.pairs.forEach { p -> Text("${p.name} → ${p.value}" + (if (p.byOrder) " • dopasowano po kolejności" else "") + (if (p.field == null) " • nie śledzimy" else ""), fontSize = 12.sp, color = BioTokens.TextSecondary) }
                }
                ui.merged.pairProblems.forEach { Text("! $it", fontSize = 12.sp, color = BioTokens.Danger) }
            }
            if (showFields) {
                Text(if (ui.photos.isEmpty()) "Wartości z opakowania na 100 g" else "Sprawdź i popraw",
                    Modifier.bringIntoViewRequester(fields), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                OutlinedTextField(edit.name, { onEdit(edit.withName(it)) }, label = { Text("Nazwa produktu") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("label_name"))
                OutlinedTextField(edit.brand, { onEdit(edit.withBrand(it)) }, label = { Text("Marka") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(edit.barcode, { onEdit(edit.withBarcode(it)) }, label = { Text("Kod kreskowy (zapisany przy produkcie)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().testTag("label_barcode"))
                if (edit.sourceCodes.size > 1) {
                    Text("Różne kody. Sprawdź opakowanie i wybierz właściwy kod przed potwierdzeniem.", fontSize = 12.sp, color = BioTokens.Danger)
                    BioChipRow {
                        edit.sourceCodes.forEach { code ->
                            BioChip(code, { onEdit(edit.withBarcode(code)) }, tone = BioTone.NEUTRAL)
                        }
                    }
                }
                ui.merged.portionG?.let { Text(d("Waga porcji z etykiety: ${LabelEdit.fmt(it)} g" + (ui.merged.packageG?.let { p -> " • opakowanie: ${LabelEdit.fmt(p)} g" } ?: "")), fontSize = 12.sp, color = BioTokens.TextSecondary) }
                if (ui.merged.portionMode) BioCard(tone = BioTone.WARN) {
                    Text("Produkt liczony w porcjach", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                    Text("Etykieta podaje wartości tylko NA PORCJĘ i nie ma wagi porcji, więc nie przeliczam na 100 g. W dzienniku wpiszesz liczbę porcji (np. 1 saszetka).", fontSize = 12.sp, color = BioTokens.TextSecondary)
                    OutlinedTextField(edit.portionLabel, { onEdit(edit.withPortionLabel(it)) }, label = { Text("Co to jest 1 porcja (np. 1 saszetka (8 tabletek))") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                if (ui.merged.basisMl && !ui.merged.portionMode) BioCard(tone = BioTone.WARN) {
                    Text("Etykieta podaje wartości na 100 ml", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text)
                    Text("Do zapisu na 100 g potrzebna jest gęstość produktu (g/ml). Wpisz ją sam — nie przyjmuję żadnej domyślnej (ani 1 g/ml).", fontSize = 12.sp, color = BioTokens.TextSecondary)
                    OutlinedTextField(
                        edit.density, { onEdit(edit.withDensity(it)) }, label = { Text("Gęstość (g/ml) *") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("label_density")
                    )
                    // podpowiedź z naszej tabeli gęstości — tylko SUGESTIA do zatwierdzenia stuknięciem, nigdy wartość zastosowana
                    com.bioos.domain.kitchen.LiquidDensity.of(edit.name, edit.brand)?.let { hit ->
                        val txt = com.bioos.domain.format.PolishNumbers.commaDecimals(hit.gPerMl.toString())
                        BioChipRow(Modifier.padding(top = 4.dp)) { BioChip("Podpowiedź z tabeli: $txt g/ml (${hit.what}) — użyć?", { onEdit(edit.withDensity(txt)) }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("label_density_hint")) }
                    }
                    val dv = edit.densityValue(); val kcal = edit.values()[LabelField.KCAL]
                    if (dv != null && kcal != null) Text(
                        "${Math.round(kcal)} kcal/100 ml = ${Math.round(edit.per100g(kcal, dv))} kcal/100 g przy gęstości ${com.bioos.domain.format.PolishNumbers.commaDecimals(dv.toString())} g/ml",
                        fontSize = 12.sp, color = BioTokens.Text, modifier = Modifier.padding(top = 4.dp).testTag("label_density_conv")
                    )
                }
                if (!ui.merged.portionMode) OutlinedTextField(edit.pieceWeight, { onEdit(edit.withPiece(it)) }, label = { Text("Waga sztuki / porcji (g, opcjonalnie)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())

                for (f in LabelField.values()) {
                    val merged = ui.merged.values[f]; val conflict = ui.merged.conflicts[f]
                    if (merged == null && conflict == null && !f.required && f !in edit.touched &&
                        !(manual && f in listOf(LabelField.FIBER, LabelField.SUGARS, LabelField.SATURATED))) continue
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        OutlinedTextField(
                            edit.texts[f].orEmpty(), { onEdit(edit.set(f, it)) }, label = { Text("${f.label} (${f.unit} ${when { ui.merged.portionMode -> "na porcję"; ui.merged.basisMl -> "na 100 ml"; else -> "na 100 g" }})${if (f.required) " *" else ""}") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().testTag("label_value_${f.name}")
                        )
                        implausible.filter { it.field == f }.forEach { fi ->
                            Text(d(fi.message), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Danger, modifier = Modifier.testTag("label_issue_${f.name}"))
                            fi.suggestionText?.let { st -> BioChipRow { BioChip("Czy chodziło o $st?", { onEdit(edit.set(f, st)) }, tone = BioTone.WARN, modifier = Modifier.testTag("label_suggest_${f.name}")) } }
                        }
                        val captures = ui.merged.captureChoices[f].orEmpty()
                        fun source(origin: ReadOrigin, photo: Int): String {
                            val position = ui.photos.indexOfFirst { it.id == photo } + 1
                            return when (origin) {
                                ReadOrigin.VIEWFINDER -> if (ui.photos.size <= 1) "Wizjer" else "Wizjer · zdjęcie $position"
                                ReadOrigin.LOCAL -> if (position > 0) "Zdjęcie $position" else "Zdjęcia"
                                ReadOrigin.AI -> "AI ze zdjęcia"
                            }
                        }
                        val chooseCapture = ui.merged.hasCaptureConflict(f) || captures.any { it.reading.basis != ui.merged.captureBasis }
                        if (chooseCapture) {
                            Text("Porównaj odczyty z etykietą", fontSize = 12.sp, color = BioTokens.Warn)
                            for (c in captures) {
                                val r = c.reading
                                val caption = "${source(c.origin, c.photo)} · ${LabelEdit.fmt(r.value)} ${f.unit} / ${r.basis.label}"
                                if (r.basis == ui.merged.captureBasis || r.basis == com.bioos.domain.products.CaptureBasis.UNKNOWN) {
                                    BioChip(caption, { onEdit(edit.chooseCapture(c)) },
                                        tone = if (edit.chosenCaptures[f] == c) BioTone.OK else BioTone.NEUTRAL)
                                } else Text(caption, fontSize = 12.sp, color = BioTokens.TextSecondary)
                            }
                        }
                        val selection = edit.chosenCaptures[f]
                        val tag = when {
                            selection != null -> "Wybrano · ${source(selection.origin, selection.photo)}"
                            f in edit.touched -> "poprawione ręcznie"
                            merged == null -> null
                            merged.origin == ReadOrigin.VIEWFINDER -> if (captures.any { it.origin == ReadOrigin.LOCAL && it.reading == captures.firstOrNull { c -> c.origin == ReadOrigin.VIEWFINDER }?.reading }) "Zgodny odczyt · wizjer i zdjęcie" else "Odczyt z wizjera"
                            else -> (if (merged.origin == ReadOrigin.AI) "AI ze zdjęcia !" else "OCR") + (if (merged.byOrder) " • dopasowano po kolejności !" else "") + (if (merged.converted) " • przeliczone z porcji ${ui.merged.portionG?.let { LabelEdit.fmt(it) } ?: ""} g !" else "") +
                                " • pewność: ${merged.confidence.label}" + (if (merged.agreedPhotos >= 2) " (zgodne zdjęcia: ${merged.agreedPhotos})" else "") + " • zdjęcie ${merged.photo}"
                        }
                        ui.merged.altReadings[f]?.takeIf { f !in edit.touched && implausible.none { it.field == f && it.suggestion != null } }?.let { alt ->
                            val at = com.bioos.domain.products.LabelPlausibility.one(alt)
                            BioChipRow { BioChip("Czy chodziło o $at? (inny odczyt)", { onEdit(edit.set(f, at)) }, tone = BioTone.WARN, modifier = Modifier.testTag("label_alt_${f.name}")) }
                        }
                        val st = cross.status[f]
                        val verifyNote = if (ui.merged.portionMode || (merged == null && f !in edit.touched)) "" else when (st) {
                            com.bioos.domain.products.LabelCrossCheck.Status.VERIFIED -> " • zgodne z kolumną porcji (sprawdzone)"
                            com.bioos.domain.products.LabelCrossCheck.Status.UNVERIFIED -> " • niezweryfikowane (brak kolumny porcji) — zgodność zdjęć nie dowodzi poprawności"
                            else -> ""
                        }
                        if (tag != null || verifyNote.isNotEmpty()) Text(
                            d((tag ?: "") + verifyNote), fontSize = 11.sp, modifier = Modifier.testTag("label_tag_${f.name}"),
                            color = if (merged?.origin == ReadOrigin.AI || merged?.converted == true || st == com.bioos.domain.products.LabelCrossCheck.Status.UNVERIFIED) BioTokens.Warn else BioTokens.TextSecondary
                        )
                        if (conflict != null && captures.isEmpty() && f !in edit.touched) {
                            Text("Zdjęcia podają różne liczby — wybierz:", fontSize = 11.sp, color = BioTokens.Danger)
                            BioChipRow { conflict.forEach { c -> BioChip(d("${LabelEdit.fmt(c.value)} (zdjęcie ${c.photo}${if (c.origin == ReadOrigin.AI) ", AI" else ""})"), { onEdit(edit.choose(f, c.value)) }, tone = BioTone.NEUTRAL) } }
                        }
                    }
                }
                (issues.errors.filterNot { com.bioos.domain.products.LabelPlausibility.coveredByFieldIssues(it) } + edit.badFields().map { "${it.label}: wpisz liczbę." }).distinct().forEach { Text("• $it", fontSize = 12.sp, color = BioTokens.Danger) }
                issues.warnings.forEach { Text("⚠ $it", fontSize = 12.sp, color = BioTokens.Warn) }
                ui.merged.warnings.forEach { Text("⚠ $it", fontSize = 12.sp, color = BioTokens.Warn) }
                if (ui.merged.skipped.isNotEmpty()) {
                    BioChipRow { BioChip("${if (showSkipped) "▼" else "▶"} pominięte (nie śledzimy): ${ui.merged.skipped.size}", { showSkipped = !showSkipped }, tone = BioTone.NEUTRAL) }
                    if (showSkipped) Column {
                        ui.merged.skipped.forEach { Text("${it.name}: ${it.value}", fontSize = 12.sp, color = BioTokens.TextSecondary) }
                        Text("Te pozycje nie są zapisywane.", fontSize = 11.sp, color = BioTokens.TextSecondary)
                    }
                }
                Text("Pola z „%RWS” pomijam. Cukry i tłuszcze nasycone służą tylko do kontroli — produkt przechowuje energię, makro, błonnik, sód i mikroelementy.", fontSize = 11.sp, color = BioTokens.TextSecondary)
            }
        }
        // pasek przypięty pod listą (nie nakłada się na pola): potwierdzenie z opakowaniem + zapis/anuluj; zapis po zapisie produktu NIE dodaje nic do dziennika
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).testTag("label_bar"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            error?.let { Text(it, fontSize = 12.sp, color = BioTokens.Danger, maxLines = 4, modifier = Modifier.testTag("label_error")) }
            if (densityIssue != null) Text("Wpisz gęstość (g/ml), aby zapisać produkt.", fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.testTag("label_density_blocked"))
            if (implausible.isNotEmpty()) Text("Popraw niemożliwe wartości (${implausible.size}), aby zapisać produkt.", fontSize = 12.sp, color = BioTokens.Danger, modifier = Modifier.testTag("label_blocked"))
            val pending = edit.pendingCaptures(ui.merged)
            if (pending.isNotEmpty()) Text("Wybierz odczyt lub wpisz wartość: " + pending.joinToString { it.label }, fontSize = 12.sp, color = BioTokens.Warn)
            if (showFields) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(edit.checkedWithPackage, { onEdit(edit.withChecked(it)) }, modifier = Modifier.testTag("label_checked"))
                Text("Liczby sprawdzone z opakowaniem", fontSize = 14.sp, color = BioTokens.Text)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                BioButton(
                    if (saving) "Zapisuję…" else "Zapisz produkt", {
                        if (issues.warnings.isNotEmpty() && edit.build(ui.merged) is com.bioos.domain.products.LabelBuild.Ok) confirmWarning = true
                        else a.onSave()
                    }, Modifier.weight(1f).testTag("label_save"),
                    enabled = !saving && showFields && !ui.busy && implausible.isEmpty() && densityIssue == null && pending.isEmpty(), height = BioTokens.PrimaryActionHeight
                )
                BioChip("Anuluj", { a.onDone(null) }, tone = BioTone.NEUTRAL, modifier = Modifier.testTag("label_cancel"))
            }
        }
    }
    if (confirmWarning) AlertDialog(onDismissRequest = { confirmWarning = false },
        title = { Text("Zapisać wartości z etykiety?") },
        text = { Text(issues.warnings.joinToString("\n") { d(it) }) },
        confirmButton = { TextButton({ confirmWarning = false; a.onSave() }) { Text("Zapisz mimo rozbieżności") } },
        dismissButton = { TextButton({ confirmWarning = false }) { Text("Wróć do korekty") } })
}
