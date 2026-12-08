package com.bioos.data.kitchen

import com.bioos.data.dishes.LineStatus
import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.NoisePhrase
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Fraza ze słowami spoza produktu (przerywniki, słowa testowe, powtórzenia, dwa składniki): znane rzeczowniki → „do wyboru” (nigdy „pewne”) z pytaniem o ilość; „nieznane” tylko gdy nic nie pasuje. */
class NoisyPhraseTest {
    private val morph by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val index by lazy { UsdaTestData.index(IngredientRecognizer(morph)) }
    private val matcher by lazy { StrictIngredientMatcher(index = { index }, memory = null, adopt = { it.copy(id = it.name.hashCode().toLong() and 0xffff) }, savedLookup = { _, _ -> null }, exclusions = { emptyList() }) }
    private class SharedFake(val r: SharedResolver) : Kit.FakeCatalog(mutableListOf()) { override suspend fun resolveShared(phrase: String) = r.resolve(phrase) }

    private val phrases = listOf(
        "Coca-cola test jajka być może tak być może nie" to listOf("cola", "egg"),
        "no yyy chyba mleko" to listOf("mleko"),    // „mleko” = grupa typowych rekordów OFF (warianty 1,5% i 2% z rekordem), decyzja 76
        "jajka jajka jajka test" to listOf("egg"),
        "eee masło i jajka" to listOf("masło", "egg"),    // „masło” = rekord typowy OFF (decyzja 76); angielskie „butter” nadal z USDA
        "um maybe butter and eggs" to listOf("butter", "egg"),
        "test test cukier hmm" to listOf("sugar"),
        "yeah well rice please" to listOf("rice")
    )

    @Test fun `szum jest wycinany, powtorzenia scalane, wspolne slowa zostaja`() {
        assertEquals(listOf("Coca", "cola", "jajka"), NoisePhrase.words("Coca-cola test jajka być może tak być może nie"))
        assertEquals(listOf("jajka"), NoisePhrase.words("jajka jajka jajka test"))
        assertEquals(listOf("butter", "eggs"), NoisePhrase.words("um maybe butter and eggs"))
        assertTrue(NoisePhrase.hasNoise("no yyy chyba mleko")); assertTrue(!NoisePhrase.hasNoise("serek wiejski"))
    }

    @Test fun `czat - fraza z szumem daje do wyboru (nigdy pewne) ze znanymi rzeczownikami, nic nie jest dodane po cichu`() = runBlocking {
        for ((phrase, nouns) in phrases) {
            val catalog = SharedFake(matcher); val e = Kit.Env(catalog = catalog)
            val r = e.executor.execute(ToolCall.AddIngredient(phrase, Quantity()))
            assertTrue("$phrase → ${r::class.simpleName}: ${r.message}", r is ToolResult.Ambiguous)
            val names = (r as ToolResult.Ambiguous).candidates.map { it.name.lowercase() }
            for (n in nouns) assertTrue("$phrase: brak „$n” wśród ${names}", names.any { it.contains(n) })
            assertTrue("$phrase: nic nie wolno dodać bez wyboru", e.drafts.draft.ingredients.isEmpty())
            assertTrue(r.message.contains("wybierz") && r.message.contains("ilość"))
        }
    }

    @Test fun `czesciowa nazwa w trybie skladnikow zachowuje wybor po otwarciu szkicu`() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf())
        val resolver = StrictIngredientMatcher(index = { index }, memory = null, adopt = catalog::adopt, savedLookup = { _, _ -> null }, exclusions = { emptyList() })
        catalog.sharedFn = resolver::resolve
        val e = Kit.Env(catalog = catalog)
        val name = "toxic waste greensower candy"
        val result = e.executor.execute(ToolCall.AddIngredient(name, Quantity(grams = 12.0), localOnly = true))
        assertTrue(result.message, result is ToolResult.Ambiguous)
        val line = e.drafts.draft.ingredients.single()
        assertEquals(name, line.name)
        assertEquals(null, line.productId)
        val reopened = Kit.Env(catalog = e.catalog, drafts = e.drafts)
        reopened.executor.hydrateQueue()
        assertTrue(reopened.executor.queueState().options.getValue(name).isNotEmpty())
        reopened.executor.execute(ToolCall.PendingResolve(1, choice = 1, grams = null))
        assertTrue(e.drafts.draft.ingredients.single().productId != null)
        assertEquals(12.0, e.drafts.draft.ingredients.single().grams, 0.0)
    }

    @Test fun `czat - fraza bez zadnego znanego rzeczownika zostaje nieznana`() = runBlocking {
        val e = Kit.Env(catalog = SharedFake(matcher))
        val r = e.executor.execute(ToolCall.AddIngredient("yyy tajemniczy xyzzy blorp", Quantity(grams = 100.0)))
        assertTrue(r::class.simpleName + ": " + r.message, r is ToolResult.UnknownProduct)
    }

    @Test fun `import - to samo, do wyboru ze znanymi rzecownikami bez domyslnego albo nieznany`() = runBlocking {
        for ((phrase, nouns) in phrases) {
            val line = matcher.match(RecipeParser.ingredientOf(phrase, "100 g $phrase"))
            assertEquals("$phrase → ${line.status}", LineStatus.AMBIGUOUS, line.status)
            assertEquals(null, line.product)
            val names = line.candidates.map { it.name.lowercase() }
            assertTrue("$phrase: ${names}", nouns.any { n -> names.any { it.contains(n) } })
        }
        assertEquals(LineStatus.UNKNOWN, matcher.match(RecipeParser.ingredientOf("yyy tajemniczy xyzzy blorp", "100 g yyy tajemniczy xyzzy blorp")).status)
    }
}
