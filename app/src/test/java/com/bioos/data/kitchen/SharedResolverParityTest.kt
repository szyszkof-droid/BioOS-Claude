package com.bioos.data.kitchen

import com.bioos.data.dishes.LineStatus
import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** JEDEN rozstrzygacz: te same frazy dają ten sam produkt / ten sam zbiór opcji w czacie Kuchni i w imporcie przepisu (słownik nadrzędny w obu ścieżkach). */
class SharedResolverParityTest {
    private val morph by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val index by lazy { UsdaTestData.index(IngredientRecognizer(morph)) }

    private class SharedFake(val resolver: SharedResolver) : Kit.FakeCatalog(mutableListOf()) {
        override suspend fun resolveShared(phrase: String) = resolver.resolve(phrase)
    }

    private val phrases = listOf(
        // PL
        "pieprz czarny", "pieprz", "masło", "masło niesolone", "twaróg", "śmietana 18%", "mąka żytnia", "kefir", "jajka", "ryż", "cebula", "ciecierzyca w puszce", "pomidory z puszki",
        "twarogu", "serek wiejski", "ser żółty", "śmietana", "mleko", "twaróg półtłusty", "jogurt naturalny", "cukier", "sól", "olej roślinny", "bulion jarzynowy", "mascarpone", "ricotta", "skrobia ziemniaczana", "drożdże", "boczek wieprzowy", "żeberka wołowe", "mąka migdałowa",
        "czosnek", "marchew", "ziemniaki", "ser żółty cheddar", "jogurt grecki", "mąka orkiszowa", "kasza gryczana", "jarmuż", "liście bazylii", "listek laurowy", "cynamon", "ogórek szklarniowy",
        // EN
        "butter", "eggs", "black pepper", "rice", "olive oil", "canned tomatoes", "kale", "chickpeas", "cream cheese", "sugar", "cayenne powder", "fresh thyme sprigs", "jalapeño peppers"
    )

    @Test fun `czat i import daja ten sam wynik dla fraz PL i EN (w tym z zrzutów z telefonu)`() = runBlocking {
        val fake = SharedFake { throw IllegalStateException("podmieniane niżej") }
        val adopted = HashMap<String, com.bioos.domain.products.ProductData>()
        val matcher = StrictIngredientMatcher(
            index = { index }, memory = null,
            adopt = { p -> adopted.getOrPut(p.name) { fake.adopt(p.copy(source = p.source)) ?: p }.also { } },
            savedLookup = { _, _ -> null }, exclusions = { emptyList() }
        )
        val catalog = SharedFake(matcher)
        var compared = 0; val diffs = ArrayList<String>()
        for (phrase in phrases) {
            val imp = matcher.match(RecipeParser.ingredientOf(phrase, "100 g $phrase"))
            val e = Kit.Env(catalog = catalog)
            val chat = e.executor.execute(ToolCall.AddIngredient(phrase, Quantity(grams = 100.0)))
            val impNames = (imp.product?.name?.let { listOf(it) } ?: imp.candidates.map { it.name }).map { it.lowercase() }.toSet()
            when (imp.status) {
                LineStatus.MATCHED, LineStatus.APPROX, LineStatus.UNCONFIRMED -> {
                    val chatName = e.drafts.draft.ingredients.firstOrNull()?.name?.lowercase()
                    if (chat !is ToolResult.Ok || chatName !in impNames) diffs += "$phrase: import=PEWNE ${impNames} czat=${chat::class.simpleName} $chatName"
                }
                LineStatus.AMBIGUOUS -> {
                    val chatNames = ((chat as? ToolResult.Ambiguous)?.candidates ?: emptyList()).map { it.name.lowercase() }.toSet()
                    if (chatNames != impNames) diffs += "$phrase: import=DO_WYBORU $impNames czat=${chat::class.simpleName} $chatNames"
                }
                else -> if (chat is ToolResult.Ok && e.catalog.products.isEmpty()) diffs += "$phrase: import=${imp.status} czat=Ok"
            }
            compared++
        }
        println("PARYTET: porównano $compared fraz, rozbieżności: ${diffs.size}"); diffs.forEach { println("  ROZBIEŻNOŚĆ $it") }
        assertTrue("min. 40 fraz", compared >= 40)
        assertEquals("czat i import rozjechały się: $diffs", 0, diffs.size)
    }

    @Test fun `pieprz w czacie pochodzi ze slownika (czarny, bialy, cayenne do wyboru), nigdy z produktu bazy PL`() = runBlocking {
        val matcher = StrictIngredientMatcher(index = { index }, memory = null, adopt = { it.copy(id = 99) }, savedLookup = { _, _ -> null }, exclusions = { emptyList() })
        val r = matcher.resolve("pieprz")
        assertTrue(r.toString(), r is SharedResolution.Sure && r.isDefault && r.product.name.contains("black", true))   // jawny wpis domyślny przyprawy, z „!”
        assertTrue(matcher.resolve("pieprz czarny") is SharedResolution.Sure)
    }

    /** Błąd z telefonu: „2 jajka i 100 g twarogu” → „Cheese, cream” (alias „serek twarogowy” przy USDA serku śmietankowym). Produkty referencyjne (USDA) są w bazie użytkownika, ale czat NIE szuka ich po własnych aliasach — tylko rozstrzygacz. */
    @Test fun `twarog w czacie nigdy nie prowadzi do serka smietankowego, nawet gdy produkt z takim aliasem jest w bazie`() = runBlocking {
        fun starter(id: Long, name: String, vararg aliases: String) = Kit.product(id, name, n = Kit.cottage, aliases = aliases.toList()).copy(source = com.bioos.domain.products.ProductSource.USDA)
        val matcher = StrictIngredientMatcher(index = { index }, memory = null, adopt = { p -> p.copy(id = if (p.id == 0L) 900L + (p.name.hashCode() and 0xFF) else p.id) }, savedLookup = { _, _ -> null }, exclusions = { emptyList() })
        val products = mutableListOf(
            starter(186, "Cheese, cream", "serek śmietankowy", "serek kremowy", "serek twarogowy", "cream cheese", "serek do smarowania"),   // stary, błędny zestaw aliasów (jak w bazie na telefonie)
            starter(139, "Egg, whole, raw, fresh", "jajko", "jajka")
        )
        for (phrase in listOf("twaróg", "twarogu", "twaróg półtłusty", "serek wiejski")) {
            val e = Kit.Env(catalog = SharedFake(matcher).also { it.products.addAll(products) })
            val r = e.executor.execute(ToolCall.AddIngredient(phrase, Quantity(grams = 100.0)))
            assertTrue("„$phrase” → ${r::class.simpleName}: ${r.message}", e.drafts.draft.ingredients.none { it.name.contains("cream", ignoreCase = true) })
            assertTrue("„$phrase”: rozstrzygacz, nie alias (wynik ${r::class.simpleName})", r !is ToolResult.Ok || e.drafts.draft.ingredients.single().name != "Cheese, cream")
        }
        // „twaróg” bez tłuszczu = do wyboru albo brak danych (decyzja 76)
        val e = Kit.Env(catalog = SharedFake(matcher).also { it.products.addAll(products) })
        val r = e.executor.execute(ToolCall.AddIngredient("twaróg", Quantity(grams = 100.0)))
        assertTrue(r.toString(), r is ToolResult.Ambiguous || r is ToolResult.Rejected || r is ToolResult.UnknownProduct || (r is ToolResult.Ok && e.drafts.draft.ingredients.single().name.contains("twar", true)))
    }

    @Test fun `jajka dalej dodaja sie przez rozstrzygacz, takze gdy w bazie jest produkt referencyjny`() = runBlocking {
        val matcher = StrictIngredientMatcher(index = { index }, memory = null, adopt = { p -> p.copy(id = if (p.id == 0L) 901L else p.id) }, savedLookup = { _, _ -> null }, exclusions = { emptyList() })
        val egg = Kit.product(139, "Egg, whole, raw, fresh", n = Kit.egg, aliases = listOf("jajko", "jajka"), piece = 50.0).copy(source = com.bioos.domain.products.ProductSource.USDA)
        val e = Kit.Env(catalog = SharedFake(matcher).also { it.products.add(egg) })
        val r = e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0)))
        assertTrue(r.toString(), r is ToolResult.Ok); assertTrue(e.drafts.draft.ingredients.single().name.contains("Egg", true))
    }
}
