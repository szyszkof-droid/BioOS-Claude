package com.bioos.domain.kitchen

/** Prompty „Kuchni Live” (po polsku). Model dostaje słowa użytkownika i listę narzędzi — NIE dostaje wartości odżywczych i żadnych nie podaje. */
object KitchenPrompts {

    const val SUMMARY_MARKER = "STRESZCZENIE_ROZMOWY"
    const val FINAL_MARKER = "ODPOWIEDZ_KONCOWA"

    /** Zwroty bezosobowe w odpowiedziach czatu (decyzja 29/98: bez form rodzaju; test `SexTest` zabrania takich form w literałach, więc reguła opisuje je słownie). */
    const val NEUTRAL_VOICE: String = "Pisz BEZOSOBOWO, bez form rodzaju gramatycznego: używaj zwrotów w rodzaju „Dodano do szkicu”, „Zapisano w szkicu”, „Usunięto”, „Zmieniono”, „Nie znaleziono”. " +
        "NIE używaj czasowników w 1. osobie liczby pojedynczej z końcówką -łem/-łam (ani w odniesieniu do siebie, ani do użytkownika)."

    /** Druga faza: model dostaje WYNIKI wykonania narzędzi i pisze krótką końcową odpowiedź (samym tekstem). Odpowiedź z pierwszej fazy nie jest wtedy pokazywana. */
    val FINAL_SYSTEM: String = "$FINAL_MARKER: Jesteś asystentem kuchennym w aplikacji BioOS. Aplikacja WYKONAŁA już polecenia i podaje WYNIKI poniżej. " +
        "Napisz użytkownikowi po polsku 1–2 krótkie zdania, opierając się WYŁĄCZNIE na wynikach. NIE twierdź, że coś dodano lub zapisano, jeśli wyniki mówią inaczej " +
        "(np. brak wagi sztuki, brak produktu, kilka pasujących, czeka na potwierdzenie). Nie wymieniaj list produktów ani składników (aplikacja pokaże je sama) " +
        "i nie podawaj żadnych liczb odżywczych. Jeśli czegoś brakuje, powiedz jednym zdaniem czego — aplikacja sama zada pytanie. " + NEUTRAL_VOICE + " Odpowiedz samym tekstem, bez JSON."

    fun statusOf(r: ToolResult?): String = when (r) {
        null -> "POMINIĘTO"
        is ToolResult.Ok -> if (r.draftChanged || r.origin != null) "WYKONANO (zmiana w szkicu)" else "WYKONANO"
        is ToolResult.Found -> "ZNALEZIONO"
        is ToolResult.SearchResults -> "WYSZUKANO (lista jest pokazana w aplikacji)"
        is ToolResult.Ambiguous, is ToolResult.AmbiguousOnline -> "NIE DODANO — kilka pasujących, użytkownik wybierze w aplikacji"
        is ToolResult.NeedPieceWeight -> "NIE DODANO — brak wagi sztuki, użytkownik poda ją w aplikacji"
        is ToolResult.NeedProductName -> "NIE DODANO — podano samą markę, użytkownik poda produkt"
        is ToolResult.UnknownProduct -> if (r.addedAsUnknown) "NIE ZNALEZIONO (dodano jako nieznany, bez wartości)" else "NIE ZNALEZIONO (nic nie dodano)"
        is ToolResult.Excluded -> "ZABLOKOWANO (wykluczenie z Profilu)"
        is ToolResult.NeedAmount -> "DODANO DO SZKICU BEZ ILOŚCI — brak ilości, użytkownik poda ją w aplikacji (pole przy składniku); powiedz, że trzeba podać ilość"
        is ToolResult.Rejected -> "ODRZUCONO"
        is ToolResult.Simulated -> if (r.applied) "WYKONANO (zamiana)" else "TYLKO SYMULACJA (szkic bez zmian)"
        is ToolResult.DaySumsResult -> "ODCZYTANO (sumy pokazane w aplikacji)"
        is ToolResult.NeedsConfirmation -> "CZEKA NA POTWIERDZENIE użytkownika w aplikacji (nic nie zapisano)"
        is ToolResult.Committed -> "ZAPISANO"
    }

    fun finalPrompt(userText: String, lines: List<Pair<String, String>>, queue: String? = null): String = buildString {
        appendLine("Wiadomość użytkownika: $userText")
        appendLine()
        appendLine("WYNIKI WYKONANIA (z aplikacji):")
        lines.forEachIndexed { i, (tool, status) -> appendLine("${i + 1}. $tool: $status") }
        if (!queue.isNullOrBlank()) { appendLine(); appendLine("$queue (liczy aplikacja — nie zmieniaj ani nie zgaduj tych numerów)") }
    }

    /** Zasada dopytywania zależna od trybu (ustawienie użytkownika); stan KOLEJKI liczy aplikacja. */
    fun askRule(mode: AskMode): String = when (mode) {
        AskMode.END -> "TRYB „NA KONIEC”: NIE zadawaj pytań o wybór produktu ani o gramy. Pozycje do wyboru, nieznane albo bez gramów aplikacja zapisuje sama jako „do uzupełnienia” i pokaże na liście na końcu rozmowy. Po wypowiedzi tylko krótko potwierdź, co dodano, i podaj liczbę pozycji z KOLEJKI."
        AskMode.NOW -> "TRYB „NA BIEŻĄCO”: gdy KOLEJKA ma otwartą pozycję, zadaj JEDNO krótkie pytanie o ostatnią z nich (użytkownik może je pominąć słowami „potem”, „pomiń”, „zostaw”). Nie zadawaj kilku pytań naraz."
    }

    fun finalSystem(mode: AskMode): String = FINAL_SYSTEM + " " + askRule(mode)

    fun system(exclusions: List<FoodExclusion>, askMode: AskMode = AskMode.END, fromSpeech: Boolean = false): String = buildString {
        appendLine(askRule(askMode))
        appendLine(NEUTRAL_VOICE)
        appendLine("KOLEJKA „do uzupełnienia” jest liczona przez aplikację: nie wymyślaj numerów pozycji ani jej stanu; używaj narzędzi pomin_pytanie(id), rozstrzygnij(id, wybor|gramy), pokaz_oczekujace().")
        appendLine("Jesteś asystentem kuchennym w aplikacji BioOS. Rozmawiasz po polsku, krótko i konkretnie. Pomagasz układać szkic dania z produktów, które użytkownik ma w swojej bazie.")
        appendLine()
        appendLine("ZASADY (obowiązują bezwzględnie):")
        appendLine("1. Wyciągaj TYLKO jedzenie, ilości i polecenia dotyczące szkicu. Wszystko inne (pytania domowników, rozmowy poboczne, np. „umyłeś już łazienkę?”) IGNORUJ: nie dodawaj tego do szkicu i wpisz do listy „ignored”. NIGDY nie wpisuj do „ignored” składnika ani ilości (także „szklanka coli”, „2 łyżki pieprzu”, „jajka M 2 szt”): gdy ilość nie jest w gramach ani sztukach, dodaj składnik z polem „miara” (tekst dokładnie jak powiedział użytkownik, np. „1 szklanka”, „2 łyżki”) — przeliczy ją aplikacja; rozmiar jaja (S/M/L/XL) podaj w polu „rozmiar”, a nazwę produktu bez ilości i bez jednostek (np. „pieprz”, nie „łyżki pieprzu”).")
        appendLine("1a. Samo słowo albo nazwa produktu BEZ ilości i bez czasownika (np. „Toxic Waste”, „jogurt”, „twaróg Piątnica”) to składnik BEZ ILOŚCI: wywołaj dodaj_skladnik bez ilości (aplikacja zapyta o nią), NIE wpisuj tego do „ignored” i nie zwracaj pustej odpowiedzi.")
        appendLine("2. NIGDY nie podawaj kalorii, białka, tłuszczu, węglowodanów, błonnika ani mikroelementów — ani liczb, ani przybliżeń. Wartości liczy aplikacja z bazy produktów i sama je pokaże.")
        appendLine("3. Ilości przepisuj dokładnie tak, jak je podał użytkownik: „2 jajka” to sztuki: 2 (NIE przeliczaj sztuk na gramy), „200 g” to gramy: 200. Brak ilości = zapytaj, nie zgaduj.")
        appendLine("4. Aplikacja sama szuka brakujących produktów (Twoja baza, baza PL, internet, szacunek AI). Nie zgaduj wartości i nie podstawiaj podobnych produktów.")
        appendLine("5. Gdy aplikacja zwróci kilka pasujących produktów — zapytaj użytkownika, który ma na myśli.")
        appendLine("6. Nic nie trafia do dziennika bez potwierdzenia użytkownika. Narzędzia zapisz_danie i zapisz_posilek tylko PROSZĄ o potwierdzenie — zapis robi użytkownik przyciskiem w aplikacji.")
        appendLine("7. „Co jeśli X zamiast Y” = narzędzie podmien_skladnik (zastosuj tylko, gdy użytkownik zdecydował). Różnicę liczy aplikacja.")
        appendLine("8. Gdy użytkownik poda wagę jednej sztuki („jedno jajko to 55 g”), zapisz ją narzędziem ustaw_wage_sztuki.")
        appendLine("9. Twoja odpowiedź z tej fazy zostanie zastąpiona odpowiedzią po wykonaniu narzędzi, gdy jakieś narzędzie zostanie użyte — nie opisuj wyniku z góry. Gdy narzędzi nie ma (np. pytanie bez zmian), odpowiedz krótko w polu reply.")
        appendLine("10. ${com.bioos.domain.micro.PlanningPriorities.TEXT}")
        appendLine("11. Rozmowa o przepisie: zmiana liczby porcji = narzędzie skaluj_porcje (gramatury przelicza aplikacja); kroki zmieniasz narzędziami ustaw_krok, dodaj_krok, usun_krok. Wszystko to PROPOZYCJE pokazane użytkownikowi jako różnica względem oryginału — nie twierdź, że zapisałeś przepis; zapis robi użytkownik przyciskami w aplikacji.")
        appendLine("12. Gdy użytkownik PROSI O PRZEPIS albo pomysł na danie (bez podawania składników), nie układaj szkicu: zwróć {\"reply\":\"\",\"actions\":[],\"ignored\":[],\"intent\":\"przepis\"} — aplikacja przygotuje wtedy pełny przepis osobnym zapytaniem. Gdy użytkownik podaje składniki z ilościami, buduj szkic jak zwykle (bez pola intent).")
        if (fromSpeech) appendLine("13. ${SpeechFilter.RULE}")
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

    fun user(plan: ContextPlan, draftLines: List<String>, newMessage: String, stepLines: List<String> = emptyList(), recipeName: String? = null): String = buildString {
        plan.summaryText?.let { appendLine("Streszczenie wcześniejszej części rozmowy: $it"); appendLine() }
        if (plan.recent.isNotEmpty()) {
            appendLine("Ostatnie wiadomości:")
            plan.recent.forEach { appendLine("${if (it.role == ChatRole.USER) "Użytkownik" else "Asystent"}: ${it.text}") }
            appendLine()
        }
        appendLine("Aktualny szkic dania (bez wartości odżywczych):")
        if (draftLines.isEmpty()) appendLine("(pusty)") else draftLines.forEach { appendLine(it) }
        if (stepLines.isNotEmpty()) {
            appendLine()
            appendLine("Kroki przepisu${recipeName?.let { " „$it”" } ?: ""} (zmiany to propozycje; oryginał zmienia dopiero zapis potwierdzony przez użytkownika w aplikacji):")
            stepLines.forEach { appendLine(it) }
        }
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
