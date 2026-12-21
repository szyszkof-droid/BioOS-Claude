package qa

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.dishes.*
import com.bioos.domain.ingredients.*
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.*
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.FormLines
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ExtraRegressionTest {
    private fun product(name:String, weight:Double) = ProductData(
        id=1L,name=name,nutrients=Nutrients100(120.0,12.0,4.0,9.0),
        source=ProductSource.OWN,pieceWeightG=weight)

    @Test fun B08_keepCanInEditableLine() {
        val row = DietaVoiceMatcher.parseVoiceItems("1 puszka pomidorów").single()
        assertTrue(row.rawText,row.rawText.contains("puszk",ignoreCase=true))
    }
    @Test fun B15_slicesAreNotPackages() = runBlocking {
        val p = product("Szynka",300.0)
        val index=IngredientRecognizer(PolishMorphology(emptyMap())).index(listOf(p))
        val match=StrictIngredientMatcher({index},null,{it},{_,_->null},{emptyList()})
        val ip=RecipeParser.ingredientOf("Szynka","2 plastry szynki")
        val actual=match.match(ip).grams
        assertTrue("2 plastry = $actual",actual==null || actual < 300.0)
        val form=FormLines.regram(FormLine(null,"Szynka","",qty=ip.qty,source="2 plastry szynki"),p)
        assertTrue(form.grams,form.grams.isEmpty() || form.grams.toDouble()<300.0)
    }
    @Test fun B16_manualSelectionRejectsTinyPiece() {
        val ip=RecipeParser.ingredientOf("Banan","2 banany")
        val form=FormLines.regram(FormLine(null,"Banan","",qty=ip.qty,source="2 banany"),product("Banan",2.0))
        assertTrue(form.grams, form.grams.isEmpty() || form.grams.toDouble() != 4.0)
    }
    @Test fun B22_preserveRecipeAfterContents() {
        val raw="Przejdź do przepisu\nSkładniki\nOpinie\n"+"Wstęp ".repeat(6000)+
            "\nSkładniki\nJajka 2 szt.\n200 g mąki\nPrzygotowanie\nWymieszaj składniki.\nPiecz przez 25 minut."
        val txt=PageText.extract("<article>"+raw.lines().joinToString(""){"<p>$it</p>"}+"</article>")
        assertTrue("size="+txt.length, "Jajka 2" in txt && "Piecz przez" in txt)
    }
}
