package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer

/**
 * AUDYT ALIASÓW (zgłoszenie z telefonu: „twaróg” → USDA „Cheese, cream” przez alias „serek twarogowy”): alias nie może łączyć RÓŻNYCH produktów. Reguły rodzin w `tools/lexicon/alias_families.tsv`
 * (te same co w walidatorze `tools/build_ingredient_dict.py`): twaróg ≠ serek śmietankowy, jogurt ≠ kefir, masło ≠ margaryna, mleko ≠ napój roślinny, śmietana ≠ serek śmietankowy.
 * Sprawdzane są OBA źródła aliasów bazy startowej: ręczny słownik `UsdaNameMap` i zbudowany słownik `ingredient_dict.tsv`. Kolizje (ten sam alias → różne pozycje) są wypisywane do raportu.
 */
class AliasFamilyTest {
    private class Family(val alias: Regex, val need: Regex, val forbid: Regex?)
    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('ł', 'l')
    private val families: List<Family> by lazy {
        File("../tools/lexicon/alias_families.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }.map { l ->
            val c = l.split('\t'); Family(Regex(c[0]), Regex(c[1]), c.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { Regex(it) })
        }
    }

    private fun problem(alias: String, desc: String): String? {
        val a = fold(alias); val d = fold(desc)
        for (f in families) if (f.alias.containsMatchIn(a)) {
            if (!f.need.containsMatchIn(d)) return "alias „$alias” (rodzina ${f.alias.pattern}) a opis „$desc” bez ${f.need.pattern}"
            if (f.forbid?.containsMatchIn(d) == true) return "alias „$alias” (rodzina ${f.alias.pattern}) a opis „$desc” z zabronionym ${f.forbid.pattern}"
        }
        return null
    }

    private val dictRows: List<Triple<List<String>, List<String>, String>> by lazy {
        File("src/main/assets/ingredient_dict.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }.map { l ->
            val c = l.split('\t'); Triple(c[1].split('|').filter { it.isNotBlank() }, c[2].split('|').filter { it.isNotBlank() }, c[3])
        }
    }

    @Test fun `ukryty slownik nazw bazy startowej nie laczy roznych produktow jednym aliasem`() {
        val bad = UsdaNameMap.rules.flatMap { r -> (listOf(r.name) + r.aliases).mapNotNull { problem(it, r.description) } }
        assertTrue("alias łączy różne produkty (UsdaNameMap): $bad", bad.isEmpty())
    }

    @Test fun `zbudowany slownik skladnikow nie laczy roznych produktow jednym aliasem`() {
        val bad = dictRows.flatMap { (pl, en, desc) -> (pl + en).mapNotNull { problem(it, desc) } }
        assertTrue("alias łączy różne produkty (ingredient_dict.tsv): ${bad.take(10)}", bad.isEmpty())
    }

    @Test fun `twarog nie prowadzi do serka smietankowego w zadnym zrodle aliasow`() {
        val forbidden = listOf("serek twarogowy", "serek kremowy")
        val inMap = UsdaNameMap.rules.filter { it.description.startsWith("Cheese, cream") }.flatMap { it.aliases + it.name }
        val inDict = dictRows.filter { it.third.startsWith("Cheese, cream") }.flatMap { it.first + it.second }
        for (a in forbidden) { assertFalse("$a w UsdaNameMap", inMap.any { fold(it) == fold(a) }); assertFalse("$a w słowniku", inDict.any { fold(it) == fold(a) }) }
        // sama reguła: dawny alias byłby odrzucony
        assertNotNull(problem("serek twarogowy", "Cheese, cream")); assertNull(problem("serek śmietankowy", "Cheese, cream")); assertNull(problem("twaróg", "Cheese, cottage, creamed, large or small curd"))
    }

    @Test fun `reguly rodzin - jogurt, kefir, maslo, margaryna, mleko, napoj, smietana`() {
        assertNotNull(problem("jogurt naturalny", "Milk, whole")); assertNull(problem("jogurt naturalny", "Yogurt, plain, whole milk"))
        assertNotNull(problem("kefir", "Yogurt, plain")); assertNull(problem("kefir", "Milk, cultured, lowfat"))
        assertNotNull(problem("masło", "Margarine, regular")); assertNull(problem("masło", "Butter, salted")); assertNull(problem("masło orzechowe", "Peanut butter, smooth style"))
        assertNotNull(problem("margaryna", "Butter, salted")); assertNull(problem("margaryna", "Margarine, regular, 80% fat"))
        assertNotNull(problem("mleko", "Soymilk, original")); assertNotNull(problem("mleko", "Beverages, almond milk, unsweetened")); assertNull(problem("mleko", "Milk, whole, 3.25% milkfat"))
        assertNull(problem("mleko sojowe", "Soymilk, original")); assertNotNull(problem("napój owsiany", "Milk, whole")); assertNull(problem("napój migdałowy", "Beverages, almond milk, unsweetened"))
        assertNotNull(problem("śmietana", "Cheese, cream")); assertNull(problem("śmietana", "Cream, sour, cultured"))
    }

    @Test fun `kolizje aliasow miedzy roznymi pozycjami - raport`() {
        val byAlias = HashMap<String, MutableSet<String>>()
        for (r in UsdaNameMap.rules) for (a in r.aliases + r.name) byAlias.getOrPut(fold(a)) { LinkedHashSet() } += r.description
        for ((pl, en, d) in dictRows) for (a in pl + en) byAlias.getOrPut(fold(a)) { LinkedHashSet() } += d
        val collisions = byAlias.filter { it.value.size > 1 }
        println("KOLIZJE ALIASÓW (ten sam alias → różne pozycje USDA): ${collisions.size}")
        collisions.entries.sortedBy { it.key }.forEach { println("  „${it.key}” → ${it.value.joinToString(" | ")}") }
        // kolizje wolno zostawić tylko wewnątrz jednej rodziny (np. dwa warianty tłuszczu tego samego produktu), nigdy między rodzinami
        val crossFamily = collisions.filter { (alias, descs) -> descs.map { d -> families.firstOrNull { it.need.containsMatchIn(fold(d)) }?.alias?.pattern }.toSet().size > 1 && families.any { it.alias.containsMatchIn(alias) } }
        assertEquals("alias wspólny dla pozycji z RÓŻNYCH rodzin: ${crossFamily.keys}", 0, crossFamily.size)
    }
}
