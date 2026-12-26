package com.bioos.data.products

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.nutrition.ProductLogTitle
import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.*
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.nutrition.LogMetaEdit
import com.bioos.domain.products.*
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class JournalSafetyRoomTest {
    private val now = 1800000000000L
    private val meal = MealType.LUNCH
    private val milk = ProductData(name = "Mleko bez laktozy", barcode = "2011000000011",
        nutrients = Nutrients100(50.0, 3.0, 2.0, 5.0), source = ProductSource.OWN, densityGPerMl = 1.03)
    private val bar = milk.copy(name = "Baton owsiany", barcode = "2011000000035", pieceWeightG = 30.0,
        nutrients = Nutrients100(400.0, 10.0, 8.0, 72.0))
    private val powder = milk.copy(name = "Napój", barcode = "2011000000028", portionBased = true,
        portionLabel = "saszetka", pieceWeightG = 12.0, nutrients = Nutrients100(40.0, 0.0, 0.0, 10.0))

    private inner class Fixture(val db: BioDatabase) {
        val store = RoomProductStore(db.bioDao())
        val logs = RoomDishStore(db)
        val service = DishService(logs, store) { now }
        val scan = ScannerLogger(service) { null }
        val editor = LogEditService(logs, service)
        suspend fun addCard(p: ProductData) = checkNotNull(store.get(store.insert(p, now)))
        suspend fun save(p: ProductData, amount: String): Long {
            val form = DiaryForm(p, amount, meal)
            val decision = ScannerDiary.decide(form) as DiaryDecision.Ready
            return (scan.add(p, decision, meal) as ScanLogResult.Added).logId
        }
    }

    private fun room(test: suspend Fixture.() -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try { Fixture(db).test() } finally { db.close() }
    }

    private fun NutritionLogEntity.values() = listOf(calories, proteinG, fatG, carbsG)

    private fun cycle(card: ProductData, raw: String, grams: Double, initial: List<Int>,
                      newGrams: Double, after: List<Int>) = runBlocking {
        val file = "journal-test-" + UUID.randomUUID() + ".db"
        fun open() = Room.databaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java, file).build()
        val db = open()
        val saved = try {
            with(Fixture(db)) {
                val product = addCard(card)
                val form = DiaryForm(product, raw, meal)
                val amount = ScannerDiary.previewGrams(form)!!
                assertEquals(grams, amount, 0.001)
                val preview = checkNotNull(service.previewProduct(product.id, amount)).macros
                assertEquals(initial, listOf(preview.kcal, preview.proteinG, preview.fatG, preview.carbsG)
                    .map { Math.round(it).toInt() })
                val row = checkNotNull(logs.getLog(save(product, raw)))
                assertEquals(initial, row.values())
                assertEquals(grams, IngredientsJson.decode(row.ingredientsJson)!!.single().grams, 0.001)
                row
            }
        } finally { db.close() }
        val reopened = open()
        val edited = try {
            with(Fixture(reopened)) {
                assertEquals(saved, logs.getLog(saved.id))
                assertFalse(scan.undo(saved.id))
                val refs = editor.load(saved.id)!!.map { it.ref.copy(grams = newGrams) }
                val pre = editor.preview(saved.id, refs) as LogEditPreview.Ok
                assertEquals(after, listOf(pre.kcal, pre.proteinG, pre.fatG, pre.carbsG))
                val result = editor.saveEdit(saved.id, refs, null, now, expectedPreview = pre) as LogEditResult.Ok
                assertEquals(after, result.entry.values())
                assertFalse(scan.undo(saved.id))
                result.entry
            }
        } finally { reopened.close() }
        val again = open()
        try {
            val row = checkNotNull(again.bioDao().getNutritionLog(saved.id))
            assertEquals(edited, row)
            assertEquals(newGrams, IngredientsJson.decode(row.ingredientsJson)!!.single().grams, 0.001)
        } finally { again.close() }
    }

    @Test fun volumeReopensAsGrams() = cycle(milk, "200 ml", 206.0, listOf(103,6,4,10), 160.0, listOf(80,5,3,8))
    @Test fun twoPiecesReopenAsGrams() = cycle(bar, "2 szt.", 60.0, listOf(240,6,5,43), 75.0, listOf(300,8,6,54))
    @Test fun gramsReopenWithoutLoss() = cycle(bar, "100 g", 100.0, listOf(400,10,8,72), 50.0, listOf(200,5,4,36))

    @Test fun scannerCannotUndoGroupChangeOrTimestampChange() = room {
        val p = addCard(milk)
        for (meta in listOf(LogMetaEdit(MealType.SNACK.name, 0), LogMetaEdit(MealType.LUNCH.name, 1))) {
            val id = save(p, "200 g")
            val pre = editor.preview(id, null) as LogEditPreview.Ok
            val change = editor.saveEdit(id, null, meta, now, expectedPreview = pre) as LogEditResult.Ok
            assertFalse(scan.undo(id))
            assertEquals(change.entry, logs.getLog(id))
        }
    }

    @Test fun scannerUndoOnlyDeletesItsUnchangedEntryOnce() = room {
        val p = addCard(milk)
        val one = save(p, "150 g")
        val two = save(p, "150 g")
        val before = logs.getLog(two)
        assertTrue(scan.undo(one))
        assertFalse(scan.undo(one))
        assertNull(logs.getLog(one))
        assertEquals(before, logs.getLog(two))
    }

    @Test fun variantBarcodeAndBrandChangesInvalidatePreviewIndependently() = room {
        val p = addCard(milk)
        val id = save(p, "200 g")
        val old = logs.getLog(id)
        val refs = editor.load(id)!!.map { it.ref.copy(grams = 160.0) }
        val pre = editor.preview(id, refs) as LogEditPreview.Ok
        for (card in listOf(p.copy(name = "Inny wariant"), p.copy(barcode = "5901234123457"), p.copy(brand = "Nowa"))) {
            store.update(card, now)
            assertTrue(editor.saveEdit(id, refs, null, now, expectedPreview = pre) is LogEditResult.Rejected)
            assertEquals(old, logs.getLog(id))
        }
    }

    @Test fun concurrentEditWithSameCaloriesCannotOverwriteNewMetadata() = room {
        val id = save(addCard(milk), "200 g")
        val refs = editor.load(id)!!.map { it.ref.copy(grams = 160.0) }
        val pre = editor.preview(id, refs) as LogEditPreview.Ok
        val changed = logs.getLog(id)!!.copy(timestampMs = now - 60_000)
        logs.updateLog(changed)
        assertTrue(editor.saveEdit(id, refs, null, now, expectedPreview = pre) is LogEditResult.Rejected)
        assertEquals(changed, logs.getLog(id))
    }

    @Test fun transientPieceConflictRejectsPiecesButAcceptsExplicitGrams() = room {
        val stored = addCard(bar.copy(pieceWeightG = 60.0))
        val transient = stored.copy(id = 0, source = ProductSource.OFF, confirmed = false, pieceWeightG = 30.0)
        val scanner = ScannerLogger(service, { stored }) { null }
        suspend fun log(text: String) = scanner.add(transient,
            ScannerDiary.decide(DiaryForm(transient, text, meal)) as DiaryDecision.Ready, meal)
        assertTrue(log("2 sztuki") is ScanLogResult.Rejected)
        assertNull(logs.getLog(1))
        val id = (log("60 g") as ScanLogResult.Added).logId
        assertEquals(listOf(240,6,5,43), logs.getLog(id)!!.values())
        assertEquals(stored, store.get(stored.id))
    }

    @Test fun precisionSurvivesPortionConversionAndUndo() = room {
        val p = addCard(powder)
        val decision = ScannerDiary.decide(DiaryForm(p, "1,5 g", meal, false)) as DiaryDecision.Ready
        val r = scan.add(p, decision, meal) as ScanLogResult.Added
        assertTrue(r.description.contains("0,125 ×"))
        assertEquals(5, r.kcal)
        assertEquals(r.description, logs.getLog(r.logId)!!.mealDescription)
        assertTrue(scan.undo(r.logId))
    }

    @Test fun unknownPhotoMatchCannotReinterpretLostPortionCount() = room {
        val sachet = addCard(powder)
        val product = addCard(bar)
        val resolver = MultiProductPhotoService(SharedResolver { phrase ->
            if (phrase == sachet.name) SharedResolution.Sure(sachet) else SharedResolution.Unknown
        })
        val row = resolver.resolveDetectedItems(listOf(DetectedPhotoItem(sachet.name))).single().copy(gramsText = "3")
        val unresolved = resolver.rematchItem(row, "xyzabc")
        val picked = resolver.selectCandidate(unresolved, product)
        assertTrue(picked.gramsText.isBlank())
        assertFalse(picked.isReadyToAdd)
    }

    @Test fun editedVoiceSummaryFollowsEveryChangeIncludingReplacementAtEqualWeight() = room {
        val a = addCard(milk)
        val c = addCard(bar)
        val first = IngredientRef(a.id, a.name, 206.0)
        val second = IngredientRef(c.id, c.name, 30.0)
        val id = save(a, "206 g")
        val initial = checkNotNull(logs.getLog(id)).copy(
            mealDescription = "Drugie śniadanie (Mleko bez laktozy 206 g, Baton owsiany 30 g)",
            ingredientsJson = IngredientsJson.encode(listOf(first, second))
        )
        logs.updateLog(initial)
        val changed = editor.changeGrams(id, 1, 45.5) as LogEditResult.Ok
        assertEquals("Drugie śniadanie (Mleko bez laktozy 206 g, Baton owsiany 45.5 g)", changed.entry.mealDescription)
        val swapped = editor.save(id, listOf(first.copy(grams = 45.5), second.copy(grams = 206.0))) as LogEditResult.Ok
        assertEquals("Drugie śniadanie (Mleko bez laktozy 45.5 g, Baton owsiany 206 g)", swapped.entry.mealDescription)
        assertEquals(swapped.entry, logs.getLog(id))
    }

    @Test fun onlyExactGeneratedSummariesAreRebuilt() {
        val oat = IngredientRef(91L, "Płatki (bio), suche", 85.0)
        val updated = listOf(oat.copy(name = "Płatki gryczane", productId = 92L))
        val log = NutritionLogEntity(dayKey = "2030-01-17", timestampMs = now,
            mealDescription = "Płatki (bio), suche 85 g", calories = 260, proteinG = 12, fatG = 5, carbsG = 43,
            estimateSource = EstimateSource.DATABASE, ingredientsJson = IngredientsJson.encode(listOf(oat)))
        assertEquals("Płatki gryczane 85 g", ProductLogTitle.current(log, updated))
        for (custom in listOf("Porcja (85 g)", "Mój przepis 85 g", "Miska (Płatki (bio), suche 90 g)")) {
            assertEquals(custom, ProductLogTitle.current(log.copy(mealDescription = custom), updated))
        }
        assertEquals(log.mealDescription, ProductLogTitle.current(log.copy(estimateSource = "USER"), updated))
    }
}
