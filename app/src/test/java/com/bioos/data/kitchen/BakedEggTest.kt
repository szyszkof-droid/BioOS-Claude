package com.bioos.data.kitchen

import com.bioos.domain.kitchen.AiEstimateOutcome
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.OnlineLookup
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.StatedName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * „Pieczone jajko”: gdy wszyscy kandydaci to złożone dania (np. „Pieczony bekon, sałata, jajko”), nie są jedyną opcją — drabina idzie dalej (szacunek AI z „!”),
 * a stan zostaje w nazwie („jajko, pieczone”). Złożone danie nigdy nie jest dodane po cichu.
 */
class BakedEggTest {
    private val composite = ProductData(id = 0, name = "Pieczony bekon, sałata, jajko", brand = "Tomcio Paluch", barcode = "5900000000001", nutrients = Nutrients100(214.0, 10.0, 18.0, 2.0), source = ProductSource.OFF, confirmed = false)
    private val aiEgg = ProductData(id = 0, name = "jajko, pieczone", nutrients = Nutrients100(155.0, 13.0, 11.0, 1.1), source = "AI_ESTIMATE", confirmed = false)

    private fun env(): Kit.Env {
        val e = Kit.Env(Kit.FakeCatalog(Kit.catalogProducts().filter { !it.name.contains("jaj", true) }.toMutableList()))
        for (q in listOf("pieczone jajko", "jajko pieczone", "jajka pieczone")) { e.catalog.communityResults[q] = listOf(composite); e.catalog.aiResults[q] = AiEstimateOutcome.Estimated(aiEgg) }
        e.catalog.communityCountValue = 1
        return e
    }

    @Test fun `trzy frazy - zlozone danie nie jest dodane, szacunek AI z wykrzyknikiem ze stanem w nazwie`() = runBlocking {
        for ((phrase, qty) in listOf("pieczone jajko" to Quantity(), "jajko pieczone" to Quantity(grams = 100.0), "jajka pieczone" to Quantity(pieces = 2.0))) {
            val e = env()
            val r = e.executor.execute(ToolCall.AddIngredient(phrase, qty))
            val names = e.drafts.draft.ingredients.map { it.name }
            assertFalse("«$phrase»: złożone danie dodane po cichu: $names", names.any { it.contains("bekon", true) })
            assertTrue("«$phrase»: szacunek AI ze stanem w nazwie: $names ($r)", names.any { it.contains("pieczone", true) } || r is ToolResult.NeedPieceWeight)
            assertTrue("«$phrase»: drabina pytała AI", e.catalog.aiAsked.isNotEmpty())
        }
    }

    @Test fun `nazwa ze stanem na koncu po przecinku`() {
        assertEquals("jajko, pieczone", StatedName.of("pieczone jajko"))
        assertEquals("jajko, pieczone", StatedName.of("jajko pieczone"))
        assertEquals("jajka, smażone", StatedName.of("smażone jajka"))
        assertEquals("jajko", StatedName.of("jajko"))
        assertEquals("jajko, pieczone", StatedName.of("jajko, pieczone"))
        assertEquals("pieczone", StatedName.of("pieczone"))
    }
}
