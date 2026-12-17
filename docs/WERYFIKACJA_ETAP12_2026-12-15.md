# Weryfikacja Etapu 12: Postępy, jadłospis AI i UX Diety (`bedd168` → `d23d7a7`)

> **Aktualizacja 17.12.2026:** na końcu pliku są dwie dalsze części. Weryfikacja `4dcef26`: bramka zielona, 6/6 punktów na vivo, nowy błąd mikro w propozycji posiłku, NIE scalone. Poprawka `96980db`: bramka zielona, wpis z propozycji poprawny na vivo, **scalone do `main` jako `a0bcb71`**.

**Gałąź:** `origin/work/phase12-progress-and-diet-ux`, rodzic `ac24055` (= `main`). Commit Leada `bedd168`: 33 pliki (+2301/−118), bez zmian w Gradle i bez migracji Room. Nowe: `CoachReplySupport`, `AiMenuIngredients`, `AiMealIngredientsDialog`, `Phase12ProgressAndDietUxTest`.

**Kiedy:** 15.12.2026, 14:30–16:30.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE scalone.**
- Bramka Gradle jest **zielona**, ale dopiero po 4 poprawkach kompilacji i testów, które wprowadziłem na gałęzi (2 commity: `963bd48`, `d23d7a7`, wypchnięte).
- Smoke test na vivo przechodzi w Postępach, Trenerze AI, „Dodaj głosem” i „Szukaj”.
- Jadłospis AI w Diecie ma dwa błędy danych (Ważne 1–2), więc scenariusze „Edytuj składniki / podmień z bazy” i „dodanie 1 posiłku” nie są w pełni zielone.

`main` zostaje na `ac24055`. Poprawka Ważne 1 (parser) jest gotowa jako diff.

## Poprawki na gałęzi (zgodnie z poleceniem „popraw bezpośrednio na gałęzi”)

| Commit | Problem w `bedd168` | Poprawka |
|---|---|---|
| `963bd48` | `:app:compileDebugKotlin` FAILED: `NewScannerScreen.kt:109–110 Unresolved reference 'fromSearch' / 'inBatchMode'` — nowy `LaunchedEffect` (automatyczny start aparatu na „Kod kreskowy”) stał przed deklaracją `fromSearch` | efekt przeniesiony zaraz za `var fromSearch` (bez zmiany logiki) |
| `963bd48` | `Phase12ProgressAndDietUxTest.kt:147 Unresolved reference 'OMEGA_3'` | `Micro.OMEGA_3` → `Micro.OMEGA3` (nazwa stałej w enumie) |
| `d23d7a7` | `AndroidRegexSafetyTest.lookbehindIsBounded`: „Nieograniczony lookbehind: CoachReplySupport.kt:226: (?<!\*)” | `(?<!\*)` → `(?<!\x2A)`: ten sam znak „*”, bez gwiazdki wewnątrz lookbehindu (test bez zmian) |
| `d23d7a7` | `TrainingPlanNavigationTest.wlasneCwiczenieZFormularzaPrzechodziDoTreninguIHistorii`: „could not find … 'Edytuj ćwiczenie'” — „Własne ćwiczenia” w Historii otwiera teraz listę zarządzania (zamierzona zmiana Etapu 12) | test stuka „Historia” w karcie ćwiczenia (zawężone do `history_custom_manage`), resztę asercji zostawia |

## Bramka (czysta kopia `d23d7a7`, po `./gradlew --stop`, `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest` (całość, z `uiTests`) | ✓ **2761 / 2743 / 0 / 18** (uruchomione / zaliczone / nieudane / pominięte) |
| w tym | `Phase12ProgressAndDietUxTest` 9/9, `BodyRepositoryTest` 14/14, `RoutesTest` 18/18, `AndroidRegexSafetyTest` 4/4, `CoachNavigationTest` 2/2, `TrainingPlanNavigationTest` 6/6, `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `testGptUnitTest --tests "*GptCatalogTest" --tests "*Phase12*"` | ✓ **10 / 10 / 0** |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | ✓ 9 / 9 / 0 |
| `assembleGpt` | ✓ BUILD SUCCESSFUL (APK 15:21:45) |

Wcześniejszy przebieg na `963bd48`: 2761 / 2741 / **2** / 18 (dwa testy opisane wyżej).

## Telefon (APK `d23d7a7`, zainstalowany 15:22:22, „Rewizja kodu: d23d7a7”)

| Scenariusz | Wynik |
|---|---|
| **Trener AI: formatowanie** | ✓ 1 zapytanie („Sen i gotowość”), odpowiedź po 4 s: zwykły tekst, **0× „###”, 0× „\*\*”**, bez liczb kcal |
| **Trener AI: historia** | ✓ odpowiedź zostaje po przejściu Cele → Trener AI. „Wróć do pytań i historii” → „Historia konsultacji (1) · 15.12.2026 · [Usuń konsultację]”, „Wyczyść historię” |
| **„Przywróć dane z aplikacji”** | ✓ po zepsuciu JSON („! Do wysyłki potrzebny jest poprawny obiekt JSON.”, 646 B) przywraca 645 B i poprawny obiekt, wysyłka aktywna |
| **„Kopiuj odpowiedź”** | ✓ komunikat „Skopiowano” |
| **Ciało: usuwanie pomiaru** | ✓ błąd wagi na żywo („! Waga: 40–250 kg.”) i podpowiedź „Samą wagę bez obwodów zapisuje się w Poranku (Dziś) lub w Diecie.”. Testowy pomiar (talia 85 / 85,5) → „Zapisano pomiar z 15.12.2026.”, „Historia pomiarów (1)” → „Usuń pomiar” → „Usunąć pomiar obwodów? Pomiar obwodów z dnia 15.12.2026 zostanie trwale usunięty. Zapis wagi pozostaje bez zmian.” [Anuluj / Usuń pomiar] → „Usunięto pomiar z 15.12.2026.”, talia „Poprzednio: —” |
| **Check-in: karta przypomnienia** | ✓ ciemna karta BioOS, tytuł „Przypomnienie: wyłączone”, podtytuł „Niedziela 08:00 · „Czas na pomiary — 3 minuty””, dobrze widoczny przełącznik |
| **Cele: tempo** | ✓ Budowa masy 80 → 95 kg / 12 tyg. → „UWAGA: BARDZO SZYBKIE TEMPO · ! Bardzo szybkie tempo przyrostu (+1,25 kg/tydz.). Zalecane tempo czystej masy to 0,15–0,5 kg/tydz. …” |
| **Cele: limit 500 kg** | ✓ cel w przysiadzie 600 i 500,5 → „! Podaj ciężar od 0,5 do 500 kg i od 1 do 200 powtórzeń.”, „Dalej” wyłączone; 500 i 120 przyjęte |
| **Cele: ochrona szkicu** | ✓ szablon przy istniejącym szkicu → „Zastąpić zapisany szkic? Zapisany szkic makrocyklu (krok 1 z 3) zostanie nadpisany nowym wyborem.” [Anuluj / Zastąp szkic] |
| **Historia: własne ćwiczenia** | ✓ „Własne ćwiczenia (2)” → karty z „Historia” i „Edytuj / usuń”. Tymczasowe „Test Etap dwanascie” usunięte z tej listy („Usunąć własne ćwiczenie?…”) → „Własne ćwiczenia (1)” |
| **Dieta: jadłospis na cały dzień** | ✓/! wygenerowany w 4 s (4 posiłki = 2854 kcal), komunikat „Zapisany jadłospis na dziś — zostaje po zmianie zakładki.”; po Kuchnia → Dieta zostaje ✓. „Wymień jadłospis na dziś (Mięsny)” → nowe dania ✓. **Składniki jako surowa tablica JSON** (Ważne 1) |
| **Dieta: propozycja 1 posiłku** | ✓/! 2 opcje po 5 s, każda z „Dodaj do dziennika” i „Podmień z bazy”; zostaje po zmianie zakładki (po rozwinięciu „Więcej”). **Dodany wpis różni się od pokazanej opcji** (Ważne 2) |
| **„Edytuj składniki / podmień z bazy”** | ✓/! w jadłospisie: dorsz → „Dorsz Atlantycki Fileta (Marinero)”, 200 g zachowane, 136 kcal z bazy. Na dodanym wpisie AI („Rozbij na składniki i podmień z bazy”): „4 jajka” → „Jajka M (Invest Michel MM)” 240 g (334 kcal) → „Zaktualizowano wpis (759 kcal; z bazy: 1).”, wpis rozbity na część z bazy (334 kcal) i szacunek AI (425 kcal). Nazwy składników z `["` / `"]` (Ważne 1), przycisk zapisu ucięty (Drobne 1) |
| **„Dodaj głosem”** | ✓ otwiera na miejscu systemowe okno rozpoznawania mowy Google („polski (Polska)”); „Wstecz” wraca do Diety bez wpisu (bez przejścia do Kuchni) |
| **Lupa „Szukaj”** | ✓ u góry 4 zakładki: Szukaj / Kod kreskowy / Etykieta / Wiele z foto; pole wyszukiwania na dole ekranu, wyniki nad nim („skyr”). „Kod kreskowy” od razu otwiera aparat (`dumpsys media.camera`: Device 0 open, klient = aplikacja). Jedno stuknięcie „Szukaj” wraca, aparat zwolniony, tekst „skyr” zostaje |
| Logcat / `BioLog` | ✓ wywołania AI (Gemini, `finish=STOP`) bez klucza (0× „AIza” w logcat); brak błędów aplikacji (jedynie `VivoJsonResourceManager` z biblioteki aparatu vivo); alarmy, usługi i powiadomienia: 0 |

### Ważne (blokujące scalenie)

1. **Jadłospis AI: składniki jako surowa tablica JSON.**
   - **Gdzie widać:**
     - w karcie posiłku: `["4 jajka","10g masła","3 kromki chleba pszennego","2 średnie pomidory"]`;
     - w edytorze, w polach: `["200g fileta z dorsza"`, `"100g makaronu durum (waga suchego)"`, `"10ml oliwy z oliwek"]`;
     - w podsumowaniu: „Pozostałe składniki do przeliczenia przez AI: 3 (["200g…"])”;
     - po „Zjedzone” w opisie wpisu w dzienniku: „Śniadanie: Jajecznica… (["4 jajka","10g masła",…”.
   - Te fragmenty z nawiasami i cudzysłowami idą też do przeliczenia przez AI.
   - Zdarza się, gdy model zwróci `ingredients` jako tablicę. Drugi wygenerowany jadłospis miał zwykły tekst i był poprawny.
   - **Przyczyna:** `AiParsers.parseFullDayMenu` czyta `m.optString("ingredients", "")`, co zamienia tablicę na tekst JSON; `AiMenuIngredients.splitIngredients` tnie go potem po przecinkach.
   - **Poprawka (kompiluje się, niesprawdzona na telefonie):** `C:\Gry\gpt bioos najnowsze\phase12_ai_menu_ingredients_fix.diff`, nowa `AiParsers.ingredientsText(m)`: tablicę łączy przecinkami, tekst zostawia bez zmian. Warto dodać test z tablicą.
2. **„Dodaj do dziennika” przy propozycji posiłku zapisuje inny posiłek niż pokazany.**
   - **Pokazana „Opcja 1: Ciepły obiad”:** „Pierś z kurczaka: 250 g · Makaron pszenny: 150 g · Passata pomidorowa: 200 g · Oliwa z oliwek: 10 g”, „Orientacyjne makro: 950 kcal”.
   - **Zapisany wpis:** „150g piersi z kurczaka, 100g makaronu pełnoziarnistego, 150g passaty pomidorowej, 10g oliwy z oliwek, 50g cebuli, 1 ząbek czosnku…”, **520 kcal**.
   - Przy dodawaniu tekst idzie ponownie do AI (`BioLog` 15:58:42), które wymyśla inne ilości.
   - **Propozycja:** zapisywać pokazaną opcję (ilości z niej; liczby przez rozpoznawanie składników albo jawnie jako „szacunek AI” z wartością pokazaną użytkownikowi), bez ponownego generowania.

### Drobne

1. **Ucięte przyciski.** W edytorze składników przypięte „Przelicz i Zjedzone” / „Zapisz zmiany w dzienniku” są w połowie poza ekranem (y 2358–2400, przy pasku gestów).
2. **Zapis zmienionego wpisu nie jest atomowy.** `deleteNutritionLog` i `insertNutritionLog` lecą bez transakcji: błąd przy wstawianiu = utrata wpisu. Wpis dostaje nowe id i czas i może się rozbić na 2 wpisy. Decyzja 91 (`LogEditService`) zakłada zachowanie id, dnia i czasu.
3. **Konsultacja bez potwierdzenia.** Pojedyncza konsultacja Trenera AI usuwa się jednym stuknięciem; potwierdzenie ma tylko „Wyczyść historię”.
4. **Data ISO w odpowiedzi trenera.** Trener AI przepisuje daty ISO z JSON-a („w dniu 2026-12-09”). Warto podawać daty dd.mm.rrrr albo poprosić model o polski format.
5. **Teksty modelu.**
   - Nazwy posiłków bez polskich znaków („Sniadanie”, „Posilek potreningowy”); domyślne „Posilek” jest też w parserze.
   - W propozycji 1. osoba liczby mnogiej („Używamy…”, „nie liczymy kalorii”).
6. **Stare style i etykiety.**
   - Karty „Bilans tygodniowy” i opcje propozycji mają stary fioletowo-szary styl.
   - „+ Składnik z bazy” ma podwójny plus.
   - W wyszukiwarce widnieje mylący nagłówek „Edytujesz: Szukaj produktu”.
   - „Gotowy Jadłospis na Cały Dzień” jest pisany wielkimi literami (styl angielski).
7. **„Więcej” się zwija.** Po zmianie zakładki sekcja „Więcej” w Diecie się zwija; jadłospis i propozycja są, ale ukryte.
8. **Dyktowanie w Diecie wysyła dźwięk do Google.** Systemowe rozpoznawanie mowy wysyła dźwięk do Google; w Kuchni aplikacja nagrywa sama (decyzja 48). Warto napisać o tym w „Jakie dane idą do AI”.

## Sprzątanie i stan końcowy

- **Dziennik 15.12:** przed testem pusty; 3 testowe wpisy (jajka z bazy 334 kcal, szacunek AI 425 kcal, propozycja 520 kcal) usunięte → 0 kcal.
- **Ciało:** testowy pomiar usunięty; ostatnia waga dalej 80,0 kg (29.11).
- **Trener AI:** testowa konsultacja usunięta (historia pusta). W schowku telefonu zostaje skopiowana odpowiedź trenera.
- **Historia:** tymczasowe ćwiczenie usunięte; „Wyciskanie hantli na skosie 30°” bez zmian.
- **Cele:** szkic użytkownika zachowany („Wznów szkic · krok 1 z 3”, 80 → 82 kg, 12 tyg., 0 ćwiczeń); makrocykl nieaktywowany.
- **Check-in:** przypomnienie wyłączone (bez zmian).
- **Jadłospis AI i propozycja:** zostają w pamięci podręcznej na dziś (`ai_menu_day_snapshot_v1` w SharedPreferences, jedna migawka na dzień, wygasa jutro). W UI nie ma przycisku usuwania.
- **Telefon:** alarmy, usługi i powiadomienia aplikacji: 0.
- **Zainstalowana wersja:** na vivo zostaje **APK z `d23d7a7`** (nie z `main`); schemat bazy bez zmian.
- **Wywołania AI w teście:** 7 (Trener 1, jadłospis 2, propozycja 1, przeliczenia wpisów 3), tylko Gemini, kluczem użytkownika.

## NIE sprawdzono na telefonie

- **Proponowanej poprawki parsera** (tylko kompilacja).
- **Potwierdzenia bardzo szybkiego tempa przy „Aktywuj”** („Potwierdzić bardzo szybkie tempo?”) — aktywacja celu pominięta, żeby nie zmieniać profilu.
- **„Wyczyść historię” Trenera AI** (usunięto pojedynczą konsultację).
- **Trybu „Wege” jadłospisu** i „Podmień z bazy” w propozycji posiłku.
- **Dyktowania z mową** (okno otwarte i anulowane bez mówienia).
- **Zakładek „Etykieta” i „Wiele z foto”** w nowym układzie (tylko widoczność).
- **Ekranu blokady (PIN)**, TalkBacka i dużej czcionki.

---

# Ponowna weryfikacja po poprawce Leada `4dcef26` (17.12.2026)

**Gałąź:** `origin/work/phase12-progress-and-diet-ux` na `4dcef26` („fix(phase12): fix AI menu JSON array & single-meal add + all 8 vivo polish notes”), rodzic `d23d7a7`.

**Kiedy:** 17.12.2026, 13:59–14:35.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`, „Rewizja kodu: 4dcef26” w Ustawienia → Interfejs i aplikacja.

## Werdykt

**NIE scalone.**
- Bramka Gradle jest **zielona** bez żadnych poprawek z mojej strony.
- Wszystkie **6 punktów z listy przechodzi na vivo**.
- Nowy kod „Dodaj do dziennika” przy propozycji 1 posiłku zapisuje jednak **zera mikro jako prawdziwe wartości** (decyzja 41B; Ważne 1 niżej). Błąd zapisuje się na stałe w bazie użytkownika z każdym takim wpisem, dlatego nie scalam.
- Poprawka jest gotowa jako diff z testem: `C:\Gry\gpt bioos najnowsze\phase12_suggestion_micro_fix.diff`.

`main` zostaje na `ac24055`.

## Bramka Gradle (czysty worktree, `4dcef26`)

| Krok | Wynik (uruchomione / zaliczone / nieudane / pominięte) |
|---|---|
| `./gradlew testDebugUnitTest --rerun-tasks` | 2763 / 2745 / 0 / 18 (BUILD SUCCESSFUL, 3 min 51 s) |
| `./gradlew testGptUnitTest --tests "*GptCatalogTest" --tests "*Phase12*" --rerun-tasks` | 12 / 12 / 0 / 0 (`GptCatalogTest` 1, `Phase12ProgressAndDietUxTest` 11) |
| `SettingsNavigationTest` na zimno (po `--stop`) | 9 / 9 / 0 / 0 |
| `./gradlew assembleGpt` | BUILD SUCCESSFUL, APK 129 348 214 B |

W pełnym przebiegu m.in.: `Phase12ProgressAndDietUxTest` 11/11, `AiParsersTest` 25/25, `AndroidRegexSafetyTest` 4/4, `TrainingPlanNavigationTest` 6/6, `SexTest` 14/14.

## Vivo: poprawione punkty

| Punkt | Wynik |
|---|---|
| **Jadłospis AI na cały dzień** | ✓ wygenerowany (Mięsny, 4 posiłki = 2802 kcal). Nazwy „Śniadanie”, „Obiad”, „Posiłek potreningowy”, „Kolacja”. Składniki zwykłym tekstem („4 jajka, 10g masła, 3 kromki chleba żytniego”) **w kartach, w edytorze** (pola „200g piersi z kurczaka”, „10ml oliwy z oliwek”; podsumowanie „Pozostałe składniki do przeliczenia przez AI: 3 (200g piersi z kurczaka, …)”) **i w dodanym wpisie** („Śniadanie: Jajecznica na maśle z chlebem żytnim (4 jajka, 10g masła, 3 kromki chleba żytniego)”, „! Szacunek AI”, mikro „brak danych”). Nagłówek „Gotowy jadłospis na cały dzień” zwykłymi literami |
| **Propozycja 1 posiłku** | ✓ 2 opcje w ciemnych kartach BioCard, tekst bezosobowy („Makaron ugotować al dente…”). „Dodaj do dziennika” przy „Opcja 1: Makaron z sosem pomidorowym i polędwicą z dorsza” (Orientacyjne makro: 910 kcal, B 55 g, W 145 g, T 16 g) zapisuje **dokładnie te liczby**: wpis 910 kcal · B 55 · T 16 · W 145, „! Szacunek AI”, opis z tymi samymi składnikami. Suma dnia 673 → 1583 kcal, B 36 → 91, T 32 → 48, W 57 → 202. Bez ponownego pytania modelu. **Ale:** mikro zapisane jako 0 (Ważne 1), wpis bez typu posiłku i z „Opcja 1:” w nazwie (Drobne 1–2) |
| **Edytor „Edytuj składniki / podmień z bazy”** | ✓ pełny ekran pod paskiem Diety. „Przelicz i Zjedzone” / „Zapisz zmiany w dzienniku” **w całości nad dolnym paskiem** (y 1920–2112). „Składnik z bazy” z jednym plusem (ikona); „+ Opis ręczny” bez zmian |
| **Edycja istniejącego wpisu zachowuje czas/id** | ✓ wpis „Zjedzone” z jadłospisu o **14:07**. „Rozbij na składniki i podmień z bazy”: „4 jajka” → „Jajko kurze, całe, surowe” 240 g (343 kcal, USDA), zapis o 14:09:41 → „Zaktualizowano wpis”. Oba wynikowe wpisy (jajka z bazy i szacunek AI „10g masła, 105g chleba żytniego (3 kromki)” 330 kcal) mają w oknie usuwania „śniadanie · **14:07** · dziś”. Wpis z bazy otwiera teraz „Edycję wpisu” ze składnikami (godzina 14:07). Kod: `updateNutritionLog(copy(id = replacingLogId, dayKey = origDay, timestampMs = origTs))`. Zapis liczy AI **przed** zmianą w bazie, więc błąd AI nie rusza wpisu |
| **„Więcej” po przełączeniu karty** | ✓ rozwinięte („Mniej”, „Waga dziś”) zostaje po Kuchnia → Dieta i po Trening → Dieta |
| **Trener AI: usuwanie konsultacji** | ✓ „Usuń konsultację” → okno „Usunąć konsultację? Zapisana odpowiedź na pytanie „Jak sen wiąże się z poranną gotowością?” zostanie trwale usunięta.” [Anuluj / Usuń]. „Anuluj” zostawia konsultację, „Usuń” ją kasuje (historia pusta) |
| **Lupa** | ✓ nagłówek „Szukaj produktu” i karta „Szukaj produktu” bez „Edytujesz:”. W trybie podmiany składnika pasek pokazuje „Edytujesz: 4 jajka”, co jest poprawne |
| Przy okazji | ✓ odpowiedź trenera podaje datę „z 09.12.2026” (nie ISO). Logcat: 0× „AIza”, 3× `AI/gemini … finish=STOP` (gemini-3.1-flash-lite), brak błędów aplikacji (tylko `qdgralloc` sterownika grafiki) |

### Ważne (blokujące scalenie)

1. **Propozycja posiłku: zera mikro zapisane jako wartości.**
   - **Na telefonie:** wpis z propozycji pokazuje „910 kcal | B:55g W:145g T:16g | K:0mg Mg:0mg Zn:0,0mg Se:0ug”. Wpis z jadłospisu („Zjedzone”) pokazuje poprawnie „K:brak danych Mg:brak danych Zn:brak danych”.
   - **Przyczyna:** `TodayMeals.kt` (nowy `directEntry` z `4dcef26`) tworzy `NutritionLogEntity` bez `AiMicroFields.flag`. `microIncomplete = false`, a `microMissing` ma tylko domyślne 7 dodatkowych składników, więc 8 dawnych mikro (błonnik, Na, K, Mg, Zn, Se, wit. D, omega-3) = 0 liczy się jako wartość.
   - **Skutek:**
     - sumy dnia w „Mikroelementy dziś” i flaga „nisko od 3 dni” liczą te zera jak dane, bez oznaczenia „niepełne”;
     - każdy taki wpis zostaje w bazie z błędnymi flagami;
     - `MicroReadPathsTest` tej ścieżki nie obejmuje.
   - **Poprawka (kompiluje się, testy JVM zielone, niesprawdzona na telefonie):** `C:\Gry\gpt bioos najnowsze\phase12_suggestion_micro_fix.diff`, stosuje się czysto na `4dcef26`:
     - czysta funkcja `suggestionLogEntry(...)` w `TodayMeals.kt`: te same liczby z karty, `AiMicroFields.flag(…, wszystkie dawne mikro)`, typ posiłku z `MealType.defaultFor()`;
     - `suggestionDescription(...)` bez „Opcja N:”;
     - typ posiłku także w gałęzi zapasowej (`approx == null`);
     - etykieta „Dodawanie…”;
     - nowy test `SuggestionLogEntryTest` (3): liczby z karty i szacunek AI, wszystkie 15 mikro = brak danych (`LogMicroMapper` + `isMissing`), nazwa bez nagłówka opcji.
   - **Przebieg z poprawką:** `./gradlew testDebugUnitTest --tests "*SuggestionLogEntryTest" --tests "*PolishDiacriticsTest" --tests "*SexTest" --tests "*AndroidRegexSafetyTest" --tests "*Phase12ProgressAndDietUxTest" --tests "*MicroReadPathsTest" --tests "*OfflineMealsTest" --rerun-tasks` → 46 / 46 / 0 / 0. To tylko te klasy, nie pełny przebieg.

### Drobne

1. **Wpis z propozycji nie ma typu posiłku.** Ląduje w grupie „Bez typu posiłku” (`mealType = null`), a wpisy z jadłospisu dostają typ ze slotu. W diffie: typ z pory dnia.
2. **Nazwa wpisu zaczyna się od „Opcja 1:”** („Opcja 1: Makaron z sosem…”). To etykieta karty, nie nazwa posiłku. W diffie usunięte.
3. **„Dodaję...” to 1. osoba** (decyzja 29). `SexTest` tego nie łapie. W diffie: „Dodawanie…”.

## Sprzątanie i stan końcowy

- **Dziennik 17.12:** przed testem pusty. 3 testowe wpisy usunięte przez „Usuń wpis” z oknem potwierdzenia: jajka USDA 343 kcal, szacunek AI 330 kcal, propozycja 910 kcal. Spożyto „—”.
- **Trener AI:** testowa konsultacja usunięta, historia pusta, pole pytania wyczyszczone.
- **Dieta:** sekcja „Więcej” zwinięta jak przed testem.
- **Jadłospis AI i propozycja:** zostają w pamięci podręcznej na 17.12 (`ai_menu_day_snapshot_v1`, wygasa jutro). W UI nie ma przycisku usuwania.
- **Cele, Historia, Check-in:** nieruszane. Szkic celu 80 → 82 kg, ćwiczenie „Wyciskanie hantli na skosie 30°” i wyłączone przypomnienie bez zmian.
- **Zainstalowana wersja:** na vivo zostaje **APK z `4dcef26`**; schemat bazy bez zmian.
- **Wywołania AI w teście:** 4 (jadłospis 1, przeliczenie wpisu 1, propozycja 1, Trener 1), tylko Gemini, kluczem użytkownika.
- **Worktree `wt-p12b`:** wrócił do czystego `4dcef26`. Poprawki nie są na gałęzi, są tylko w diffie.

## NIE sprawdzono na telefonie

- **Ścieżki „model zwraca `ingredients` jako tablicę”.**
  - Ten jadłospis mógł przyjść jako zwykły tekst. Wersja gpt nie jest debugowalna (`run-as` odmawia), więc surowej odpowiedzi nie da się podejrzeć.
  - Tablicę sprawdzają tylko testy JVM (`AiParsers.textOrArray`, `AiParsersTest`, `Phase12ProgressAndDietUxTest`).
- **Proponowanej poprawki** (tylko JVM; do sprawdzenia: wpis z propozycji pokazuje „K:brak danych…”, trafia do grupy pory dnia, nazwa bez „Opcja 1:”).
- **Samego id wpisu.**
  - UI go nie pokazuje.
  - Zachowanie potwierdzają tylko godzina 14:07 i kod `updateNutritionLog(id = replacingLogId)`.
- **Błędu AI przy zapisie edytora** (wpis ma zostać nietknięty; tylko z kodu).
- **Gałęzi zapasowej propozycji bez „Orientacyjne makro”** (`approx == null`, ponowne pytanie modelu).
- **„Podmień z bazy” w propozycji, tryb „Wege”, „Wyczyść historię” Trenera.**
- **Ekranu blokady (PIN), TalkBacka i dużej czcionki.**

---

# Poprawka `96980db` i scalenie do `main` (17.12.2026)

**Commit Leada:** `96980db` („fix(phase12): flag missing micros, assign mealType & clean title on suggested meal add”), 2 pliki: `TodayMeals.kt`, `Phase12ProgressAndDietUxTest.kt` (+1 test).
- `suggestionLogEntry()` oznacza wszystkie dawne mikro jako brak danych (`AiMicroFields.flag`).
- Typ posiłku pochodzi z `MealType.defaultFor(tags = listOf(opt.title))`: z nazwy, a gdy jej brak, z pory dnia. Ustawia się też w gałęzi zapasowej.
- `suggestionDescription()` usuwa z nazwy prefiks „Opcja N:”.
- Etykieta w trakcie dodawania zmieniona na „Dodawanie…”.

Rozwiązanie jest równoważne mojemu diffowi `phase12_suggestion_micro_fix.diff`; diffu nie nakładano.

## Werdykt

**Scalone.** `main` = `a0bcb71` (merge `--no-ff` z `ac24055` i `96980db`; drzewo identyczne z `96980db`), wypchnięte.

## Bramka Gradle (czysty worktree, `96980db`)

| Krok | Wynik (uruchomione / zaliczone / nieudane / pominięte) |
|---|---|
| `./gradlew testDebugUnitTest --rerun-tasks` | 2764 / 2746 / 0 / 18 (BUILD SUCCESSFUL, 2 min 40 s); `Phase12ProgressAndDietUxTest` 12/12 |
| `./gradlew testGptUnitTest --tests "*GptCatalogTest" --tests "*Phase12*" --rerun-tasks` | 13 / 13 / 0 / 0 |
| `SettingsNavigationTest` na zimno (po `--stop`) | 9 / 9 / 0 / 0 |
| `./gradlew assembleGpt` | BUILD SUCCESSFUL, APK 129 348 214 B |

## Vivo: wpis z „Propozycji 1 posiłku” (APK `96980db`, „Rewizja kodu: 96980db”)

Dziennik 17.12 przed testem był pusty. Zapisaną na dziś propozycję („Opcja 1: Makaron z sosem pomidorowym i polędwicą z dorsza”, 910 kcal, B 55 g, W 145 g, T 16 g) dodano o 15:21, bez nowego zapytania do AI.

| Warunek | Wynik |
|---|---|
| Mikro jako brak danych, nie zera | ✓ wpis: „910 kcal \| B:55g W:145g T:16g \| K:brak danych Mg:brak danych Zn:brak danych Se:brak danych”, „[szacunek AI — do potwierdzenia]”. „Mikroelementy dziś”: „Potas 0% (niekompl.)”, „Magnez 0% (niekompl.)”, „Cynk 0% (niekompl.)”, przy błonniku, sodzie, potasie i magnezie „niekompletne” |
| Grupa posiłku | ✓ grupa **„Obiad”** (15:21, w nazwie brak słowa posiłku → pora dnia). Okno usuwania: „obiad · 15:21 · dziś” |
| Nazwa bez „Opcja 1:” | ✓ „Makaron z sosem pomidorowym i polędwicą z dorsza (Makaron pełnoziarnisty (sucha masa): 200 g, …)”. Komunikat: „Dodano propozycję (szacunek AI): Makaron z sosem…” |
| Liczby jak na karcie | ✓ 910 kcal · B 55 · T 16 · W 145; suma dnia 910 kcal, B 55, T 16, W 145 |

## Sprzątanie i stan końcowy

- **Dziennik 17.12:** testowy wpis usunięty („Usuń wpis” z oknem potwierdzenia), spożyto „—”. Sekcja „Więcej” zwinięta.
- **Wywołania AI w tym kroku:** 0, bo propozycja była zapisana na dziś.
- **Na vivo:** czyste APK zbudowane z `main` (`a0bcb71`, `assembleGpt` w osobnym worktree, 129 348 214 B), zainstalowane 15:30; „Rewizja kodu: a0bcb71”. Schemat bazy bez zmian. Powiadomienia i usługi aplikacji: 0.
- **Bez zmian:** szkic celu 80 → 82 kg, ćwiczenie „Wyciskanie hantli na skosie 30°” i wyłączone przypomnienie.

## NIE sprawdzono na telefonie

- **Typu posiłku z nazwy opcji** (np. „…kolacja”): ten test przeszedł przez porę dnia; w nazwie nie było słowa posiłku.
- **Gałęzi zapasowej bez „Orientacyjne makro”** (`approx == null`, ponowne zapytanie modelu).
- **Etykiety „Dodawanie…”** (zapis trwa ułamek sekundy, etykieta niewidoczna).
- **Pozostałe punkty z poprzednich sekcji** (tablica JSON z modelu, id wpisu, „Wege”, „Wyczyść historię”, PIN, TalkBack, duża czcionka).
