package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogEditTest {
    private fun log(desc: String, kcal: Int = 1000, p: Int = 20, t: Int = 40, w: Int = 100, extra: String = "") =
        NutritionLogEntity(dayKey = "2026-11-23", timestampMs = 1L, mealDescription = desc, calories = kcal, proteinG = p, fatG = t, carbsG = w, microExtra = extra)

    @Test fun `odczyt gramow i reszty z opisu silnika dan`() {
        val p = LogEdit.parse("Sernik (425 g z 425 g ~)")!!
        assertEquals("Sernik", p.name); assertEquals(425.0, p.amount, 0.0); assertEquals(LogEdit.Unit.GRAMS, p.unit); assertEquals("z 425 g ~", p.rest)
    }

    @Test fun `odczyt porcji`() {
        val p = LogEdit.parse("Zupa (2 z 4 porcji)")!!
        assertEquals(2.0, p.amount, 0.0); assertEquals(LogEdit.Unit.PORTIONS, p.unit); assertEquals("z 4 porcji", p.rest)
    }

    @Test fun `opis bez ilosci nie jest parsowany`() { assertNull(LogEdit.parse("kanapka z serem")); assertNull(LogEdit.parse("Sernik")) }

    @Test fun `przyklad uzytkownika 700 g na 720 g przelicza proporcjonalnie, czesc z ilu zostaje`() {
        val r = LogEdit.rescale(log("Obiad (700 g z 900 g)", kcal = 700, p = 35, t = 14, w = 105), 720.0) as LogEdit.Result.Ok
        assertEquals("Obiad (720 g z 900 g)", r.log.mealDescription)
        assertEquals(720, r.log.calories); assertEquals(36, r.log.proteinG); assertEquals(14, r.log.fatG); assertEquals(108, r.log.carbsG)
    }

    @Test fun `mniej gramow zmniejsza wartosci, bez zmiany reszty opisu`() {
        val r = LogEdit.rescale(log("Sernik (425 g z 425 g ~)", kcal = 1083), 100.0) as LogEdit.Result.Ok
        assertEquals("Sernik (100 g z 425 g ~)", r.log.mealDescription); assertEquals(255, r.log.calories)
    }

    @Test fun `porcje przeliczaja sie tak samo`() {
        val r = LogEdit.rescale(log("Zupa (2 z 4 porcji)", kcal = 400), 1.0) as LogEdit.Result.Ok
        assertEquals("Zupa (1 z 4 porcji)", r.log.mealDescription); assertEquals(200, r.log.calories)
    }

    @Test fun `nowa nazwa bez zmiany ilosci`() {
        val r = LogEdit.rescale(log("Sernik (425 g z 425 g ~)"), 425.0, "Sernik waniliowy") as LogEdit.Result.Ok
        assertEquals("Sernik waniliowy (425 g z 425 g ~)", r.log.mealDescription); assertEquals(1000, r.log.calories)
        assertEquals("Ser (425 g z 425 g ~)", LogEdit.rename(log("Sernik (425 g z 425 g ~)"), "Ser").mealDescription)
    }

    @Test fun `bledne ilosci sa odrzucane`() {
        for (v in listOf(0.0, -5.0, Double.NaN, 10_001.0)) assertTrue(LogEdit.rescale(log("Sernik (425 g z 425 g)"), v) is LogEdit.Result.Error)
        assertTrue(LogEdit.rescale(log("kanapka"), 100.0) is LogEdit.Result.Error)
    }

    @Test fun `dodatkowe mikro tez sie skaluja`() {
        val r = LogEdit.rescale(log("Ser (100 g z 100 g)", extra = "zelazo=2.0;wapn=100.0"), 50.0) as LogEdit.Result.Ok
        assertEquals("zelazo=1.0;wapn=50.0", r.log.microExtra)
    }

    @Test fun `format skanera z dwukropkiem (Nazwa: N g) parsuje sie i przelicza proporcjonalnie`() {
        val p = LogEdit.parse("Twaróg półtłusty (Polmlek): 150 g")!!
        assertEquals("Twaróg półtłusty (Polmlek)", p.name)
        assertEquals(150.0, p.amount, 0.0)
        assertEquals(LogEdit.Unit.GRAMS, p.unit)
        assertEquals(LogEdit.Style.COLON, p.style)

        val r = LogEdit.rescale(log("Twaróg półtłusty (Polmlek): 150 g", kcal = 180, p = 27, t = 6, w = 5), 200.0) as LogEdit.Result.Ok
        assertEquals("Twaróg półtłusty (Polmlek): 200 g", r.log.mealDescription)
        assertEquals(240, r.log.calories)
        assertEquals(36, r.log.proteinG)

        val renamed = LogEdit.rename(log("Twaróg półtłusty (Polmlek): 150 g"), "Twaróg własny")
        assertEquals("Twaróg własny: 150 g", renamed.mealDescription)
    }
}
