package com.bioos.ui.newui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.data.products.CommunityImportService
import com.bioos.data.products.OnlineResult
import com.bioos.data.products.ProductsUiState
import com.bioos.data.products.ProductsViewModel
import com.bioos.domain.products.CardTag
import com.bioos.domain.products.ProductCardModel
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.TagTone
import com.bioos.domain.products.UsdaSourceInfo
import com.bioos.ui.products.CommunitySection
import com.bioos.ui.products.LabelStart
import com.bioos.ui.products.MicroAndBackupSection
import com.bioos.ui.products.isAdded

// ---------------------------------------------------------------------------------------------------------------------------------------------------------
// Transza 2, etap 2d: Produkty i dania w nowym interfejsie (tylko prezentacja; dane, zdarzenia i zapisy zostają po stronie ProductsScreen / ProductsViewModel).
// ---------------------------------------------------------------------------------------------------------------------------------------------------------

internal fun TagTone.toBio(): BioTone = when (this) { TagTone.OK -> BioTone.OK; TagTone.WARN -> BioTone.WARN; TagTone.DANGER -> BioTone.DANGER; TagTone.NEUTRAL -> BioTone.NEUTRAL }
internal fun CardTag.toProductTag() = ProductTag(text, tone.toBio())

/** Strefa FAB-ów w prawym dolnym rogu: ukryta przy otwartej klawiaturze (FAB-y nie nachodzą na pola); lista pod nią ma odstęp [BOTTOM_SPACE_2], żeby przyciski kart były osiągalne. */
object FabZone {
    val BOTTOM_SPACE_1: Dp = 120.dp
    val BOTTOM_SPACE_2: Dp = 240.dp
    val BOTTOM_SPACE_3: Dp = 300.dp
    fun visible(imeVisible: Boolean): Boolean = !imeVisible
}

@Composable
fun BoxScope.FabColumn(content: @Composable () -> Unit) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    if (FabZone.visible(imeVisible)) Column(
        Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp).testTag("fab_zone"), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

/** Przełącznik zakładek wewnętrznych (np. Produkty | Moje dania | Moje przepisy): chipy 48 dp, wybrany w akcencie. */
@Composable
fun BioSegmentedTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("hub_tabs"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, l ->
            val on = i == selected
            BioChip(l, { onSelect(i) }, Modifier.weight(1f).testTag("hub_tab_$i"), tone = if (on) BioTone.OK else BioTone.NEUTRAL)
        }
    }
}

/** Karta produktu na liście własnych produktów: źródło, „na 100 g”, ostrzeżenia, mikro i akcje (≥ 44 dp). */
@Composable
fun NewProductCardView(p: ProductData, onEdit: () -> Unit, onDelete: () -> Unit, onConfirm: () -> Unit, onLogPortions: (() -> Unit)?) {
    ProductCard(
        title = p.displayName, value = ProductCardModel.value(p), subtitle = ProductCardModel.subtitle(p), tags = ProductCardModel.tags(p).map { it.toProductTag() },
        note = listOfNotNull(ProductCardModel.microNote(p), p.barcode?.let { "kod $it" }, UsdaSourceInfo.text(p)).joinToString(" • "),
        tone = if (ProductCardModel.needsAttention(p)) BioTone.WARN else BioTone.NEUTRAL
    ) {
        BioChipRow(Modifier.padding(top = 8.dp)) {
            if (onLogPortions != null) BioChip("Dodaj porcję", onLogPortions, tone = BioTone.OK, showStatusMarker = false)
            BioChip("Edytuj", onEdit, tone = BioTone.NEUTRAL)
            if (!p.confirmed) BioChip("Potwierdź", onConfirm, tone = BioTone.WARN, showStatusMarker = false)
            BioChip("Usuń", onDelete, tone = BioTone.NEUTRAL)
        }
    }
}

/** Wynik z bazy społeczności / internetu: karta z „Dodaj” (po dodaniu produkt jest „do potwierdzenia”). */
@Composable
private fun NewFoundProductCard(p: ProductData, added: Boolean, extraTag: String?, onAdd: () -> Unit) {
    ProductCard(
        title = p.displayName, value = ProductCardModel.value(p), subtitle = ProductCardModel.subtitle(p),
        tags = (ProductCardModel.tags(p).map { it.toProductTag() } + listOfNotNull(extraTag?.let { ProductTag(it, BioTone.WARN) })), tone = BioTone.NEUTRAL
    ) {
        BioChipRow(Modifier.padding(top = 8.dp)) { BioChip(if (added) "Dodano ✓" else "Dodaj do moich produktów", onAdd, tone = if (added) BioTone.NEUTRAL else BioTone.OK, enabled = !added, showStatusMarker = false) }
    }
}

private const val PRODUCTS_PREVIEW = 5

/**
 * Plansza „Produkty”: szukajka, kod EAN, własne produkty (podgląd 5 + „Pokaż wszystkie”), wyniki bazy PL i internetu, narzędzia pod „Więcej”; FAB-y „Skanuj kod” i „Dodaj własny”.
 * Te same dane i zdarzenia co [com.bioos.ui.products.ProductsListView] — zmienia się tylko widok.
 */
@Composable
fun NewProductsListView(
    ui: ProductsUiState, vm: ProductsViewModel, community: CommunityImportService?, canLogPortions: Boolean, queryFocus: FocusRequester,
    onScan: () -> Unit, onPhotos: (LabelStart) -> Unit, onToDelete: (ProductData) -> Unit, onLogTarget: (ProductData) -> Unit, onShowAll: () -> Unit, onAddOwn: () -> Unit
) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    val searching = community != null && ui.query.trim().length >= 2
    val results = androidx.compose.runtime.remember(searching, ui.query, ui.shown, ui.communityHits) {
        if (!searching) emptyList() else {
            val savedCodes = ui.shown.mapNotNull { it.barcode }.toSet()
            val pool = ui.shown + ui.communityHits.filter { it.barcode !in savedCodes }
            com.bioos.domain.products.ProductSearch.search(ui.query, pool, limit = pool.size)
                .sortedWith(compareByDescending<com.bioos.domain.products.ProductHit> { it.score }.thenByDescending { it.product.id != 0L })
                .map { it.product }
        }
    }
    Box(Modifier.fillMaxSize().imePadding().testTag("new_products")) {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = FabZone.BOTTOM_SPACE_2), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { Text("Produkty", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text) }
            item { Text("Wartości na 100 g lub na porcję zgodnie z opisem produktu. Własne produkty działają offline. Dane z Open Food Facts to dane społeczności — sprawdź z opakowaniem.", fontSize = 12.sp, color = BioTokens.TextSecondary) }
            ui.message?.let { m ->
                item {
                    BioCard(tone = BioTone.WARN) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(m, Modifier.weight(1f), fontSize = 14.sp, color = BioTokens.Text)
                            BioChip("OK", vm::dismissMessage, tone = BioTone.NEUTRAL)
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = ui.query, onValueChange = vm::setQuery, label = { Text("Szukaj po nazwie, marce, aliasie") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(queryFocus).testTag("products_search")
                )
            }
            if (searching) {
                item { BioSectionLabel("Wyniki wyszukiwania") }
                items(results, key = { if (it.id != 0L) "saved-${it.id}" else "pl-${it.barcode}" }) { p ->
                    if (p.id == 0L) NewFoundProductCard(p, isAdded(ui.all, p), "Open Food Facts") { vm.addCommunity(p) }
                    else NewProductCardView(p, onEdit = { vm.edit(p) }, onDelete = { onToDelete(p) }, onConfirm = { vm.confirmOff(p) }, onLogPortions = if (p.portionBased && canLogPortions) ({ onLogTarget(p) }) else null)
                }
                if (ui.communityBusy) item { Text("Szukam w katalogu na telefonie…", fontSize = 13.sp, color = BioTokens.TextSecondary) }
                else if (results.isEmpty()) item { Text("Brak wyników na telefonie dla „${ui.query.trim()}”.", fontSize = 13.sp, color = BioTokens.TextSecondary) }
            }

            // internet: tylko przy włączonym przełączniku; idzie wyłącznie wpisana nazwa
            if (vm.onlineAvailable && ui.query.trim().length >= 2) {
                item { BioSectionLabel("Z internetu (Open Food Facts)", Modifier.padding(top = 4.dp)) }
                if (ui.onlineEnabled != true) item { Text("Wyszukiwanie w internecie jest wyłączone. Włączysz je w Ustawieniach albo przyciskiem poniżej (zapytam o zgodę).", fontSize = 12.sp, color = BioTokens.TextSecondary) }
                if (ui.onlineBusy) item { Text("Szukam w internecie…", fontSize = 13.sp, color = BioTokens.TextSecondary) }
                item {
                    BioButton(
                        if (ui.onlineBusy) "Szukam w internecie…" else "Sprawdź w Open Food Facts",
                        vm::searchOnline, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = !ui.onlineBusy
                    )
                }
                if (searching && !ui.communityBusy && results.isEmpty()) item { BioButton("Zeskanuj kod", onScan, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED) }
                when (val o = ui.online) {
                    null -> Unit
                    is OnlineResult.Hits -> {
                        items(o.products, key = { "online-${it.barcode}" }) { p -> NewFoundProductCard(p, isAdded(ui.all, p), "do potwierdzenia !") { vm.addOnline(p) } }
                        item { Text(o.attribution + if (o.fromCache) " (z pamięci podręcznej)" else "", fontSize = 11.sp, color = BioTokens.TextSecondary) }
                    }
                    is OnlineResult.NoHits -> item { Text("Brak wyników w internecie dla „${ui.query.trim()}”. Dodaj produkt z etykiety albo zeskanuj kod.", fontSize = 13.sp, color = BioTokens.TextSecondary) }
                    is OnlineResult.RateLimited -> item { Text("Limit zapytań do Open Food Facts — spróbuj za ${o.retryAfterSec} s.", fontSize = 13.sp, color = BioTokens.Danger) }
                    is OnlineResult.Failed -> item { Text(o.message, fontSize = 13.sp, color = BioTokens.Danger) }
                    OnlineResult.Disabled, OnlineResult.NotAsked -> item { Text("Wyszukiwanie w internecie nie jest włączone.", fontSize = 13.sp, color = BioTokens.TextSecondary) }
                }
            }

            item {
                BioChipRow {
                    BioChip("Dodaj ze zdjęć", { onPhotos(LabelStart()) }, tone = BioTone.OK, showStatusMarker = false)
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = ui.barcodeInput, onValueChange = vm::setBarcodeInput, label = { Text("Kod kreskowy (EAN)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f).testTag("products_ean")
                    )
                    BioButton("Szukaj kodu", vm::lookupBarcode, enabled = ui.busy == null, kind = BioButtonKind.OUTLINED)
                }
            }
            ui.busy?.let { b -> item { Text(b, fontSize = 13.sp, color = BioTokens.TextSecondary) } }
            ui.labelOffer?.let { code ->
                item {
                    BioCard(tone = BioTone.WARN) {
                        Text("Nie ma tego produktu w bazach (kod $code).", fontSize = 14.sp, color = BioTokens.Text)
                        BioChipRow(Modifier.padding(top = 8.dp)) {
                            BioChip("Zrób zdjęcia etykiety", { onPhotos(LabelStart(barcode = code)) }, tone = BioTone.OK, showStatusMarker = false)
                            BioChip("Wpisz ręcznie", { vm.dismissLabelOffer(); vm.newProduct(code) }, tone = BioTone.NEUTRAL)
                        }
                    }
                }
            }
            if (!searching) {
                item { BioSectionLabel("Twoje produkty (${ui.shown.size})", Modifier.padding(top = 4.dp)) }
                if (ui.shown.isEmpty()) {
                    item {
                        Text(
                            if (ui.all.isEmpty()) "Nie masz jeszcze produktów. Dodaj pierwszy z etykiety albo zeskanuj kod kreskowy." else "Brak pasujących produktów na Twojej liście.",
                            fontSize = 14.sp, color = BioTokens.TextSecondary
                        )
                    }
                }
                items(ui.shown.take(PRODUCTS_PREVIEW), key = { it.id }) { p ->
                    NewProductCardView(p, onEdit = { vm.edit(p) }, onDelete = { onToDelete(p) }, onConfirm = { vm.confirmOff(p) }, onLogPortions = if (p.portionBased && canLogPortions) ({ onLogTarget(p) }) else null)
                }
                if (ui.shown.size > PRODUCTS_PREVIEW) item { BioButton("Pokaż wszystkie (${ui.shown.size})", onShowAll, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED) }
            }

            // narzędzia (baza PL, mikro, kopia, baza startowa): bez zmian, pod „Więcej”
            item { BioButton(if (showMore) "Mniej" else "Więcej", { showMore = !showMore }, Modifier.fillMaxWidth().testTag("products_more"), kind = BioButtonKind.OUTLINED) }
            if (showMore) {
                if (community != null) item { CommunitySection(community) }
                if (vm.microAvailable || vm.backupAvailable) item { MicroAndBackupSection(vm, ui) }
                if (vm.starterAvailable) {
                    item { BioButton("Importuj bazę startową (USDA)", vm::importStarter, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = ui.busy == null) }
                    item {
                        Text(
                            "Kopiowanie ~70 podstawowych produktów z publicznego pliku USDA FoodData Central (ok. 6 MB) na listę „Twoje produkty” (bazy referencyjne USDA, Matvaretabellen i CIQUAL działają już wbudowanie przy wyszukiwaniu). Twoich produktów nie zmienia. Dane: USDA FoodData Central (domena publiczna).",
                            fontSize = 11.sp, color = BioTokens.TextSecondary
                        )
                    }
                }
            }
        }
        FabColumn {
            BioFab("Skanuj kod", onScan, contentDescription = "Skanuj kod kreskowy produktu")
            BioFab("Dodaj własny", onAddOwn, icon = Icons.Default.Add, primary = true, contentDescription = "Dodaj własny produkt")
        }
    }
}

/** Pełna lista produktów (po „Pokaż wszystkie”) w nowym układzie. */
@Composable
fun NewProductsAll(ui: ProductsUiState, vm: ProductsViewModel, canLogPortions: Boolean, onBack: () -> Unit, onToDelete: (ProductData) -> Unit, onLogTarget: (ProductData) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().testTag("new_products_all"), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = FabZone.BOTTOM_SPACE_2), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Wszystkie produkty (${ui.shown.size})", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text)
                BioChip("Wróć", onBack, tone = BioTone.NEUTRAL)
            }
        }
        items(ui.shown, key = { it.id }) { p ->
            NewProductCardView(p, onEdit = { vm.edit(p) }, onDelete = { onToDelete(p) }, onConfirm = { vm.confirmOff(p) }, onLogPortions = if (p.portionBased && canLogPortions) ({ onLogTarget(p) }) else null)
        }
    }
}
