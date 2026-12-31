package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.products.*
import com.bioos.domain.products.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class BarcodeConsentTest {
    private val code = "2011000000035"
    private val answer = """{"status":1,"product":{"product_name":"Pasta","nutriments":{"energy-kcal_100g":111,"proteins_100g":5,"fat_100g":7,"carbohydrates_100g":7}}}"""
    private fun scenario(block: suspend (RoomProductStore) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try { block(RoomProductStore(db.bioDao())) } finally { db.close() }
    }

    @Test fun declinedLookupNeverCallsExternalSource() = scenario { store ->
        var calls = 0
        val repo = ProductRepository(store, OffSource { calls++; Result.success(answer) }, barcodeNetworkAllowed = { false })
        assertTrue(repo.lookupBarcode(code) is LookupResult.Failed)
        assertEquals(0, calls)
        assertNull(store.byBarcode(code))
    }

    @Test fun permittedLookupStopsAtLocalHitAfterRevocation() = scenario { store ->
        var calls = 0
        var online = true
        val repo = ProductRepository(store, OffSource { calls++; Result.success(answer) }, barcodeNetworkAllowed = { online })
        val p = (repo.lookupBarcode(code) as LookupResult.Fetched).product
        online = false
        assertEquals(p.id, (repo.lookupBarcode(code) as LookupResult.Local).product.id)
        assertEquals(1, calls)
    }

    @Test fun lateResultIsDiscardedWhenPermissionChanges() = scenario { store ->
        var allowed = true
        val repo = ProductRepository(store, OffSource { allowed = false; Result.success(answer) },
            barcodeNetworkAllowed = { allowed })
        assertTrue(repo.lookupBarcode(code) is LookupResult.Failed)
        assertTrue(store.observeAll().first().isEmpty())
    }

    @Test fun manualEnergyAloneSurvivesTwoSourceRefreshes() = scenario { store ->
        val source = FdcSource { Result.success(object : FdcFiles {
            override fun foodLines() = sequenceOf("fdc_id,description", "1,\"Bananas, raw\"")
            override fun nutrientLines() = sequenceOf("fdc_id,nutrient_id,amount",
                "1,1008,89", "1,1003,1", "1,1004,0.3", "1,1005,23")
            override fun close() = Unit
        }) }
        val refresh = StarterImportService(store, source)
        assertTrue(refresh.import() is ImportResult.Done)
        val p = store.observeAll().first().single()
        val repo = ProductRepository(store, OffSource { error("offline") })
        assertTrue(repo.save(p.copy(nutrients = p.nutrients.copy(kcal = 96.0)), true) is SaveResult.Saved)
        repeat(2) { assertTrue(refresh.import() is ImportResult.Done) }
        val saved = store.observeAll().first().single()
        assertEquals(p.id, saved.id)
        assertEquals(96.0, saved.nutrients.kcal, 0.0001)
        assertEquals(ProductSource.USDA_EDITED, saved.source)
    }
}
