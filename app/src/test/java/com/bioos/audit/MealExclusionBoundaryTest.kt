package com.bioos.audit

import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.DishSuggester
import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MealExclusionBoundaryTest {
    private fun recommendation(items:String,vararg restrictions:String):Boolean {
        val x=DishCard(7,"Obiad",items,340,540,32,1,18,emptyList(),"",emptyList(),DishOrigin.MANUAL,false,null,true,true)
        val constraints=ProfileExclusions.of(validProfile().copy(allergies=restrictions.toList()))
        return DishSuggester.suggest(listOf(x),600,35,constraints).isNotEmpty()
    }
    @Test fun fishGroupInIngredients()=assertFalse(recommendation("ryż, ogórek, filet z łososia","ryby"))
    @Test fun dairyGroupInIngredients()=assertFalse(recommendation("naleśniki ze śmietaną","nabiał"))
    @Test fun glutenGroupInIngredients()=assertFalse(recommendation("zupa z kaszą jęczmienną","gluten"))
    @Test fun treeNutGroupInIngredients()=assertFalse(recommendation("ryż, posiekane migdały","orzechy"))
    @Test fun milkExclusionDespiteLactoseClaim()=assertFalse(recommendation("jagody, mleko bez laktozy","mleko"))
    @Test fun multipleRestrictions()=assertFalse(recommendation("warzywa, filet z dorsza","jaja","ryby","soja"))
    @Test fun emptyCompositionIsNotComplete()=assertFalse(recommendation("","mleko"))
    @Test fun ordinaryMealWithoutExclusions()=assertTrue(recommendation("ryż, warzywa"))
    @Test fun exactEggExclusionStillWorks()=assertFalse(recommendation("Jajka, pieprz","jajka"))

    private fun row(name:String, spoken:String,kind:String,restriction:String)=runBlocking {
        val p=Kit.product(501,name,n=Kit.rice)
        val c=Kit.FakeCatalog(mutableListOf(p))
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(spoken),c,listOf(FoodExclusion(kind,restriction))).single()
    }
    @Test fun explicitExclusionInVoicePreview() {
        val r=row("Fasola","110 g fasoli","nie jem","fasola")
        assertFalse(r.isDbMatched)
        assertTrue(r.conflict.orEmpty().contains("fasol",true))
    }
    @Test fun voicePreviewDoesNotHideReasonForAllergy() {
        val r=row("Migdały","50 g migdałów","alergia","migdały")
        assertFalse(r.isDbMatched)
        assertTrue(r.conflict.orEmpty().contains("alerg",true))
    }
    @Test fun dairyGroupWarningInVoicePreview() {
        val r=row("Jogurt naturalny","200 g jogurtu naturalnego","alergia","nabiał")
        assertFalse(r.isDbMatched)
        assertTrue(r.conflict.orEmpty().contains("nabiał",true))
    }
    @Test fun unrelatedTermDoesNotPreventDirectIdentification() {
        val r=row("Fasola","110 g fasoli","nie jem","imbir")
        assertTrue(r.isDbMatched)
        assertNull(r.conflict)
    }
}
