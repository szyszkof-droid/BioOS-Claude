# Weryfikacja Etapu 6: autopilot siły i cardio, poprawki Diety (`64beadb`)

**Gałąź:** `origin/work/phase6-autopilot-completion` @ `64beadb`, rodzic `831c770` (= `main`).

**Kiedy:** 12.12.2026.

## Werdykt

**NIE scalam. `64beadb` się nie kompiluje: 2 błędy w kodzie aplikacji i 2 w nowych testach.** Na oryginalnym commicie nie uruchomił się żaden test, więc nie ma też APK do sprawdzenia na telefonie. `main` zostaje na `831c770`, a na vivo został czysty APK z `main`.

Po 4 drobnych poprawkach (tylko w kopii roboczej, nic nie wypchnięte) wszystko się kompiluje. Zostaje 1 nieudany test: fałszywy alarm `SexTest` na słowie „interwałem”.

## Bramka (czysta kopia `64beadb`, po `./gradlew --stop`)

| Komenda | Wynik |
|---|---|
| `:app:testDebugUnitTest --rerun-tasks` | **BUILD FAILED na kompilacji (`compileDebugKotlin`): 0 testów**, nowe klasy się nie uruchomiły |
| `SettingsNavigationTest` osobno | BUILD FAILED na kompilacji |
| `:app:testGptUnitTest --tests "com.bioos.data.products.GptCatalogTest"` | BUILD FAILED na kompilacji |
| `:app:assembleGpt` | BUILD FAILED (`compileGptKotlin`) |

### Błędy kompilacji (do poprawienia)

| # | Miejsce | Błąd | Poprawka (sprawdzona w kopii) |
|---|---|---|---|
| C1 | `CardioIntervalsAndSafety.kt:142` | `it.ref.exercise?.primary`: `Exercise` nie ma pola `primary` | `it.ref.exercise?.group` (`Exercise.group: MuscleGroup`) |
| C2 | `CardioGpsModule.kt:380` | `ref.exercise?.primary`, ten sam błąd | `ref.exercise?.group` |
| C3 | `CardioIntervalsAndSafetyTest.kt:63` (test) | `ProgressionKind.KEEP` nie istnieje | `ProgressionKind.HOLD` (wartości to `START, ADD_LOAD, ADD_REPS, HOLD, HOLD_HARD, HOLD_FAILED, DELOAD`) |
| C4 | `StrengthAutopilotTest.kt:26` (test) | `ProgressionKind.KEEP` | `ProgressionKind.HOLD` |

Diff: `phase6_compile_fix.diff` (kopia w folderze roboczym).

### Informacyjnie: kopia `64beadb` + C1–C4 (nie jest bramką)

- **Kompilacja** aplikacji i testów (debug i gpt): OK.
- **`testDebugUnitTest --rerun-tasks`:** **2717 / 2698 / 1 / 18**.
- **Nowe i zmienione klasy:** `StrengthAutopilotTest` 4/4, `CardioIntervalsAndSafetyTest` 4/4, `Phase6DietPolishTest` 2/2, `TrainingPlanNavigationTest` 6/6.
- **T1. Jedyna porażka:** `SexTest` › „w tekstach aplikacji nie ma form rodzajowych 1 osoby (zrobilem, zapisalem i podobne)” zwraca `CardioIntervalsAndSafety.kt:63: interwałem expected:<0> but was:<1>`.
  - Tekst „Spokojny rozruch w … bpm przed pierwszym interwałem.” jest poprawny; „interwałem” to narzędnik od „interwał”, a nie forma „zrobiłem”.
  - To ten sam typ fałszywego alarmu co „masłem” (K1 w Etapie 4).
  - **Poprawka:** dopisać „interwałem” do `allowedWords` w `SexTest.kt:149` albo przeformułować tekst, np. „przed pierwszym odcinkiem 4 min”.

## Telefon

**Nic nie sprawdzałem.** Z gałęzi nie da się zbudować APK, a kopii z moimi poprawkami nie instaluję, bo polecenie dotyczyło zbudowanego APK z gałęzi.

Nie sprawdzone więc wszystkie punkty z listy:
- **Siła:** czas sesji na karcie dnia, „Autopilot siły” (korektor domyślnie wyłączony, limit 45/60/75/90/Bez limitu), blokada zapisu serii do wyboru RIR.
- **Cardio:** karta „Interwały 4×4 · Protokół norweski”, informacja o filtrze 3 spójnych odczytów (C17).
- **Dieta i przepisy:** brak duplikatów „Banan” / „Banan, surowy”, neutralny kolor „do potwierdzenia !”, klikalna etykieta OFF, przyciski na dole listy przepisów (C19).

Na vivo nadal jest czysty APK z `main` (`831c770`, „Rewizja kodu: 831c770”).

## Przegląd kodu (bez uruchomienia na telefonie) **[kod]**

- **RIR:** brak wartości domyślnej. Dopóki nie wybierze się 0/1/2/3+, widać „Wybierz RIR (ile powtórzeń zostało w zapasie), aby zapisać serię.”, a stepper „Dokładny RIR” pokazuje się dopiero przy wartości spoza 0–2 (`ActiveSetScreen.kt`).
- **Konfiguracja:** `dailyStrengthCorrectorEnabled = false` i `maxStrengthSessionMinutes = 75` (`UserProfileConfig`).
- **C17:** `SustainedHrPeakFilter` w teście wysiłkowym; przy braku odczytu tekst „Oczekiwanie na 3 spójne odczyty z pasa (filtr zakłóceń)” (`HrTestScreen.kt`).
- **Etykieta OFF:** w dzienniku jest klikalna i pokazuje „OFF = Open Food Facts, dane społeczności — warto porównać z opakowaniem.” (`DiaryEntryRow.kt`).
- **C19:** pod listą przepisów jest odstęp 120 dp, żeby przyciski ostatniej pozycji nie chowały się pod dolnym paskiem (`RecipesScreen.kt`).

## Do zrobienia przed scaleniem

1. Lead Engineer poprawia C1–C4 i T1, a przed wypchnięciem uruchamia co najmniej `./gradlew :app:compileDebugUnitTestKotlin :app:assembleGpt`. To trzeci kolejny commit (`efa5978`, `b5f86af`, `64beadb`), który nie kompilował się po wypchnięciu.
2. Ponowna bramka na czystym commicie (0 błędów), potem instalacja APK z gałęzi i kontrola ekranów z listy, a przy pozytywnym wyniku scalenie do `main` i APK z `main` na vivo.

## 2. Weryfikacja `1c1ec87` i scalenie do `main` (13.12.2026) **[uruchomione] [vivo]**

### Werdykt

**Bramka zielona (0 nieudanych), a kontrola na telefonie bez uwag krytycznych.** `work/phase6-autopilot-completion` scalone do `main` przez przewinięcie: `origin/main` przeszło z `831c770` na **`1c1ec87`**. Na vivo został APK z `main`.

Poniższe uwagi to P2/P3 do kolejnego kroku; nie blokują scalenia.

`1c1ec87` = `64beadb` + C1–C4 (`Exercise.group`, `ProgressionKind.HOLD`) + T1 („interwałem” w `allowedWords`), dokładnie jak proponowano.

### Bramka (czysta kopia `1c1ec87`, po `./gradlew --stop`)

| Komenda | Wynik |
|---|---|
| `:app:testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL (3 min 22 s): **2717 / 2699 / 0 / 18** |
| w tym nowe/zmienione | `StrengthAutopilotTest` 4/4, `CardioIntervalsAndSafetyTest` 4/4, `Phase6DietPolishTest` 2/2, `TrainingPlanNavigationTest` 6/6 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `:app:testGptUnitTest --tests "com.bioos.data.products.GptCatalogTest"` | 1 / 1 / 0 |
| `:app:assembleGpt` | OK (APK 13.12 09:30:22) |

### Telefon (APK z `1c1ec87`, zainstalowany 09:30:59)

| Punkt | Wynik |
|---|---|
| Siła: czas sesji | ✓ „Ćwiczenia: 7 · Serie robocze: 23 · Szac. czas: ~74 min” i „Dopasowano do limitu 75 min (−4 serii; bazowo ~86 min)”. Limit 60 min daje 17 serii, ~57 min, „−10 serii”; wróciłem do 75 min |
| Siła: „Autopilot siły” | ✓ „Dzienny korektor objętości (HRV / sen)” z opisem „Domyślnie wyłączony…”, przełącznik wyłączony; limity 45/60/75/90 min i „Bez limitu”, zaznaczony 75 min |
| Siła: RIR | ✓ brak wartości domyślnej („RPE —”), „Zapisz serię 1” wyszarzony z „Wybierz RIR (zapas powtórzeń) przed zapisem serii.”; po wyborze RIR 2 przycisk aktywny, „RPE 8”. Wyszedłem bez zapisu, sesja się nie zaczęła („0/4 serii”) |
| Cardio: interwały 4×4 | ✓ przy priorytecie interwałów 1 (na chwilę, potem z powrotem 0) karta „INTERWAŁY 4×4 · PROTOKÓŁ NORWESKI”: „Cel pracy (85–95% HRmax): 154–172 bpm · Odpoczynek: 109–127 bpm” (HRmax 181) i blokada „Interwały 4×4 wstrzymane: następny w rotacji jest ciężki dzień nóg (9 serii). Wybierz spokojną Strefę 2.”; przyciski „Strefa 2” / „Tryb 4×4 (38 min)” |
| C17 (Test wysiłkowy) | ✓ po „Rozpocznij pomiar” bez pasa: „Oczekiwanie na 3 spójne odczyty z pasa (filtr zakłóceń)”; „Zakończ pomiar” bez zapisu |
| „do potwierdzenia !” | ✓ neutralny szary zamiast czerwonego |
| Duplikaty „Banan” / „Banan, surowy” | ✓ duplikatu nie ma, ale zostaje gorsza pozycja (N1) |
| Etykieta OFF w dzienniku | ✓ dotknięcie „! OFF” pokazuje „OFF = Open Food Facts, dane społeczności — warto porównać z opakowaniem.” (wpis testowy usunięty) |
| C19 (przepisy) | ✓ po przewinięciu przyciski ostatniego przepisu („Zrobione”, „Edytuj”, „Duplikuj”, „Usuń”) są w pełni nad przyciskami „Z tekstu / Nowy przepis / Importuj przepis”; przed przewinięciem częściowo zasłonięte (N5) |

### Uwagi (niekrytyczne)

- **N1 · P2 · Usuwanie duplikatów zostawia gorszą pozycję.**
  - Dla „banan” zostaje „Banan” (zapisane z internetu, „do potwierdzenia !”), a znika potwierdzony „Banan, surowy” (USDA). `dedupSignature` zachowuje pierwszy, wyżej oceniony wynik, a „Banan” ma premię za dokładną nazwę.
  - Wartości są te same (89 kcal), więc to nie błąd liczb.
  - Propozycja: przy duplikacie zostawiać pozycję potwierdzoną i referencyjną przed niepotwierdzoną kopią z internetu.
- **N2 · P2 · Angielskie nazwy z baz referencyjnych.**
  - Dla „banan” 17 z 20 wyników to angielskie pozycje Matvaretabellen, CIQUAL i USDA bez polskiej nazwy, np. „Muffin, banana”, „Pepper, banana, raw”, „SILK Banana-Strawberry soy yogurt”, „Pie, banana cream, prepared from recipe”.
  - Problem istnieje od wyszukiwania w bazie referencyjnej (Etap 5), nie jest regresją Etapu 6.
  - Propozycja: pozycje bez `polishLabel` niżej w kolejności, z limitem, albo pod „Pokaż więcej”.
- **N3 · P3 · Ustawienia „Autopilot siły” trudno znaleźć.**
  - Prowadzi do nich tylko „Plan tygodnia i historia” na samym dole listy ćwiczeń. Profil i ustawienia → „Plan treningowy” otwiera kartę dnia, nie ustawienia.
  - Wyłączony przełącznik ledwo widać na ciemnym tle, a zaznaczony limit jest liliowy (stary styl) zamiast zielonego akcentu.
- **N4 · P3 · Podwójna podpowiedź RIR.** Ta sama informacja jest w karcie (częściowo pod paskiem) i nad przyciskiem zapisu.
- **N5 · P3 · Przyciski listy przepisów stale rozwinięte.** „Z tekstu / Nowy przepis / Importuj przepis” na starcie zasłaniają „Zrobione” i „☆ Ulubione” ostatniego przepisu; trzeba przewinąć. Propozycja: jeden przycisk „+”, który rozwija menu.
- **N6 · P3 · Zawijanie tekstu.** W „Szac. czas: ~74 min” samo słowo „min” przeskakuje do nowej linii.

### Stan telefonu na koniec

- APK z czystego `main` = `1c1ec87` (`assembleGpt` 09:46), zainstalowany 09:47:15. „Interfejs i aplikacja”: „Rewizja kodu: 1c1ec87”, „Data kompilacji: 2026-12-13 09:45”.
- Profil po teście bez zmian: priorytet interwałów z powrotem 0 („Profil zapisany, cele przeliczone.”), podział tygodnia i plan siły jak przed testem. Limit sesji 75 min, korektor wyłączony.
- Dziennik 13.12 pusty: jedyny wpis testowy (Banan Nektar 200 g) usunięty.
- Dieta jest w **trybie prostym**. Dziś go nie przełączałem; 12.12 wieczorem był dokładny, więc zmiana nastąpiła między sesjami.

### NIE sprawdzono na telefonie

- Zapisu serii i kalibracji RIR (zapis tworzy sesję treningową).
- Korektora dziennego przy niskim HRV/śnie, bo nie ma pomiarów HRV.
- Alarmu HRmax/RR na żywo (brak pasa H9).
- Samych interwałów 4×4 w trakcie sesji.
- „Wiele z foto” i płatnego AI (zgodnie z poleceniem).
