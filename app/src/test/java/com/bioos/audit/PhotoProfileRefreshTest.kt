package com.bioos.audit

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.data.products.MultiProductPhotoService
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.ProfileExclusions
import com.bioos.domain.products.*
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PhotoProfileRefreshTest {
    private val egg=Kit.product(31,"Jajko kurze",n=Kit.rice)
    private val grain=Kit.product(42,"Kasza jęczmienna",n=Kit.rice)
    private val bean=Kit.product(53,"Fasola",n=Kit.rice)
    private val dairy=Kit.product(68,"Jogurt naturalny",n=Kit.rice)
    private val idx=IngredientRecognizer(PolishMorphology(emptyMap())).index(listOf(egg,grain,bean,dairy))
    private var profile=validProfile().copy(allergies=listOf("jajko","gluten","nabiał"))
    private val strict=StrictIngredientMatcher({idx},null,{ require(it.id > 0) ; it },{_,_->null}){ProfileExclusions.of(profile)}
    private val photo=MultiProductPhotoService(strict)
    private suspend fun pick(row:ProductData)=photo.resolveDetectedItems(listOf(DetectedPhotoItem(row.name))).single()

    private fun excluded(row:ProductData)=runBlocking {
        val x=pick(row)
        assertEquals(MultiPhotoMatchStatus.EXCLUDED,x.status)
        assertNull(x.selectedProduct)
        assertTrue(x.note.orEmpty().isNotBlank())
    }

    @Test fun aMixedPhotoEvaluatesEveryItem()=runBlocking {
        val batch=photo.resolveDetectedItems(listOf(egg,bean,dairy).map { DetectedPhotoItem(it.name) })
        assertEquals(MultiPhotoMatchStatus.EXCLUDED,batch[0].status)
        assertEquals(bean.id,batch[1].selectedProduct?.id)
        assertEquals(MultiPhotoMatchStatus.EXCLUDED,batch[2].status)
    }
    @Test fun exactAllergy()=excluded(egg)
    @Test fun glutenGroup()=excluded(grain)
    @Test fun dairyGroup()=excluded(dairy)

    @Test fun refreshingProfileChangesTheNextDecision()=runBlocking {
        val before=pick(bean)
        assertEquals(bean.id,before.selectedProduct?.id)
        profile=profile.copy(allergies=listOf("fasola"))
        val after=photo.rematchItem(before,bean.name)
        assertNull(after.selectedProduct)
        assertEquals(MultiPhotoMatchStatus.EXCLUDED,after.status)
    }
    @Test fun sameProductsWithoutExclusionsRemainSeparate()=runBlocking {
        profile=profile.copy(allergies=emptyList())
        val result=photo.resolveDetectedItems(listOf(egg,bean,egg).map {DetectedPhotoItem(it.name)})
        assertEquals(listOf(egg.id,bean.id,egg.id),result.map{it.selectedProduct?.id})
        assertEquals(3,result.distinctBy{it.id}.size)
        assertTrue(result.all{it.gramsText.isBlank()})
    }
}
