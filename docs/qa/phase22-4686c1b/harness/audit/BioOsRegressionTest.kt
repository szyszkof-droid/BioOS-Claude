package qa

import com.bioos.domain.cooking.*
import com.bioos.domain.dishes.*
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.nutrition.*
import com.bioos.domain.profile.*
import com.bioos.domain.strength.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

/** Testy akceptacyjne wskazanych błędów. Na 4686c1b mają wykrywać regresje.
 * Dwa testy control są pozytywnymi próbami kontrolnymi.
 */
class BioOsRegressionTest {
    private val now = 100L * 86400000
    private fun set(d: Int, w: Float, r: Int, rir: Int, k: String = "bench_bb") =
        SetRecord(k, d.toLong(), now - d*86400000L, w, r, rir)

    @Test fun control_singleStepIsNotARegression() {
        val history = listOf(set(6,60f,12,2),set(1,62.5f,8,2))
        assertEquals(0.0, StrengthTrend.analyzeExercises(history).single().changePct!!, 0.001)
    }

    @Test fun B01_loadIncreaseBreaksStagnation() {
        val history = listOf(16,11,6).map { set(it,60f,12,2) } + set(1,62.5f,8,2)
        val t = StrengthTrend.analyzeExercises(history).single()
        assertFalse(t.toString(), t.needsSwapOrDeload)
        assertEquals(0, t.stalledSessions)
    }

    @Test fun B02_highRIRPrimerMustNotTriggerDeload() {
        val rows = listOf("bench_bb","bench_db","incline_db").flatMap { k ->
            listOf(26,19).map { set(it,60f,12,3,k) } +
                listOf(12,7,1).flatMap { d ->
                    listOf(set(d,62.5f,4,4,k)) + List(3) { set(d,62.5f,8,1,k) }
                }
        }
        val result = FatigueDetector.evaluate(rows,now)
        assertEquals(3,result.compared)
        assertFalse(result.toString(), result.detected)
    }

    @Test fun B05_goalsAreArithmeticallyConsistent() {
        val p = validProfile().copy(weightKg=50f,heightCm=150,ageYears=65,goal=Goal.CUT,
            paceKgPerWeek=0.25f,targetWeightKg=49f,sex=Sex.FEMALE)
        val d = DailyTargets.today(p,0,null)
        val sum = 4*d.carbsG + 4*d.proteinG + 9*d.fatG
        assertTrue("$sum vs $d", abs(sum - d.kcal) <= 4)
    }

    @Test fun B06_aLockedTargetMustRespectUpdatedFloor() {
        val p = validProfile().copy(ageYears=38,heightCm=196,weightKg=100f,targetWeightKg=105f)
        val today = "2026-12-21"
        fun day(d: Int) = DayKeys.plusDays(today, -d.toLong())
        val result = AdaptiveCalories.evaluate(AdaptiveCalories.Input(p,today,
            (0..20).map { WeightEntry(day(it),100f) },(1..14).map { DayIntake(day(it),2250) },
            CalorieTargetState(1900,day(1),Goal.MASS,1850),null))
        val target = DailyTargets.forToday(p,result,0,null)
        assertTrue("kcal="+target.kcal+" floor="+DailyTargets.floorKcal(p), target.kcal >= DailyTargets.floorKcal(p))
    }

    @Test fun B07_threeDairyIngredientsStaySeparate() {
        val parsed = IngredientDictation.parse("200 ml mleka 3,2% i serek wiejski 5% tłuszczu i 2 plastry sera żółtego",true)
        assertEquals(parsed.toString(), 3, parsed.ingredients.size)
    }

    @Test fun B11_abbreviatedGlassIsAGlass() {
        val q = QuantityParser.parse("Mąka pszenna - 1,5 szkl.")
        assertEquals("GLASS",q.house?.name)
        assertEquals(1.5,q.houseCount!!,0.001)
    }

    private fun translate(text: String): ParsedRecipe {
        val raw="""{"nazwa":"Kurczak","skladniki":[{"nazwa":"kurczak","tekst":"12 oz chicken"}],"kroki_oryg":["Bake 25 min at 350°F"],"kroki":["$text"]}"""
        return (RecipeParser.parse(raw,foreign=true) as RecipeParse.Ok).recipe
    }
    @Test fun control_metricTranslationPassesAndChangedTimeRaisesWarning() {
        assertTrue(translate("Piecz 25 min w 175°C").warnings.isEmpty())
        assertTrue(translate("Piecz 26 min w 175°C").warnings.isNotEmpty())
    }
    @Test fun B12_FahrenheitIsNotCelsius() {
        val recipe = translate("Piecz 25 min w 350°C")
        assertTrue(recipe.toString(), recipe.warnings.isNotEmpty() || recipe.steps.none { "350°C" in it })
    }
    @Test fun B12_minutesAreNotHours() {
        assertTrue(TranslationGuard.check(listOf("Bake for 25 min"),listOf("Piecz 25 godzin")).isNotEmpty())
    }
    @Test fun B13_addedTimeRequiresReview() {
        val recipe = translate("Piecz 25 min w 175°C i jeszcze 7 min")
        assertTrue(recipe.toString(),recipe.warnings.isNotEmpty())
    }
    @Test fun B14_tablespoonsHaveMetricEquivalent() {
        val r = TranslationGuard.check(listOf("2 tbsp olive oil"),listOf("30 ml oliwy"))
        assertTrue(r.toString(),r.isEmpty())
    }

    private fun timer(s: String) = (CookingVoiceCommands.parse(s) as? CookingVoiceAction.StartTimer)?.minutes
    @Test fun B17_spokenFeedbackMatchesThirtySeconds() {
        val c = CookingController(RecipeSnapshot("Obiad",2,emptyList(),listOf("Mieszaj."),400.0)) { 0L }
        val speech = c.handle(CookingCommand.StartTimer(0.5)).speech
        assertEquals(30000L,c.timers.single().durationMs)
        assertTrue(speech,listOf("30 s","pół min","0,5 min","0.5 min","0:30").any { it in speech })
    }
    @Test fun B18_compoundNumber() { assertEquals(25.0,timer("minutnik na dwadzieścia pięć minut")) }
    @Test fun B18_hoursAndMinutes() { assertEquals(90.0,timer("ustaw timer na 1 godzinę i 30 minut")) }
    @Test fun B18_rejectOverLimitInsteadOfChangingUnit() { assertNull(timer("ustaw timer 25 godzin")) }
    @Test fun B19_decimalIsNotAProductSeparator() {
        val lines = DietaVoiceMatcher.parseVoiceItems("2,5 kg ziemniaków")
        assertEquals(lines.map { it.rawText }.toString(),1,lines.size)
        assertEquals("2500",lines.single().gramsText)
    }
    @Test fun B20_postfixAmountsStayWithTheirProducts() {
        val items = DietaVoiceMatcher.parseVoiceItems("kurczak 200 g ryż 100 g oliwa 15 ml")
        assertEquals(listOf("200 g kurczak","100 g ryż","15 ml oliwa"),items.map { it.rawText })
    }
    @Test fun B21_repairDuringUtterance() {
        val rows = DietaVoiceMatcher.parseVoiceItems("200 g ryżu, nie, jednak 150 g")
        assertEquals(listOf("150"),rows.map { it.gramsText })
    }
}
