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
