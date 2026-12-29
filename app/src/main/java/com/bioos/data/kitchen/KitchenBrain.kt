package com.bioos.data.kitchen

import com.bioos.core.log.BioLog
import com.bioos.core.ai.AiErrorClassifier
import com.bioos.core.ai.AiErrorKind
import com.bioos.domain.kitchen.FallbackPlan
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.ContextWindow
import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.DraftStore
import com.bioos.domain.kitchen.DictatedList
import com.bioos.domain.kitchen.DictationProductChoice
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.DraftCorrection
import com.bioos.domain.kitchen.EggSize
import com.bioos.domain.kitchen.ProductPhrase
import com.bioos.domain.kitchen.LocalKitchenRequest
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.KitchenPrompts
import com.bioos.domain.kitchen.CodeCalls
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.KitchenReplyParser
import com.bioos.domain.kitchen.KitchenSummary
import com.bioos.domain.kitchen.KitchenToolExecutor
import com.bioos.domain.kitchen.IgnoredGuard
import com.bioos.domain.kitchen.ModelReply
import com.bioos.domain.kitchen.NumberGuard
import com.bioos.domain.kitchen.ParsedCall
import com.bioos.domain.kitchen.PendingAction
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.ReplyParse
import com.bioos.domain.kitchen.RuleFallback
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.AddSummary
import com.bioos.domain.kitchen.BrandMerge
import com.bioos.domain.kitchen.FinalReply
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.kitchen.ProposalParse
import com.bioos.domain.kitchen.RecipeIntent
import com.bioos.domain.kitchen.RecipeProposal
import com.bioos.domain.kitchen.RecipeProposalChecks
import com.bioos.domain.kitchen.RecipeProposalParser
import com.bioos.domain.kitchen.RecipeProposalPrompts
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Model językowy jako zwykłe wywołanie tekst → tekst (dostawca i model z Ustawień; w testach atrapa). Anulowanie coroutine = przerwanie oczekiwania. */
fun interface KitchenLlm {
    suspend fun complete(system: String, prompt: String): Result<String>

    /**
     * Zadanie specjalne: [LlmTask.RECIPE] (import przepisu, tłumaczenie, propozycja przepisu) używa osobnego „Modelu do przepisów” (Ustawienia; domyślnie ten sam co czat),
     * niskiej temperatury i trybu strukturalnego ([jsonSchema]), jeśli dostawca go obsługuje. Domyślnie = zwykłe [complete] (atrapy w testach).
     */
    suspend fun completeFor(task: LlmTask, system: String, prompt: String, jsonSchema: String? = null, large: Boolean = false): Result<String> = complete(system, prompt)
}

enum class LlmTask { CHAT, RECIPE }

/** Stan jednej rozmowy: wykonawca narzędzi (z prośbą o potwierdzenie w pamięci), szkic i katalog produktów. */
class KitchenSession(
    val conversationId: Long,
    val executor: KitchenToolExecutor,
    val drafts: DraftStore,
    val catalog: ProductCatalog
)

/** Jedna wykonana akcja. [call] i [result] to wersja strukturalna (UI buduje z niej pytania i przyciski); [message] to tekst z kodu. */
data class ActionLine(val tool: String, val status: String, val message: String, val call: ToolCall? = null, val result: ToolResult? = null)

enum class ErrorKind { CONFIG, NETWORK, OTHER }

/**
 * Wynik tury rozmowy. [assistantText] to to, co zapisano jako odpowiedź asystenta (tekst modelu po filtrze liczb + raport z kodu).
 * [error] != null: tura się nie udała — wiadomość użytkownika jest zapisana, nic poza nią się nie zmieniło.
 * [usedFallback]: odpowiedź AI była nieczytelna nawet po ponowieniu i użyto prostych reguł (UI MUSI to pokazać).
 * [rawResponses]: surowe odpowiedzi modelu (do diagnozy), [numbersRemoved]: ile fragmentów z liczbami odżywczymi usunął [NumberGuard].
 */
data class TurnResult(
    val assistantText: String,
    val actions: List<ActionLine>,
    val ignored: List<String>,
    val pending: PendingAction?,
    val error: String?,
    val errorKind: ErrorKind?,
    val usedFallback: Boolean,
    val rawResponses: List<String> = emptyList(),
    val numbersRemoved: Int = 0,
    val errorDetails: String? = null,
    /** Propozycja przepisu (tryb „zaproponuj przepis”): składniki dopasowane do bazy i policzone przez kod; null = zwykła tura. */
    val proposal: ProposalView? = null,
    /** Tryb offline: brak sieci, więc listę składników z ilościami rozpoznały proste reguły z kodu (bez AI) względem lokalnych baz. UI pokazuje baner. */
    val offline: Boolean = false
) {
    companion object {
        fun failure(msg: String, kind: ErrorKind = ErrorKind.OTHER, raw: List<String> = emptyList(), details: String? = null) =
            TurnResult("", emptyList(), emptyList(), null, msg, kind, false, raw, 0, details)
    }
}

/**
 * Tura rozmowy: okno kontekstu (streszczenie + 12 ostatnich wiadomości) → model zwraca JSON z listą akcji → kod waliduje i WYKONUJE narzędzia
 * ([KitchenToolExecutor]) → raport „co dodano / co zignorowano” generuje kod. Liczby odżywcze w tekście modelu są usuwane ([NumberGuard]);
 * model nigdy nie zapisuje do dziennika (zapis tylko przez potwierdzenie z UI). Cały stan jest w bazie, więc rozmowę da się wznowić po restarcie.
 */
internal const val SPOKEN_INPUT = """{"input":"speech"}"""
private const val TYPED_INPUT = """{"input":"typed"}"""
private const val INGREDIENT_INPUT = """{"input":"ingredients"}"""

class KitchenBrain(
    private val llm: KitchenLlm,
    private val repo: KitchenRepository,
    private val sessionFactory: (Long) -> KitchenSession,
    private val exclusions: () -> List<FoodExclusion>,
    /** Dopasowanie składników propozycji i liczenie wartości (null = tryb propozycji pokazuje sam tekst, bez dopasowania). */
    private val tools: ProposalTools? = null,
    /** Tryb dopytywania (ustawienie użytkownika); domyślnie „na koniec”. */
    private val askMode: () -> com.bioos.domain.kitchen.AskMode = { com.bioos.domain.kitchen.AskMode.END },
    /** Zakres pracy w tle (streszczenie kroczące poza ścieżką krytyczną); w testach można podać Unconfined. */
    private val bgScope: kotlinx.coroutines.CoroutineScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
    /** Limit czasu jednego wywołania modelu: po nim „Model nie odpowiada. Spróbuj ponownie.” z przyciskiem „Ponów” (zamiast wiecznego oczekiwania). */
    private val llmTimeoutMs: Long = LLM_TIMEOUT_MS,
    private val previousMeal: (suspend (com.bioos.domain.dishes.MealType) -> List<com.bioos.domain.dishes.IngredientRef>?)? = null
) {
    private val sessions = mutableMapOf<Long, KitchenSession>()
    private val summarizing: MutableSet<Long> = java.util.Collections.synchronizedSet(mutableSetOf())

    companion object {
        /** Streszczenie kroczące powstaje w tle, gdy przybyło co najmniej tyle wiadomości poza oknem (ok. 3 tury); wcześniej starsze wiadomości idą do modelu wprost. */
        const val SUMMARY_BATCH = 6
        /** Górny limit wiadomości dołączanych wprost ponad okno, zanim streszczenie nadąży. */
        const val MAX_EXTRA = 12
        /** Limit jednego wywołania modelu (zwykła tura trwa 3–7 s; faza 1 z długim myśleniem do ok. 20 s). */
        const val LLM_TIMEOUT_MS = 60_000L
    }

    private suspend fun callLlm(system: String, prompt: String): Result<String> =
        kotlinx.coroutines.withTimeoutOrNull(llmTimeoutMs) { llm.complete(system, prompt) } ?: Result.failure<String>(com.bioos.core.ai.AiTimeoutException(llmTimeoutMs)).also { BioLog.e("Model nie odpowiedział w ${llmTimeoutMs / 1000} s") }

    private suspend fun callLlmFor(task: LlmTask, system: String, prompt: String): Result<String> =
        kotlinx.coroutines.withTimeoutOrNull(llmTimeoutMs * 2) { llm.completeFor(task, system, prompt) } ?: Result.failure<String>(com.bioos.core.ai.AiTimeoutException(llmTimeoutMs * 2)).also { BioLog.e("Model nie odpowiedział w ${llmTimeoutMs * 2 / 1000} s (przepis)") }

    fun session(conversationId: Long): KitchenSession = sessions.getOrPut(conversationId) { sessionFactory(conversationId) }

    /** Dopisuje wiadomość użytkownika i odpowiada. Wiadomość zostaje zapisana nawet wtedy, gdy tura się nie powiedzie lub zostanie anulowana. */
    suspend fun send(
        conversationId: Long, userText: String, fromSpeech: Boolean = false,
        onSpeechStored: (Long) -> Unit = {}, chatAllowed: () -> Boolean = { true }
    ): TurnResult {
        val text = userText.trim()
        if (text.isEmpty()) return TurnResult.failure("Napisz coś — wiadomość jest pusta.")
        val newId = repo.append(conversationId, ChatRole.USER, text, if (fromSpeech) SPOKEN_INPUT else TYPED_INPUT)
            ?: return TurnResult.failure("Ta rozmowa już nie istnieje.")
        if (fromSpeech) onSpeechStored(newId)
        val history = repo.messages(conversationId).filter { it.id != newId }
        return turn(conversationId, history, text, fromSpeech, chatAllowed)
    }

    /** Ponawia ostatnią wiadomość użytkownika, na którą nie ma odpowiedzi (po błędzie sieci albo anulowaniu). */
    suspend fun retryLast(conversationId: Long, speechAllowed: (Long) -> Boolean = { false }): TurnResult {
        val all = repo.messages(conversationId)
        val last = all.lastOrNull()
        if (last == null || last.role != ChatRole.USER) return TurnResult.failure("Nie ma wiadomości do ponowienia.")
        if (last.detailsJson == INGREDIENT_INPUT) {
            return dictateTurn(conversationId, all.dropLast(1), last.text)
        }
        if (last.detailsJson == SPOKEN_INPUT) {
            if (!speechAllowed(last.id)) return TurnResult.failure("Zgoda dla tej wypowiedzi wygasła. Podyktuj ją ponownie.")
            return turn(conversationId, all.dropLast(1), last.text, fromSpeech = true) { speechAllowed(last.id) }
        }
        if (last.detailsJson != TYPED_INPUT) {
            return TurnResult.failure("Nie znam źródła tej wiadomości. Wpisz pytanie ponownie, jeśli chcesz wysłać je do AI.")
        }
        return turn(conversationId, all.dropLast(1), last.text)
    }

    /** Czy ta rozmowa jest powiązana z przepisem (wtedy prośby dotyczą TEGO przepisu i nie przełączamy trybu na słowa kluczowe). */
    private suspend fun linkedToRecipe(conversationId: Long): Boolean = repo.conversation(conversationId)?.recipeId != null

    /**
     * Tryb „zaproponuj przepis”: osobny prompt twórczy (pełny przepis z ilościami i wskazówkami, bez „krótko”), wynik JSON. Składniki dopasowuje drabina produktów,
     * miary na gramy liczy kod (te same przeliczniki co wklejony przepis), wartości odżywcze liczy [com.bioos.domain.dishes.DishCalc]; model nie podaje żadnych liczb odżywczych.
     * Wykluczenia z Profilu: propozycja z wykluczonym składnikiem jest ponawiana raz z zakazem, a gdy to nie pomoże — odrzucana.
     */
    private suspend fun chatDisabled(id: Long): TurnResult {
        val message = "Wyłączono asystenta AI. Pominięto odpowiedź, szkic pozostał bez zmian."
        repo.append(id, ChatRole.ASSISTANT, message)
        return TurnResult(message, emptyList(), emptyList(), null, null, null, false)
    }

    private suspend fun recipeTurn(
        conversationId: Long, history: List<ChatMessage>, userText: String, chatAllowed: () -> Boolean
    ): TurnResult {
        val plan = ContextWindow.plan(history, repo.summary(conversationId))
        val system = RecipeProposalPrompts.system(exclusions())
        val draft = session(conversationId).drafts.load()
        val ingredients = draft.ingredients.joinToString { line ->
            if (line.grams > 0) "${line.name} ${DefaultFmt.grams(line.grams)} g" else "${line.name} (bez ilości)"
        }
        val raw = mutableListOf<String>()
        var extra: String? = null
        var proposal: RecipeProposal? = null
        var excludedLeft: List<String> = emptyList()
        for (attempt in 0 until 3) {
            val prompt = RecipeProposalPrompts.user(plan, userText, extra, ingredients)
            if (!chatAllowed()) return chatDisabled(conversationId)
            val text = callLlmFor(LlmTask.RECIPE, system, prompt).getOrElse { return failureOf(it, raw) }
            if (!chatAllowed()) return chatDisabled(conversationId)
            raw += text
            when (val parsed = RecipeProposalParser.parse(text)) {
                is ProposalParse.Bad -> { extra = RecipeProposalPrompts.repair(text); continue }
                is ProposalParse.Ok -> {
                    val bad = RecipeProposalChecks.excluded(parsed.proposal, exclusions())
                    if (bad.isEmpty()) { proposal = parsed.proposal; break }
                    excludedLeft = bad; extra = RecipeProposalPrompts.excludedNote(bad)
                }
            }
        }
        if (proposal == null) {
            val msg = if (excludedLeft.isNotEmpty()) "Nie udało się przygotować tego przepisu: model za każdym razem użył produktów z Twoich wykluczeń (${excludedLeft.joinToString()}). Spróbuj opisać prośbę inaczej albo podaj składniki, których chcesz użyć."
            else "Nie udało się odczytać przepisu od AI (zły format odpowiedzi po ponowieniu). Spróbuj jeszcze raz."
            return withContext(NonCancellable) { repo.append(conversationId, ChatRole.ASSISTANT, msg); TurnResult(msg, emptyList(), emptyList(), null, null, null, false, raw) }
        }
        return withContext(NonCancellable) {
            val (clean, removed) = RecipeProposalChecks.sanitize(proposal)
            val view = buildView(clean, removed)
            val text = view.text()
            val details = JSONObject().put("recipe", RecipeProposalParser.toJson(clean)).toString()
            repo.append(conversationId, ChatRole.ASSISTANT, text, details)
            TurnResult(text, emptyList(), emptyList(), session(conversationId).executor.pending(), null, null, false, raw, removed, null, view)
        }
    }

    /** Dopasowanie składników propozycji do bazy i policzenie wartości (kod). Bez [tools] — widok bez dopasowania. */
    suspend fun buildView(p: RecipeProposal, numbersRemoved: Int = 0): ProposalView {
        val t = tools ?: return ProposalView(p, emptyList(), null, numbersRemoved)
        val draft = runCatching { t.draft(RecipeProposalChecks.toParsed(p)) }.getOrNull() ?: return ProposalView(p, emptyList(), null, numbersRemoved)
        val totals = runCatching { t.totals(draft.lines, p.servings) }.getOrNull()
        return ProposalView(p, draft.lines, totals, numbersRemoved)
    }

    /** Ile zostało na dziś do celu (kcal, białko) — do „Dopasuj do mojego celu”; null = brak profilu. */
    suspend fun remainingToday(): RemainingToday? = tools?.remainingToday()

    /** Wiadomość asystenta z zapisaną propozycją (po wznowieniu rozmowy przyciski wracają). */
    fun proposalOf(m: ChatMessage): RecipeProposal? = m.detailsJson?.let { d ->
        runCatching { JSONObject(d).optJSONObject("recipe") }.getOrNull()?.let { (RecipeProposalParser.parse(it.toString()) as? ProposalParse.Ok)?.proposal }
    }

    private suspend fun turn(conversationId: Long, history: List<ChatMessage>, userText: String, fromSpeech: Boolean = false, chatAllowed: () -> Boolean = { true }): TurnResult {
        if (DraftCorrection.parse(userText) != null) return dictateTurn(conversationId, history, userText)
        recall(conversationId, userText)?.let { return it }
        // Do tej ścieżki trafia rozmowa z asystentem. Wejście lokalne i jego ponowienie obsługuje dictateTurn.
        // prośba o przepis (słowa kluczowe) → osobny tryb twórczy; lista składników z ilościami zostaje w trybie budowania szkicu
        if (RecipeIntent.detect(userText) && !linkedToRecipe(conversationId)) return recipeTurn(conversationId, history, userText, chatAllowed)
        val session = session(conversationId)
        // streszczenie NIE blokuje odpowiedzi: starsze, jeszcze nieobjęte streszczeniem wiadomości idą do modelu wprost (do MAX_EXTRA), a nowe streszczenie powstaje w tle po odpowiedzi
        val plan = contextFor(history, repo.summary(conversationId))

        val ev = DraftEvaluator.evaluate(session.drafts.load(), session.catalog.all().associateBy { it.id }, exclusions())
        val draftLines = ev.lines.map { "${it.index}. ${it.name} — ${if (it.needsAmount) "BRAK ILOŚCI" else DefaultFmt.grams(it.grams) + " g"}" + if (!it.known) " [NIEZNANY PRODUKT]" else "" }
        val system = KitchenPrompts.system(exclusions(), askMode(), fromSpeech)
        val draftNow = session.drafts.load()
        val prompt = KitchenPrompts.user(plan, draftLines, userText, draftNow.steps.mapIndexed { i, s -> "${i + 1}. $s" }, draftNow.name.takeIf { draftNow.steps.isNotEmpty() && it.isNotBlank() })

        // 1. wywołanie, 2. jedno ponowienie przy złym JSON-ie, 3. reguły z kodu (UI musi o tym poinformować)
        val raw = mutableListOf<String>()
        val flow = if (fromSpeech) "asystent-mowa" else "tekst"
        val turnStart = com.bioos.domain.diag.Timing.now()
        if (!chatAllowed()) return chatDisabled(conversationId)
        val first = com.bioos.domain.diag.Timing.stage(flow, "faza1_parsowanie_llm") { callLlm(system, prompt) }.getOrElse { e ->
            // brak sieci: prosta lista składników z ilościami jest rozpoznawana regułami z kodu (bez AI); inaczej zwykły błąd z „Ponów”
            val plan = if (AiErrorClassifier.classify(e).kind == AiErrorKind.NETWORK && e !is com.bioos.core.ai.AiTimeoutException) RuleFallback.parse(userText) else null   // zawieszenie modelu = komunikat i „Ponów”, nie ciche reguły
            if (plan != null && plan.calls.isNotEmpty()) return runOffline(conversationId, session, plan, raw)
            return failureOf(e, raw)
        }
        if (!chatAllowed()) return chatDisabled(conversationId)
        raw += first
        var parsed = KitchenReplyParser.parse(first)
        if (parsed is ReplyParse.Bad) {
            val second = callLlm(system, prompt + "\n\n" + KitchenPrompts.repair(first)).getOrElse { return failureOf(it, raw) }
            if (!chatAllowed()) return chatDisabled(conversationId)
            raw += second
            parsed = KitchenReplyParser.parse(second)
        }

        // model sam rozpoznał prośbę o przepis (pole intent) — przełączamy na tryb propozycji
        if (parsed is ReplyParse.Ok && parsed.reply.wantsRecipe && parsed.reply.calls.isEmpty() && !linkedToRecipe(conversationId)) return recipeTurn(conversationId, history, userText, chatAllowed)

        // model odpowiedział samym tekstem (pytanie o ilość / wybór) i nic nie wywołał: kod sam tworzy polecenia z tego, co użytkownik napisał
        // (lista składników z ilością; sam produkt bez ilości → „brak ilości” z kartą „Podaj ilość”)
        var codeDecided = false   // polecenia dodania ułożył KOD (model nic nie wywołał) — wynik „bez ilości” jest wtedy jednoznaczny, bez drugiej fazy modelu
        if (parsed is ReplyParse.Ok && parsed.reply.calls.isEmpty() && !parsed.reply.wantsRecipe && !linkedToRecipe(conversationId)) {
            val fromRules = CodeCalls.fromRules(userText)
            val synthesized: List<ToolCall> = when {
                fromRules.isNotEmpty() -> fromRules
                else -> CodeCalls.bareProduct(userText, session.catalog.all() + runCatching { session.catalog.searchCommunityAll(userText, 8) }.getOrDefault(emptyList()))
                    ?.let { listOf(ToolCall.AddIngredient(it, Quantity())) }.orEmpty()
            }
            if (synthesized.isNotEmpty()) codeDecided = true
            if (synthesized.isNotEmpty()) parsed = ReplyParse.Ok(parsed.reply.copy(reply = "", calls = synthesized.map { ParsedCall.Ok(it) }))
        }

        // nic nie jest ignorowane po cichu: fragmenty „zignorowane” przez model, które są składnikiem z ilością/miarą, wracają jako polecenia dodania
        // (odzyskane polecenia NIE przechodzą przez scalanie marek: „cola” po „jajka” to osobny składnik, nie marka)
        var recoveredCalls: List<ParsedCall> = emptyList()
        (parsed as? ReplyParse.Ok)?.let { ok ->
            val g = IgnoredGuard.reclassify(ok.reply.ignored)
            if (g.recovered.isNotEmpty() || g.ignored.size != ok.reply.ignored.size) {
                recoveredCalls = g.recovered.map { ParsedCall.Ok(it) }
                parsed = ReplyParse.Ok(ok.reply.copy(ignored = g.ignored))
            }
        }
        val usedFallback = parsed !is ReplyParse.Ok
        val reply: ModelReply = when (parsed) {
            is ReplyParse.Ok -> parsed.reply
            is ReplyParse.Bad -> {
                BioLog.e("Odpowiedź AI w Kuchni Live nie jest poprawnym JSON-em: ${parsed.reason}")
                val plan2 = RuleFallback.parse(userText)
                ModelReply(
                    "Nie udało się odczytać odpowiedzi AI, więc użyto prostych reguł: rozpoznawana jest tylko lista składników z ilościami.",
                    plan2.calls.map { ParsedCall.Ok(it.copy(requireKnownPiece = true)) }, plan2.ignored
                )
            }
        }

        // wykonanie i zapis odpowiedzi nie są przerywane w połowie (szkic i rozmowa zostają spójne)
        return withContext(NonCancellable) {
            // marka rozdzielona przez model od produktu („serek wiejski” + „piątnica”) wraca do jednego składnika
            val execStart = com.bioos.domain.diag.Timing.now()
            val countBefore = session.drafts.load().ingredients.size
            // niezmiennik listy składników: pozycja wejścia bez pokrycia w poleceniach modelu jest dodawana kodem (nic nie znika po cichu)
            val gated = com.bioos.domain.kitchen.DraftNameGate.filter(reply.calls, userText)
            val proposed = BrandMerge.merge(gated, session.catalog) + recoveredCalls
            val coverage = if (linkedToRecipe(conversationId)) null else com.bioos.domain.kitchen.InputCoverage.check(userText, proposed, reply.ignored)
            val rescued: List<ParsedCall> = coverage?.missing.orEmpty().map { ParsedCall.Ok(it) }
            val executedCalls = proposed.filterIndexed { index, _ -> index !in coverage?.superseded.orEmpty() } + rescued
            val lines = executedCalls.map { call ->
                when (call) {
                    is ParsedCall.Invalid -> ActionLine("pominięte", "Invalid", "Pominięto polecenie „${call.name}”: ${call.reason}.")
                    is ParsedCall.Ok -> runCatching { session.executor.execute(call.call, localOnly = usedFallback || !chatAllowed()) }.fold(
                        onSuccess = { ActionLine(call.call::class.simpleName.orEmpty(), it::class.simpleName.orEmpty(), it.message, call.call, it) },
                        onFailure = { if (it is kotlinx.coroutines.CancellationException) throw it; BioLog.e("Błąd wykonania narzędzia", it); ActionLine(call.call::class.simpleName.orEmpty(), "Error", "Nie udało się wykonać polecenia (${it.message}).", call.call) }
                    )
                }
            }
            com.bioos.domain.diag.Timing.log(flow, "wykonanie_narzedzi", com.bioos.domain.diag.Timing.ms(execStart))
            // fragment „zignorowany” przez model, który kod dodał do szkicu (sam produkt bez ilości, decyzja 98), nie jest „pominięty”: znika z listy i komunikatu
            val addedNames = lines.filter { it.call is ToolCall.AddIngredient && (it.result is ToolResult.Ok || it.result is ToolResult.NeedAmount || it.result is ToolResult.NeedPieceWeight) }
                .mapNotNull { (it.call as? ToolCall.AddIngredient)?.product }
            val ignoredShown = IgnoredGuard.dropCovered(reply.ignored, addedNames)
            // FAZA 2: wyniki narzędzi wracają do modelu na krótką końcową odpowiedź; „reply” z fazy 1 nie jest pokazywane, gdy były wywołane narzędzia
            val fallbackNotice = if (usedFallback) reply.reply else "" // komunikat kodu o użyciu prostych reguł jest zawsze widoczny
            // jednoznaczny wynik (same udane dodania/usunięcia/zmiany ilości): odpowiedź końcowa z KODU, bez drugiego wywołania modelu (CodeReply)
            val codeText: String? = if (usedFallback) null else run {
                val cat = session.catalog.all().associateBy { it.id }
                val evAfter = DraftEvaluator.evaluate(session.drafts.load(), cat, exclusions())
                val addCount = lines.count { it.call is ToolCall.AddIngredient }
                val newLines = evAfter.lines.drop(countBefore).take(addCount)
                val openQ = session.executor.queueState()?.let { st -> com.bioos.domain.kitchen.PendingQueue.open(com.bioos.domain.kitchen.PendingQueue.items(evAfter, st, cat)).size } ?: 0
                CodeReply.compose(lines, newLines, openQ, codeDecided)
            }
            val modelText: String = if (lines.isEmpty()) (if (usedFallback) "" else reply.reply) else if (codeText != null) { com.bioos.domain.diag.Timing.log(flow, "faza2_z_kodu", 0); codeText } else {
                val queueNow = queueDescription(session)
                val final = if (usedFallback || !chatAllowed()) null else com.bioos.domain.diag.Timing.stage(flow, "faza2_odpowiedz_koncowa_llm") { callLlm(
                    KitchenPrompts.finalSystem(askMode()),
                    KitchenPrompts.finalPrompt(userText, lines.map { it.tool to KitchenPrompts.statusOf(it.result) }, queueNow)
                ) }.getOrNull()
                final?.let { raw += it }
                val cleaned = final?.let { FinalReply.clean(it) }.orEmpty()
                val adds = lines.count { val r = it.result; r is ToolResult.Ok && (r.origin != null || r.draftChanged) }
                // końcowa odpowiedź nie może twierdzić, że coś dodano, jeśli nic nie dodano
                if (cleaned.isNotBlank() && adds == 0 && FinalReply.claimsAdded(cleaned)) "" else cleaned
            }
            val guarded = if (codeText != null) com.bioos.domain.kitchen.GuardedText(codeText, 0) else NumberGuard.sanitize(modelText)   // tekst z kodu zawiera policzone wartości — poza strażnikiem liczb modelu
            var text = compose(listOf(fallbackNotice, guarded.text).filter { it.isNotBlank() }.joinToString("\n"), lines, ignoredShown)
            if (text.isBlank()) text = if (lines.any { it.result is ToolResult.SearchResults }) "Wyniki wyszukiwania poniżej." else "Bez zmian."
            // licznik pokrycia listy (pozycje wejścia → szkic / do potwierdzenia / pominięte), liczony kodem
            if (coverage != null && coverage.total >= 2) {
                val after = DraftEvaluator.evaluate(session.drafts.load(), session.catalog.all().associateBy { it.id }, exclusions()).lines.drop(countBefore)
                val ok = after.count { it.known && !it.needsAmount }
                val asking = lines.count { it.result is ToolResult.NeedPieceWeight }   // pytanie o wagę sztuki (np. „2 jajka”) też czeka na potwierdzenie
                text += "\n" + com.bioos.domain.kitchen.InputCoverage.counter(coverage.total, ok, after.size - ok + asking, ignoredShown.size)
            }
            repo.append(conversationId, ChatRole.ASSISTANT, text, details(lines, ignoredShown, usedFallback))
            com.bioos.domain.diag.Timing.log(flow, "tura_razem", com.bioos.domain.diag.Timing.ms(turnStart))
            if (!usedFallback && chatAllowed()) summarizeLater(conversationId, chatAllowed, kotlinx.coroutines.currentCoroutineContext()[com.bioos.domain.voice.VoiceTurn])
            TurnResult(text, lines, ignoredShown, session.executor.pending(), null, null, usedFallback, raw, guarded.removedClauses)
        }
    }

    /**
     * Tryb offline („tryb offline: proste reguły”): bez wywołania AI. [RuleFallback] rozpoznaje WYŁĄCZNIE listę składników z ilościami, a składniki dopasowuje ta sama drabina co zawsze
     * względem lokalnych baz (własne, USDA, baza PL); brak produktu = składnik nieznany (nic nie jest wymyślane). Pomijane fragmenty są wymienione jako „Zignorowane”.
     */
    fun isDictation(text: String): Boolean {
        if (com.bioos.domain.kitchen.SpeechEdits.parse(text) != null) return false
        val list = IngredientDictation.parse(text)
        return list.unrecognized.isEmpty() && (list.ingredients.isNotEmpty() || list.previousCorrection != null)
    }

    suspend fun dictate(id: Long, transcript: String): TurnResult {
        val messageId = repo.append(id, ChatRole.USER, transcript, INGREDIENT_INPUT) ?: return TurnResult.failure("Nie znaleziono szkicu.")
        val history = repo.messages(id).filter { it.id != messageId }
        return dictateTurn(id, history, transcript)
    }

    private suspend fun recall(id: Long, text: String): TurnResult? {
        val request = com.bioos.domain.kitchen.PreviousMeal.parse(text) ?: return null
        val session = session(id)
        val before = repo.snapshot(id)
        val empty = com.bioos.domain.kitchen.KitchenDraft()
        suspend fun answer(message: String): TurnResult {
            repo.append(id, ChatRole.ASSISTANT, message)
            return TurnResult(message, emptyList(), emptyList(), session.executor.pending(), null, null, false)
        }
        if (before.draft != empty || session.executor.pending() != null || linkedToRecipe(id)) {
            return answer("Szkic pozostaje bez zmian. Aby powtórzyć posiłek, otwórz nowy szkic albo wybierz go w Diecie.")
        }
        val original = previousMeal?.invoke(request.meal)
            ?: return answer("Wybierz wczorajszy posiłek w Diecie. Potrzebuję jednego wpisu z zapisanymi składnikami.")
        val products = session.catalog.all().associateBy { it.id }
        val policy = exclusions()
        val ingredients = request.adjust(original, products, policy)
            ?: return answer("Nie skopiowano posiłku. Sprawdź składniki, ich ilości i wykluczenia w Diecie.")
        if (previousMeal.invoke(request.meal) != original || policy != exclusions() ||
            repo.restoreIfUnchanged(id, before, empty.copy(ingredients = ingredients)) == null) {
            return answer("Dane zmieniły się podczas przygotowania podglądu. Sprawdź aktualny szkic.")
        }
        val summary = com.bioos.domain.nutrition.ProductLogTitle.ingredientSummary(ingredients)
        return answer("Podgląd z wczoraj · ${request.meal.label} · $summary. Sprawdź ilości. Dziennik pozostaje bez zmian.")
    }

    private suspend fun dictateTurn(id: Long, history: List<ChatMessage>, transcript: String): TurnResult {
        recall(id, transcript)?.let { return it }
        com.bioos.domain.kitchen.SpeechEdits.parse(transcript)?.let { edit ->
            val session = session(id)
            val draftNow = session.drafts.load()
            val lines = DraftEvaluator.evaluate(draftNow, session.catalog.all().associateBy { it.id }, exclusions()).lines
            when (val o = com.bioos.domain.kitchen.SpeechEditRunner.run(edit, session.executor, lines, draftNow.portions)) {
                is com.bioos.domain.kitchen.SpeechEditRunner.Outcome.Done -> {
                    val act = ActionLine(edit::class.simpleName.orEmpty(), o.result::class.simpleName.orEmpty(), o.result.message, null, o.result)
                    repo.append(id, ChatRole.ASSISTANT, o.result.message, details(listOf(act), emptyList(), false))
                    return TurnResult(o.result.message, listOf(act), emptyList(), session.executor.pending(), null, null, false)
                }
                is com.bioos.domain.kitchen.SpeechEditRunner.Outcome.Empty -> {
                    repo.append(id, ChatRole.ASSISTANT, o.message)
                    return TurnResult(o.message, emptyList(), emptyList(), session.executor.pending(), null, null, false)
                }
            }
        }
        DraftCorrection.parse(transcript)?.let { correction ->
            val session = session(id)
            val message = when (correction) {
                is DraftCorrection.Clarify -> correction.message
                is DraftCorrection.Change -> {
                    val before = repo.snapshot(id)
                    val products = session.catalog.all().associateBy { it.id }
                    val result = correction.applyTo(before.draft, products)
                    when {
                        result == null || session.executor.pending() != null ->
                            "Sprawdź nazwę i poprzednią ilość składnika. Szkic pozostaje bez zmian."
                        result == before.draft -> "Podana masa jest już w szkicu."
                        repo.restoreIfUnchanged(id, before, result) == null ->
                            "Szkic zmienił się. Sprawdź ilość i ponów polecenie."
                        else -> "Zmieniono ilość „${correction.product}” z ${DefaultFmt.grams(correction.previous)} g na ${DefaultFmt.grams(correction.grams)} g."
                    }
                }
            }
            repo.append(id, ChatRole.ASSISTANT, message)
            return TurnResult(message, emptyList(), emptyList(), session.executor.pending(), null, null, false)
        }
        val percentQuestion = history.lastOrNull()?.takeIf { it.role == ChatRole.ASSISTANT }?.detailsJson
            ?.let { runCatching { JSONObject(it).optString("percentQuestion") }.getOrNull() }
        val completed = percentQuestion?.takeIf { it.isNotBlank() }?.let {
            IngredientDictation.completePercentage(it, transcript)
        }
        val request = LocalKitchenRequest.parse(completed ?: transcript)
        val items = IngredientDictation.parse(request.ingredients, allowBareNames = true)
        return applyDictation(id, history, items, request)
    }

    private suspend fun applyDictation(
        id: Long, history: List<ChatMessage>, list: DictatedList, request: LocalKitchenRequest
    ): TurnResult = withContext(kotlinx.coroutines.Dispatchers.Default + NonCancellable) {
        val session = session(id)
        val actions = mutableListOf<ActionLine>()
        val skipped = list.unrecognized.toMutableList()
        val previous = history.lastOrNull()?.takeIf { it.role == ChatRole.ASSISTANT }?.detailsJson
            ?.let { runCatching { JSONObject(it).optJSONObject("dictatedLine") }.getOrNull() }
        var target: JSONObject? = null
        suspend fun apply(call: ToolCall, spokenUnit: String?, expectedIndex: Int? = null, choice: String? = null) {
            val before = session.drafts.load().ingredients
            val result = session.executor.execute(call, localOnly = true)
            val note = if (choice != null && result is ToolResult.Ok) " $choice." else ""
            actions += ActionLine(call::class.simpleName.orEmpty(), result::class.simpleName.orEmpty(), result.message + note, call, result)
            val after = session.drafts.load().ingredients
            val index = when {
                expectedIndex != null && result is ToolResult.Ok -> expectedIndex
                after.size == before.size + 1 -> after.lastIndex
                after.size == before.size -> after.indices.filter { before[it] != after[it] }.singleOrNull()
                else -> null
            }
            val eggSize = when (call) {
                is ToolCall.AddIngredient -> call.quantity.eggSize ?: ProductPhrase.split(call.product).eggSize
                is ToolCall.ChangeAmount -> call.quantity.eggSize
                else -> null
            }
            target = index?.let { i -> after.getOrNull(i)?.let {
                JSONObject().put("index", i).put("name", it.name).put("product", it.productId ?: 0L).put("grams", it.grams)
                    .put("spokenUnit", spokenUnit).put("eggSize", eggSize?.name)
            } }
        }
        list.leadingFix?.let { fix ->
            val i = previous?.optInt("index", -1) ?: -1
            val line = session.drafts.load().ingredients.getOrNull(i)
            if (line != null && previous != null && line.name == previous.optString("name") &&
                (line.productId ?: 0L) == previous.optLong("product") && line.grams == previous.optDouble("grams")) {
                // Dawne wpisy bez jednostki nie pozwalają odróżnić np. 1 szklanki od 250 ml.
                val corrected = IngredientDictation.correct(previous.optString("spokenUnit"), fix)
                if (corrected.missingUnitFor != null) {
                    skipped += "Potwierdź jednostkę dla „${line.name}” (${corrected.missingUnitFor}). Podaj ilość z jednostką."
                    target = previous
                } else {
                    val q = corrected.quantity
                    val size = if (q.pieces == null) null else q.eggSize ?:
                        EggSize.entries.firstOrNull { it.name == previous.optString("eggSize") }
                    apply(ToolCall.ChangeAmount((i + 1).toString(), q.copy(eggSize = size)), corrected.spokenUnit, i)
                }
            } else skipped += "Poprawka ilości wymaga wskazania składnika w przeglądzie"
        }
        if (list.ingredients.isNotEmpty()) {
            val usage = session.catalog.usageForDictation()
            val recent = session.catalog.all().filter { it.id in usage }
            for (entry in list.entries) {
                val spoken = entry.call
                if (entry.amount.missingUnitFor != null) {
                    skipped += "Potwierdź jednostkę dla „${entry.name}” (${entry.amount.missingUnitFor}). Podaj ilość z jednostką."
                }
                val call = spoken.copy(product = IngredientDictation.lookupName(spoken.product), localOnly = true)
                // Nie rozstrzygaj świadomego wyboru z indeksu medianą wyników wyszukiwania OFF.
                val chosen = DictationProductChoice.choose(call.product, recent, usage, exclusions()) ?: run {
                    val preview = session.catalog.previewShared(call.product)
                    val shared = if (preview is com.bioos.domain.kitchen.SharedResolution.Unknown)
                        session.catalog.resolveShared(call.product) else preview
                    if (shared is com.bioos.domain.kitchen.SharedResolution.Sure ||
                        shared is com.bioos.domain.kitchen.SharedResolution.Excluded ||
                        (shared is com.bioos.domain.kitchen.SharedResolution.Choose && shared.verifiedByIndex && shared.options.size > 1)
                    ) return@run null
                    DictationProductChoice.choose(call.product, session.catalog.searchCommunity(call.product).filter { p ->
                        when {
                            call.quantity.pieces != null -> p.pieceWeightG != null
                            call.quantity.measure != null -> com.bioos.domain.kitchen.MeasureResolver.resolve(call.quantity.measure, p, call.product) is com.bioos.domain.kitchen.MeasureOutcome.Grams
                            else -> true
                        }
                    }, usage, exclusions())
                }
                val candidate = chosen?.product
                val selected = when {
                    candidate == null -> call
                    candidate.id != 0L -> call.copy(productId = candidate.id)
                    else -> call.copy(candidate = candidate)
                }
                apply(selected, entry.amount.spokenUnit, choice = chosen?.reason)
            }
        }
        if (request.command != null && skipped.isEmpty() && actions.all { it.result is ToolResult.Ok }) {
            apply(request.command, null)
        }
        val summary = if (list.entries.size >= 2) {
            "Usłyszano ${list.entries.size} składników. " + list.entries.joinToString { it.name }
        } else ""
        val question = list.unrecognized.singleOrNull()?.takeIf {
            list.entries.isEmpty() && actions.isEmpty() && request.command == null && IngredientDictation.hasPercentChoice(it)
        }
        val hint = when {
            question != null -> "Podaj jeden wariant procentowy dla „$question”."
            list.entries.isEmpty() && skipped.any { IngredientDictation.unclearScope(it) } ->
                "Podaj każdy produkt do dodania z osobną ilością. Zamianę potwierdź oddzielnie."
            else -> null
        }
        val message = listOfNotNull(hint ?: compose(summary, actions, skipped), request.hint)
            .filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Podaj składnik i ilość." }
        val json = JSONObject(details(actions, skipped, false)).put("dictatedLine", target)
        question?.let { json.put("percentQuestion", it) }
        request.hint?.let { json.put("unhandledRequest", it) }
        repo.append(id, ChatRole.ASSISTANT, message, json.toString())
        TurnResult(message, actions, skipped, session.executor.pending(), null, null, false)
    }

    private suspend fun runOffline(conversationId: Long, session: KitchenSession, plan: FallbackPlan, raw: List<String>): TurnResult = withContext(NonCancellable) {
        val lines = BrandMerge.merge(plan.calls.map { ParsedCall.Ok(it as ToolCall) }, session.catalog).map { call ->
            when (call) {
                is ParsedCall.Invalid -> ActionLine("pominięte", "Invalid", "Pominięto polecenie „${call.name}”: ${call.reason}.")
                is ParsedCall.Ok -> runCatching { session.executor.execute(call.call, localOnly = true) }.fold(
                    onSuccess = { ActionLine(call.call::class.simpleName.orEmpty(), it::class.simpleName.orEmpty(), it.message, call.call, it) },
                    onFailure = { if (it is kotlinx.coroutines.CancellationException) throw it; BioLog.e("Błąd wykonania narzędzia (tryb offline)", it); ActionLine(call.call::class.simpleName.orEmpty(), "Error", "Nie udało się wykonać polecenia (${it.message}).", call.call) }
                )
            }
        }
        val text = compose(OFFLINE_NOTICE, lines, plan.ignored)
        repo.append(conversationId, ChatRole.ASSISTANT, text, details(lines, plan.ignored, true))
        TurnResult(text, lines, plan.ignored, session.executor.pending(), null, null, true, raw, 0, null, null, offline = true)
    }

    /** Stan kolejki „do uzupełnienia” jako tekst dla modelu (liczy kod); null gdy wykonawca nie ma kolejki. */
    private suspend fun queueDescription(session: KitchenSession): String? {
        val state = session.executor.queueState() ?: return null
        val catalog = session.catalog.all().associateBy { it.id }
        val ev = DraftEvaluator.evaluate(session.drafts.load(), catalog, exclusions())
        return com.bioos.domain.kitchen.PendingQueue.describe(com.bioos.domain.kitchen.PendingQueue.items(ev, state, catalog))
    }

    /** Błąd po polsku, bez surowego JSON-a; surowa treść w [TurnResult.errorDetails] (UI: „Szczegóły”). Błąd do naprawy w Ustawieniach = CONFIG (bez „Ponów”). */
    private fun failureOf(e: Throwable, raw: List<String>): TurnResult {
        val err = AiErrorClassifier.classify(e)
        return if (err.needsSettings) TurnResult.failure(err.message, ErrorKind.CONFIG, raw, err.details)
        else TurnResult.failure("${err.message} Twoja wiadomość jest zapisana — możesz ponowić.", ErrorKind.NETWORK, raw, err.details)
    }

    /** Kontekst dla modelu bez czekania na streszczenie: okno + wiadomości poza oknem, których streszczenie jeszcze nie obejmuje (do [MAX_EXTRA]). */
    private fun contextFor(history: List<ChatMessage>, summary: KitchenSummary?): com.bioos.domain.kitchen.ContextPlan {
        val base = ContextWindow.plan(history, summary)
        if (base.toSummarize.isEmpty()) return base
        return ContextWindow.plan(history, summary, window = ContextWindow.WINDOW + minOf(base.toSummarize.size, MAX_EXTRA))
    }

    /** Streszczenie kroczące w tle: najwyżej jedno naraz na rozmowę, tylko gdy przybyło [SUMMARY_BATCH] wiadomości; zapis nie cofa pokrycia (monotonicznie). Nie dotyka szkicu. */
    internal fun summarizeLater(conversationId: Long, chatAllowed: () -> Boolean = { true }, voice: com.bioos.domain.voice.VoiceTurn? = null) {
        if (!summarizing.add(conversationId)) return
        bgScope.launch(voice ?: kotlin.coroutines.EmptyCoroutineContext) {
            try {
                val plan = ContextWindow.plan(repo.messages(conversationId), repo.summary(conversationId))
                if (plan.toSummarize.size < SUMMARY_BATCH || !chatAllowed()) return@launch
                val s = summarize(conversationId, plan.summaryText, plan.toSummarize) ?: return@launch
                if (!chatAllowed()) return@launch
                val latest = repo.summary(conversationId)
                if (latest == null || s.coversUpToMessageId > latest.coversUpToMessageId) repo.saveSummary(conversationId, s)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { BioLog.e("Streszczenie w tle nie powiodło się", e) }
            finally { summarizing.remove(conversationId) }
        }
    }

    private suspend fun summarize(conversationId: Long, previous: String?, older: List<ChatMessage>): KitchenSummary? {
        val raw = com.bioos.domain.diag.Timing.stage("tekst", "streszczenie_kroczace_llm") { callLlm(KitchenPrompts.SUMMARY_SYSTEM, KitchenPrompts.summaryPrompt(previous, older)) }.getOrNull()?.trim().orEmpty()
        if (raw.isEmpty()) return null // streszczenie jest dodatkiem — jego brak nie blokuje tury
        return KitchenSummary(NumberGuard.sanitize(raw).text.take(1200), older.maxOf { it.id })
    }

    /** Linie, które mają trafić do bloku „Z aplikacji”: zmiany, problemy i odpowiedzi kodu. Wyniki wyszukiwania i pytania pokazuje UI (lista/karty), więc nie są powielane. */
    private fun reportable(l: ActionLine): Boolean = when (l.result) {
        null -> true
        is ToolResult.SearchResults, is ToolResult.Found, is ToolResult.NeedProductName -> false
        else -> true
    }

    private fun compose(replyText: String, lines: List<ActionLine>, ignored: List<String>): String {
        val shown = lines.filter(::reportable)
        // brakujące produkty to JEDEN wiersz; dodane składniki to JEDNO zdanie (pochodzenie: baza / baza PL / internet / szacunek AI !)
        val missing = shown.filter { (it.result as? ToolResult.UnknownProduct)?.addedAsUnknown == true }
        val added = shown.filter { (it.result as? ToolResult.Ok)?.origin != null }
        val rest = shown.filterNot { it in missing || it in added }
        val blockLines = buildList {
            AddSummary.of(added.map { (it.result as ToolResult.Ok).origin!! })?.let { add("• $it") }
            // jawny wpis domyślny przyprawy („pieprz” = czarny) i inne założenia z „!” w komunikacie dodania muszą być widoczne
            added.mapNotNull { Regex("""(Domyślny wybór przyprawy:[^!]*!|Ilość:[^!]*!|Rozmiar jaja[^!]*!)""").find(it.message)?.value }.forEach { add("• $it") }
            rest.forEach { add("• ${it.message}") }
            if (missing.isNotEmpty()) {
                val checked = missing.map { it.result as ToolResult.UnknownProduct }.firstOrNull { it.checked.isNotEmpty() }?.checked.orEmpty()
                // najpierw co sprawdzono, dopiero potem akcje (karta poniżej: skan, ręcznie, pomiń)
                add(
                    "• Nie znaleziono (${missing.size}): ${missing.joinToString { (it.result as ToolResult.UnknownProduct).name }}." +
                        (if (checked.isNotEmpty()) " Szukano w: ${checked.joinToString()}." else "") + " Dodane jako nieznane — akcje na karcie poniżej."
                )
            }
        }
        return buildString {
            if (replyText.isNotBlank()) appendLine(replyText.trim())
            // blok „Z aplikacji” tylko, gdy coś się zmieniło / wymaga uwagi albo coś zignorowano; nigdy puste „nic”
            if (blockLines.isNotEmpty() || ignored.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine("Z aplikacji:")
                blockLines.forEach { appendLine(it) }
                if (ignored.isNotEmpty()) append("Pominięte (to nie jest składnik z ilością — rozmowa/komentarz): " + ignored.joinToString("; ") { "„$it”" })
            }
        }.trimEnd()
    }

    private fun details(lines: List<ActionLine>, ignored: List<String>, fallback: Boolean): String = JSONObject()
        .put("actions", JSONArray().also { a -> lines.forEach { a.put(JSONObject().put("tool", it.tool).put("status", it.status).put("message", it.message)) } })
        .put("ignored", JSONArray(ignored))
        .put("fallback", fallback)
        .toString()

    private object DefaultFmt {
        fun grams(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
    }
}

/** Baner trybu offline (komunikat kodu, nie model). */
const val OFFLINE_NOTICE = "Tryb offline: proste reguły — brak połączenia z AI, więc rozpoznawana jest tylko lista składników z ilościami (np. „200 g serka, 2 jajka”) względem Twoich baz (własne, USDA, polska baza). Sprawdź szkic."
