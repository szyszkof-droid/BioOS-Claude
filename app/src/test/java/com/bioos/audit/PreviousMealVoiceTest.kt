package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.RoomDishStore
import com.bioos.data.kitchen.*
import com.bioos.data.products.*
import com.bioos.domain.dishes.*
import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class PreviousMealVoiceTest {
    private lateinit var db: BioDatabase
    private val dao get() = db.bioDao()
    private val now = System.currentTimeMillis()
    private val yesterday = DayKeys.plusDays(DayKeys.of(now), -1)
    private val catalog by lazy { RoomProductStore(dao) }
    private val repo by lazy { KitchenRepository(RoomKitchenStore(dao)) }
    private var calls = 0
    private var excluded = emptyList<FoodExclusion>()
    private val brain by lazy {
        KitchenWiring.create(KitchenLlm { _, _ -> calls++; error("AI") }, repo, catalog,
            ProductRepository(catalog, OffSource { calls++; error("sieć") }),
            DishService(RoomDishStore(db), catalog), dao, { excluded })
    }
    private lateinit var example: NutritionLogEntity
    private lateinit var refs: List<IngredientRef>

    @Before fun init() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        suspend fun ref(name: String, grams: Double) = IngredientRef(catalog.insert(ProductData(
            name = name, nutrients = Nutrients100(120.0, 4.0, 2.0, 10.0), pieceWeightG = grams,
            source = ProductSource.OWN, confirmed = true), now), name, grams)
        refs = listOf(ref("Banan", 118.0), ref("Masło 82%", 10.0), ref("Chleb", 35.0))
        val row = NutritionLogEntity(dayKey = yesterday, timestampMs = now - 86400000,
            mealType = MealType.BREAKFAST.id, mealDescription = "Śniadanie", calories = 196,
            proteinG = 7, fatG = 3, carbsG = 16, ingredientsJson = IngredientsJson.encode(refs))
        example = row.copy(id = dao.insertNutritionLog(row))
    }
    @After fun close() { db.close(); assertEquals(0, calls) }

    @Test fun yesterdayPreviewWorksWithAndWithoutAssistantAndDoesNotSave() = runBlocking {
        for (voice in listOf(false, true)) {
            val chat = repo.newConversation()
            val phrase = "Wczorajsze śniadanie bez masła i z połową banana"
            if (voice) brain.dictate(chat, phrase) else brain.send(chat, phrase)
            assertEquals(listOf(refs.first().copy(grams = 59.0), refs.last()), repo.draft(chat).ingredients)
            assertEquals(listOf(example), dao.getNutritionForDay(yesterday))
            assertTrue(dao.getNutritionForDay(DayKeys.of(now)).isEmpty())
        }
    }

    @Test fun alternateMealAndFractionKeepOrdering() = runBlocking {
        dao.insertNutritionLog(example.copy(id = 0, mealType = MealType.DINNER.id))
        val chat = repo.newConversation()
        brain.dictate(chat, "Powtórz kolację z wczoraj bez banana i z ćwiartką chleba")
        assertEquals(listOf(refs[1], refs[2].copy(grams = 8.75)), repo.draft(chat).ingredients)
    }

    @Test fun staleOrIncompleteReferencesDoNotBecomeItems() = runBlocking {
        for (text in listOf("Wczorajsze śniadanie bez buraka", "Wczorajszy obiad", "Wczorajsze śniadanie podwójnie",
            "Wczorajsze śniadanie bez masła i z połową masła", "Wczorajsze śniadanie bez chleba, bez masła i bez banana")) {
            val chat = repo.newConversation()
            brain.dictate(chat, text)
            assertEquals(text, KitchenDraft(), repo.draft(chat))
        }
        dao.insertNutritionLog(example.copy(id = 0))
        val chat = repo.newConversation()
        brain.dictate(chat, "Wczorajsze śniadanie")
        assertEquals(KitchenDraft(), repo.draft(chat))
    }

    @Test fun previousMealNeverOverwritesAnExistingDraft() = runBlocking {
        val chat = repo.newConversation()
        val draft = KitchenDraft("Mój obiad", listOf(refs.last()))
        repo.saveDraft(chat, draft)
        brain.dictate(chat, "Powtórz śniadanie z wczoraj")
        assertEquals(draft, repo.draft(chat))
    }

    private suspend fun draftFor(lines: List<IngredientRef> = refs): Long {
        val chat = repo.newConversation()
        repo.saveDraft(chat, KitchenDraft("Miska", lines))
        return chat
    }

    @Test fun earlierNamedQuantityChangesOnlyItsRow() = runBlocking {
        for (text in listOf("Nie 35 g chleba, tylko 31", "Nie 35 tylko 31 gramów chleba",
            "Nie trzydzieści pięć, lecz trzydzieści jeden gramów chleba")) {
            for (voice in listOf(false, true)) {
                val chat = draftFor()
                if (voice) brain.dictate(chat, text) else brain.send(chat, text)
                assertEquals(text, refs.take(2) + refs.last().copy(grams = 31.0), repo.draft(chat).ingredients)
            }
        }
    }

    @Test fun correctingNonFinalItemInSecondUnit() = runBlocking {
        val chat = draftFor()
        brain.dictate(chat, "Nie 118 g banana tylko 0,095 kg")
        assertEquals(listOf(refs.first().copy(grams = 95.0)) + refs.drop(1), repo.draft(chat).ingredients)
    }

    @Test fun oldQuantityIsAConditionForAnEdit() = runBlocking {
        for (text in listOf("nie 38 g chleba tylko 60", "nie 35 tylko 30", "nie 35 g chleba tylko 42 ml",
            "nie 35 g chleba tylko 0", "nie 35 g chleba tylko 40 g masła", "nie 35 tylko 60 g marchewki")) {
            val chat = draftFor()
            brain.dictate(chat, text)
            assertEquals(text, refs, repo.draft(chat).ingredients)
        }
        val chat = draftFor(refs + refs.last())
        brain.dictate(chat, "nie 35 g chleba tylko 40")
        assertEquals(refs + refs.last(), repo.draft(chat).ingredients)
    }

    @Test fun missingHistoryAndNegatedCommandsNeverBecomeFood() = runBlocking {
        for (text in listOf("nie usuwaj chleba ze szkicu", "nie skreślaj banana", "nie zmieniaj ilości chleba",
            "ostatni wpis i nie zapisuj jeszcze śniadania", "cofnij ostatni wpis i nie zapisuj kolacji",
            "wróć do poprzedniej wagi banana", "przywróć poprzednią ilość chleba")) {
            val chat = draftFor()
            val out = brain.dictate(chat, text)
            assertEquals(text, refs, repo.draft(chat).ingredients)
            assertTrue(text, out.assistantText.isNotBlank())
            if (text.startsWith("wróć") || text.startsWith("przywróć")) assertTrue(text, "historii" in out.assistantText)
        }
    }

    @Test fun protectionClauseIsNotPartOfReplacementName() {
        val edit = SpeechEdits.parse("Zamień ryż na makaron, ale nie usuwaj cebuli") as SpeechEdit.Replace
        assertEquals("makaron", edit.replacement)
        assertEquals("ryż", edit.target)
        assertEquals(SpeechEdit.Remove("szpinak"), SpeechEdits.parse("Usuń szpinak z tej listy"))
        assertEquals(SpeechEdit.Remove("sos z listy składników i jogurt"),
            SpeechEdits.parse("Usuń sos z listy składników i jogurt"))
    }

    @Test fun contradictoryProtectionDoesNotApplySwap() = runBlocking {
        val chat = draftFor()
        brain.dictate(chat, "zamień chleb na banana ale nie usuwaj chleba")
        assertEquals(refs, repo.draft(chat).ingredients)
    }

    @Test fun exclusionsAreCheckedBeforeCopy() = runBlocking {
        excluded = listOf(FoodExclusion("produkt", "banan"))
        val chat = repo.newConversation()
        brain.dictate(chat, "Wczorajsze śniadanie")
        assertEquals(KitchenDraft(), repo.draft(chat))
    }
}
