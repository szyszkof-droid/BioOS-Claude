package com.bioos.data.kitchen

import com.bioos.core.log.BioLog
import com.bioos.core.ai.AiErrorClassifier
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.ChatRole
import com.bioos.domain.kitchen.ContextWindow
import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.DraftStore
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.KitchenPrompts
import com.bioos.domain.kitchen.KitchenReplyParser
import com.bioos.domain.kitchen.KitchenSummary
import com.bioos.domain.kitchen.KitchenToolExecutor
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Model językowy jako zwykłe wywołanie tekst → tekst (dostawca i model z Ustawień; w testach atrapa). Anulowanie coroutine = przerwanie oczekiwania. */
fun interface KitchenLlm {
    suspend fun complete(system: String, prompt: String): Result<String>
}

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
    val errorDetails: String? = null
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
class KitchenBrain(
    private val llm: KitchenLlm,
    private val repo: KitchenRepository,
    private val sessionFactory: (Long) -> KitchenSession,
    private val exclusions: () -> List<FoodExclusion>
) {
    private val sessions = mutableMapOf<Long, KitchenSession>()

    fun session(conversationId: Long): KitchenSession = sessions.getOrPut(conversationId) { sessionFactory(conversationId) }

    /** Dopisuje wiadomość użytkownika i odpowiada. Wiadomość zostaje zapisana nawet wtedy, gdy tura się nie powiedzie lub zostanie anulowana. */
    suspend fun send(conversationId: Long, userText: String): TurnResult {
        val text = userText.trim()
        if (text.isEmpty()) return TurnResult.failure("Napisz coś — wiadomość jest pusta.")
        val newId = repo.append(conversationId, ChatRole.USER, text) ?: return TurnResult.failure("Ta rozmowa już nie istnieje.")
        val history = repo.messages(conversationId).filter { it.id != newId }
        return turn(conversationId, history, text)
    }

    /** Ponawia ostatnią wiadomość użytkownika, na którą nie ma odpowiedzi (po błędzie sieci albo anulowaniu). */
    suspend fun retryLast(conversationId: Long): TurnResult {
        val all = repo.messages(conversationId)
        val last = all.lastOrNull()
        if (last == null || last.role != ChatRole.USER) return TurnResult.failure("Nie ma wiadomości do ponowienia.")
        return turn(conversationId, all.dropLast(1), last.text)
    }

    private suspend fun turn(conversationId: Long, history: List<ChatMessage>, userText: String): TurnResult {
        val session = session(conversationId)
        var plan = ContextWindow.plan(history, repo.summary(conversationId))

        if (plan.needsSummary) {
            summarize(conversationId, plan.summaryText, plan.toSummarize)?.let { s ->
                repo.saveSummary(conversationId, s)
                plan = ContextWindow.plan(history, s)
            }
        }

        val ev = DraftEvaluator.evaluate(session.drafts.load(), session.catalog.all().associateBy { it.id }, exclusions())
        val draftLines = ev.lines.map { "${it.index}. ${it.name} — ${DefaultFmt.grams(it.grams)} g" + if (!it.known) " [NIEZNANY PRODUKT]" else "" }
        val system = KitchenPrompts.system(exclusions())
        val draftNow = session.drafts.load()
        val prompt = KitchenPrompts.user(plan, draftLines, userText, draftNow.steps.mapIndexed { i, s -> "${i + 1}. $s" }, draftNow.name.takeIf { draftNow.steps.isNotEmpty() && it.isNotBlank() })

        // 1. wywołanie, 2. jedno ponowienie przy złym JSON-ie, 3. reguły z kodu (UI musi o tym poinformować)
        val raw = mutableListOf<String>()
        val first = llm.complete(system, prompt).getOrElse { return failureOf(it, raw) }
        raw += first
        var parsed = KitchenReplyParser.parse(first)
        if (parsed is ReplyParse.Bad) {
            val second = llm.complete(system, prompt + "\n\n" + KitchenPrompts.repair(first)).getOrElse { return failureOf(it, raw) }
            raw += second
            parsed = KitchenReplyParser.parse(second)
        }

        val usedFallback = parsed !is ReplyParse.Ok
        val reply: ModelReply = when (parsed) {
            is ReplyParse.Ok -> parsed.reply
            is ReplyParse.Bad -> {
                BioLog.e("Odpowiedź AI w Kuchni Live nie jest poprawnym JSON-em: ${parsed.reason}")
                val plan2 = RuleFallback.parse(userText)
                ModelReply(
                    "Nie udało się odczytać odpowiedzi AI, więc użyto prostych reguł: rozpoznawana jest tylko lista składników z ilościami.",
                    plan2.calls.map { ParsedCall.Ok(it as ToolCall) }, plan2.ignored
                )
            }
        }

        // wykonanie i zapis odpowiedzi nie są przerywane w połowie (szkic i rozmowa zostają spójne)
        return withContext(NonCancellable) {
            // marka rozdzielona przez model od produktu („serek wiejski” + „piątnica”) wraca do jednego składnika
            val lines = BrandMerge.merge(reply.calls, session.catalog).map { call ->
                when (call) {
                    is ParsedCall.Invalid -> ActionLine("pominięte", "Invalid", "Pominięto polecenie „${call.name}”: ${call.reason}.")
                    is ParsedCall.Ok -> runCatching { session.executor.execute(call.call) }.fold(
                        onSuccess = { ActionLine(call.call::class.simpleName.orEmpty(), it::class.simpleName.orEmpty(), it.message, call.call, it) },
                        onFailure = { BioLog.e("Błąd wykonania narzędzia", it); ActionLine(call.call::class.simpleName.orEmpty(), "Error", "Nie udało się wykonać polecenia (${it.message}).", call.call) }
                    )
                }
            }
            // FAZA 2: wyniki narzędzi wracają do modelu na krótką końcową odpowiedź; „reply” z fazy 1 nie jest pokazywane, gdy były wywołane narzędzia
            val fallbackNotice = if (usedFallback) reply.reply else "" // komunikat kodu o użyciu prostych reguł jest zawsze widoczny
            val modelText: String = if (lines.isEmpty()) (if (usedFallback) "" else reply.reply) else {
                val final = llm.complete(
                    KitchenPrompts.FINAL_SYSTEM,
                    KitchenPrompts.finalPrompt(userText, lines.map { it.tool to KitchenPrompts.statusOf(it.result) })
                ).getOrNull()
                final?.let { raw += it }
                val cleaned = final?.let { FinalReply.clean(it) }.orEmpty()
                val adds = lines.count { val r = it.result; r is ToolResult.Ok && (r.origin != null || r.draftChanged) }
                // końcowa odpowiedź nie może twierdzić, że coś dodano, jeśli nic nie dodano
                if (cleaned.isNotBlank() && adds == 0 && FinalReply.claimsAdded(cleaned)) "" else cleaned
            }
            val guarded = NumberGuard.sanitize(modelText)
            var text = compose(listOf(fallbackNotice, guarded.text).filter { it.isNotBlank() }.joinToString("\n"), lines, reply.ignored)
            if (text.isBlank()) text = if (lines.any { it.result is ToolResult.SearchResults }) "Wyniki wyszukiwania poniżej." else "Bez zmian."
            repo.append(conversationId, ChatRole.ASSISTANT, text, details(lines, reply.ignored, usedFallback))
            TurnResult(text, lines, reply.ignored, session.executor.pending(), null, null, usedFallback, raw, guarded.removedClauses)
        }
    }

    /** Błąd po polsku, bez surowego JSON-a; surowa treść w [TurnResult.errorDetails] (UI: „Szczegóły”). Błąd do naprawy w Ustawieniach = CONFIG (bez „Ponów”). */
    private fun failureOf(e: Throwable, raw: List<String>): TurnResult {
        val err = AiErrorClassifier.classify(e)
        return if (err.needsSettings) TurnResult.failure(err.message, ErrorKind.CONFIG, raw, err.details)
        else TurnResult.failure("${err.message} Twoja wiadomość jest zapisana — możesz ponowić.", ErrorKind.NETWORK, raw, err.details)
    }

    private suspend fun summarize(conversationId: Long, previous: String?, older: List<ChatMessage>): KitchenSummary? {
        val raw = llm.complete(KitchenPrompts.SUMMARY_SYSTEM, KitchenPrompts.summaryPrompt(previous, older)).getOrNull()?.trim().orEmpty()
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
                if (ignored.isNotEmpty()) append("Zignorowane: " + ignored.joinToString("; ") { "„$it”" })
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
