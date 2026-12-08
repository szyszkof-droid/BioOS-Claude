package com.bioos.domain.products

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Zawężenie reguły (decyzja 101): zwykłe produkty jednoskładnikowe z opisem formy/procesu/chowu/pochodzenia NIE są „złożonymi daniami”; dania nadal odpadają. */
class CompositeGuardNarrowingTest {
    private var id = 1L
    private fun off(name: String, brand: String? = null) = ProductData(id = id++, name = name, brand = brand, barcode = "59$id", nutrients = Nutrients100(100.0, 5.0, 5.0, 5.0), source = ProductSource.OFF, confirmed = false)

    @Test fun `zwykle produkty jednoskladnikowe z opisem sa przyjmowane (falszywe odrzucenia z proby 30)`() {
        val ok = listOf(
            "olej" to off("Olej z awokado z pierwszego tłoczenia", "Biedronka"),
            "szpinak" to off("Szpinak w liściach, porcjowany", "Mroźna Kraina"),
            "twaróg" to off("Twaróg chudy z Kujaw i Ziemi Dobrzyńskiej", "Kujawska Spółdzielnia Mleczarska"),
            "kurczak" to off("Kurczak zagrodowy z chowu bez antybiotyków w galarecie", "Zagrodowy z Podlasia"),
            "sardynki" to off("Sardynki Atlantyckie W Sosie Własnym Z Dodatkiem Oleju", "Królewskie")
        )
        for ((q, p) in ok) assertFalse("«$q» vs «${p.name}»: ${CompositeGuard.explain(q, p)}", CompositeGuard.isComposite(q, p))
    }

    @Test fun `dania i potrawy nadal odpadaja`() {
        val dishes = listOf(
            "jajka pieczone" to off("Pieczony bekon, sałata, jajko"),
            "jajka smażone" to off("Jajka smażone z szynką i serem"),
            "ziemniaki pieczone" to off("Ziemniaki pieczone z rozmarynem, czosnkiem, olejem"),
            "kurczak pieczony" to off("Kurczak pieczony z ziemniakami i surówką"),
            "pierogi" to off("Pierogi z kapustą i grzybami"),
            "zupa" to off("Zupa Ogórkowa Z Indykiem I Maca"),
            "pizza" to off("Pizza na grubym cieście z sosem pomidorowym, szynką, serem mozzarella, pieczarkami i czerwoną cebulą. Produkt głęboko mrożony."),
            "makaron" to off("Makaron z semoliny z pszenicy durum z dodatkiem sepii"),
            "ciastko" to off("Ciastko kakaowe z dropsami z czekolady")
        )
        for ((q, p) in dishes) assertTrue("«$q» vs «${p.name}»", CompositeGuard.isComposite(q, p))
    }

    @Test fun `skladniki zywnosciowe po z i nie sa kwalifikatorami - lody z sosem, kurczak z ryzem, fussili z pesto odrzucane (decyzja 102)`() {
        val dishes = listOf(
            "lody" to off("Lody kokosowe z mleczną czekoladą i sosem mleczną czekolada", "Grycan"),
            "kurczak" to off("Kurczak z ryżem, wysokobiałkowy", "Go Active"),
            "fussili" to off("Fussili z Czerwonym Pesto i Kostkami Sera", "perla")
        )
        for ((q, p) in dishes) assertTrue("«$q» vs «${p.name}»: ${CompositeGuard.debugExtras(q, p.name)}", CompositeGuard.isComposite(q, p))
    }

    @Test fun `struktura angielska - Base pizza with rosemary and salt flakes nie przechodzi automatycznie, piec produktow jednoskladnikowych nadal tak`() {
        val pizza = off("Base pizza with rosemary and salt flakes")
        assertTrue(CompositeGuard.isComposite("pizza", pizza)); assertTrue(CompositeGuard.isComposite("base", pizza))
        assertTrue(AutoPick.best("pizza", listOf(pizza)) is Pick.None)
        val five = listOf(
            "olej" to off("Olej z awokado z pierwszego tłoczenia"), "szpinak" to off("Szpinak w liściach, porcjowany"), "twaróg" to off("Twaróg chudy z Kujaw i Ziemi Dobrzyńskiej"),
            "kurczak" to off("Kurczak zagrodowy z chowu bez antybiotyków w galarecie"), "sardynki" to off("Sardynki Atlantyckie W Sosie Własnym Z Dodatkiem Oleju")
        )
        for ((q, p) in five) assertFalse("«$q»: ${CompositeGuard.explain(q, p)}", CompositeGuard.isComposite(q, p))
    }

    @Test fun `produkt pochodny - z X to zrodlo, nie skladnik (olej z awokado, szynka z indyka), a dwa skladniki to danie`() {
        assertFalse(CompositeGuard.isComposite("olej", off("Olej z awokado z pierwszego tłoczenia")))
        assertFalse(CompositeGuard.isComposite("szynka", off("Szynka z indyka, wędzona, plastry")))
        assertTrue(CompositeGuard.isComposite("szynka", off("Szynka z serem i pieczarkami")))
    }

    @Test fun `pochodzenie po z w i, nazwy wlasne i slowa po bez nie sa skladnikami`() {
        assertFalse(CompositeGuard.isComposite("ser", off("Ser żółty z Podlasia i Mazur")))
        assertFalse(CompositeGuard.isComposite("jajka", off("Jajka z chowu ściółkowego bez GMO")))
        assertTrue("dwa składniki po z/i, pisane małą literą, to danie", CompositeGuard.isComposite("jajka", off("Jajka z szynką i serem")))
    }
}
