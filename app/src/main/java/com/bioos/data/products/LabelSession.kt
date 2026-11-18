package com.bioos.data.products

import com.bioos.domain.products.Ean
import com.bioos.domain.products.LabelField
import com.bioos.domain.products.LabelMerge
import com.bioos.domain.products.LabelParams
import com.bioos.domain.products.LabelPhotoResult
import com.bioos.domain.products.LabelReading
import com.bioos.domain.products.LabelRows
import com.bioos.domain.products.LabelRowsResult
import com.bioos.domain.products.LabelTable
import com.bioos.domain.products.MergedLabel
import com.bioos.domain.products.OcrLine
import com.bioos.domain.products.PhotoReading
import com.bioos.domain.products.ReadOrigin
import com.bioos.domain.products.toReading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class OcrOutput(val text: String, val lines: List<OcrLine> = emptyList())

/** OCR na telefonie (ML Kit, offline). Zdjęcie wskazuje numer — platforma trzyma bitmapy, a ta klasa nie zna Androida (testy z atrapą). */
fun interface LabelOcr { suspend fun recognize(photo: Int): Result<OcrOutput> }
/** Kod kreskowy ze zdjęcia (ML Kit przyjmuje bitmapę); null = brak kodu na zdjęciu. */
fun interface LabelBarcodeReader { suspend fun read(photo: Int): String? }
/** AI ze zdjęcia — wołane TYLKO po wyraźnym poleceniu użytkownika i tylko dla zdjęć, na których OCR nie ustalił wszystkich pól. */
fun interface LabelAiReader { suspend fun read(photo: Int): Result<LabelPhotoResult> }

/** WSZYSTKIE zdjęcia sesji w JEDNYM zapytaniu do AI (tabela rozdzielona między zdjęcia) — wołane tylko po kliknięciu użytkownika. */
fun interface LabelMultiAiReader { suspend fun read(photos: List<Int>): Result<LabelRowsResult> }

enum class PhotoStatus { READING, DONE, FAILED }

data class PhotoState(
    val id: Int,
    val status: PhotoStatus,
    val local: LabelReading? = null,
    val ai: LabelReading? = null,
    val barcode: String? = null,
    /** OCR nie dał prawie żadnego tekstu (nieczytelne / za ciemne / rozmyte). */
    val unreadable: Boolean = false,
    val aiSent: Boolean = false,
    val error: String? = null,
    /** Tekst z OCR (do dopasowania po kolejności między zdjęciami). */
    val text: String = ""
)

data class SessionState(
    val photos: List<PhotoState> = emptyList(),
    val merged: MergedLabel = LabelMerge.merge(emptyList()),
    /** Zdjęcia, które mogłyby pójść do AI (tabela niekompletna albo nieczytelne) — dopiero po kliknięciu użytkownika. */
    val aiCandidates: List<Int> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
    /** Odczyt AI ze wszystkich zdjęć naraz (jedno zapytanie); null = nie wysyłano. */
    val aiAll: LabelReading? = null,
    /** Kilka zdjęć, a lokalny odczyt nie złożył kompletnych wierszy (nazwy osobno, wartości osobno) — proponujemy jedno zapytanie ze wszystkimi zdjęciami. */
    val aiAllSuggested: Boolean = false
) {
    val missingRequired: List<LabelField> get() = merged.missingRequired
    /** Zdjęcia, których dane faktycznie poszły do dostawcy AI. */
    val sentToAi: List<Int> get() = photos.filter { it.aiSent }.map { it.id }
}

/**
 * Sesja dodawania produktu ze zdjęć: wiele zdjęć → odczyt lokalny (OCR + [LabelTable]) → scalenie ([LabelMerge]) → opcjonalnie AI dla braków (na polecenie).
 * Niczego nie zapisuje; zdjęcia (bitmapy) trzyma wywołujący i usuwa po odczycie.
 */
class LabelSession(
    private val ocr: LabelOcr,
    private val barcode: LabelBarcodeReader,
    private val ai: LabelAiReader?,
    private val maxPhotos: Int = LabelParams.MAX_PHOTOS,
    private val aiAllReader: LabelMultiAiReader? = null
) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()
    private val lock = Mutex()

    companion object { const val MIN_READABLE_CHARS = 15 }

    /** Dodaje i odczytuje zdjęcie lokalnie. Zwraca false, gdy przekroczono limit zdjęć. */
    suspend fun add(id: Int): Boolean {
        if (_state.value.photos.size >= maxPhotos) { _state.update { it.copy(message = "Limit to $maxPhotos zdjęć w jednej sesji — usuń któreś, żeby dodać nowe.") }; return false }
        if (_state.value.photos.any { it.id == id }) return false
        _state.update { it.copy(photos = it.photos + PhotoState(id, PhotoStatus.READING), busy = true, message = null) }
        val code = runCatching { barcode.read(id) }.getOrNull()?.let { Ean.clean(it) }?.takeIf { Ean.error(it) == null }
        val res = runCatching { ocr.recognize(id) }.getOrElse { Result.failure(it) }
        lock.withLock {
            res.fold(
                onSuccess = { o ->
                    val table = LabelTable.parse(o.text)
                    val reading = if (table.per100.isEmpty() && table.perPortion.isEmpty()) table.copy(name = LabelTable.guessName(o.lines)) else table
                    val unreadable = o.text.filter { it.isLetterOrDigit() }.length < MIN_READABLE_CHARS
                    update(id) { it.copy(status = PhotoStatus.DONE, local = reading, barcode = code, unreadable = unreadable, text = o.text) }
                },
                onFailure = { e -> update(id) { it.copy(status = PhotoStatus.FAILED, barcode = code, error = e.message ?: "Nie udało się odczytać zdjęcia.") } }
            )
        }
        return true
    }

    fun remove(id: Int) {
        _state.update { s -> recompute(s.copy(photos = s.photos.filterNot { it.id == id }, message = null)).copy(busy = false) }
    }

    /**
     * Wysyła do AI TYLKO zdjęcia z [SessionState.aiCandidates] (tabela niekompletna lub nieczytelne) — wywoływane po kliknięciu użytkownika.
     * Odczyt AI uzupełnia wyłącznie pola, których OCR nie ustalił (scalanie nie pozwala mu nadpisać odczytu lokalnego).
     */
    suspend fun runAi(): Int {
        val reader = ai ?: run { _state.update { it.copy(message = "Brak skonfigurowanego AI (klucz i model w Ustawieniach).") }; return 0 }
        val targets = _state.value.aiCandidates
        if (targets.isEmpty()) { _state.update { it.copy(message = "Nie ma zdjęć, które warto wysłać do AI — dodaj zdjęcie tabeli wartości odżywczych albo wpisz liczby ręcznie.") }; return 0 }
        _state.update { it.copy(busy = true, message = null) }
        var ok = 0
        for (id in targets) {
            val r = runCatching { reader.read(id) }.getOrElse { Result.failure(it) }
            lock.withLock {
                r.fold(
                    onSuccess = { res -> ok++; update(id) { it.copy(ai = res.toReading(), aiSent = true) } },
                    onFailure = { e -> update(id) { it.copy(aiSent = true, error = "AI: ${e.message ?: "odczyt nie powiódł się"}") } }
                )
            }
        }
        _state.update { it.copy(busy = false) }
        return ok
    }

    /**
     * WSZYSTKIE zdjęcia sesji w jednym zapytaniu (po kliknięciu użytkownika): model zwraca sekcje z nazwami i wartościami, a kod paruje po kolejności, gdy ich liczby się zgadzają.
     * Odczyt AI uzupełnia tylko pola, których nie ustalono lokalnie. Zwraca liczbę sparowanych wierszy.
     */
    suspend fun runAiAll(): Int {
        val reader = aiAllReader ?: run { _state.update { it.copy(message = "Brak skonfigurowanego AI (klucz i model w Ustawieniach).") }; return 0 }
        val ids = _state.value.photos.filter { it.status != PhotoStatus.READING }.map { it.id }.sorted()
        if (ids.isEmpty()) { _state.update { it.copy(message = "Najpierw dodaj zdjęcia.") }; return 0 }
        _state.update { it.copy(busy = true, message = null) }
        val r = runCatching { reader.read(ids) }.getOrElse { Result.failure(it) }
        var n = 0
        lock.withLock {
            r.fold(
                onSuccess = { res ->
                    val reading = LabelRows.toReading(res); n = reading.pairs.size
                    _state.update { s -> recompute(s.copy(photos = s.photos.map { it.copy(aiSent = true) }, aiAll = reading)).copy(busy = false) }
                },
                onFailure = { e -> _state.update { s -> s.copy(photos = s.photos.map { it.copy(aiSent = true) }, busy = false, message = "AI: ${e.message ?: "odczyt nie powiódł się"}") } }
            )
        }
        return n
    }

    private fun update(id: Int, change: (PhotoState) -> PhotoState) {
        _state.update { s -> recompute(s.copy(photos = s.photos.map { if (it.id == id) change(it) else it })).let { n -> n.copy(busy = n.photos.any { p -> p.status == PhotoStatus.READING }) } }
    }

    private fun recompute(s: SessionState): SessionState {
        val readings = s.photos.flatMap { p ->
            listOfNotNull(
                p.local?.let { PhotoReading(p.id, ReadOrigin.LOCAL, it, p.barcode) },
                p.ai?.let { PhotoReading(p.id, ReadOrigin.AI, it, null) }
            ).ifEmpty { if (p.barcode != null) listOf(PhotoReading(p.id, ReadOrigin.LOCAL, LabelReading(), p.barcode)) else emptyList() }
        }
        // dopasowanie po kolejności MIĘDZY zdjęciami: nazwy na jednym zdjęciu, wartości na innym — liczymy na tekście wszystkich zdjęć, ale bierzemy tylko to, czego pojedyncze zdjęcia nie ustaliły
        val done = s.photos.filter { it.status == PhotoStatus.DONE }.sortedBy { it.id }
        val combined = if (done.size >= 2) LabelTable.parse(done.joinToString("\n") { it.text }) else null
        val own = s.photos.mapNotNull { it.local }
        val extra = combined?.let { c ->
            val known100 = own.flatMap { it.per100.keys + it.perPortion.keys }.toSet()
            c.copy(per100 = c.per100.filterKeys { it !in known100 }, perPortion = c.perPortion.filterKeys { it !in known100 }, name = null, brand = null)
        }?.takeIf { !it.isEmpty || it.pairProblems.isNotEmpty() }
        val allReadings = readings + listOfNotNull(
            extra?.let { PhotoReading(0, ReadOrigin.LOCAL, it, null) },
            s.aiAll?.let { PhotoReading(0, ReadOrigin.AI, it, null) }
        )
        val merged = LabelMerge.merge(allReadings)
        val suggested = s.aiAll == null && done.size >= 2 && s.photos.none { it.status == PhotoStatus.READING } && (merged.values.size < 2 || merged.pairProblems.isNotEmpty())
        val candidates = if (merged.missingRequired.isEmpty() || merged.portionMode) emptyList() else s.photos.filter { p ->
            p.status != PhotoStatus.READING && p.ai == null && (p.unreadable || (p.local != null && !p.local.isEmpty && !p.local.hasCore) || p.status == PhotoStatus.FAILED)
        }.map { it.id }
        return s.copy(merged = merged, aiCandidates = candidates, aiAllSuggested = suggested)
    }
}
