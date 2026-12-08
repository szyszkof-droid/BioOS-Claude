package com.bioos.core.ai

/** Komunikaty, gdy nie ma kompletnych kalorii i makro: nic nie jest zapisywane, a użytkownik dostaje drogę dalej (zamiast wymyślonych liczb). */
object AiMessages {
    const val INCOMPLETE = "Nie udało się ustalić kalorii i makro (brak połączenia z AI albo niepełna odpowiedź) — nic nie zapisano. Dodaj posiłek w Kuchni (czat, z bazą produktów) albo użyj Moich dań i przepisów."
    const val NO_MENU = "Nie udało się ułożyć jadłospisu (brak połączenia z AI albo niepełne dane). Użyj Moich dań i przepisów."
    const val NO_AI_SUGGESTION = "Brak połączenia z AI — użyj Moich dań i przepisów."
}
