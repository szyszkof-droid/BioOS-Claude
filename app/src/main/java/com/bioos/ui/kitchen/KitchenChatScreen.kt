package com.bioos.ui.kitchen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Public
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import com.bioos.data.kitchen.ChatUiState
import com.bioos.data.kitchen.ErrorKind
import com.bioos.data.kitchen.KitchenChatController
import com.bioos.data.kitchen.KitchenListController
import com.bioos.data.kitchen.NoticeLevel
import com.bioos.data.kitchen.Question
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.DraftEvaluation
import com.bioos.ui.permissions.Perms
import com.bioos.ui.permissions.rememberPermissionGate
import com.bioos.ui.products.BarcodeScanner
import kotlinx.coroutines.launch
import java.util.Locale

private const val CODE_MARKER = "Z aplikacji:"

private fun fmt(v: Double): String = if (Math.abs(v - Math.round(v)) < 0.05) Math.round(v).toString() else String.format(Locale.forLanguageTag("pl-PL"), "%.1f", v)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KitchenChatScreen(c: KitchenChatController, list: KitchenListController, onBack: () -> Unit, navigate: (String) -> Unit) {
    val ui by c.state.collectAsState()
    val scope = rememberCoroutineScope()
    // wspólny pasek wyboru produktu („Zmień produkt” przy linii szkicu): linia i tekst przeżywają obrót ekranu, okno uprawnień i powrót z aparatu
    var pickLine by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(-1) }
    var pickName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var pickQuery by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val picker = remember(c) { com.bioos.data.products.ProductPickerController(c.catalog, scope) }
    androidx.compose.runtime.LaunchedEffect(c) { if (pickLine >= 0 && !picker.state.value.open) picker.open(pickName, pickQuery) }
    var showWarning by remember { mutableStateOf(list.needsAiWarning()) }
    var showInfo by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    val scroll = rememberScrollState()
    var draftTopPx by remember { mutableIntStateOf(0) }
    var viewportPx by remember { mutableIntStateOf(0) }
    val cameraGate = rememberPermissionGate(Perms.camera(), "Bez zgody na aparat nie zeskanuję kodu — możesz dodać produkt w Produktach.") { c.notify(it, NoticeLevel.ERROR) }

    val voice = rememberVoiceUi(c)
    voice.consent()

    LaunchedEffect(Unit) { c.refresh() }
    LaunchedEffect(ui.messages.size, ui.busy, ui.questions.size, ui.notices.size, ui.scanPrompt) {
        // po nowej wiadomości dół czatu jest widoczny (szkic leży tuż pod nim, wystarczy przewinąć)
        if (draftTopPx > 0) scroll.animateScrollTo((draftTopPx - viewportPx).coerceAtLeast(0))
    }

    if (showWarning || showInfo) {
        AlertDialog(
            onDismissRequest = { if (!showWarning) showInfo = false },
            title = { Text("Co trafia do dostawcy AI") },
            text = { Text(AI_WARNING + "\n\n" + VOICE_INFO + "\n\n" + INTERNET_INFO) },
            confirmButton = { TextButton(onClick = { if (showWarning) { list.acknowledgeAiWarning(); showWarning = false }; showInfo = false }) { Text("Rozumiem") } }
        )
    }

    if (ui.askOnline) com.bioos.ui.products.OnlineSearchConsentDialog(
        onYes = { scope.launch { c.setOnline(true) } }, onNo = { scope.launch { c.setOnline(false) } }, onDismiss = c::dismissAskOnline
    )

    if (scanning) {
        BackHandler { scanning = false }
        BarcodeScanner(onCode = { code -> scanning = false; scope.launch { c.onScanned(code) } }, onClose = { scanning = false })
        return
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // ---------- nagłówek (jeden wąski wiersz; nic nie jest ucinane: tytuł skraca się z wielokropkiem) ----------
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wróć do listy rozmów") }
            Column(Modifier.weight(1f)) {
                Text(ui.title.ifBlank { "Rozmowa" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Dane idą do dostawcy AI (i)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // przełącznik szukania w internecie: ikona + krótki napis; wyjaśnienie („wysyłana tylko nazwa produktu”) w oknie informacji (i)
            Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Internet", style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(start = 2.dp, end = 4.dp))
            Switch(checked = ui.onlineEnabled == true, onCheckedChange = { scope.launch { c.setOnline(it) } })
            IconButton(onClick = { showInfo = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Info, contentDescription = "Co jest wysyłane do AI i do internetu") }
        }

        // ---------- JEDEN przewijany ekran: czat (min. ok. 3/4 widocznej wysokości) + pod nim „Szkic dania” ----------
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewportPx = it.height }) {
            val chatMin = (maxHeight * 0.75f).coerceAtLeast(240.dp)
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Column(Modifier.fillMaxWidth().heightIn(min = chatMin).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.messages.isEmpty() && !ui.busy) Text("Napisz, co dodajesz, np. „200 g serka wiejskiego Piątnica, 2 jajka”. Pominięte zostają tylko rozmowy i komentarze (z widocznym powodem).", style = MaterialTheme.typography.bodyMedium)
                    ui.messages.forEach { m -> key(m.id) { MessageBubble(m) } }
                    ui.proposal?.let { ProposalCard(ui, c, scope) }
                    if (ui.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(ui.busyLabel.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = c::cancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
                        }
                    }
                    ui.error?.let { e ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(e.message, color = MaterialTheme.colorScheme.onErrorContainer)
                                var showDetails by remember(e) { mutableStateOf(false) }
                                val errClipboard = LocalClipboardManager.current
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (e.kind == ErrorKind.CONFIG) Button(onClick = { navigate("settings") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Przejdź do Ustawień") }
                                    if (ui.canRetry && e.kind != ErrorKind.CONFIG) Button(onClick = c::retry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ponów") }
                                    if (!e.details.isNullOrBlank()) TextButton(onClick = { showDetails = !showDetails }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (showDetails) "Ukryj szczegóły" else "Szczegóły") }
                                }
                                if (showDetails && !e.details.isNullOrBlank()) {
                                    Text(e.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                                    TextButton(onClick = { errClipboard.setText(AnnotatedString(e.details)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Kopiuj szczegóły") }
                                }
                            }
                        }
                    }
                    ui.notices.forEach { n ->
                        Text(
                            n.text, style = MaterialTheme.typography.bodySmall,
                            color = when (n.level) {
                                NoticeLevel.ERROR -> MaterialTheme.colorScheme.error
                                NoticeLevel.WARN -> MaterialTheme.colorScheme.tertiary
                                NoticeLevel.OK -> MaterialTheme.colorScheme.primary
                                NoticeLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    if (ui.canRetry && ui.error == null && !ui.busy && ui.notices.any { "Anulowano" in it.text }) {
                        Button(onClick = c::retry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ponów ostatnią wiadomość") }
                    }
                    ui.searchPanel?.let { p -> SearchResultsCard(p, c, scope) }
                    if (ui.offline) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                        Text("Tryb offline: proste reguły (bez AI) — rozpoznawana jest tylko lista składników z ilościami względem Twoich baz.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(10.dp))
                    }
                    ui.voiceReview?.let { VoiceReviewCard(it, c, scope) }
                    ui.evaluation?.missingAmount?.takeIf { it.isNotEmpty() }?.let { AmountCard(it, c, scope) }
                    if (ui.missing.isNotEmpty()) MissingCard(ui, c, scope, navigate, onScanLine = { l -> c.scanForLine(l.index, l.name); cameraGate { scanning = true } })
                    ui.questions.forEach { q -> QuestionCard(q, c, scope, navigate, onScan = { cameraGate { scanning = true } }) }
                    ui.scanPrompt?.let { p -> ScanPromptCard(p, c, scope, navigate) }
                    RawResponseSection(ui, c)
                }
                Box(Modifier.onGloballyPositioned { draftTopPx = it.positionInParent().y.toInt() }) { DraftPanel(ui, c, scope, navigate, editingLine = pickLine, onChangeProduct = { l -> pickLine = l.index; pickName = l.name; pickQuery = ""; picker.open(l.name, "") }) }
            }
        }

        // ---------- wąski pasek podsumowania szkicu: stuknięcie przewija do szkicu ----------
        ui.summaryBar?.let { bar ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { scope.launch { scroll.animateScrollTo(draftTopPx) } }
            ) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        bar.text(), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        color = if (bar.aiEstimates > 0 || bar.missing > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Przewiń do szkicu")
                }
            }
        }

        // ---------- prośba o potwierdzenie (od modelu albo z przycisku) ----------
        ui.confirm?.let { req ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(req.text, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { scope.launch { c.confirm() } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Potwierdź zapis") }
                        OutlinedButton(onClick = { scope.launch { c.dismissConfirm() } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
                    }
                }
            }
        }

        // ---------- pole wiadomości: przypięte do dołu ekranu (imePadding na całej kolumnie) ----------
        if (pickLine >= 0) androidx.activity.compose.BackHandler { picker.close(); pickLine = -1; pickQuery = "" }
        if (pickLine >= 0) com.bioos.ui.products.ProductPickerBar(
            controller = picker, repo = null, query = pickQuery, onQueryChange = { pickQuery = it },
            onPicked = { p ->
                val line = ui.evaluation?.lines?.firstOrNull { it.index == pickLine }
                val idx = pickLine; val nm = pickName
                pickLine = -1; pickQuery = ""
                scope.launch { c.replaceProduct(idx, nm, line?.product != null, p) }
            },
            onClose = { picker.close(); pickLine = -1; pickQuery = "" },
            onScan = { c.scanForLine(pickLine, pickName); cameraGate { scanning = true } },
            onPhotos = { navigate("products:photos:$pickName") },
            onNew = { navigate("products:newname:${pickQuery.ifBlank { pickName }}") }
        )
        VoiceIndicator(voice)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), enabled = !ui.busy, maxLines = 4,
                placeholder = { Text("Napisz lub powiedz, co dodajesz…") }
            )
            VoiceMicButton(voice, enabled = !ui.busy)
            IconButton(onClick = { cameraGate { scanning = true } }, enabled = !ui.busy, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.QrCodeScanner, contentDescription = "Skanuj kod kreskowy") }
            IconButton(onClick = { val t = input.trim(); if (t.isNotEmpty()) { c.send(t); input = "" } }, enabled = !ui.busy && input.isNotBlank(), modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Wyślij")
            }
        }
    }
}

private const val VOICE_INFO = "Mikrofon (przycisk „Mów”) działa tylko po dotknięciu: nagranie wypowiedzi idzie do dostawcy rozpoznawania mowy z Ustawień → Głos (Gemini albo Groq), " +
    "nie jest zapisywane w telefonie, a w rozmowie zostaje sam transkrypt."

private const val INTERNET_INFO = "Przełącznik „Internet”: gdy produktu nie ma w Twoich bazach ani w polskiej bazie, asystent może poszukać go w Open Food Facts. " +
    "Wysyłana jest tylko NAZWA produktu (bez Twoich danych, kodów i dziennika). Wyniki są zapisywane jako „do potwierdzenia”."

private const val AI_WARNING = "Wiadomości, które tu piszesz, oraz bieżąca lista składników szkicu (nazwy i gramy, BEZ wartości odżywczych) są wysyłane " +
    "do dostawcy AI wybranego w Ustawieniach, z Twoim kluczem API. Zasady przetwarzania zależą od dostawcy — sprawdź jego warunki. " +
    "Dźwięk nie jest nagrywany ani wysyłany (to czat tekstowy). Liczby kcal i makro zawsze liczy aplikacja z Twojej bazy produktów, nie model. " +
    "Do dziennika nic nie trafia bez Twojego potwierdzenia."

@Composable
internal fun MessageBubble(m: ChatMessage) {
    if (m.role == ChatRole.USER) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth(0.85f)) {
                Text(m.text, Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    // odpowiedź asystenta = tekst modelu + raport z kodu (to drugie wyróżniamy, bo liczy je aplikacja)
    val i = m.text.indexOf(CODE_MARKER)
    val model = if (i >= 0) m.text.substring(0, i).trim() else m.text
    val code = if (i >= 0) m.text.substring(i) else ""
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (model.isNotBlank()) Card(Modifier.fillMaxWidth(0.92f)) { Text(model, Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium) }
        if (code.isNotBlank()) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Text("Z aplikacji (liczy kod, nie model)", style = MaterialTheme.typography.labelSmall)
                Text(code, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Kandydat na karcie wyboru: nazwa, marka, kcal/100 g i źródło (własny, baza startowa, baza PL, internet). */
private fun candidateLabel(p: com.bioos.domain.products.ProductData): String =
    "${p.displayName} — ${fmt(p.nutrients.kcal)} kcal/100 g • ${com.bioos.domain.products.ProductSource.label(p.source)}" + (com.bioos.domain.products.UsdaSourceInfo.description(p)?.let { " ($it)" } ?: "") + com.bioos.domain.products.DataQuality.suffix(p)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionCard(q: Question, c: KitchenChatController, scope: kotlinx.coroutines.CoroutineScope, navigate: (String) -> Unit, onScan: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(q.text, style = MaterialTheme.typography.bodyMedium)
            when (q) {
                is Question.Alternatives -> q.alternatives.forEach { p ->
                    OutlinedButton(onClick = { scope.launch { c.swapAlternative(q, p) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Zamień na: " + candidateLabel(p)) }
                }
                is Question.Choose -> q.candidates.forEach { p ->
                    Button(onClick = { scope.launch { c.choose(q, p) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(candidateLabel(p)) }
                }
                is Question.ChooseOnline -> {
                    q.candidates.forEach { p ->
                        val n = p.nutrients
                        Button(onClick = { scope.launch { c.chooseOnline(q, p) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(candidateLabel(p))
                        }
                    }
                    Text(q.attribution, style = MaterialTheme.typography.labelSmall)
                }
                is Question.BrandOnly -> {
                    var name by remember(q) { mutableStateOf("") }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        q.suggestions.forEach { sug -> OutlinedButton(onClick = { scope.launch { c.answerBrand(q, sug) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(sug) } }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nazwa produktu (marka ${q.brand})") }, singleLine = true, modifier = Modifier.weight(1f))
                        Button(onClick = { scope.launch { c.answerBrand(q, name) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj") }
                    }
                }
                is Question.PieceWeight -> {
                    var grams by remember(q) { mutableStateOf("") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = grams, onValueChange = { grams = it }, label = { Text("Waga 1 szt. (g)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { scope.launch { c.answerPieceWeight(q, grams) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zapisz i dodaj") }
                    }
                }
                is Question.Unknown -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onScan, modifier = Modifier.heightIn(min = 48.dp)) { Text("Skanuj kod") }
                    OutlinedButton(onClick = { navigate("products") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Produkty") }
                }
            }
        }
    }
}

/** Jedna karta dla wszystkich brakujących produktów (zamiast osobnego komunikatu przy każdym): lista + akcje Szukaj w internecie / Skanuj / Dodaj ręcznie / Pomiń. */
@Composable
private fun MissingCard(
    ui: ChatUiState, c: KitchenChatController, scope: kotlinx.coroutines.CoroutineScope, navigate: (String) -> Unit,
    onScanLine: (com.bioos.domain.kitchen.DraftLine) -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Nie znaleziono produktów (${ui.missing.size})", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
            // najpierw co sprawdzono, dopiero potem akcje (skan, ręcznie, pomiń)
            Text(
                (if (ui.checkedSources.isNotEmpty()) "Szukano w: ${ui.checkedSources.joinToString()}." else "Szukano w Twoich produktach i bazie startowej.") +
                    (if (ui.onlineEnabled != true) " Szukanie w internecie jest wyłączone (przełącznik „Internet” u góry)." else "") +
                    " Nic nie pasuje, więc składniki nie mają wartości odżywczych, a zapis jest zablokowany.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer
            )
            ui.missing.forEach { l ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${l.index}. ${l.name} — ${fmt(l.grams)} g", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = { onScanLine(l) }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Skanuj") }
                        TextButton(onClick = { navigate("products:photos:${l.name}") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ze zdjęć") }
                        TextButton(onClick = { navigate("products:newname:${l.name}") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj ręcznie") }
                        TextButton(onClick = { scope.launch { c.removeIngredient(l.index) } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Pomiń") }
                    }
                }
            }
            Button(onClick = { scope.launch { c.searchMissing() } }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(
                    when (ui.onlineEnabled) {
                        true -> "Szukaj ponownie (baza PL, internet, szacunek AI)"
                        false -> "Szukaj ponownie (baza PL i szacunek AI)"
                        null -> "Szukaj (zapytam o zgodę na internet)"
                    }
                )
            }
            Text("Wyszukiwanie wysyła tylko nazwy produktów do Open Food Facts. Wyniki zapisuję jako DO POTWIERDZENIA.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

/** Wyniki wyszukiwania: lista tworzona kodem (marka, nazwa, kcal/100 g, źródło, „Dodaj”), z paginacją. */
@Composable
private fun SearchResultsCard(p: com.bioos.data.kitchen.SearchPanel, c: KitchenChatController, scope: kotlinx.coroutines.CoroutineScope) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.title, style = MaterialTheme.typography.titleSmall)
            p.visible.forEach { item ->
                val prod = item.product
                var adding by remember(prod.barcode, prod.id, prod.name) { mutableStateOf(false) }
                var grams by remember(prod.barcode, prod.id, prod.name) { mutableStateOf("") }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(prod.displayName, style = MaterialTheme.typography.bodyMedium)
                    Text("${fmt(prod.nutrients.kcal)} kcal/100 g • ${item.originLabel}" + (if (!prod.confirmed) " • do potwierdzenia" else "") + com.bioos.domain.products.DataQuality.suffix(prod), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!adding) OutlinedButton(onClick = { adding = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj") }
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = grams, onValueChange = { grams = it }, label = { Text("Ilość (g)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                        Button(onClick = { scope.launch { c.addFromSearch(prod, grams) }; adding = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj do szkicu") }
                    }
                }
            }
            if (p.hasMore) OutlinedButton(onClick = c::showMoreResults, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Pokaż więcej (${p.visible.size} z ${p.items.size})") }
            TextButton(onClick = c::closeResults, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zamknij listę") }
        }
    }
}

@Composable
private fun ScanPromptCard(p: com.bioos.data.kitchen.ScanPrompt, c: KitchenChatController, scope: kotlinx.coroutines.CoroutineScope, navigate: (String) -> Unit) {
    var grams by remember(p) { mutableStateOf("") }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.note, style = MaterialTheme.typography.bodyMedium)
            Text(if (p.product != null) "Ile gramów dodać do szkicu?" else "Ile gramów dodać do szkicu jako NIEZNANY składnik? (zapis dania zostanie zablokowany, dopóki nie uzupełnisz produktu)", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = grams, onValueChange = { grams = it }, label = { Text("Ilość (g)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
            )
            com.bioos.ui.common.ButtonRow {
                Button(onClick = { scope.launch { c.confirmScan(grams) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj do szkicu") }
                if (p.product == null) OutlinedButton(onClick = { navigate("products:new:${p.barcode}") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dodaj z etykiety") }
                TextButton(onClick = c::dismissScan, modifier = Modifier.heightIn(min = 48.dp)) { Text("Anuluj") }
            }
        }
    }
}

@Composable
private fun RawResponseSection(ui: ChatUiState, c: KitchenChatController) {
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = ui.showRaw, onCheckedChange = c::setShowRaw)
            Text("  Pokaż surową odpowiedź modelu", style = MaterialTheme.typography.bodySmall)
        }
        if (ui.showRaw) {
            if (ui.rawResponses.isEmpty()) Text("Brak odpowiedzi do pokazania (najpierw wyślij wiadomość).", style = MaterialTheme.typography.bodySmall)
            ui.rawResponses.forEachIndexed { i, raw ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("Odpowiedź modelu #${i + 1} (surowa)", style = MaterialTheme.typography.labelSmall)
                        SelectionContainer { Text(raw, style = MaterialTheme.typography.bodySmall) }
                        TextButton(onClick = { clipboard.setText(AnnotatedString(raw)) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Kopiuj do schowka") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftPanel(ui: ChatUiState, c: KitchenChatController, scope: kotlinx.coroutines.CoroutineScope, navigate: (String) -> Unit, editingLine: Int = -1, onChangeProduct: (com.bioos.domain.kitchen.DraftLine) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Szkic dania", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (ui.evaluation?.lines?.isNotEmpty() == true) TextButton(onClick = { if (ui.showReview) c.closeReview() else c.openReview() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (ui.pendingOpen > 0) "Koniec / podsumuj (${ui.pendingOpen})" else "Koniec / podsumuj")
                }
                TextButton(onClick = { scope.launch { c.newDraft() } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Nowy szkic") }
            }
            // tryb dopytywania: „na koniec” (domyślny) albo „na bieżąco”
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Pytania: ${if (ui.askMode == com.bioos.domain.kitchen.AskMode.END) "na koniec" else "na bieżąco"}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { c.setAskMode(if (ui.askMode == com.bioos.domain.kitchen.AskMode.END) com.bioos.domain.kitchen.AskMode.NOW else com.bioos.domain.kitchen.AskMode.END) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (ui.askMode == com.bioos.domain.kitchen.AskMode.END) "Zmień na „na bieżąco”" else "Zmień na „na koniec”")
                }
            }
            if (ui.showReview) PendingReview(
                items = ui.pending, label = { candidateLabel(it) },
                onResolve = { item, p -> scope.launch { c.resolvePending(item.id, p) } },
                onAmount = { item, g -> scope.launch { c.setAmount(item.id, g, null) } },
                onSkip = { item -> scope.launch { c.skipPending(item.id) } },
                onRestore = { item -> scope.launch { c.restorePending(item.id) } },
                onRemove = { item -> scope.launch { c.removeIngredient(item.id) } },
                onRemoveSkipped = { scope.launch { c.removeSkipped() } },
                onClose = { c.closeReview() }
            )
            val ev = ui.evaluation
            if (ev == null || ev.lines.isEmpty()) {
                Text("Szkic jest pusty — napisz, co dodajesz.", style = MaterialTheme.typography.bodySmall)
            } else {
                ev.lines.forEach { l ->
                    // „Zmień produkt”: edytowana linia ma ramkę i etykietę, pozostałe są przygaszone
                    val editing = editingLine == l.index
                    Row(
                        Modifier.then(if (editing) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium).padding(6.dp) else if (editingLine >= 0) Modifier.alpha(0.45f) else Modifier),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (editing) Text("Edytujesz: ${l.product?.displayName ?: l.name}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text("${l.index}. ${l.product?.displayName ?: l.name} — ${fmt(l.grams)} g", style = MaterialTheme.typography.bodyMedium)
                            if (l.product != null) Text(com.bioos.domain.micro.MicroProfile.summary(l.product), style = MaterialTheme.typography.labelSmall, color = if (com.bioos.domain.micro.MicroProfile.aiCount(l.product) > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (l.product != null) com.bioos.domain.products.UsdaSourceInfo.text(l.product)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if (l.product?.pieceWeightAi == true) {
                                var fix by remember(l.product.id) { mutableStateOf(false) }
                                var gramsText by remember(l.product.id) { mutableStateOf("") }
                                Text("Waga sztuki: ok. ${fmt(l.product.pieceWeightG ?: 0.0)} g/szt (szacunek AI) !", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                if (!fix) Row {
                                    TextButton(onClick = { scope.launch { c.setPieceWeight(l.product.id, null) } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Potwierdź wagę") }
                                    TextButton(onClick = { fix = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Popraw wagę") }
                                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(value = gramsText, onValueChange = { gramsText = it }, label = { Text("g/szt") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                                    Button(onClick = { scope.launch { c.setPieceWeight(l.product.id, gramsText) }; fix = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zapisz") }
                                }
                            }
                            TextButton(onClick = { onChangeProduct(l) }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Zmień produkt") }
                            if (l.product != null) TextButton(onClick = { scope.launch { if (ui.variants?.lineIndex == l.index) c.closeVariants() else c.openVariants(l.index) } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (ui.variants?.lineIndex == l.index) "Zamknij warianty" else "Inny wariant") }
                            ui.variants?.takeIf { it.lineIndex == l.index }?.let { v ->
                                // pusta lista = jedno krótkie zdanie (bez wyliczania źródeł); „Zmień produkt” zostaje jedyną akcją
                                if (v.items.isEmpty() && v.categoryItems.isEmpty()) Text("Brak wariantów w grupie tego produktu.", style = MaterialTheme.typography.labelSmall)
                                v.items.forEach { it2 ->
                                    OutlinedButton(onClick = { scope.launch { c.swapVariant(it2) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(candidateLabel(it2)) }
                                }
                                if (v.categoryItems.isNotEmpty()) {
                                    Text("Inne produkty z kategorii „${v.category}”:", style = MaterialTheme.typography.labelSmall)
                                    v.categoryItems.forEach { it2 ->
                                        OutlinedButton(onClick = { scope.launch { c.swapVariant(it2) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(candidateLabel(it2)) }
                                    }
                                }
                            }
                            if (!l.known) {
                                val options = ui.choiceCount(l.name)
                                if (options != null) Text("do wyboru ($options opcji) — wybierz produkt na karcie w czacie", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                else Text("NIEZNANY PRODUKT — bez wartości odżywczych (zeskanuj kod albo dodaj z etykiety)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                            if (l.product != null && l.product.isUnconfirmedAiEstimate) {
                                Text("! szacunek AI — możliwy błąd (wartości na 100 g oszacowane przez AI, nie z bazy)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                Row {
                                    TextButton(onClick = { scope.launch { c.confirmProduct(l.product.id) } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Potwierdź") }
                                    TextButton(onClick = { navigate("products:edit:${l.product.id}") }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Popraw") }
                                }
                            } else if (l.product != null && !l.product.confirmed) {
                                Text("do potwierdzenia — dane ${com.bioos.domain.products.ProductSource.label(l.product.source)} (niesprawdzone z opakowaniem)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                TextButton(onClick = { scope.launch { c.confirmProduct(l.product.id) } }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("Potwierdzone z opakowaniem") }
                            }
                            l.excludedBy?.let { Text("wykluczony (${it.kind}: ${it.term})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                        }
                        IconButton(onClick = { scope.launch { c.removeIngredient(l.index) } }, enabled = !ui.busy, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Close, contentDescription = "Usuń składnik ${l.name}") }
                    }
                }
                Totals(ev)
            }

            // ---------- przepis: kroki obok składników i różnica względem oryginału ----------
            RecipeWorkPanel(ui, c, scope)

            // ---------- zapis ----------
            Text("Typ posiłku", style = MaterialTheme.typography.labelMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MealType.entries.forEach { t -> FilterChip(selected = ui.mealType == t, onClick = { c.setMealType(t) }, label = { Text(t.label) }) }
            }
            OutlinedTextField(
                value = ui.eatenGramsText, onValueChange = c::setEatenGrams, label = { Text("Zjedzone (g) — puste = całe danie") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
            )
            val savedNow = ui.saved?.takeIf { it.matchesDraft }
            if (savedNow != null) Text("Zapisano jako ${savedNow.info.mealType.label} ✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
            Button(onClick = { scope.launch { c.requestSaveMeal() } }, enabled = ui.canSaveMeal, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Zapisz do dziennika") }
            if (ui.canUndo) OutlinedButton(onClick = { scope.launch { c.undoLastMeal() } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cofnij ostatni zapis") }
            OutlinedTextField(value = ui.dishNameText, onValueChange = c::setDishName, label = { Text("Nazwa dania (do zapisania)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { scope.launch { c.requestSaveDish() } }, enabled = ui.canSaveDish, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Zapisz jako danie") }
            if (!ui.canSaveMeal && ev != null && ev.lines.isNotEmpty() && !ev.savable) {
                Text(
                    when {
                        ev.excluded.isNotEmpty() -> "Zapis zablokowany: w szkicu jest produkt z listy wykluczeń."
                        ev.partial -> "Zapis zablokowany: są nieznane produkty (${ev.unknownNames.joinToString()})."
                        else -> "Zapis zablokowany: ${ev.errors.joinToString(" ")}"
                    },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun Totals(ev: DraftEvaluation) {
    val calc = ev.calculation ?: return
    val m = calc.totals.macros
    val per100 = calc.per100g.macros
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            (if (ev.partial) "Razem (częściowo, bez nieznanych): " else "Razem: ") + "${fmt(m.kcal)} kcal • B ${fmt(m.proteinG)} g • T ${fmt(m.fatG)} g • W ${fmt(m.carbsG)} g",
            style = MaterialTheme.typography.bodyMedium
        )
        if (ev.aiEstimateNames.isNotEmpty()) Text("Zawiera szacunki AI ! (${ev.aiEstimateNames.joinToString()}) — liczby orientacyjne, możliwy błąd.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        else if (!calc.allProductsConfirmed) Text("W sumie są produkty DO POTWIERDZENIA (dane z internetu) — liczby orientacyjne, dopóki ich nie sprawdzisz z opakowaniem.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        Text("Na 100 g: ${fmt(per100.kcal)} kcal • waga ${fmt(calc.weightG)} g" + if (calc.weightApproximate) " (przybliżona)" else "", style = MaterialTheme.typography.bodySmall)
        val fiber = calc.totals.micros.fiberG
        Text("Błonnik: ${fmt(fiber.value)} g" + if (!fiber.complete) " (niekompletny)" else "", style = MaterialTheme.typography.bodySmall)
        if (ev.microIncomplete) Text("Mikro niekompletne — część produktów nie ma tych wartości (brak ≠ zero).", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        Text("Liczby wylicza aplikacja z bazy produktów.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
