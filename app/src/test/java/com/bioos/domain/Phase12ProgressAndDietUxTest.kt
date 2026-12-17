package com.bioos.domain

import com.bioos.core.ai.AiParsers
import com.bioos.core.ai.CoachHistoryCodec
import com.bioos.core.ai.CoachHistoryEntry
import com.bioos.core.ai.CoachReplyGuard
import com.bioos.core.ai.CoachTextBlock
import com.bioos.core.ai.GeneratedDayMeal
import com.bioos.core.ai.GeneratedFullDayMenu
import com.bioos.data.goals.LiftGoal
import com.bioos.data.micro.LogMicroMapper
import com.bioos.ui.nutrition.suggestionDescription
import com.bioos.ui.nutrition.suggestionLogEntry
import com.bioos.data.goals.Macrocycle
import com.bioos.domain.dishes.MealType
import com.bioos.domain.micro.Micro
import com.bioos.domain.nutrition.AiMenuCacheCodec
import com.bioos.domain.nutrition.AiMenuDaySnapshot
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.EditableMenuIngredient
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.profile.Goal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase12ProgressAndDietUxTest {

    // --- 1. Trener AI: historia konsultacji ---

    @Test
    fun coachHistoryCodec_roundTripsAndCapsAt20Entries() {
        var list = emptyList<CoachHistoryEntry>()
        for (i in 1..25) {
            list = CoachHistoryCodec.append(
                list,
                CoachHistoryEntry(
                    id = "id_$i",
                    timestampMs = i * 1000L,
                    question = "Pytanie $i",
                    reply = "Odpowiedź $i",
                    recipient = "gemini"
                )
            )
        }
        assertEquals(CoachHistoryCodec.DEFAULT_MAX_ENTRIES, list.size)
        assertEquals("id_25", list.first().id)

        val encoded = CoachHistoryCodec.encode(list)
        val decoded = CoachHistoryCodec.decode(encoded)
        assertEquals(list, decoded)

        val afterRemove = CoachHistoryCodec.remove(decoded, "id_25")
        assertEquals(19, afterRemove.size)
        assertEquals("id_24", afterRemove.first().id)
    }

    @Test
    fun coachHistoryCodec_handlesCorruptOrBlankJsonGracefully() {
        assertTrue(CoachHistoryCodec.decode(null).isEmpty())
        assertTrue(CoachHistoryCodec.decode("").isEmpty())
        assertTrue(CoachHistoryCodec.decode("{broken json").isEmpty())
    }

    // --- 2. Trener AI: parser Markdown i strażnik kcal/diagnoz ---

    @Test
    fun coachReplyGuard_parsesMarkdownBlocksWithoutRawHashesOrStars() {
        val raw = """
            ### Ocena tygodnia
            Regularność wygląda **bardzo dobrze**.
            - Utrzymaj 3 sesje siłowe w tygodniu.
            - Zadbaj o *sen* i nawodnienie.
            1. Rozgrzewka 10 minut.
            2. Główna seria bez pośpiechu.
        """.trimIndent()

        val result = CoachReplyGuard.analyze(raw)
        assertTrue("Brak surowych znaczników ###", "###" !in result.plainText)
        assertTrue("Brak surowych gwiazdek **", "**" !in result.plainText)
        assertTrue("Czysta odpowiedź bez ostrzeżeń", result.warnings.isEmpty())
        assertTrue(result.blocks.any { it is CoachTextBlock.Heading && it.text == "Ocena tygodnia" })
        assertEquals(2, result.blocks.count { it is CoachTextBlock.Bullet })
        assertEquals(2, result.blocks.count { it is CoachTextBlock.Numbered })
    }

    @Test
    fun coachReplyGuard_flagsUnsolicitedKcalDeltasAndMedicalClaims() {
        val kcalReply = "Proponuję zwiększyć podaż o +150–200 kcal w dni treningowe oraz dodaj 30g białka."
        val kcalGuard = CoachReplyGuard.analyze(kcalReply)
        assertTrue(CoachReplyGuard.KCAL_PRESCRIPTION_WARNING in kcalGuard.warnings)
        assertFalse(CoachReplyGuard.MEDICAL_CLAIM_WARNING in kcalGuard.warnings)

        val medReply = "Wysokie tętno może oznaczać insulinooporność lub stan zapalny organizmu."
        val medGuard = CoachReplyGuard.analyze(medReply)
        assertTrue(CoachReplyGuard.MEDICAL_CLAIM_WARNING in medGuard.warnings)
    }

    // --- 3. Cele / Makrocykl: bezpieczne tempo i limit ciężaru 500 kg ---

    @Test
    fun macrocycle_paceWarningFlagsAggressiveBulkAndCut() {
        val fastBulk = Macrocycle(kind = Goal.MASS, start = "80", target = "95", weeks = 12) // +1.25 kg/tydz.
        assertNotNull(fastBulk.paceWarning)
        assertTrue(fastBulk.paceWarning!!.contains("Bardzo szybkie tempo przyrostu"))

        val safeBulk = Macrocycle(kind = Goal.MASS, start = "80", target = "83.6", weeks = 12) // +0.3 kg/tydz.
        assertNull(safeBulk.paceWarning)

        val fastCut = Macrocycle(kind = Goal.CUT, start = "90", target = "78", weeks = 12) // -1.0 kg/tydz.
        assertNotNull(fastCut.paceWarning)
        assertTrue(fastCut.paceWarning!!.contains("Bardzo szybkie tempo redukcji"))

        val safeCut = Macrocycle(kind = Goal.CUT, start = "90", target = "84", weeks = 12) // -0.5 kg/tydz.
        assertNull(safeCut.paceWarning)
    }

    @Test
    fun liftGoal_rejectsUnrealisticWeightAbove500Kg() {
        assertFalse(LiftGoal("squat", "Przysiad", kg = "1200", reps = "5").valid)
        assertFalse(LiftGoal("squat", "Przysiad", kg = "500.5", reps = "1", max = true).valid)
        assertTrue(LiftGoal("squat", "Przysiad", kg = "500", reps = "1", max = true).valid)
        assertTrue(LiftGoal("bench", "Wyciskanie", kg = "120", reps = "5", max = false).valid)
    }

    // --- 4. Jadłospis AI i propozycja 1 posiłku: trwałość na cały dzień ---

    @Test
    fun aiMenuCacheCodec_persistsFullDayMenuAndSingleMealForSameDayOnly() {
        val menu = GeneratedFullDayMenu(
            isVegetarian = false,
            meals = listOf(
                GeneratedDayMeal(
                    slot = "Śniadanie",
                    title = "Jajecznica z twarogiem",
                    ingredients = "3 jajka, 2 kromki chleba żytniego, 10g masła, 100g twarogu",
                    calories = 580,
                    proteinG = 42,
                    fatG = 28,
                    carbsG = 38,
                    potassiumMg = 450,
                    magnesiumMg = 60,
                    zincMg = 3.2f,
                    seleniumMcg = 45,
                    missingMicro = setOf(Micro.VITAMIN_D, Micro.OMEGA3)
                )
            ),
            shoppingList = "Jajka, chleb żytni, masło, twaróg",
            estimateSource = EstimateSource.AI
        )
        val snap = AiMenuDaySnapshot(
            dayKey = "2026-12-15",
            menu = menu,
            mealSuggestion = "Opcja 1: Skyr z borówkami\n- 200g skyru\n- 100g borówek"
        )
        val json = AiMenuCacheCodec.encode(snap)

        val sameDay = AiMenuCacheCodec.decode(json, expectedDayKey = "2026-12-15")
        assertEquals(snap, sameDay)

        val nextDay = AiMenuCacheCodec.decode(json, expectedDayKey = "2026-12-16")
        assertNull(nextDay.menu)
        assertEquals("", nextDay.mealSuggestion)
    }

    // --- 5. Rozbijanie składników z menu AI i dokładna podmiana na bazę produktów ---

    @Test
    fun aiMenuIngredients_splitsUserExampleAndCalculatesExactDbMacros() {
        val input = "3 jajka, 2 kromki chleba żytniego, 10g masła, 100g twarogu"
        val items = AiMenuIngredients.splitIngredients(input)
        assertEquals(4, items.size)
        assertEquals("3 jajka", items[0].rawText)
        assertEquals("180", items[0].gramsText)
        assertEquals("2 kromki chleba żytniego", items[1].rawText)
        assertEquals("70", items[1].gramsText)
        assertEquals("10g masła", items[2].rawText)
        assertEquals("10", items[2].gramsText)
        assertEquals("100g twarogu", items[3].rawText)
        assertEquals("100", items[3].gramsText)

        assertEquals("chleba żytniego", AiMenuIngredients.searchQueryFor("2 kromki chleba żytniego"))
        assertEquals("masła", AiMenuIngredients.searchQueryFor("10g masła"))
        assertEquals("twarogu", AiMenuIngredients.searchQueryFor("100g twarogu"))

        val butter = ProductData(
            id = 10L,
            name = "Masło ekstra 82%",
            nutrients = Nutrients100(kcal = 740.0, proteinG = 0.7, fatG = 82.0, carbsG = 0.7),
            source = ProductSource.OWN
        )
        val cottage = ProductData(
            id = 11L,
            name = "Twaróg półtłusty",
            nutrients = Nutrients100(kcal = 133.0, proteinG = 18.7, fatG = 4.7, carbsG = 3.7, potassiumMg = 120.0),
            source = ProductSource.OWN
        )

        val swapped = listOf(
            items[0],
            items[1],
            items[2].copy(product = butter, gramsText = "10"),
            items[3].copy(product = cottage, gramsText = "100")
        )
        val exact = AiMenuIngredients.sumExactDbItems(swapped)
        assertEquals(207, exact.kcal) // 74 + 133
        assertEquals(19, exact.proteinG) // 0.07 + 18.7
        assertEquals(13, exact.fatG) // 8.2 + 4.7
        assertEquals(4, exact.carbsG) // 0.07 + 3.7
        assertEquals(120, exact.potassiumMg)
    }

    @Test
    fun aiMenuIngredients_infersMealTypeAndParsesSuggestedMealOptions() {
        assertEquals(MealType.BREAKFAST.id, AiMenuIngredients.inferMealTypeFromSlot("Śniadanie"))
        assertEquals(MealType.SECOND_BREAKFAST.id, AiMenuIngredients.inferMealTypeFromSlot("Drugie śniadanie"))
        assertEquals(MealType.LUNCH.id, AiMenuIngredients.inferMealTypeFromSlot("Obiad"))
        assertEquals(MealType.DINNER.id, AiMenuIngredients.inferMealTypeFromSlot("Kolacja"))
        assertEquals(MealType.SNACK.id, AiMenuIngredients.inferMealTypeFromSlot("Przekąska potreningowa"))

        val aiText = """
            **Opcja 1: Owsianka białkowa**
            - 60g płatków owsianych
            - 200g skyru naturalnego
            - 100g borówek
            Ok. 430 kcal

            **Opcja 2: Omlet warzywny**
            - 3 jajka
            - 50g szpinaku
            - 10g oliwy z oliwek
            Ok. 410 kcal
        """.trimIndent()
        val options = AiMenuIngredients.parseSuggestedMeals(aiText)
        assertEquals(2, options.size)
        assertTrue(options[0].title.contains("Opcja 1"))
        assertEquals("60g płatków owsianych, 200g skyru naturalnego, 100g borówek", options[0].ingredientsText)
        assertTrue(options[1].title.contains("Opcja 2"))
        assertEquals("3 jajka, 50g szpinaku, 10g oliwy z oliwek", options[1].ingredientsText)

        assertTrue(AiMenuIngredients.parseSuggestedMeals("Brak połączenia z AI.").isEmpty())
    }

    @Test
    fun aiParsers_handlesJsonArrayIngredientsAndNormalizesPolishSlotNames() {
        val rawJson = """
            {
              "shoppingList": ["Jajka", "Masło", "Chleb pszenny"],
              "meals": [
                {
                  "slot": "Sniadanie",
                  "title": "Jajecznica",
                  "ingredients": ["4 jajka", "10g masła", "3 kromki chleba pszennego"],
                  "calories": 650,
                  "proteinG": 38,
                  "fatG": 31,
                  "carbsG": 52
                },
                {
                  "slot": "Posilek potreningowy",
                  "title": "Dorsz z makaronem",
                  "ingredients": "200g fileta z dorsza, 100g makaronu durum",
                  "calories": 540,
                  "proteinG": 48,
                  "fatG": 6,
                  "carbsG": 72
                }
              ]
            }
        """.trimIndent()

        val menu = AiParsers.parseFullDayMenu(rawJson, isVegetarian = false)
        assertNotNull(menu)
        assertEquals("Jajka, Masło, Chleb pszenny", menu!!.shoppingList)
        assertEquals("Śniadanie", menu.meals[0].slot)
        assertEquals("4 jajka, 10g masła, 3 kromki chleba pszennego", menu.meals[0].ingredients)
        assertEquals("Posiłek potreningowy", menu.meals[1].slot)
        assertEquals("200g fileta z dorsza, 100g makaronu durum", menu.meals[1].ingredients)

        // Również defensywne rozpakowanie ze starego cache / opisu
        val split = AiMenuIngredients.splitIngredients("""["4 jajka","10g masła","3 kromki chleba"]""")
        assertEquals(listOf("4 jajka", "10g masła", "3 kromki chleba"), split.map { it.rawText })
    }

    @Test
    fun aiMenuIngredients_parsesDotSeparatedOptionAndExactApproxMacros() {
        val vivoSample = """
            **Opcja 1: Ciepły obiad**
            Pierś z kurczaka: 250 g · Makaron pszenny: 150 g · Passata pomidorowa: 200 g · Oliwa z oliwek: 10 g
            Orientacyjne makro: 950 kcal, B: 68 g, W: 118 g, T: 18 g
        """.trimIndent()

        val options = AiMenuIngredients.parseSuggestedMeals(vivoSample)
        assertEquals(1, options.size)
        val opt = options[0]
        assertEquals("Opcja 1: Ciepły obiad", opt.title)
        assertEquals(
            "Pierś z kurczaka: 250 g, Makaron pszenny: 150 g, Passata pomidorowa: 200 g, Oliwa z oliwek: 10 g",
            opt.ingredientsText
        )
        assertNotNull(opt.approxMacros)
        assertEquals(950, opt.approxMacros!!.kcal)
        assertEquals(68, opt.approxMacros!!.proteinG)
        assertEquals(118, opt.approxMacros!!.carbsG)
        assertEquals(18, opt.approxMacros!!.fatG)
    }

    @Test
    fun suggestionLogEntry_marksAll15MicrosMissingStripsOptionPrefixAndSetsMealType() {
        val vivoSample = """
            **Opcja 1: Makaron z sosem pomidorowym i polędwicą z dorsza**
            Makaron pełnoziarnisty: 150 g · Polędwica z dorsza: 200 g · Passata pomidorowa: 200 g · Oliwa: 10 g
            Orientacyjne makro: 910 kcal, B: 55 g, W: 145 g, T: 16 g
        """.trimIndent()
        val opt = AiMenuIngredients.parseSuggestedMeals(vivoSample).single()
        val entry = suggestionLogEntry(
            dayKey = "2026-12-17",
            opt = opt,
            approx = opt.approxMacros!!,
            timestampMs = 1_700_000_000_000L,
            mealTypeId = MealType.LUNCH.id
        )

        assertEquals(910, entry.calories)
        assertEquals(55, entry.proteinG)
        assertEquals(16, entry.fatG)
        assertEquals(145, entry.carbsG)
        assertEquals(EstimateSource.AI, entry.estimateSource)
        assertFalse(entry.estimateConfirmed)
        assertEquals(MealType.LUNCH.id, entry.mealType)
        assertTrue(entry.microIncomplete)
        assertFalse("Opis bez prefiksu Opcja 1:", entry.mealDescription.startsWith("Opcja", ignoreCase = true))
        assertTrue(entry.mealDescription.startsWith("Makaron z sosem pomidorowym"))

        // Wszystkie 15 mikroelementów musi być oznaczone jako „brak danych”, nie jako 0
        val logged = LogMicroMapper.toLogged(entry)
        for (m in Micro.entries) {
            assertTrue("Mikro ${m.name} powinno być oznaczone jako brak danych", logged.isMissing(m))
        }

        // Prefiks usuwany niezależnie od separatora
        assertEquals("Szybka kolacja (200g skyru)", suggestionDescription("Opcja 2: Szybka kolacja", "200g skyru"))
        assertEquals("Ciepły obiad", suggestionDescription("Opcja 1 - Ciepły obiad", ""))
    }
}
