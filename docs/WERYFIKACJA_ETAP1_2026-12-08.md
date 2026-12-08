# Weryfikacja Etapu 1: `work/phase1-indicators` @ `6c866d1` (8 grudnia 2026)

**Recenzent:** Claude (Claude Code).
**Zakres:** `git diff e41b598..6c866d1` (18 plików, +623 / −31), bramka JVM, telefon vivo V2366GA.

**Oznaczenia:**
- **[uruchomione]**: potwierdzone uruchomieniem;
- **[vivo]**: sprawdzone na telefonie (APK z `6c866d1`, w aplikacji „Rewizja kodu: 6c866d1”);
- **[kod]**: wynika z czytania kodu.

## 0. Werdykt

**Bramka JVM NIE jest zielona: 2 nieudane testy.**
- **`CardioIndicatorsTest`:** błąd arytmetyczny w nowym teście; kod liczy dobrze.
- **`SquatHistoryTest`:** test UI niestabilny pod obciążeniem. Osobno przechodzi 2 z 2 razy.

**Kod:** w porządku jako fundament wskaźników, ale ma 3 uwagi P2:
- F1: wydajność listy sesji cardio;
- F2: limit 10 serii na sesję nie jest pilnowany per sesję;
- F3: HRR60 cardio nie jest podpięte.

**Telefon:** potwierdziłem tylko to, co da się zobaczyć bez paska H9 i bez kilku tygodni danych. Reszta wymaga H9 albo historii pomiarów (sekcja 4).

## 1. Bramka JVM **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt testDebugUnitTest --rerun-tasks --continue` (lint pominięty, JDK 25) | `assembleGpt` OK. `testDebugUnitTest`: **2655 uruchomionych / 2635 zaliczonych / 2 nieudane / 18 pominiętych** (BUILD FAILED, 3 min 1 s) |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest` | 1 / 1 / 0 |
| `./gradlew testDebugUnitTest --tests com.bioos.ui.SquatHistoryTest --rerun-tasks` (2 razy) | 2 × BUILD SUCCESSFUL |

**Nowe i rozszerzone testy:**

| Klasa | Testy | Nieudane |
|---|---:|---:|
| `CardioIndicatorsTest` | 5 | **1** |
| `StrengthTrendTest` | 2 | 0 |
| `CardioSessionTextTest` | 7 | 0 |
| `WeeklyCorrectionTest` | 37 | 0 |

### Nieudane testy

**T1 · `CardioIndicatorsTest` › „czas w strefie 2 i wydajnosc tlenowa…” (linia 34): `expected:<130> but was:<129>`.**
- **Błąd jest w teście.** Średnia z 20 próbek: (3 × 115 + 15 × 130 + 2 × 145) / 20 = 2585 / 20 = 129,25 → **129**.
- **Poprawka:** `assertEquals(129, m.avgBpm)`.
- Przy okazji poprawić komentarz w linii 40: 5 min × 129 = 645 uderzeń, 1000 / 645 = **1,55** m na uderzenie. Asercja `1.54 ± 0.01` przechodzi na granicy tolerancji; lepiej `1.55`.

**T2 · `SquatHistoryTest` › `squatSetsAppearInOrderUnderTheCorrectTrainingDate`: `ComposeTimeoutException` po 10 s (linia 110).**
- Uruchomiony osobno przechodzi 2 z 2 razy. W pełnym przebiegu dla `e41b598` też przechodził.
- Etap 1 nie zmienia historii sesji siłowych. To niestabilność testu UI przy obciążeniu (wcześniej podobny wyścig opisuje decyzja 69, A2).
- Zasada 1 z CLAUDE.md wymaga zielonego **pełnego** przebiegu, więc trzeba go powtórzyć po poprawce T1. Jeżeli T2 znów nie przejdzie, zdiagnozować go (przyczyna, nie wydłużanie limitu na ślepo).

## 2. Uwagi z kodu

### F1 · P2 · „Ostatnie sesje” cardio przeliczają całą telemetrię 20 sesji przy każdym nowym punkcie, na wątku UI **[kod]**

**Gdzie:** `CardioSessionService.observeRecent` łączy (`combine`) listę sesji z `observeSessionAvgBpm()`.
- To drugie zapytanie emituje przy każdej zmianie `telemetry_points`, czyli co 3 s w trakcie sesji GPS.
- Przy każdej emisji wczytuje `getTelemetryForSessions` (wszystkie punkty z tętnem 20 sesji) i dla każdej liczy `CardioIndicators.analyze`.
- Przepływ zbiera `collectAsState` w `CardioGpsModule`, bez `flowOn`. `groupBy` i `analyze` działają więc w kontekście kompozycji (wątek główny); na wątku I/O idzie tylko samo zapytanie Room.

**Skutek:** godzinna sesja to ok. 1200 punktów, a 20 takich sesji to ok. 24 tys. próbek. Wszystkie są analizowane co 3 s na wątku UI, gdy ekran cardio jest otwarty w trakcie treningu.

**Poprawka (do wyboru):**
- liczyć wskaźniki raz, przy zakończeniu sesji (zapis w sesji albo pamięć podręczna po `sessionId`, bo telemetria zakończonej sesji się nie zmienia);
- pomijać sesję trwającą;
- co najmniej `flowOn(Dispatchers.Default)`.

### F2 · P2 · Limit `MAX_SETS_PER_GROUP_PER_SESSION = 10` ogranicza tydzień, a nie sesję **[kod]**

**Gdzie:** `PlanSets.forWeek` ogranicza sumę tygodniową do `liczba dni z grupą × 10`. Potem `VolumePlanner.distribute(total, keys.size)` dzieli serie **równo na pozycje planu**, nie na dni.

**Przykład:** klatka 16 serii w tygodniu (średnio zaawansowany, szczyt). Dzień A ma 2 ćwiczenia na klatkę, dzień B jedno. Limit tygodniowy to 2 × 10 = 20, więc niczego nie przycina. Podział 6/5/5 daje **11 serii klatki w dniu A**.

Test `StrengthTrendTest` sprawdza tylko plan z jednym dniem; tam limit tygodniowy i sesyjny są tym samym. Grupa i tak musi wystąpić ≥ 2 dni (CLAUDE.md), więc limit tygodniowy wynosi ≥ 20 = `ABSOLUTE_MAX` i w praktyce **nigdy nie działa**.

**Poprawka:** dzielić `total` najpierw na dni, potem na pozycje w dniu, z limitem 10 na dzień. Dołożyć test z nierównym rozkładem pozycji.

### F3 · P2 · HRR60 w cardio nie jest liczone **[kod]**

- `CardioIndicators.computeHrr60` nie ma wywołań, a `CardioSessionMetrics.hrr60DropBpm` jest zawsze `null`.
- Po „Stop” sesji GPS telemetria przestaje się zapisywać, więc z danych sesji HRR60 nie da się policzyć. Potrzebny byłby zapis tętna jeszcze przez ok. 75 s po zakończeniu.
- HRR60 w Sile istniało już wcześniej (`StrengthModule`, `measuredHrr60Drop`).
- Opis etapu wymienia HRR60 cardio jako zrobione. W aplikacji go nie ma.

### F4 · P3 · Jeden „dryf” to dwie różne miary **[kod]**

- Gdy ≥ 50% próbek w obu połowach ma prędkość ≥ 0,3 m/s, `computeDriftPct` liczy rozjazd Pa:HR (prędkość / tętno, Friel). W przeciwnym razie, np. na bieżni bez GPS, sam wzrost tętna.
- Lista pokazuje obie wartości jako „dryf ±x%”, a klasyfikacja <5 / 5–10 / >10% pochodzi z Pa:HR.
- Sesje z postojami (światła, przerwy) liczą się bez wykrywania stałego tempa.

**Sugestia:** inna etykieta („dryf HR” vs „Pa:HR”) i pomijanie odcinków bez ruchu.

### F5 · P3 · Wskaźniki bez użycia w aplikacji **[kod]**

- **Liczone, ale nigdzie niepokazywane:** `metersPerBeat`, `driftStatus`, `StrengthTrend.analyzeExercises` (KDoc mówi „wejście do Etapu 2”).
- **Nieużywane stałe:** `Thresholds.MASS_RATE_PCT_*` i `CUT_RATE_PCT_*`. „% masy/tydz.” trafia tylko do tekstu raportu i nie wpływa na reguły.
- **Wada klasyfikacji:** `analyzeExercises` daje `STAGNANT` już po jednej sesji bez poprawy (`stalled < 3`). To jest w sprzeczności z definicją „stagnacja ≥ 3 sesje”. Lepsza byłaby osobna klasa, np. „bez zmian”.

### F6 · P3 · Dwie „strefy 2” nadal na jednym ekranie **[vivo]**

Dodane objaśnienie jest pomocne. Mimo to ekran pokazuje jednocześnie:
- „Z2 · Baza tlenowa 60–70% HRR: 134–145 bpm”;
- „Strefa 2 · Karvonen 123–137 bpm”.

Do decyzji użytkownika: inna nazwa wiersza tabeli albo jedna definicja.

### Co jest dobre **[kod]**

- **C18 (`plannedGroups`):** reguły 3, 5 i 9 nie dokładają serii grupom spoza planu. Fallback = wszystkie grupy, gdy planu nie ma. Testy w `WeeklyCorrectionTest`.
- **WHtR ≥ 0,50 i tempo w % masy:** tylko porada i linia w raporcie, bez zmiany kcal. To zgodne z zasadą „max 2 zmiany”. Próg 0,5 odpowiada literaturze (Ashwell 2012, NICE 2022).
- **`CardioIndicators`:** czysta funkcja z testami. Czas w strefie ważony odstępami z limitem luki 30 s, pominięcie 2 min rozgrzewki w dryfie, minimalne progi danych (≥ 10 min, ≥ 6 próbek).

## 3. Telefon **[vivo]**

| Sprawdzenie | Wynik |
|---|---|
| Wersja | „Rewizja kodu: 6c866d1”, „Data kompilacji: 2026-12-08 22:15”, „Schemat bazy: v37” |
| Tętno i kalorie: objaśnienie tabeli 5 stref | **OK.** „Orientacyjna tabela 5 stref (Z5 wyznacza próg alarmu w treningu siłowym). Twój cel cardio Strefy 2 używa Karvonena 50–62% HRR.” |
| Mediana porannego RHR | Przycisk „Użyj RHR z porannych pomiarów” **niewidoczny**. To zgodne z kodem: po resecie z Etapu 0 jest 0 porannych pomiarów, a `cardioResting` wymaga ≥ 3 w 7 dniach. Działania nie potwierdzono. |
| Plan siłowy, limit na sesję | Bez zmian względem Etapu 0: A 7 ćw. / 27 serii, B 7 / 25, C 9 / 27. Najwięcej serii jednej grupy w sesji: **5** (przysiad A, przysiad do ławki B). Dla tego profilu limit niczego nie zmienia (por. F2). |

## 4. NIE sprawdzono na telefonie (i dlaczego)

| Funkcja | Czego wymaga |
|---|---|
| Z2 %, dryf w „Ostatnich sesjach” | Paska H9 na klatce i sesji GPS ≥ 10 min. Bez tętna wskaźniki są puste, a lista jest pusta po resecie. |
| Mediana porannego RHR | ≥ 3 porannych pomiarów HRV z H9 w ostatnich 7 dniach. |
| HRR60 cardio | Nie jest podpięte (F3). |
| Stagnacja ćwiczeń | Nie ma jej w interfejsie (F5); tylko JVM. |
| C18, WHtR, % masy/tydz. | Raportu check-in, czyli ≥ 3 ważeń w tygodniu przez 2 tygodnie i 2 pomiarów talii. Tylko JVM (`WeeklyCorrectionTest`). |

**Propozycja:** jedna sesja testowa z użytkownikiem i H9 (spacer ≥ 12 min). Sprawdzi Z2 %, dryf, średnie tętno, tempo i filtr postoju GPS z Etapu 0.

## 5. Do zrobienia przed scaleniem

1. T1: `assertEquals(129, m.avgBpm)` i komentarz 645 uderzeń / 1,55 m.
2. Pełny przebieg `./gradlew assembleGpt testDebugUnitTest --rerun-tasks`: oczekiwane **2655 / 2637 / 0 / 18**. Jeżeli T2 znów nie przejdzie, zdiagnozować.
3. F1–F3 (P2): naprawić teraz albo wpisać jawnie do Etapu 2. F3 przynajmniej usunąć z opisu jako „zrobione”.

## 6. Po poprawce `c8b9831` (T1–T2, F1–F5)

### Bramka JVM **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt testDebugUnitTest --rerun-tasks --continue` (lint pominięty, JDK 25) | BUILD SUCCESSFUL, 2 min 54 s. **2655 uruchomionych / 2637 zaliczonych / 0 nieudanych / 18 pominiętych** |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest` | 1 / 1 / 0 |

| Klasa | Testy | Nieudane |
|---|---:|---:|
| `CardioIndicatorsTest` | 5 | 0 |
| `StrengthTrendTest` | 2 | 0 |
| `CardioSessionTextTest` | 7 | 0 |
| `WeeklyCorrectionTest` | 37 | 0 |
| `SquatHistoryTest` | 2 | 0 |

**Bramka Etapu 1 jest w 100% zielona.**

### Ocena poprawek **[kod]**

| Punkt | Ocena |
|---|---|
| T1 | **OK.** `avgBpm` = 129 i 1,55 m/skurcz z poprawnym rachunkiem w komentarzu. |
| T2 | **OK.** Testowa baza `allowMainThreadQueries()` i opróżnianie kolejki głównego wątku Robolectric w `waitUntil`. Asercje bez zmian. Jeden zielony pełny przebieg nie dowodzi stabilności; do obserwacji w kolejnych bramkach. |
| F1 | **OK.** Wskaźniki zakończonych sesji są w pamięci podręcznej po (`sessionId`, próg dolny, próg górny). Sesja trwająca jest pomijana. `flowOn(Dispatchers.Default)` przenosi analizę z wątku UI. Pamięć jest czyszczona przy usunięciu sesji. |
| F2 | **OK.** Nadmiar ponad 10 serii na sesję przechodzi na dni z zapasem. Pętla się kończy, bo nadmiar maleje o 1 w każdym kroku. Test: dzień A 2 ćwiczenia i dzień B 1 → 10 + 6 = 16. |
| F3 | **Opisane, nie zrobione.** `computeHrr60` jest wołane w `analyze`, ale zapis tętna sesji GPS kończy się w chwili „Zakończ”, więc w prawdziwej sesji `hrr60DropBpm` zawsze będzie `null`. Test podaje próbki po `endedAtMs`, których aplikacja nie zbiera. **Do Etapu 2:** zapis tętna jeszcze przez ok. 75 s po „Zakończ” (H9 jest połączony). |
| F4 | **OK.** `DriftKind` PA_HR / HR_ONLY, etykieta „Pa:HR” albo „dryf”. Postoje poniżej 0,5 m/s są pomijane w Pa:HR. Pa:HR liczy się, gdy ≥ 50% próbek po rozgrzewce jest w ruchu; inaczej sam dryf tętna. |
| F5 | **OK.**<br>• `STEADY` dla 1–2 sesji bez poprawy, `STAGNANT` od 3 sesji.<br>• Nieużywane stałe usunięte.<br>• „m/skurcz” wyświetlane na liście.<br>• `analyzeExercises` nadal bez użycia w interfejsie (zapowiedziane na Etap 2). |

**Telefon:** nie sprawdzano ponownie. Zmiany F1, F2 i F4 dotyczą listy sesji cardio (pusta po resecie, wskaźniki wymagają H9) i rozkładu serii (w obecnym planie żadna grupa nie przekracza 5 serii na sesję, więc F2 go nie zmienia). Sekcja 4 („NIE sprawdzono na telefonie”) pozostaje aktualna.

### Decyzja

Etap 1 można zamknąć i przejść do Etapu 2 (`work/phase2-autopilot`).

Na liście Etapu 2:
- HRR60 cardio (F3);
- `analyzeExercises` w interfejsie;
- dwie „strefy 2” na ekranie tętna (F6, do decyzji użytkownika);
- jedna sesja testowa z H9 (spacer ≥ 12 min), żeby na telefonie potwierdzić Z2 %, Pa:HR, m/skurcz i filtr postoju GPS.
