package com.bioos.audit

import android.app.Application
import com.bioos.data.kitchen.*
import com.bioos.domain.kitchen.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ReconcileKitchenInputTest {
    private fun draft(
        user: String, first: String, grams: Int, alias: Boolean = true,
        second: Boolean = true
    ) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val foods = Kit.catalogProducts()
            foods[0] = foods.first().copy(pieceWeightG = 55.0)
            foods.add(Kit.product(20, "Ziemniaki", n = Kit.rice, aliases = if (alias) listOf("kartofle") else emptyList()))
            foods.add(Kit.product(21, "Bakłażan", n = Kit.rice, aliases = listOf("oberżyna")))
            foods.add(Kit.product(22, "Papryka", n = Kit.rice))
            val cat = Kit.FakeCatalog(foods)
            val writer = Kit.FakeWriter()
            val fake = FakeLlm()
            val repo = KitchenRepository(FakeKitchenStore())
            val id = repo.newConversation()
            val brain = KitchenBrain(fake, repo, { n ->
                val store = RepoDraftStore(repo, n)
                KitchenSession(n, DefaultKitchenToolExecutor(cat, store, writer, Kit.FakeDiary()) { emptyList() }, store, cat)
            }, { emptyList() }, bgScope = scope)
            val eggs = if (second) """,{"tool":"dodaj_skladnik","args":{"produkt":"jajka","sztuki":2}}""" else ""
            fake.reply("""{"reply":"Sprawdzam","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"$first","gramy":$grams}}$eggs],"ignored":[]}""")
            fake.reply("""{"reply":"OK","actions":[],"ignored":[]}""")
            val result = brain.send(id, user)
            assertNull(result.error)
            assertTrue(writer.meals.isEmpty())
            repo.draft(id).ingredients
        } finally {
            scope.cancel()
        }
    }

    @Test fun inflectedAliasConsumesOneSourceRow() {
        val rows = draft("1 kg kartofli, 2 jajka", "ziemniaki", 1000)
        assertEquals(2, rows.size)
        assertEquals(1000.0, rows.single { it.productId == 20L }.grams, 0.001)
        assertEquals(110.0, rows.single { it.productId == 1L }.grams, 0.001)
    }

    @Test fun aliasInReverseOrder() {
        val rows = draft("2 jajka, 80 g oberżyny", "bakłażan", 80)
        assertEquals(2, rows.size)
        assertEquals(80.0, rows.single { it.productId == 21L }.grams, 0.001)
    }

    @Test fun unknownEquivalenceDoesNotAddASecondCopy() {
        val rows = draft("1 kg kartofli, 2 jajka", "ziemniaki", 1000, alias = false)
        assertEquals(2, rows.size)
        assertTrue(rows.any { it.name.contains("kartofl") && it.productId == null })
    }

    @Test fun inventedProductCannotSubstituteTheOriginalAtSameWeight() {
        val rows = draft("100 g papryki, 2 jajka", "ziemniaki", 100)
        assertEquals(2, rows.size)
        assertTrue(rows.none { it.productId == 20L })
        assertEquals(100.0, rows.single { it.productId == 22L }.grams, 0.001)
    }

    @Test fun sameIngredientUsedTwiceKeepsBothAmounts() {
        val rows = draft("80 g kartofli, 40 g kartofli, 2 jajka", "ziemniaki", 40)
        assertEquals(3, rows.size)
        assertEquals(listOf(40.0, 80.0), rows.filter { it.productId == 20L }.map { it.grams }.sorted())
    }

    @Test fun equalWeightsOfDifferentIngredientsAreNotDuplicates() {
        val rows = draft("45 g oberżyny, 45 g papryki", "bakłażan", 45, second = false)
        assertEquals(2, rows.size)
        assertEquals(setOf(21L, 22L), rows.map { it.productId }.toSet())
    }

    @Test fun originalTermsAlreadyCovered() {
        val rows = draft("80 g papryki, 2 jajka", "papryka", 80)
        assertEquals(2, rows.size)
        assertEquals(setOf(22L, 1L), rows.map { it.productId }.toSet())
    }
}
