package com.bioos.data.kitchen

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Etap 12. Orakle semantyczne tekstu otrzymanego z dyktowania, bez mikrofonu i AI. */
class LanguageEtap12Test {
    private fun parse(s: String) = DietaVoiceMatcher.parseSpeechResult(s)
    private suspend fun preview(s: String) = DietaVoiceMatcher.matchAll(parse(s), Kit.FakeCatalog())
    private fun mass(text: String, grams: Double) = runBlocking {
        val rows = preview(text)
        val info = rows.map { it.rawText to it.gramsText }.toString()
        assertEquals(info, 1, rows.size)
        assertTrue(info, rows.single().isDbMatched)
        assertEquals(info, grams, checkNotNull(rows.single().parsedGrams), 0.001)
        val kitchen = IngredientDictation.parse(text, allowBareNames = true)
        assertEquals(text, 1, kitchen.ingredients.size)
        assertEquals(text, grams, checkNotNull(kitchen.ingredients.single().quantity.grams), 0.001)
    }
    private fun blockOrResolve(text: String, grams: Double) = runBlocking {
        val rows = preview(text)
        val accepted = rows.filter { it.isDbMatched }
        val info = rows.map { it.rawText to it.gramsText }.toString()
        assertTrue(info, rows.isNotEmpty())
        if (accepted.isNotEmpty()) assertEquals(info, grams, accepted.sumOf { checkNotNull(it.parsedGrams) }, 0.001)
    }
    private fun noFood(text: String) = runBlocking {
        val rows = preview(text)
        assertFalse(rows.map {it.rawText to it.gramsText}.toString(), rows.any { it.isDbMatched })
    }
    @Test fun halfKilogram() = mass("1/2 kg ryżu",500.0)
    @Test fun halfKilogramWithSpaces() = blockOrResolve("1 / 2 kg ryżu",500.0)
    @Test fun twoMixedNumbers() = blockOrResolve("2 razy po 1 i 1/2 kg ryżu",3000.0)
    @Test fun decimalCount() = mass("1,5 razy po 100 g ryżu",150.0)
    @Test fun halfPackOfKnownSize() = blockOrResolve("pół opakowania 250 g ryżu",125.0)
    @Test fun oneAndAHalfPacks() = mass("jedna i pół paczki po 100 g ryżu",150.0)
    @Test fun spokenThreeHalves() = mass("trzy razy po półtora kilograma ryżu",4500.0)
    @Test fun lastCorrectionOnly() = mass("dwieście gramów ryżu, nie, jednak sto pięćdziesiąt",150.0)
    @Test fun doNotCountPositiveWeightAfterMinus() = noFood("− 50 g ryżu")
    @Test fun zeroFactorWithDecimal() = noFood("0,0 razy po 100 gramów ryżu")
    @Test fun negativeFactor() = noFood("2 x -50 g ryżu")
    @Test fun zeroDenominatorInProduct() = noFood("2 × 1/0 kg ryżu")
    @Test fun explicitExclusionWithAmount() = noFood("bez 100 gramów ryżu")
    @Test fun negativeRequestInFirstPerson() = noFood("nie chcę dodawać 100 g ryżu")
    @Test fun optionalIngredientMustNotBeCountedAsFood() = runBlocking {
        val rows = preview("2 jajka, bez 20 g masła")
        assertFalse(rows.toString(),rows.any{it.rawText.contains("masła") && it.isDbMatched})
    }
    @Test fun explicitNegativeSecondActionKeepsFirst() = runBlocking {
        val rows = preview("200 g ryżu, nie dodawaj 30 g masła").filter { it.isDbMatched }
        assertEquals(1,rows.size)
        assertEquals("Ryż",rows.single().product?.name)
        assertEquals(200.0,checkNotNull(rows.single().parsedGrams),0.001)
    }
    @Test fun explicitPositiveSecondActionKeepsEggs() = runBlocking {
        val rows = preview("nie dodawaj ryżu, dodaj 2 jajka").filter { it.isDbMatched }
        assertEquals(1,rows.size)
        assertEquals("Jajka",rows.single().product?.name)
    }
    @Test fun leadingProductAndTrailingGramsDoNotTurnFishIntoFood() {
        val rows = parse("pasta bez jaj i ryb 150 g, 30 g ryżu")
        assertFalse(rows.map{it.rawText}.toString(),rows.any{it.rawText.contains("ryb") && !it.rawText.contains("bez")})
        assertTrue(rows.any{it.rawText.contains("ryżu") && it.parsedGrams == 30.0})
    }
    @Test fun longExclusionList() {
        val rows = parse("200 g chleba bez mleka, jaj, soi i orzechów")
        assertEquals(rows.map{it.rawText}.toString(),1,rows.size)
        assertTrue(listOf("mleka","jaj","soi","orzechów").all{rows.single().rawText.contains(it)})
    }
    @Test fun repeatedWithoutStaysOnBread() {
        val rows = parse("80 g chleba bez mleka i bez jaj, 10 g masła")
        assertEquals(rows.map{it.rawText}.toString(),2,rows.size)
        assertTrue(rows.first().rawText.contains("jaj"))
    }
    @Test fun alternativePreservesRice() {
        val rows=parse("200 ml mleka 2 albo 3,2 procent i 50 g ryżu")
        assertEquals(2,rows.size)
        assertNotNull(rows.first().conflict)
        assertEquals(50.0,checkNotNull(rows.last().parsedGrams),0.001)
    }
    @Test fun multipleMultipliersRemainSeparate() {
        val rows=parse("dwa razy po sto gramów ryżu i trzy razy po dwadzieścia gramów masła")
        assertEquals(listOf(200.0,60.0),rows.map{it.parsedGrams})
    }
    @Test fun doNotSilentlyConvertAwarenessOfSpeechErrorIntoFood() {
        assertFalse(parse("puławokado i 3 jajka na miękko").any { it.rawText.contains("awokado") && it.parsedGrams == 75.0 })
    }
    @Test fun brandContainingBananiSurvives() {
        val rows=parse("Pirulo Banani 50 g")
        assertEquals(1,rows.size)
        assertTrue(rows.single().rawText.contains("Banani",true))
        assertEquals(50.0,checkNotNull(rows.single().parsedGrams),0.001)
    }
    @Test fun knownMishearingMustNotCountOneKilo() = noFood("trzy razy potwierdź kilograma ryżu")
}
