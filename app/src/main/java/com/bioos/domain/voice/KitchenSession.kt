package com.bioos.domain.voice

import com.bioos.domain.quality.CorrectionRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sesja kuchenna v1 (decyzje użytkownika 2026-11-25). Domyślny tryb = OKNO NASŁUCHU Z LIMITEM CISZY: mikrofon słucha, każdy segment mowy zeruje licznik,
 * po upływie limitu okno się zamyka (mikrofon zwolniony, wibracja, stan „Wstrzymany”); wznowienie dotykiem, przyciskiem w powiadomieniu albo przyciskiem BT.
 * „Ciągły” = bez limitu (opcja z ostrzeżeniem o prywatności i ryzyku fałszywych dodań). Bramka „Hej Bajo” (STT w chmurze) jest EKSPERYMENTALNA i domyślnie wyłączona.
 * Wszystko z mowy trafia do szkicu jako „z mowy” (do potwierdzenia; do dziennika nic bez zatwierdzenia) i da się cofnąć jednym dotknięciem.
 * Czysta logika (bez Androida): porty to [MicCapture], rozpoznawanie, [VoiceBrainPort] i [Haptics].
 */
data class SessionConfig(
    /** Limit ciszy w sekundach; null = tryb ciągły. */
    val silenceLimitSec: Int? = DEFAULT_SILENCE_SEC,
    /** Auto-stop sesji po tylu ms bez mowy (także we wstrzymaniu). */
    val idleStopMs: Long = 30 * 60_000L,
    /** Bramka hasła w chmurze (eksperymentalna, domyślnie wyłączona). */
    val gateEnabled: Boolean = false,
    /** Ile ostatnich segmentów obejmuje „Cofnij ostatnie dodania z mowy”. */
    val undoSegments: Int = 3
) {
    companion object {
        const val DEFAULT_SILENCE_SEC = 15
        /** Przystanki suwaka (s); null w UI = „ciągły”. */
        val STOPS = listOf(5, 10, 15, 20, 30, 60)
    }
}

enum class SessionPhase { OFF, LISTENING, PAUSED }
enum class ResumeSource { TAP, NOTIFICATION, BLUETOOTH, GATE }

/** Wypowiedź z mowy: tekst i pozycje, które dodała do szkicu. */
data class SpeechItem(val seq: Int, val text: String, val added: List<AddedRef>)

data class Unsure(val seq: Int, val text: String, val spokenAtMs: Long? = null)

/** Rozpoznana wypowiedź: [note] = co z nią zrobiono („dodano: …”, „pominięto”, „pytanie”). */
data class Heard(val seq: Int, val text: String, val note: String)

/** Liczniki bramki (lokalnie, bez zapisu audio): aktywacje, zamknięte jako fałszywe (okno po haśle zamknięte bez żadnej wypowiedzi), przesłane sekundy audio. */
data class GateStats(val checked: Int = 0, val activations: Int = 0, val falseClosed: Int = 0, val audioSec: Double = 0.0)

/** Etap przetwarzania bieżącej wypowiedzi: rozpoznawanie mowy albo odpowiedź asystenta (model). */
enum class ProcessStage(val reason: String) { IDLE(""), TRANSCRIBING("rozpoznaję mowę"), ASSISTANT("czekam na odpowiedź modelu") }

/** Wskaźnik „Przetwarzam N wypowiedzi” z powodem; sam tekst (UI i testy). */
object ProcessingText {
    fun of(n: Int, stage: ProcessStage, plural: String): String = "Przetwarzam $n $plural" + (stage.reason.takeIf { it.isNotEmpty() }?.let { " — $it" } ?: "")
}

data class SessionState(
    val phase: SessionPhase = SessionPhase.OFF,
    val chatEnabled: Boolean = false,
    /** Ile ms zostało do zamknięcia okna (null = tryb ciągły, wstrzymanie albo wyłączone). */
    val remainingMs: Long? = null,
    /** Segmenty czekające na przetworzenie (bez bieżącego). */
    val queued: Int = 0,
    val processing: Boolean = false,
    /** Na co czeka bieżąca wypowiedź (powód widoczny przy „Przetwarzam N”); [ProcessStage.IDLE] poza przetwarzaniem. */
    val stage: ProcessStage = ProcessStage.IDLE,
    val speaking: Boolean = false,
    val items: List<SpeechItem> = emptyList(),
    /** „Pominięte”: wypowiedzi, które asystent uznał za nieadresowane do niego, albo segmenty, których nie udało się przetworzyć (z powodem). */
    val skipped: List<String> = emptyList(),
    /** Co usłyszano: rozpoznany tekst każdej wypowiedzi z wynikiem (użytkownik widzi, co aplikacja zrozumiała). */
    val heard: List<Heard> = emptyList(),
    /** „Pominięte (niepewne)”: rozpoznany tekst bez polecenia i bez ilości z produktem — NIE trafił do szkicu; „Dodaj jednak” wysyła go do asystenta. */
    val unsure: List<Unsure> = emptyList(),
    /** Pytania asystenta zebrane na koniec (nie przerywają dyktowania). */
    val questions: List<String> = emptyList(),
    val notice: String? = null,
    val noticeIsError: Boolean = false,
    val audioSentSec: Double = 0.0,
    val segmentsSent: Int = 0,
    val gate: GateStats = GateStats(),
    val stoppedBy: String? = null,
    /** Mikrofon skalibrowany: pierwsze słowa nie giną (UI: „Mów”). Fałsz od otwarcia mikrofonu do końca kalibracji. */
    val ready: Boolean = false,
    /** Początek sesji (zegar [KitchenSession] `nowMs`): do pokazania czasu trwania; 0 = brak sesji. */
    val startedAtMs: Long = 0L
) {
    val busy: Boolean get() = processing || queued > 0
    /** Sesja skończona: wyłączona i nic nie czeka. */
    val finished: Boolean get() = phase == SessionPhase.OFF && !busy
    /** Szacunek kosztu rozpoznawania (tylko dźwięk; model asystenta i ewentualna bramka — [SessionCost]). */
    val costUsd: Double get() = SessionCost.audioUsd(audioSentSec)
}

/** Szacunek kosztu sesji. Cena audio wejścia z cennika dostawcy (stan 2026: najtańszy model audio 0,50 USD za 1 mln tokenów, 32 tokeny/s) — SZACUNEK, nie rozliczenie. */
object SessionCost {
    const val TOKENS_PER_SEC = 32.0
    const val USD_PER_MILLION_AUDIO = 0.50
    fun audioUsd(sec: Double): Double = sec * TOKENS_PER_SEC * USD_PER_MILLION_AUDIO / 1_000_000.0
}

class KitchenSession(
    private val scope: CoroutineScope,
    private val capture: MicCapture,
    private val transcribe: suspend (AudioClip) -> SttResult,
    private val brain: VoiceBrainPort,
    private val haptics: Haptics,
    private val vad: () -> Pair<VadParams, CaptureSource>,
    private val config: () -> SessionConfig,
    private val nowMs: () -> Long,
    /** Wywoływane przy zmianie stanu faz (do powiadomienia); nie na każdy tick. */
    private val onPhase: (SessionPhase) -> Unit = {},
    /** Pamięć podręczna segmentów: wypowiedź jest zapisana ZANIM pójdzie do sieci, kasowana po udanym przetworzeniu i po [maxAgeMs]; niedokończone wracają przy następnej sesji. */
    private val store: ClipQueueStore? = null,
    private val maxAgeMs: Long = 24 * 3_600_000L,
    /** Predykat „słowo pasuje do znanego produktu” (baza użytkownika) — dla bramki dodań z mowy ([SpeechGate]); liczony przy każdej wypowiedzi. */
    private val knownProduct: suspend () -> ((String) -> Boolean) = { { true } },
    /** Zegar ścienny (czas wypowiedzi segmentów, porównywany z czasem zadania pytania); w testach można podać własny. */
    private val wallMs: () -> Long = System::currentTimeMillis,
    /** Dodatkowy predykat dyktowania składników (np. parser ilości i nazw z baz referencyjnych w GPT BioOS). */
    private val isDictation: (String) -> Boolean = { false }
) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private class Item(val clip: AudioClip?, val gate: Boolean, val id: Long?, val chatConsent: Any? = null, val forcedText: String? = null, val arrivedNs: Long = com.bioos.domain.diag.Timing.now(), val spokenAtMs: Long? = null)
    // Zgoda na STT nie upoważnia do wysyłania historii do modelu rozmowy.
    // Identyfikator jest ulotny. Wznowienie starej kolejki ani ponowne włączenie AI
    // nie autoryzuje wcześniejszych nagrań.
    @Volatile private var consent: Any? = null
    private var speechConsent: Any? = null
    fun setChatEnabled(enabled: Boolean) {
        if (enabled && phase() == SessionPhase.OFF) return
        consent = if (enabled) Any() else null
        _state.update { it.copy(chatEnabled = enabled) }
    }

    private val queue = ArrayDeque<Item>()
    private var curArrivedNs = 0L   // diagnostyka czasów: moment wykrycia końca wypowiedzi przez VAD dla przetwarzanego segmentu
    private var nextId = 1L
    private var worker: Job? = null
    private val owner = brain.conversationId
    // Remains populated after drainLoop leaves a failed item for recovery.
    private val pendingFiles = mutableSetOf<Long>()

    fun belongsTo(conversationId: Long?) = owner == conversationId && owner == brain.conversationId

    private fun forget(id: Long) {
        val marked = runCatching { store?.markConsumed(id, owner) }
            .recoverCatching { store?.claim(id, owner) }.isSuccess
        if (runCatching { store?.delete(id, owner) }.isSuccess) {
            pendingFiles.remove(id)
        } else {
            note(if (marked) "Nie udało się usunąć nagrania. Pominięto je w kolejce."
                else "Nie udało się zabezpieczyć nagrania. Przed wznowieniem sprawdź szkic.", true)
        }
    }
    @Volatile private var generation: Any? = null
    private var current: Item? = null
    private var seq = 0
    private var heardSeq = 0
    private fun hear(n: Int, text: String, note: String) = _state.update { it.copy(heard = (it.heard + Heard(n, text, note)).takeLast(50)) }
    private var lastActivityMs = 0L
    private var lastSpeechMs = 0L
    private var micOn = false
    private var micOpenedNs = 0L   // diagnostyka czasów: moment otwarcia mikrofonu (do pomiaru „otwarcie → gotowość”)
    private var gateOpened = false
    private var speechSinceGate = false

    private fun phase() = _state.value.phase

    // ---------- sterowanie ----------

    fun start() {
        if (!_state.value.finished || owner != brain.conversationId) return
        generation = Any().also { brain.sessionStarted(it) }
        seq = 0; queue.clear(); pendingFiles.clear()
        consent = null
        speechConsent = null
        _state.value = SessionState(notice = null, startedAtMs = nowMs())
        restoreStored()
        if (!openMic()) return
        lastSpeechMs = nowMs()
        setPhase(SessionPhase.LISTENING); haptics.tick()
    }

    /** Wznowienie po wstrzymaniu (dotyk, powiadomienie, przycisk BT, bramka). W trakcie nasłuchu — tylko zeruje licznik ciszy. */
    fun resume(source: ResumeSource) {
        when (phase()) {
            SessionPhase.OFF -> return
            SessionPhase.LISTENING -> { touch(); return }
            SessionPhase.PAUSED -> {
                if (!micOn && !openMic()) return
                gateOpened = source == ResumeSource.GATE; speechSinceGate = false
                setPhase(SessionPhase.LISTENING); touch(); lastSpeechMs = nowMs(); haptics.tick()
                _state.update { it.copy(notice = null) }
            }
        }
    }

    /**
     * Zatrzymanie sesji („Stop”, „Wyślij”, polecenia głosowe — wszystkie bez odrzucania; odrzucenie to osobne [discard]). [send] = true: wypowiedź w toku jest oddawana do przetworzenia; false zostaje tylko dla testów/zgodności. Segmenty już nagrane i kolejka są DOKOŃCZONE
     * (nic nie ginie przy zatrzymaniu w trakcie przetwarzania); sesja jest [SessionState.finished] dopiero po opróżnieniu kolejki.
     */
    fun stop(send: Boolean = true, reason: String? = null) {
        if (phase() == SessionPhase.OFF) return
        val inProgress = _state.value.speaking
        if (micOn) {
            if (send && inProgress) capture.stopAndTake()?.let { enqueue(it, false) } else capture.stop()
            micOn = false
        }
        closeGateWindow()
        _state.update { it.copy(speaking = false, remainingMs = null, stoppedBy = reason) }
        setPhase(SessionPhase.OFF)
        if (!_state.value.busy) setChatEnabled(false)
    }

    /**
     * „Odrzuć” (osobna akcja, UI pyta o potwierdzenie): kończy sesję i usuwa WSZYSTKO, co jeszcze nie zostało przetworzone — wypowiedź w toku i kolejkę (także z pamięci podręcznej).
     * „Stop” i „Wyślij” NIGDY nie odrzucają niczego.
     */
    fun discard() {
        setChatEnabled(false)
        generation?.let { brain.sessionDiscarded(it) }
        generation = null
        val abandoned = queue + listOfNotNull(current)
        val dropped = pendingFiles.size + abandoned.count { it.id == null } + (if (_state.value.speaking) 1 else 0)
        worker?.cancel()
        worker = null
        current = null
        pendingFiles.toList().forEach(::forget)
        queue.clear()
        if (micOn) { capture.stop(); micOn = false }
        closeGateWindow()
        _state.update { it.copy(unsure = emptyList(), speaking = false, remainingMs = null, queued = 0, processing = false, stage = ProcessStage.IDLE, stoppedBy = "Odrzucono nieprzetworzone nagrania ($dropped).", notice = if (dropped > 0) "Odrzucono $dropped nieprzetworzonych nagrań." else null, noticeIsError = false) }
        if (pendingFiles.isNotEmpty()) {
            val warning = "Nie udało się usunąć nagrań (${pendingFiles.size}). Mogą wrócić przy wznowieniu."
            _state.update { it.copy(stoppedBy = warning, notice = warning, noticeIsError = true) }
        }
        if (phase() != SessionPhase.OFF) setPhase(SessionPhase.OFF)
    }

    /** Liczba wypowiedzi czekających albo przetwarzanych (wskaźnik „Przetwarzam N”). */
    val pendingCount: Int get() = _state.value.queued + if (_state.value.processing) 1 else 0

    /** „Dodaj jednak” przy wypowiedzi z listy niepewnych: idzie do asystenta z pominięciem bramki (przez tę samą kolejkę). */
    fun addAnyway(seq: Int) {
        if (generation == null || !belongsTo(owner)) return
        val u = _state.value.unsure.firstOrNull { it.seq == seq } ?: return
        CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.SPEECH, u.text.take(60), com.bioos.domain.quality.OriginalStatus.UNKNOWN, null, null, com.bioos.domain.quality.ChosenKind.ADDED_ANYWAY)
        _state.update { it.copy(unsure = it.unsure.filter { x -> x.seq != seq }) }
        queue.addLast(Item(null, false, null, forcedText = u.text, spokenAtMs = u.spokenAtMs))
        _state.update { it.copy(queued = queue.size) }
        startWorker()
    }

    /** „Usuń” przy pominiętej (niepewnej) wypowiedzi: znika z listy, nic nie jest dodane do szkicu (jawna decyzja użytkownika). */
    fun dismissUnsure(seq: Int) { _state.update { it.copy(unsure = it.unsure.filter { u -> u.seq != seq }) } }

    /** Cofa dodania z ostatnich [SessionConfig.undoSegments] wypowiedzi z mowy (jedno dotknięcie). */
    fun undoLast(conversationId: Long? = owner) {
        val started = generation
        val valid = { generation === started && belongsTo(conversationId) }
        if (!valid()) return
        scope.launch(VoiceTurn(owner, valid, { false }) { _, _ -> }) {
            if (!valid()) return@launch
            val n = config().undoSegments
            val last = _state.value.items.filter { it.added.isNotEmpty() }.takeLast(n)
            if (last.isEmpty()) { note("Nie ma dodań z mowy do cofnięcia.", false); return@launch }
            val removed = brain.undo(last.flatMap { it.added })
            checkVoiceTurn()
            _state.update { s -> s.copy(items = s.items.filter { it !in last }, notice = "Cofnięto $removed z ${last.sumOf { it.added.size }} pozycji z mowy (pozycje zmienione ręcznie są pomijane).", noticeIsError = false) }
        }
    }

    /** Wywoływane cyklicznie (np. co 250 ms) przez hosta: limit ciszy i auto-stop sesji. */
    fun tick() {
        val s = _state.value
        if (s.phase == SessionPhase.OFF) return
        val now = nowMs()
        if (now - lastSpeechMs >= config().idleStopMs) { stop(send = true, reason = "Sesja zakończona: brak mowy przez ${config().idleStopMs / 60_000} min."); return }
        if (s.phase != SessionPhase.LISTENING) return
        val limit = config().silenceLimitSec?.let { it * 1000L }
        if (limit == null) { _state.update { it.copy(remainingMs = null) }; return }
        val left = limit - (now - lastActivityMs)
        if (s.speaking) { _state.update { it.copy(remainingMs = limit) }; return }
        if (left <= 0) pause() else _state.update { it.copy(remainingMs = left) }
    }

    // ---------- zdarzenia z mikrofonu ----------

    private fun onCapture(ev: CaptureEvent, consentAtCapture: Any?) {
        when (ev) {
            CaptureEvent.SpeechStarted -> { speechConsent = consentAtCapture; lastActivityMs = nowMs(); lastSpeechMs = lastActivityMs; _state.update { it.copy(speaking = true) } }
            is CaptureEvent.SpeechEnded -> { lastActivityMs = nowMs(); lastSpeechMs = lastActivityMs; _state.update { it.copy(speaking = false) } }
            is CaptureEvent.Segment -> {
                lastActivityMs = nowMs(); lastSpeechMs = lastActivityMs
                // segment nagrany w oknie nasłuchu nie ginie, nawet gdy sesję zatrzymano chwilę po jego zakończeniu; we wstrzymaniu z bramką jest tylko kandydatem na hasło
                if (phase() == SessionPhase.PAUSED) { if (config().gateEnabled) enqueue(ev.clip, true) }
                else { speechSinceGate = true; enqueue(ev.clip, false) }
            }
            CaptureEvent.Ready -> { com.bioos.domain.diag.Timing.log("mowa", "otwarcie_mikrofonu_do_gotowosci", com.bioos.domain.diag.Timing.ms(micOpenedNs)); haptics.tick(); _state.update { it.copy(ready = true) } }   // krótka wibracja: można mówić
            is CaptureEvent.Lost -> {
                micOn = false; capture.stop()
                _state.update { it.copy(speaking = false, remainingMs = null, notice = "Mikrofon przestał działać (${ev.reason}). Sesja wstrzymana — dotknij „Wznów”.", noticeIsError = true) }
                if (phase() == SessionPhase.LISTENING) { setPhase(SessionPhase.PAUSED); haptics.tick() }
            }
            else -> Unit
        }
    }

    private fun openMic(): Boolean {
        val (v, src) = vad()
        val started = generation ?: return false
        val refused = capture.startSegments(v, src) { ev ->
            val consentAtCapture = consent
            scope.launch { if (started === generation && owner == brain.conversationId) onCapture(ev, consentAtCapture) }
        }
        if (refused != null) { note("Nie można włączyć mikrofonu (${refused}).", true); return false }
        micOn = true; micOpenedNs = com.bioos.domain.diag.Timing.now(); lastActivityMs = nowMs(); _state.update { it.copy(ready = false) }; return true
    }

    private fun touch() { lastActivityMs = nowMs() }

    private fun pause() {
        closeGateWindow()
        if (config().gateEnabled) {
            // bramka: mikrofon zostaje włączony, mowa jest sprawdzana pod kątem hasła (eksperymentalne, cała mowa idzie do dostawcy AI)
        } else if (micOn) { capture.stop(); micOn = false }
        _state.update { it.copy(remainingMs = null, speaking = false) }
        setPhase(SessionPhase.PAUSED); haptics.tick()
    }

    /** Okno otwarte hasłem, które zamknęło się bez żadnej wypowiedzi = aktywacja fałszywa (licznik lokalny). */
    private fun closeGateWindow() {
        if (gateOpened && !speechSinceGate) _state.update { it.copy(gate = it.gate.copy(falseClosed = it.gate.falseClosed + 1)) }
        gateOpened = false; speechSinceGate = false
    }

    private fun setPhase(p: SessionPhase) { _state.update { it.copy(phase = p) }; onPhase(p) }
    private fun note(text: String, err: Boolean) = _state.update { it.copy(notice = text, noticeIsError = err) }

    // ---------- kolejka wypowiedzi ----------

    /** Segmenty niedokończone w poprzedniej sesji (zamknięcie aplikacji, błąd sieci): zbyt stare znikają z komunikatem, reszta jest przetwarzana ponownie. */
    private fun restoreStored() {
        val st = store ?: return
        val purged = runCatching { st.purgeStale(maxAgeMs) }.getOrDefault(0)
        val stored = runCatching { st.loadAll() }.getOrDefault(emptyList())
        val now = wallMs()
        val owned = stored.filter { it.conversationId == owner }
        // Port bez rozmowy nie odtwarza szkicu. Klipy powiązane z rozmową muszą mieć ważny czas.
        val (ignored, left) = owned.partition {
            it.consumed || (owner != null && (it.savedAtMs <= 0L || it.savedAtMs < now - maxAgeMs))
        }
        ignored.mapTo(pendingFiles) { it.id }
        ignored.forEach { forget(it.id) }
        nextId = maxOf(nextId, wallMs(), (stored.maxOfOrNull { it.id } ?: 0L) + 1)
        left.mapTo(pendingFiles) { it.id }
        left.forEach { queue.addLast(Item(it.clip, false, it.id, spokenAtMs = it.savedAtMs)) }   // fragment z poprzedniej sesji: czas zapisu (0 = stary) — nie zamyka otwartego pytania
        val msg = buildList {
            if (purged > 0) add("Usunięto $purged niedokończonych wypowiedzi starszych niż ${maxAgeMs / 3_600_000L} h.")
            if (left.isNotEmpty()) add("Przywrócono ${left.size} niedokończonych wypowiedzi z poprzedniej sesji — przetwarzam.")
        }.joinToString(" ")
        _state.update { state ->
            state.copy(queued = queue.size, notice = when {
                state.noticeIsError -> state.notice
                ignored.isNotEmpty() -> "Pominięto stare lub przetworzone nagrania: " + ignored.size
                else -> msg.ifEmpty { null }
            })
        }
        startWorker()
    }

    private fun enqueue(clip: AudioClip, gateCandidate: Boolean) {
        val id = if (gateCandidate) null else store?.let { s -> runCatching { val i = nextId++; s.save(i, clip, owner); pendingFiles.add(i); i }.getOrNull() }
        queue.addLast(Item(clip, gateCandidate, id, chatConsent = speechConsent, spokenAtMs = wallMs()))
        _state.update { it.copy(queued = queue.size) }
        startWorker()
    }

    private fun startWorker() {
        val started = generation ?: return
        if (queue.isEmpty() || worker?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                drainLoop(started)
            } finally {
                if (generation === started && phase() == SessionPhase.OFF) setChatEnabled(false)
                if (generation === started) _state.update {
                    if (queue.isEmpty() && it.notice?.startsWith("Przywrócono") == true) it.copy(notice = null) else it
                }
            }
        }
        worker = job
        job.start()
    }

    private suspend fun drainLoop(started: Any) {
        while (generation === started && queue.isNotEmpty()) {
            val item = queue.removeFirst()
            current = item
            val active = { generation === started && owner == brain.conversationId }
            val granted = item.chatConsent
            val turn = VoiceTurn(owner, active, { active() && granted != null && granted === consent }, started,
                finishRecording = { if (active() && item.id != null && item.id in pendingFiles) forget(item.id) }
            ) { text, added ->
                if (active() && added.isNotEmpty()) {
                    val reviewed = SpeechItem(++seq, text, added)
                    _state.update { it.copy(items = it.items + reviewed) }
                }
            }
            _state.update { it.copy(queued = queue.size, processing = true, stage = ProcessStage.TRANSCRIBING) }
            try {
                com.bioos.domain.diag.Timing.log("mowa", "kolejka_oczekiwanie", com.bioos.domain.diag.Timing.ms(item.arrivedNs))
                curArrivedNs = item.arrivedNs
                val done = withContext(turn) {
                    turn.checkOwner()
                    if (item.forcedText != null) deliver(item.forcedText, forced = true, spokenAtMs = item.spokenAtMs)
                    else handle(item.clip!!, item.gate, item.spokenAtMs, item.chatConsent, item.id)
                }
                turn.checkOwner()
                com.bioos.domain.diag.Timing.log("mowa", "segment_razem_od_wykrycia_konca", com.bioos.domain.diag.Timing.ms(item.arrivedNs))
                if (done && item.id != null) forget(item.id)
            } finally {
                if (generation === started) {
                    current = null
                    _state.update { it.copy(processing = false, stage = ProcessStage.IDLE) }
                }
            }
        }
    }

    /** @return true = segment załatwiony (można skasować z pamięci podręcznej); false = do ponowienia przy następnej sesji (błąd rozpoznawania albo asystenta). */
    private suspend fun handle(clip: AudioClip, gateCandidate: Boolean, spokenAtMs: Long?, chatConsent: Any?, fileId: Long?): Boolean {
        val problem = ClipCheck.problem(clip)
        if (problem != null) {
            if (!gateCandidate) {
                val shortMsg = problem.substringBefore(" —")
                skip("segment pominięty: $shortMsg")
                note("$shortMsg.", true)
            }
            return true
        }
        val sec = clip.durationMs / 1000.0
        _state.update { it.copy(audioSentSec = it.audioSentSec + sec, segmentsSent = it.segmentsSent + 1, gate = if (gateCandidate) it.gate.copy(checked = it.gate.checked + 1, audioSec = it.gate.audioSec + sec) else it.gate) }
        // każdy etap ma limit czasu: zawieszone połączenie nie trzyma licznika w nieskończoność (segment zostaje w pamięci do następnej sesji, powód widoczny)
        var res = com.bioos.domain.diag.Timing.stage("mowa", "rozpoznawanie_stt") { sttWithTimeout(clip) }
        val nonRetryable = res is SttResult.Failed && (res.kind == SttFailure.CONFIG || res.kind == SttFailure.AUTH)
        if (res is SttResult.Failed && res !== STT_TIMED_OUT && !nonRetryable) res = sttWithTimeout(clip)   // jedno ponowienie dla błędów przejściowych
        val text = when (res) {
            is SttResult.Ok -> res.text
            SttResult.Empty -> {
                if (!gateCandidate) note("Nie wykryto wyraźnej mowy w nagraniu — mów bliżej mikrofonu lub sprawdź Ustawienia → Głos.", false)
                return true
            }
            is SttResult.Failed -> {
                if (fileId == null && !gateCandidate && store != null) {
                    val message = "Nie udało się zapisać ani rozpoznać nagrania. Nagraj wypowiedź ponownie."
                    skip(message)
                    note(message, true)
                    return true
                }
                if (res === STT_TIMED_OUT) {
                    val m = "Rozpoznawanie mowy nie odpowiada (po ${STT_TIMEOUT_MS / 1000} s) — segment zostaje w pamięci do następnej sesji."
                    skip(m.replaceFirstChar { it.lowercase() })
                    note(m, true)
                    return false
                }
                val permanent = res.kind == SttFailure.CONFIG || res.kind == SttFailure.AUTH
                val suffix = if (permanent) "" else " — segment zostaje w pamięci do następnej sesji"
                skip("nie rozpoznano wypowiedzi (${res.message.take(120)})$suffix")
                note(res.message, true)
                return permanent
            }
        }
        // Preserve retryable STT failures as WAVs. Once text can change the draft, retry only
        // via its persisted message and the original, still-valid session consent.
        if (fileId != null && runCatching { store?.claim(fileId, owner) }.isFailure) {
            note("Nie można zabezpieczyć nagrania. Wstrzymano dodawanie. Sprawdź szkic.", true)
            return false
        }
        if (!gateCandidate) VoiceStop.parse(text)?.let { vs ->
            // polecenie głosowe „stop” / „stop i wyślij” (na końcu wypowiedzi albo samo): reszta tekstu jest przetworzona, potem sesja się kończy; kolejka zostaje dokończona
            val n = ++heardSeq
            hear(n, text, if (vs.send) "polecenie: wyślij" else "polecenie: stop")
            // mikrofon zatrzymuje się OD RAZU po rozpoznaniu polecenia (przed przetwarzaniem reszty tekstu); wypowiedź w toku jest wysłana, nic nie jest odrzucane
            stop(send = true, reason = if (vs.send) "Zatrzymano poleceniem „wyślij”." else "Zatrzymano poleceniem „stop”.")
            val ok = vs.remainder.isBlank() || deliver(vs.remainder, spokenAtMs = spokenAtMs, chatConsent = chatConsent)
            com.bioos.domain.diag.Timing.log(if (vs.send) "stop_i_wyslij" else "stop", "od_wykrycia_konca_do_zatrzymania", com.bioos.domain.diag.Timing.ms(curArrivedNs))
            return ok
        }
        if (gateCandidate) {
            // wstrzymanie z bramką: tylko hasło otwiera okno; reszta jest odrzucana (nie idzie do asystenta)
            if (phase() != SessionPhase.PAUSED || !WakeGateMatcher.matches(text)) return true
            _state.update { it.copy(gate = it.gate.copy(activations = it.gate.activations + 1)) }
            resume(ResumeSource.GATE)
            val rest = WakeGateMatcher.remainder(text).orEmpty()
            if (rest.isBlank()) return true
            return deliver(rest, spokenAtMs = spokenAtMs, chatConsent = chatConsent)
        }
        return deliver(text, spokenAtMs = spokenAtMs, chatConsent = chatConsent)
    }

    private suspend fun deliver(text: String, forced: Boolean = false, spokenAtMs: Long? = null, chatConsent: Any? = null): Boolean {
        checkVoiceTurn()
        val answer = brain.answerIfPending(text, spokenAtMs)
        if (answer == null && !forced && !isDictation(text)) {
            val verdict = SpeechGate.classify(text, knownProduct())
            if (verdict == SpeechGate.Verdict.UNSURE) {
                val n = ++heardSeq
                hear(n, text, "niepewne — nie dodano do szkicu (Potwierdź i dodaj)")
                _state.update { it.copy(unsure = (it.unsure + Unsure(n, text, spokenAtMs)).takeLast(20), notice = null, noticeIsError = false) }
                return true
            }
        }
        checkVoiceTurn()
        val turn = currentCoroutineContext()[VoiceTurn]
        _state.update { it.copy(stage = ProcessStage.ASSISTANT) }
        val r = answer ?: com.bioos.domain.diag.Timing.stage("mowa", "bramka_i_asystent_do_szkicu") {
            withTimeoutOrNull(ASSISTANT_TIMEOUT_MS) { brain.handleSession(text, spokenAtMs) { chatConsent != null && turn?.chatAllowed?.invoke() == true } } ?: BrainReply("", "Asystent nie odpowiada (po ${ASSISTANT_TIMEOUT_MS / 1000} s). Przed ponowieniem sprawdź szkic.")
        }
        checkVoiceTurn()
        val n = ++heardSeq
        if (r.error != null) { note(r.error, true); hear(n, text, "błąd: ${r.error.take(60)}"); return false }
        hear(n, text, when { r.added.isNotEmpty() -> "dodano: ${r.added.joinToString { it.name }}"; r.ignored.isNotEmpty() -> "pominięto (nie do asystenta)"; r.spoken.trim().endsWith("?") -> "pytanie asystenta"; else -> r.spoken.trim().take(70).ifEmpty { "bez zmian w szkicu" } })
        if (r.ignored.isNotEmpty()) r.ignored.forEach { skip("„${it.take(80)}”") }
        val item = SpeechItem(++seq, text, r.added)
        val spoken = r.spoken.trim()
        _state.update { s ->
            s.copy(
                items = if (r.added.isNotEmpty()) s.items + item else s.items,
                questions = if (spoken.endsWith("?")) s.questions + spoken else s.questions,
                notice = if (s.noticeIsError) null else s.notice,
                noticeIsError = if (s.noticeIsError) false else s.noticeIsError
            )
        }
        return true
    }

    private suspend fun sttWithTimeout(clip: AudioClip): SttResult = withTimeoutOrNull(STT_TIMEOUT_MS) {
        checkVoiceTurn()
        transcribe(clip).also { checkVoiceTurn() }
    } ?: STT_TIMED_OUT

    companion object {
        /** Limity czasu etapów (powyżej nich licznik nie wisi: segment wraca do pamięci z powodem). Model ma własny limit 60 s w [com.bioos.data.kitchen.KitchenBrain]. */
        const val STT_TIMEOUT_MS = 45_000L
        const val ASSISTANT_TIMEOUT_MS = 90_000L
        private val STT_TIMED_OUT = SttResult.Failed(SttFailure.NETWORK, "czas minął")
    }

    private fun skip(text: String) = _state.update { it.copy(skipped = (it.skipped + text).takeLast(30)) }
}
