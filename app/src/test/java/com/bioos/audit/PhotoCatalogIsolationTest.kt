package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.data.products.*
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.products.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class PhotoCatalogIsolationTest {
    private fun preview(source:String,existing:Boolean=false,blocked:Boolean=false,manual:Boolean=false)=runBlocking {
        val app=RuntimeEnvironment.getApplication()
        val db=Room.inMemoryDatabaseBuilder(app,BioDatabase::class.java).build()
        try {
            val store=RoomProductStore(db.bioDao())
            val repo=ProductRepository(store,OffSource{error("offline")})
            val base=ProductData(name="Soczewica",source=source,confirmed=true,nutrients=Nutrients100(331.0,24.0,1.8,55.0))
            val ref=base.copy(id=if(existing) store.insert(base,121) else 3001)
            val index=IngredientRecognizer(PolishMorphology(emptyMap())).index(listOf(ref))
            val filter=if(blocked)listOf(FoodExclusion("nie jem","soczewica"))else emptyList()
            val strict=StrictIngredientMatcher({index},null,repo::adoptForGrams,{n,q->store.findByNameSource(q,n)}){filter}
            val service=MultiProductPhotoService(strict,repo::adoptForGrams)
            val before=store.observeAll().first()
            val item=DetectedPhotoItem("Soczewica",suggestedGrams=230.0)
            val rows=service.resolveDetectedItems(listOf(item,item))
            val after=store.observeAll().first()
            assertEquals(2,rows.size)
            assertTrue(rows.all{it.gramsText.isBlank()})
            if(blocked) assertTrue(rows.all{it.status==MultiPhotoMatchStatus.EXCLUDED})
            else assertTrue(rows.all{it.selectedProduct?.name==base.name || it.candidates.any{p->p.name==base.name}})
            assertEquals("Zmiana katalogu bez potwierdzenia",before,after)
            if(manual) {
                val p=repo.adoptForGrams(ref)
                assertEquals(1,store.observeAll().first().size)
                assertEquals(store.observeAll().first().single().id,p?.id)
            }
        } finally {db.close()}
    }
    @Test fun usdaPreviewDoesNotImportReferenceRows()=preview(ProductSource.USDA)
    @Test fun matvarePreviewDoesNotImportReferenceRows()=preview(ProductSource.MATVARE)
    @Test fun explicitlySavedProductIsStillPersisted()=preview(ProductSource.USDA,manual=true)
    @Test fun localCatalogStaysIntact()=preview(ProductSource.OWN,existing=true)
    @Test fun blockedReferenceDoesNotChangeTheCatalog()=preview(ProductSource.USDA,blocked=true)
}
