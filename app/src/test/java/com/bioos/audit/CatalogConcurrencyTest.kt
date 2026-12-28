package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.micro.*
import com.bioos.data.products.*
import com.bioos.domain.products.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class CatalogConcurrencyTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private fun fresh()=Room.inMemoryDatabaseBuilder(app,BioDatabase::class.java).build()
    private lateinit var db:BioDatabase
    private val store get()=RoomProductStore(db.bioDao())
    private val service get()=ProductRepository(store,OffSource{error("Brak sieci")})
    private val bar=ProductData(name="Baton daktylowy",barcode="2011000000035",brand="Próba",
        nutrients=Nutrients100(372.0,12.0,12.0,54.0),source=ProductSource.OWN)
    private val meal=ProductData(name="Granola żytnia",nutrients=bar.nutrients,source=ProductSource.USDA,
        cupG=94.5,tbspG=5.9,tspG=1.96,densityGPerMl=.38)
    @Before fun init(){db=fresh()}
    @After fun finish(){db.close()}

    private suspend fun delayed(action:suspend (Long,ProductData)->Unit)=withTimeout(10_000) {
        val id=store.insert(bar,2)
        val p=checkNotNull(store.get(id))
        val requested=CompletableDeferred<Unit>()
        val proceed=CompletableDeferred<Unit>()
        val response=OffJsonSource {
            assertEquals(bar.barcode,it)
            requested.complete(Unit)
            proceed.await()
            Result.success("""{"product":{"nutriments":{"magnesium_100g":0.046,"potassium_100g":0.16}}}""")
        }
        val fill=MicroFillService(store,RoomMicroLogStore(db.bioDao()),off=response,onlineAllowed={true})
        val pending=async(Dispatchers.IO){fill.fill(id)}
        requested.await()
        try {action(id,p)} finally {proceed.complete(Unit)}
        pending.await()
        store.get(id)
    }
    private suspend fun save(p:ProductData) {
        val result=service.save(p,true)
        assertTrue(result.toString(),result is SaveResult.Saved)
    }
    @Test fun delayedFillCannotOverwriteAliasAndPortion()=runBlocking {
        val after=checkNotNull(delayed { id,p ->
            save(p.copy(aliases=listOf("daktylowy"),pieceWeightG=37.5))
            assertEquals(37.5,checkNotNull(store.get(id)?.pieceWeightG),1e-6)
        })
        assertEquals(37.5,checkNotNull(after.pieceWeightG),1e-6)
        assertEquals(listOf("daktylowy"),after.aliases)
        assertEquals(46.0,checkNotNull(after.nutrients.magnesiumMg),1e-6)
    }
    @Test fun newerManualMicrosAndIndependentMissingValue()=runBlocking {
        val after=checkNotNull(delayed { _,p ->save(p.copy(nutrients=p.nutrients.copy(magnesiumMg=77.0)))})
        assertEquals(77.0,checkNotNull(after.nutrients.magnesiumMg),1e-6)
        assertEquals(160.0,checkNotNull(after.nutrients.potassiumMg),1e-6)
    }
    @Test fun lateResponseBelongsToOldBarcode()=runBlocking {
        val after=checkNotNull(delayed { _,p ->save(p.copy(barcode="2011000000028"))})
        assertEquals("2011000000028",after.barcode)
        assertNull(after.nutrients.magnesiumMg)
        assertNull(store.byBarcode(checkNotNull(bar.barcode)))
    }
    @Test fun deletionAndRecreationWithSameCodeAreDistinct()=runBlocking {
        val old=delayed {id,p->
            service.delete(id)
            val added=store.insert(p.copy(id=0L,name="Baton jagodowy"),9)
            assertNotEquals(id,added)
        }
        assertNull(old)
        val created=checkNotNull(store.byBarcode(checkNotNull(bar.barcode)))
        assertEquals("Baton jagodowy",created.name)
        assertNull(created.nutrients.magnesiumMg)
    }
    @Test fun uneditedStillFillsMissingValues()=runBlocking {
        val unchanged=checkNotNull(delayed { _,_-> })
        assertEquals(46.0,checkNotNull(unchanged.nutrients.magnesiumMg),1e-6)
        assertEquals(160.0,checkNotNull(unchanged.nutrients.potassiumMg),1e-6)
        assertEquals(bar.barcode,unchanged.barcode)
    }
    private fun properties(p:ProductData)=listOf(p.cupG,p.tbspG,p.tspG,p.densityGPerMl,p.pieceWeightG,p.pieceWeightDefault,p.pieceWeightAi)
    private suspend fun aliasOnly(p:ProductData) {
        val id=store.insert(p,1)
        val before=checkNotNull(store.get(id))
        val form=ProductForm.from(before).copy(aliases="śniadaniowy")
        save((form.build() as FormResult.Ok).product)
        val after=checkNotNull(store.get(id))
        assertEquals(listOf("śniadaniowy"),after.aliases)
        assertEquals(before.source,after.source)
        assertEquals(properties(before),properties(after))
        assertEquals(before.nutrients,after.nutrients)
    }
    @Test fun grainMeasuresOnAliasEdit()=runBlocking{aliasOnly(meal)}
    @Test fun estimateOriginOnAliasEdit()=runBlocking{aliasOnly(bar.copy(pieceWeightG=46.5,pieceWeightAi=true))}
    @Test fun manualPieceOnAliasEdit()=runBlocking{aliasOnly(bar.copy(pieceWeightG=47.5))}
    private suspend fun roundTrip(p:ProductData){
        store.insert(p,1)
        val before=store.observeAll().first().single()
        val data=ProductsBackupService(store,db.openHelper.readableDatabase.version).export()
        val target=fresh()
        try {
            val empty=RoomProductStore(target.bioDao())
            assertTrue(empty.observeAll().first().isEmpty())
            val incoming=ProductsBackupService(empty,target.openHelper.readableDatabase.version)
            assertEquals(1,(incoming.import(data) as ImportReport.Done).added)
            assertEquals(0,(incoming.import(data) as ImportReport.Done).added)
            val after=empty.observeAll().first().single()
            assertEquals(properties(before),properties(after))
            assertEquals(before.nutrients,after.nutrients)
            assertEquals(before.source,after.source)
            assertEquals(before.barcode,after.barcode)
        } finally {target.close()}
    }
    @Test fun grainMeasuresAfterTransfer()=runBlocking{roundTrip(meal)}
    @Test fun densityWithoutHouseholdWeightAfterTransfer()=runBlocking{roundTrip(meal.copy(name="Bulion jarzynowy",cupG=null,tbspG=null,tspG=null,densityGPerMl=1.011))}
    @Test fun unknownMeasuresStayUnknown()=runBlocking{roundTrip(bar)}
}
