package com.bioos.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import com.bioos.domain.voice.DiagPlan
import com.bioos.ui.kitchen.DiagItemPanel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ekran sesji nagrań (panel pozycji): wszystko, co użytkownik ma zobaczyć — numer „N z 29”, dokładny tekst, odległość z podpowiedzią, warunek, uwaga i scenariusz C01. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagItemPanelTests {
    @get:Rule val rule = createComposeRule()

    private fun show(name: String, cue: Int? = null, notice: String? = null, number: Int = DiagPlan.indexOf(name) + 1) =
        rule.setContent { MaterialTheme { DiagItemPanel(DiagPlan.byName(name)!!, number, DiagPlan.items.size, "Gotowe: 11 z 29", cue, notice) } }

    private fun see(text: String) = rule.onNode(hasText(text, substring = true)).assertIsDisplayed()

    @Test fun `W12 pokazuje numer, tekst, odleglosc z podpowiedzia i warunek`() {
        show("W12")
        see("12 z 29"); see("„Hej Bajo.”"); see("POWIEDZ:")
        see("Odległość od telefonu: ok. 1,5 m"); see("Długość ramienia = ok. 0,5 m, dwie wyciągnięte ręce = ok. 1 m."); see("Warunek: okap wyłączony")
        see("Gotowe: 11 z 29")
    }

    @Test fun `okap wlaczony i cichy pokoj sa widoczne w warunku`() {
        show("W18"); see("Warunek: okap WŁĄCZONY")
    }

    @Test fun `W20 - 3 m, cicho w cichym pomieszczeniu`() {
        show("W20"); see("ok. 3 m"); see("Mów CICHO"); see("cichy pokój")
    }

    @Test fun `komenda WK pokazuje caly tekst do powiedzenia`() {
        show("WK03"); see("„Hej Bajo, szklanka mleka.”"); see("Mów płynnie")
    }

    @Test fun `tlo N05 - nic nie mow, garnki i szuflady`() {
        show("N05"); see("NIC NIE MÓW"); see("garnki"); see("BEZ ŻADNYCH SŁÓW"); see("60 s")
    }

    @Test fun `C01 przed startem zapowiada scenariusz, w trakcie pokazuje wskazowke z etykieta rodzaju`() {
        show("C01", cue = null); see("Podczas nagrania zobaczysz tu kolejne zdania")
    }

    @Test fun `C01 w 40 sekundzie - rozmowa obok czytana na glos`() {
        show("C01", cue = 40); see("ROZMOWA OBOK"); see("„Kochanie, gdzie są kluczyki od samochodu?”"); see("Za 12 s")
    }

    @Test fun `C01 w 78 sekundzie - poprawka`() {
        show("C01", cue = 78); see("POPRAWKA"); see("„Nie, to było mleko dwa procent.”")
    }

    @Test fun `komunikat o braku wykrytej mowy jest widoczny`() {
        show("W01", notice = "Nie wykryto mowy w W01 — dotknij „Nagraj ponownie”."); see("Nie wykryto mowy w W01")
    }
}
