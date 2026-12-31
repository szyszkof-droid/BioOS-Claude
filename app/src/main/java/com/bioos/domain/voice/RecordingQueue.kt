package com.bioos.domain.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Kolejka nieudanych nagrań (brudne ręce w kuchni): przy błędzie sieci/API nagranie NIE blokuje mikrofonu — trafia do kolejki (zapis w cache), aplikacja ponawia sama
 * z rosnącymi odstępami, a wyniki idą do asystenta PO KOLEI nagrań. Ręczna decyzja („Ponów” / „Usuń nagranie”) dopiero po wyczerpaniu prób, po błędzie konfiguracji
 * (brak klucza, zły klucz) albo gdy awaria trwa dłużej niż [QueueParams.maxWaitMs]. Nic nie jest kasowane po cichu: pliki znikają po sukcesie, po jawnym „Anuluj”/„Usuń nagranie”
 * oraz — jawnie z komunikatem — po [ClipQueueStore.purgeStale] (zbyt stare nagrania).
 */
data class QueueParams(
    /** Maksymalna liczba nagrań w kolejce (przy pełnej nie startuje nowe nagrywanie — komunikat). */
    val capacity: Int = 10,
    /** Odstępy między próbami po błędzie: 1. ponowienie po 5 s, 2. po 15 s, 3. po 60 s; potem decyzja użytkownika. */
    val retryDelaysMs: List<Long> = listOf(5_000L, 15_000L, 60_000L),
    /** Awaria sieci dłużej niż tyle od pierwszego błędu = decyzja użytkownika. */
    val maxWaitMs: Long = 120_000L,
    /** Nagrania starsze niż tyle są usuwane przy starcie (z komunikatem). */
    val maxAgeMs: Long = 24L * 60 * 60 * 1000
)

/** Plik nagrania w kolejce. Identyfikatory rosną (kolejność nagrań). */
/** [savedAtMs] = czas zapisu nagrania (zegar ścienny; 0 = nieznany, traktowany jako STARY). */
class StoredClip(val id: Long, val clip: AudioClip, val savedAtMs: Long = 0L, val conversationId: Long? = null) {
    internal var consumed = false
}

interface ClipQueueStore {
    fun save(id: Long, clip: AudioClip, conversationId: Long? = null)
    /** Wszystkie zapisane nagrania, rosnąco po id. */
    fun loadAll(): List<StoredClip>
    /** Osobna operacja od usuwania. Trwały magazyn musi utrwalić ten stan przed sprzątaniem. */
    fun markConsumed(id: Long, conversationId: Long?) {
        loadAll().firstOrNull { it.id == id && it.conversationId == conversationId }?.consumed = true
    }

    /** Claim before applying a transcript. A crash after this point must never replay it automatically. */
    fun claim(id: Long, conversationId: Long?) = markConsumed(id, conversationId)
    fun delete(id: Long, conversationId: Long? = null)
    /** Usuwa nagrania starsze niż [maxAgeMs] oraz pliki uszkodzone/tymczasowe; zwraca liczbę usuniętych POPRAWNYCH nagrań (do komunikatu). */
    fun purgeStale(maxAgeMs: Long): Int
}

/** Stan kolejki dla UI. */
data class QueueSnapshot(
    val count: Int = 0,
    /** Pierwsze nagranie czeka na decyzję użytkownika („Ponów” / „Usuń nagranie”) — kolejka stoi. */
    val needsDecision: Boolean = false,
    val headError: String? = null,
    /** Za ile ms nastąpi automatyczna próba (null = brak planowanej próby). */
    val nextRetryInMs: Long? = null,
    val attempts: Int = 0
) {
    companion object { val EMPTY = QueueSnapshot() }
}

class RecordingQueue(
    private val scope: CoroutineScope,
    private val store: ClipQueueStore?,
    private val params: QueueParams,
    private val nowMs: () -> Long,
    private val transcribe: suspend (AudioClip) -> SttResult,
    private val deliver: suspend (String) -> Unit,
    private val onChange: (QueueSnapshot) -> Unit,
    private val onNote: (message: String, isError: Boolean) -> Unit,
    private val conversationId: Long? = null
) {
    enum class State { LIVE, WAITING, NEEDS_DECISION }

    private class Item(val id: Long, val clip: AudioClip, var state: State) {
        var attempts = 0
        var firstFailureAt: Long? = null
        var nextAttemptAt = 0L
        var error: String? = null
    }

    private val items = ArrayList<Item>()
    private var nextId = 1L
    private var delivering = false
    private var job: Job? = null

    val size: Int get() = items.size
    val isFull: Boolean get() = items.size >= params.capacity
    /** Nic nie czeka i nic nie jest doręczane — nowe nagranie może iść od razu (bez wyprzedzania starszych). */
    val isIdle: Boolean get() = items.isEmpty() && !delivering

    fun snapshot(): QueueSnapshot {
        val head = items.firstOrNull() ?: return QueueSnapshot.EMPTY
        val retry = if (head.state == State.WAITING && head.attempts > 0) (head.nextAttemptAt - nowMs()).coerceAtLeast(0L) else null
        return QueueSnapshot(items.size, head.state == State.NEEDS_DECISION, head.error, retry, head.attempts)
    }

    private fun publish() = onChange(snapshot())

    /** Przy otwarciu ekranu: nagrania z poprzedniej rozmowy czekają na DECYZJĘ (nic nie wysyłamy do dostawcy bez wiedzy użytkownika). @return liczba odzyskanych nagrań. */
    fun restore(): Int {
        val stored = runCatching { store?.loadAll() }.getOrNull().orEmpty().filter { it.conversationId == conversationId && !it.consumed }
        for (s in stored) {
            items += Item(s.id, s.clip, State.NEEDS_DECISION).also { it.error = "Nagranie z poprzedniej rozmowy nie zostało przetworzone." }
            nextId = maxOf(nextId, s.id + 1)
        }
        if (stored.isNotEmpty()) publish()
        return stored.size
    }

    /** Nagranie w trakcie pierwszej (żywej) próby rozpoznawania; zapisane od razu, żeby przetrwało zamknięcie ekranu. */
    fun addLive(clip: AudioClip): Long = add(clip, State.LIVE)

    /** Nagranie dołączone do kolejki bez żywej próby (kolejka niepusta — zachowujemy kolejność). */
    fun addWaiting(clip: AudioClip): Long = add(clip, State.WAITING).also { kick() }

    /** Nagranie zapisane „na później” bez przetwarzania (zamknięcie ekranu w trakcie nagrywania); po odzyskaniu czeka na decyzję. */
    fun persistOnly(clip: AudioClip): Long {
        val id = nextId++
        runCatching { store?.save(id, clip, conversationId) }
        return id
    }

    private fun add(clip: AudioClip, state: State): Long {
        val id = nextId++
        runCatching { store?.save(id, clip, conversationId) }
        items += Item(id, clip, state).also { it.nextAttemptAt = nowMs() }
        publish()
        return id
    }

    fun liveSucceeded(id: Long) { remove(id); kick() }
    fun liveDiscarded(id: Long) { remove(id); kick() }

    /** Pierwsza próba nie wyszła: nagranie wchodzi w tryb ponawiania albo od razu czeka na decyzję (błąd konfiguracji). */
    fun liveFailed(id: Long, f: SttResult.Failed) {
        val item = items.firstOrNull { it.id == id } ?: return
        applyFailure(item, f)
        publish(); kick()
    }

    private fun applyFailure(item: Item, f: SttResult.Failed) {
        item.error = f.message
        if (f.kind == SttFailure.CONFIG || f.kind == SttFailure.AUTH) {
            item.state = State.NEEDS_DECISION
            item.error = "${f.message} Popraw ustawienia i dotknij „Ponów”."
            return
        }
        item.attempts++
        val now = nowMs()
        if (item.firstFailureAt == null) item.firstFailureAt = now
        val delay = params.retryDelaysMs.getOrNull(item.attempts - 1)
        if (delay == null || now - item.firstFailureAt!! + delay > params.maxWaitMs) {
            item.state = State.NEEDS_DECISION
            item.error = "Nie udało się po ${item.attempts} próbach: ${f.message}"
        } else {
            item.state = State.WAITING
            item.nextAttemptAt = now + delay
        }
    }

    /** „Ponów”: WSZYSTKIE nagrania czekające na decyzję wracają do kolejki z nowym zestawem prób (kolejność nagrań zachowana). */
    fun retryAll() {
        var any = false
        for (it in items) if (it.state == State.NEEDS_DECISION) { it.state = State.WAITING; it.attempts = 0; it.firstFailureAt = null; it.nextAttemptAt = nowMs(); it.error = null; any = true }
        if (any) { publish(); kick() }
    }

    /** „Usuń nagranie”: jawne odrzucenie pierwszego nagrania (decyzję i potwierdzenie zapewnia UI). */
    fun discardRequest(): () -> Unit {
        val expected = items.firstOrNull()
        return discard@{
            if (expected == null || items.firstOrNull() !== expected || expected.state == State.LIVE) return@discard
            if (remove(expected.id)) {
                onNote(if (items.isEmpty()) "Usunięto nagranie." else "Usunięto nagranie. Pozostało w kolejce: ${items.size}.", false)
                kick()
            }
        }
    }

    fun discardHead() = discardRequest().invoke()

    fun close() { job?.cancel(); job = null }

    private fun remove(id: Long): Boolean {
        val retired = runCatching { store?.claim(id, conversationId) }.isSuccess
        if (runCatching { store?.delete(id, conversationId) }.isFailure && !retired) {
            items.firstOrNull { it.id == id }?.state = State.NEEDS_DECISION
            onNote("Nie udało się zabezpieczyć pliku. Przed ponowieniem sprawdź szkic.", true)
            publish()
            return false
        }
        items.removeAll { it.id == id }
        publish()
        return true
    }

    private fun kick() { if (job?.isActive != true) job = scope.launch { loop() } }

    private suspend fun loop() {
        while (true) {
            val head = items.firstOrNull() ?: return
            if (head.state != State.WAITING) return   // LIVE albo czeka na decyzję: ruszymy po zmianie stanu
            val wait = head.nextAttemptAt - nowMs()
            if (wait > 0) { publish(); delay(wait); continue }
            val result = transcribe(head.clip)
            if (items.none { it === head }) continue   // w trakcie próby użytkownik usunął nagranie: wynik odrzucamy
            when (result) {
                is SttResult.Ok -> {
                    if (!remove(head.id)) return
                    delivering = true
                    try { deliver(result.text) } finally { delivering = false }
                    onNote("Przetworzono nagranie z kolejki: „${result.text.take(80)}”.", false)
                }
                SttResult.Empty -> { remove(head.id); onNote("Nagranie z kolejki nie zawierało mowy — pominięto (plik usunięty).", false) }
                is SttResult.Failed -> { applyFailure(head, result); publish() }
            }
        }
    }
}
