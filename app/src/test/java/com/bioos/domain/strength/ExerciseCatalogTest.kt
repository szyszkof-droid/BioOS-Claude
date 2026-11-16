package com.bioos.domain.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseCatalogTest {

    @Test fun `id sa unikalne i niepuste`() {
        val ids = ExerciseCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() && it == it.lowercase() && ' ' !in it })
    }

    @Test fun `zakresy powtorzen i przerwy wynikaja z typu cwiczenia`() {
        for (e in ExerciseCatalog.all) {
            if (e.type == ExerciseType.COMPOUND) {
                assertEquals(e.id, RepRange(6, 12), e.repRange)
                assertEquals(e.id, 120..180, e.restSeconds)
            } else {
                assertEquals(e.id, RepRange(8, 15), e.repRange)
                assertEquals(e.id, 60..90, e.restSeconds)
            }
        }
    }

    @Test fun `skok ciezaru - 2,5 kg gora i 5 kg dol`() {
        assertEquals(2.5f, ExerciseCatalog.get("bench_bb")!!.loadStepKg)
        assertEquals(2.5f, ExerciseCatalog.get("curl_db")!!.loadStepKg)
        assertEquals(5f, ExerciseCatalog.get("squat_bb")!!.loadStepKg)
        assertEquals(5f, ExerciseCatalog.get("hip_thrust")!!.loadStepKg)
        assertEquals(5f, ExerciseCatalog.get("rdl_bb")!!.loadStepKg)
    }

    @Test fun `zamienniki istnieja, nie wskazuja na siebie i sa z tej samej grupy`() {
        for (e in ExerciseCatalog.all) {
            assertTrue("${e.id}: brak zamienników", e.alternatives.isNotEmpty())
            for (a in e.alternatives) {
                val alt = ExerciseCatalog.get(a)
                assertNotNull("${e.id} → nieznany zamiennik $a", alt)
                assertTrue("${e.id} → $a to to samo ćwiczenie", a != e.id)
                assertEquals("${e.id} → $a: inna grupa", e.group, alt!!.group)
            }
        }
    }

    @Test fun `kazde cwiczenie ma 3 wskazowki, kroki, powiazanie z free-exercise-db i brak obietnic zdrowotnych`() {
        for (e in ExerciseCatalog.all) {
            assertEquals(e.id, 3, e.cues.size)
            assertTrue(e.id, e.steps.size >= 2)
            assertTrue(e.id, e.freeDbNames.isNotEmpty())
            assertTrue(e.id, e.musclesText.isNotBlank() && e.videoQuery.isNotBlank())
            val all = (e.cues + e.steps).joinToString(" ").lowercase()
            assertFalse("${e.id}: obietnica zdrowotna", "ochrona serca" in all || "0% przeciążenia" in all || "ochrona kolan" in all)
        }
    }

    @Test fun `kazda grupa ma cwiczenia na kazdym poziomie sprzetu`() {
        for (g in MuscleGroup.entries) for (tier in EquipmentTier.entries) {
            assertTrue("$g/$tier", ExerciseCatalog.available(tier).any { it.group == g })
        }
    }

    @Test fun `dostepnosc zalezy od sprzetu i od ograniczen stawow`() {
        val home = ExerciseCatalog.available(EquipmentTier.HOME).map { it.id }.toSet()
        assertTrue("pushup" in home && "bench_bb" !in home)
        val gymNoKnee = ExerciseCatalog.available(EquipmentTier.GYM, setOf(Joint.KNEE)).map { it.id }.toSet()
        assertTrue("squat_bb" !in gymNoKnee && "leg_press" !in gymNoKnee && "hip_thrust" in gymNoKnee)
    }

    // ---------- mapowanie nazw na ID ----------

    @Test fun `dawne nazwy z historii serii mapuja sie na ID`() {
        val legacy = mapOf(
            "Wyciskanie hantli na ławce" to "bench_db",
            "Wyciskanie sztangi leżąc" to "bench_bb",
            "Wyciskanie hantli skos dodatni" to "incline_db",
            "Rozpiętki na maszynie (Butterfly)" to "chest_fly_machine",
            "Pompki na poręczach (Dipy)" to "dips",
            "Wiosłowanie sztangą w opadzie" to "row_bb",
            "Wiosłowanie hantlem jednorącz" to "row_db",
            "Ściąganie drążka wyciągu górnego" to "lat_pulldown",
            "Przyciąganie linki wyciągu dolnego" to "cable_row",
            "Podciąganie na drążku" to "pullup",
            "Martwy ciąg rumuński (RDL)" to "rdl_bb",
            "Hip Thrust ze sztangą (Biodra)" to "hip_thrust",
            "Uginanie nóg leżąc (Dwugłowe)" to "leg_curl",
            "Wznosy tułowia na ławce rzymskiej" to "back_extension",
            "Box Squat płytki do ławki (Bezpieczne kolana)" to "box_squat",
            "Odwodzenie nóg na maszynie (Pośladki)" to "hip_abduction",
            "Wspięcia na palce (Łydki)" to "calf_raise",
            "Wyciskanie żołnierskie (OHP)" to "ohp_bb",
            "Wyciskanie hantli siedząc" to "ohp_db",
            "Wznosy hantli bokiem" to "lateral_raise",
            "Odwrotne rozpiętki / Face Pull" to "face_pull",
            "Uginanie ramion ze sztangą/hantlami" to "curl_db",
            "Uginanie młotkowe" to "hammer_curl",
            "Prostowanie ramion na wyciągu (Triceps)" to "triceps_pushdown",
            "Wyciskanie francuskie" to "skullcrusher",
            "Allahy / Spięcia brzucha" to "cable_crunch",
            "Przysiad ze sztangą" to "squat_bb"
        )
        for ((name, id) in legacy) assertEquals(name, id, ExerciseCatalog.resolve(name)?.id)
    }

    @Test fun `dopasowanie jest po calej nazwie bez rozrozniania wielkosci liter i nigdy po podciagu`() {
        assertEquals("bench_bb", ExerciseCatalog.resolve("  wyciskanie SZTANGI leżąc ")?.id)
        assertNull(ExerciseCatalog.resolve("Wyciskanie")) // podciąg nie wystarcza
        assertNull(ExerciseCatalog.resolve("siedząc"))    // dawna pułapka: łapało wszystko z „siedząc”
        assertNull(ExerciseCatalog.resolve("brzuch"))
        assertNull(ExerciseCatalog.resolve("Moje własne ćwiczenie"))
    }

    @Test fun `aliasy nie koliduja miedzy cwiczeniami`() {
        val seen = mutableMapOf<String, String>()
        for ((name, id) in ExerciseCatalog.legacyNameToId()) {
            val key = NameNorm.of(name)
            val prev = seen.put(key, id)
            assertTrue("alias '$name' wskazuje i $prev, i $id", prev == null || prev == id)
        }
    }

    // ---------- ograniczenia z profilu ----------

    @Test fun `rozpoznawanie ograniczen z tekstu kontuzji`() {
        assertEquals(setOf(Joint.KNEE), InjuryFlags.parse("Bolą mnie kolana po biegu"))
        assertEquals(setOf(Joint.SHOULDER, Joint.ELBOW), InjuryFlags.parse("bark prawy, łokieć tenisisty"))
        assertEquals(setOf(Joint.LOWER_BACK), InjuryFlags.parse("dyskopatia lędźwiowa"))
        assertEquals(setOf(Joint.WRIST), InjuryFlags.parse("Nadgarstek lewy"))
        assertEquals(emptySet<Joint>(), InjuryFlags.parse(""))
        assertEquals(emptySet<Joint>(), InjuryFlags.parse("brak"))
    }
}
