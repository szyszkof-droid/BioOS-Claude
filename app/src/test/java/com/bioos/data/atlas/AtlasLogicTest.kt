package com.bioos.data.atlas

import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ExerciseRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AtlasLogicTest {

    private fun entry(id: String, name: String, muscle: String = "chest") =
        FreeDbExerciseEntry(id, name, muscle, "barbell", listOf("$id/0.jpg", "$id/1.jpg"), emptyList())

    private val db = listOf(
        entry("Barbell_Bench_Press_-_Medium_Grip", "Barbell Bench Press - Medium Grip"),
        entry("Incline_Dumbbell_Press", "Incline Dumbbell Press"),
        entry("Dumbbell_Bench_Press", "Dumbbell Bench Press"),
        entry("Dumbbell_Flyes", "Dumbbell Flyes")
    )

    @Test fun `dopasowanie po nazwie z katalogu - dokladne wygrywa z podciagiem`() {
        // „Dumbbell Bench Press” jest podciągiem... ale wygrywa dokładna nazwa
        assertEquals("Dumbbell_Bench_Press", AtlasLogic.matchFreeDb(listOf("Dumbbell Bench Press"), db)?.id)
        assertEquals("Barbell_Bench_Press_-_Medium_Grip", AtlasLogic.matchFreeDb(ExerciseCatalog.get("bench_bb")!!.freeDbNames, db)?.id)
    }

    @Test fun `kolejnosc nazw w katalogu ma znaczenie, brak dopasowania daje null`() {
        assertEquals("Dumbbell_Flyes", AtlasLogic.matchFreeDb(listOf("Butterfly", "Dumbbell Flyes"), db)?.id)
        assertNull(AtlasLogic.matchFreeDb(listOf("Nonexistent Exercise"), db))
        assertNull(AtlasLogic.matchFreeDb(listOf("Anything"), emptyList()))
    }

    @Test fun `ostatnia deska ratunku - fraza zawarta w nazwie z bazy`() {
        assertEquals("Incline_Dumbbell_Press", AtlasLogic.matchFreeDb(listOf("incline dumbbell"), db)?.id)
    }

    @Test fun `polskie nazwy nie sa uzywane do dopasowania zdjec - tylko nazwy angielskie z katalogu`() {
        // Dawny błąd: dopasowanie po podciągach polskich nazw. Teraz polska fraza nic nie znajduje.
        assertNull(AtlasLogic.matchFreeDb(listOf("siedząc"), db))
        assertNull(AtlasLogic.matchFreeDb(listOf("wyciskanie"), db))
    }

    @Test fun `wyszukiwanie wymaga 2 znakow, szuka w nazwie i miesniu, ogranicza liczbe wynikow`() {
        assertTrue(AtlasLogic.search("a", db).isEmpty())
        assertEquals(2, AtlasLogic.search("bench", db).size)
        assertEquals(4, AtlasLogic.search("chest", db).size)       // po mięśniu
        assertEquals(2, AtlasLogic.search("chest", db, limit = 2).size)
    }

    @Test fun `inSampleSize - potegi dwojki i brak zmniejszania ponizej zadanego rozmiaru`() {
        assertEquals(1, AtlasLogic.inSampleSize(800, 600, 720, 720))   // nie zmniejszamy, jeśli to zejdzie poniżej
        assertEquals(1, AtlasLogic.inSampleSize(1600, 1200, 720, 720)) // po /2 wysokość 600 < 720
        assertEquals(2, AtlasLogic.inSampleSize(1600, 1600, 720, 720))
        assertEquals(4, AtlasLogic.inSampleSize(3000, 3000, 720, 720))
        assertEquals(1, AtlasLogic.inSampleSize(0, 0, 720, 720))       // brak wymiarów: bezpieczne 1
        assertEquals(1, AtlasLogic.inSampleSize(500, 500, 720, 720))
    }

    @Test fun `ExerciseRef - po ID, nazwie, kluczu, a cwiczenie wlasne ma klucz z nazwy`() {
        val bench = ExerciseRef.fromName("  wyciskanie hantli na ławce ")
        assertEquals("bench_db", bench.id)
        assertEquals("Wyciskanie hantli na ławce", bench.name)
        assertEquals("bench_db", bench.key)
        assertEquals(bench, ExerciseRef.fromKey("bench_db"))

        val custom = ExerciseRef.fromName("Moje ćwiczenie")
        assertNull(custom.id)
        assertEquals("custom:moje ćwiczenie", custom.key)
        assertEquals("custom:moje ćwiczenie", ExerciseRef.fromKey(custom.key).key) // klucz przechodzi tam i z powrotem

        // stare ulubione zapisane po nazwie → klucz ID
        assertEquals("squat_bb", ExerciseRef.fromKey("Przysiad ze sztangą").key)
        // ID z bazy ma pierwszeństwo przed nazwą, nieznane ID → ćwiczenie własne
        assertEquals("bench_bb", ExerciseRef.fromStored("bench_bb", "cokolwiek").id)
        assertNull(ExerciseRef.fromStored("nie_ma_takiego", "Stare ćwiczenie").id)
    }
}
