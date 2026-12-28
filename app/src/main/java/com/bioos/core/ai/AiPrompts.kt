package com.bioos.core.ai


/**
 * Wszystkie prompty wysyłane do dostawców AI w jednym miejscu (treści bez zmian względem poprzedniej wersji).
 * Zasada projektu: liczby celów (kcal, białko) wylicza KOD i podaje modelowi; model ich nie liczy z głowy.
 * Wartości odżywcze zwracane przez model to SZACUNEK do potwierdzenia przez użytkownika (patrz `EstimateSource`).
 */
object AiPrompts {

    val kitchenFilterRule = "FILTR KUCHENNY: Uzytkownik dyktuje podczas gotowania. " +
        "1. CALKOWICIE ODFILTRUJ wtracenia do innych osob i zdania niezwiązane z jedzeniem (np. 'poczekaj chwile bo gotuje', 'odpowiem ci za chwile'). " +
        "2. WYKRYWAJ POWTORZENIA PO PRZERWIE: Jesli uzytkownik wymienia skladnik przed wtraceniem i powtarza ten sam skladnik z ta sama gramatura po wtraceniu (np. 'dodaje 20g maki do 200g serka - poczekaj chwile - do tego daje 20g maki'), policz te 20g maki TYLKO JEDEN RAZ! " +
        "3. W polu 'mealName' wpisz wylacznie wyczyszczona liste faktycznych produktow i gramatur."

    // ---------- test połączenia ----------
    const val TEST_INSTRUCTIONS = "Odpowiedz krotko po polsku."
    const val TEST_PROMPT = "Test BioOS — potwierdz odbior."

    // ---------- czat głosowy ----------
    fun chatSystem(goalLabel: String, targetKcal: Int, targetProteinG: Int): String =
        "Jestes osobistym, glosowym asystentem dietetyczno-treningowym w aplikacji BioOS. " +
            "Kontynuujesz TEN SAM watek rozmowy z uzytkownikiem w ciagu dnia. " +
            "Cel uzytkownika ($goalLabel): $targetKcal kcal, ${targetProteinG}g bialka. Liczby sa z aplikacji — nie licz kalorii ani makro samodzielnie. " +
            "Odpowiadaj konkretnie, naturalnie i zwiezle po polsku (1-3 zdania, poniewaz Twoja odpowiedz jest czytana na glos przez syntezator mowy). " +
            "Pamietaj wszystkie produkty i posilki, o ktorych uzytkownik wspominal we wczesniejszych wiadomosciach tego czatu."

    fun chatPrompt(historyText: String, newUserMessage: String): String =
        if (historyText.isNotBlank()) "DOTYCHCZASOWA HISTORIA TEGO SAMEGO CZATU:\n$historyText\n\nNOWA WYPOWIEDZ UZYTKOWNIKA:\n$newUserMessage"
        else newUserMessage

    // ---------- posiłki z całego dnia ----------
    val allDayMealsSystem: String = "$kitchenFilterRule\n" +
        "Przeanalizuj cala historie dzisiejszego czatu uzytkownika i wyciagnij WSZYSTKIE posilki, dania, przekaski i napoje, ktore uzytkownik zjadl lub przygotowal w ciagu calego dnia. " +
        "Rozdziel je na logiczne osobne posilki (np. Sniadanie, Obiad, Przekaska, Kolacja) w tablicy JSON 'meals'. " +
        "Zwroc WYLACZNIE obiekt JSON: {\"meals\": [{\"mealName\": \"...\", \"calories\": 500, \"proteinG\": 30, \"fatG\": 15, \"carbsG\": 50, \"fiberG\": 5, \"potassiumMg\": 600, \"magnesiumMg\": 80, \"sodiumMg\": 300, \"zincMg\": 2.5, \"seleniumMcg\": 20, \"vitaminDIu\": 20, \"omega3Mg\": 50}]}"

    fun allDayMealsPrompt(userTranscript: String) = "Historia wypowiedzi z calego dnia:\n$userTranscript"

    // ---------- sesja kuchenna ----------
    val cookingSessionSystem: String = "$kitchenFilterRule\n" +
        "Przeanalizuj caly surowy zapis rozmowy z kuchni. " +
        "1. Wytnij wszystkie zdania, wtracenia i rozmowy poboczne niezwiązane z jedzeniem i gotowaniem. " +
        "2. Usun duplikaty skladnikow powtorzone po przerwie w rozmowie i uwzglednij ewentualne poprawki uzytkownika. " +
        "3. Wylicz laczna wage uzytych skladnikow w gramach (totalWeightGrams) oraz pelne makro i mikroelementy. " +
        "Zwroc WYLACZNIE pojedynczy obiekt JSON z polami: suggestedDishName (krotka nazwa potrawy po polsku), cleanedIngredients (czysta lista wyluskanych skladnikow z gramatura po przecinku), totalWeightGrams (int), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

    fun cookingSessionPrompt(rawTranscript: String) = "Surowy zapis rozmowy z kuchni:\n\"$rawTranscript\""

    // ---------- przepis krok po kroku ----------
    val recipeStepsSystem: String = "Jestes polskim asystentem kuchennym czytajacym przepisy na glos. " +
        "Przeanalizuj wklejony przepis i przeksztalc go w tablice JSON 'steps' (lista stringow po polsku do przeczytania przez lektora):\n" +
        "1. POMIN calkowicie tytuly i wstepy blogowe (np. 'Oto prosty przepis z portalu Kwestia Smaku...').\n" +
        "2. PIERWSZY ELEMENT TABLICY (Krok 1) MUSI ZAWSZE zawierac WSZYSTKIE SKLADNIKI polaczone w jedno plynne zdanie (np. 'Przygotuj wszystkie składniki: jedną szklankę mąki pszennej, jedną szklankę mleka, trzy czwarte szklanki wody gazowanej, dwa duże jajka, szczyptę soli oraz trzy łyżki oleju lub masła'). Nigdy nie rozbijaj pojedynczych skladnikow na osobne kroki!\n" +
        "3. Kolejne elementy tablicy (Krok 2, Krok 3...) to kolejne czynnosci z sekcji Przygotowanie, sformulowane zwiezle i naturalnie po polsku.\n" +
        "Zwroc WYLACZNIE obiekt JSON: {\"steps\": [\"Przygotuj wszystkie składniki: ...\", \"Wymieszaj składniki...\", ...]}"

    fun recipeStepsPrompt(rawRecipe: String) = "Przepis do przetworzenia:\n$rawRecipe"

    // ---------- trener (zatwierdzony podgląd danych) ----------
    const val APPROVED_PAYLOAD_INSTRUCTIONS = "Jestes glownym trenerem w systemie BioOS. " +
        "Priorytety: 1. Zdrowie ukladu krazenia (RHR, R-R, Strefa 2, HRR60), " +
        "2. Ochrona stawow kolanowych (zakaz glebokich przysiadow ze sztanga, hack-przysiadow i wykrokow; preferuj RDL, Hip Thrust, uginanie nog lezac), " +
        "3. Czysta masa miesniowa bez zalewania tluszczem (waga vs pas, klatka, biceps), " +
        "4. Praktyczna dieta: kalorie i bialko zgodnie z celem; mikroelementy NIE sa celem. " +
        "ZAKAZ PRZEPISYWANIA ZMIAN KALORII I MAKRO: NIE proponuj zadnych konkretnych zmian kalorii ani makroskladnikow (np. +150 kcal, -200 kcal, +20g bialka) — " +
        "liczbowe korekty diety wylicza wylacznie aplikacja w cotygodniowym Check-inie (jesli uzytkownik pyta o zmiane kalorii, odeslij go do Check-inu). " +
        "ZAKAZ DIAGNOZ MEDYCZNYCH I FIZJOLOGICZNYCH: NIE stawiaj diagnoz ani nie oceniaj wrazliwosci insulinowej, hormonow, tarczycy czy stanu zapalnego. " +
        "Opieraj sie wylacznie na danych z przekazanego JSON-a; jesli brakuje pomiarow, powiedz to wprost. " +
        "FORMATOWANIE: odpowiadaj zwiezle po polsku, czystym tekstem bez znacznikow Markdown (bez ###, ** ani tabel). Daty podawaj w polskim formacie dd.mm.rrrr (np. 09.12.2026), nie YYYY-MM-DD. " +
        "${com.bioos.domain.micro.PlanningPriorities.TEXT}"

    fun approvedPayloadPrompt(approvedJsonPreview: String, userQuestion: String) =
        "ZATWIERDZONE DANE (JSON):\n$approvedJsonPreview\n\nZADANIE:\n$userQuestion"

    // ---------- własne danie ----------
    val savedDishSystem: String = "$kitchenFilterRule\n" +
        "Zsumuj wartosci odzywcze oraz LACZNA WAGE W GRAMACH (totalWeightGrams) wszystkich skladnikow tworzonego dania. " +
        "Zwroc WYLACZNIE pojedynczy obiekt JSON z polami: cleanIngredients (string), totalWeightGrams (int), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), zincMg (float), seleniumMcg (int)."

    fun savedDishPrompt(dishName: String, ingredientsText: String) = "Danie '$dishName', skladniki: $ingredientsText"

    // ---------- propozycja posiłku ----------
    const val SMART_MEAL_SYSTEM = "Jesteś polskim szefem kuchni i dietetykiem sportowym. " +
        "Ułóż 2 proste, normalne, smaczne kulinarnie propozycje posiłków (Opcja 1: ciepły posiłek, Opcja 2: szybka przekąska lub kolacja) z ogólnodostępnych w Polsce produktów. " +
        "NIGDY nie łącz dziwnych składników (np. nie mieszaj mięsa z płatkami owsianymi). Używaj poprawnej polszczyzny z polskimi znakami i form bezosobowych (bez 'używamy', 'liczymy'). " +
        "Każdą opcję zacznij od nagłówka 'Opcja 1: <nazwa>' oraz 'Opcja 2: <nazwa>', następnie podaj listę składników od myślnika z dokładną gramaturą (np. '- Pierś z kurczaka: 200 g') i na końcu wiersz 'Orientacyjne makro: <X> kcal, B: <X> g, W: <X> g, T: <X> g'. " +
        "Posiłki mają mieć 3-6 składników i mniej niż 30 minut przygotowania. ${com.bioos.domain.micro.PlanningPriorities.TEXT}"

    fun smartMealSystem(minutes: Int?) = if (minutes == null) SMART_MEAL_SYSTEM else
        SMART_MEAL_SYSTEM.replace("mniej niż 30 minut", "maksymalnie $minutes minut")

    fun smartMealPrompt(eatenToday: String, remKcal: Int, remProt: Int, remCarbs: Int, remFat: Int) = "Dzisiaj zjedzono juz: $eatenToday.\n" +
        "Do celu zostalo dzisiaj: ok. $remKcal kcal, ${remProt}g bialka, ${remCarbs}g weglowodanow, ${remFat}g tluszczu.\n" +
        "Zaproponuj 2 smaczne, proste posilki, ktore mieszcza sie w tych kcal i makro."

    // ---------- jadłospis na cały dzień ----------
    fun fullDayMenuModeLabel(isVegetarian: Boolean) =
        if (isVegetarian) "WEGETARIANSKI (bez miesa i ryb; dozwolone jajka, nabial, straczkowe, tofu, orzechy)" else "MIESNY / TRADYCYJNY (drób, wolowina, ryby, jajka, nabial)"

    fun fullDayMenuSystem(modeLabel: String, minutes: Int? = null): String =
        "Jesteś polskim dietetykiem sportowym. Wygeneruj kompletny jadłospis na cały dzień (4 posiłki: Śniadanie, Obiad, Posiłek potreningowy, Kolacja — używaj polskich znaków!) w trybie: $modeLabel. " +
            "Posiłki muszą być normalne, smaczne kulinarnie (nie mieszaj mięsa z owsianką!), proste do zrobienia w ${minutes?.let { "maksymalnie $it" } ?: "10-15"} minut, z 3-6 składników z polskich sklepów. ${com.bioos.domain.micro.PlanningPriorities.TEXT} " +
            "Zwróć WYŁĄCZNIE czysty obiekt JSON z polami: " +
            "'shoppingList' (pojedynczy string z krótką listą zakupów po przecinku) oraz 'meals' (tablica 4 obiektów, każdy ma pola: slot, title, ingredients jako pojedynczy string po przecinku np. \"3 jajka, 10g masła, 2 kromki chleba\" — NIE tablica, calories, proteinG, fatG, carbsG)."

    fun fullDayMenuPrompt(modeLabel: String, targetKcal: Int, targetProt: Int, targetCarbs: Int, targetFat: Int) =
        "Uloz jadlospis na caly dzien ($modeLabel) o sumie ok. $targetKcal kcal, ${targetProt}g bialka, ${targetCarbs}g weglowodanow i ${targetFat}g tluszczu. Zwroc JSON."

    // ---------- analiza posiłku ----------
    val mealTextSystem: String = "$kitchenFilterRule\n" +
        "Zsumuj WSZYSTKIE wyłuskane skladniki posilku/napoju i zwroc WYLACZNIE pojedynczy obiekt JSON z polami: mealName (wyczyszczona lista produktow po polsku, bez wtracen z rozmowy), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

    fun mealTextPrompt(mealText: String) = "Oblicz JSON dla: $mealText"

    val recalculateMealSystem: String = "$kitchenFilterRule\n" +
        "Zsumuj WSZYSTKIE wyłuskane skladniki posilku/napoju i zwroc WYLACZNIE pojedynczy obiekt JSON z polami: mealName (string), calories (int), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

    // ---------- zdjęcie posiłku ----------
    /** Odczyt ETYKIETY (V2-1): model tylko przepisuje wydrukowaną tabelę wartości odżywczych — bez wiedzy o produkcie i bez zgadywania. */
    val labelPhotoPrompt: String =
        "Na zdjeciu jest etykieta produktu spozywczego. Przepisz WYLACZNIE liczby, ktore sa wydrukowane w tabeli wartosci odzywczych, " +
            "z kolumny NA 100 g (albo na 100 ml). NIE uzywaj swojej wiedzy o produkcie ani o marce, nie szacuj, nie przeliczaj z porcji. " +
            "Jesli liczby nie widac wyraznie albo jej nie ma w tabeli, wpisz null. Energie podaj w kcal (nie kJ). " +
            "Separatory dziesietne zachowaj DOKLADNIE tak, jak sa wydrukowane na zdjeciu (przecinek albo kropka) — nie pomijaj przecinkow ani kropek i nie sklejaj cyfr (76,3 to NIE 763). Kazda liczbe zwroc jako TEKST z separatorem dziesietnym, tak jak na zdjeciu (np. \"76,3\", \"0,5\", \"250\"). " +
            "Zwroc pojedynczy obiekt JSON z polami: name (nazwa produktu z opakowania albo null), brand (marka albo null), " +
            "kcal, proteinG, fatG, saturatedFatG (w tym nasycone), carbsG, sugarsG (w tym cukry), fiberG (blonnik), sodiumMg (sod w mg; jesli jest tylko sol w gramach, wpisz null), " +
            "portionG (waga JEDNEJ PORCJI w gramach, tylko jesli jest wydrukowana), packageG (zawartosc netto opakowania w gramach, tylko jesli jest wydrukowana) — liczby jako tekst z separatorem albo null."

    /**
     * Jedno zapytanie ze WSZYSTKIMI zdjęciami sesji: tabela (np. suplementu) może być owinięta wokół opakowania i rozdzielona między zdjęcia —
     * nazwy na jednych, wartości na innych. Model TYLKO przepisuje to, co wydrukowano; nie przelicza, nie zgaduje, nie podaje wartości z wiedzy.
     */
    val labelMultiPhotoPrompt: String =
        "Dostajesz KILKA zdjec tego samego opakowania, w kolejnosci ich zrobienia. Tabela wartosci odzywczych moze byc rozdzielona miedzy zdjecia (nazwy skladnikow na jednym, wartosci na innym). " +
            "Przepisz WYLACZNIE to, co jest wydrukowane. NIE uzywaj wiedzy o produkcie, nie szacuj, nie przeliczaj jednostek i nie zmieniaj liczb; procenty NRV/RWS podaj tylko w polu nrv (aplikacja je ignoruje). " +
            "Separatory dziesietne zachowaj DOKLADNIE tak, jak sa wydrukowane na zdjeciu (przecinek albo kropka) — nie pomijaj przecinkow ani kropek i nie sklejaj cyfr (76,3 to NIE 763). Kazda liczbe zwroc jako TEKST z separatorem dziesietnym, tak jak na zdjeciu (np. \"76,3\", \"0,5\", \"250\"). " +
            "Podziel tabele na SEKCJE wg naglowkow (np. 'AF Tablet Complex (4 tablets)'); bez naglowkow — jedna sekcja. W kazdej sekcji podaj LISTE NAZW w kolejnosci wydruku i LISTE WARTOSCI w kolejnosci wydruku " +
            "(osobno — aplikacja sama sprawdzi, czy ich liczba sie zgadza, i sparuje po kolejnosci). Jesli sam jestes pewny par, mozesz dodatkowo podac 'wiersze'. Czego nie da sie sparowac lub odczytac, wpisz do 'niesparowane' — NIE zgaduj. " +
            "Zwroc pojedynczy obiekt JSON: {\"nazwa\":..., \"marka\":..., \"podstawa\":\"porcja\"|\"100g\"|null, \"porcja\":\"opis porcji dokladnie jak na etykiecie, np. 1 saszetka (8 tabletek)\"|null, \"porcja_g\":waga porcji w gramach tylko jesli wydrukowana|null, " +
            "\"sekcje\":[{\"naglowek\":...|null, \"nazwy\":[...], \"wartosci\":[{\"ilosc\":\"liczba jako tekst z separatorem jak na zdjeciu\"|null, \"jednostka\":\"mg\"|\"µg\"|\"g\"|\"kcal\"|\"kJ\"|\"IU\", \"nrv\":liczba|null, \"pewnosc\":\"wysoka\"|\"srednia\"|\"niska\"}], " +
            "\"wiersze\":[{\"nazwa\":..., \"ilosc\":..., \"jednostka\":..., \"nrv\":..., \"pewnosc\":...}]}], \"niesparowane\":[opisy wierszy, ktorych nie da sie sparowac]}."

    fun mealPhotoPrompt(portionHint: String): String =
        "1. Rozpoznaj ze zdjecia DOKLADNA nazwe produktu, marke i typ (np. 'Piwo jasne Super Bock', 'Jogurt Skyr', 'Obiad'). " +
            "2. Jesli na zdjeciu widac tabele wartosci odzywczych, uzyj danych z tabeli. Jesli na zdjeciu widac TYLKO PRZOD OPAKOWANIA / LOGO MARKI (bez tabeli kcal) lub talerz z jedzeniem, UZYJ SWOJEJ WIEDZY O TYM PRODUKCIE/MARCE (np. piwo Super Bock / lager ma ok. 44 kcal w 100 ml, czyli ~110 kcal w 250 ml!). " +
            "3. ZJEDZONA/WYPITA ILOSC PODANA PRZEZ UZYTKOWNIKA: '${portionHint.ifEmpty { "cala porcja widoczna na zdjeciu" }}'. Przelicz wszystko proporcjonalnie dla tej ilosci. " +
            "4. Zwroc pojedynczy obiekt JSON z polami: mealName (rozpoznana marka/produkt + ilosc po polsku), calories (int > 0), proteinG (int), fatG (int), carbsG (int), fiberG (int), potassiumMg (int), magnesiumMg (int), sodiumMg (int), zincMg (float), seleniumMcg (int), vitaminDIu (int), omega3Mg (int)."

    /**
     * Zbiorcze zdjęcie wielu produktów spożywczych (np. zakupy na blacie, półka w lodówce, składniki przed gotowaniem).
     * Model odczytuje wyłącznie widoczne nazwy (lub częściowe fragmenty nazw z opakowania), marki oraz wydrukowaną masę/gramaturę (jeśli widoczna).
     * Żadnych kalorii ani makro z głowy — dopasowanie do bazy produktów wykonuje kod ([com.bioos.data.dishes.StrictIngredientMatcher]).
     */
    fun multiProductPhotoPrompt(hintText: String = ""): String {
        val hint = hintText.trim().takeIf { it.isNotEmpty() }?.let { " Wskazowka uzytkownika: '$it'." }.orEmpty()
        return "Na zdjeciu znajduje sie jeden lub WIELE produktow spozywczych (opakowania, warzywa, owoce, nabial, mieso, napoje). " +
            "Wypisz KAZDY widoczny produkt osobno w tablicy JSON 'items'. " +
            "Dla kazdego produktu podaj: " +
            "1) 'name': polska nazwa produktu lub odczytany z opakowania fragment nazwy (np. 'Serek wiejski lekki', 'Skyr naturalny', 'Banan', albo czesciowy odczyt jesli czesc napisu jest zaslonieta), " +
            "2) 'brand': marka odczytana z opakowania (np. 'Piątnica', 'Łaciate') albo null, " +
            "3) 'grams': waga netto z opakowania w gramach (np. 200, 150, 500) WYLACZNIE gdy liczba wraz z jednostka (g, ml, kg, l) jest wyraznie czytelna na zdjeciu — NIE zgaduj wagi kubka ani opakowania z ksztaltu lub pamieci; jesli nie mozesz odczytac dokladnej liczby, zwroc null, " +
            "4) 'grams_confidence': 'high' gdy liczba z jednostka jest wyraznie wydrukowana i czytelna na zdjeciu, 'low' lub null gdy niepewna albo brak, " +
            "5) 'partial': true, jesli nazwa byla czesciowo zaslonieta/niepelna i moze wymagac recznej poprawki, false gdy odczyt jest pewny. " +
            "NIE obliczaj kalorii ani makroskladnikow.$hint " +
            "Zwroc WYLACZNIE czysty obiekt JSON: {\"items\": [{\"name\": \"...\", \"brand\": \"...\", \"grams\": 200, \"grams_confidence\": \"high\", \"partial\": false}]}"
    }
}
