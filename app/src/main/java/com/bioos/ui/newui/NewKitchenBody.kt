package com.bioos.ui.newui

import com.bioos.ui.kitchen.speechControls
import com.bioos.ui.kitchen.sessionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.BioOsApp
import com.bioos.data.kitchen.ChatUiState
import com.bioos.data.kitchen.ErrorKind
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.Question
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.products.ProductSource
import com.bioos.domain.ingredients.ProductRefs
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.DraftLine
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.voice.SessionPhase
import com.bioos.ui.kitchen.KitchenSessionPanel
import com.bioos.ui.kitchen.MessageBubble
import com.bioos.ui.kitchen.ProposalCard
import com.bioos.ui.kitchen.QuestionCard
import com.bioos.ui.kitchen.MissingCard
import com.bioos.ui.kitchen.RawResponseSection
import com.bioos.ui.kitchen.ScanPromptCard
import com.bioos.ui.kitchen.SearchResultsCard
import com.bioos.ui.kitchen.SessionPart
import com.bioos.ui.kitchen.VoiceReviewCard
import com.bioos.ui.kitchen.RecipeWorkPanel
import com.bioos.ui.kitchen.VoiceIndicator
import com.bioos.ui.kitchen.VoiceMicButton
import com.bioos.ui.kitchen.VoiceUi
import com.bioos.ui.kitchen.rememberSpeechLines
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Nowy ekran rozmowy Kuchni (plansze „Kuchnia: słucham” i „Kuchnia: przegląd przed zapisem”). TYLKO PREZENTACJA: czyta ten sam [ChatUiState] i stan sesji i woła te same metody kontrolera.
 * Układ: nagłówek, karta sesji, stały pasek liczników, jedna linia ostatniej odpowiedzi asystenta (także błąd z „Ponów”), „Do potwierdzenia” u góry szkicu, szkic z kcal/B/T/W,
 * dolny pasek akcji (Odrzuć/Stop/Wyślij w sesji; pole tekstu, mikrofon i skaner poza sesją). Rozmowa jest za przyciskiem „Pokaż rozmowę”.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NewKitchenBody(
    ui: ChatUiState, c: KitchenChatController, scope: CoroutineScope, onBack: () -> Unit, navigate: (String) -> Unit,
    pickLine: Int, onChangeProduct: (DraftLine) -> Unit, onCheckOff: (DraftLine) -> Unit, pickerBar: @Composable () -> Unit,
    input: String, onInputChange: (String) -> Unit, onSend: () -> Unit, inputHint: String, askAi: Boolean, onToggleAi: () -> Unit,
    onScan: () -> Unit, onScanLine: (DraftLine) -> Unit, onShowInfo: () -> Unit, voice: VoiceUi
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val controls = speechControls(app.kitchenSessionHost.session, ui.conversationId)
    val st = controls.sessionState()
    var showChat by rememberSaveable { mutableStateOf(false) }

    // model tylko podpowiada: jego prośba o zapis posiłku nie pokazuje baneru, tylko przenosi do przeglądu (zapis wyłącznie przyciskiem „Zapisz”)
    androidx.compose.runtime.LaunchedEffect(ui.confirm) { if (ui.confirm != null) c.redirectModelSaveToReview() }
    if (ui.showReview) {
        NewReviewScreen(ui, c, scope, navigate, onChangeProduct, pickLine, pickerBar, onCheckOff, onScanLine, onScan)
        return
    }
    val ev = ui.evaluation
    val lines = ev?.lines.orEmpty()
    val counters = KitchenCounters.of(st.heard.size, lines, ui.pending, st.unsure.size, ui.questions.count { it is Question.PieceWeight })
    val cards = ConfirmModel.build(ui.pending, ui.questions, st.unsure)
    val sessionActive = st.phase != SessionPhase.OFF || st.busy   // po „Stop/Wyślij” kolejka jeszcze się przetwarza: „Odrzuć” zostaje dostępne
    val ingredientFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val emptyDraft = ui.draft == com.bioos.domain.kitchen.KitchenDraft()

    Column(Modifier.fillMaxSize().imePadding().testTag("new_kitchen")) {
        // nagłówek: wstecz, tytuł, Internet, informacja
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć do listy rozmów", tint = BioTokens.Text) }
            Column(Modifier.weight(1f)) {
                Text("BioOS / Kuchnia", style = MaterialTheme.typography.titleMedium, color = BioTokens.Accent)
                Text(com.bioos.domain.kitchen.ConversationTitle.display(ui.title, ui.createdAtMs), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = BioTokens.TextSecondary)
            }
            Text("Internet", fontSize = 13.sp, color = BioTokens.TextSecondary, modifier = Modifier.padding(end = 4.dp))
            Switch(checked = ui.onlineEnabled == true, onCheckedChange = { scope.launch { c.setOnline(it) } })
            IconButton(onClick = onShowInfo, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Info, contentDescription = "Co jest wysyłane do AI i do internetu", tint = BioTokens.TextSecondary) }
        }

        if (pickLine >= 0) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                pickerBar()
            }
        } else {
        val bodyScroll = rememberScrollState()
        val firstConfirmKey = cards.firstOrNull()
        val confirmBringIntoView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
        androidx.compose.runtime.LaunchedEffect(firstConfirmKey) {
            if (firstConfirmKey != null) {
                kotlinx.coroutines.delay(140)
                runCatching { confirmBringIntoView.bringIntoView() }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().heightIn(min = 120.dp)) {
            Column(Modifier.fillMaxSize().verticalScroll(bodyScroll).padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pickLine < 0) KitchenSessionPanel(c, part = SessionPart.STATUS, counters = counters)
                LastAssistantLine(ui, c, showChat, onToggleChat = { showChat = !showChat }, navigate = navigate)
                if (showChat) Column(Modifier.fillMaxWidth().testTag("conversation"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.messages.isEmpty()) Text("Napisz lub powiedz, co dodajesz, np. „200 g serka wiejskiego Piątnica, 2 jajka”.", fontSize = 13.sp, color = BioTokens.TextSecondary)
                    ui.messages.forEach { m -> androidx.compose.runtime.key(m.id) {
                        MessageBubble(m, if (com.bioos.BuildConfig.BUILD_TYPE == "gpt" && !ui.busy) { name ->
                            showChat = false
                            c.submitDictation(name)
                        } else null)
                    } }
                    ui.notices.forEach { n -> Text(n.text, fontSize = 12.sp, color = when (n.level) { com.bioos.data.kitchen.NoticeLevel.ERROR -> BioTokens.Danger; com.bioos.data.kitchen.NoticeLevel.WARN -> BioTokens.Warn; com.bioos.data.kitchen.NoticeLevel.OK -> BioTokens.Accent; com.bioos.data.kitchen.NoticeLevel.INFO -> BioTokens.TextSecondary }) }
                    RawResponseSection(ui, c)
                }
                if (ui.offline) BioCard(tone = BioTone.WARN) { Text("Tryb offline: proste reguły (bez AI) — rozpoznawana jest tylko lista składników z ilościami względem Twoich baz.", fontSize = 13.sp, color = BioTokens.Text) }
                ui.proposal?.let { ProposalCard(ui, c, scope) }
                ui.searchPanel?.let { p -> SearchResultsCard(p, c, scope) }
                ui.scanPrompt?.let { p -> ScanPromptCard(p, c, scope, navigate) }
                ui.voiceReview?.let { VoiceReviewCard(it, c, scope) }

                // ---------- DO POTWIERDZENIA (u góry szkicu) ----------
                if (cards.isNotEmpty() || ui.missing.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(confirmBringIntoView),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BioSectionLabel(if (counters.toConfirm > 0) "! Do potwierdzenia (${counters.toConfirm})" else "! Do potwierdzenia", tone = BioTone.WARN, modifier = Modifier.testTag("to_confirm"))
                        ConfirmCards(cards, ui, c, scope, navigate, onScan, app, onChangeProduct, onCheckOff, onScanLine)
                        if (ui.missing.isNotEmpty()) MissingCard(ui, c, scope, navigate, onScanLine = onScanLine)
                    }
                }

                // ---------- SZKIC ----------
                BioCard(modifier = Modifier.testTag("meal_draft")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.RestaurantMenu, null, tint = BioTokens.Accent)
                        Text("Szkic posiłku", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = BioTokens.Text)
                        Text("Pozycje: ${lines.size}", style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
                    }
                    if (lines.isEmpty()) Text("Szkic jest pusty. Składniki można podać głosem lub wpisać.", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary, modifier = Modifier.padding(top = 8.dp))
                    else {
                        ev?.let { NewTotals(it) }
                        val fromSpeech = rememberSpeechLines(ui.conversationId, lines)
                        lines.forEach { l ->
                            HorizontalDivider(color = BioTokens.Outline)
                            DraftLineRow(l, l.index in fromSpeech, ui, c, scope, navigate, pickLine == l.index, onChangeProduct)
                        }
                    }
                    Row {
                        if (st.items.any { it.added.isNotEmpty() }) BioButton("Cofnij dodanie", { controls.undo() }, kind = BioButtonKind.GHOST)
                        BioButton("Nowy szkic", {
                            if (emptyDraft) {
                                if (askAi) onToggleAi()
                                ingredientFocus.requestFocus()
                                keyboard?.show()
                            } else {
                                scope.launch { c.requestNewDraft() }
                            }
                        }, kind = BioButtonKind.GHOST, enabled = !ui.busy && ui.evaluation != null &&
                            (!emptyDraft || (!sessionActive && pickLine < 0)))
                    }
                }
                if (!sessionActive && lines.isNotEmpty()) KitchenReviewAction(counters, true, c::openReview)
                RecipeWorkPanel(ui, c, scope)
                ui.undoDraftItems?.let { n -> BioCard(tone = BioTone.OK) { Row(verticalAlignment = Alignment.CenterVertically) { Text("Szkic wyczyszczony ($n poz.).", Modifier.weight(1f), fontSize = 14.sp, color = BioTokens.Text); BioButton("Cofnij", { scope.launch { c.undoNewDraft() } }, kind = BioButtonKind.GHOST) } } }
                Box(Modifier.heightIn(min = 88.dp))
            }
        }

        // ---------- dolny pasek ----------
        BioBottomActionBar {
            if (sessionActive) {
                KitchenSessionPanel(c, part = SessionPart.ACTIONS)
                KitchenReviewAction(counters, lines.isNotEmpty(), c::openReview)
            } else {
                if (com.bioos.BuildConfig.BUILD_TYPE == "gpt")
                    com.bioos.ui.kitchen.KitchenInputActions(!ui.busy, askAi, onToggleAi, c::submitDictation)
                VoiceIndicator(voice)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = input, onValueChange = onInputChange, modifier = Modifier.weight(1f).focusRequester(ingredientFocus).testTag("kitchen_input"), enabled = !ui.busy, maxLines = 4,
                        placeholder = { Text(inputHint) }
                    )
                    if (com.bioos.BuildConfig.BUILD_TYPE != "gpt") VoiceMicButton(voice, enabled = !ui.busy)
                    IconButton(onClick = onScan, enabled = !ui.busy, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.QrCodeScanner, contentDescription = "Skanuj kod kreskowy", tint = BioTokens.Text) }
                    IconButton(onClick = onSend, enabled = !ui.busy && input.isNotBlank(), modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Wyślij", tint = BioTokens.Accent) }
                }
            }
        }
        }
    }
}

@Composable
internal fun KitchenReviewAction(counters: KitchenCounters, hasLines: Boolean, onReview: () -> Unit) {
    BioButton("Przegląd przed zapisem", onReview, Modifier.fillMaxWidth().testTag("open_review"),
        enabled = hasLines, height = BioTokens.ActionHeight, icon = Icons.AutoMirrored.Outlined.FactCheck)
    if (counters.toConfirm > 0) Text("Do potwierdzenia: ${counters.toConfirm}", color = BioTokens.Warn,
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
}

/** Jedna linia ostatniej odpowiedzi asystenta nad szkicem; błąd (np. „Model nie odpowiada. Spróbuj ponownie.”) z przyciskiem „Ponów”; w trakcie pracy — stan i „Anuluj”. */
@Composable
fun LastAssistantLine(ui: ChatUiState, c: KitchenChatController, showChat: Boolean, onToggleChat: () -> Unit, navigate: (String) -> Unit) {
    val reply = ui.messages.lastOrNull { it.role == ChatRole.ASSISTANT }
    val hint = remember(reply) {
        reply?.detailsJson?.let { json ->
            runCatching { org.json.JSONObject(json).optString("unhandledRequest") }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }
    val last = reply?.text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() && it != "Z aplikacji:" }
    Column(Modifier.fillMaxWidth().testTag("last_line"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                ui.busy -> {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = BioTokens.Accent)
                    Text(ui.busyLabel.orEmpty(), Modifier.weight(1f), fontSize = 13.sp, color = BioTokens.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BioButton("Anuluj", c::cancel, kind = BioButtonKind.GHOST)
                }
                ui.error != null -> {
                    val e = ui.error
                    Text(e.message, Modifier.weight(1f), fontSize = 13.sp, color = BioTokens.Danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (e.kind == ErrorKind.CONFIG) BioButton("Ustawienia", { navigate("settings") }, kind = BioButtonKind.OUTLINED)
                    else if (ui.canRetry) BioButton("Ponów", c::retry, kind = BioButtonKind.OUTLINED)
                }
                else -> Text(last ?: "Powiedz albo napisz, co dodajesz.", Modifier.weight(1f), fontSize = 13.sp, color = BioTokens.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!showChat && !ui.busy && ui.error == null && hint != null && last != hint) {
            Text(hint, fontSize = 13.sp, color = BioTokens.Warn)
        }
        BioButton(if (showChat) "Ukryj rozmowę" else "Pokaż rozmowę", onToggleChat, kind = BioButtonKind.GHOST)
    }
}

/** Karty „Do potwierdzenia”: każda z powodem i jedną akcją główną; wybór produktu z polem „Wpisz inny…”. */
@Composable
fun ConfirmCards(cards: List<ConfirmCard>, ui: ChatUiState, c: KitchenChatController, scope: CoroutineScope, navigate: (String) -> Unit, onScan: () -> Unit, app: BioOsApp, onChangeProduct: (DraftLine) -> Unit, onCheckOff: (DraftLine) -> Unit, onScanLine: (DraftLine) -> Unit) {
    val controls = speechControls(app.kitchenSessionHost.session, ui.conversationId)
    cards.forEach { card ->
        when (card) {
            is ConfirmCard.Line -> {
                val item = card.item
                val line = ui.evaluation?.lines?.firstOrNull { it.index == item.id }
                PendingLineCard(
                    item, defaultRef = app.choiceMemory.lookup(item.name)?.productRef, refOf = { ProductRefs.of(it) },
                    product = line?.product,
                    onCheckOff = line?.let { { onCheckOff(it) } }, onScan = line?.let { { onScanLine(it) } },
                    onResolve = { p -> scope.launch { c.resolvePending(item.id, p) } },
                    onAmount = { g -> scope.launch { c.setAmount(item.id, g, null) } },
                    onSkip = { scope.launch { c.skipPending(item.id) } },
                    onRestore = { scope.launch { c.restorePending(item.id) } },
                    onRemove = { scope.launch { c.requestRemoval(item.id) } },
                    // „Wpisz inny…” otwiera wspólny pasek wyboru dla TEJ pozycji (podpowiedzi na żywo, wynik rozstrzyga tę linię — bez nowego wpisu w szkicu)
                    onPickOther = { line?.let(onChangeProduct) }
                )
            }
            is ConfirmCard.SkippedUtterance -> SkippedUtteranceCard(card.item, onAdd = { controls.session?.addAnyway(card.item.seq) }, onDismiss = { controls.session?.dismissUnsure(card.item.seq) })
            is ConfirmCard.PieceWeight -> PieceWeightCard(card.question, onWeight = { t -> scope.launch { c.answerPieceWeight(card.question, t) } })
            is ConfirmCard.Other -> BioCard(tone = BioTone.WARN) { QuestionCard(card.question, c, scope, navigate, onScan) }
        }
    }
}

@Composable
fun NewTotals(ev: com.bioos.domain.kitchen.DraftEvaluation) {
    val calc = ev.calculation
    val m = calc?.totals?.macros
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(BioTokens.Background, BioTokens.shapes.small).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (ev.partial) Text("Suma częściowa", color = BioTokens.Warn, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DraftMetric("Energia", m?.kcal?.let(::fmt) ?: "—", "kcal", BioTokens.Text, Modifier.weight(1f))
            DraftMetric("Białko", m?.proteinG?.let(::fmt) ?: "—", "g", BioTokens.DataBlue, Modifier.weight(1f))
            DraftMetric("Tłuszcz", m?.fatG?.let(::fmt) ?: "—", "g", BioTokens.Warn, Modifier.weight(1f))
            DraftMetric("Węgle", m?.carbsG?.let(::fmt) ?: "—", "g", BioTokens.Accent, Modifier.weight(1f))
        }
        if (ev.deviating.isNotEmpty()) Text("! bez ${ev.deviating.size} ${com.bioos.domain.nutrition.HistoryView.plural(ev.deviating.size, "niepotwierdzonej pozycji", "niepotwierdzonych pozycji", "niepotwierdzonych pozycji")}: ${ev.deviating.joinToString { it.name }}", fontSize = 12.sp, color = BioTokens.Warn, modifier = Modifier.testTag("sum_without_deviating"))
        if (ev.aiEstimateNames.isNotEmpty()) Text("! Zawiera szacunki AI (${ev.aiEstimateNames.joinToString()}) — liczby orientacyjne, możliwy błąd.", fontSize = 12.sp, color = BioTokens.Warn)
        else if (calc?.allProductsConfirmed == false) Text("W sumie są produkty do potwierdzenia — liczby orientacyjne.", fontSize = 12.sp, color = BioTokens.Warn)
        Text("Liczby wylicza aplikacja z bazy produktów.", fontSize = 11.sp, color = BioTokens.TextSecondary)
    }
}

@Composable
private fun DraftMetric(label: String, value: String, unit: String, tint: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = BioTokens.TextSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium, color = tint)
        Text(unit, style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
    }
}

/** Wiersz szkicu: nazwa ze znacznikami („z mowy”, „!”), ilość, kcal i B/T/W liczone z bazy; rozwijane akcje (zmiana produktu, wariant, potwierdzenie, usunięcie). */
@Composable
fun DraftLineRow(l: DraftLine, fromSpeech: Boolean, ui: ChatUiState, c: KitchenChatController, scope: CoroutineScope, navigate: (String) -> Unit, editing: Boolean, onChangeProduct: (DraftLine) -> Unit) {
    var open by remember(l.index, l.name) { mutableStateOf(false) }
    val p = l.product
    val estimate = p?.isUnconfirmedAiEstimate == true
    Column(Modifier.fillMaxWidth().testTag("line_${l.index}")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (editing) Modifier else Modifier), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p?.displayName ?: l.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = BioTokens.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (fromSpeech) SpeechMark()
                    if (estimate) EstimateMark()
                }
                when {
                    l.needsAmount -> Text("brak ilości — bez wartości", fontSize = 12.sp, color = BioTokens.Warn)
                    l.deviation != null -> Column {
                        Text("${fmt(l.grams)} g", fontSize = 12.sp, color = BioTokens.TextSecondary)
                        Text("! ${l.deviation.message} — poza sumą, dopóki nie potwierdzisz", fontSize = 12.sp, color = BioTokens.Warn, modifier = Modifier.testTag("deviation_${l.index}"))
                    }
                    else -> Text("${fmt(l.grams)} g · ${p?.let { kitchenSource(it.source) } ?: "nieznany produkt"}",
                        fontSize = 12.sp, color = if (p == null) BioTokens.Danger else BioTokens.TextSecondary)
                }
            }
            if (p != null && !l.needsAmount && l.deviation == null) {
                val f = l.grams / 100.0; val n = p.nutrients
                Column(horizontalAlignment = Alignment.End) {
                    Text("${fmt(n.kcal * f)} kcal", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = BioTokens.Text)
                    Text("B ${fmt(n.proteinG * f)} · T ${fmt(n.fatG * f)} · W ${fmt(n.carbsG * f)}", fontSize = 11.sp, color = BioTokens.TextSecondary)
                }
            }
            BioButton(if (open) "Mniej" else "Więcej", { open = !open }, kind = BioButtonKind.GHOST)
        }
        if (open || editing) Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            p?.let { Text(com.bioos.domain.micro.MicroProfile.summary(it), fontSize = 11.sp, color = BioTokens.TextSecondary) }
            p?.let { com.bioos.domain.products.UsdaSourceInfo.text(it)?.let { t -> Text(t, fontSize = 11.sp, color = BioTokens.TextSecondary) } }
            if (p?.pieceWeightAi == true) {
                Text("Waga sztuki: ok. ${fmt(p.pieceWeightG ?: 0.0)} g/szt (szacunek AI) !", fontSize = 11.sp, color = BioTokens.Warn)
                BioButton("Potwierdź wagę", { scope.launch { c.setPieceWeight(p.id, null) } }, kind = BioButtonKind.GHOST, enabled = !ui.busy)
            } else if (p != null && p.pieceWeightG != null) {
                val origin = if (p.pieceWeightDefault) "USDA" else "zapisana"
                Text("Waga 1 szt.: ${fmt(p.pieceWeightG)} g ($origin)", fontSize = 11.sp, color = BioTokens.TextSecondary)
            }
            if (estimate) Text("! szacunek AI — możliwy błąd (wartości na 100 g oszacowane przez AI, nie z bazy)", fontSize = 12.sp, color = BioTokens.Warn)
            else if (p != null && !p.confirmed) Text("do potwierdzenia — dane ${com.bioos.domain.products.ProductSource.label(p.source)} (niesprawdzone z opakowaniem)", fontSize = 12.sp, color = BioTokens.Warn)
            l.excludedBy?.let { Text("wykluczony (${it.kind}: ${it.term})", fontSize = 12.sp, color = BioTokens.Danger) }
            if (p != null && !l.needsAmount) com.bioos.ui.common.AmountField(
                p, l.name, { g -> scope.launch { c.setAmount(l.index, g, null) } }, Modifier.fillMaxWidth().padding(top = 4.dp), tag = "line_amount_${l.index}", label = "Zmień ilość (obecnie ${fmt(l.grams)} g)",
                button = { enabled, click, t -> BioButton(t, click, enabled = enabled && !ui.busy) }
            )
            BioChipRow {
                BioChip(if (editing) "Edytujesz…" else "Zmień produkt", { onChangeProduct(l) }, tone = BioTone.NEUTRAL, enabled = !ui.busy)
                if (p != null) BioChip(if (ui.variants?.lineIndex == l.index) "Zamknij warianty" else "Inny wariant", { scope.launch { if (ui.variants?.lineIndex == l.index) c.closeVariants() else c.openVariants(l.index) } }, tone = BioTone.NEUTRAL, enabled = !ui.busy)
                if (p != null && (estimate || !p.confirmed)) BioChip(if (estimate) "Potwierdź" else "Potwierdzone z opakowaniem", { scope.launch { c.confirmProduct(p.id) } }, tone = BioTone.WARN, enabled = !ui.busy)
                if (estimate && p != null) BioChip("Popraw", { navigate("products:edit:${p.id}") }, tone = BioTone.NEUTRAL)
                BioChip("Usuń", { scope.launch { c.requestRemoval(l.index, l.name) } }, tone = BioTone.DANGER, enabled = !ui.busy)
            }
            ui.variants?.takeIf { it.lineIndex == l.index }?.let { v ->
                if (v.items.isEmpty() && v.categoryItems.isEmpty()) Text("Brak wariantów w grupie tego produktu.", fontSize = 12.sp, color = BioTokens.TextSecondary)
                BioChipRow { (v.items + v.categoryItems).forEach { it2 -> BioChip(com.bioos.ui.kitchen.candidateLabel(it2), { scope.launch { c.requestVariant(it2) } }, tone = BioTone.NEUTRAL) } }
            }
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().heightIn(min = 1.dp).padding(top = 0.dp)) { androidx.compose.material3.HorizontalDivider(color = BioTokens.Outline) }
    }
}

/** Ekran „Przegląd przed zapisem”: „Wymaga decyzji”, „Dodane”, sumy i dolny pasek z typem posiłku i przyciskiem „Zapisz” (nieaktywny, dopóki są nierozstrzygnięte pozycje). */
@Composable
fun NewReviewScreen(ui: ChatUiState, c: KitchenChatController, scope: CoroutineScope, navigate: (String) -> Unit, onChangeProduct: (DraftLine) -> Unit, pickLine: Int, pickerBar: @Composable () -> Unit, onCheckOff: (DraftLine) -> Unit, onScanLine: (DraftLine) -> Unit, onScan: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as BioOsApp }
    val ev = ui.evaluation
    val lines = ev?.lines.orEmpty()
    val cards = ConfirmModel.build(ui.pending, ui.questions, emptyList())
    val unresolved = ui.pending.count { it.open || it.status == PendingStatus.SKIPPED }
    val skipped = ui.pending.count { it.status == PendingStatus.SKIPPED }
    val resolved = lines.filter { it.known && !it.needsAmount }
    val speech = rememberSpeechLines(ui.conversationId, lines)
    val stored = remember(ev) { ev?.calculation?.let { PortionCalc.storedFrom(it, it.draft.name) } }
    val portion = remember(stored, ui.eatenGramsText, ui.mealType) {
        stored?.let { dish ->
            val grams = if (ui.eatenGramsText.isBlank()) dish.weightG.toDouble()
                else ui.eatenGramsText.trim().replace(',', '.').toDoubleOrNull()
            if (grams == null) PortionResult.Error("Ilość należy podać w gramach.")
            else PortionCalc.byGrams(dish, grams, ui.mealType)
        }
    }
    val entry = (portion as? PortionResult.Ok)?.entry
    var showDish by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = pickLine < 0, onBack = c::closeReview)
    Column(Modifier.fillMaxSize().imePadding().testTag("new_review")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = c::closeReview, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć do szkicu", tint = BioTokens.Text)
            }
            Text("Przegląd przed zapisem", style = MaterialTheme.typography.titleLarge, color = BioTokens.Text)
        }
        if (pickLine >= 0) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                pickerBar()
            }
        } else {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val saved = ui.saved?.takeIf { it.matchesDraft }
            val status = when {
                saved?.info?.changedInDiary == true -> "Ten wpis zmieniono w dzienniku"
                saved != null -> "Zapisano jako ${saved.info.mealType.label} ✓"
                lines.isEmpty() -> "Szkic jest pusty"
                unresolved > 0 -> "! Do rozstrzygnięcia: $unresolved"
                ev?.savable == true -> "✓ Wszystkie pozycje rozstrzygnięte"
                else -> "! Szkic wymaga sprawdzenia"
            }
            val warning = lines.isNotEmpty() && saved == null && (unresolved > 0 || ev?.savable != true)
            BioCard(tone = if (warning) BioTone.WARN else BioTone.NEUTRAL) {
                Text("Kuchnia · Szkic posiłku", style = MaterialTheme.typography.labelMedium, color = BioTokens.TextSecondary)
                Text(status, Modifier.padding(vertical = 4.dp).testTag("review_status"), style = MaterialTheme.typography.titleMedium,
                    color = if (warning) BioTokens.Warn else BioTokens.Text)
                if (saved != null) Text(
                    "Zapisany posiłek edytuj w Diecie. Aby dodać kolejny posiłek, wybierz „Nowy szkic”.",
                    style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                Text("Składniki: ${lines.size}", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                ev?.errors?.forEach { Text("! $it", color = BioTokens.Warn) }
            }
            BioCard {
                Text("Przypisanie posiłku", style = MaterialTheme.typography.titleMedium)
                BioChipRow(Modifier.padding(vertical = 8.dp)) {
                    MealType.entries.forEach { t -> BioChip(t.label, { c.setMealType(t) }, tone = if (ui.mealType == t) BioTone.OK else BioTone.NEUTRAL) }
                }
                val draftPortions = ui.draft.portions?.takeIf { it > 1 }
                val totalWeightG = stored?.weightG?.takeIf { it > 0 }
                if (draftPortions != null && totalWeightG != null) {
                    val onePortionG = Math.round(totalWeightG.toDouble() / draftPortions).coerceAtLeast(1L)
                    val pWord = if (draftPortions % 10 in 2..4 && draftPortions % 100 !in 12..14) "porcje" else "porcji"
                    Text("Przepis na $draftPortions $pWord (całość $totalWeightG g) — wybierz porcję lub wpisz gramy:", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                    BioChipRow(Modifier.padding(vertical = 6.dp)) {
                        BioChip("1 porcja ($onePortionG g)", { c.setEatenGrams(onePortionG.toString()) }, tone = if (ui.eatenGramsText == onePortionG.toString()) BioTone.OK else BioTone.NEUTRAL)
                        if (draftPortions >= 2) {
                            val twoG = (onePortionG * 2).coerceAtMost(totalWeightG.toLong())
                            BioChip("2 porcje ($twoG g)", { c.setEatenGrams(twoG.toString()) }, tone = if (ui.eatenGramsText == twoG.toString()) BioTone.OK else BioTone.NEUTRAL)
                        }
                        BioChip("Cały posiłek ($totalWeightG g)", { c.setEatenGrams("") }, tone = if (ui.eatenGramsText.isBlank()) BioTone.OK else BioTone.NEUTRAL)
                    }
                }
                OutlinedTextField(
                    value = ui.eatenGramsText, onValueChange = c::setEatenGrams, singleLine = true,
                    label = { Text("Zjedzona porcja (g)") }, placeholder = { Text("Cały posiłek") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().testTag("review_portion"),
                    isError = portion is PortionResult.Error
                )
                if (portion is PortionResult.Error) Text("! ${portion.message}", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn)
            }
            ReviewNutrition(ev)
            if (cards.isNotEmpty()) {
                BioSectionLabel("! Do potwierdzenia (${cards.size})", tone = BioTone.WARN)
                ConfirmCards(cards, ui, c, scope, navigate, onScan, app, onChangeProduct, onCheckOff, onScanLine)
                if (skipped > 0) BioButton("Usuń pominięte ($skipped) ze szkicu", { scope.launch { c.requestRemoveSkipped() } }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            }
            if (resolved.isNotEmpty()) BioSectionLabel("Składniki w szkicu (${resolved.size})")
            var openLine by rememberSaveable { mutableIntStateOf(-1) }
            resolved.forEach { l ->
                ReviewLine(
                    l, expanded = openLine == l.index, onToggle = { openLine = if (openLine == l.index) -1 else l.index }, busy = ui.busy,
                    onAmount = { g -> scope.launch { c.setAmount(l.index, g, null) } },
                    onChangeProduct = { onChangeProduct(l) }, fromSpeech = l.index in speech,
                    onConfirmDeviation = { l.product?.let { p -> scope.launch { c.confirmProduct(p.id) } } }
                )
            }
            BioButton("Dodaj kolejny składnik", c::closeReview, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            if (lines.isNotEmpty()) BioButton("Odrzuć szkic", { scope.launch { c.requestNewDraft() } }, kind = BioButtonKind.GHOST, enabled = !ui.busy)
            if (ui.undoDraftItems != null) BioButton("Cofnij wyczyszczenie szkicu", { scope.launch { c.undoNewDraft() } }, kind = BioButtonKind.OUTLINED)
            if (ui.canUndo) BioButton("Cofnij ostatni zapis", { scope.launch { c.undoLastMeal() } }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED)
            BioButton(if (showDish) "Ukryj zapis jako danie" else "Zapisz jako danie…", { showDish = !showDish }, kind = BioButtonKind.GHOST)
            if (showDish) {
                OutlinedTextField(value = ui.dishNameText, onValueChange = c::setDishName, label = { Text("Nazwa dania (do zapisania)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                BioButton("Zapisz jako danie", { scope.launch { c.requestSaveDish() } }, Modifier.fillMaxWidth(), kind = BioButtonKind.OUTLINED, enabled = ui.canSaveDish)
            }
            ui.confirm?.takeIf { it.pending !is com.bioos.domain.kitchen.PendingAction.SaveMeal }?.let { req ->      // potwierdzenie zapisu DANIA zostaje; posiłek = jedno stuknięcie „Zapisz”
                BioCard(tone = BioTone.OK) {
                    Text(req.text, fontSize = 14.sp, color = BioTokens.Text)
                    BioChipRow(Modifier.padding(top = 8.dp)) {
                        BioChip("Potwierdź zapis", { scope.launch { c.confirm() } }, tone = BioTone.OK)
                        BioChip("Anuluj", { scope.launch { c.dismissConfirm() } }, tone = BioTone.NEUTRAL)
                    }
                }
            }
        }
        ReviewBottomBar(
            unresolved = unresolved, portionKcal = entry?.kcal, canSaveMeal = ui.canSaveMeal && entry != null, partial = ev?.partial == true,
            onSave = { scope.launch { c.saveMealOneTap() } }
        )
        }
    }
}

/** Etykieta przycisku zapisu: „Zapisz” albo powód blokady („Rozstrzygnij 3 pozycje, aby zapisać”). */
fun saveLabel(unresolved: Int): String = if (unresolved <= 0) "Zapisz" else
    "Rozstrzygnij $unresolved ${if (unresolved == 1) "pozycję" else if (unresolved % 10 in 2..4 && unresolved % 100 !in 12..14) "pozycje" else "pozycji"}, aby zapisać"

@Composable
fun ReviewBottomBar(unresolved: Int, portionKcal: Int?, canSaveMeal: Boolean, partial: Boolean, onSave: () -> Unit) {
    BioBottomActionBar(solid = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (unresolved > 0) "! ${saveLabel(unresolved)}" else if (partial) "! Suma częściowa" else "Do dziennika",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (partial || unresolved > 0) BioTokens.Warn else BioTokens.TextSecondary)
            Text(portionKcal?.let { "$it kcal" } ?: "—", Modifier.testTag("review_portion_kcal"), style = MaterialTheme.typography.titleMedium, color = BioTokens.Text)
        }
        val enabled = canSaveMeal && unresolved == 0 && !partial
        BioButton("Zapisz do dziennika diety", onSave, Modifier.fillMaxWidth().padding(top = 6.dp).testTag("save_button"),
            enabled = enabled, height = BioTokens.ActionHeight, icon = if (enabled) Icons.Outlined.Check else Icons.Outlined.Lock)
    }
}

private fun kitchenSource(source: String): String = when (source) {
    ProductSource.OFF, ProductSource.USDA, ProductSource.CIQUAL -> source
    ProductSource.MATVARE -> "Matvaretabellen"
    else -> ProductSource.label(source)
}

/**
 * Pozycja w sekcji „Dodane” przeglądu przed zapisem: dotknięcie rozwija edycję — „Zmień produkt” (wspólny pasek wyboru, ta sama pozycja) i pole ilości z jednostkami
 * (200 ml, 1 łyżka, 150 g); po zmianie kcal pozycji i suma przeliczają się od razu (stan szkicu jest jednym źródłem). Pozycja z niepotwierdzonym odchyleniem pokazuje ostrzeżenie zamiast kcal.
 */
@Composable
fun ReviewLine(l: DraftLine, expanded: Boolean, onToggle: () -> Unit, onAmount: (Double) -> Unit, onChangeProduct: () -> Unit,
               busy: Boolean = false, fromSpeech: Boolean = false, onConfirmDeviation: (() -> Unit)? = null) {
    val p = l.product ?: return
    val f = l.grams / 100.0; val n = p.nutrients
    BioCard(tone = if (l.deviation != null || l.excludedBy != null) BioTone.WARN else BioTone.NEUTRAL) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("review_line_${l.index}").clickable(onClickLabel = "Edycja składnika", onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.displayName, style = MaterialTheme.typography.titleMedium, color = BioTokens.Text)
                Text(kitchenSource(p.source), style = MaterialTheme.typography.labelSmall,
                    color = if (p.source == ProductSource.OFF) BioTokens.DataBlue else BioTokens.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${fmt(l.grams)} g", style = MaterialTheme.typography.bodyMedium)
                    if (l.deviation == null) Text("${fmt(n.kcal * f)} kcal", Modifier.testTag("review_kcal_${l.index}"), style = MaterialTheme.typography.bodyMedium)
                }
                if (l.deviation == null) Text("B ${fmt(n.proteinG * f)} g · T ${fmt(n.fatG * f)} g · W ${fmt(n.carbsG * f)} g", style = MaterialTheme.typography.bodySmall, color = BioTokens.TextSecondary)
                l.deviation?.let { Text("! ${it.message} · poza sumą do potwierdzenia", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn) }
                l.excludedBy?.let { Text("! Wykluczenie: ${it.term}", style = MaterialTheme.typography.bodySmall, color = BioTokens.Warn) }
                if (p.isUnconfirmedAiEstimate) EstimateMark()
                if (fromSpeech) SpeechMark()
            }
            Icon(Icons.Outlined.Edit, null, Modifier.size(20.dp), tint = BioTokens.TextSecondary)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            com.bioos.ui.common.AmountField(
                p, l.name, onAmount, Modifier.fillMaxWidth(), tag = "review_amount_${l.index}", label = "Zmień ilość (obecnie ${fmt(l.grams)} g)",
                button = { enabled, click, t -> BioButton(t, click, enabled = enabled && !busy) }
            )
            BioChipRow { BioChip("Zmień produkt", onChangeProduct, tone = BioTone.NEUTRAL, enabled = !busy) }
            if (l.deviation != null && onConfirmDeviation != null) BioButton("Potwierdzone z opakowaniem", onConfirmDeviation, kind = BioButtonKind.OUTLINED, enabled = !busy)
        }
    }
}
