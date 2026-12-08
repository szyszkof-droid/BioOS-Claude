package com.bioos.domain.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lista Atlasu (3.2): filtr grupy i wyszukiwanie po polsku (bez znaków diakrytycznych, po nazwie i aliasie), zamienniki z katalogu. */
class AtlasListTest {
    @Test fun `bez filtra - caly katalog w kolejnosci katalogu`() {
        assertEquals(ExerciseCatalog.all.map { it.id }, AtlasList.catalog(null, "").map { it.id })
    }

    @Test fun `filtr grupy zostawia tylko cwiczenia tej grupy`() {
        val g = MuscleGroup.entries.first()
        val r = AtlasList.catalog(g, "")
        assertTrue(r.isNotEmpty()); assertTrue(r.all { it.group == g }); assertEquals(ExerciseCatalog.byGroup(g).map { it.id }, r.map { it.id })
    }

    @Test fun `wyszukiwanie po nazwie - wielkosc liter i polskie znaki nie maja znaczenia`() {
        val squat = ExerciseCatalog.get("squat_bb")!!
        assertTrue(AtlasList.catalog(null, "PRZYSIAD").any { it.id == "squat_bb" })
        assertTrue(AtlasList.catalog(null, "  przysiad ze sztanga ").any { it.id == squat.id })        // bez „ą”
        assertTrue("łydki bez ł", AtlasList.catalog(null, "lydki").isNotEmpty())
    }

    @Test fun `wyszukiwanie lacznie z filtrem grupy i brak wynikow`() {
        val squat = ExerciseCatalog.get("squat_bb")!!
        assertTrue(AtlasList.catalog(squat.group, "przysiad").any { it.id == squat.id })
        assertTrue("inna grupa nie ma przysiadu", AtlasList.catalog(MuscleGroup.entries.first { it != squat.group }, "przysiad ze sztangą").none { it.id == squat.id })
        assertEquals(emptyList<Exercise>(), AtlasList.catalog(null, "xyzxyz-brak"))
    }

    @Test fun `alias dawnej nazwy tez znajduje cwiczenie`() {
        val withAlias = ExerciseCatalog.all.first { it.aliases.isNotEmpty() }
        assertTrue(AtlasList.catalog(null, withAlias.aliases.first()).any { it.id == withAlias.id })
    }

    @Test fun `zamienniki - istniejace cwiczenia z katalogu, bez samego cwiczenia i bez duplikatow`() {
        ExerciseCatalog.all.forEach { e ->
            val alts = AtlasList.alternativesOf(e)
            assertFalse(e.id, alts.any { it.id == e.id }); assertEquals(alts.map { it.id }, alts.map { it.id }.distinct())
            assertTrue("zamiennik z tej samej grupy: ${e.id}", alts.all { it.group == e.group })
        }
        assertTrue(AtlasList.alternativesOf(ExerciseCatalog.get("squat_bb")!!).isNotEmpty())
    }

    @Test fun `fold - male litery bez diakrytykow`() { assertEquals("lydki zolw", AtlasList.fold("ŁYDKI Żółw")) }

    @Test fun `podtytul - grupa i sprzet`() {
        val e = ExerciseCatalog.get("bench_bb")!!; assertEquals("${e.group.label} · ${e.tier.label}", AtlasList.subtitle(e))
    }
}
