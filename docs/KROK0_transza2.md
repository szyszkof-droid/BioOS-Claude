# KROK 0 — transza 2 migracji interfejsu (Dziś, Dieta, Produkty, Przepisy, Edycja wpisu, Skaner, Check-in)

Stan: 2026-11-27, po commicie `840aa3f` (+ poprawka paska przeglądu). **Bez zmian w kodzie. Czekam na akceptację przed implementacją.**
Źródło planszy: artefakt „BioOS projekt interfejsu” (canvas, 29 plansz). Zasady transzy 1 zostają: tylko prezentacja, flaga „Nowy interfejs” (domyślnie wył.), stary układ bez zmian, istniejące testy bez zmiany asercji, logika (obliczenia, zapisy, potwierdzenia) bez zmian, osobny commit i testy każdego etapu, telefon po etapie.

## 1. Mapa: plansza → ekran w kodzie → composable

| Plansza (projekt) | Dziś w aplikacji (composable, plik) | Stan |
|---|---|---|
| **Dziś** (`Main`) | `TodayModule.RenderScreen` (`modules/today/TodayModule.kt`, 268 l.) + `MorningHrvCard`, `H9Card`, `ReadinessPicker` | Jest: gotowość (sen, 1–10, decyzja dnia), trening dziś, cel żywieniowy, przypomnienia. **Brak:** karta serii/odznaki, pierścień kcal + paski makro, waga na Dziś, przycisk „Zacznij” trening, FAB „tryb kuchenny”. |
| **Dieta: dziennik** (`Dieta`) | `NutritionModule.RenderScreen` (`modules/nutrition/NutritionModule.kt`, 764 l., jedna wielka funkcja) | Jest: podzakładki Dzisiaj / Moje Dania / Historia, lista „Dzisiejsze zjedzone posiłki”, waga dziś, cel kcal „dlaczego”, mikro dziś (`ui/nutrition/MicroToday`). Stare moduły w tym samym pliku: jadłospis AI, „Zdjęcie + opis”, „Dyktuj”. **Brak:** nawigacja po dniach ‹ Dziś ›, grupowanie po posiłkach (Śniadanie/Obiad/Kolacja z sumami), FAB-y Skan/Szukaj/„Dodaj głosem”. |
| **Produkty i dania** (`Produkty`) | `ProductsHubScreen` (`ui/products/ProductsHub.kt`) → `ProductsScreen` (505 l.), `DishLibraryScreen` (402 l., tryby), `RecipesScreen` (276 l.) | Jest: 3 zakładki Produkty / Moje dania / Moje przepisy, wyszukiwarka, karty z źródłem i „!”. **Brak:** karty w stylu planszy (źródło jako znacznik, „na 100 g”), FAB „Dodaj własny” + „Skanuj kod” jako akcje kciuka. |
| **Dieta: moje przepisy** (`Przepisy`) | `RecipesScreen` + `RecipeCardView`, `MadeDialog`; import: `PasteRecipeScreen`, `LinkRecipeScreen`; formularz `RecipeFormScreen` (516 l.) | Jest: lista, Gotuj, Otwórz w Kuchni, Zrobione, import linku/tekstu. **Brak:** karta „2 składniki do sprawdzenia / Przejrzyj składniki” jako osobny stan listy, FAB „Importuj przepis” z podpowiedzią. |
| **Przepis: przegląd składników** (`Przepis`) | Podgląd importu w `RecipeFormScreen` (pola „DO WYBORU/NIEZNANE”, „Pomiń składnik”, „Zatwierdź pewne”) | Jest logika (tryb ścisły, `StrictIngredientMatcher`). Wygląd inny niż plansza (chipy opcji, „Gotowe (15)”). |
| **Dziennik: edycja wpisu** (`Edycja`) | `LogIngredientsDialog` (`ui/nutrition/LogIngredientsDialog.kt`, 141 l., dialog pełnoekranowy) + edycja inline w `NutritionModule` (ok. l. 700–760: nazwa, ilość, „Popraw liczby”, `LogEditService`) | Jest: gramy/„Zmień produkt”/„Usuń składnik”/„Zapisz”. **Brak:** wybór typu posiłku i godziny w edycji, „+ Dodaj składnik”, „Razem po zmianach”, „Usuń wpis” z cofnięciem 10 s w tym ekranie (cofanie jest w `DiaryUndo`, ale nie tutaj), pole „2 szt. × 63 g (XL)” dla jajek. |
| **Dieta: skaner etykiet** (`Skaner`) | `BarcodeScanner` (`ui/products/BarcodeScanner.kt`, 108 l., sam podgląd kamery) + wynik w `ProductsScreen` (pole EAN, „Szukaj”, „Skanuj”) / `ScanPromptCard` (Kuchnia); etykiety: `LabelPhotosScreen` (361 l.) | **Brak:** jeden ekran skanera z zakładkami Kod kreskowy / Etykieta / Danie, karta wyniku (kcal, B, T, W, „OFF !”, „Potwierdzone z opakowaniem”, „Ilość (g)”, „Dodaj do szkicu · 92 kcal”). Dziś to 3 osobne przepływy w 3 miejscach. |
| **Dziś: check-in poranny** (`Checkin`) | brak osobnego ekranu; elementy rozproszone: waga (`NutritionModule` „Waga dziś”), sen i gotowość (`TodayModule` + `ReadinessPicker`), HRV (`MorningHrvCard`). Istniejący `CheckInModule` = **Check-in TYGODNIOWY** (Tygodniowa Korekta, niedziela). | Plansza „Check-in poranny” (waga ± 0,1, sen chipy 6–8 + „Wpisz…”, suwak gotowości, HRV opcjonalne, „Pomiń dziś”, „Zapisz poranek”) nie ma odpowiednika; otwierana z powiadomienia. |
| **Moje słowa i domyślne** (`Slowa`, spoza listy transzy, ale dotyka Produktów) | `VoiceSettingsCard` (Moje słowa, `ui/kitchen`), `IngredientSettingsUi` + `QualitySettings` (Moje domyślne, propozycje) | Dwa osobne miejsca w Ustawieniach; plansza łączy je w jeden ekran z „PROPOZYCJA”. |
| Nawigacja | `NewNavBar`, `SubTabs` (transza 1 gotowe) | Dieta = Dziennik \| Produkty i dania — plansze Produkty/Przepisy to podekran „Produkty i dania”. |

## 2. Elementy planszy, których NIE ma w kodzie (lista do decyzji)

1. **Suwak gotowości 1–10** (Dziś, Check-in): dziś `ReadinessPicker` = dwa rzędy po 5 pól (decyzja 82). Wymaga komponentu `Slider` ze skokiem 1, etykietami 1–10 i „wyczerpany/pełen sił”; logika zapisu (`morning_readiness`) bez zmian.
2. **Check-in poranny jako osobny ekran** (waga + sen + gotowość + HRV + „Pomiń dziś” + „Zapisz poranek”): wymaga nowego ekranu i trasy; dane i serwisy istnieją (`weight_log`, `morning_readiness`, `MorningHrvService`), ale nie ma jednego „zapisu poranka”. Zapis wagi i snu/gotowości to dziś dwa niezależne zapisy w dwóch miejscach.
3. **Karta serii/odznaki na Dziś** (Złoto, 23 dni, tarcza): silnik `Streaks` istnieje (decyzja 94), UI nie. Dane treningu/cardio/kroków nie mają dziennych wyników w bazie (decyzja 82) — seria „żywienia” da się pokazać, pozostałe nie.
4. **Pierścień kcal + paski makro na Dziś** i nawigacja po dniach w Diecie: dane są (`DailyTargets`, dziennik), widoku nie ma.
5. **Dziennik pogrupowany po posiłkach** z sumami (Śniadanie/Obiad/Kolacja): dziś płaska lista „Dzisiejsze zjedzone posiłki”; `mealType` jest w danych.
6. **Skaner z zakładkami Kod / Etykieta / Danie** i kartą wyniku: zakładka „Danie” (skan kodu dania?) NIE ma żadnej funkcji w aplikacji — do wyjaśnienia, co oznacza.
7. **Edycja wpisu**: wybór posiłku i godziny, „+ Dodaj składnik”, „Razem po zmianach”, „Usuń wpis” z potwierdzeniem i cofnięciem 10 s w jednym ekranie, jajka w sztukach z rozmiarem — częściowo logika jest (`LogEditService`, `DiaryUndo`, `EggSize`), część (zmiana godziny/typu wpisu, dodanie składnika do istniejącego wpisu) wymaga nowej logiki.
8. **„Moje słowa” + „Moje domyślne” na jednym ekranie** z propozycją „Zapisz domyślne / Nie teraz”: dane i serwisy są, ekranu łączącego nie ma.
9. **FAB-y** (Dodaj głosem, Skan kodu, Szukaj produktu, Dodaj własny, Importuj przepis, Włącz tryb kuchenny) w dolnej prawej strefie kciuka: dziś przyciski są w treści.
10. **„Dodaj głosem” w Diecie**: stary „Dyktuj” w `NutritionModule` to osobny moduł (po decyzji 84 usunięto stary asystent, zostało pole „Dyktuj”); plansza oczekuje wejścia do głosu Kuchni. Dyktowanie wg Twojej decyzji jest „osobną rundą”.
11. **Dziś: „Zacznij” trening, FAB kuchenny**: wymagają nawigacji do sesji treningu / startu sesji kuchennej z Dziś (start sesji kuchennej wymaga widocznej akcji + zgody mikrofonu — decyzja 93).

## 3. Plan etapów z ryzykiem (propozycja)

Kolejność od najmniejszego ryzyka; każdy etap = osobny commit + pełny przebieg testów + test na telefonie (flaga wył. i wł.).

| Etap | Zakres | Ryzyko | Uwagi |
|---|---|---|---|
| **2a** | Komponenty wspólne: suwak gotowości, karta z pierścieniem kcal/makro, nagłówek dnia ‹ ›, FAB-y (`BioFab`), karta produktu/dania (znacznik źródła), chip posiłku | niskie | tylko prezentacja, testy Compose; bez ekranów |
| **2b** | **Dziś** (bez serii i „Zacznij”): pierścień kcal/makro, poranek (waga, sen, suwak) — tylko widok istniejących danych i istniejących zapisów | średnie | zapis wagi i snu zostają dwoma zapisami (bez nowej logiki); ryzyko: podwójne źródło wagi (decyzja 12 — tylko `weight_log`) |
| **2c** | **Dieta: dziennik** — nawigacja po dniach, grupowanie po posiłkach, FAB-y; stare moduły (jadłospis AI, zdjęcie+opis) schowane za „Więcej” albo bez zmian | **wysokie** | `NutritionModule` to 764-liniowa funkcja z mieszaną logiką; najpierw wydzielenie widoku z logiki (jak `ChatUiState`), osobny commit „wydzielenie bez zmiany zachowania” |
| **2d** | **Produkty i dania + Przepisy** — karty w stylu planszy, FAB-y, stany list | średnie | ekrany już mają kontrolery; ryzyko: `DishLibraryScreen` tryby, import (tryb ścisły) |
| **2e** | **Edycja wpisu** — nowy ekran w układzie planszy (na `LogEditService`), bez nowych funkcji z pkt 7 na starcie (typ/godzina/dodanie składnika = osobna decyzja) | średnie | funkcje z pkt 7 wymagają zmian w logice i migracji? (godzina/typ wpisu — `nutrition_logs` ma pola; dodanie składnika to nowa operacja w `LogEditService`) |
| **2f** | **Skaner** — jeden ekran Kod/Etykieta (zakładka „Danie” dopiero po decyzji) + karta wyniku | średnie–wysokie | kamera/CameraX i ML Kit (16 KB, uprawnienia); spięcie 3 istniejących przepływów; test tylko na telefonie |
| **2g** | **Check-in poranny** (nowy ekran + trasa + powiadomienie) i suwak w Dziś/Check-in | **wysokie** | nowy zapis „poranka” = nowa logika (spójność z `morning_readiness`, `weight_log`); wymaga decyzji nr 1–2 poniżej |
| **2h** | Seria/odznaka na Dziś (tylko żywienie) | średnie | zależne od danych (`day_status`/`goal_result`), trening/cardio/kroki bez danych |

Poza transzą 2 (zostaje na później): Moje słowa + domyślne (ekran łączony), Mikrofon, Sesje, Modele AI, Podgląd danych, Cykl, Zdrowie, Historia/Odznaki pełne, Atlas, Cardio, Trener.

## 4. Pytania do decyzji (potrzebuję odpowiedzi przed 2b)

1. **Check-in poranny**: czy ma być NOWYM ekranem (trasa, otwierany z powiadomienia 06:30 i z Dziś), czy tylko przebudową karty „Poranek” na Dziś? Plansza sugeruje osobny ekran z „Pomiń dziś”. Czy waga zostaje w obu miejscach (Dieta „Waga dziś” i Check-in), przy jednym źródle `weight_log`?
2. **„Zapisz poranek”**: jeden przycisk zapisuje wagę + sen + gotowość naraz (nowy serwis „poranek”) czy każde pole zapisuje się osobno jak dziś? Co z HRV „opcjonalnie” (osobny pomiar 3 min zostaje osobno)?
3. **Zakładka „Danie” w skanerze**: co ma robić (skan kodu → dania zapisane przez użytkownika? kod QR dania?) — w aplikacji takiej funkcji nie ma. Pominąć w 2f?
4. **Edycja wpisu — zakres**: wystarczy układ planszy na dzisiejszych funkcjach (gramy, produkt, usuń składnik), czy dokładamy zmianę typu posiłku, godziny, „+ Dodaj składnik”, „Usuń wpis” z cofnięciem 10 s (nowa logika + testy)?
5. **Dieta — stare moduły** (jadłospis AI „Tryb mięsny/wege”, „Zdjęcie + opis”, „Dyktuj”): zostawić pod „Więcej” w nowym układzie, ukryć w nowym układzie czy usunąć? Plansza ich nie zawiera.
6. **Seria/odznaka**: pokazać tylko serię żywienia (jedyna z danymi) już w 2b/2h, czy czekać na dzienne wyniki treningu/cardio/kroków?
7. **Dziś: „Zacznij” trening i FAB kuchenny**: „Zacznij” = przejście do Treningu (trasa), czy start sesji? FAB kuchenny = otwarcie Kuchni z Start (wymaga widocznej akcji i zgody mikrofonu) — zgoda na ten przepływ?
8. **Nawigacja po dniach w Diecie** (‹ Dziś ›): edytowanie wpisów z poprzednich dni dozwolone (dziś dziennik edytuje tylko bieżący dzień?) — do potwierdzenia w kodzie przy 2c; czy plansza ma to umożliwiać?
9. **Kolejność transzy**: czy zaczynamy od 2a→2b (Dziś), czy od Dieta/Produkty (najczęściej używane) i zostawiamy Check-in poranny na koniec?
10. **Nazwa „Zdrowie i pomiary” / „Check-in”**: plansza „Dziś: check-in poranny” vs. istniejący Check-in tygodniowy w „Postępy” — zostawiamy obie nazwy i różnicujemy etykietą („Poranek” vs „Tydzień”)?

## 5. Ryzyka przekrojowe

- **Rozmiar `NutritionModule` (764 l.)** — jedna funkcja z logiką; zmiana układu bez wydzielenia = ryzyko regresji (zapis posiłku, potwierdzenia, edycja, „Zjedz Xg”). Mitygacja: etap wydzielenia widoku, testy przed i po.
- **Dwa źródła wagi** (Dieta i Check-in): decyzja 12 (jedno źródło `weight_log`) obowiązuje — oba ekrany piszą przez ten sam serwis.
- **Skaner/kamera**: tylko test na telefonie; zakładki i karta wyniku nie mogą zmienić drogi zapisu (`ProductRepository.lookupBarcode`, produkt z OFF = „do potwierdzenia”, decyzja 108: ostrzeżenie o odchyleniu).
- **Jedno potwierdzenie zapisu** (decyzja 107c) dotyczy tylko posiłku z Kuchni — plansza Edycja/Przepisy nie może go obejść.
- **Testy**: dotychczasowe testy UI są związane z układem transzy 1; nowe ekrany = nowe testy, stare asercje bez zmian przy fladze wył.
- **Android/vivo**: FAB-y w dolnej prawej strefie vs. pasek nawigacji i klawiatura (usterka z transzy 1: pasek „Zapisz” przy klawiaturze) — każdy ekran z polem wpisywania sprawdzić z otwartą klawiaturą.

## 6. Czego NIE robię bez Twojej decyzji
Żadnej implementacji, żadnych zmian w logice, bazie, trasach ani flagach. Po Twoich odpowiedziach na pytania 1–10 i akceptacji planu zaczynam od etapu 2a.
