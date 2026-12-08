package com.bioos.domain.strength

/**
 * Kiedy ekran Siła pokazuje panele „na żywo” i kartę bloku (czyste reguły, testowalne):
 *  - panel tętna/HRV/przerwy/HRR60 i „TRENER LIVE” tylko przy trwającej sesji ALBO świeżym odczycie z H9 (bez tego pokazywały puste „Brak”/„—”);
 *  - karta „Blok treningowy: tydzień N z M” tylko gdy istnieje plan (blok liczy się od pierwszego odświeżenia niezależnie od planu, więc bez planu mówił „tydzień 2 z 5” bez sensu).
 */
object LivePanels {
    fun liveVisible(sessionActive: Boolean, h9Fresh: Boolean): Boolean = sessionActive || h9Fresh
    fun blockCardVisible(planReady: Boolean, hasBlockWeek: Boolean): Boolean = planReady && hasBlockWeek
}
