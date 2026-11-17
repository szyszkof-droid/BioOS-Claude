package com.bioos.domain.profile

import com.bioos.data.db.UserProfileEntity
import com.bioos.data.profile.ProfileMapper
import com.bioos.domain.cardio.HeartRateZones
import com.bioos.domain.checkin.CorrectionContext
import com.bioos.domain.nutrition.AdaptiveParams
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.EnergyMath
import com.bioos.domain.nutrition.Micro
import com.bioos.domain.nutrition.MicroNorm
import com.bioos.domain.nutrition.MicroNormTable
import com.bioos.domain.nutrition.MicroNorms
import com.bioos.domain.strength.ExerciseCatalog
import com.bioos.domain.strength.ProgressionSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SexTest {

    // ---------- BMR ----------
    @Test fun `Mifflin - mezczyzna +5, kobieta -161, nie podaje i brak wyboru to srednia`() {
        // 10·78 + 6,25·180 − 5·32 = 1745
        assertEquals(1750, EnergyMath.mifflinBmrKcal(78f, 180, 32, Sex.MALE))
        assertEquals(1584, EnergyMath.mifflinBmrKcal(78f, 180, 32, Sex.FEMALE))
        assertEquals(1667, EnergyMath.mifflinBmrKcal(78f, 180, 32, Sex.UNDISCLOSED))
        assertEquals(EnergyMath.mifflinBmrKcal(78f, 180, 32, Sex.UNDISCLOSED), EnergyMath.mifflinBmrKcal(78f, 180, 32, null))
        assertEquals(-78.0, SexParams.MIFFLIN_UNKNOWN, 0.0)
    }

    @Test fun `DailyTargets uzywa plci profilu - BMR kobiety nizszy o 166 kcal, cel o ok 224 kcal`() {
        val man = validProfile().copy(sex = Sex.MALE)
        val woman = man.copy(sex = Sex.FEMALE)
        assertEquals(166, DailyTargets.bmrKcal(man) - DailyTargets.bmrKcal(woman))
        val diff = DailyTargets.targetKcal(man, 0, 0) - DailyTargets.targetKcal(woman, 0, 0)
        assertEquals(224.0, diff.toDouble(), 1.0) // 166 × 1,35
    }

    // ---------- tętno maksymalne ----------
    @Test fun `HRmax - kobiety Gulati, pozostali Tanaka, wlasne HRmax ma pierwszenstwo`() {
        assertEquals(178, HeartRateZones.estimatedMaxHr(32, Sex.FEMALE))   // 206 − 0,88·32 = 177,84
        assertEquals(186, HeartRateZones.estimatedMaxHr(32, Sex.MALE))     // 208 − 0,7·32 = 185,6
        assertEquals(186, HeartRateZones.estimatedMaxHr(32, Sex.UNDISCLOSED))
        assertEquals(186, HeartRateZones.estimatedMaxHr(32, null))
        assertEquals(186, HeartRateZones.estimatedMaxHr(32)) // zgodność wsteczna
        val female = HeartRateZones.zone2Karvonen(32, 64, sex = Sex.FEMALE)
        val male = HeartRateZones.zone2Karvonen(32, 64, sex = Sex.MALE)
        assertTrue("niższe HRmax = niższe strefy", female.first < male.first && female.second < male.second)
        assertEquals(HeartRateZones.zone2Karvonen(32, 64, maxHrOverride = 195, sex = Sex.MALE), HeartRateZones.zone2Karvonen(32, 64, maxHrOverride = 195, sex = Sex.FEMALE))
    }

    // ---------- dolne granice kcal ----------
    @Test fun `dolna granica to osobny parametr dla kazdej plci - K 1400, M 1800, nie podaje i brak 1600`() {
        assertEquals(1400, SexParams.kcalFloor(Sex.FEMALE)); assertEquals(1800, SexParams.kcalFloor(Sex.MALE))
        assertEquals(1600, SexParams.kcalFloor(Sex.UNDISCLOSED)); assertEquals(1600, SexParams.kcalFloor(null))
        assertEquals(1400, AdaptiveParams().floorFor(Sex.FEMALE))
        assertEquals(2000, AdaptiveParams(floorKcal = 2000).floorFor(Sex.FEMALE)) // jawne nadpisanie
        assertEquals(SexParams.kcalFloor(null), CorrectionContext(com.bioos.domain.profile.Goal.CUT, -300).kcalFloor)
    }

    @Test fun `cel nigdy nie schodzi ponizej BMR - granica efektywna to wyzsza z granicy plci i BMR`() {
        assertEquals(1883, SexParams.effectiveFloor(Sex.FEMALE, 1883)); assertEquals(1400, SexParams.effectiveFloor(Sex.FEMALE, 1139))
        val woman = validProfile().copy(sex = Sex.FEMALE, weightKg = 110f, heightCm = 175, ageYears = 30)
        val bmr = DailyTargets.bmrKcal(woman)
        assertTrue(bmr > SexParams.kcalFloor(Sex.FEMALE))
        // absurdalny deficyt −1500 kcal: wzór dałby ok. 1040, cel zostaje na BMR
        assertEquals(bmr, DailyTargets.targetKcal(woman, 0, -1500))
        assertTrue(DailyTargets.forToday(woman, null, 0, -1500).kcal >= bmr)
    }

    @Test fun `adaptacyjny cel nie schodzi ponizej granicy plci ani BMR`() {
        val light = validProfile().copy(sex = Sex.FEMALE, weightKg = 50f, heightCm = 160, ageYears = 40, goal = Goal.CUT, targetWeightKg = 45f, paceKgPerWeek = 0.5f)
        val floor = AdaptiveParams().effectiveFloor(Sex.FEMALE, DailyTargets.bmrKcal(light))
        assertEquals(1400, floor) // BMR ok. 1139 < 1400
        val heavy = light.copy(weightKg = 110f, heightCm = 175, ageYears = 30)
        assertEquals(DailyTargets.bmrKcal(heavy), AdaptiveParams().effectiveFloor(Sex.FEMALE, DailyTargets.bmrKcal(heavy)))
    }

    // ---------- profil: brak domyślnej płci, wymuszenie wyboru ----------
    @Test fun `formularz bez plci lub bez zastrzezenia nie zapisze profilu`() {
        val full = ProfileDraft.fromProfile(validProfile().copy(sex = Sex.MALE, safetyAcknowledged = true))
        assertTrue(full.build().isValid)
        val noSex = full.copy(sex = null).build()
        assertNull(noSex.profile); assertTrue(noSex.errors.any { it.field == ProfileField.SEX })
        val noAck = full.copy(safetyAck = false).build()
        assertNull(noAck.profile); assertTrue(noAck.errors.any { it.field == ProfileField.SAFETY_ACK })
        assertNull("pusty formularz nie ma domyślnej płci", ProfileDraft().sex)
    }

    @Test fun `plec Nie podaje jest poprawnym wyborem`() {
        val p = ProfileDraft.fromProfile(validProfile()).copy(sex = Sex.UNDISCLOSED, safetyAck = true).build().profile
        assertEquals(Sex.UNDISCLOSED, p!!.sex)
    }

    @Test fun `profil bez plci lub zastrzezenia wymaga uzupelnienia`() {
        assertTrue(validProfile().copy(sex = null).needsCompletion)
        assertTrue(validProfile().copy(safetyAcknowledged = false).needsCompletion)
        assertFalse(validProfile().copy(sex = Sex.FEMALE, safetyAcknowledged = true).needsCompletion)
        assertFalse(validProfile().copy(sex = Sex.UNDISCLOSED, safetyAcknowledged = true).needsCompletion)
    }

    @Test fun `mapper - plec, male skoki i zastrzezenie przechodza przez baze, nieznana plec = brak wyboru`() {
        val p = validProfile().copy(sex = Sex.FEMALE, smallStepsOverride = false, safetyAcknowledged = true)
        val e = ProfileMapper.toEntity(p, 1, 1, 1)
        assertEquals("FEMALE", e.sex)
        assertEquals(p, ProfileMapper.toDomain(e, emptyList()))
        val legacy: UserProfileEntity = e.copy(sex = null, smallStepsOverride = null, safetyAck = false)
        val d = ProfileMapper.toDomain(legacy, emptyList())!!
        assertNull(d.sex); assertFalse(d.safetyAcknowledged); assertTrue(d.needsCompletion)
        assertNull(ProfileMapper.toDomain(e.copy(sex = "XYZ"), emptyList())!!.sex)
    }

    // ---------- komunikat o braku płci ----------
    @Test fun `notka o plci - tylko gdy plec nieznana`() {
        assertNull(SexParams.sexNote(Sex.MALE)); assertNull(SexParams.sexNote(Sex.FEMALE))
        assertTrue(SexParams.sexNote(null)!!.contains("Brakuje wyboru płci"))
        assertTrue(SexParams.sexNote(Sex.UNDISCLOSED)!!.contains("przybliżony"))
    }

    // ---------- małe skoki ----------
    @Test fun `domyslnie male skoki maja kobiety i zaawansowani, wybor uzytkownika ma pierwszenstwo`() {
        assertTrue(SexParams.smallStepsDefault(Sex.FEMALE, Experience.BEGINNER))
        assertTrue(SexParams.smallStepsDefault(Sex.MALE, Experience.ADVANCED))
        assertFalse(SexParams.smallStepsDefault(Sex.MALE, Experience.INTERMEDIATE))
        assertFalse(SexParams.smallStepsDefault(null, Experience.BEGINNER))
        val p = validProfile().copy(sex = Sex.FEMALE)
        assertTrue(SexParams.smallStepsEnabled(p))
        assertFalse(SexParams.smallStepsEnabled(p.copy(smallStepsOverride = false)))
        assertTrue(SexParams.smallStepsEnabled(validProfile().copy(sex = Sex.MALE, smallStepsOverride = true)))
    }

    @Test fun `skok 1,25 kg tylko dla hantli i izolacji, sztanga i maszyny zostaja przy standardowym skoku`() {
        val curl = ExerciseCatalog.get("curl_db")!!      // izolacja
        val benchDb = ExerciseCatalog.get("bench_db")!!  // hantle, złożone
        val benchBb = ExerciseCatalog.get("bench_bb")!!  // sztanga
        val squat = ExerciseCatalog.get("squat_bb")!!
        assertEquals(1.25f, curl.loadStep(true)); assertEquals(1.25f, benchDb.loadStep(true))
        assertEquals(2.5f, benchBb.loadStep(true)); assertEquals(5f, squat.loadStep(true))
        assertEquals(curl.loadStepKg, curl.loadStep(false)); assertEquals(2.5f, benchDb.loadStep(false))
        assertEquals(1.25f, ProgressionSpec.of(curl, 80f, smallSteps = true).loadStepKg)
        assertEquals(curl.loadStepKg, ProgressionSpec.of(curl, 80f).loadStepKg)
    }

    // ---------- normy mikro ----------
    @Test fun `normy mikro - domyslnie brak zrodla, wiec brak procentow, a nie liczby z pamieci`() {
        assertTrue(MicroNorms.DEFAULT.isEmpty)
        assertNull(MicroNorms.DEFAULT.percent(Micro.IRON, 10.0, Sex.FEMALE, 30))
    }

    @Test fun `normy mikro zalezne od plci i wieku, nie podaje to wyzsza norma, brak spozycia to null`() {
        // wartości WYŁĄCZNIE testowe (mechanizm), nie dane żywieniowe
        val t = MicroNormTable("tabela testowa", listOf(
            MicroNorm(Micro.IRON, Sex.MALE, 19, 50, 10.0), MicroNorm(Micro.IRON, Sex.FEMALE, 19, 50, 20.0), MicroNorm(Micro.IRON, Sex.FEMALE, 51, 99, 10.0)
        ))
        assertEquals(10.0, t.normFor(Micro.IRON, Sex.MALE, 30)!!, 0.0)
        assertEquals(20.0, t.normFor(Micro.IRON, Sex.FEMALE, 30)!!, 0.0)
        assertEquals(10.0, t.normFor(Micro.IRON, Sex.FEMALE, 60)!!, 0.0)
        assertEquals(20.0, t.normFor(Micro.IRON, Sex.UNDISCLOSED, 30)!!, 0.0)
        assertEquals(20.0, t.normFor(Micro.IRON, null, 30)!!, 0.0)
        assertEquals(50.0, t.percent(Micro.IRON, 10.0, Sex.FEMALE, 30)!!, 1e-9)
        assertEquals(100.0, t.percent(Micro.IRON, 10.0, Sex.MALE, 30)!!, 1e-9)
        assertNull(t.percent(Micro.IRON, null, Sex.MALE, 30)); assertNull(t.percent(Micro.CALCIUM, 5.0, Sex.MALE, 30)); assertNull(t.percent(Micro.IRON, 5.0, Sex.MALE, 10))
    }

    // ---------- bezosobowe teksty ----------
    @Test fun `w tekstach aplikacji nie ma form rodzajowych 1 osoby (zrobilem, zapisalem i podobne)`() {
        val root = File("src/main/java")
        assertTrue("brak katalogu źródeł: ${root.absolutePath}", root.exists())
        val allowedWords = setOf("ródłem", "tyłem", "Wysyłam", "wysyłam")
        val skipFiles = setOf("SmartVoiceNoteManager.kt", "PersistentBgChatTestCard.kt", "FinalReply.kt") /* FinalReply: wzorzec wykrywania „dodałem…” w odpowiedzi modelu, nie tekst UI */ // stary kod: nietykalny do polecenia „usuń”
        val word = Regex("\\b[A-Za-ząćęłńóśźżĄĆĘŁŃÓŚŹŻ]+(?:łem|łam)\\b")
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name !in skipFiles }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                val t = line.trim()
                if (t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")) return@forEachIndexed // komentarze nie są UI
                if (!t.contains('"')) return@forEachIndexed
                if (t.contains("listOf(")) return@forEachIndexed // listy komend głosowych (rozpoznawanie mowy), nie teksty UI
                word.findAll(t).filter { it.value !in allowedWords && !it.value.endsWith("ródłem") }.forEach { offenders += "${f.name}:${i + 1}: ${it.value}" }
            }
        }
        assertEquals(offenders.joinToString("\n"), 0, offenders.size)
    }
}
