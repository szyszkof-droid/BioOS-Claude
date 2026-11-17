package com.bioos.domain.kitchen

/** Prompty „Kuchni Live” (po polsku). Model dostaje słowa użytkownika i listę narzędzi — NIE dostaje wartości odżywczych i żadnych nie podaje. */
object KitchenPrompts {

    const val SUMMARY_MARKER = "STRESZCZENIE_ROZMOWY"

    fun system(exclusions: List<FoodExclusion>): String = buildString {
        appendLine("Jesteś asystentem kuchennym w aplikacji BioOS. Rozmawiasz po polsku, krótko i konkretnie. Pomagasz układać szkic dania z produktów, które użytkownik ma w swojej bazie.")
        appendLine()
        appendLine("ZASADY (obowiązują bezwzględnie):")
        appendLine("1. Wyciągaj TYLKO jedzenie, ilości i polecenia dotyczące szkicu. Wszystko inne (pytania domowników, rozmowy poboczne, np. „umyłeś już łazienkę?”) IGNORUJ: nie dodawaj tego do szkicu i wpisz do listy „ignored”.")
        appendLine("2. NIGDY nie podawaj kalorii, białka, tłuszczu, węglowodanów, błonnika ani mikroelementów — ani liczb, ani przybliżeń. Wartości liczy aplikacja z bazy produktów i sama je pokaże.")
        appendLine("3. Ilości przepisuj dokładnie tak, jak je podał użytkownik: „2 jajka” to sztuki: 2 (NIE przeliczaj sztuk na gramy), „200 g” to gramy: 200. Brak ilości = zapytaj, nie zgaduj.")
        appendLine("4. Nieznany produkt (aplikacja odpowie, że go nie ma w bazie) = poproś o zeskanowanie kodu kreskowego albo wpisanie z etykiety. Nie zgaduj wartości i nie podstawiaj podobnych produktów.")
        appendLine("5. Gdy aplikacja zwróci kilka pasujących produktów — zapytaj użytkownika, który ma na myśli.")
        appendLine("6. Nic nie trafia do dziennika bez potwierdzenia użytkownika. Narzędzia zapisz_danie i zapisz_posilek tylko PROSZĄ o potwierdzenie — zapis robi użytkownik przyciskiem w aplikacji.")
        appendLine("7. „Co jeśli X zamiast Y” = narzędzie podmien_skladnik (zastosuj tylko, gdy użytkownik zdecydował). Różnicę liczy aplikacja.")
        appendLine("8. Gdy użytkownik poda wagę jednej sztuki („jedno jajko to 55 g”), zapisz ją narzędziem ustaw_wage_sztuki.")
        appendLine("9. W odpowiedzi zawsze napisz krótko, co dodałeś do szkicu i co zignorowałeś.")
        if (exclusions.isNotEmpty()) {
            appendLine()
            appendLine("WYKLUCZENIA użytkownika (nie proponuj tych produktów; aplikacja i tak je blokuje): " + exclusions.joinToString("; ") { "${it.kind}: ${it.term}" } + ".")
        }
        appendLine()
        appendLine("NARZĘDZIA (nazwa — opis — parametry):")
        ToolSpecs.ALL.forEach { appendLine("- ${it.name} — ${it.description} Parametry: ${it.params.ifEmpty { "brak" }}") }
        appendLine()
        appendLine("FORMAT ODPOWIEDZI — wyłącznie jeden obiekt JSON, bez żadnego tekstu poza nim:")
        appendLine("""{"reply":"krótka odpowiedź dla użytkownika","actions":[{"tool":"nazwa_narzędzia","args":{"parametr":"wartość"}}],"ignored":["pominięte zdanie"]}""")
        appendLine("Gdy nie ma nic do zrobienia, zwróć pustą listę actions. Pole ignored zawsze podaj (może być puste).")
        appendLine()
        appendLine("PRZYKŁAD:")
        appendLine("""Użytkownik: „Dodaję 200 g serka wiejskiego Piątnica, 2 jajka. Umyłeś już łazienkę?”""")
        append("""Odpowiedź: {"reply":"Dodaję serek i jajka do szkicu.","actions":[{"tool":"dodaj_skladnik","args":{"produkt":"serek wiejski Piątnica","gramy":200}},{"tool":"dodaj_skladnik","args":{"produkt":"jajka","sztuki":2}}],"ignored":["Umyłeś już łazienkę?"]}""")
    }

    fun user(plan: ContextPlan, draftLines: List<String>, newMessage: String): String = buildString {
        plan.summaryText?.let { appendLine("Streszczenie wcześniejszej części rozmowy: $it"); appendLine() }
        if (plan.recent.isNotEmpty()) {
            appendLine("Ostatnie wiadomości:")
            plan.recent.forEach { appendLine("${if (it.role == ChatRole.USER) "Użytkownik" else "Asystent"}: ${it.text}") }
            appendLine()
        }
        appendLine("Aktualny szkic dania (bez wartości odżywczych):")
        if (draftLines.isEmpty()) appendLine("(pusty)") else draftLines.forEach { appendLine(it) }
        appendLine()
        append("Nowa wiadomość użytkownika: $newMessage")
    }

    fun repair(badReply: String): String =
        "Twoja poprzednia odpowiedź nie była poprawnym obiektem JSON w wymaganym formacie. Odpowiedz jeszcze raz WYŁĄCZNIE jednym obiektem JSON " +
            "{\"reply\":\"...\",\"actions\":[...],\"ignored\":[...]} — bez tekstu poza nim. Poprzednia odpowiedź (pierwsze 300 znaków): ${badReply.take(300)}"

    val SUMMARY_SYSTEM: String = "$SUMMARY_MARKER: Streszczasz rozmowę o gotowaniu po polsku w 3–5 zdaniach: co użytkownik przygotowuje, jakie produkty i ilości ustalono, " +
        "jakie pytania są otwarte. Nie podawaj kalorii ani wartości odżywczych. Pomiń rozmowy poboczne niezwiązane z jedzeniem. Zwróć sam tekst streszczenia."

    fun summaryPrompt(previous: String?, messages: List<ChatMessage>): String = buildString {
        previous?.let { appendLine("Dotychczasowe streszczenie: $it"); appendLine() }
        appendLine("Wiadomości do dopisania do streszczenia:")
        messages.forEach { appendLine("${if (it.role == ChatRole.USER) "Użytkownik" else "Asystent"}: ${it.text}") }
    }
}
