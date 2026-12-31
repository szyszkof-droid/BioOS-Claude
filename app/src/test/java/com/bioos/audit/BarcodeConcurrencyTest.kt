package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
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
@Config(application = Application::class, sdk = [34])
class BarcodeConcurrencyTest {
    private lateinit var db: BioDatabase
    private val store get() = RoomProductStore(db.bioDao())
    private val item = ProductData(name = "Pasta z soczewicy", barcode = "2011000000035", source = ProductSource.OWN,
        nutrients = Nutrients100(130.0, 7.0, 6.0, 12.0), pieceWeightG = 50.0)
    private val response = """{"status":1,"product":{"product_name":"Pasta","nutriments":{"energy-kcal_100g":111,"proteins_100g":5,"fat_100g":7,"carbohydrates_100g":7}}}"""

    @Before fun init() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
    }
    @After fun close() = db.close()

    private suspend fun delayResult(other: suspend (ProductRepository) -> Long) = withTimeout(10000L) {
        val requested = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var count = 0
        val repository = ProductRepository(store, OffSource {
            count++
            if (count == 1) {
                requested.complete(Unit)
                resume.await()
            }
            Result.success(response)
        })
        val code = requireNotNull(item.barcode)
        val first = async { repository.lookupBarcode(code) }
        requested.await()
        val id = other(repository)
        val saved = requireNotNull(store.get(id))
        resume.complete(Unit)
        val result = first.await()
        assertTrue(result is LookupResult.Local || result is LookupResult.Failed)
        if (result is LookupResult.Local) assertEquals(saved, result.product)
        assertEquals(saved, store.get(id))
        assertEquals(listOf(id), store.observeAll().first().map { it.id })
    }

    @Test fun delayedSourceCannotOverwriteNewManualCard() = runBlocking {
        delayResult { repo -> (repo.save(item, true) as SaveResult.Saved).id }
    }
    @Test fun doubleLookupLeavesOneStableIdentity() = runBlocking {
        delayResult { repo -> (repo.lookupBarcode(requireNotNull(item.barcode)) as LookupResult.Fetched).product.id }
    }
    @Test fun invalidDigitNeverReachesSource() = runBlocking {
        var count = 0
        val repo = ProductRepository(store, OffSource { count++; Result.success(response) })
        assertTrue(repo.lookupBarcode("2011000000036") is LookupResult.Failed)
        assertEquals(0, count)
        assertTrue(store.observeAll().first().isEmpty())
    }
    @Test fun localBarcodeAvoidsRemoteSource() = runBlocking {
        val id = store.insert(item, 1)
        val repo = ProductRepository(store, OffSource { error("Unexpected external query") })
        val hit = repo.lookupBarcode(requireNotNull(item.barcode)) as LookupResult.Local
        assertEquals(id, hit.product.id)
        assertEquals(item.name, hit.product.name)
    }
}
