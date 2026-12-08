package com.bioos.data.products

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WeeklyOffTest {
    private val row = """{"code":"5900820000257","product_name_pl":"Masło testowe","countries_tags":["en:poland"],
        "nutriments":{},"nutrition":{"input_sets":[{"preparation":"as_sold","per":"100g","nutrients":{
        "energy-kcal":{"unit":"kcal","value":753},"proteins":{"unit":"g","value":0.7},"fat":{"unit":"g","value":83},
        "carbohydrates":{"unit":"g","value":0.8},"sodium":{"unit":"mg","value":20}}}]}}"""

    @Test fun readsLabelFromCurrentExportAndRejectsWrongMarketOrBasis() {
        val p = requireNotNull(OffChanges.product(row))
        assertEquals(753.0, p.kcal, 0.0)
        assertEquals(20.0, p.sodiumMg!!, 0.0001)
        assertNull(OffChanges.product(row.replace("en:poland", "en:france")))
        assertNull(OffChanges.product(row.replace("100g", "serving")))
        assertNull(OffChanges.product(row.replace("as_sold", "prepared")))
    }

    @Test fun ignoresDuplicateFilesAndAppliesChronologically() {
        val first = "openfoodfacts_products_1795848505_1795934560.json.gz"
        val second = "openfoodfacts_products_1795934560_1796020408.json.gz"
        assertEquals(listOf(first, second), OffChanges.manifest("$second\n$first\n$first\n").map { it.name })
    }

    @Test fun checkpointAndIndexRemainConsistentAcrossRetryAndFullImport() = runBlocking {
        val store = SqliteCommunityStore(RuntimeEnvironment.getApplication())
        val product = requireNotNull(OffChanges.product(row))
        store.replaceAll(sequenceOf(product), 100L) {}
        store.applyDay(listOf(product.copy(name = "Avocado")), 200L, null, 100L, false)
        assertEquals(1, store.count())
        assertTrue(store.candidates(listOf("mas"), 5).isEmpty())
        assertEquals(product.code, store.candidates(listOf("avoc"), 5).single().code)
        assertTrue(runCatching { store.applyDay(listOf(product), 201L, null, 100L, false) }.isFailure)
        assertEquals("200", store.meta("delta.through"))
        assertEquals("Avocado", store.byCode(product.code)?.name)
        store.replaceAll(sequenceOf(product), 500L) {}
        assertTrue(runCatching { store.applyDay(emptyList(), 201L, null, 100L, true) }.isFailure)
        assertNull(store.meta("delta.through"))
        store.applyDay(emptyList(), 300L, null, 500L, true)
        assertEquals("1", store.meta("delta.gap"))
    }
}
