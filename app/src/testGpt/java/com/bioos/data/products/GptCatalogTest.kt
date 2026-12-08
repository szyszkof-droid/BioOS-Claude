package com.bioos.data.products

import android.app.Application
import com.bioos.domain.products.CommunityProduct
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GptCatalogTest {
    @Test fun seedIsSearchableAndDoesNotOverwriteLaterImport() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val store = SqliteCommunityStore(context)
        // C7: podniesienie MAX_KCAL_100G z 900.0 do 905.0 przepuszcza „olej słonecznikowy wyborny” (Wyborny, EAN 5905279893245, 901 kcal/100 g w off-pl.gzip)
        assertEquals(22981, store.count())
        for (query in listOf("masło łaciate", "maslo laciate", "łaciate masło")) {
            assertEquals("5900820000257", com.bioos.domain.products.CommunitySearch.search(store, query).first().barcode)
        }
        assertEquals("5900820026295", com.bioos.domain.products.CommunitySearch.search(store, "masło klarowane łaciate").first().barcode)
        assertEquals("5060045050311", com.bioos.domain.products.CommunitySearch.search(store, "toxic waste greensower candy").first().barcode)
        assertEquals("2026-11-22", store.meta("off.snapshot_date"))
        assertTrue(store.candidates(listOf("mleczn", "dolin"), 20).any { it.brand.orEmpty().contains("Dolina", true) })
        val replacement = CommunityProduct("123", "Test", null, 20.0, 1.0, 0.0, 4.0, null, null, null, null)
        store.replaceAll(sequenceOf(replacement), 50L) {}
        val reopened = SqliteCommunityStore(context)
        assertEquals(1, reopened.count())
        assertEquals("Test", reopened.byCode("123")?.name)
    }
}
