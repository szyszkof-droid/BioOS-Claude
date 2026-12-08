# Weryfikacja Etapu 0 po poprawce: `work/phase0-foundation` @ `0b980d7` (8 grudnia 2026)

**Recenzent:** Claude (Claude Code).
**Poprzedni przegląd:** `docs/PRZEGLAD_ETAP0_2026-12-08.md` (dla `8afed05`).

**Oznaczenia:**
- **[uruchomione]**: potwierdzone uruchomieniem;
- **[vivo]**: sprawdzone na telefonie vivo V2366GA (APK z `0b980d7`, w aplikacji widać „Rewizja kodu: 0b980d7”);
- **[kod]**: wynika z czytania kodu.

## 0. Werdykt

- **Aplikacja: wszystko z listy kontrolnej przechodzi na telefonie.** Reset czyści dokładnie historię trenera, „kolana” znikają, strefa 2 wynosi 123–137 bpm, plan ma 3 dni Full Body, Wstecz działa.
- **Testy: NIE są zielone.** 4 nieudane, wszystkie po stronie testów, nie aplikacji (sekcja 2).

Zgodnie z zasadą 2 z CLAUDE.md (nie scalamy przy czerwonych testach) potrzebna jest jeszcze mała poprawka samych testów (sekcja 4). Po niej wystarczy powtórzyć bramkę JVM. Telefonu nie trzeba sprawdzać ponownie, bo zmiana dotyczy wyłącznie testów.

## 1. Kompilacja i testy **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt testDebugUnitTest --rerun-tasks --continue` | `assembleGpt` OK (`app-gpt.apk`, 128 MB). `testDebugUnitTest`: **2645 uruchomionych / 2623 zaliczone / 4 nieudane / 18 pominiętych** (2 min 58 s). |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest` | **1 / 1 / 0**, BUILD SUCCESSFUL. |

Lint pominięty (`-x lintVital*`): AGP 8.7.3 nie działa na JDK 25 (CLAUDE.md).

## 2. Cztery nieudane testy: przyczyny **[uruchomione]** **[kod]**

**1. `WeeklySplitTest` › „4 dni z priorytetem siły 3 i strefy 2 równej 2 …” (nowy test z `0b980d7`)**
- Wynik: `expected:<1> but was:<2>` w linii 41 (`zone2StackedSessions`).
- **Błąd jest w teście.** Priorytet strefy 2 = 2 daje 3 sesje po 45 min. Przy 3 dniach siły zostaje 1 wolny dzień, więc 1 sesja trafia na osobny dzień, a 2 po treningu siłowym.
- Telefon pokazuje to samo: „Strefa 2: 3× ok. 45 min (razem 135 min/tydz.) (2 po treningu siłowym)”.
- **Poprawka:** `assertEquals(2, s.zone2StackedSessions)`.

**2. `RecipesFlowTests` ×3:** `listaPrzegladuWyroznia_DoWyboruINieznaneIBlokujeZapisDoDecyzji`, `zatwierdzPewneCofnijIBlokadaZapisuDoZatwierdzenia`, `iloscWspolnaDlaOpcjiWymagaPotwierdzeniaPrzedZapisem`
- Wynik: „No node found … in scrollable container”.
- **Przyczyna:** testy przewijają listę formularza do komunikatu błędu (linie 160, 198, 222). Po B11 komunikat jest poza listą, nad przyciskami, więc przewijanie listy go nie znajdzie.
- **Poprawka:** usunąć te 3 wywołania `performScrollToNode(...)` i zostawić następujące po nich `onNodeWithText(...).assertIsDisplayed()`. Asercja zostaje ta sama, a nawet jest mocniejsza: komunikat ma być widoczny bez przewijania.
- Uwaga recenzenta: przy B11 nie zaznaczyłem, że te testy trzeba będzie dostosować.

## 3. Telefon: lista kontrolna Etapu 0 **[vivo]**

**Metoda:**
- Pełna kopia bazy przez „Ustawienia → Kopia zapasowa i eksport → Zapisz kopię SQLite” przed resetem i po nim.
- Pliki zgrane przez `adb`, liczby wierszy porównane skryptem.
- Obie kopie usunięte potem z folderu Pobrane na telefonie.
- Wariant `gpt` nie jest „debuggable”, więc `run-as` nie działa.

| # | Sprawdzenie | Wynik |
|---|---|---|
| 1 | „Kolana” widoczne przed resetem | **OK** w 4 miejscach:<br>• lista Ustawień: „Dni treningowe: 4 · Siłownia · ograniczenia: kolana”;<br>• karta „Zapisany profil”: „! Aktywne ograniczenia w generatorze planu: kolana”;<br>• podsumowanie „Sprzęt i ograniczenia”: „Siłownia · Ograniczenia: kolana”;<br>• przycisk „Wyczyść ograniczenia (kolana)”. |
| 2 | Okno resetu | **OK.** Pole „Wyczyść wpisane ograniczenia stawów („kolana”)” jest domyślnie **odznaczone** (B4). Zaznaczone ręcznie do testu. |
| 3 | Reset: co znika | **OK:**<br>• `workout_sessions` 4 → 0;<br>• `strength_sets` 5 → 0;<br>• `telemetry_points` 144 → 0;<br>• `training_plan` 1 → 0, `plan_day` 2 → 0, `plan_item` 18 → 0;<br>• `training_block` 1 → 0;<br>• `morning_readiness` 1 → 0. |
| 4 | Reset: co zostaje | **OK:**<br>• `user_profile` 1;<br>• `weight_log` 1;<br>• `products` 24, `product_micro` 49;<br>• `recipes` 1;<br>• `daily_goal_snapshot` 4, `goal_result` 15, `day_status` 1 (B3);<br>• `step_history` 4;<br>• `correction_event` 4;<br>• `usda_food` 7793.<br>Obwodów (`body_measurements`) i dań (`saved_dishes`) było 0, więc ich zachowania nie da się potwierdzić na telefonie. Z kodu: reset ich nie rusza. |
| 5 | „Kolana” po resecie | **OK.** `user_profile.injuries` = pusty; ostrzeżenie zniknęło z karty resetu. |
| 6 | Strefa 2 = 123–137 bpm (B1 w resecie) | **OK.** Przygotowanie: wzór Tanaka (HRmax 181), spoczynkowe 64, progi ręcznie ustawione na 110–128 (stan „nieskalibrowany”). Po resecie „Zapisany zakres treningowy · strefa 2: **123–137 bpm**”. Przy błędzie B1 wyszłoby ok. 84–89. |
| 7 | Bez planu brak karty bloku (C6) | **OK.** Po resecie „Brak planu siłowego.” i brak „Tydzień N z M”. |
| 8 | Nowy plan | **OK.**<br>• Podział: „Siła: 3 dni; Strefa 2: 3× ok. 45 min (razem 135 min/tydz.) (2 po treningu siłowym)”.<br>• Plan: „Full Body (3 dni siłowych)”: A 7 ćwiczeń / 27 serii, B 7 / 25, C 9 / 27. Wcześniej 2 dni po 42 i 38 serii; tydzień podobnie: 79 vs 80 serii.<br>• Blok „tydzień 1 z 5” liczony od dnia generowania.<br>• Przysiad wrócił do planu po wyczyszczeniu kolan. |
| 9 | Wstecz (B2) | **OK.** Dziś → Dieta → Trening, potem Wstecz → **Dieta**, Wstecz → **Dziś**, Wstecz → aplikacja zamknięta. Wstecz z podstrony Ustawień wraca na listę Ustawień. |

## 4. Do zrobienia przed scaleniem

1. `WeeklySplitTest`: oczekiwane `zone2StackedSessions` = 2.
2. `RecipesFlowTests`: usunąć 3 × `performScrollToNode(hasText(komunikat))` (linie 160, 198, 222).
3. `GptCatalogTest`: komentarz jest nieprawdziwy. Dodatkowy produkt to **„olej słonecznikowy wyborny” (Wyborny, EAN 5905279893245, 901 kcal)** z `off-pl.gzip`, a nie smalec 902 kcal (smalec USDA jest w innym katalogu). Liczba 22981 jest dobra.
4. Bramka: `./gradlew assembleGpt testDebugUnitTest --rerun-tasks` → oczekiwane 2645 / 2627 / 0 / 18, plus `GptCatalogTest`. Liczby wpisać w opis commita.

## 5. Uwagi niezablokowujące (do decyzji użytkownika lub na później)

- **C20:** test `LabelManualNavigationTest` przełączono na wejście „Skanuj kod kreskowy”. Z wyszukiwarki nadal nie ma drogi do zakładki „Etykieta” (`if (!fromSearch)`). W przeglądzie z rana to była **decyzja użytkownika**: zamierzone czy brak drogi. Trzeba ją potwierdzić.
- **Resztki C1 i B5:**
  - Na ekranie „Tętno i kalorie” jednocześnie widać „Zapisany zakres · strefa 2: 123–137” i „Z2 · Baza tlenowa 60–70% HRR: 134–145”. Dwie różne „strefy 2” na jednym ekranie.
  - Kalibracja nadal rozpoznaje stan nieskalibrowany po wartościach 110/128.
  - Zmiana wieku lub HRmax po kalibracji nie przelicza strefy.
  - Tętno spoczynkowe 64 pochodzi z ustawień, a nie z porannych pomiarów.
  - Dobry kandydat do Etapu 1 (autopilot cardio).
- **`HeartRateZonesTest`** sprawdza samą funkcję Karvonena, a nie miejsca wywołań, w których był błąd B1. Na telefonie ścieżka resetu jest sprawdzona; ścieżki zapisu profilu i onboardingu nie (sekcja 6).
- **Ćwiczenie własne „Testowe wyciskanieR”** zostaje po resecie, bo blok B8 został usunięty, zgodnie z zaleceniem. Usunąć ręcznie razem z innymi danymi testowymi przed użyciem.
- **`observeSessionAvgBpm()`** liczy `AVG` po całej tabeli telemetrii i emituje przy każdym nowym punkcie (co 3 s w trakcie sesji GPS). Przy obecnych ilościach to nie problem; można zawęzić do sesji z listy.

## 6. NIE sprawdzono na telefonie

- Kalibracja strefy 2 przy **zapisie profilu** (`saveProfileDraft`) i przy **onboardingu** (wymaga czystej instalacji). Sprawdzone tylko w resecie.
- Sesja GPS: postój bez fałszywego dystansu, punkty tętna bez GPS, średnie tętno i tempo na liście, filtr GPS przy wolnym marszu.
- H9: zerowanie licznika artefaktów przy rozłączeniu (C14).
- Rotacja dnia tylko po serii z planu (C5).
- Formularz przepisu (B11) i skaner (B12) na telefonie. Na JVM pokryte testami UI.
- Smalec 902 kcal przyjmowany przy imporcie USDA (C7).

## 7. Stan danych testowych na telefonie po weryfikacji

- Historia trenera wyczyszczona.
- Nowy plan 3 dni.
- Wzór HRmax: Tanaka; strefa 2: 123–137.
- „Kolana” usunięte.
- Zostają do usunięcia przed użyciem: ćwiczenie „Testowe wyciskanieR” oraz pozostałe dane testowe z sekcji 11 raportu `PRZEGLAD_GPT_BIOOS_2026-12-08.md` (m.in. zgody Bluetooth i lokalizacji).

## 8. Bramka JVM po `e41b598` (tylko pliki testowe) **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt testDebugUnitTest --rerun-tasks --continue` (lint pominięty, JDK 25) | BUILD SUCCESSFUL, 3 min 23 s. `testDebugUnitTest`: **2645 uruchomionych / 2627 zaliczonych / 0 nieudanych / 18 pominiętych** |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest --rerun-tasks` | **1 / 1 / 0**, BUILD SUCCESSFUL |

Diff `0b980d7..e41b598` zawiera wyłącznie 3 pliki testowe, zgodnie z sekcją 4. Wyniki z telefonu (sekcja 3) pozostają ważne, bo kod aplikacji się nie zmienił. **Etap 0: bramka zielona.** Do decyzji użytkownika zostają punkty z sekcji 5.
