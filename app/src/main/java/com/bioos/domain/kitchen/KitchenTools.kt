package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.Simulation
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.checkedDietRecord

// ---------- porty (implementacje: Room w data/kitchen, atrapy w testach) ----------

/** Produkty użytkownika. Tylko odczyt oraz zapis wagi sztuki — nic więcej model nie zmienia w bazie produktów. */
interface ProductCatalog {
    suspend fun all(): List<ProductData>
    /** Skaner dziennika obsługuje także produkty rozliczane wyłącznie w porcjach. */
    suspend fun forScanner(): List<ProductData> = all()
    suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData>

    /** Po dodaniu produktu do szkicu: uzupełnij brakujące mikro w TLE (nie blokuje czatu; bez powtórzeń dla tego samego produktu). Domyślnie nic. */
    fun requestMicroFill(productId: Long) {}

    /** Przełącznik „Szukaj brakujących produktów w internecie”: null = nie zdecydowano (pytamy użytkownika), false = wyłączony. */
    fun onlineEnabled(): Boolean? = false
    fun setOnlineEnabled(value: Boolean) {}
    /** Szukanie w internecie po NAZWIE (tylko przy włączonym przełączniku; limity, bufor i atrybucja po stronie danych). */
    suspend fun searchOnline(query: String): OnlineLookup = OnlineLookup.Off
    /** Zapis wybranego produktu z internetu jako „do potwierdzenia” (albo istniejącego o tym samym kodzie); null = nie udało się. */
    suspend fun adopt(product: ProductData): ProductData? = null

    /** Konflikt danych przerywa automatyczny wybór także wtedy, gdy są inni kandydaci. */
    suspend fun adoptForGrams(product: ProductData): ProductData? = product.checkedDietRecord(adopt(product))

    /** Ten sam klucz co przy zapisie posiłku. Bez adopcji, odświeżania miar i zapisu preferencji. */
    suspend fun existingForDiet(product: ProductData): ProductData? =
        if (product.id > 0) all().firstOrNull { it.id == product.id } else null
    /** Zmiany przełącznika szukania w internecie (do automatycznego dokończenia składników po jego włączeniu z dowolnego miejsca). */
    fun onlineEnabledFlow(): kotlinx.coroutines.flow.Flow<Boolean?> = kotlinx.coroutines.flow.flowOf(onlineEnabled())
    /** Lokalna polska baza społeczności (Open Food Facts, przefiltrowana do Polski) — wyniki NIE są jeszcze w bazie produktów (id = 0), zapis przez [adopt]. */
    suspend fun searchCommunity(query: String): List<ProductData> = emptyList()
    /** Czy tekst to WYŁĄCZNIE znana marka (indeks marek: produkty własne + baza PL). */
    suspend fun isKnownBrand(text: String): Boolean = false
    /** Literal token, without the fuzzy search used for brand suggestions. */
    suspend fun hasBrandToken(token: String): Boolean = isKnownBrand(token)
    /** Czy tekst zawiera znaną markę (np. „serek wiejski piątnica”). */
    suspend fun mentionsKnownBrand(text: String): Boolean = false
    /** Liczba produktów w polskiej bazie społeczności (0 = nie zaimportowana) — do komunikatu „co sprawdzono”. */
    suspend fun communityCount(): Int = 0
    /** Wszystkie trafienia z bazy PL (do listy wyników, np. „produkty marki X”) — [limit] ponad domyślne 8. */
    suspend fun searchCommunityAll(query: String, limit: Int): List<ProductData> = searchCommunity(query)
    /** Baza referencyjna (USDA SR Legacy, Matvaretabellen, CIQUAL) z polskimi etykietami i wagami sztuk — wyniki niezapisane w bazie użytkownika (id = 0). */
    suspend fun searchReference(query: String, limit: Int = 8): List<ProductData> = emptyList()
    /** Szacunek AI wagi jednej sztuki produktu (osobne, walidowane zapytanie); zapisany przy produkcie ze znacznikiem „!” (szacunek AI). */
    suspend fun estimatePieceWeight(product: ProductData): PieceWeightOutcome = PieceWeightOutcome.Off
    /** Szacunek AI dla produktu spoza baz (osobne, walidowane zapytanie). Zapisany produkt ma źródło AI_ESTIMATE i jest „do potwierdzenia”. */
    suspend fun estimateAi(name: String): AiEstimateOutcome = AiEstimateOutcome.Off
    /** „Potwierdzone z opakowaniem” — oznacza produkt jako sprawdzony. */
    suspend fun confirmProduct(id: Long): Boolean = false
    /** Wspólny rozstrzygacz (ten sam co import przepisu): słownik, rozpoznawacz, pamięć wyborów, wykluczenia. Domyślnie „nieznane” (wtedy działa dotychczasowa drabina). */
    suspend fun resolveShared(phrase: String): SharedResolution = SharedResolution.Unknown
    /** Podgląd bez adopcji i bez odświeżania rekordów. Nigdy nie zastępuj go zapisującym resolveShared. */
    suspend fun previewShared(phrase: String): SharedResolution = SharedResolution.Unknown
    /** Kolejność opcji w wyborze produktu wg użycia („Moje domyślne” → ostatnio użyte → najczęstsze); tylko kolejność, nic nie jest wybierane. Domyślnie bez zmian. */
    suspend fun orderByUsage(candidates: List<ProductData>, phrase: String): List<ProductData> = candidates
    suspend fun usageForDictation(): Map<Long, com.bioos.domain.products.UsageStat> = emptyMap()
    /** Odwołanie do produktu z „Moich domyślnych” dla frazy (null = brak); służy tylko do oznaczenia ★ w wynikach wyszukiwania. */
    fun defaultRefFor(phrase: String): String? = null
}

sealed class PieceWeightOutcome {
    object Off : PieceWeightOutcome()
    data class Estimated(val grams: Double, val product: ProductData) : PieceWeightOutcome()
    data class Failed(val reason: String) : PieceWeightOutcome()
}

sealed class AiEstimateOutcome {
    /** AI niedostępne (brak klucza/modelu) albo wyłączone — krok pominięty. */
    object Off : AiEstimateOutcome()
    data class Estimated(val product: ProductData) : AiEstimateOutcome()
    /** AI nie rozpoznaje produktu. */
    object Unknown : AiEstimateOutcome()
    /** Odpowiedź odrzucona przez kod (zakresy, spójność kcal z makro) — użytkownik zostaje zapytany. */
    data class Inconsistent(val reason: String) : AiEstimateOutcome()
    data class Failed(val message: String) : AiEstimateOutcome()
}

/** Pozycja listy wyników: produkt i opis źródła („własny”, „USDA”, „baza PL”…). */
data class SearchItem(val product: ProductData, val originLabel: String)

/** Skąd pochodzi dodany składnik — do jednozdaniowego podsumowania tury („2 z bazy, 1 z internetu, 1 szacunek AI !”). */
enum class AddOrigin { LOCAL, COMMUNITY, WEB, AI_ESTIMATE }

/** Wynik szukania w internecie widziany przez warstwę rozmowy. */
sealed class OnlineLookup {
    /** Przełącznik wyłączony, nie zdecydowano albo brak źródła — nic nie zostało wysłane. */
    object Off : OnlineLookup()
    data class Hits(val products: List<ProductData>, val attribution: String) : OnlineLookup()
    data class NoHits(val attribution: String) : OnlineLookup()
    data class RateLimited(val retryAfterSec: Int) : OnlineLookup()
    data class Failed(val message: String) : OnlineLookup()
}

/** Szkic dania bieżącej rozmowy. */
interface DraftStore {
    suspend fun load(): KitchenDraft
    suspend fun save(draft: KitchenDraft)
}

data class WriteOutcome(
    val ok: Boolean,
    val message: String,
    val id: Long? = null,
    val undoExpired: Boolean = false
)

/** Zapis do dań i dziennika — wołany WYŁĄCZNIE z [KitchenToolExecutor.confirm] (potwierdzenie z UI albo, później, głosowe). */
interface DishWriter {
    suspend fun savedMeal(draft: KitchenDraft): SavedMealInfo? = null
    suspend fun mealPresent(logId: Long): Boolean = true

    suspend fun logReviewedMeal(
        draft: KitchenDraft, mealType: MealType, eatenGrams: Double?, expectedProducts: Map<Long, ProductData>
    ): WriteOutcome = logMeal(draft.name.ifBlank { "Posiłek" }, draft.ingredients, draft.cookedWeightG,
        draft.portions, mealType, eatenGrams, expectedProducts)

    /** [steps] = kroki szkicu (np. po „Dodaj do szkicu” z propozycji przepisu); danie z krokami to to samo danie, tylko z przepisem. */
    suspend fun saveDish(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, steps: List<String> = emptyList()): WriteOutcome
    suspend fun logMeal(
        name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, mealType: MealType, eatenGrams: Double?,
        expectedProducts: Map<Long, ProductData>
    ): WriteOutcome

    /** Usuwa wpis dziennika dodany przez [logMeal] (cofnięcie ostatniego zapisu). */
    suspend fun undoMeal(logId: Long): WriteOutcome
}

data class DaySums(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val fiberG: Int, val meals: Int, val mealsWithIncompleteMicro: Int, val unconfirmedMeals: Int = 0, val fiberIncomplete: Boolean = false)

interface DiaryReader {
    suspend fun today(): DaySums
}

// ---------- wyniki ----------

/** Co czeka na potwierdzenie użytkownika. [fingerprint] = stan szkicu w chwili prośby (zmiana szkicu unieważnia prośbę). */
sealed class PendingAction {
    abstract val description: String
    abstract val fingerprint: Int

    data class SaveDish(val name: String, override val description: String, override val fingerprint: Int) : PendingAction()
    data class SaveMeal(
        val mealType: MealType, val eatenGrams: Double?, override val description: String, override val fingerprint: Int,
        val expectedProducts: Map<Long, ProductData> = emptyMap()
    ) : PendingAction()
}

/** Wynik narzędzia. [message] jest tekstem WYGENEROWANYM PRZEZ KOD (po polsku) — to on pokazuje użytkownikowi, co się stało. */
sealed class ToolResult {
    abstract val message: String

    data class Ok(
        override val message: String, val draftChanged: Boolean = false, val origin: AddOrigin? = null,
        /** Alternatywy z „X lub Y” (inne produkty z bazy), do zamiany jednym stuknięciem; [alternativeFor] = id produktu dodanego jako pierwszy. */
        val alternatives: List<ProductData> = emptyList(), val alternativeFor: Long? = null
    ) : ToolResult()
    data class Found(override val message: String, val product: ProductData) : ToolResult()
    /** Kilka podobnych produktów — asystent ma ZAPYTAĆ, który. Nic nie zostało dodane. */
    data class Ambiguous(override val message: String, val candidates: List<ProductData>) : ToolResult()
    /** Brak lokalnie, w internecie jest kilka kandydatów (DO POTWIERDZENIA) — użytkownik wybiera. Nic nie zostało dodane ani zapisane. */
    data class AmbiguousOnline(override val message: String, val candidates: List<ProductData>, val attribution: String) : ToolResult()
    /** Brak w bazie; podpowiedź: skan kodu albo etykieta. Niczego nie zgadujemy. */
    data class UnknownProduct(override val message: String, val name: String, val addedAsUnknown: Boolean, val checked: List<String> = emptyList()) : ToolResult()
    /** Wynik wyszukiwania pokazywany DETERMINISTYCZNIE przez UI (lista z marką, nazwą, kcal/100 g, źródłem i przyciskiem „Dodaj”), nie przez model. [brand] != null = lista produktów marki. */
    data class SearchResults(override val message: String, val query: String, val brand: String?, val items: List<SearchItem>) : ToolResult()
    /** Podano samą markę bez produktu — pytamy o nazwę produktu tej marki (zamiast szukać marki jako składnika). [suggestions] z bazy PL. */
    data class NeedProductName(override val message: String, val brand: String, val quantity: Quantity, val suggestions: List<String>) : ToolResult()
    data class Excluded(override val message: String, val exclusion: FoodExclusion) : ToolResult()
    /** Brak wagi sztuki przy produkcie — asystent pyta o nią raz; po odpowiedzi użytkownika zapisuje ją przy produkcie. */
    data class NeedPieceWeight(override val message: String, val product: ProductData) : ToolResult()
    /** Składnik rozpoznany (albo nieznany), ale wypowiedź nie miała ilości: jest w szkicu jako „brak ilości” (0 g), a UI pokazuje kartę z polem na gramy/sztuki. [lineIndex] od 1. */
    data class NeedAmount(override val message: String, val lineIndex: Int, val name: String, val product: ProductData?) : ToolResult()
    data class Rejected(override val message: String) : ToolResult()
    data class Simulated(override val message: String, val simulation: Simulation, val applied: Boolean) : ToolResult()
    data class DaySumsResult(override val message: String, val sums: DaySums) : ToolResult()
    data class NeedsConfirmation(override val message: String, val pending: PendingAction) : ToolResult()
    data class Committed(override val message: String, val id: Long?) : ToolResult()
}

/**
 * Wykonanie narzędzi — osobny interfejs, z którego korzysta czat tekstowy, a w V2-4 także silnik głosowy z natywnym wywoływaniem narzędzi.
 * [execute] NIGDY nie zapisuje dania ani posiłku (zapis zwraca prośbę o potwierdzenie); jedyną drogą zapisu jest [confirm]
 * (przycisk w UI albo potwierdzenie głosowe tą samą ścieżką).
 */
interface KitchenToolExecutor {
    /** Zakres pojedynczej operacji. Tryb lokalny dotyczy także zmian ilości, zamian i wyszukiwania. */
    suspend fun execute(call: ToolCall, localOnly: Boolean = false): ToolResult
    fun pending(): PendingAction?
    suspend fun confirm(pending: PendingAction): ToolResult
    fun cancelPending()

    /** Ostatni zapisany posiłek (do „Cofnij ostatni zapis”); [SavedMealState.matchesDraft] = szkic od zapisu się nie zmienił. */
    suspend fun savedMealState(): SavedMealState?

    /** Cofa ostatni zapis posiłku: usuwa dopiero co dodany wpis z dziennika (tylko wpis dodany przez Kuchnię Live). */
    suspend fun undoLastMeal(): ToolResult

    /** Nowy, pusty szkic (zapis w dzienniku i zapisane dania zostają). */
    suspend fun newDraft(): ToolResult

    /** Stan kolejki „do uzupełnienia” (pominięte pozycje, opcje wyboru) — po stronie kodu; null = wykonawca bez kolejki. */
    fun queueState(): PendingState? = null

    /** Wczytuje opcje kolejki zapisane ze szkicem (po restarcie); wołane przed odczytem kolejki. */
    suspend fun hydrateQueue() {}
}

data class SavedMealInfo(
    val mealType: MealType, val logId: Long?, val fingerprint: Int,
    /** Odwołanie do wpisu nie przyznaje prawa cofnięcia. */
    val entryId: Long? = logId, val changedInDiary: Boolean = false
)
data class SavedMealState(val info: SavedMealInfo, val matchesDraft: Boolean)
