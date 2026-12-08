package com.bioos.domain.products

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.ToolCall
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** „2 jajka pieczone” → „Pieczony bekon, sałata, jajko” (430 g): fraza z jednym składnikiem nie dopasowuje złożonego dania z innymi składnikami (czat i import). */
class CompositeGuardTest {
    private var id = 1L
    private fun off(name: String, brand: String? = null) = ProductData(id = id++, name = name, brand = brand, barcode = "59$id", nutrients = Nutrients100(262.0, 12.0, 20.0, 5.0), source = ProductSource.OFF, confirmed = false)
    private val morph: PolishMorphology by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }

    private val dishes = listOf(
        "jajka pieczone" to off("Pieczony bekon, sałata, jajko"),
        "jajka smażone" to off("Jajka smażone z szynką i serem"),
        "ziemniaki pieczone" to off("Ziemniaki pieczone z rozmarynem, czosnkiem, olejem"),
        "kurczak pieczony" to off("Kurczak pieczony z ziemniakami i surówką")
    )

    @Test fun `zlozone danie nie pasuje do frazy z jednym skladnikiem`() {
        for ((q, p) in dishes) assertTrue("«$q» vs «${p.name}»", CompositeGuard.isComposite(q, p))
    }

    @Test fun `zwykle warianty tego samego produktu nie sa zlozone`() {
        val ok = listOf("jajka" to off("Jajka świeże kl. M"), "serek wiejski" to off("Serek wiejski lekki", "Piątnica"), "mleko" to off("Mleko UHT 2% tłuszczu"), "chleb" to off("Chleb pszenny z ziarnami"),
            "jogurt naturalny" to off("Jogurt naturalny bieluch", "Bieluch"), "ziemniaki gotowane" to off("Ziemniaki gotowane"), "kurczak" to off("Kurczak pierś, świeża"))
        for ((q, p) in ok) assertFalse("«$q» vs «${p.name}»", CompositeGuard.isComposite(q, p))
        // własny produkt użytkownika i dłuższe zapytanie (danie) nie podlegają regule
        assertFalse(CompositeGuard.isComposite("jajka pieczone", off("Pieczony bekon, sałata, jajko").copy(source = ProductSource.OWN)))
        assertFalse(CompositeGuard.isComposite("pieczony bekon sałata jajko", off("Pieczony bekon, sałata, jajko")))
    }

    @Test fun `AutoPick - zlozone danie odpada, zostaje zwykly produkt`() {
        for ((q, p) in dishes) assertEquals("«$q»", Pick.None, AutoPick.best(q, listOf(p)))
        val plain = off("Jajka pieczone")
        assertEquals(Pick.One(plain), AutoPick.best("jajka pieczone", listOf(dishes[0].second, plain)))
    }

    @Test fun `czat - 2 jajka pieczone nie dodaje zlozonego dania z bazy PL`() = runBlocking {
        val e = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf()))
        val composite = dishes[0].second
        e.catalog.communityFn = { listOf(composite) }
        val r = e.executor.execute(ToolCall.AddIngredient("jajka pieczone", Quantity(pieces = 2.0)))
        assertTrue("w szkicu nie ma złożonego dania: ${e.drafts.draft.ingredients}", e.drafts.draft.ingredients.none { it.name.contains("bekon", true) || it.productId == composite.id })
        println("czat: ${r::class.simpleName} ${r.message}")
    }

    @Test fun `import - rozpoznawacz nie oferuje zlozonych dan dla fraz z jednym skladnikiem`() = runBlocking {
        val comp = dishes.map { it.second }
        val ix = IngredientRecognizer(morph).index(comp + off("Jajko", "Mlekovita"), emptyMap())
        val m = StrictIngredientMatcher(index = { ix }, memory = null, adopt = { it }, savedLookup = { _, _ -> null }, exclusions = { emptyList() })
        for ((q, p) in dishes) {
            val r = m.resolve(q)
            val names = when (r) { is SharedResolution.Sure -> listOf(r.product.name); is SharedResolution.Choose -> r.options.map { it.name }; else -> emptyList() }
            // złożone danie może się pojawić WYŁĄCZNIE jako opcja „do wyboru” z oznaczeniem (nigdy jako pewne)
            if (r is SharedResolution.Sure) assertFalse("«$q» pewne → ${r.product.name}", r.product.name == p.name)
            // złożone danie nie jest JEDYNĄ opcją: wolno je pokazać tylko obok zwykłego kandydata i z oznaczeniem
            if (p.name in names) {
                val ch = r as SharedResolution.Choose
                assertTrue("«$q»: opcja złożona bez oznaczenia", ch.note?.contains(StrictIngredientMatcher.COMPOSITE_NOTE) == true)
                assertTrue("«$q»: złożone danie jako jedyna opcja", ch.options.any { o -> o.name !in dishes.map { d -> d.second.name } })
            }
        }
    }
}
