package com.bioos.domain.cycle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Dane cyklu (daty, statusy, prognozy) nie trafiają do żadnego payloadu AI, promptu, streszczenia rozmowy ani logów. Test pilnuje tego na poziomie źródeł:
 * kod, który buduje dane dla AI i rozmowy z asystentem, w ogóle nie zna modułu cyklu, a kod cyklu nie loguje danych.
 */
class CyclePrivacyTest {
    private val root = File("src/main/java/com/bioos")
    private val cycleWord = Regex("Cycle[A-Z]|\\.cycle[.\\s;]|cycle_|[Mm]iesi[aą]czk|[Mm]enstru")

    private fun kt(dir: String) = File(root, dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun `kod AI, prompty, rozmowa Kuchni i streszczenia nie odwoluja sie do cyklu`() {
        assertTrue(root.exists())
        val dirs = listOf("core/ai", "data/kitchen", "domain/kitchen", "ui/kitchen", "modules/kitchen", "ui/ai")
        val offenders = dirs.flatMap { kt(it) }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if (cycleWord.containsMatchIn(l)) "${f.name}:${i + 1}" else null }
        }
        assertEquals("Odwołania do cyklu w kodzie AI/rozmowy: $offenders", 0, offenders.size)
    }

    @Test fun `katalog danych wysylanych do AI nie wymienia cyklu`() {
        val catalog = File(root, "core/ai/AiDataCatalog.kt").readText()
        assertTrue(!cycleWord.containsMatchIn(catalog))
    }

    @Test fun `tylko dozwolone pliki importuja modul cyklu`() {
        val allowed = setOf(
            "CycleEngine.kt", "CycleExplainer.kt", "CycleAvailability.kt", "CycleReminderPlanner.kt", "CycleSignals.kt", "CycleAdjust.kt", "CycleRepository.kt", "CycleReminder.kt", "CycleSection.kt",
            "CorrectionModels.kt", "WeeklyCorrection.kt", "CheckInService.kt", "BioOsApp.kt", "MainActivity.kt", "BodyEvalModule.kt", "CheckInModule.kt",
            "BioEntities.kt", "BioDao.kt", "BioDatabase.kt", "Migrations.kt", "MigrationSql.kt", "DbBackup.kt", "DatabaseSnapshot.kt", "CalorieTargetService.kt", "AdaptiveCalories.kt", "CheckInReminder.kt"
        )
        val users = root.walkTopDown().filter { it.isFile && it.extension == "kt" && cycleWord.containsMatchIn(it.readText()) }.map { it.name }.toSet()
        assertTrue("Nieoczekiwane pliki z odwołaniami do cyklu: ${users - allowed}", (users - allowed).isEmpty())
    }

    @Test fun `kod cyklu nie loguje danych - logi tylko z nazwa klasy bledu`() {
        val files = kt("domain/cycle") + kt("data/cycle") + listOf(File(root, "reminder/CycleReminder.kt"), File(root, "ui/cycle/CycleSection.kt"))
        val logCall = Regex("BioLog\\.|Log\\.[dievw]\\(|println|Timber")
        val bad = files.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                if (logCall.containsMatchIn(l) && Regex("\\$\\{?(?!e::class)").containsMatchIn(l.replace("\${e::class.java.simpleName}", ""))) "${f.name}:${i + 1}" else null
            }
        }
        assertEquals("Logi z interpolacją danych w kodzie cyklu: $bad", 0, bad.size)
    }
}
