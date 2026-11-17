package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.DraftEvaluation
import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.PendingAction
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SavedMealState
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Szukanie kodu kreskowego: najpierw baza użytkownika, potem Open Food Facts (to samo co ekran Produkty — [com.bioos.data.products.ProductRepository]). */
fun interface BarcodeLookup {
    suspend fun lookup(code: String): LookupResult
}

/** Pytanie asystenta wymagające odpowiedzi użytkownika (przyciski/pole liczbowe zamiast pisania). */
sealed class Question {
    abstract val text: String
    /** Wieloznaczne trafienie: wybór konkretnego produktu. */
    data class Choose(val call: ToolCall, val candidates: List<ProductData>, override val text: String) : Question()
    /** Brak wagi jednej sztuki — pole liczbowe; po odpowiedzi waga trafia do produktu, a składnik jest dodawany. */
    data class PieceWeight(val call: ToolCall, val product: ProductData, override val text: String) : Question()
    /**
     * Kandydaci z internetu (Open Food Facts, DO POTWIERDZENIA): wybór zapisuje produkt w bazie i dodaje go do szkicu.
     * [lineIndex] != null — przypisanie do istniejącego nieznanego składnika; w przeciwnym razie dodanie [call].
     */
    data class ChooseOnline(
        val lineIndex: Int?, val call: ToolCall?, val name: String, val candidates: List<ProductData>, val attribution: String, override val text: String
    ) : Question()
    /** Produkt nieznany: skrót do skanera i do ekranu Produkty. */
    data class Unknown(val name: String, override val text: String) : Question()
}

enum class NoticeLevel { INFO, OK, WARN, ERROR }
data class Notice(val text: String, val level: NoticeLevel)

/** [details]: surowy błąd od dostawcy (UI: przycisk „Szczegóły” z kopiowaniem); null, gdy nie ma czego pokazać. */
data class ChatError(val kind: ErrorKind, val message: String, val details: String? = null)

/** Prośba o potwierdzenie zapisu (od modelu albo z przycisku) — opis liczy kod. */
data class ConfirmRequest(val pending: PendingAction, val text: String)

/** Wynik skanu: [product] != null = znaleziony (pytamy o ilość); null = nieznany kod (oznaczamy „nieznany”, proponujemy etykietę). */
data class ScanPrompt(val barcode: String, val product: ProductData?, val note: String)

data class ChatUiState(
    val conversationId: Long,
    val title: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val draft: KitchenDraft = KitchenDraft(),
    val evaluation: DraftEvaluation? = null,
    val busy: Boolean = false,
    val busyLabel: String? = null,
    val error: ChatError? = null,
    /** Wiadomość użytkownika bez odpowiedzi (po błędzie lub anulowaniu) — można ponowić. */
    val canRetry: Boolean = false,
    val notices: List<Notice> = emptyList(),
    val lastActions: List<ActionLine> = emptyList(),
    val lastIgnored: List<String> = emptyList(),
    val questions: List<Question> = emptyList(),
    val scanPrompt: ScanPrompt? = null,
    val confirm: ConfirmRequest? = null,
    val mealType: MealType = MealType.LUNCH,
    val eatenGramsText: String = "",
    val dishNameText: String = "",
    val saved: SavedMealState? = null,
    val showRaw: Boolean = false,
    val rawResponses: List<String> = emptyList(),
    /** Przełącznik wyszukiwania w internecie: null = nie zdecydowano. */
    val onlineEnabled: Boolean? = null,
    /** Pierwsze użycie: pytamy o zgodę (wysyłana jest tylko nazwa produktu). */
    val askOnline: Boolean = false
) {
    /** Nieznane składniki szkicu — karta „Brakujące produkty” (jedna zamiast osobnych komunikatów). */
    val missing: List<com.bioos.domain.kitchen.DraftLine> get() = evaluation?.lines?.filter { !it.known }.orEmpty()
    /** Produkty ze szkicu czekające na „Potwierdzone z opakowaniem”. */
    val unconfirmed: List<com.bioos.domain.kitchen.DraftLine> get() = evaluation?.lines?.filter { it.product != null && !it.product.confirmed }.orEmpty()
    /** Przycisk „Zapisz do dziennika”: szkic kompletny i jeszcze niezapisany; nic nie czeka na potwierdzenie. */
    val canSaveMeal: Boolean get() = !busy && confirm == null && evaluation?.savable == true && saved?.matchesDraft != true
    val canSaveDish: Boolean get() = !busy && confirm == null && evaluation?.savable == true
    val canUndo: Boolean get() = saved != null && !busy
}

/**
 * Logika ekranu rozmowy poza Composable (testowalna JUnit-em). Zapis do dziennika odbywa się wyłącznie przez [confirm] po prośbie
 * zgłoszonej przez [requestSaveMeal] (przycisk) albo przez model (wtedy prośba pojawia się jako baner). Każdy błąd jest jawny w [ChatUiState.error]/[ChatUiState.notices].
 */
class KitchenChatController(
    private val conversationId: Long,
    private val brain: KitchenBrain,
    private val repo: KitchenRepository,
    private val exclusions: () -> List<FoodExclusion>,
    private val barcodes: BarcodeLookup,
    private val scope: CoroutineScope
) {
    private val session get() = brain.session(conversationId)
    private val _state = MutableStateFlow(ChatUiState(conversationId))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()
    private var turnJob: Job? = null

    fun start() { scope.launch { refresh() } }

    /** Do testów: czeka na zakończenie bieżącej tury. */
    suspend fun join() { turnJob?.join() }

    // ---------- odświeżanie ----------

    suspend fun refresh() {
        val messages = repo.messages(conversationId)
        val title = repo.conversation(conversationId)?.title.orEmpty()
        val draft = session.drafts.load()
        val catalog = session.catalog.all().associateBy { it.id }
        val ev = DraftEvaluator.evaluate(draft, catalog, exclusions())
        val pending = session.executor.pending()
        _state.update { s ->
            s.copy(
                title = title, messages = messages, draft = draft, evaluation = ev, saved = session.executor.savedMealState(),
                onlineEnabled = session.catalog.onlineEnabled(),
                confirm = pending?.let { p -> s.confirm?.takeIf { it.pending == p } ?: ConfirmRequest(p, p.description) },
                canRetry = messages.lastOrNull()?.role == com.bioos.domain.kitchen.ChatRole.USER
            )
        }
    }

    /** Komunikat z warstwy UI (np. odmowa zgody na aparat) — widoczny tak samo jak inne. */
    fun notify(text: String, level: NoticeLevel) = notice(text, level)

    private fun notice(text: String, level: NoticeLevel) = _state.update { it.copy(notices = it.notices + Notice(text, level)) }

    // ---------- tury z modelem ----------

    fun send(text: String) {
        if (_state.value.busy) return
        turnJob = scope.launch { runTurn("AI przygotowuje odpowiedź…") { brain.send(conversationId, text) } }
    }

    fun retry() {
        if (_state.value.busy) return
        turnJob = scope.launch { runTurn("AI przygotowuje odpowiedź…") { brain.retryLast(conversationId) } }
    }

    fun cancel() { turnJob?.cancel() }

    private suspend fun runTurn(label: String, block: suspend () -> TurnResult) {
        _state.update { it.copy(busy = true, busyLabel = label, error = null, notices = emptyList(), questions = emptyList(), lastActions = emptyList(), lastIgnored = emptyList()) }
        try {
            val r = block()
            applyTurn(r)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                _state.update { it.copy(busy = false, busyLabel = null, notices = listOf(Notice("Anulowano. Twoja wiadomość jest zapisana — możesz ją ponowić.", NoticeLevel.WARN))) }
                refresh()
            }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(busy = false, busyLabel = null, error = ChatError(ErrorKind.OTHER, "Nieoczekiwany błąd: ${e.message ?: e::class.simpleName}")) }
            refresh()
        }
    }

    private suspend fun applyTurn(r: TurnResult) {
        val notes = buildList {
            if (r.usedFallback) add(Notice("Odpowiedź AI miała zły format (po ponowieniu), więc użyto prostych reguł: rozpoznawana jest tylko lista składników z ilościami. Sprawdź szkic.", NoticeLevel.WARN))
            if (r.numbersRemoved > 0) add(Notice("Model podał liczby odżywcze — usunięto je z odpowiedzi. Prawdziwe wartości są w szkicu obok (liczy je aplikacja z bazy produktów).", NoticeLevel.INFO))
        }
        _state.update {
            it.copy(
                busy = false, busyLabel = null,
                error = r.error?.let { m -> ChatError(r.errorKind ?: ErrorKind.OTHER, m, r.errorDetails) },
                notices = notes, lastActions = r.actions, lastIgnored = r.ignored, rawResponses = r.rawResponses,
                questions = questionsOf(r.actions)
            )
        }
        refresh()
    }

    private fun questionsOf(actions: List<ActionLine>): List<Question> = actions.mapNotNull { a ->
        val call = a.call ?: return@mapNotNull null
        when (val res = a.result) {
            is ToolResult.Ambiguous -> if (call is ToolCall.AddIngredient || call is ToolCall.ReplaceIngredient) Question.Choose(call, res.candidates, res.message) else null
            is ToolResult.NeedPieceWeight -> Question.PieceWeight(call, res.product, res.message)
            is ToolResult.AmbiguousOnline -> if (call is ToolCall.AddIngredient) Question.ChooseOnline(null, call, call.product, res.candidates, res.attribution, res.message) else null
            is ToolResult.UnknownProduct -> if (res.addedAsUnknown) null else Question.Unknown(res.name, res.message) // dodane jako nieznane → karta „Brakujące produkty”
            else -> null
        }
    }

    fun setShowRaw(v: Boolean) = _state.update { it.copy(showRaw = v) }

    // ---------- odpowiedzi na pytania asystenta ----------

    private suspend fun runCall(call: ToolCall) {
        val result = session.executor.execute(call)
        val line = ActionLine(call::class.simpleName.orEmpty(), result::class.simpleName.orEmpty(), result.message, call, result)
        val level = when (result) { is ToolResult.Rejected, is ToolResult.Excluded -> NoticeLevel.ERROR; else -> NoticeLevel.OK }
        _state.update { it.copy(lastActions = it.lastActions + line, notices = it.notices + Notice(result.message, level), questions = it.questions + questionsOf(listOf(line))) }
    }

    /** Wybór konkretnego produktu z listy kandydatów (dokładnie ten produkt, bez ponownego szukania po nazwie). */
    suspend fun choose(q: Question.Choose, product: ProductData) {
        _state.update { it.copy(questions = it.questions - q) }
        val call = when (val c = q.call) {
            is ToolCall.AddIngredient -> c.copy(product = product.name, productId = product.id)
            is ToolCall.ReplaceIngredient -> c.copy(newProduct = product.name, newProductId = product.id)
            else -> return
        }
        runCall(call)
        refresh()
    }

    /** Odpowiedź na pytanie o wagę jednej sztuki: zapisuje ją przy produkcie i dodaje składnik, o który chodziło. */
    suspend fun answerPieceWeight(q: Question.PieceWeight, text: String) {
        val grams = parseNumber(text)
        if (grams == null || grams <= 0.0) { notice("Podaj wagę jednej sztuki w gramach (liczba większa od 0).", NoticeLevel.ERROR); return }
        _state.update { it.copy(questions = it.questions - q) }
        runCall(ToolCall.SetPieceWeight(q.product.name, grams, q.product.id))
        // dopiero gdy waga się zapisała, ponawiamy pierwotne polecenie (np. 2 sztuki)
        val saved = (_state.value.lastActions.lastOrNull()?.result as? ToolResult.Ok) != null
        if (saved) {
            val original = when (val c = q.call) {
                is ToolCall.AddIngredient -> c.copy(product = q.product.name, productId = q.product.id)
                else -> c
            }
            runCall(original)
        }
        refresh()
    }

    // ---------- brakujące produkty: internet, skaner, ręcznie, pominięcie ----------

    /** Wybór kandydata z internetu: zapis jako „do potwierdzenia” i dodanie do szkicu (przypisanie do składnika albo dodanie z ilością z polecenia). */
    suspend fun chooseOnline(q: Question.ChooseOnline, product: ProductData) {
        _state.update { it.copy(questions = it.questions - q) }
        val adopted = session.catalog.adopt(product)
        if (adopted == null) { notice("Nie udało się zapisać „${product.name}” — dane z internetu są niespójne.", NoticeLevel.ERROR); refresh(); return }
        val call = when {
            q.lineIndex != null -> ToolCall.AssignProduct(q.lineIndex, adopted.id, q.name)
            q.call is ToolCall.AddIngredient -> q.call.copy(product = adopted.name, productId = adopted.id)
            else -> return
        }
        runCall(call)
        refresh()
    }

    /** Zgoda (albo odmowa) na szukanie w internecie przy pierwszym użyciu / zmiana przełącznika w czacie. */
    suspend fun setOnline(enabled: Boolean) {
        session.catalog.setOnlineEnabled(enabled)
        _state.update { it.copy(askOnline = false) }
        refresh()
        if (enabled && _state.value.missing.isNotEmpty()) searchMissing()
    }

    fun dismissAskOnline() = _state.update { it.copy(askOnline = false) }

    /**
     * „Szukaj w internecie” z karty brakujących produktów: każdy nieznany składnik idzie przez drabinę (internet po nazwie, z limitem zapytań).
     * Jedno trafienie → zapis jako „do potwierdzenia” i przypisanie do składnika; kilka → pytanie z kandydatami (marka, kcal/100 g); brak → zostaje nieznany.
     * Na końcu asystent dopisuje JEDNO podsumowanie (z kodu) i szkic jest od razu zaktualizowany — bez kolejnego zapytania do AI.
     */
    suspend fun searchMissing() {
        val cat = session.catalog
        when (cat.onlineEnabled()) {
            null -> { _state.update { it.copy(askOnline = true) }; return }
            false -> { notice("Wyszukiwanie w internecie jest wyłączone — włącz je przełącznikiem nad szkicem albo w Ustawieniach.", NoticeLevel.WARN); return }
            true -> Unit
        }
        refresh()
        val unknown = _state.value.missing
        if (unknown.isEmpty()) return
        _state.update { it.copy(busy = true, busyLabel = "Szukam w internecie…", error = null) }
        val added = mutableListOf<String>(); val notFound = mutableListOf<String>(); val toChoose = mutableListOf<String>()
        val questions = mutableListOf<Question>(); var stop: String? = null; var attribution = ""
        try {
            for (line in unknown) {
                when (val r = cat.searchOnline(line.name)) {
                    is OnlineLookup.Hits -> {
                        attribution = r.attribution
                        val usable = r.products.filter { ExclusionFilter.matchProduct(it, exclusions()) == null }
                        when {
                            usable.size == 1 -> {
                                val adopted = cat.adopt(usable.first())
                                val res = adopted?.let { session.executor.execute(ToolCall.AssignProduct(line.index, it.id, line.name)) }
                                if (res is ToolResult.Ok) added += "${line.name} → ${adopted.displayName}" else notFound += line.name
                            }
                            usable.size > 1 -> {
                                toChoose += line.name
                                questions += Question.ChooseOnline(
                                    line.index, null, line.name, usable.take(5), r.attribution,
                                    "„${line.name}”: w internecie pasuje kilka produktów. Wybierz właściwy — zapiszę go jako DO POTWIERDZENIA."
                                )
                            }
                            else -> notFound += line.name
                        }
                    }
                    is OnlineLookup.NoHits -> { attribution = r.attribution; notFound += line.name }
                    is OnlineLookup.RateLimited -> { stop = "Limit zapytań do Open Food Facts — pozostałe produkty spróbuj za ${r.retryAfterSec} s."; break }
                    is OnlineLookup.Failed -> { stop = r.message; break }
                    OnlineLookup.Off -> { stop = "Wyszukiwanie w internecie jest wyłączone."; break }
                }
            }
        } finally {
            _state.update { it.copy(busy = false, busyLabel = null) }
        }
        val summary = buildString {
            append("Wyszukiwanie brakujących produktów w internecie.")
            if (added.isNotEmpty()) append("\nDodano (DO POTWIERDZENIA z opakowaniem): ${added.joinToString("; ")}.")
            if (toChoose.isNotEmpty()) append("\nWybierz właściwy produkt dla: ${toChoose.joinToString()} (karta poniżej).")
            val rest = notFound + unknown.map { it.name }.filter { n -> n !in added.map { a -> a.substringBefore(" → ") } && n !in toChoose && n !in notFound }
            if (rest.isNotEmpty()) append("\nNie znaleziono: ${rest.joinToString()} — zeskanuj kod, dodaj ręcznie albo pomiń.")
            stop?.let { append("\n$it") }
            if (attribution.isNotBlank()) append("\n$attribution")
        }
        repo.append(conversationId, com.bioos.domain.kitchen.ChatRole.ASSISTANT, summary)
        _state.update { it.copy(questions = it.questions + questions, notices = if (stop != null) it.notices + Notice(stop, NoticeLevel.WARN) else it.notices) }
        refresh()
    }

    /** „Potwierdzone z opakowaniem”: liczby produktu zgadzają się z opakowaniem — znika „do potwierdzenia” (jedno stuknięcie). */
    suspend fun confirmProduct(productId: Long) {
        val ok = session.catalog.confirmProduct(productId)
        notice(if (ok) "Oznaczono jako potwierdzone z opakowaniem." else "Nie ma już takiego produktu.", if (ok) NoticeLevel.OK else NoticeLevel.ERROR)
        refresh()
    }

    private var scanTarget: Pair<Int, String>? = null

    /** Skan przypisany do konkretnego brakującego składnika (przycisk „Skanuj” przy produkcie): po odczycie kod trafia do tego składnika. */
    fun scanForLine(index: Int, name: String) { scanTarget = index to name }

    // ---------- skaner kodów ----------

    /** Kod ze skanera (już zweryfikowany): produkt znaleziony → pytanie o ilość; nieznany → oznaczenie „nieznany” i propozycja etykiety. */
    suspend fun onScanned(code: String) {
        val target = scanTarget; scanTarget = null
        _state.update { it.copy(busy = true, busyLabel = "Szukam kodu…", scanPrompt = null) }
        if (target != null) {
            // skan dla brakującego składnika: znaleziony produkt trafia od razu do tego składnika (gramatura już jest w szkicu)
            val found = when (val r = barcodes.lookup(code)) {
                is LookupResult.Local -> r.product
                is LookupResult.Fetched -> r.product
                is LookupResult.NotFound -> { notice("Kodu $code nie ma w bazie. Dodaj „${target.second}” ręcznie z etykiety.", NoticeLevel.WARN); null }
                is LookupResult.Incomplete -> { notice("„${r.name}” jest w Open Food Facts bez kompletnych wartości. Dodaj „${target.second}” ręcznie z etykiety.", NoticeLevel.WARN); null }
                is LookupResult.Failed -> { notice(r.message, NoticeLevel.ERROR); null }
            }
            _state.update { it.copy(busy = false, busyLabel = null) }
            if (found != null) runCall(ToolCall.AssignProduct(target.first, found.id, target.second))
            refresh()
            return
        }
        val prompt: ScanPrompt? = when (val r = barcodes.lookup(code)) {
            is LookupResult.Local -> ScanPrompt(code, r.product, "Masz ten produkt w bazie: ${r.product.displayName}." + confirmNote(r.product))
            is LookupResult.Fetched -> ScanPrompt(code, r.product, "Znaleziono w Open Food Facts: ${r.product.displayName}. Dane społeczności — do potwierdzenia." )
            is LookupResult.NotFound -> ScanPrompt(code, null, "Kodu $code nie ma w bazie — produkt NIEZNANY. Dodaj go z etykiety (ekran Produkty); możesz też dodać go do szkicu jako nieznany.")
            is LookupResult.Incomplete -> ScanPrompt(code, null, "„${r.name}” jest w Open Food Facts bez kompletnych wartości — produkt NIEZNANY. Wpisz je z etykiety.")
            is LookupResult.Failed -> { notice(r.message, NoticeLevel.ERROR); null }
        }
        _state.update { it.copy(busy = false, busyLabel = null, scanPrompt = prompt) }
    }

    private fun confirmNote(p: ProductData) = if (p.confirmed) "" else " Dane do potwierdzenia."

    /** Ilość dla zeskanowanego produktu (gramy). Znany → do szkicu; nieznany → jako „nieznany” (bez wartości, blokuje zapis). */
    suspend fun confirmScan(gramsText: String) {
        val prompt = _state.value.scanPrompt ?: return
        val grams = parseNumber(gramsText)
        if (grams == null || grams <= 0.0) { notice("Podaj ilość w gramach (liczba większa od 0).", NoticeLevel.ERROR); return }
        _state.update { it.copy(scanPrompt = null) }
        val p = prompt.product
        runCall(
            if (p != null) ToolCall.AddIngredient(p.name, Quantity(grams = grams), p.id)
            else ToolCall.AddIngredient("Nieznany produkt (kod ${prompt.barcode})", Quantity(grams = grams))
        )
        refresh()
    }

    fun dismissScan() = _state.update { it.copy(scanPrompt = null) }

    // ---------- szkic i zapis ----------

    fun setMealType(t: MealType) = _state.update { it.copy(mealType = t) }
    fun setEatenGrams(t: String) = _state.update { it.copy(eatenGramsText = t) }
    fun setDishName(t: String) = _state.update { it.copy(dishNameText = t) }

    suspend fun removeIngredient(index: Int) { runCall(ToolCall.RemoveIngredient(index.toString())); refresh() }

    /** „Zapisz do dziennika”: tylko ZGŁASZA prośbę — zapis następuje po [confirm]. */
    suspend fun requestSaveMeal() {
        val s = _state.value
        val grams = if (s.eatenGramsText.isBlank()) null else parseNumber(s.eatenGramsText) ?: run {
            notice("Zjedzona ilość musi być liczbą gramów (albo zostaw puste = całe).", NoticeLevel.ERROR); return
        }
        requestSave(ToolCall.SaveMeal(s.mealType, grams, null))
    }

    suspend fun requestSaveDish() = requestSave(ToolCall.SaveDish(_state.value.dishNameText.ifBlank { null }))

    private suspend fun requestSave(call: ToolCall) {
        val r = session.executor.execute(call)
        when (r) {
            is ToolResult.NeedsConfirmation -> _state.update { it.copy(confirm = ConfirmRequest(r.pending, r.pending.description)) }
            else -> notice(r.message, NoticeLevel.ERROR)
        }
        refresh()
    }

    /** Potwierdzenie z UI — JEDYNA droga zapisu do dziennika i dań. */
    suspend fun confirm() {
        val c = _state.value.confirm ?: return
        _state.update { it.copy(confirm = null) }
        val r = session.executor.confirm(c.pending)
        notice(r.message, if (r is ToolResult.Committed) NoticeLevel.OK else NoticeLevel.ERROR)
        refresh()
    }

    suspend fun dismissConfirm() {
        session.executor.cancelPending()
        _state.update { it.copy(confirm = null) }
        refresh()
    }

    suspend fun undoLastMeal() {
        val r = session.executor.undoLastMeal()
        notice(r.message, if (r is ToolResult.Ok) NoticeLevel.OK else NoticeLevel.ERROR)
        refresh()
    }

    suspend fun newDraft() {
        session.executor.newDraft()
        _state.update { it.copy(questions = emptyList(), lastActions = emptyList(), lastIgnored = emptyList(), eatenGramsText = "", dishNameText = "", scanPrompt = null) }
        refresh()
    }

    private fun parseNumber(t: String): Double? = t.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** Zgoda na przekazywanie wiadomości do dostawcy AI pokazywana przy pierwszym wejściu (stan w SharedPreferences, w testach atrapa). */
interface KitchenPrefs {
    fun aiWarningAcknowledged(): Boolean
    fun acknowledgeAiWarning()
}

/** Lista rozmów: tworzenie, usuwanie (razem z transkryptami) i ostrzeżenie o dostawcy AI przy pierwszym wejściu. */
class KitchenListController(private val repo: KitchenRepository, private val prefs: KitchenPrefs) {
    fun conversations() = repo.observeConversations()
    suspend fun create(): Long = repo.newConversation()
    suspend fun delete(id: Long) = repo.deleteConversation(id)
    fun needsAiWarning(): Boolean = !prefs.aiWarningAcknowledged()
    fun acknowledgeAiWarning() = prefs.acknowledgeAiWarning()
}
