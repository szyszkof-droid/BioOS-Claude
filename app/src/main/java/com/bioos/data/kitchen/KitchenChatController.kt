package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.DraftEvaluation
import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.SearchItem
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.voice.AddedRef
import com.bioos.domain.kitchen.PendingAction
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SavedMealState
import com.bioos.domain.kitchen.SpeechEdit
import com.bioos.domain.kitchen.SpeechEdits
import com.bioos.domain.kitchen.SpeechEditRunner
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
import kotlinx.coroutines.currentCoroutineContext
import com.bioos.domain.voice.VoiceTurn

/** Szukanie kodu kreskowego: najpierw baza użytkownika, potem Open Food Facts (to samo co ekran Produkty — [com.bioos.data.products.ProductRepository]). */
fun interface BarcodeLookup {
    suspend fun lookup(code: String): LookupResult
}

/** Transkrypt z mikrofonu czekający na sprawdzenie: [text] (edytowalny) i wynik analizy (niepewne słowa, podpowiedzi). */
/** Czas na cofnięcie „Nowy szkic” (ms). */
const val DRAFT_UNDO_MS = 10_000L

data class VoiceReviewState(
    val text: String,
    val review: com.bioos.domain.voice.TranscriptReview,
    val cardId: Any = Any()
)

class VoiceReviewActions(
    val send: () -> Unit,
    val dismiss: () -> Unit,
    val edit: suspend (String) -> Unit,
    val suggest: suspend (com.bioos.domain.voice.PhoneticSuggestion) -> Unit
)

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
    /** Podano samą markę („piątnica”) — pytamy o nazwę produktu tej marki; odpowiedź tworzy składnik „<nazwa> <marka>” z zachowaną ilością. */
    data class BrandOnly(val brand: String, val quantity: Quantity, val suggestions: List<String>, override val text: String) : Question()
    /** „X lub Y”: dodany jest pierwszy produkt, pozostałe to alternatywy do zamiany jednym stuknięciem. [forProductId] = produkt aktualnie w szkicu. */
    data class Alternatives(val forProductId: Long, val alternatives: List<ProductData>, override val text: String) : Question()
    /** Produkt nieznany: skrót do skanera i do ekranu Produkty. */
    data class Unknown(val name: String, override val text: String) : Question()
}

/** Nazwa składnika, którego dotyczy wybór (null = pytanie bez konkretnej linii szkicu). */
fun Question.targetNames(): List<String> = when (this) {
    // „olej lub masło” → linie szkicu „olej” / „masło”: wybór dotyczy każdej z alternatyw
    is Question.Choose -> (call as? ToolCall.AddIngredient)?.product?.let { p -> (com.bioos.domain.dishes.Alternatives.split(p) + p).distinct() }.orEmpty()
    is Question.ChooseOnline -> listOf(name)
    else -> emptyList()
}

enum class NoticeLevel { INFO, OK, WARN, ERROR }
data class Notice(val text: String, val level: NoticeLevel)

/** [details]: surowy błąd od dostawcy (UI: przycisk „Szczegóły” z kopiowaniem); null, gdy nie ma czego pokazać. */
data class ChatError(val kind: ErrorKind, val message: String, val details: String? = null)

/** Prośba o potwierdzenie zapisu (od modelu albo z przycisku) — opis liczy kod. */
data class ConfirmRequest(val pending: PendingAction, val text: String)

/** Wynik skanu: [product] != null = znaleziony (pytamy o ilość); null = nieznany kod (oznaczamy „nieznany”, proponujemy etykietę). */
data class ScanPrompt(val barcode: String, val product: ProductData?, val note: String)

/** Lista wyników wyszukiwania pokazywana przez UI deterministycznie (kodem). [shown] = ile pozycji widać (paginacja po [SearchPanel.PAGE]). */
data class SearchPanel(val query: String, val brand: String?, val items: List<SearchItem>, val shown: Int = PAGE) {
    val visible: List<SearchItem> get() = items.take(shown)
    val hasMore: Boolean get() = items.size > shown
    val title: String get() = if (brand != null) "Produkty marki $brand (${items.size})" else "Wyniki dla „$query” (${items.size})"

    companion object { const val PAGE = 8 }
}

/** Pozostałe warianty produktu składnika (z kcal/100 g w UI). [items] puste = brak innych wariantów. */
/** Dane paska podsumowania szkicu. [aiEstimates] > 0 → wykrzyknik „!”; [kcal] null = nie da się policzyć (brak znanych składników). */
data class SummaryBar(val ingredients: Int, val kcal: Int?, val partial: Boolean, val aiEstimates: Int, val unconfirmed: Int, val missing: Int, val pendingOpen: Int = 0) {
    /** Krótki tekst paska: „Szkic: 4 skł. • 530 kcal • ! szacunek AI • brak: 1”. */
    fun text(): String = buildString {
        append("Szkic: $ingredients skł.")
        kcal?.let { append(" • ${if (partial) "ok. " else ""}$it kcal") }
        if (aiEstimates > 0) append(" • ! szacunek AI")
        if (unconfirmed > 0) append(" • do potwierdzenia: $unconfirmed")
        if (missing > 0) append(" • brak: $missing")
        if (pendingOpen > 0) append(" • do uzupełnienia: $pendingOpen")
    }
}

/** Lista „Inny wariant”: [items] = warianty tej samej rodziny (nazwa + marka), [categoryItems] = kandydaci tej samej KATEGORII (napoje, nabiał) z innych źródeł — tylko na prośbę użytkownika. */
data class VariantsPanel(val lineIndex: Int, val lineName: String, val items: List<ProductData>, val checked: List<String> = emptyList(), val category: String? = null, val categoryItems: List<ProductData> = emptyList())

internal sealed interface EditorChange {
    data class Remove(val index: Int) : EditorChange
    data class RemoveSkipped(val indices: List<Int>) : EditorChange
    data class Replace(val index: Int, val name: String, val product: ProductData) : EditorChange
}

class LocalEditPlan internal constructor(
    val text: String,
    val summary: String,
    internal val before: KitchenRepository.Snapshot,
    internal val editor: EditorChange? = null
)

data class ChatUiState(
    val conversationId: Long,
    val title: String = "",
    /** Czas utworzenia rozmowy (do tytułu nienazwanej: „Nowy szkic · 26 lis, 13:41”). */
    val createdAtMs: Long = 0L,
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
    /** Po „Nowy szkic”: przez [DRAFT_UNDO_MS] można cofnąć wyczyszczenie (liczba usuniętych pozycji do komunikatu). */
    val undoDraftItems: Int? = null,
    /** Liczba pozycji, o których użytkownik ma zdecydować przed wyczyszczeniem szkicu (okno potwierdzenia); null = brak okna. */
    val confirmNewDraftItems: Int? = null,
    val confirm: ConfirmRequest? = null,
    val mealType: MealType = MealType.defaultFor(),
    val eatenGramsText: String = "",
    // Puste pole po wyborze całości jest decyzją użytkownika. Domyślna porcja dotyczy pierwszego otwarcia.
    val wholeMealSelected: Boolean = false,
    val dishNameText: String = "",
    val saved: SavedMealState? = null,
    val showRaw: Boolean = false,
    val rawResponses: List<String> = emptyList(),
    /** Przełącznik wyszukiwania w internecie: null = nie zdecydowano. */
    val onlineEnabled: Boolean? = null,
    /** Otwarta lista innych wariantów produktu dla składnika [VariantsPanel.lineIndex]. */
    val variants: VariantsPanel? = null,
    /** Ostatnia lista wyników wyszukiwania (null = brak albo zamknięta). */
    val searchPanel: SearchPanel? = null,
    /** Pierwsze użycie: pytamy o zgodę (wysyłana jest tylko nazwa produktu). */
    val askOnline: Boolean = false,
    /** Co sprawdzono przy ostatnim nieudanym szukaniu (np. „Twoje produkty i bazę startową”, „bazę PL”, „internet”) — pokazywane PRZED akcjami (skan, ręcznie, pomiń). */
    val checkedSources: List<String> = emptyList(),
    /** Rozmowa jest powiązana z przepisem; [recipeDiff] = różnica szkicu względem oryginału (null = brak zmian do pokazania albo rozmowa zwykła). */
    val recipeLinked: Boolean = false,
    val recipeDiff: com.bioos.domain.dishes.RecipeDiff? = null,
    /** Ostatnia propozycja przepisu (tryb „zaproponuj przepis”) z dopasowanymi składnikami; przyciski: zapisz, dodaj do szkicu, dopasuj do celu. */
    val proposal: ProposalView? = null,
    /** Wynik „Dopasuj do mojego celu” (tekst z liczbami z kodu). */
    val proposalFit: String? = null,
    /** Ostatnia tura poszła trybem offline (proste reguły z kodu, bez AI) — baner. */
    val offline: Boolean = false,
    /** Transkrypt z mikrofonu do sprawdzenia PRZED wysłaniem do asystenta (niepewne słowa, pytania „Czy chodziło o: …?”); null = nic do sprawdzenia. */
    val voiceReview: VoiceReviewState? = null,
    val pendingLocalEdit: LocalEditPlan? = null,
    /** Kolejka „do uzupełnienia” (stan liczy kod): wszystkie pozycje szkicu ze statusem; [showReview] = lista przeglądu na końcu rozmowy. */
    val pending: List<com.bioos.domain.kitchen.PendingItem> = emptyList(),
    val showReview: Boolean = false,
    val askMode: com.bioos.domain.kitchen.AskMode = com.bioos.domain.kitchen.AskMode.END
) {
    val pendingOpen: Int get() = pending.count { it.open }
    /** Wąski pasek podsumowania szkicu nad polem wpisywania (null = szkic pusty). */
    val summaryBar: SummaryBar? get() = evaluation?.takeIf { it.lines.isNotEmpty() }?.let { ev ->
        SummaryBar(ev.lines.size, ev.calculation?.totals?.macros?.kcal?.let { Math.round(it).toInt() }, ev.partial, ev.aiEstimateNames.size, unconfirmed.count { it.product?.isUnconfirmedAiEstimate != true }, missing.size, pendingOpen)
    }

    /** Nieznane składniki szkicu — karta „Brakujące produkty” (jedna zamiast osobnych komunikatów). */
    /** Liczba opcji, gdy składnik o tej nazwie czeka na wybór (kilka pasujących produktów); null = nie czeka. */
    fun choiceCount(lineName: String): Int? = questions.firstNotNullOfOrNull { q ->
        when (q) {
            is Question.Choose -> if (q.targetNames().any { it.equals(lineName, ignoreCase = true) }) q.candidates.size else null
            is Question.ChooseOnline -> if (q.name.equals(lineName, ignoreCase = true) || (q.call as? ToolCall.AddIngredient)?.product.equals(lineName, ignoreCase = true)) q.candidates.size else null
            else -> null
        }
    }
    /** Nieznane składniki bez trwającego wyboru (te z wyborem mają własną kartę z kandydatami). */
    val missing: List<com.bioos.domain.kitchen.DraftLine> get() = evaluation?.lines?.filter { !it.known && choiceCount(it.name) == null }.orEmpty()
    /** Produkty ze szkicu czekające na „Potwierdzone z opakowaniem”. */
    val unconfirmed: List<com.bioos.domain.kitchen.DraftLine> get() = evaluation?.lines?.filter { it.product != null && !it.product.confirmed }.orEmpty()
    /** Przycisk „Zapisz do dziennika”: szkic kompletny i jeszcze niezapisany; nic nie czeka na potwierdzenie. */
    val canSaveMeal: Boolean get() = !busy && confirm == null && evaluation?.savable == true && saved?.matchesDraft != true
    val canSaveDish: Boolean get() = !busy && confirm == null && evaluation?.savable == true
    val canUndo: Boolean get() = saved?.info?.logId != null && !busy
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
    private val scope: CoroutineScope,
    /** Zapis szkicu jako przepis (z krokami) — wołany WYŁĄCZNIE po kliknięciu „Zapisz” w oknie „Zapisz jako przepis”. Null = funkcja niedostępna. */
    private val recipeSaver: (suspend (com.bioos.data.dishes.DishSpec) -> com.bioos.data.dishes.SaveDishResult)? = null,
    /** Praca nad przepisem: różnica względem oryginału i zapis po potwierdzeniu (null = rozmowy nie są powiązane z przepisami). */
    private val recipeKitchen: com.bioos.data.dishes.RecipeKitchenService? = null,
    /** Marki i nazwy do sprawdzenia transkryptu z mikrofonu (niepewne słowa, podpowiedzi fonetyczne); null = bez sprawdzania. */
    private val voiceTerms: (suspend () -> com.bioos.domain.voice.VoiceTerms)? = null,
    /** Tryb dopytywania („na koniec”/„na bieżąco”); null = zawsze „na koniec”. */
    private val askModeSetting: AskModeSetting? = null,
    /** Zegar ścienny (czas zadania pytania vs czas wypowiedzi z mowy). */
    private val wallMs: () -> Long = System::currentTimeMillis
) {
    val canSaveRecipe: Boolean get() = recipeSaver != null
    private val session get() = brain.session(conversationId)
    private val _state = MutableStateFlow(ChatUiState(conversationId))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()
    private var turnJob: Job? = null

    init {
        // po włączeniu szukania w internecie (z dowolnego miejsca: Ustawienia, Produkty, czat) dokończ to, co wisiało — bez ponownego pisania
        scope.launch {
            var previous: Boolean? = null; var first = true
            session.catalog.onlineEnabledFlow().collect { now ->
                val wasOff = first.not() && previous != true
                previous = now; first = false
                if (wasOff && now == true) {
                    refresh()
                    if (_state.value.missing.isNotEmpty() && !_state.value.busy) searchMissing()
                }
            }
        }
    }

    fun start() {
        scope.launch {
            refresh()
            // wznowienie rozmowy: ostatnia propozycja przepisu wraca z przyciskami (składniki dopasowywane od nowa)
            if (_state.value.proposal == null) {
                val p = _state.value.messages.lastOrNull { it.role == com.bioos.domain.kitchen.ChatRole.ASSISTANT && it.detailsJson != null }?.let { brain.proposalOf(it) }
                if (p != null) _state.update { it.copy(proposal = brain.buildView(p)) }
            }
        }
    }

    /** Do testów: czeka na zakończenie bieżącej tury. */
    suspend fun join() { turnJob?.join() }

    // ---------- odświeżanie ----------

    /** Kiedy kontroler po raz pierwszy zobaczył otwarte pytanie (klucz pozycji → czas ścienny): wypowiedź z mowy sprzed tej chwili nie może go zamknąć. */
    private val questionSince = HashMap<String, Long>()

    /** Nazwa szkicu ustawiona JAWNIE (polecenie nazwania — [com.bioos.domain.kitchen.DraftNameGate]) staje się tytułem rozmowy; bez niej tytuł zostaje „Nowy szkic”. */
    private suspend fun nameFromDraft() {
        val name = session.drafts.load().name.trim()
        val conv = repo.conversation(conversationId) ?: return
        if (name.isNotEmpty() && conv.title == com.bioos.domain.kitchen.ConversationTitle.DEFAULT) repo.updateConversation(conv.copy(title = com.bioos.domain.kitchen.ConversationTitle.from(name)))
    }

    suspend fun refresh() {
        nameFromDraft()
        val messages = repo.messages(conversationId)
        val convo = repo.conversation(conversationId); val title = convo?.title.orEmpty()
        session.executor.hydrateQueue()
        val draft = session.drafts.load()
        val catalog = session.catalog.all().associateBy { it.id }
        val ev = DraftEvaluator.evaluate(draft, catalog, exclusions())
        val pending = session.executor.pending()
        val linked = recipeKitchen != null && repo.conversation(conversationId)?.recipeId != null
        val diff = if (linked) recipeKitchen?.diff(conversationId)?.takeUnless { it.isEmpty } else null
        // wybór nie ma sensu, gdy linia o tej nazwie nie jest już nieznana (wybrano produkt, usunięto linię, nowy szkic)
        val unknownNames = ev.lines.filter { !it.known }.map { it.name.lowercase() }.toSet()
        val queued = session.executor.queueState()?.let { qs ->
            com.bioos.domain.kitchen.PendingQueue.items(ev, qs, catalog) { key ->
                _state.value.questions.flatMap { q -> when (q) { is Question.Choose -> if (q.targetNames().any { com.bioos.domain.kitchen.PendingState.key(it) == key }) q.candidates else emptyList(); is Question.ChooseOnline -> if (com.bioos.domain.kitchen.PendingState.key(q.name) == key) q.candidates else emptyList(); else -> emptyList() } }
            }
        }.orEmpty()
        val openKeys = queued.filter { it.open }.map { com.bioos.domain.kitchen.PendingState.key(it.name) }.toSet()
        synchronized(questionSince) { questionSince.keys.retainAll(openKeys); val t = wallMs(); openKeys.forEach { questionSince.getOrPut(it) { t } } }
        _state.update { s ->
            s.copy(
                pending = queued, askMode = askModeSetting?.get() ?: com.bioos.domain.kitchen.AskMode.END,
                questions = s.questions.filter { q -> (q !is Question.Choose && q !is Question.ChooseOnline) || q.targetNames().let { names -> names.isEmpty() || names.any { it.lowercase() in unknownNames } } },
                recipeLinked = linked, recipeDiff = diff,
                title = title, createdAtMs = convo?.createdAtMs ?: 0L, messages = messages, draft = draft, evaluation = ev, saved = session.executor.savedMealState(),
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

    // Stary ekran rozmowy wybiera asystenta domyślnie. Jawne false wymusza
    // wykonanie lokalne w każdym wariancie, także przy ponowieniu wiadomości.
    fun send(
        text: String,
        askAi: Boolean = com.bioos.BuildConfig.BUILD_TYPE != "gpt" && com.bioos.domain.kitchen.SpeechEdits.parse(text) == null
    ) {
        if (text.isBlank() || _state.value.busy || turnJob?.isActive == true) return
        turnJob = scope.launch {
            if (tryAnswerOpenQuestion(text) != null) {
                _state.update { it.copy(error = null) }
            } else if (!askAi) {
                runTurn("Szukam składników w katalogu…") { brain.dictate(conversationId, text) }
            } else {
                runTurn("AI przygotowuje odpowiedź…") { brain.send(conversationId, text) }
            }
        }
    }

    /**
     * Wypowiedź z mikrofonu: ta sama tura co wpisana wiadomość (KitchenBrain: narzędzia, szkic, potwierdzenie zapisu bez zmian), ale z wynikiem
     * dla silnika głosowego — krótki tekst do przeczytania. Zapis do dziennika nadal wymaga „Potwierdź zapis” na ekranie.
     */
    // Nie zapisujemy zgody. Powtórzenie należy do konkretnej tury i jej nadal aktywnej sesji.
    private var speechRetry: (Long) -> Boolean = { false }
    private var afterSpeechRetry: (() -> Unit)? = null

    fun voicePort() = object : com.bioos.domain.voice.VoiceBrainPort {
        override val conversationId = this@KitchenChatController.conversationId
        override fun sessionStarted(sessionId: Any) {
            speechRetry = { false }
            afterSpeechRetry = null
            reviews.removeAll { it.turn != null && it.turn.sessionId !== sessionId }
            showNextReview()
        }
        override fun sessionDiscarded(sessionId: Any) {
            afterSpeechRetry = null
            reviews.removeAll { it.turn?.sessionId === sessionId }
            showNextReview()
        }
        override suspend fun handle(transcript: String) = handleSession(transcript, null) { false }
        override suspend fun handleSpoken(transcript: String, spokenAtMs: Long?) =
            handleSession(transcript, spokenAtMs) { false }

        override suspend fun answerIfPending(transcript: String, spokenAtMs: Long?): com.bioos.domain.voice.BrainReply? {
            if (_state.value.busy || turnJob?.isActive == true) return null
            return tryAnswerOpenQuestion(transcript, spokenAtMs)?.let { com.bioos.domain.voice.BrainReply(it) }
        }

        override suspend fun handleSession(transcript: String, spokenAtMs: Long?, chatAllowed: () -> Boolean) =
            voiceTurn(transcript, spokenAtMs, chatAllowed)

        override suspend fun undo(refs: List<AddedRef>) = undoSpeechAdds(refs)
    }

    fun submitDictation(text: String) = submitLocalInput(com.bioos.domain.kitchen.IngredientDictation.speechInput(text))

    /** Plan a potentially destructive local command before consuming it as a chat turn. */
    fun submitLocalInput(text: String) {
        if (text.isBlank() || _state.value.pendingLocalEdit != null || _state.value.busy || turnJob?.isActive == true) return
        val edit = SpeechEdits.parse(text) ?: return send(text, askAi = false)
        if (SpeechEditRunner.replacesWithCookingParameter(edit)) {
            notice(SpeechEditRunner.COOKING_PARAMETER_HINT, NoticeLevel.WARN)
            return
        }
        turnJob = scope.launch {
            val before = repo.snapshot(conversationId)
            val draft = before.draft
            val summary = when (edit) {
                is SpeechEdit.Remove -> "Usuń ze szkicu „${edit.target}”."
                is SpeechEdit.Replace -> "Zamień „${edit.target}” na „${edit.replacement}”." +
                    edit.preserve?.let { " Pozostaw „$it” bez zmian." }.orEmpty()
                is SpeechEdit.ReplaceLast -> {
                    val last = draft.ingredients.lastOrNull()?.name ?: "ostatni składnik"
                    "Zastąp „$last” przez „${edit.phrase}”."
                }
                is SpeechEdit.ScalePortions -> {
                    val current = draft.portions
                    val factor = edit.factor
                    when {
                        current == null -> "Brakuje liczby porcji. Najpierw uzupełnij ją w szkicu."
                        factor == null -> "Zmień liczbę porcji z $current na ${edit.portions} i przelicz składniki."
                        else -> "Pomnóż liczbę porcji ($current) i ilości wszystkich składników przez " +
                            factor.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',') + "."
                    }
                }
            }
            if (edit is SpeechEdit.ScalePortions && draft.portions == null) {
                notice(summary, NoticeLevel.WARN)
                return@launch
            }
            val plan = LocalEditPlan(text, summary, before)
            _state.update { it.copy(pendingLocalEdit = plan) }
        }
    }

    // A row number alone is not a stable identity. Capture what was displayed and
    // require the same repository version when the confirmation returns.
    private suspend fun proposeChange(state: ChatUiState, summary: String, edit: EditorChange) {
        if (state.busy || state.pendingLocalEdit != null || turnJob?.isActive == true) return
        val before = repo.snapshot(conversationId)
        if (before.draft != state.draft) {
            notice("Składniki zmieniły się. Sprawdź szkic.", NoticeLevel.WARN)
            refresh()
            return
        }
        val plan = LocalEditPlan("", summary, before, edit)
        _state.compareAndSet(state, state.copy(pendingLocalEdit = plan))
    }

    suspend fun requestRemoval(index: Int, name: String? = null) {
        val state = _state.value
        val line = state.evaluation?.lines?.singleOrNull { it.index == index } ?: return
        if (name != null && name != line.name) return
        proposeChange(state, "Usuń ze szkicu „${line.name}” (pozycja $index).", EditorChange.Remove(index))
    }

    private fun skippedIndices() = _state.value.pending
        .filter { it.status == com.bioos.domain.kitchen.PendingStatus.SKIPPED }
        .map { it.id }.sortedDescending()

    suspend fun requestRemoveSkipped() {
        val state = _state.value
        val ids = skippedIndices()
        if (ids.isNotEmpty()) proposeChange(state, "Usuń pominięte pozycje (${ids.size}) ze szkicu.", EditorChange.RemoveSkipped(ids))
    }

    suspend fun requestProductChange(index: Int, name: String, product: ProductData) {
        val state = _state.value
        if (state.busy || state.pendingLocalEdit != null || turnJob?.isActive == true) return
        val line = state.evaluation?.lines?.singleOrNull { it.index == index && it.name == name } ?: return
        // Choosing a missing product resolves an open question, not a replacement.
        if (line.product == null) {
            replaceProduct(index, name, false, product)
            return
        }
        val description = "Zamień „${line.product.displayName}” na „${product.displayName}” (pozycja $index)."
        proposeChange(state, description, EditorChange.Replace(index, name, product))
    }

    suspend fun requestVariant(product: ProductData) {
        val panel = _state.value.variants ?: return
        requestProductChange(panel.lineIndex, panel.lineName, product)
    }

    fun cancelEdit(plan: LocalEditPlan) {
        _state.update { if (it.pendingLocalEdit === plan) it.copy(pendingLocalEdit = null) else it }
    }

    fun confirmEdit(plan: LocalEditPlan) {
        val current = _state.value
        if (current.pendingLocalEdit !== plan || current.busy || turnJob?.isActive == true) return
        if (!_state.compareAndSet(current, current.copy(pendingLocalEdit = null))) return
        turnJob = scope.launch {
            if (repo.snapshot(conversationId) != plan.before) {
                notice("Szkic zmienił się. Sprawdź składniki i ponów polecenie.", NoticeLevel.WARN)
                refresh()
                return@launch
            }
            when (val edit = plan.editor) {
                null -> runTurn("Zmieniam szkic…") { brain.dictate(conversationId, plan.text) }
                is EditorChange.Remove -> removeIngredient(edit.index)
                is EditorChange.RemoveSkipped -> {
                    if (skippedIndices() == edit.indices) removeSkipped()
                    else notice("Lista pominiętych pozycji zmieniła się. Sprawdź szkic.", NoticeLevel.WARN)
                }
                is EditorChange.Replace -> {
                    replaceProduct(edit.index, edit.name, true, edit.product)
                    closeVariants()
                }
            }
        }
    }

    fun dictate(text: String) = send(com.bioos.domain.kitchen.IngredientDictation.speechInput(text), askAi = false)

    suspend fun sendForVoice(
        text: String, spokenAtMs: Long? = null, askAi: Boolean = com.bioos.BuildConfig.BUILD_TYPE != "gpt"
    ): com.bioos.domain.voice.BrainReply = voiceTurn(text, spokenAtMs) { askAi }

    private suspend fun voiceTurn(
        text: String, spokenAtMs: Long?, chatAllowed: () -> Boolean
    ): com.bioos.domain.voice.BrainReply {
        if (_state.value.busy) return com.bioos.domain.voice.BrainReply("", "Asystent jeszcze odpowiada na poprzednią wiadomość — poczekaj chwilę.")
        tryAnswerOpenQuestion(text, spokenAtMs)?.let { return com.bioos.domain.voice.BrainReply(it) }
        val before = repo.snapshot(conversationId)
        // poprawki, zamiany i usunięcia z mowy rozwiązuje KOD (nazwa → pozycja szkicu), nie model: „zamień X na Y”, „usuń X”, „nie, to było X”
        val modelText = com.bioos.domain.kitchen.IngredientDictation.speechInput(text)
        com.bioos.domain.kitchen.SpeechEdits.parse(text)?.let { edit ->
            val draftNow = session.drafts.load()
            val lines = DraftEvaluator.evaluate(draftNow, session.catalog.all().associateBy { it.id }, exclusions()).lines
            when (val o = com.bioos.domain.kitchen.SpeechEditRunner.run(edit, session.executor, lines, draftNow.portions)) {
                is com.bioos.domain.kitchen.SpeechEditRunner.Outcome.Done -> {
                    refresh()
                    if (edit is com.bioos.domain.kitchen.SpeechEdit.Remove && o.result is ToolResult.Ok) com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.SPEECH, edit.target, com.bioos.domain.quality.OriginalStatus.SURE, null, null, com.bioos.domain.quality.ChosenKind.REMOVED)
                    return com.bioos.domain.voice.BrainReply(o.result.message)
                }
                is com.bioos.domain.kitchen.SpeechEditRunner.Outcome.Empty -> return com.bioos.domain.voice.BrainReply(o.message)
            }
        }
        // sprawdzenie transkryptu: niepewne słowa (nie pasują do żadnej znanej marki ani nazwy) zatrzymują wysyłkę, dopóki użytkownik nie potwierdzi albo nie poprawi tekstu — nic nie jest podmieniane po cichu
        val terms = voiceTerms?.let { runCatching { it() }.getOrNull() }
        if (terms != null) {
            val review = com.bioos.domain.voice.TranscriptChecker.analyze(modelText, terms)
            if (review.needsReview) {
                val turn = currentCoroutineContext()[VoiceTurn]
                turn?.checkOwner(conversationId)
                reviews.addLast(ReviewCard(VoiceReviewState(modelText, review), turn))
                showNextReview()
                return com.bioos.domain.voice.BrainReply("Sprawdź transkrypt na ekranie.")
            }
        }
        if (!chatAllowed() || (com.bioos.BuildConfig.BUILD_TYPE == "gpt" && brain.isDictation(modelText))) {
            val turn = runTurn("Dobieram produkty do szkicu…") { brain.dictate(conversationId, modelText) }
                ?: return com.bioos.domain.voice.BrainReply("", _state.value.error?.message)
            return com.bioos.domain.voice.BrainReply(VoiceSummary.of(turn), turn.error,
                added = rememberAdds(before, turn), ignored = turn.ignored)
        }
        val r = runTurn("AI przygotowuje odpowiedź…") {
            val voice = currentCoroutineContext()[VoiceTurn]
            brain.send(conversationId, modelText, fromSpeech = true, onSpeechStored = { messageId ->
                afterSpeechRetry = voice?.finishRecording
                speechRetry = { requested -> requested == messageId && chatAllowed() }
            }, chatAllowed = chatAllowed)
        }
            ?: return com.bioos.domain.voice.BrainReply("", _state.value.error?.message ?: "Nie udało się przetworzyć wypowiedzi (szczegóły w czacie).")
        if (r.error != null) return com.bioos.domain.voice.BrainReply("", r.error)
        val added = rememberAdds(before, r)
        return com.bioos.domain.voice.BrainReply(VoiceSummary.of(r), added = added, ignored = r.ignored)
    }

    /** Predykat „słowo pasuje do znanego produktu” (nazwa, alias albo marka z bazy użytkownika) — dla bramki dodań z mowy. */
    suspend fun knownWordPredicate(): (String) -> Boolean {
        val tokens = session.catalog.all().flatMap { p -> com.bioos.domain.products.PolishText.tokens(p.name) + p.aliases.flatMap { com.bioos.domain.products.PolishText.tokens(it) } + p.brand?.let { com.bioos.domain.products.PolishText.tokens(it) }.orEmpty() }.filter { it.length >= 3 }.toSet()
        return { w -> val t = com.bioos.domain.products.PolishText.tokens(w).firstOrNull().orEmpty(); t.length >= 3 && tokens.any { com.bioos.domain.products.ProductSearch.tokenScore(t, it) >= 0.8 } }
    }

    private data class SpeechAddition(
        val before: KitchenRepository.Snapshot, val after: KitchenRepository.Snapshot, val refs: List<AddedRef>
    )
    private val additions = ArrayDeque<SpeechAddition>()

    private suspend fun rememberAdds(before: KitchenRepository.Snapshot, turn: TurnResult): List<AddedRef> {
        val after = repo.snapshot(conversationId)
        val old = before.draft
        val new = after.draft
        val extra = new.ingredients.drop(old.ingredients.size)
        // Każde dodanie zapisuje szkic raz. Mieszana tura i zmiana istniejącej linii nie są dodaniem.
        if (extra.isEmpty() || after.version - before.version != extra.size.toLong() ||
            turn.actions.count { it.call is ToolCall.AddIngredient } < extra.size ||
            new.ingredients.take(old.ingredients.size) != old.ingredients ||
            new.copy(ingredients = old.ingredients, options = old.options, pendingQuantities = old.pendingQuantities) != old
        ) return emptyList()
        val refs = extra.map { AddedRef(it.name, it.grams, after.version) }
        if (additions.lastOrNull()?.after != before) additions.clear()
        additions.addLast(SpeechAddition(before, after, refs))
        if (additions.size > 50) additions.removeFirst()
        return refs
    }

    /** Przywracamy wyłącznie cały, nienaruszony ciąg ostatnich dodań. */
    suspend fun undoSpeechAdds(refs: List<AddedRef>): Int {
        if (refs.isEmpty() || _state.value.busy) return 0
        val batches = additions.takeLastWhile { batch -> batch.refs.first().version in refs.map { it.version } }
        if (batches.isEmpty() || batches.flatMap { it.refs } != refs.takeLast(batches.sumOf { it.refs.size })) return 0
        val restored = repo.restoreIfUnchanged(conversationId, batches.last().after, batches.first().before.draft)
            ?: return 0
        repeat(batches.size) { additions.removeLast() }
        if (additions.isNotEmpty()) additions.addLast(additions.removeLast().copy(after = restored))
        refresh()
        return batches.sumOf { it.refs.size }
    }

    // ---------- kolejka „do uzupełnienia” ----------

    /** Pytanie, na które odpowiada kolejna wypowiedź: ostatnio otwarte, a jeśli go już nie ma — ostatnia otwarta pozycja. */
    private fun currentQuestion(): com.bioos.domain.kitchen.PendingItem? {
        val open = _state.value.pending.filter { it.open }
        val cur = session.executor.queueState()?.current
        return open.firstOrNull { com.bioos.domain.kitchen.PendingState.key(it.name) == cur } ?: open.lastOrNull()
    }

    /**
     * Wypowiedź przy otwartym pytaniu: najpierw próba odpowiedzi na TO pytanie („tak”, „pierwszy”, „200 gramów”, „potem”…) — tylko przy jednoznacznym dopasowaniu;
     * inaczej null = nowy składnik (idzie do asystenta), a pytanie zostaje otwarte. Zwraca krótki tekst potwierdzenia (do czytania głosem) albo null.
     */
    suspend fun tryAnswerOpenQuestion(text: String, spokenAtMs: Long? = null): String? {
        refresh()
        if (com.bioos.domain.kitchen.DraftCorrection.parse(text) != null) return null
        val item = currentQuestion() ?: return null
        val ans = com.bioos.domain.kitchen.AnswerMatcher.match(text, item) ?: return null
        // Stara odpowiedź pasująca do pytania nie rozpoczyna też nowej tury u asystenta.
        val asked = synchronized(questionSince) { questionSince[com.bioos.domain.kitchen.PendingState.key(item.name)] }
        if (spokenAtMs != null && asked != null && spokenAtMs < asked) return ""
        val reply = when (ans) {
            is com.bioos.domain.kitchen.PendingAnswer.Pick -> { resolvePending(item.id, item.options[ans.index]); "Wybrano: ${item.options[ans.index].displayName}." }
            is com.bioos.domain.kitchen.PendingAnswer.Grams,
            is com.bioos.domain.kitchen.PendingAnswer.Pieces -> {
                val grams = (ans as? com.bioos.domain.kitchen.PendingAnswer.Grams)?.grams
                val pieces = (ans as? com.bioos.domain.kitchen.PendingAnswer.Pieces)?.count
                val before = _state.value.draft.ingredients.getOrNull(item.id - 1)
                val product = _state.value.evaluation?.lines?.getOrNull(item.id - 1)?.product
                val weight = product?.pieceWeightG?.takeIf { it.isFinite() && it > 0 && !product.pieceWeightAi &&
                    !com.bioos.domain.kitchen.AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product) }
                if (pieces != null && weight == null) {
                    "Nie znam wiarygodnej masy sztuki. Podaj masę w gramach."
                } else {
                    setAmount(item.id, grams, pieces)
                    val after = _state.value.draft.ingredients.getOrNull(item.id - 1)
                    if (after == null || before?.productId != after.productId || after.grams <= 0 ||
                        after.grams != (grams ?: (checkNotNull(pieces) * checkNotNull(weight)))) {
                        "Nie udało się ustawić ilości. Sprawdź gramaturę."
                    } else {
                        val shown = after.grams.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
                        "Ustawiono ${item.name} na $shown g."
                    }
                }
            }
            com.bioos.domain.kitchen.PendingAnswer.Skip -> { skipPending(item.id); "Pominięto: ${item.name}." }
        }
        // ślad w transkrypcie (odpowiedź kodu, bez modelu)
        repo.append(conversationId, com.bioos.domain.kitchen.ChatRole.USER, text)
        repo.append(conversationId, com.bioos.domain.kitchen.ChatRole.ASSISTANT, reply + " " + com.bioos.domain.kitchen.PendingQueue.counter(_state.value.pending).let { c -> if (c.isEmpty()) "Nic nie czeka na uzupełnienie." else c.replaceFirstChar { it.uppercase() } + "." })
        refresh()
        return reply
    }

    suspend fun skipPending(id: Int) { runCall(ToolCall.PendingSkip(id)); refresh() }

    /** „Przywróć”: pominięta pozycja wraca do otwartych. */
    suspend fun restorePending(id: Int) {
        val item = _state.value.pending.firstOrNull { it.id == id } ?: return
        session.executor.queueState()?.skipped?.remove(com.bioos.domain.kitchen.PendingState.key(item.name))
        refresh()
    }

    /** Rozstrzygnięcie pozycji kolejki wybranym produktem (zapis produktu z bazy PL/internetu i podstawienie z zachowaną gramaturą). */
    suspend fun resolvePending(id: Int, product: ProductData) {
        val item = _state.value.pending.firstOrNull { it.id == id } ?: return
        session.executor.queueState()?.skipped?.remove(com.bioos.domain.kitchen.PendingState.key(item.name))
        // pozycja ze znanym produktem (brak gramów / rozstrzygnięta) = zamiana wariantu; nieznana albo „do wyboru” = przypisanie produktu
        replaceProduct(id, item.name, item.status == com.bioos.domain.kitchen.PendingStatus.NEEDS_AMOUNT || item.status == com.bioos.domain.kitchen.PendingStatus.RESOLVED, product)
    }

    /** Koniec rozmowy: lista przeglądu (ten sam komponent co po „Koniec / podsumuj”). Przy przepisie wieloporcjowym domyślnie podstawia 1 porcję. */
    fun openReview() {
        scope.launch {
            refresh()
            _state.update { s ->
                val portions = s.draft.portions?.takeIf { it > 1 }
                val totalG = s.evaluation?.calculation?.let { com.bioos.domain.dishes.PortionCalc.storedFrom(it, it.draft.name).weightG }
                val defaultGrams = if (!s.wholeMealSelected && s.eatenGramsText.isBlank() && portions != null && totalG != null && totalG > 0) {
                    Math.round(totalG.toDouble() / portions).coerceAtLeast(1L).toString()
                } else s.eatenGramsText
                s.copy(showReview = true, eatenGramsText = defaultGrams)
            }
        }
    }
    fun closeReview() = _state.update { it.copy(showReview = false) }

    /** Usuwa pominięte pozycje ze szkicu (jawnie, na polecenie użytkownika) — dopiero wtedy szkic może zostać zapisany. */
    suspend fun removeSkipped() {
        val skipped = skippedIndices()
        skipped.forEach { runCall(ToolCall.RemoveIngredient(it.toString())) }
        if (skipped.isNotEmpty()) notice("Usunięto pominięte pozycje (${skipped.size}).", NoticeLevel.OK)
        refresh()
    }

    fun setAskMode(mode: com.bioos.domain.kitchen.AskMode) { askModeSetting?.set(mode); _state.update { it.copy(askMode = mode) } }

    /** Karta „brak ilości”: ustawia ilość składnika czekającego w szkicu (gramy albo sztuki; sztuki przelicza kod z wagi sztuki). */
    suspend fun setAmount(lineIndex: Int, grams: Double?, pieces: Double?) {
        if (grams == null && pieces == null) { notice("Wpisz ilość większą od zera.", NoticeLevel.WARN); return }
        runCall(ToolCall.ChangeAmount(lineIndex.toString(), Quantity(grams = grams, pieces = pieces)))
        refresh()
    }

    // ---------- sprawdzenie transkryptu z mikrofonu ----------

    /** „Tak, o to chodziło”: zamienia WYBRANE słowa na podpowiedź (jedno stuknięcie użytkownika) i analizuje tekst jeszcze raz. */
    suspend fun applyVoiceSuggestion(s: com.bioos.domain.voice.PhoneticSuggestion) {
        val cur = _state.value.voiceReview ?: return
        updateReview(com.bioos.domain.voice.TranscriptChecker.apply(cur.text, s))
    }

    /** Ręczna poprawka tekstu w polu (zanim trafi do asystenta). */
    suspend fun editVoiceReview(text: String) = updateReview(text)

    /** Akcje są związane z kartą widoczną podczas renderowania, także przy identycznym tekście. */
    fun reviewActions(state: VoiceReviewState? = _state.value.voiceReview): VoiceReviewActions {
        val id = state?.cardId
        return VoiceReviewActions(
            send = { if (isCurrent(id)) sendVoiceReview() },
            dismiss = { if (isCurrent(id)) dismissVoiceReview() },
            edit = { if (isCurrent(id)) editVoiceReview(it) },
            suggest = { if (isCurrent(id)) applyVoiceSuggestion(it) }
        )
    }

    private fun isCurrent(id: Any?) = id != null && reviews.firstOrNull()?.state?.cardId === id

    private class ReviewCard(var state: VoiceReviewState, val turn: VoiceTurn?)
    private val reviews = ArrayDeque<ReviewCard>()

    private fun showNextReview() {
        while (reviews.firstOrNull()?.turn?.active?.invoke() == false) reviews.removeFirst()
        _state.update { it.copy(voiceReview = reviews.firstOrNull()?.state) }
    }

    private suspend fun updateReview(text: String) {
        val card = reviews.firstOrNull() ?: return
        val terms = voiceTerms?.let { runCatching { it() }.getOrNull() }
        val review = terms?.let { com.bioos.domain.voice.TranscriptChecker.analyze(text, it) } ?: com.bioos.domain.voice.TranscriptReview(text, emptyList())
        if (card !== reviews.firstOrNull()) return
        card.state = card.state.copy(text = text, review = review)
        showNextReview()
    }

    /** Potwierdzenie transkrypcji jest lokalne i nie udziela zgody na AI. */
    fun sendVoiceReview() {
        if (_state.value.busy || turnJob?.isActive == true) return
        val card = reviews.removeFirstOrNull() ?: return
        showNextReview()
        val text = card.state.text.trim()
        val source = card.turn
        if (text.isEmpty() || source?.active?.invoke() == false) return
        turnJob = scope.launch {
            withContext(source ?: kotlin.coroutines.EmptyCoroutineContext) {
                source?.checkOwner(conversationId)
                if (tryAnswerOpenQuestion(text) != null) return@withContext
                val before = repo.snapshot(conversationId)
                val result = runTurn("Szukam składników w katalogu…") { brain.dictate(conversationId, text) }
                    ?: return@withContext
                source?.reviewed?.invoke(text, rememberAdds(before, result))
            }
        }
    }

    fun dismissVoiceReview() {
        reviews.removeFirstOrNull()
        showNextReview()
    }

    fun retry() {
        if (_state.value.busy) return
        if (turnJob?.isActive == true) return
        val allowed = speechRetry
        val complete = afterSpeechRetry
        turnJob = scope.launch {
            var spoken = false
            val result = runTurn("AI przygotowuje odpowiedź…") {
                brain.retryLast(conversationId) { id -> allowed(id).also { if (it) spoken = true } }
            }
            if (spoken && result != null && result.error == null && allowed === speechRetry) {
                complete?.invoke()
                afterSpeechRetry = null
                speechRetry = { false }
            }
        }
    }

    fun cancel() { turnJob?.cancel() }

    /** @return wynik tury albo null, gdy tura się nie powiodła (błąd jest już w stanie czatu). */
    private suspend fun runTurn(label: String, block: suspend () -> TurnResult): TurnResult? {
        // wybory czekające na odpowiedź (kilka pasujących produktów) przeżywają kolejne wiadomości: linia „do wyboru” nie może po cichu zamienić się w „nie znaleziono”
        _state.update { it.copy(busy = true, busyLabel = label, error = null, notices = emptyList(), questions = it.questions.filter { q -> q is Question.Choose || q is Question.ChooseOnline }, lastActions = emptyList(), lastIgnored = emptyList()) }
        try {
            val r = block()
            applyTurn(r)
            return r
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                _state.update { it.copy(busy = false, busyLabel = null, notices = listOf(Notice("Anulowano. Twoja wiadomość jest zapisana — możesz ją ponowić.", NoticeLevel.WARN))) }
                refresh()
            }
            throw e
        } catch (e: Exception) {
            com.bioos.core.log.BioLog.e("Tura rozmowy nie powiodła się", e)
            _state.update { it.copy(busy = false, busyLabel = null, error = ChatError(ErrorKind.OTHER, "Nieoczekiwany błąd: ${e.message ?: e::class.simpleName}")) }
            refresh()
        }
        return null
    }

    private suspend fun applyTurn(r: TurnResult) {
        val notes = buildList {
            // tryb offline też ustawia usedFallback, ale przyczyną jest brak sieci (baner „Tryb offline”), nie zły format odpowiedzi
            if (r.usedFallback && !r.offline) add(Notice("Odpowiedź AI miała zły format (po ponowieniu), więc użyto prostych reguł: rozpoznawana jest tylko lista składników z ilościami. Sprawdź szkic.", NoticeLevel.WARN))
            if (r.numbersRemoved > 0) add(Notice("Model podał liczby odżywcze — usunięto je z odpowiedzi. Prawdziwe wartości są w szkicu obok (liczy je aplikacja z bazy produktów).", NoticeLevel.INFO))
        }
        val freshQuestions = ordered(questionsOf(r.actions))
        _state.update {
            it.copy(
                proposal = r.proposal ?: it.proposal, proposalFit = if (r.proposal != null) null else it.proposalFit, offline = r.offline,
                busy = false, busyLabel = null,
                error = r.error?.let { m -> ChatError(r.errorKind ?: ErrorKind.OTHER, m, r.errorDetails) },
                notices = notes, lastActions = r.actions, lastIgnored = r.ignored, rawResponses = r.rawResponses,
                searchPanel = r.actions.mapNotNull { a -> a.result as? ToolResult.SearchResults }.lastOrNull()?.let { SearchPanel(it.query, it.brand, it.items) } ?: it.searchPanel,
                checkedSources = r.actions.mapNotNull { a -> (a.result as? ToolResult.UnknownProduct)?.checked?.takeIf { c -> c.isNotEmpty() } }.firstOrNull() ?: it.checkedSources,
                questions = freshQuestions.let { fresh -> fresh + it.questions.filter { old -> (old is Question.Choose || old is Question.ChooseOnline) && fresh.none { n -> n.targetNames().any { a -> old.targetNames().any { it.equals(a, ignoreCase = true) } } } } }
            )
        }
        refresh()
    }

    /** Kolejność opcji wyboru wg użycia („Moje domyślne”, ostatnio użyte, najczęstsze); tylko kolejność — nic nie jest wybierane. */
    private suspend fun ordered(qs: List<Question>): List<Question> = qs.map { q ->
        when (q) {
            is Question.Choose -> q.copy(candidates = session.catalog.orderByUsage(q.candidates, (q.call as? ToolCall.AddIngredient)?.product.orEmpty()))
            is Question.ChooseOnline -> q.copy(candidates = session.catalog.orderByUsage(q.candidates, q.name))
            else -> q
        }
    }

    private fun questionsOf(actions: List<ActionLine>): List<Question> = actions.mapNotNull { a ->
        val call = a.call ?: return@mapNotNull null
        when (val res = a.result) {
            is ToolResult.Ok -> if (call is ToolCall.AddIngredient && res.alternatives.isNotEmpty() && res.alternativeFor != null)
                Question.Alternatives(res.alternativeFor, res.alternatives, "Wybór: ${res.alternatives.joinToString(" / ") { it.displayName }} zamiast domyślnego produktu — dotknij, żeby zamienić.") else null
            is ToolResult.Ambiguous -> if (call is ToolCall.AddIngredient || call is ToolCall.ReplaceIngredient) Question.Choose(call, res.candidates, res.message) else null
            is ToolResult.NeedPieceWeight -> Question.PieceWeight(call, res.product, res.message)
            is ToolResult.AmbiguousOnline -> when (call) {
                is ToolCall.AddIngredient -> Question.ChooseOnline(null, call, call.product, res.candidates, res.attribution, res.message)
                is ToolCall.ResolveMissing -> Question.ChooseOnline(call.lineIndex, null, call.name, res.candidates, res.attribution, res.message)
                else -> null
            }
            is ToolResult.NeedProductName -> Question.BrandOnly(res.brand, res.quantity, res.suggestions, res.message)
            is ToolResult.UnknownProduct -> if (res.addedAsUnknown) null else Question.Unknown(res.name, res.message) // dodane jako nieznane → karta „Brakujące produkty”
            else -> null
        }
    }

    fun setShowRaw(v: Boolean) = _state.update { it.copy(showRaw = v) }

    // ---------- odpowiedzi na pytania asystenta ----------

    private suspend fun runCall(call: ToolCall) {
        val result = session.executor.execute(call, localOnly = true)
        val line = ActionLine(call::class.simpleName.orEmpty(), result::class.simpleName.orEmpty(), result.message, call, result)
        val level = when (result) { is ToolResult.Rejected, is ToolResult.Excluded -> NoticeLevel.ERROR; else -> NoticeLevel.OK }
        val qs = ordered(questionsOf(listOf(line)))
        _state.update { it.copy(lastActions = it.lastActions + line, notices = it.notices + Notice(result.message, level), questions = it.questions + qs) }
    }

    /**
     * „Wpisz inny produkt / szukaj” na karcie wyboru: fraza przechodzi przez TEN SAM rozstrzygacz co każde dodanie (nic nie jest wybierane po cichu — wynik wraca jako pewne dodanie,
     * nowy wybór albo „nieznane”). Dotychczasowe pytanie jest zastąpione; czekająca pozycja „do wyboru” z poprzednią nazwą znika dopiero po udanym dodaniu.
     */
    suspend fun searchAnother(q: Question, text: String) {
        val phrase = text.trim()
        if (phrase.isEmpty()) { notice("Wpisz nazwę produktu.", NoticeLevel.WARN); return }
        val oldCall = when (q) { is Question.Choose -> q.call as? ToolCall.AddIngredient; is Question.ChooseOnline -> q.call as? ToolCall.AddIngredient; else -> null }
        val oldName = oldCall?.product ?: (q as? Question.ChooseOnline)?.name
        _state.update { it.copy(questions = it.questions - q, busy = true, busyLabel = "Szukam „$phrase”…") }
        try {
            if (oldCall != null) runCall(oldCall.copy(product = phrase, productId = null))
            else if (q is Question.ChooseOnline && q.lineIndex != null) runCall(ToolCall.ResolveMissing(q.lineIndex, phrase))
            else { notice("Nie można wyszukać innego produktu dla tego pytania.", NoticeLevel.WARN); return }
            // jeśli nowe wyszukiwanie coś dodało, usuwamy czekającą pozycję „do wyboru” z poprzednią nazwą (bez duplikatu)
            val added = (_state.value.lastActions.lastOrNull()?.result as? ToolResult.Ok)?.let { it.origin != null || it.draftChanged } == true
            if (added && oldName != null && !oldName.equals(phrase, ignoreCase = true)) {
                refresh()
                val parked = _state.value.evaluation?.lines?.firstOrNull { !it.known && it.name.equals(oldName, ignoreCase = true) }
                if (parked != null) runCall(ToolCall.RemoveIngredient(parked.index.toString()))   // po numerze: nazwa bywa niejednoznaczna (np. „mleko” i „Mleko 3,2%”)
            }
        } finally {
            _state.update { it.copy(busy = false, busyLabel = null) }
            refresh()
        }
    }

    /** Wybór konkretnego produktu z listy kandydatów (dokładnie ten produkt, bez ponownego szukania po nazwie). */
    suspend fun choose(q: Question.Choose, product: ProductData) {
        _state.update { it.copy(questions = it.questions - q) }
        val call = when (val c = q.call) {
            // nazwa z wypowiedzi zostaje: dzięki niej wybór trafia do linii „do wyboru” czekającej w szkicu (bez duplikatu)
            is ToolCall.AddIngredient -> c.copy(productId = product.id)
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
        com.bioos.domain.kitchen.AssumedCulinaryMeasures.implausiblePieceWeightError(q.product, grams)?.let {
            notice(it, NoticeLevel.ERROR); return
        }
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
    /** „X lub Y”: zamiana domyślnego produktu na alternatywę jednym stuknięciem (gramatura zostaje); poprzedni produkt zostaje alternatywą. */
    suspend fun swapAlternative(q: Question.Alternatives, alt: ProductData) {
        refresh()
        val line = _state.value.evaluation?.lines?.firstOrNull { it.product?.id == q.forProductId } ?: run { notice("Tego składnika nie ma już w szkicu.", NoticeLevel.WARN); return }
        val old = line.product!!
        _state.update { it.copy(questions = it.questions - q) }
        runCall(ToolCall.SwapVariant(line.index, alt.id, old.name))
        refresh()
        val swapped = _state.value.evaluation?.lines?.getOrNull(line.index - 1)?.product?.id == alt.id
        if (swapped) _state.update { it.copy(questions = it.questions + Question.Alternatives(alt.id, (listOf(old) + q.alternatives).filter { p -> p.id != alt.id }, q.text)) }
    }

    suspend fun chooseOnline(q: Question.ChooseOnline, product: ProductData) {
        _state.update { it.copy(questions = it.questions - q) }
        val adopted = session.catalog.adopt(product)
        if (adopted == null) { notice("Nie udało się zapisać „${product.name}” — dane z internetu są niespójne.", NoticeLevel.ERROR); refresh(); return }
        val call = when {
            q.lineIndex != null -> ToolCall.AssignProduct(q.lineIndex, adopted.id, q.name)
            q.call is ToolCall.AddIngredient -> q.call.copy(productId = adopted.id)
            else -> return
        }
        runCall(call)
        refresh()
    }

    /** Zgoda (albo odmowa) na szukanie w internecie przy pierwszym użyciu / zmiana przełącznika w czacie. */
    suspend fun setOnline(enabled: Boolean) {
        session.catalog.setOnlineEnabled(enabled)
        _state.update { it.copy(askOnline = false) }
        refresh() // dokończenie wiszących składników po włączeniu robi obserwator przełącznika (init), z dowolnego miejsca
    }

    fun dismissAskOnline() = _state.update { it.copy(askOnline = false) }

    /**
     * „Szukaj…” z karty brakujących produktów (i automatycznie po włączeniu szukania w internecie): każdy nieznany składnik idzie przez drabinę wykonawcy
     * (baza społeczności PL → internet po nazwie, jeśli włączony → szacunek AI) — bez pytań. Jedno trafienie → przypisanie jako „do sprawdzenia”;
     * niejednoznaczne → pytanie z kandydatami; nic → składnik zostaje nieznany. Na końcu JEDNO podsumowanie (z kodu); szkic jest od razu zaktualizowany.
     */
    suspend fun searchMissing() {
        val cat = session.catalog
        if (cat.onlineEnabled() == null) { _state.update { it.copy(askOnline = true) }; return } // pierwsze użycie: pytamy o zgodę na internet
        refresh()
        val unknown = _state.value.missing
        if (unknown.isEmpty()) return
        _state.update { it.copy(busy = true, busyLabel = "Szukam produktów…", error = null) }
        val unknownChecked = mutableListOf<List<String>>()
        val origins = mutableListOf<com.bioos.domain.kitchen.AddOrigin>(); val notFound = mutableListOf<String>(); val toChoose = mutableListOf<String>()
        val questions = mutableListOf<Question>(); val notes = mutableListOf<String>()
        try {
            for (line in unknown) {
                val call = ToolCall.ResolveMissing(line.index, line.name)
                when (val r = session.executor.execute(call)) {
                    is ToolResult.Ok -> r.origin?.let { origins += it }
                    is ToolResult.AmbiguousOnline -> { toChoose += line.name; questions += questionsOf(listOf(ActionLine("ResolveMissing", "AmbiguousOnline", r.message, call, r))) }
                    is ToolResult.UnknownProduct -> { notFound += line.name; unknownChecked += r.checked; r.message.substringAfter("żadnym źródle.", "").trim().takeIf { it.isNotEmpty() }?.let { notes += it } }
                    else -> notFound += line.name
                }
            }
        } finally {
            _state.update { it.copy(busy = false, busyLabel = null) }
        }
        val onlineOff = cat.onlineEnabled() != true
        val summary = buildString {
            append(com.bioos.domain.kitchen.AddSummary.of(origins) ?: "Nie dodano żadnego składnika.")
            if (toChoose.isNotEmpty()) append(" Wybierz właściwy produkt dla: ${toChoose.joinToString()} (karta poniżej).")
            if (notFound.isNotEmpty()) append(" Nie znaleziono: ${notFound.joinToString()} — zeskanuj kod, dodaj ręcznie albo pomiń.")
            notes.distinct().forEach { append(" $it") }
            if (onlineOff && notFound.isNotEmpty()) append(" Szukanie w internecie jest wyłączone — włącz je, żeby spróbować jeszcze raz.")
        }
        repo.append(conversationId, com.bioos.domain.kitchen.ChatRole.ASSISTANT, summary)
        val seen = unknownChecked.firstOrNull { it.isNotEmpty() }
        _state.update { it.copy(questions = it.questions + questions, checkedSources = seen ?: it.checkedSources) }
        refresh()
    }

    fun showMoreResults() = _state.update { s -> s.searchPanel?.let { p -> s.copy(searchPanel = p.copy(shown = p.shown + SearchPanel.PAGE)) } ?: s }
    fun closeResults() = _state.update { it.copy(searchPanel = null) }

    /** „Dodaj” przy pozycji listy wyników: ilość w gramach; produkt z bazy PL jest zapisywany jako „do potwierdzenia” (ten sam tor co reszta). */
    suspend fun addFromSearch(product: ProductData, gramsText: String) {
        val grams = parseNumber(gramsText)
        if (grams == null || grams <= 0.0) { notice("Podaj ilość w gramach (liczba większa od 0).", NoticeLevel.ERROR); return }
        val saved = if (product.id == 0L) session.catalog.adopt(product) else product
        if (saved == null) { notice("Nie udało się zapisać „${product.name}” — dane są niespójne.", NoticeLevel.ERROR); return }
        runCall(ToolCall.AddIngredient(saved.name, Quantity(grams = grams), saved.id))
        refresh()
    }

    /** Waga sztuki z szacunku AI: [gramsText] = nowa waga (popraw) albo null = potwierdź bieżącą. Zapis ręczny zdejmuje znacznik „!”. */
    suspend fun setPieceWeight(productId: Long, gramsText: String?) {
        val p = session.catalog.all().firstOrNull { it.id == productId } ?: return
        val grams = if (gramsText != null) parseNumber(gramsText) else p.pieceWeightG
        if (grams == null || grams <= 0.0) { notice("Podaj wagę jednej sztuki w gramach (liczba większa od 0).", NoticeLevel.ERROR); return }
        runCall(ToolCall.SetPieceWeight(p.name, grams, p.id))
        refresh()
    }

    /** Odpowiedź na „Który produkt marki X?”: składnik „<nazwa> <marka>” z ilością z pierwotnego polecenia (idzie przez zwykłą drabinę wyszukiwania). */
    suspend fun answerBrand(q: Question.BrandOnly, productName: String) {
        val name = productName.trim()
        if (name.length < 2) { notice("Wpisz nazwę produktu (np. serek wiejski).", NoticeLevel.ERROR); return }
        _state.update { it.copy(questions = it.questions - q) }
        runCall(ToolCall.AddIngredient("$name ${q.brand}", q.quantity))
        refresh()
    }

    /** „Inny wariant”: szuka pozostałych wariantów produktu składnika (Twoje produkty + polska baza społeczności) i otwiera listę. */
    suspend fun openVariants(lineIndex: Int) {
        val line = _state.value.evaluation?.lines?.firstOrNull { it.index == lineIndex } ?: return
        val p = line.product ?: return
        val family = com.bioos.domain.products.VariantRank.familyQuery(p)       // sam rdzeń nazwy: warianty także innych marek i bazy startowej
        val withBrand = com.bioos.domain.products.VariantRank.coreQuery(p)      // rdzeń + marka: warianty tej samej marki
        // WSZYSTKIE źródła: własne, startowe, zapisane z internetu (baza produktów) + polska baza społeczności; wariant tej samej marki najpierw
        val local = com.bioos.domain.products.ProductSearch.search(family, session.catalog.all(), limit = 60).map { it.product }
        val community = session.catalog.searchCommunity(withBrand) + session.catalog.searchCommunity(family)
        val found = local + community
        var others = com.bioos.domain.products.VariantRank.otherVariants(p, found.filter { ExclusionFilter.matchProduct(it, exclusions()) == null })
        val checked = mutableListOf("Twoje produkty i baza startowa", "baza PL")
        // internet (Open Food Facts po nazwie) — tylko przy włączonym przełączniku; wyniki trafiają do listy jako „do potwierdzenia” (zapis dopiero po wyborze)
        if (others.isEmpty() && session.catalog.onlineEnabled() == true) {
            checked += "internet"
            (session.catalog.searchOnline(family) as? com.bioos.domain.kitchen.OnlineLookup.Hits)?.let { f ->
                others = com.bioos.domain.products.VariantRank.otherVariants(p, f.products.filter { ExclusionFilter.matchProduct(it, exclusions()) == null })
            }
        }
        // kandydaci z nierozstrzygniętego wyboru dla tej samej rodziny produktu też są wariantami — lista nie może być pusta, gdy są kandydaci
        if (others.isEmpty()) {
            val pending = _state.value.questions.flatMap { q -> when (q) { is Question.Choose -> q.candidates; is Question.ChooseOnline -> q.candidates; else -> emptyList() } }
            others = pending.filter { it.id != p.id }.distinctBy { it.id to it.name }
        }
        // kandydaci tej samej kategorii z różnych źródeł (rozpoznawacz + baza PL), np. inne coli, mleka, jogurty — bez tego produktu i bez już pokazanych wariantów
        val category = com.bioos.domain.products.VariantCategory.genericFor(p)
        val categoryItems = if (category == null) emptyList() else {
            val fromResolver = when (val r = session.catalog.previewShared(category)) { is com.bioos.domain.kitchen.SharedResolution.Sure -> listOf(r.product); is com.bioos.domain.kitchen.SharedResolution.Choose -> r.options; else -> emptyList() }
            val fromCommunity = session.catalog.searchCommunityAll(category, 8)
            fun key(x: ProductData) = com.bioos.domain.products.PolishText.fold(x.name) + "|" + com.bioos.domain.products.PolishText.fold(x.brand.orEmpty())
            val shown = (others + p).map { key(it) }.toSet()
            (fromResolver + fromCommunity).filter { ExclusionFilter.matchProduct(it, exclusions()) == null && key(it) !in shown }.distinctBy { key(it) }.take(8)
        }
        _state.update { it.copy(variants = VariantsPanel(lineIndex, line.name, others, checked = checked, category = category, categoryItems = categoryItems)) }
    }

    fun closeVariants() = _state.update { it.copy(variants = null) }

    /** Katalog produktów rozmowy (ten sam co w czacie) — dla wspólnego paska wyboru produktu. */
    val catalog: com.bioos.domain.kitchen.ProductCatalog get() = session.catalog

    /**
     * „Zmień produkt” (pasek wyboru): zapis wybranego produktu (z bazy PL / internetu jako „do potwierdzenia”) i podstawienie w linii szkicu; gramatura zostaje.
     * Linia z produktem → zamiana wariantu, linia nieznana → przypisanie. Wykluczenia i zgodność nazwy sprawdza wykonawca.
     */
    suspend fun replaceProduct(lineIndex: Int, lineName: String, hasProduct: Boolean, product: ProductData) {
        val saved = if (product.id == 0L) session.catalog.adopt(product) else product
        if (saved == null) { notice("Nie udało się zapisać produktu „${product.name}”.", NoticeLevel.ERROR); return }
        val before = _state.value.evaluation?.lines?.firstOrNull { it.index == lineIndex }?.product
        runCall(if (hasProduct) ToolCall.SwapVariant(lineIndex, saved.id, lineName) else ToolCall.AssignProduct(lineIndex, saved.id, lineName))
        com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.CHAT, lineName, if (hasProduct) com.bioos.domain.quality.OriginalStatus.SURE else com.bioos.domain.quality.OriginalStatus.UNKNOWN,
            before?.id, before?.source, com.bioos.domain.quality.ChosenKind.PRODUCT, saved.id, saved.source, com.bioos.domain.ingredients.ProductRefs.of(saved), saved.name, originalName = before?.name)
        refresh()
    }

    /** Wybór wariantu: zapis w bazie (jeśli z bazy PL, jako „do potwierdzenia”) i zamiana w szkicu jednym stuknięciem. */
    suspend fun swapVariant(product: ProductData) {
        val panel = _state.value.variants ?: return
        _state.update { it.copy(variants = null) }
        val saved = if (product.id == 0L) session.catalog.adopt(product) else product
        if (saved == null) { notice("Nie udało się zapisać wariantu „${product.name}”.", NoticeLevel.ERROR); return }
        val before = _state.value.evaluation?.lines?.firstOrNull { it.index == panel.lineIndex }?.product
        runCall(ToolCall.SwapVariant(panel.lineIndex, saved.id, panel.lineName))
        com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.CHAT, panel.lineName, com.bioos.domain.quality.OriginalStatus.SURE,
            before?.id, before?.source, com.bioos.domain.quality.ChosenKind.PRODUCT, saved.id, saved.source, com.bioos.domain.ingredients.ProductRefs.of(saved), saved.name, originalName = before?.name)
        refresh()
    }

    /** „Potwierdzone z opakowaniem”: liczby produktu zgadzają się z opakowaniem — znika „do potwierdzenia” (jedno stuknięcie). */
    suspend fun confirmProduct(productId: Long) {
        val ok = session.catalog.confirmProduct(productId)
        notice(if (ok) "Oznaczono jako potwierdzone z opakowaniem." else "Nie ma już takiego produktu.", if (ok) NoticeLevel.OK else NoticeLevel.ERROR)
        refresh()
    }

    fun cancelScanTarget() { scanTarget = null }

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
            if (found != null) {
                val line = _state.value.evaluation?.lines?.firstOrNull { it.index == target.first }
                if (line?.product != null) requestProductChange(target.first, target.second, found)
                else runCall(ToolCall.AssignProduct(target.first, found.id, target.second))
            }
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

    /** Produkt z planszy skanera (Dieta/Produkty → „Użyj w Kuchni”): do szkicu tej rozmowy; [grams] = null → pozycja „bez ilości” (UI pokazuje pole ilości). Tylko szkic — nic do dziennika. */
    suspend fun addScannedProduct(name: String, productId: Long, grams: Double?) {
        runCall(ToolCall.AddIngredient(name, if (grams != null) Quantity(grams = grams) else Quantity(), productId))
        refresh()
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
    fun setEatenGrams(t: String) = _state.update { it.copy(eatenGramsText = t, wholeMealSelected = t.isBlank()) }
    fun setDishName(t: String) = _state.update { it.copy(dishNameText = t) }

    suspend fun removeIngredient(index: Int) {
        val line = _state.value.evaluation?.lines?.firstOrNull { it.index == index }
        runCall(ToolCall.RemoveIngredient(index.toString()))
        if (line != null) com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.CHAT, line.name, if (line.known) com.bioos.domain.quality.OriginalStatus.SURE else com.bioos.domain.quality.OriginalStatus.UNKNOWN,
            line.product?.id, line.product?.source, com.bioos.domain.quality.ChosenKind.REMOVED, originalName = line.product?.name)
        refresh()
    }

    /** „Zapisz do dziennika”: tylko ZGŁASZA prośbę — zapis następuje po [confirm]. */
    suspend fun requestSaveMeal() {
        val s = _state.value
        val grams = if (s.eatenGramsText.isBlank()) null else parseNumber(s.eatenGramsText) ?: run {
            notice("Zjedzona ilość musi być liczbą gramów (albo zostaw puste = całe).", NoticeLevel.ERROR); return
        }
        requestSave(ToolCall.SaveMeal(s.mealType, grams, null))
    }

    /**
     * „Zapisz jako przepis”: składniki ze szkicu (sumy liczy DishCalc w [com.bioos.data.dishes.DishService]) + kroki podane przez użytkownika. Zapis tylko po jego kliknięciu w oknie.
     * @return null przy sukcesie albo komunikat błędu do pokazania w oknie.
     */
    suspend fun saveAsRecipe(name: String, stepsText: String, minutesText: String, portionsText: String): String? {
        val saver = recipeSaver ?: return "Zapis przepisu jest niedostępny."
        val draft = session.drafts.load()
        if (draft.ingredients.isEmpty()) return "Szkic nie ma składników."
        val steps = com.bioos.domain.dishes.RecipeMetaCodec.decodeSteps(stepsText)
        if (steps.isEmpty()) return "Przepis musi mieć co najmniej jeden krok (jeden na linię)."
        val minutes = minutesText.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull()?.takeIf { m -> m in 1..1440 } ?: return "Czas: minuty od 1 do 1440." }
        val portions = portionsText.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull()?.takeIf { p -> p in 1..50 } ?: return "Porcje: liczba od 1 do 50." } ?: draft.portions
        val spec = com.bioos.data.dishes.DishSpec(name.trim(), draft.ingredients, draft.cookedWeightG, portions, com.bioos.domain.dishes.RecipeMeta(steps, minutes, "", emptyList(), com.bioos.domain.dishes.DishOrigin.CHAT))
        return when (val r = saver(spec)) {
            is com.bioos.data.dishes.SaveDishResult.Saved -> { notice(ServiceDishWriter.savedMessage(name), NoticeLevel.INFO); null }
            is com.bioos.data.dishes.SaveDishResult.Unknown -> "Nie znam produktów: ${r.ingredients.joinToString()} — dodaj je do bazy."
            is com.bioos.data.dishes.SaveDishResult.Rejected -> r.messages.joinToString(" ")
        }
    }

    // ---------- propozycja przepisu (tryb „zaproponuj przepis”) ----------

    /** „Dodaj do szkicu”: nazwa i porcje (SetDraft), składniki z dopasowanymi produktami (AddIngredient z productId) i kroki (AddStep) — istniejącymi narzędziami; tylko do pustego szkicu. */
    suspend fun addProposalToDraft(): Boolean {
        val view = _state.value.proposal ?: return false
        if (_state.value.draft.ingredients.isNotEmpty()) { notice("Szkic ma już składniki — najpierw użyj „Nowy szkic”, żeby nie pomieszać dań.", NoticeLevel.WARN); return false }
        if (view.lines.isEmpty()) { notice("Składniki propozycji nie zostały dopasowane do bazy — dodaj je ręcznie albo napisz je w wiadomości.", NoticeLevel.WARN); return false }
        runCall(ToolCall.SetDraft(view.proposal.name, null, view.proposal.servings))
        var missingAmount = 0
        for ((i, l) in view.lines.withIndex()) {
            if (view.isOptionalSeasoning(i)) continue           // przyprawa „do smaku” bez dopasowania: nie trafia do szkicu jako nieznany składnik
            val grams = l.grams
            if (grams == null) missingAmount++
            val label = l.product?.displayName ?: l.parsedName
            runCall(ToolCall.AddIngredient(label, Quantity(grams = grams), l.product?.id, localOnly = l.product == null))
        }
        view.proposal.steps.forEach { runCall(ToolCall.AddStep(it, null)) }
        refresh()
        val extra = if (missingAmount > 0) " Do uzupełnienia ilości: $missingAmount (w sekcji „Do potwierdzenia”)." else ""
        val seasonings = view.seasoningNote()?.let { " $it" }.orEmpty()
        notice("Propozycja dodana do szkicu (to propozycja AI — sprawdź składniki z „!”).$extra$seasonings", if (missingAmount > 0) NoticeLevel.WARN else NoticeLevel.INFO)
        return true
    }

    /** „Zapisz jako przepis”: tylko po kliknięciu; wymaga, by wszystkie składniki miały produkt i gramy. @return null przy sukcesie albo komunikat błędu. */
    suspend fun saveProposalAsRecipe(): String? {
        val saver = recipeSaver ?: return "Zapis przepisu jest niedostępny."
        val view = _state.value.proposal ?: return "Brak propozycji do zapisania."
        if (!view.allReady) return "Nie wszystkie składniki mają produkt z bazy i gramy: ${view.unresolved.joinToString { it.parsedName }.ifEmpty { "brak dopasowania" }}. Dodaj propozycję do szkicu i uzupełnij je, potem zapisz."
        val p = view.proposal
        // przyprawy „do smaku” bez dopasowania nie wchodzą do składników (ref() == null), ale zostają w notatkach przepisu
        val notes = (p.tips + listOfNotNull(view.seasoningNote())).joinToString("\n")
        val spec = com.bioos.data.dishes.DishSpec(
            p.name.trim(), view.lines.mapNotNull { it.ref() }, null, p.servings,
            com.bioos.domain.dishes.RecipeMeta(p.steps, p.minutes, notes, emptyList(), com.bioos.domain.dishes.DishOrigin.CHAT)
        )
        return when (val r = saver(spec)) {
            is com.bioos.data.dishes.SaveDishResult.Saved -> { notice(ServiceDishWriter.savedMessage(p.name), NoticeLevel.INFO); null }
            is com.bioos.data.dishes.SaveDishResult.Unknown -> "Nie znam produktów: ${r.ingredients.joinToString()} — dodaj je do bazy."
            is com.bioos.data.dishes.SaveDishResult.Rejected -> r.messages.joinToString(" ")
        }
    }

    /**
     * „Dopasuj do mojego celu”: porcja ma się zmieścić w kaloriach, które zostały na dziś (współczynnik ×0,5…×1,5), białko pokazane względem tego, co zostało.
     * Zmiana idzie istniejącym narzędziem zmiany ilości, a liczby przed/po liczy kod ([ProposalFit]). Podmiany składników: „podmień … na …” (symulacja różnicy jak dotąd).
     */
    suspend fun fitProposalToGoal() {
        val view = _state.value.proposal ?: return
        if (_state.value.draft.ingredients.isEmpty() && !addProposalToDraft()) return
        refresh()
        val ev = _state.value.evaluation
        val calc = ev?.calculation
        val per = calc?.perPortion?.macros ?: calc?.totals?.macros
        if (ev == null || per == null || ev.partial) { notice("Nie mogę dopasować: w szkicu są składniki bez danych w bazie (${ev?.unknownNames?.joinToString().orEmpty()}). Uzupełnij je i spróbuj ponownie.", NoticeLevel.WARN); return }
        val rem = brain.remainingToday() ?: run { notice("Brak profilu albo celu dnia — nie wiem, ile zostało na dziś.", NoticeLevel.WARN); return }
        val fit = com.bioos.domain.kitchen.ProposalFit.compute(per.kcal, per.proteinG, rem.kcal, rem.proteinG) ?: return
        if (fit.changed) for (l in ev.lines) if (l.known) runCall(ToolCall.ChangeAmount(l.index.toString(), Quantity(grams = com.bioos.domain.kitchen.ProposalFit.scaled(l.grams, fit.factor))))
        refresh()
        _state.update { it.copy(proposalFit = fit.message) }
    }

    // ---------- praca nad przepisem: zapis dopiero po potwierdzeniu ----------

    /** „Zapisz zmiany”: nadpisuje oryginał. Wołane WYŁĄCZNIE z przycisku (po potwierdzeniu). */
    suspend fun saveRecipeChanges() = recipeResult(recipeKitchen?.saveChanges(conversationId), "Zapisano zmiany w przepisie.")

    /** „Zapisz jako nowy przepis (wariant)”: oryginał zostaje bez zmian. */
    suspend fun saveRecipeVariant(name: String? = null) = recipeResult(recipeKitchen?.saveVariant(conversationId, name), "Zapisano jako nowy przepis (wariant); oryginał bez zmian.")

    /** „Odrzuć”: szkic wraca do oryginału. */
    suspend fun discardRecipeChanges() {
        if (recipeKitchen?.discard(conversationId) == true) notice("Odrzucono zmiany — szkic wrócił do oryginału.", NoticeLevel.INFO) else notice("Nie udało się odrzucić zmian.", NoticeLevel.ERROR)
        refresh()
    }

    private suspend fun recipeResult(r: com.bioos.data.dishes.RecipeSaveResult?, ok: String) {
        when (r) {
            is com.bioos.data.dishes.RecipeSaveResult.Saved -> notice(ok, NoticeLevel.INFO)
            is com.bioos.data.dishes.RecipeSaveResult.Rejected -> notice(r.message, NoticeLevel.ERROR)
            null -> notice("Zapis przepisu jest niedostępny.", NoticeLevel.ERROR)
        }
        refresh()
    }

    @Volatile private var oneTapSaving = false
    /** Trwa zapis jednym stuknięciem (nowy interfejs): ekran nie może w tym czasie odrzucać prośby o potwierdzenie. */
    val isOneTapSaving: Boolean get() = oneTapSaving

    /**
     * NOWY INTERFEJS: „Zapisz” = JEDNO potwierdzenie (prośba + potwierdzenie w jednym stuknięciu przycisku). Przycisk jest aktywny dopiero, gdy każda pozycja jest rozstrzygnięta;
     * tu sprawdzamy to jeszcze raz (kod, nie UI), więc nic nie trafia do dziennika z nierozstrzygniętymi pozycjami ani bez stuknięcia. Zapis idzie dotychczasową drogą (`executor.confirm`).
     * @return czy dziennik został zapisany.
     */
    suspend fun saveMealOneTap(): Boolean {
        val shown = _state.value
        val expected = shown.evaluation?.lines?.mapNotNull { it.product }?.associateBy { it.id }
        refresh()
        val s = _state.value
        val unresolved = s.pending.count { it.open || it.status == com.bioos.domain.kitchen.PendingStatus.SKIPPED }
        if (unresolved > 0) { notice("Rozstrzygnij $unresolved ${if (unresolved == 1) "pozycję" else "pozycji"}, zanim zapiszesz.", NoticeLevel.WARN); return false }
        if (!s.canSaveMeal) { notice("Zapis jest teraz niedostępny (szkic niegotowy albo już zapisany).", NoticeLevel.WARN); return false }
        oneTapSaving = true
        try {
            requestSaveMeal()
            val pending = _state.value.confirm?.pending as? PendingAction.SaveMeal ?: return false
            if (shown.draft != _state.value.draft || expected != pending.expectedProducts) {
                dismissConfirm()
                notice("Po wyświetleniu podglądu zmienił się szkic lub produkt. Sprawdź wartości przed ponownym zapisem.", NoticeLevel.WARN)
                return false
            }
            confirm()
        } finally { oneTapSaving = false }
        return _state.value.saved?.matchesDraft == true
    }

    /** Prośba modelu o zapis w nowym interfejsie: model tylko podpowiada — prośba jest anulowana, a widok przechodzi do przeglądu (zapis wyłącznie przyciskiem „Zapisz”). */
    suspend fun redirectModelSaveToReview() {
        val c = _state.value.confirm ?: return
        if (oneTapSaving || c.pending !is com.bioos.domain.kitchen.PendingAction.SaveMeal) return
        dismissConfirm()
        openReview()
    }

    suspend fun requestSaveDish() = requestSave(ToolCall.SaveDish(_state.value.dishNameText.ifBlank { null }))

    private suspend fun requestSave(call: ToolCall) {
        val r = session.executor.execute(call, localOnly = true)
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
        val r = try {
            session.executor.undoLastMeal()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The executor retains the receipt when the transaction fails.
            notice("Nie udało się cofnąć wpisu. Sprawdź dziennik i spróbuj ponownie.", NoticeLevel.ERROR)
            return
        }
        notice(r.message, if (r is ToolResult.Ok) NoticeLevel.OK else NoticeLevel.ERROR)
        refresh()
    }

    /** Także nazwa i kroki przepisu wymagają potwierdzenia przed wyczyszczeniem. */
    private data class ClearedDraft(
        val draft: com.bioos.domain.kitchen.KitchenDraft,
        val empty: KitchenRepository.Snapshot
    )

    private val request = java.util.concurrent.atomic.AtomicReference<KitchenRepository.Snapshot?>()
    private val draftBackup = java.util.concurrent.atomic.AtomicReference<ClearedDraft?>()

    suspend fun requestNewDraft() {
        val before = repo.snapshot(conversationId)
        if (before.draft == com.bioos.domain.kitchen.KitchenDraft()) {
            dismissNewDraft()
            return
        }
        request.set(before)
        _state.update { it.copy(confirmNewDraftItems = before.draft.ingredients.size) }
    }

    fun dismissNewDraft() {
        request.set(null)
        _state.update { it.copy(confirmNewDraftItems = null) }
    }

    suspend fun confirmNewDraft() {
        val before = request.getAndSet(null) ?: return
        _state.update { it.copy(confirmNewDraftItems = null) }
        clearDraft(before)
    }

    suspend fun newDraft() {
        dismissNewDraft()
        clearDraft(repo.snapshot(conversationId))
    }

    private suspend fun clearDraft(before: KitchenRepository.Snapshot) {
        val empty = repo.restoreIfUnchanged(conversationId, before, com.bioos.domain.kitchen.KitchenDraft())
        if (empty == null) {
            notice("Szkic zmienił się. Sprawdź aktualną wersję przed wyczyszczeniem.", NoticeLevel.WARN)
            refresh()
            return
        }
        session.executor.cancelPending()
        val point = if (before.draft == com.bioos.domain.kitchen.KitchenDraft()) null else ClearedDraft(before.draft, empty)
        draftBackup.set(point)
        _state.update {
            it.copy(questions = emptyList(), lastActions = emptyList(), lastIgnored = emptyList(),
                eatenGramsText = "", wholeMealSelected = false, dishNameText = "", scanPrompt = null,
                confirm = null, undoDraftItems = point?.draft?.ingredients?.size)
        }
        if (point != null) scope.launch {
            kotlinx.coroutines.delay(DRAFT_UNDO_MS)
            if (draftBackup.compareAndSet(point, null)) _state.update { it.copy(undoDraftItems = null) }
        }
        refresh()
    }

    suspend fun undoNewDraft() {
        val b = draftBackup.getAndSet(null) ?: return
        _state.update { it.copy(undoDraftItems = null) }
        if (repo.restoreIfUnchanged(conversationId, b.empty, b.draft) != null) {
            session.executor.cancelPending()
            notice("Przywrócono szkic (${b.draft.ingredients.size} pozycji).", NoticeLevel.OK)
        } else {
            notice("Szkic zmienił się po wyczyszczeniu. Zachowano nowszą wersję.", NoticeLevel.WARN)
        }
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
    /** Puste rozmowy znikają: od razu przy wyjściu z rozmowy ([minAgeMs] = 0) albo po 24 h przy sprzątaniu na starcie. */
    suspend fun purgeEmpty(minAgeMs: Long = 0L, exceptId: Long? = null): Int = repo.purgeEmpty(minAgeMs, exceptId)
    fun needsAiWarning(): Boolean = !prefs.aiWarningAcknowledged()
    fun acknowledgeAiWarning() = prefs.acknowledgeAiWarning()
}

/** Co czytamy głosem po turze: krótko, bez szkicu i liczb (całość jest na ekranie). */
object VoiceSummary {
    fun of(r: TurnResult): String {
        r.proposal?.let { return com.bioos.domain.voice.SpokenReply.forProposal(it.proposal.name) }
        val base = com.bioos.domain.voice.SpokenReply.from(r.assistantText).ifEmpty {
            if (r.actions.isNotEmpty() && r.actions.all { it.call is ToolCall.AddIngredient && it.result is ToolResult.Ok }) {
                "Dodano do szkicu."
            } else ""
        }
        val tail = if (r.pending != null) " Zapis czeka na potwierdzenie na ekranie." else ""
        val openQuestions = r.actions.any { it.result is ToolResult.Ambiguous || it.result is ToolResult.NeedPieceWeight || it.result is ToolResult.AmbiguousOnline || it.result is ToolResult.NeedProductName }
        val ask = if (openQuestions && base.isEmpty()) "Potrzebuję Twojej decyzji — pytanie jest na ekranie." else ""
        return (base + tail + (if (ask.isNotEmpty()) " $ask" else "")).trim().ifEmpty { if (r.actions.isNotEmpty()) "Gotowe, szkic jest na ekranie." else "" }
    }
}
