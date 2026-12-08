package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.history.SeriesCard
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewSeriesCard
import com.bioos.ui.newui.NewUiFlag
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Karta „Serie” (2h): dwa wiersze, brak danych bez „0 dni”, zbieranie danych, odznaka od Brązu, „Szczegóły” rozwija ostatnią wpadkę w miejscu. */
@RunWith(AndroidJUnit4::class)
class NewSeriesCardTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val act = LocalDate.of(2026, 11, 28)
    private fun d(n: Int) = act.plusDays(n.toLong())
    private fun show(today: LocalDate, weight: Map<LocalDate, Boolean> = emptyMap(), entries: Map<LocalDate, Boolean> = emptyMap()) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) { NewSeriesCard(SeriesCard.build(act, today, weight, entries)) }
    }

    @Test fun kartaMowiZeDzisJestWToku() {
        show(act)
        rule.onNodeWithTag("series_today_note").assertTextEquals("Dziś w toku — liczą się dni do wczoraj")
    }

    @Test fun zasadyMoznaOtworzycPrzedPierwszymWpisemIWrocicDoKarty() {
        show(act)
        rule.onNodeWithTag("series_rules").performClick()
        rule.onNodeWithText("Jak działa tarcza").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Kiedy tarcza wraca").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Diament od 90 dni", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("series_rules_close").performClick()
        rule.onNodeWithTag("series_rules_content").assertDoesNotExist()
        rule.onNodeWithTag("series_headline_WEIGHT_LOG").assertTextEquals(SeriesCard.START_TEXT)
    }

    @Test fun brakDanychToStartNieZeroDni() {
        show(act)
        rule.onNodeWithTag("series_card").assertIsDisplayed()
        rule.onNodeWithTag("series_headline_WEIGHT_LOG").assertTextEquals(SeriesCard.START_TEXT)
        rule.onNodeWithTag("series_headline_ENTRIES_COMPLETE").assertTextEquals(SeriesCard.START_TEXT)
        rule.onNodeWithTag("series_badge_WEIGHT_LOG").assertDoesNotExist(); rule.onNodeWithTag("series_details").assertDoesNotExist()
    }

    @Test fun pierwszyTydzienPokazujePostepZbieraniaDanychBezOdznaki() {
        show(d(4), weight = mapOf(d(0) to true, d(1) to true, d(3) to true))
        rule.onNodeWithTag("series_headline_WEIGHT_LOG").assertTextEquals("Zbieranie danych: waga w 3 z 7 dni")
        rule.onNodeWithTag("series_badge_WEIGHT_LOG").assertDoesNotExist()
    }

    @Test fun odznakaBrazOdTrzechDniZDoNastepnejITarcza() {
        show(d(3), entries = (0..5).associate { d(it) to true })
        rule.onNodeWithTag("series_headline_ENTRIES_COMPLETE").assertTextEquals("3 dni")
        rule.onNodeWithTag("series_badge_ENTRIES_COMPLETE").assertTextContains("Brąz", substring = true)
        rule.onNodeWithTag("series_next_ENTRIES_COMPLETE").assertTextContains("Srebro", substring = true)
        rule.onNodeWithTag("series_shield_ENTRIES_COMPLETE").assertTextEquals("Tarcza gotowa")
    }

    @Test fun ponizejTrzechDniZaczynaszSerie() {
        show(d(2), entries = (0..1).associate { d(it) to true })
        rule.onNodeWithTag("series_badge_ENTRIES_COMPLETE").assertTextEquals("zaczynasz serię")
    }

    @Test fun kolekcjaRozdzielaSerieIPokazujeDystansDoSrebra() {
        show(d(5), entries = (0..4).associate { d(it) to true })
        rule.onNodeWithTag("series_collection").performClick()
        rule.onNodeWithText("Aktualna ranga: brak").assertIsDisplayed()
        rule.onNodeWithText("Do następnej rangi (Brąz): 3 dni serii").assertIsDisplayed()
        rule.onNodeWithTag("hub_tab_1").performClick()
        rule.onNodeWithText("Aktualna ranga: Brąz").assertIsDisplayed()
        rule.onNodeWithText("Do następnej rangi (Srebro): 4 dni serii").assertIsDisplayed()
        rule.onNodeWithText("Diament").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("series_collection_close").performClick()
        rule.onNodeWithTag("series_collection").assertIsDisplayed()
    }

    @Test fun diamentKonczyKolekcje() {
        show(d(90), entries = (0 until 90).associate { d(it) to true })
        rule.onNodeWithTag("series_collection").performClick()
        rule.onNodeWithTag("hub_tab_1").performClick()
        rule.onNodeWithText("Aktualna ranga: Diament").assertIsDisplayed()
        rule.onNodeWithText("Najwyższa ranga").assertIsDisplayed()
        rule.onNodeWithText("Następna").assertDoesNotExist()
    }

    @Test fun szczegolyRozwijajaOstatniaWpadkeZPowodemWMiejscu() {
        show(d(4), entries = mapOf(d(0) to true, d(1) to true, d(2) to true, d(3) to false))
        rule.onNodeWithTag("series_detail_ENTRIES_COMPLETE").assertDoesNotExist()
        rule.onNodeWithTag("series_shield_ENTRIES_COMPLETE").assertTextContains("zużyta", substring = true)
        rule.onNodeWithTag("series_details").performClick()
        rule.onNodeWithTag("series_detail_ENTRIES_COMPLETE").assertTextContains("zapisano mniej niż 1000 kcal, sprawdź, czy wszystko jest wpisane", substring = true)
    }

    @Test fun zuzytaTarczaPokazujeDatePowodIOdnowienieDlaWybranejSerii() {
        show(d(9), entries = (0..3).associate { d(it) to true } + (d(4) to false) + (d(6) to false))
        rule.onNodeWithTag("series_used_shield_WEIGHT_LOG").assertDoesNotExist()
        rule.onNodeWithTag("series_used_shield_ENTRIES_COMPLETE").performClick()
        rule.onNodeWithText("Zużyta tarcza · Kompletne wpisy").assertIsDisplayed()
        rule.onNodeWithText("02.12.2026").assertIsDisplayed()
        rule.onNodeWithText("zapisano mniej niż 1000 kcal, sprawdź, czy wszystko jest wpisane").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Kolejna wpadka · 04.12.2026").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("11.12.2026 · za 4 dni").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("series_shield_close").performClick()
        rule.onNodeWithText("Zużyta tarcza · Kompletne wpisy").assertDoesNotExist()
    }
}
