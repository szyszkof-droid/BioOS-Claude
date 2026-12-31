package com.bioos.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Warstwa mapowania tras (etap d): każdy identyfikator trasy używany w aplikacji prowadzi do ekranu, każda trasa należy do dokładnie jednej z 5 zakładek nowego interfejsu,
 * a stary pasek (7 modułów) mapuje trasy na te same indeksy co dotąd. Ścieżki krytyczne: Udostępnij, Check-in, otwarcie przepisu w Kuchni, Produkty, powiadomienie GPS.
 */
class RoutesTest {
    private val route = Regex("""(?:navigateTo|navigate|navTarget\.value\s*=)\s*\(?\s*"([a-z_]+)""")
    private val incomplete = Regex("""(?:navigate(?:To)?\s*\(?|navTarget\.value(?:\s*=\s*\(?)?)\s*$""")
    private val whitespace = Regex("""\s+""")

    private fun collectRoutes(lines: Sequence<String>, ids: MutableSet<String>) {
        var prefix = ""
        for (line in lines) {
            val text = if (prefix.isEmpty()) line else prefix + line
            route.findAll(text).forEach { ids.add(it.groupValues[1]) }
            // Zostaw tylko możliwy początek wywołania. Nawet wiele pustych linii nie powiększa bufora.
            prefix = incomplete.find(text)?.value?.let { whitespace.replace(it, " ").trimEnd() + " " }.orEmpty()
        }
    }

    @Test fun multilineNavigationKeepsTargetsAcrossLineBreaksButNotFiles() {
        val ids = mutableSetOf<String>()
        collectRoutes(sequenceOf("navigateTo(", "", "   \"strength\")", "navTarget.value", "=", "  \"products:edit:5\"",
            "navigate(\"today\")", "navigateTo", " (", "   \"kitchen\")", "navigateTo("), ids)
        collectRoutes(sequenceOf("\"missed_file_boundary\")", "navigateTo(", "other", "\"other_call\")"), ids)
        assertEquals(setOf("strength", "products", "today", "kitchen"), ids)
    }

    private val modules = listOf("today", "strength", "cardio_gps", "nutrition", "kitchen", "body_eval", "checkin")

    @Test fun `kazdy identyfikator trasy z modulow i ekranow ma trase`() {
        for (id in modules + listOf("settings", "products", "coach")) assertNotNull("brak trasy dla „$id”", Routes.fromId(id))
        for (id in listOf("products:edit:5", "products:photos:Mleko", "products:newname:Mleko", "products:new:5901234567890")) assertEquals(id, AppRoute.PRODUCTS, Routes.fromId(id))
        assertNull(Routes.fromId("nie_ma_takiej")); assertNull(Routes.fromId("template_example"))
    }

    @Test fun `identyfikatory z kodu zrodlowego - navigateTo i navTarget - wszystkie maja trase`() {
        val root = File("src/main/java")
        val ids = mutableSetOf<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.useLines { lines -> collectRoutes(lines, ids) }
        }
        assertTrue("nie znaleziono identyfikatorów w kodzie: $ids", ids.isNotEmpty())
        for (id in ids) assertNotNull("trasa „$id” z kodu nie ma mapowania w Routes", Routes.fromId(id))
    }

    @Test fun `kazda trasa nalezy do dokladnie jednej zakladki i zakladka ja zna`() {
        for (r in AppRoute.entries) {
            val tab = Routes.tabOf(r)
            // Ustawienia (ikona na Dziś) i check-in poranny (2g1: karta „Zmień”/powiadomienie) należą do zakładki Dziś, ale nie są jej podekranami — nie ma ich na liście przełącznika
            val outside = r == AppRoute.SETTINGS || r == AppRoute.MORNING || r == AppRoute.HRV || r == AppRoute.ATLAS
            val expected = if (outside) 0 else 1
            if (!outside) assertTrue("trasa $r nie jest na liście zakładki $tab", r in Routes.routesOf(tab))
            assertEquals("trasa $r jest w złej liczbie zakładek", expected, NewTab.entries.count { r in Routes.routesOf(it) })
        }
        assertEquals(5, NewTab.entries.size); assertEquals(listOf("Dziś", "Dieta", "Kuchnia", "Trening", "Postępy"), NewTab.entries.map { it.title })
    }

    @Test fun `zakladki zawieraja podekrany z planu - Trening Sila i Cardio, Postepy Cialo Check-in Trener AI, Dieta Produkty`() {
        assertEquals(listOf(AppRoute.STRENGTH, AppRoute.CARDIO), Routes.routesOf(NewTab.TRAINING))
        assertEquals(listOf(AppRoute.BODY, AppRoute.TRAINING_HISTORY, AppRoute.CHECKIN, AppRoute.COACH, AppRoute.GOALS), Routes.routesOf(NewTab.PROGRESS))
        assertEquals(AppRoute.PRODUCTS, Routes.routesOf(NewTab.DIET)[1]); assertEquals(NewTab.TODAY, Routes.tabOf(AppRoute.SETTINGS))
    }

    @Test fun `stary pasek - indeksy modulow jak dotad, trasy spoza modulow nie podswietlaja zadnej zakladki`() {
        modules.forEachIndexed { i, id -> assertEquals(i, Routes.legacyIndex(Routes.fromId(id)!!, modules)) }
        for (r in listOf(AppRoute.COACH, AppRoute.SETTINGS, AppRoute.PRODUCTS)) assertEquals(modules.size, Routes.legacyIndex(r, modules))
    }

    // ---------- ścieżki krytyczne ----------

    @Test fun `Udostepnij - tekst z innej aplikacji otwiera Produkty w zakladce Dieta`() {
        val s = RouteState(); s.go(Routes.fromId("products")!!)
        assertEquals(AppRoute.PRODUCTS, s.current); assertEquals(NewTab.DIET, Routes.tabOf(s.current))
    }

    @Test fun `Check-in - skrot z Dzis i start z powiadomienia`() {
        val fresh = RouteState()                                         // powiadomienie otwiera MainActivity bez trasy: aplikacja startuje na Dziś (jak dotąd)
        assertEquals(AppRoute.TODAY, fresh.current)
        fresh.go(Routes.fromId("checkin")!!)                             // skrót „Otwórz Check-in” na ekranie Dziś
        assertEquals(AppRoute.CHECKIN, fresh.current); assertEquals(NewTab.PROGRESS, Routes.tabOf(fresh.current))
    }

    @Test fun `otwarcie przepisu w Kuchni przechodzi do zakladki Kuchnia`() {
        val s = RouteState(AppRoute.PRODUCTS); s.go(Routes.fromId("kitchen")!!)
        assertEquals(AppRoute.KITCHEN, s.current); assertEquals(NewTab.KITCHEN, Routes.tabOf(s.current))
    }

    @Test fun `Produkty - edycja, zdjecia i nowy produkt z innych ekranow trafiaja do Produktow w Diecie`() {
        for (id in listOf("products:edit:12", "products:photos:Jajka", "products:newname:Ser", "products:new:5900000000000", "products")) {
            val s = RouteState(AppRoute.KITCHEN); s.go(Routes.fromId(id)!!)
            assertEquals(id, AppRoute.PRODUCTS, s.current); assertEquals(NewTab.DIET, Routes.tabOf(s.current))
        }
    }

    @Test fun `powiadomienie GPS otwiera aplikacje bez zmiany trasy - sesja GPS zostaje w Treningu Cardio`() {
        val s = RouteState(AppRoute.CARDIO)
        // powiadomienie usługi GPS (SINGLE_TOP, bez trasy) nie woła go(): bieżąca trasa zostaje
        assertEquals(AppRoute.CARDIO, s.current); assertEquals(NewTab.TRAINING, Routes.tabOf(s.current))
        assertEquals(AppRoute.CARDIO, Routes.routesOf(NewTab.TRAINING)[1])
    }

    @Test fun `stuknieto zakladke - wraca do ostatniej trasy zakladki, Dzis zamyka Ustawienia, ta sama zakladka bez zmian`() {
        val s = RouteState()
        s.selectTab(NewTab.TRAINING); assertEquals(AppRoute.STRENGTH, s.current)
        s.go(AppRoute.CARDIO); s.selectTab(NewTab.DIET); assertEquals(AppRoute.NUTRITION, s.current)
        s.selectTab(NewTab.TRAINING); assertEquals("bez aktywnej sesji GPS Trening otwiera Siłę (decyzja 2026-11-28; dawniej pamiętał Cardio)", AppRoute.STRENGTH, s.current)
        s.selectTab(NewTab.TRAINING); assertEquals("ta sama zakładka nic nie zmienia", AppRoute.STRENGTH, s.current)
        s.go(AppRoute.SETTINGS); assertEquals(NewTab.TODAY, Routes.tabOf(s.current))
        s.selectTab(NewTab.DIET); assertEquals(AppRoute.NUTRITION, s.current)
        s.selectTab(NewTab.TODAY); assertEquals("Dziś z innej zakładki otwiera Dziś, nie Ustawienia", AppRoute.TODAY, s.current)
        s.go(AppRoute.SETTINGS); assertEquals(NewTab.TODAY, Routes.tabOf(s.current))
        s.selectTab(NewTab.TODAY); assertEquals("Dziś zamyka Ustawienia", AppRoute.TODAY, s.current)
        s.selectTab(NewTab.PROGRESS); assertEquals(AppRoute.BODY, s.current)
    }

    @Test fun `stuknieta Dieta zawsze otwiera Dziennik, takze po Produktach i z wnetrza zakladki, a inne zakladki pamietaja podekran`() {
        val s = RouteState()
        s.selectTab(NewTab.DIET); s.go(AppRoute.PRODUCTS); assertEquals(AppRoute.PRODUCTS, s.current)
        s.selectTab(NewTab.TRAINING); s.selectTab(NewTab.DIET); assertEquals("z innej zakładki: Dziennik, nie ostatnie Produkty", AppRoute.NUTRITION, s.current)
        s.go(AppRoute.PRODUCTS); s.selectTab(NewTab.DIET); assertEquals("z wnętrza zakładki (Produkty): Dziennik", AppRoute.NUTRITION, s.current)
        s.go(AppRoute.CARDIO); s.selectTab(NewTab.TODAY); s.selectTab(NewTab.TRAINING); assertEquals("Trening bez sesji GPS otwiera Siłę (nie pamięta Cardio)", AppRoute.STRENGTH, s.current)
    }

    @Test fun `check-in poranny - today colon checkin - to trasa zakladki Dzis, bez podekranow i bez zmiany starego paska`() {
        assertEquals(AppRoute.MORNING, Routes.fromId("today:checkin")); assertEquals(NewTab.TODAY, Routes.tabOf(AppRoute.MORNING))
        assertEquals("zakładka Dziś nadal ma jedną trasę w przełączniku", listOf(AppRoute.TODAY), Routes.routesOf(NewTab.TODAY))
        assertEquals("poza starym paskiem: żadna zakładka nie podświetlona", 7, Routes.legacyIndex(AppRoute.MORNING, listOf("today", "strength", "cardio_gps", "nutrition", "kitchen", "body_eval", "checkin")))
        val s = RouteState(); s.go(AppRoute.MORNING); assertEquals(AppRoute.MORNING, s.current)
        s.go(AppRoute.TODAY); s.selectTab(NewTab.TODAY); assertEquals("wstecz = Dziś", AppRoute.TODAY, s.current)
        val today = File("src/main/java/com/bioos/modules/today/TodayModule.kt").readText()
        assertTrue("Zmień na zwiniętej karcie otwiera pełny ekran", "navigateTo(com.bioos.ui.nav.AppRoute.MORNING.id)" in today)
    }

    @Test fun `nowa rozmowa z FAB - kitchen colon new - to trasa Kuchni, FAB w Diecie jej uzywa, a Dzis nie ma FAB-a`() {
        assertEquals(AppRoute.KITCHEN, Routes.fromId(Routes.KITCHEN_NEW)); assertEquals("kitchen:new", Routes.KITCHEN_NEW)
        assertEquals(AppRoute.KITCHEN, Routes.fromId("kitchen"))
        val today = File("src/main/java/com/bioos/modules/today/TodayModule.kt").readText()
        val diet = File("src/main/java/com/bioos/modules/nutrition/NutritionModule.kt").readText()
        assertFalse("na Dziś nie ma już FAB-a „Dodaj głosem” (Kuchnia jest w dolnym pasku)", "KITCHEN_NEW" in today || "onOpenKitchen" in today)
        assertTrue("FAB „Dodaj głosem” w Diecie uruchamia dyktowanie na miejscu", "onOpenKitchen = ::launchDietDictation" in diet)
        assertTrue("MainActivity zakłada rozmowę dla trasy", "KitchenEntry.openNew(" in File("src/main/java/com/bioos/MainActivity.kt").readText())
    }

    @Test fun `Trening - aktywna sesja GPS otwiera Cardio, inaczej Sile, Postepy zawsze pierwszy podekran, w tej samej zakladce bez zmian`() {
        var gps = false
        val s = RouteState(gpsActive = { gps })
        s.selectTab(NewTab.TRAINING); assertEquals(AppRoute.STRENGTH, s.current)
        gps = true; s.selectTab(NewTab.TODAY); s.selectTab(NewTab.TRAINING); assertEquals("trwa sesja GPS", AppRoute.CARDIO, s.current)
        s.go(AppRoute.STRENGTH); s.selectTab(NewTab.TRAINING); assertEquals("w tej samej zakładce nic się nie zmienia", AppRoute.STRENGTH, s.current)
        s.selectTab(NewTab.PROGRESS); s.go(AppRoute.CHECKIN); s.selectTab(NewTab.TODAY); s.selectTab(NewTab.PROGRESS)
        assertEquals("Postępy: pierwszy podekran, nie pamięć", Routes.routesOf(NewTab.PROGRESS).first(), s.current)
        gps = false; s.selectTab(NewTab.DIET); s.selectTab(NewTab.TRAINING); assertEquals("sesja zakończona", AppRoute.STRENGTH, s.current)
    }

    @Test fun `Pomiar HRV - trasa today hrv w zakladce Dzis, poza przelacznikiem podekranow, wstecz wraca na poprzedni ekran`() {
        assertEquals(AppRoute.HRV, Routes.fromId("today:hrv")); assertEquals(NewTab.TODAY, Routes.tabOf(AppRoute.HRV))
        assertEquals("poza starym paskiem: żadna zakładka nie podświetlona", 7, Routes.legacyIndex(AppRoute.HRV, listOf("today", "strength", "cardio_gps", "nutrition", "kitchen", "body_eval", "checkin")))
        val s = RouteState(); s.go(AppRoute.MORNING); s.go(AppRoute.HRV); assertEquals(AppRoute.HRV, s.current)
        s.back(); assertEquals("wstecz = poprzedni ekran (check-in poranny)", AppRoute.MORNING, s.current)
        val t = RouteState(); t.go(AppRoute.HRV); t.back(); assertEquals("z Dziś przez kartę: wraca na Dziś", AppRoute.TODAY, t.current)
        val u = RouteState(AppRoute.HRV); u.back(); assertEquals("bez historii: Dziś", AppRoute.TODAY, u.current)
        val v = RouteState(); v.go(AppRoute.HRV); v.selectTab(NewTab.TODAY); assertEquals("stuknięcie Dziś zamyka planszę", AppRoute.TODAY, v.current)
    }

    @Test fun `Atlas - trasa trening atlas w zakladce Trening, poza przelacznikiem Sila Cardio, wstecz i stuknieta zakladka wracaja`() {
        assertEquals(AppRoute.ATLAS, Routes.fromId("trening:atlas")); assertEquals(NewTab.TRAINING, Routes.tabOf(AppRoute.ATLAS))
        assertEquals("przełącznik zostaje dwuelementowy", listOf(AppRoute.STRENGTH, AppRoute.CARDIO), Routes.routesOf(NewTab.TRAINING))
        val s = RouteState(); s.go(AppRoute.STRENGTH); s.go(AppRoute.ATLAS); assertEquals(AppRoute.ATLAS, s.current)
        s.back(); assertEquals("wstecz = Siła", AppRoute.STRENGTH, s.current)
        val t = RouteState(); t.go(AppRoute.STRENGTH); t.go(AppRoute.ATLAS); t.selectTab(NewTab.TRAINING); assertEquals("stuknięcie Trening na Atlasie wraca do pierwszego ekranu zakładki", AppRoute.STRENGTH, t.current)
        val u = RouteState(); u.go(AppRoute.ATLAS); u.selectTab(NewTab.TODAY); assertEquals(AppRoute.TODAY, u.current)
    }

    @Test fun `Wstecz po przejsciu przez trzy ekrany wraca do Dzis i nie zapetla sie miedzy zakladkami`() {
        val s = RouteState()
        s.selectTab(NewTab.DIET); assertEquals(AppRoute.NUTRITION, s.current)
        s.selectTab(NewTab.TRAINING); assertEquals(AppRoute.STRENGTH, s.current)
        s.back(); assertEquals("pierwsze Wstecz wraca do poprzedniego ekranu (Dieta)", AppRoute.NUTRITION, s.current)
        s.back(); assertEquals("drugie Wstecz wraca na Dziś zamiast zapętlać Dieta ↔ Siła", AppRoute.TODAY, s.current)
    }
}
