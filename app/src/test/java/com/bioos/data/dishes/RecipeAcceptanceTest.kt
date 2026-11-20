package com.bioos.data.dishes

import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.dishes.ExtraQuantity
import com.bioos.domain.dishes.PageText
import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.dishes.SourceCoverage
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test akceptacyjny importu na prawdziwym przepisie (skutecznie.tv „Bułki twarogowe z ziarnem”): tekst strony jako fikstura, atrapa modelu zwraca poprawną listę
 * albo listę z dodatkową ciecierzycą (której nie ma na stronie) — kontrola pokrycia w kodzie musi ją odrzucić, niezależnie od modelu.
 */
class RecipeAcceptanceTest {
    private val page: String = javaClass.getResource("/recipes/skutecznie_bulki.txt")!!.readText()

    private fun ing(name: String, text: String, optional: Boolean = false) =
        """{"nazwa":"$name","tekst":"${text.replace("\"", "\\\"")}","opcjonalny":$optional}"""

    private val lines = listOf(
        ing("twaróg", "250 g twarogu"),
        ing("jajka", "2 całe jajka"),
        ing("słonecznik lub mieszanka nasion", "2 łyżki słonecznika lub mieszanki nasion do pieczywa"),
        ing("czarny sezam", "1 łyżka czarnego sezamu (czasem biorę czarnuszkę)"),
        ing("sól", "1/2 łyżeczki soli"),
        ing("proszek do pieczenia", "1/2 łyżeczki proszku do pieczenia"),
        ing("zblendowane płatki owsiane lub kasza gryczana", "8-10 łyżek zblendowanych płatków owsianych lub kaszy gryczanej (w filmie: płatki owsiane górskie) +2-3 łyżki do podsypania przy formowaniu bułek"),
        ing("czarny sezam", "posypka na wierzch bułek np. czarny sezam (można pominąć)", optional = true)
    )
    private val steps = """"kroki":["Twaróg rozgnieć widelcem i dodaj jajka.","Dodaj nasiona, sól i proszek.","Dosyp partiami mąkę.","Piecz w 180 °C 25-40 minut."]"""
    private fun json(extra: List<String> = emptyList()) = """{"nazwa":"Bułki twarogowe z ziarnem (bez pszenicy)","porcje":6,"czas_min":45,"skladniki":[${(lines + extra).joinToString(",")}],$steps}"""

    private fun community(q: String): List<ProductData> {
        val f = com.bioos.domain.products.PolishText.fold(q)
        fun p(name: String, brand: String?, kcal: Double, code: String) = ProductData(0, name, brand, code, emptyList(), Nutrients100(kcal, 18.0, 4.0, 3.0), ProductSource.OFF, false)
        return when {
            "twar" in f -> listOf(p("Twaróg", "Polmlek", 119.0, "590001"), p("Twaróg", "Włoszczowa", 129.0, "590002"), p("Twaróg", null, 120.0, "590003"), p("Twaróg", "Stąd Takie Dobre", 121.0, "590004"), p("Twaróg", "KSM", 202.0, "590005"))
            "proszek" in f -> listOf(p("Proszek do pieczenia", "Dr. Oetker", 62.0, "590006"))
            else -> emptyList()
        }
    }

    private fun matcher(): ExecutorIngredientMatcher {
        val cat = Kit.FakeCatalog(mutableListOf(
            Kit.product(1, "Jajko kurze, całe, surowe", n = Kit.egg, piece = 58.0, aliases = listOf("jajko", "jajka", "jaja")),
            Kit.product(2, "Pestki słonecznika", n = Nutrients100(584.0, 21.0, 51.0, 20.0), aliases = listOf("słonecznik")),
            Kit.product(3, "Płatki owsiane, suche", n = Nutrients100(380.0, 13.0, 7.0, 68.0), aliases = listOf("płatki owsiane")),
            Kit.product(4, "Sól kuchenna", n = Nutrients100(0.0, 0.0, 0.0, 0.0), aliases = listOf("sól")),
            Kit.product(5, "Kasza gryczana prażona, sucha", n = Nutrients100(346.0, 12.0, 3.0, 71.0), aliases = listOf("kasza gryczana")),
            Kit.product(6, "Nasiona sezamu, suche", n = Nutrients100(573.0, 18.0, 50.0, 23.0), aliases = listOf("sezam"))
        ))
        cat.communityCountValue = 10
        cat.communityFn = { q -> community(q) }
        return ExecutorIngredientMatcher({ val e = Kit.Env(cat); com.bioos.domain.kitchen.DefaultKitchenToolExecutor(e.catalog, e.drafts, e.writer, e.diary, medianOfSameName = true, exclusions = { emptyList() }) to e.drafts }, { cat.all() }, adopt = { cat.adopt(it) }, siblings = { cat.searchCommunity(it) })
    }

    private fun import(modelJson: String): RecipeImportResult = runBlocking {
        RecipeImportService(KitchenLlm { _, _ -> Result.success(modelJson) }, matcher()).structure(page)
    }

    private fun draft(r: RecipeImportResult) = (r as RecipeImportResult.Draft).draft

    @Test fun `poprawna lista modelu - wszystkie skladniki maja fragment zrodlowy, nic nie odrzucono`() {
        val d = draft(import(json()))
        assertTrue(d.rejected.isEmpty())
        assertEquals(9, d.lines.size)                                         // 8 linii + osobna pozycja „do podsypania”
        val pageLines = page.lines().map { it.trim() }
        d.lines.forEach { l -> assertNotNull("brak fragmentu przy ${l.parsedName}", l.source); assertTrue(pageLines.any { it.contains(l.source!!.trim('…').trim()) }) }
        assertFalse(d.lines.any { it.parsedName.contains("ciecier", true) })
    }

    @Test fun `ciecierzyca spoza tekstu zostaje odrzucona z komunikatem, reszta bez zmian`() {
        val chickpeas = ing("ciecierzyca ugotowana", "200 g ciecierzycy")
        val d = draft(import(json(listOf(chickpeas))))
        assertEquals(1, d.rejected.size)
        assertEquals("odrzucono: nie ma w tekście: ciecierzyca ugotowana", d.rejected.single().message)
        assertEquals(9, d.lines.size)
        assertFalse(d.lines.any { it.parsedName.contains("ciecier", true) })
        assertEquals(draft(import(json())).lines.map { it.parsedName }, d.lines.map { it.parsedName })
    }

    @Test fun `liczba niezgodna z tekstem tez jest odrzucana`() {
        val wrong = json().replace("250 g twarogu", "300 g twarogu")
        val d = draft(import(wrong))
        assertEquals(listOf("odrzucono: nie ma w tekście: twaróg"), d.rejected.map { it.message })
        assertFalse(d.lines.any { it.parsedName.contains("twar", true) })
    }

    @Test fun `twarog - wariant srodkowy wybrany, pozostale do zamiany, nic nie zgubione`() {
        val tw = draft(import(json())).lines.first { it.parsedName == "twaróg" }
        assertEquals(250.0, tw.grams!!, 1e-9)
        assertNotNull(tw.product)
        assertEquals(121.0, tw.product!!.nutrients.kcal, 1e-9)                // mediana z 119/120/121/129/202
        assertEquals(4, tw.variants.size)
        assertTrue(tw.note!!.contains("środkowy"))
    }

    @Test fun `dwie ilosci w linii - pozycja do podsypania jest osobna i opcjonalna`() {
        val l = draft(import(json())).lines
        val extra = l.single { it.parsedName.contains("do podsypania") }
        assertTrue(extra.optional)
        assertNotNull(extra.source)
        val main = l.first { it.parsedName.startsWith("zblendowane płatki owsiane") && !it.parsedName.contains("podsypania") }
        assertFalse(main.optional)
        assertEquals("kasza gryczana", main.alternatives.single().parsedName)
        assertNotNull(main.alternatives.single().product)
    }

    @Test fun `alternatywa bez produktu nie znika po cichu`() {
        val sun = draft(import(json())).lines.first { it.parsedName.startsWith("słonecznik") }
        assertEquals(1, sun.alternatives.size)
        assertEquals("mieszanka nasion", sun.alternatives.single().parsedName)
        assertNull(sun.alternatives.single().product)                         // brak w bazie, ale pozycja jest widoczna
    }

    @Test fun `skladnik bez dopasowania nie ginie - nie znaleziono albo do wyboru`() {
        val l = draft(import(json())).lines
        assertTrue(l.any { it.parsedName.startsWith("posypka") || it.parsedName == "czarny sezam" })
        assertTrue(l.none { it.product == null && it.status.label.isEmpty() })
    }

    @Test fun `posypka z „mozna pominac” jest opcjonalna`() {
        val l = draft(import(json())).lines.last()
        assertTrue(l.optional)
    }

    @Test fun `wynik modelu bez zadnego skladnika z tekstu to porazka a nie pusty przepis`() {
        val onlyFake = """{"nazwa":"Cos","skladniki":[${ing("ciecierzyca", "200 g ciecierzycy")}],$steps}"""
        assertTrue(import(onlyFake) is RecipeImportResult.Failed)
    }

    @Test fun `ekstrakcja strony odcina ogon i szum`() {
        val t = PageText.trimBoilerplate(page)
        assertTrue(t.contains("250 g twarogu"))
        listOf("POSTAW MI KAWĘ", "Wyślij link", "Zobacz też", "by MaGda", "15 komentarzy", "on 5 grudnia").forEach { assertFalse("zostało: $it", t.contains(it)) }
    }

    @Test fun `ExtraQuantity - tylko plus z iloscia i celem do-cos`() {
        val s = ExtraQuantity.split("8-10 łyżek mąki +2-3 łyżki do podsypania przy formowaniu")!!
        assertEquals("8-10 łyżek mąki", s.main); assertEquals("2-3 łyżki do podsypania przy formowaniu", s.extra); assertEquals("do podsypania", s.role)
        assertNull(ExtraQuantity.split("2 jajka + 1 żółtko"))
        assertNull(ExtraQuantity.split("250 g twarogu"))
    }

    @Test fun `RecipeParser dzieli linie z dwiema ilosciami tak samo jak import z JSON-LD`() {
        val parsed = RecipeParser.ingredientsOf("8-10 łyżek mąki +2-3 łyżki do podsypania")
        assertEquals(2, parsed.size)
        assertTrue(parsed[1].optional); assertEquals("do podsypania", parsed[1].role); assertEquals("8-10 łyżek mąki", parsed[0].text)
    }

    @Test fun `pokrycie - nazwa bez odmiany i skrocona linia nadal pasuja, wymyslona nie`() {
        val ok = (RecipeParser.parse(json()) as RecipeParse.Ok).recipe.ingredients
        assertEquals(ok.size, SourceCoverage.check(page, ok).kept.size)
        val fake = (RecipeParser.parse(json(listOf(ing("kurkuma", "1 łyżeczka kurkumy")))) as RecipeParse.Ok).recipe.ingredients
        assertEquals(listOf("kurkuma"), SourceCoverage.check(page, fake).rejected.map { it.name })
    }

    @Test fun `sol i pieprz w jednej linii to dwa skladniki, a maka przesiana nie`() {
        val two = (com.bioos.domain.dishes.RecipeParser.parse("{\"nazwa\":\"Test\",\"skladniki\":[{\"nazwa\":\"sól i pieprz\",\"tekst\":\"sól, pieprz\"}],\"kroki\":[\"a\"]}") as RecipeParse.Ok).recipe.ingredients
        assertEquals(listOf("sól", "pieprz"), two.map { it.name })
        assertEquals(listOf("sól", "pieprz"), com.bioos.domain.dishes.RecipeParser.ingredientsOf("sól, pieprz").map { it.name })
        assertEquals(listOf("sól"), com.bioos.domain.dishes.RecipeParser.ingredientsOf("sól").map { it.name })
        assertNull(com.bioos.domain.dishes.Companions.parts("mąka, przesiana"))
        assertNull(com.bioos.domain.dishes.Companions.parts("2 jajka, mąka"))
        assertNull(com.bioos.domain.dishes.Companions.parts("masło lub olej"))
    }
}
