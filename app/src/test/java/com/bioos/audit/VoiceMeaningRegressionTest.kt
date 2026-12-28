package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.cooking.TimerHints
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.kitchen.LiquidDensity
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.ProductPhrase
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VoiceMeaningRegressionTest {
    private fun noAction(words:String) = assertNull(words, CookingVoiceCommands.parse(words))
    @Test fun noCancellationAfterCourtesy() = noAction("proszę nie kasuj minutnika")
    @Test fun negationBeforeTheWholeRequest() = noAction("jeszcze nie przechodź do kroku 5")
    @Test fun negatedStartTimer() = noAction("nie ustawiaj timera na 15 minut")
    @Test fun negatedClose() = noAction("tylko nie kończ gotowania")
    @Test fun noTimerFromAnObservation() = noAction("minutnik na 8 minut jest już włączony")
    @Test fun laterDoesNotMeanNext() = noAction("co dalej z tym sosem w misce")
    @Test fun advanceWhenAsked() = assertEquals(CookingVoiceAction.Next,CookingVoiceCommands.parse("dalej"))
    @Test fun closeOnExplicitCommand() = assertEquals(CookingVoiceAction.Close,CookingVoiceCommands.parse("zakończ gotowanie"))
    @Test fun cancelOnlyOnCommand() = assertEquals(CookingVoiceAction.CancelTimer,CookingVoiceCommands.parse("wyłącz minutnik"))
    private fun hint(words:String,time:Double)=assertEquals(words,time,checkNotNull(TimerHints.minutesIn(words)),1e-6)
    private fun timer(words:String,time:Double)=assertEquals(words,CookingVoiceAction.StartTimer(time),CookingVoiceCommands.parse(words))
    @Test fun abbreviatedHoursAndMinutes() = hint("Piecz 2 h 7 min w 170°C.",127.0)
    @Test fun secondsAreNotMinutes() = hint("Miksuj 3 minuty i 15 sekund.",3.25)
    @Test fun twoQuartersInRecipe() = hint("Zostaw na dwa kwadranse.",30.0)
    @Test fun independentTimesRemainSeparate() = hint("Gotuj 9 minut. Potem podsmaż przez 3 minuty.",9.0)
    @Test fun hourAndQuarterByVoice() = timer("ustaw minutnik na godzinę i kwadrans",75.0)
    @Test fun twoQuartersByVoice() = timer("odlicz dwa kwadranse",30.0)
    @Test fun minuteAndSecondsByVoice() = timer("minutnik na 3 minuty i 15 sekund",3.25)
    private fun phrase(raw:String,name:String,measure:String?) {
        val split=ProductPhrase.split(raw)
        assertEquals(name,split.name.replace(" ", "").replace(",","."))
        assertEquals(measure,split.measure?.replace(",","."))
    }
    @Test fun fractionalPercentAndAmount() = phrase("125 ml maślanki 1,75%","maślanki1.75%","125 ml")
    @Test fun percentWithTrailingMeasure() = phrase("śmietanka 7, 5 %, 40 g","śmietanka7.5%","40 g")
    @Test fun commaBetweenPartsIsNotFraction() = phrase("śmietana 18%, 25 g","śmietana18%","25 g")
    @Test fun decimalKitchenSpoon() = phrase("2,25 łyżki płatków","płatków","2.25 łyżki")
    @Test fun noOilInOlivePaste() = assertNull(LiquidDensity.of("Pasta z zielonych oliwek"))
    @Test fun noHoneyInSnack() = assertNull(LiquidDensity.of("Baton miodowy z sezamem"))
    @Test fun noColaInChocolate() = assertNull(LiquidDensity.of("Dark chocolate chips"))
    @Test fun noDairyDensityInSweet() = assertNull(LiquidDensity.of("Cukierki mleczne"))
    @Test fun liquidOilHasDensity() = assertEquals(.92,checkNotNull(LiquidDensity.of("Olej rzepakowy")).gPerMl,.001)
    @Test fun realHoneyHasDensity() = assertEquals(1.4,checkNotNull(LiquidDensity.of("Miód gryczany")).gPerMl,.001)
    private fun row(name:String,id:Long=1L,piece:Double?=null)=ProductData(id,name,
        nutrients=Nutrients100(210.0,12.0,6.0,27.0),source=ProductSource.OWN,pieceWeightG=piece)
    private val catalog=object:ProductCatalog {
        override suspend fun all()=listOf(row("Bagietka",1L,180.0),row("Twaróg",2L),row("Jabłko",3L,150.0),row("Kasza jaglana",4L))
        override suspend fun setPieceWeight(id:Long,grams:Double):Result<ProductData> = error("Podgląd tylko do odczytu")
    }
    private fun verifyAmount(spoken:String,grams:Double?=null) = runBlocking {
        val parsed=DietaVoiceMatcher.parseSpeechResult(spoken)
        val rows=DietaVoiceMatcher.matchAll(parsed,catalog)
        assertEquals(spoken,1,rows.size)
        val r=rows.single()
        if(grams==null){
            assertFalse("Niepotwierdzona ilość w $spoken",r.isDbMatched)
            assertTrue("Brak pytania lub stanu oczekiwania w $spoken",r.needsUnitConfirmation || r.conflict!=null || r.previewCatalogId!=null || r.parsedGrams==null)
        } else {
            assertTrue(spoken,r.isDbMatched)
            assertEquals(grams,checkNotNull(r.parsedGrams),.001)
        }
    }
    @Test fun noMassForTwentyEightBaguettes() = verifyAmount("bagietka 28")
    @Test fun noUnitForCheese() = verifyAmount("twaróg 95")
    @Test fun unknownServingSize() = verifyAmount("45% porcji kaszy jaglanej")
    @Test fun missingFruitCount() = verifyAmount("jabłka")
    @Test fun confirmedFruitCount() = verifyAmount("2 jabłka",300.0)
    @Test fun cheeseWithExplicitUnit() = verifyAmount("95 g twarogu",95.0)
    private fun flagged(term:String,item:String) {
        val ex=FoodExclusion("alergia",term)
        assertEquals(item,ex,ExclusionFilter.matchProduct(row(item),listOf(ex)))
    }
    @Test fun glutenGroup()=flagged("gluten","Makaron pszenny")
    @Test fun dairyGroup()=flagged("nabiał","Serek homogenizowany")
    @Test fun nutGroup()=flagged("orzechy","Krem z nerkowców")
    @Test fun fishGroup()=flagged("ryby","Dorsz atlantycki")
    @Test fun dairyAndLactoseAreDifferent()=flagged("mleko","Mleko bez laktozy")
    @Test fun personalAvoidanceRemainsActive(){
        val x=FoodExclusion("nie jem","por")
        assertEquals(x,ExclusionFilter.matchName("Por",listOf(x)))
    }
    @Test fun controlNoLexicalConflict(){
        assertNull(ExclusionFilter.matchName("Kasza jaglana",listOf(FoodExclusion("alergia","ryby"))))
    }
}
