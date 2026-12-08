package com.bioos.domain.quality

import java.text.Normalizer
import kotlinx.coroutines.launch

/**
 * LOKALNY DZIENNIK POPRAWEK — główna miara jakości rozpoznawania po wydaniu (decyzja użytkownika 2026-11-25). Zdarzenie powstaje, gdy użytkownik zmienia lub usuwa przypisanie produktu do frazy
 * (import, czat, mowa, dziennik) albo wybiera „Dodaj jednak”. „Zatwierdź pewne” bez zmian NIE tworzy zdarzeń (tylko licznik). Bez dźwięku, danych zdrowotnych i danych cyklu; retencja 12 miesięcy;
 * kasowanie i eksport na żądanie; dane nie opuszczają telefonu. Czysta logika (bez Androida).
 */
enum class CorrectionContext { IMPORT, CHAT, SPEECH, JOURNAL }
enum class OriginalStatus { SURE, CHOOSE, UNKNOWN }
enum class ChosenKind { PRODUCT, REMOVED, SKIPPED, ADDED_ANYWAY }
enum class RiskCategory(val label: String) { FAT("tłuszcze"), DAIRY("nabiał"), STATE("stan/forma"), MEASURE("miara"), OTHER("inne") }

data class CorrectionEvent(
    val timestampMs: Long,
    val context: CorrectionContext,
    val phraseKey: String,
    val phrase: String,
    val originalProductId: Long?,
    val originalSource: String?,
    val originalStatus: OriginalStatus,
    val chosenKind: ChosenKind,
    val chosenProductId: Long?,
    val chosenSource: String?,
    val chosenRef: String?,
    val chosenName: String?,
    val risk: RiskCategory
) {
    /** Użytkownik ZMIENIŁ to, co aplikacja zaproponowała (wybór, usunięcie, pominięcie) — „Dodaj jednak” nie jest poprawką przypisania. */
    val changedByUser: Boolean get() = chosenKind != ChosenKind.ADDED_ANYWAY
}

object CorrectionRisk {
    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('ł', 'l')
    private val FAT = Regex("(^|\\W)(olej|oliw|masl|margaryn|smalec|tluszcz|oil|butter|lard)")
    private val DAIRY = Regex("(^|\\W)(mlek|ser\\b|sery|serek|twarog|smiet|jogurt|kefir|maslank|milk|cheese|cream|yog)")
    private val STATE = Regex("(puszk|gotowan|surow|suszon|mrozon|wedzon|smazon|pieczon|kiszon|solon|canned|cooked|raw|dried|frozen|smoked)")
    private val MEASURE = Regex("(lyzk|lyzecz|szklank|garsc|szczypt|plaster|kromk|tbsp|tsp|cup)")

    /** Kategoria ryzyka błędu z frazy i nazw produktów (pierwszeństwo: tłuszcze, nabiał, stan/forma, miara). */
    fun classify(phrase: String, vararg names: String?): RiskCategory {
        val t = fold((listOf(phrase) + names.filterNotNull()).joinToString(" "))
        return when {
            FAT.containsMatchIn(t) -> RiskCategory.FAT
            DAIRY.containsMatchIn(t) -> RiskCategory.DAIRY
            STATE.containsMatchIn(t) -> RiskCategory.STATE
            MEASURE.containsMatchIn(t) -> RiskCategory.MEASURE
            else -> RiskCategory.OTHER
        }
    }

    /** Składniki o dużym wpływie na kalorie (olej, masło, ser, mąka, cukier): domyślny produkt tylko po JAWNEJ decyzji użytkownika (z dodatkowym potwierdzeniem). */
    private val HIGH = Regex("(^|\\W)(olej\\w*|oliw\\w*|masl\\w*|ser|sery|sera|serow|serek\\w*|make|maka|maki|mak\\w*|cukier\\w*|cukr\\w*)(\\W|$)")
    fun highImpact(phrase: String): Boolean {
        val t = fold(phrase)
        return HIGH.containsMatchIn(t) && !Regex("(^|\\W)(makaron|makrela|maslank)").containsMatchIn(t)
    }
}

/** Zdarzenia, które wolno zapisać, tylko z fraz kulinarnych: dodatkowa asekuracja prywatności (nic poza frazą, nazwami produktów i identyfikatorami). */
data class PhraseCount(val phrase: String, val count: Int)

data class QualityStats(
    val totalEvents: Int,
    val events30d: Int,
    /** Pewne decyzje zmienione przez użytkownika w ostatnich 30 dniach. */
    val sureChanged30d: Int,
    /** „Zatwierdź pewne” bez zmian w ostatnich 30 dniach (licznik, bez zdarzeń). */
    val confirmedUnchanged30d: Int,
    /** Odsetek pewnych zmienionych przez użytkownika (30 dni); null, gdy nie było ani zmian, ani zatwierdzeń (brak danych, nie 0%). */
    val changedShare30d: Double?,
    val topPhrases: List<PhraseCount>,
    val byContext: Map<CorrectionContext, Int>,
    val byRisk: Map<RiskCategory, Int>
)

data class DefaultSuggestion(val phraseKey: String, val phrase: String, val productRef: String, val productName: String, val count: Int, val highImpact: Boolean)

object CorrectionStats {
    const val DAY_MS = 86_400_000L
    const val RETENTION_DAYS = 365
    const val MIN_SAME_CHOICES = 2

    fun compute(events: List<CorrectionEvent>, confirmedUnchanged30d: Int, nowMs: Long): QualityStats {
        val recent = events.filter { it.timestampMs >= nowMs - 30 * DAY_MS }
        val sureChanged = recent.count { it.originalStatus == OriginalStatus.SURE && it.changedByUser }
        val denom = sureChanged + confirmedUnchanged30d
        val top = events.groupingBy { it.phraseKey }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(10)
            .map { e -> PhraseCount(events.first { it.phraseKey == e.key }.phrase, e.value) }
        return QualityStats(events.size, recent.size, sureChanged, confirmedUnchanged30d, if (denom == 0) null else sureChanged.toDouble() / denom, top,
            events.groupingBy { it.context }.eachCount(), events.groupingBy { it.risk }.eachCount())
    }

    /** Fraza poprawiona ≥ 2 razy na TEN SAM produkt (i bez istniejącego domyślnego) → propozycja „zapamiętaj jako domyślne”. Najczęstsze pierwsze; wynik zawsze wymaga decyzji użytkownika. */
    fun suggestions(events: List<CorrectionEvent>, existingDefaultKeys: Set<String>): List<DefaultSuggestion> =
        events.filter { it.chosenKind == ChosenKind.PRODUCT && it.chosenRef != null && it.phraseKey.isNotBlank() && it.phraseKey !in existingDefaultKeys }
            .groupBy { it.phraseKey to it.chosenRef!! }
            .filter { it.value.size >= MIN_SAME_CHOICES }
            .map { (k, v) -> val last = v.maxByOrNull { it.timestampMs }!!; DefaultSuggestion(k.first, last.phrase, k.second, last.chosenName.orEmpty(), v.size, CorrectionRisk.highImpact(last.phrase)) }
            .sortedWith(compareByDescending<DefaultSuggestion> { it.count }.thenBy { it.phrase })
}

/** Port magazynu (Room w aplikacji, pamięć w testach). */
interface CorrectionStore {
    suspend fun add(e: CorrectionEvent)
    suspend fun all(): List<CorrectionEvent>
    suspend fun purgeBefore(ms: Long): Int
    suspend fun clearAll()
    suspend fun addConfirmed(dayKey: String, n: Int)
    suspend fun confirmedSince(dayKey: String): Int
    suspend fun purgeCountersBefore(dayKey: String)
}

/** Usługa dziennika: zapis zdarzeń i licznika, statystyki, propozycje, retencja, eksport. [keyOf] = ta sama normalizacja frazy co rozpoznawanie/pamięć wyborów. */
class CorrectionLogService(
    private val store: CorrectionStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val keyOf: (String) -> String = { it.trim().lowercase() },
    private val dayKeyOf: (Long) -> String = { ms -> java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() }
) {
    suspend fun record(
        context: CorrectionContext, phrase: String, status: OriginalStatus, originalProductId: Long?, originalSource: String?, chosenKind: ChosenKind,
        chosenProductId: Long? = null, chosenSource: String? = null, chosenRef: String? = null, chosenName: String? = null, originalName: String? = null
    ) {
        val key = keyOf(phrase); if (key.isBlank()) return
        store.add(CorrectionEvent(nowMs(), context, key, phrase.trim().take(120), originalProductId, originalSource, status, chosenKind, chosenProductId, chosenSource, chosenRef, chosenName?.take(120),
            CorrectionRisk.classify(phrase, originalName, chosenName)))
    }

    /** „Zatwierdź pewne” bez zmian: tylko licznik dnia (żadnych zdarzeń). */
    suspend fun confirmedUnchanged(n: Int) { if (n > 0) store.addConfirmed(dayKeyOf(nowMs()), n) }

    suspend fun stats(): QualityStats {
        val now = nowMs()
        return CorrectionStats.compute(store.all(), store.confirmedSince(dayKeyOf(now - 30 * CorrectionStats.DAY_MS)), now)
    }

    suspend fun suggestions(existingDefaultKeys: Set<String>): List<DefaultSuggestion> = CorrectionStats.suggestions(store.all(), existingDefaultKeys)

    /** Retencja 12 miesięcy: starsze zdarzenia i liczniki znikają (wywoływane przy starcie aplikacji). Zwraca liczbę usuniętych zdarzeń. */
    suspend fun purgeOld(): Int {
        val before = nowMs() - CorrectionStats.RETENTION_DAYS * CorrectionStats.DAY_MS
        store.purgeCountersBefore(dayKeyOf(before))
        return store.purgeBefore(before)
    }

    suspend fun clearAll() { store.clearAll() }

    /** Eksport na żądanie (JSON): tylko zdarzenia dziennika. */
    suspend fun exportJson(): String {
        val arr = org.json.JSONArray()
        for (e in store.all()) arr.put(org.json.JSONObject()
            .put("czas", e.timestampMs).put("kontekst", e.context.name).put("fraza", e.phrase).put("klucz", e.phraseKey).put("status_pierwotny", e.originalStatus.name)
            .put("produkt_pierwotny_id", e.originalProductId ?: org.json.JSONObject.NULL).put("produkt_pierwotny_zrodlo", e.originalSource ?: org.json.JSONObject.NULL)
            .put("wynik", e.chosenKind.name).put("produkt_wybrany_id", e.chosenProductId ?: org.json.JSONObject.NULL).put("produkt_wybrany_zrodlo", e.chosenSource ?: org.json.JSONObject.NULL)
            .put("produkt_wybrany_nazwa", e.chosenName ?: org.json.JSONObject.NULL).put("ryzyko", e.risk.name))
        return org.json.JSONObject().put("typ", "bioos-dziennik-poprawek").put("wersja", 1).put("zdarzenia", arr).toString(2)
    }
}

/**
 * Punkt zapisu dla miejsc w interfejsie i serwisach (bez przekazywania zależności przez cały kod): usługę ustawia aplikacja przy starcie; zapis jest asynchroniczny i NIGDY nie blokuje ani nie psuje
 * działania użytkownika (błąd dziennika jest połykany z logiem).
 */
object CorrectionRecorder {
    @Volatile var service: CorrectionLogService? = null
    @Volatile var scope: kotlinx.coroutines.CoroutineScope? = null
    @Volatile var onError: (Throwable) -> Unit = {}

    private fun launch(block: suspend CorrectionLogService.() -> Unit) {
        val s = service ?: return; val sc = scope ?: return
        sc.launch { runCatching { s.block() }.onFailure(onError) }
    }

    fun correction(
        context: CorrectionContext, phrase: String, status: OriginalStatus, originalProductId: Long?, originalSource: String?, chosenKind: ChosenKind,
        chosenProductId: Long? = null, chosenSource: String? = null, chosenRef: String? = null, chosenName: String? = null, originalName: String? = null
    ) = launch { record(context, phrase, status, originalProductId, originalSource, chosenKind, chosenProductId, chosenSource, chosenRef, chosenName, originalName) }

    fun confirmedUnchanged(n: Int) = launch { confirmedUnchanged(n) }
}
