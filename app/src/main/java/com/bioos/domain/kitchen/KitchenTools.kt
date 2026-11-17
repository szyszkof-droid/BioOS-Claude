package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.Simulation
import com.bioos.domain.products.ProductData

// ---------- porty (implementacje: Room w data/kitchen, atrapy w testach) ----------

/** Produkty użytkownika. Tylko odczyt oraz zapis wagi sztuki — nic więcej model nie zmienia w bazie produktów. */
interface ProductCatalog {
    suspend fun all(): List<ProductData>
    suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData>
}

/** Szkic dania bieżącej rozmowy. */
interface DraftStore {
    suspend fun load(): KitchenDraft
    suspend fun save(draft: KitchenDraft)
}

data class WriteOutcome(val ok: Boolean, val message: String, val id: Long? = null)

/** Zapis do dań i dziennika — wołany WYŁĄCZNIE z [KitchenToolExecutor.confirm] (potwierdzenie z UI albo, później, głosowe). */
interface DishWriter {
    suspend fun saveDish(name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?): WriteOutcome
    suspend fun logMeal(
        name: String, ingredients: List<IngredientRef>, cookedWeightG: Double?, portions: Int?, mealType: MealType, eatenGrams: Double?
    ): WriteOutcome

    /** Usuwa wpis dziennika dodany przez [logMeal] (cofnięcie ostatniego zapisu). */
    suspend fun undoMeal(logId: Long): WriteOutcome
}

data class DaySums(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val fiberG: Int, val meals: Int, val mealsWithIncompleteMicro: Int)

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
        val mealType: MealType, val eatenGrams: Double?, override val description: String, override val fingerprint: Int
    ) : PendingAction()
}

/** Wynik narzędzia. [message] jest tekstem WYGENEROWANYM PRZEZ KOD (po polsku) — to on pokazuje użytkownikowi, co się stało. */
sealed class ToolResult {
    abstract val message: String

    data class Ok(override val message: String, val draftChanged: Boolean = false) : ToolResult()
    data class Found(override val message: String, val product: ProductData) : ToolResult()
    /** Kilka podobnych produktów — asystent ma ZAPYTAĆ, który. Nic nie zostało dodane. */
    data class Ambiguous(override val message: String, val candidates: List<ProductData>) : ToolResult()
    /** Brak w bazie; podpowiedź: skan kodu albo etykieta. Niczego nie zgadujemy. */
    data class UnknownProduct(override val message: String, val name: String, val addedAsUnknown: Boolean) : ToolResult()
    data class Excluded(override val message: String, val exclusion: FoodExclusion) : ToolResult()
    /** Brak wagi sztuki przy produkcie — asystent pyta o nią raz; po odpowiedzi użytkownika zapisuje ją przy produkcie. */
    data class NeedPieceWeight(override val message: String, val product: ProductData) : ToolResult()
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
    suspend fun execute(call: ToolCall): ToolResult
    fun pending(): PendingAction?
    suspend fun confirm(pending: PendingAction): ToolResult
    fun cancelPending()

    /** Ostatni zapisany posiłek (do „Cofnij ostatni zapis”); [SavedMealState.matchesDraft] = szkic od zapisu się nie zmienił. */
    suspend fun savedMealState(): SavedMealState?

    /** Cofa ostatni zapis posiłku: usuwa dopiero co dodany wpis z dziennika (tylko wpis dodany przez Kuchnię Live). */
    suspend fun undoLastMeal(): ToolResult

    /** Nowy, pusty szkic (zapis w dzienniku i zapisane dania zostają). */
    suspend fun newDraft(): ToolResult
}

data class SavedMealInfo(val mealType: MealType, val logId: Long?, val fingerprint: Int)
data class SavedMealState(val info: SavedMealInfo, val matchesDraft: Boolean)
