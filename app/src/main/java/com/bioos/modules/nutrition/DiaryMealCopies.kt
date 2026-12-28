package com.bioos.modules.nutrition

import android.os.SystemClock
import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.LogEditService
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.products.RoomProductStore
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import com.bioos.domain.nutrition.DayKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DiaryMealCopies(private val db: BioDatabase, private val scope: CoroutineScope,
                      private val wallTime: () -> Long = System::currentTimeMillis,
                      private val elapsed: () -> Long = SystemClock::elapsedRealtime) {
    class Batch(val day: String, val meal: MealType, val entries: List<NutritionLogEntity>, val expiresAt: Long) {
        val kcal = entries.sumOf { it.calories }
    }
    private val editor by lazy {
        val store = RoomDishStore(db)
        LogEditService(store, DishService(store, RoomProductStore(db.bioDao())))
    }

    suspend fun prepare(plan: Plan, grams: Map<Long, List<Double?>>): Plan? =
        db.withTransaction { plan.withIngredients(editor, grams) }

    private val mutex = Mutex()
    private val batches = MutableStateFlow(emptyList<Batch>())
    val pending = batches.asStateFlow()

    /** Każdy identyfikator pochodzi z widocznego zestawu. Brak zaznaczenia pomija wiersz. */
    class Plan private constructor(
        source: List<NutritionLogEntity>, selected: Set<Long>, amounts: Map<Long, Double>,
        private val replacements: Map<Long, LogEditService.CopyPreview>
    ) {
        constructor(source: List<NutritionLogEntity>, selected: Set<Long>, amounts: Map<Long, Double> = emptyMap()) :
            this(source, selected, amounts, emptyMap())

        private val expected = source.sortedBy { it.id }
        private val ids = selected.toSet()
        private val edits = amounts.toMap()

        /** Null w liście oznacza świadome pominięcie pozycji. Powtarzające się nazwy rozróżnia indeks. */
        internal suspend fun withIngredients(editor: LogEditService, grams: Map<Long, List<Double?>>): Plan? {
            if (preview() == null || !ids.containsAll(grams.keys) || edits.keys.any { it in grams }) return null
            val changes = grams.mapValues { (id, parts) ->
                val row = expected.single { it.id == id }
                val original = IngredientsJson.decode(row.ingredientsJson) ?: return null
                if (parts.size != original.size) return null
                val refs = original.mapIndexedNotNull { i, part -> parts[i]?.let { part.copy(grams = it) } }
                editor.previewCopy(row, refs) ?: return null
            }
            return Plan(expected, ids, edits, changes)
        }

        internal suspend fun stillCurrent(editor: LogEditService): Boolean = replacements.all { (id, preview) ->
            editor.previewCopy(expected.single { it.id == id }, preview.refs) == preview
        }

        fun preview(): List<NutritionLogEntity>? {
            if (ids.isEmpty() || expected.map { it.id }.toSet().size != expected.size ||
                ids.any { id -> id <= 0 || expected.none { it.id == id } } || !ids.containsAll(edits.keys)) return null
            return expected.filter { it.id in ids }.map { row ->
                replacements[row.id]?.let { return@map it.row }
                val amount = edits[row.id] ?: return@map row
                val result = com.bioos.domain.nutrition.LogEdit.rescale(row, amount)
                (result as? com.bioos.domain.nutrition.LogEdit.Result.Ok)?.log ?: return null
            }
        }

        fun resolve(current: List<NutritionLogEntity>) =
            if (current.sortedBy { it.id } == expected) preview() else null
    }

    suspend fun paste(day: String, meal: MealType, plan: Plan? = null): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            if (batches.value.any { it.day == day && it.meal == meal && elapsed() < it.expiresAt }) return@withLock false
            val copies = db.withTransaction {
                val now = wallTime()
                if (DayKeys.of(now) != day) return@withTransaction emptyList()
                val dao = db.bioDao()
                val original = dao.getNutritionForDay(DayKeys.plusDays(day, -1)).filter { it.mealType == meal.id }
                val rows = if (plan == null) original else plan.resolve(original) ?: return@withTransaction emptyList()
                if (plan != null && !plan.stillCurrent(editor)) return@withTransaction emptyList()
                rows.map { source ->
                    val copy = source.copy(id = 0, dayKey = day, timestampMs = now, needsAiSync = false)
                    copy.copy(id = dao.insertNutritionLog(copy))
                }
            }
            if (copies.isEmpty()) return@withLock false
            val batch = Batch(day, meal, copies, elapsed() + DiaryDeletions.UNDO_SECONDS * 1000L)
            batches.update { listOf(batch) + it }
            scope.launch {
                delay((batch.expiresAt - elapsed()).coerceAtLeast(0))
                batches.update { it - batch }
            }
            true
        }
    }

    suspend fun undo(batch: Batch): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            if (batch !in batches.value || elapsed() >= batch.expiresAt) return@withLock false
            val undone = db.withTransaction {
                val dao = db.bioDao()
                if (batch.entries.any { dao.getNutritionLog(it.id) != it }) return@withTransaction false
                batch.entries.forEach { dao.deleteNutritionLog(it.id) }
                true
            }
            batches.update { it - batch }
            undone
        }
    }
}
