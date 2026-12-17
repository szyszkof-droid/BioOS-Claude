package com.bioos.ui.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Trasy aplikacji (zamiast indeksów zakładek). Jedno miejsce, które wie, jaki ekran kryje się pod identyfikatorem trasy (`navigateTo("checkin")`, „products:edit:…”, Udostępnij…)
 * i do której zakładki NOWEGO interfejsu należy. Dotychczasowy pasek (7 zakładek + ikony) mapuje trasy na indeksy modułów przez [Routes.legacyIndex].
 */
enum class AppRoute(val id: String) {
    TODAY("today"), STRENGTH("strength"), CARDIO("cardio_gps"), NUTRITION("nutrition"), KITCHEN("kitchen"), BODY("body_eval"), CHECKIN("checkin"),
    /** Trener AI (dotąd ikona górnego paska). */
    GOALS("progress:goals"), COACH("coach"), TRAINING_HISTORY("progress:training-history"),
    SETTINGS("settings"),
    /** Produkty i dania (dotąd ikona górnego paska); w nowym interfejsie należy do zakładki Dieta. */
    PRODUCTS("products"), SUPPLEMENTS("nutrition:supplements"),
    /** „Dziś: check-in poranny” (2g1): pełny ekran z tym samym komponentem co karta „Poranek”; należy do zakładki Dziś, wstecz = Dziś. */
    MORNING("today:checkin"),
    /** „Pomiar HRV” (3.1): osobna plansza z tym samym `MorningHrvService`; należy do zakładki Dziś, wstecz = poprzedni ekran ([RouteState.back]). */
    HRV("today:hrv"),
    /** „Atlas ćwiczeń” (3.2): osobna plansza w zakładce Trening, poza przełącznikiem Siła | Cardio i GPS; wstecz = poprzedni ekran. */
    ATLAS("trening:atlas")
}

/** Pięć zakładek nowego interfejsu: Dziś, Dieta, Kuchnia, Trening, Postępy (Ustawienia = ikona na Dziś). */
enum class NewTab(val title: String) { TODAY("Dziś"), DIET("Dieta"), KITCHEN("Kuchnia"), TRAINING("Trening"), PROGRESS("Postępy") }

object Routes {
    private val byId = AppRoute.entries.associateBy { it.id }

    /** Trasa z identyfikatora używanego przez moduły i ekrany (`navigateTo`), także z przedrostkiem „products:…” (edycja, zdjęcia, nowy produkt). Null = nieznany identyfikator. */
    fun fromId(id: String): AppRoute? = byId[id] ?: when {
        id.startsWith("products:") -> AppRoute.PRODUCTS
        id.startsWith("kitchen:") -> AppRoute.KITCHEN        // „kitchen:new” = nowa rozmowa w Kuchni (FAB „Dodaj głosem” na Dziś i w Diecie)
        else -> null
    }

    /** Identyfikator trasy: Kuchnia z NOWĄ rozmową (pusta rozmowa znika po wyjściu — `purgeEmptyKitchenConversations`). */
    const val KITCHEN_NEW = "kitchen:new"

    /** Zakładka nowego interfejsu, do której należy trasa. */
    fun tabOf(route: AppRoute): NewTab = when (route) {
        AppRoute.TODAY, AppRoute.SETTINGS, AppRoute.MORNING, AppRoute.HRV -> NewTab.TODAY
        AppRoute.NUTRITION, AppRoute.PRODUCTS, AppRoute.SUPPLEMENTS -> NewTab.DIET
        AppRoute.KITCHEN -> NewTab.KITCHEN
        AppRoute.STRENGTH, AppRoute.CARDIO, AppRoute.ATLAS -> NewTab.TRAINING
        AppRoute.GOALS, AppRoute.BODY, AppRoute.TRAINING_HISTORY, AppRoute.CHECKIN, AppRoute.COACH -> NewTab.PROGRESS
    }

    /** Trasy zakładki w kolejności przełącznika podekranów (jedna trasa = zakładka bez przełącznika). */
    fun routesOf(tab: NewTab): List<AppRoute> = when (tab) {
        NewTab.TODAY -> listOf(AppRoute.TODAY)
        NewTab.DIET -> listOf(AppRoute.NUTRITION, AppRoute.PRODUCTS, AppRoute.SUPPLEMENTS)
        NewTab.KITCHEN -> listOf(AppRoute.KITCHEN)
        NewTab.TRAINING -> listOf(AppRoute.STRENGTH, AppRoute.CARDIO)
        NewTab.PROGRESS -> listOf(AppRoute.BODY, AppRoute.TRAINING_HISTORY, AppRoute.CHECKIN, AppRoute.COACH, AppRoute.GOALS)
    }

    /** Etykieta przełącznika podekranów. */
    fun subLabel(route: AppRoute): String = when (route) {
        AppRoute.NUTRITION -> "Dziennik"; AppRoute.PRODUCTS -> "Produkty i dania"; AppRoute.SUPPLEMENTS -> "Suplementy i mikro"
        AppRoute.STRENGTH -> "Siła"; AppRoute.CARDIO -> "Cardio i GPS"
        AppRoute.BODY -> "Ciało"; AppRoute.CHECKIN -> "Check-in"; AppRoute.COACH -> "Trener AI"
        AppRoute.GOALS -> "Cele"
        AppRoute.TRAINING_HISTORY -> "Historia"
        AppRoute.TODAY -> "Dziś"; AppRoute.KITCHEN -> "Kuchnia"; AppRoute.SETTINGS -> "Ustawienia"; AppRoute.MORNING -> "Check-in poranny"; AppRoute.HRV -> "Pomiar HRV"; AppRoute.ATLAS -> "Atlas ćwiczeń"
    }

    /** Indeks w dotychczasowym pasku (kolejność modułów); trasy spoza modułów (Trener AI, Ustawienia, Produkty) = [moduleIds].size, czyli żadna zakładka nie jest podświetlona (jak dotąd). */
    fun legacyIndex(route: AppRoute, moduleIds: List<String>): Int = moduleIds.indexOf(route.id).takeIf { it >= 0 } ?: moduleIds.size
}

/**
 * Stan nawigacji: bieżąca trasa i ostatnia trasa w każdej zakładce (powrót do zakładki wraca tam, gdzie użytkownik był, np. Trening → Cardio).
 */
class RouteState(start: AppRoute = AppRoute.TODAY, private val gpsActive: () -> Boolean = { false }) {
    var current: AppRoute by mutableStateOf(start); private set
    private val last = HashMap<NewTab, AppRoute>()
    /** Ekran, z którego przeszliśmy do bieżącego (dla [back]). */
    private var previous: AppRoute? = null

    companion object {
        fun saver(gpsActive: () -> Boolean) = androidx.compose.runtime.saveable.listSaver<RouteState, String>(
            save = { nav -> listOf(nav.current.id, nav.previous?.id.orEmpty()) + nav.last.values.map { it.id } },
            restore = { ids ->
                RouteState(Routes.fromId(ids.first()) ?: AppRoute.TODAY, gpsActive).apply {
                    previous = Routes.fromId(ids[1])
                    ids.drop(2).mapNotNull(Routes::fromId).forEach { last[Routes.tabOf(it)] = it }
                }
            }
        )
    }

    init { last[Routes.tabOf(start)] = start }

    internal var deferNavigation: ((AppRoute) -> Boolean)? = null

    fun go(route: AppRoute) {
        if (route == current || deferNavigation?.invoke(route) == true) return
        val curTab = Routes.tabOf(current)
        val nextTab = Routes.tabOf(route)
        val sameTabSubSwitch = curTab == nextTab && current in Routes.routesOf(curTab) && route in Routes.routesOf(nextTab)
        if (!sameTabSubSwitch) previous = current
        current = route
        last[nextTab] = route
    }

    /** Wstecz: wraca do poprzedniego ekranu (bez nadpisywania historii w pętlę), a przy kolejnym Wstecz lub bez historii — na Dziś. */
    fun back() {
        val target = previous?.takeIf { it != current } ?: AppRoute.TODAY
        if (target == current || deferNavigation?.invoke(target) == true) return
        previous = null
        current = target
        last[Routes.tabOf(target)] = target
    }

    /** Stuknięcie zakładki w pasku: ostatnia trasa tej zakładki albo pierwsza z jej listy; stuknięcie zakładki, w której już jesteśmy, nic nie zmienia (wyjątek: Dziś zamyka Ustawienia). */
    fun selectTab(tab: NewTab) {
        // „Dziś” ZAWSZE otwiera ekran główny (nie wraca do ostatnio otwartych Ustawień po przejściu z innej zakładki)
        if (tab == NewTab.TODAY) { go(AppRoute.TODAY); return }
        // „Dieta” ZAWSZE otwiera Dziennik (nie ostatnio używane Produkty); pamięć podekranów w pozostałych zakładkach bez zmian
        if (tab == NewTab.DIET) { go(Routes.routesOf(tab).first()); return }
        // wejście w Postępy z innej zakładki: pierwszy podekran (nie pamięć); Trening: trwająca sesja GPS => Cardio, inaczej Siła (decyzja 2026-11-28, zastępuje pamięć podekranu)
        if (Routes.tabOf(current) != tab) {
            if (tab == NewTab.PROGRESS) { go(Routes.routesOf(tab).first()); return }
            if (tab == NewTab.TRAINING) { go(if (gpsActive()) AppRoute.CARDIO else AppRoute.STRENGTH); return }
        }
        if (Routes.tabOf(current) == tab) {
            if (tab == NewTab.TODAY) go(AppRoute.TODAY)
            else if (current !in Routes.routesOf(tab)) go(Routes.routesOf(tab).first())   // plansza bez własnego podekranu (Atlas): stuknięcie zakładki wraca do jej pierwszego ekranu
            return
        }   // w tej samej zakładce zostajemy, tylko Dziś zamyka Ustawienia
        go(last[tab] ?: Routes.routesOf(tab).first())
    }
}

internal val LocalRouteState = androidx.compose.runtime.staticCompositionLocalOf<RouteState?> { null }
