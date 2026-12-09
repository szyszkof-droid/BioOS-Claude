# Weryfikacja Etapu 2: `work/phase2-autopilot` @ `c0c099c` (9 grudnia 2026)

Oznaczenia: **[uruchomione]** = świeży przebieg na tym komputerze, **[kod]** = z czytania kodu, **[vivo]** = sprawdzone na telefonie vivo V2366GA, **[sonda]** = tymczasowy test przeglądu (nie trafił do repozytorium).

## 0. Werdykt

**Bramka Etapu 2 jest czerwona: testy się nie kompilują.** Kod aplikacji buduje się (`assembleGpt` OK), ale dwa nowe pliki testów mają 24 błędy kompilacji. Przez to nie uruchomił się ani jeden test.

Po minimalnej poprawce samych testów w tymczasowej kopii (diff w dodatku A) wszystkie testy przechodzą: **2663 / 2645 / 0 / 18**. Poza testami nie ma więc ukrytych regresji.

W kodzie jest jeden istotny błąd: „progresja” cardio potrafi **obniżyć** cel sesji (F1). Druga uwaga dotyczy samej reguły progresji (F2). Reszta to drobiazgi.

Na telefonie nowe karty działają: plan cardio z decyzją dnia (pełny, lekki, odpoczynek) oraz karta higieny pomiarów ze skrótem do obwodów.

**Etapu 2 nie zamykam.** Do zrobienia: T1 i F1, potem ponowna bramka.

## 1. Bramka JVM **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt` | OK (APK zainstalowany na vivo) |
| `./gradlew testDebugUnitTest --rerun-tasks` | **BUILD FAILED**: `compileDebugUnitTestKotlin`, 24 błędy, 0 testów uruchomionych |
| `./gradlew testGptUnitTest --tests …GptCatalogTest` | **BUILD FAILED**: `compileGptUnitTestKotlin`, te same błędy |

### T1 · P1 · Nowe testy nie kompilują się **[uruchomione]**

- **`CardioProgressionTest.kt:25–35`** (12 błędów). `UserProfile` jest budowany niezgodnie z modelem:
  - `Goal.RECOMP` nie istnieje (są `MASS`, `CUT`, `MAINTAIN`);
  - `equipment = setOf(Equipment.GYM)` jest zbiorem, a pole ma typ `Equipment`;
  - brakuje 10 wymaganych parametrów (`targetWeightKg`, `paceKgPerWeek`, `injuries`, `diet`, `lactoseFree`, `maxCookMinutes`, `hrMaxBpm`, `allergies`, `wontEat`, `dislikes`).
  - Poprawka: istniejący helper `com.bioos.domain.profile.validProfile().copy(trainingDays = …, priorities = …)` z `src/test/.../profile/TestProfiles.kt`.
- **`MeasurementGuideTest.kt:38–40, 79–81`** (12 błędów). `WeightEntry("2026-12-03", 100L, 81.4f)` ma o jeden argument za dużo, bo konstruktor to `WeightEntry(dayKey: String, weightKg: Float)`.
  - Poprawka: `WeightEntry("2026-12-03", 81.4f)`.

Wygląda na to, że commit powstał bez uruchomienia testów. Zgodnie z CLAUDE.md zielone testy raportujemy tylko po świeżym `--rerun-tasks`.

### Przebieg po poprawce samych testów (kopia tymczasowa, bez commita) **[uruchomione]**

`./gradlew testDebugUnitTest --rerun-tasks` na `c0c099c`, z poprawką z dodatku A i moim testem-sondą z sekcji 2:

| | Uruchomione | Zaliczone | Nieudane | Pominięte |
|---|---|---|---|---|
| Razem z sondą | 2664 | 2646 | 0 | 18 |
| **Bez sondy (stan po poprawce T1)** | **2663** | **2645** | **0** | **18** |

- Względem Etapu 1 (2655) przybyło 8 testów: `CardioProgressionTest` 5 i `MeasurementGuideTest` 3.
- Klasy z tego etapu i z poprzednich uwag:

| Klasa | Wynik |
|---|---|
| `CardioProgressionTest` | 5/5 |
| `MeasurementGuideTest` | 3/3 |
| `CardioIndicatorsTest` | 5/5 |
| `CardioSessionTextTest` | 7/7 |
| `SquatHistoryTest` | 2/2 (drugi zielony przebieg z rzędu) |

- `GptCatalogTest` nie został uruchomiony: kompilacja testów gpt pada na tych samych plikach. Trzeba go powtórzyć po poprawce T1.
- Kopia tymczasowa jest usunięta, a na gałęzi `work/phase2-autopilot` nic nie zmieniłem.

## 2. Uwagi z kodu

### F1 · P2 · „Progresja” cardio obniża cel, a tekst podaje zły przyrost **[kod] [sonda]**

`CardioProgression.kt:71`: `maxMin = 60` tylko przy priorytecie strefy 2 = 3, w pozostałych przypadkach 50.

`CardioProgression.kt:123`: `rawTarget = (baseMin + streak * 5).coerceAtMost(maxMin)`.

Czas bazowy z podziału tygodnia (`WeeklySplitCalculator`) zależy od priorytetu:

| Priorytet strefy 2 | Podział tygodnia | Czas bazowy |
|---|---|---|
| 1 | 2 × 60 min | 60 min |
| 2 | 3 × 45 min | 45 min |
| 3 | 3 × 50 min | 50 min |

Dla priorytetu 1 baza (60) jest wyższa niż limit (50), więc „progresja” obniża cel.

Sonda (`CardioProgression.recommend`, sesje 60 min, 90% w strefie 2, dryf +2%):

| Priorytet strefy 2 | Bez historii | Po 1 stabilnej sesji | Po 3 stabilnych sesjach |
|---|---|---|---|
| 1 | 60 min | **50 min**, „progresja … o +5 min (cel: 50 min)” | **50 min**, „o +15 min (cel: 50 min)” |
| 2 | 45 min | 50 min, „+5 min” | 50 min, „**+15 min** (cel: 50 min)”, a faktycznie +5 |
| 3 | 50 min | 55 min | 60 min, „**+15 min** (cel: 60 min)”, a faktycznie +10 |

Komunikat bierze `streak * 5` (`:130`) zamiast faktycznej różnicy `rawTarget − baseMin`.

Propozycja:
- limit nie niższy niż baza: `maxMin = max(maxMin, baseMin)`;
- w tekście faktyczny przyrost;
- gdy przyrost jest zerowy: „utrzymaj X min (górna granica)” i status `STEADY`.

Dodać test na priorytet 1 i na obcięcie limitem.

### F2 · P2 · Progresja nie zależy od tego, co faktycznie zrobiono, ani od tego, kiedy **[kod] [sonda]**

Cel to zawsze „baza + 5 min × liczba ostatnich stabilnych sesji (maks. 3)”. Nie zależy od czasu trwania tych sesji.

Do oceny (`:86`) bierzemy sesje bez limitu wieku. Okno 7 dni działa tylko dla licznika tygodnia.

Sonda:
- stabilna sesja **20 min** daje cel **50 min** (priorytet 2): skok o 30 min względem wykonanego;
- trzy stabilne sesje po **60 min** dają cel **50 min**, czyli mniej niż zrobione;
- jedyna stabilna sesja sprzed **90 dni** nadal daje status „progresja” (cel 50 min), a po takiej przerwie rozsądny jest powrót do bazy.

Propozycja:
- cel = min(limit, czas ostatniej (albo mediany 2–3 ostatnich) kwalifikującej się sesji + 5 min), ale nie mniej niż baza;
- oceniać tylko sesje z ostatnich 14 dni; starsze oznaczają powrót do bazy z komunikatem „przerwa — wracamy do X min”;
- testy na te trzy przypadki.

### F3 · P3 · HRR60 może nie pojawić się na liście po powrocie na ekran Cardio w ciągu 60 s **[kod]**

`CardioGpsModule.kt:100`: `CardioSessionService` jest tworzony przez `remember`, czyli osobno przy każdym wejściu na ekran Cardio.

Przebieg błędu:
1. Pętla HRR60 (`:250–267`) trzyma instancję z chwili „Zakończ GPS” i tylko ją unieważnia.
2. Użytkownik przechodzi np. na „Siła”, a przed upływem 60 s wraca na Cardio.
3. Nowa instancja liczy wskaźniki z niepełnej telemetrii i trzyma je w swojej pamięci podręcznej.
4. Dalsze punkty HRR60 unieważniają już tylko starą instancję. Strumień telemetrii nowej instancji wprawdzie się odświeża, ale trafia w pamięć podręczną.

Skutek: HRR60 zobaczymy dopiero po ponownym uruchomieniu aplikacji.

Propozycja (jedna z dwóch):
- jedna instancja serwisu w `BioOsApp`, jak inne serwisy;
- albo w kluczu pamięci podręcznej liczba punktów lub znacznik ostatniego punktu.

### F4 · P3 · Brak instrukcji i wskaźnika pomiaru HRR60 **[kod]**

Po „Zakończ GPS” aplikacja przez 60 s zbiera tętno w tle. Nic jednak nie mówi, żeby w tym czasie stać spokojnie i nie zdejmować pasa.

Ktoś, kto dalej idzie albo od razu zdejmuje H9, dostanie wartość zaniżoną albo pustą i nie będzie wiedział dlaczego.

Propozycja: po zakończeniu sesji krótki napis z odliczaniem „Pomiar spadku tętna po wysiłku (HRR60): stój spokojnie, 45 s…”, a na końcu „HRR60 zapisane” albo „brak sygnału z H9”.

### F5 · P3 · „min Z2” w nagłówku liczy cały czas sesji **[kod]**

`CardioProgression.kt:163`: `completedMinutes` to pełny czas każdej sesji cardio ≥ 15 min, bez względu na % w strefie 2. Sesja 40 min w strefie 3 doda więc „40/135 min Z2”.

Propozycja (jedna z dwóch):
- etykieta „min cardio”;
- albo suma czasu w strefie 2 (`zone2Pct × czas` jest już policzone).

### F6 · P3 · Odmiana i opis **[kod]**

- `MeasurementGuide.kt:91, 97`: „1 dni temu” zamiast „1 dzień temu”.
- `NewTrainingPlan.kt:185`: „(5 sesje bez postępu)” zamiast „5 sesji”. Przydałby się wspólny helper odmiany, który już jest w `HistoryView.plural`.
- `MeasurementGuide.kt:29`: KDoc mówi „min. 3 miejsca”, a kod (`:68`) wymaga ≥ 2 obwodów poza talią.

### Do obserwacji (bez zmian teraz)

Karta „Rotacja ćwiczeń · Stagnacja” bierze `stalledSessions` z `DoubleProgression`. Ta funkcja liczy jako „bez postępu” każdą sesję z wynikiem ≤ poprzedniej, w tym dzień z „Słabszy dzień” (−10%) i tydzień deloadu. Po deloadzie karta może więc proponować zamiany, które nie są potrzebne.

To logika sprzed Etapu 2, ale teraz jest dużo bardziej widoczna. Warto to sprawdzić po pierwszym bloku.

### Co jest dobre **[kod]**

- **HRR60:**
  - punkt końca wysiłku i próbki schłodzenia są zapisywane tylko przy świeżym sygnale H9;
  - `CardioIndicators.analyze` oddziela wysiłek (≤ koniec + 5 s) od schłodzenia, więc średnie tętno, % w strefie 2 i dryf nie są zaniżane; jest na to test;
  - pas H9 działa w `BioForegroundService`, niezależnie od `GpsForegroundService`, więc tętno płynie po zatrzymaniu GPS, a proces trzyma przy życiu usługa H9;
  - usunięcie sesji w trakcie 60 s jest bezpieczne: klucz obcy z kaskadą, a błąd wstawienia łapie `runCatching`.
- **Stagnacja:**
  - klucze ćwiczeń są spójne (`ExerciseRef.key` po obu stronach);
  - trwająca sesja jest pomijana;
  - karta znika dla ćwiczeń już zrobionych.
- **Plan cardio** korzysta z tej samej `DayDecider` co ekran Dziś. Na telefonie decyzja dnia przechodzi na cardio spójnie (sekcja 3).
- **Higiena pomiarów** czyta tylko istniejące źródła (`weight_log`, `morning_readiness`, `body_measurements`). Nie dodaje tabel ani powiadomień, a skrót prowadzi do istniejącego ekranu.

## 3. Telefon **[vivo]**

APK zbudowany z `c0c099c` (`assembleGpt`), zainstalowany 9.12.2026 o 09:19 na `com.bioos.platform.gpt`. Starej aplikacji `com.bioos.platform` nie ruszałem.

### Dziś → „Więcej”

Karta „Higiena pomiarów · 7 dni” jest widoczna, z nagłówkiem „Higiena pomiarów przed niedzielnym Check-inem” i czterema wierszami zgodnymi z danymi:

- waga 0/3 (ostatnia waga 29.11.2026, poza oknem 7 dni);
- poranny H9 0/3;
- talia „brak pomiaru”;
- pełne obwody „brak zapisu”.

Przycisk „Uzupełnij obwody ciała” otwiera formularz pomiaru w Ciele.

### Trening → Cardio i GPS, bez danych porannych (pełny plan)

> Tydzień (7 dni): 0/3 sesji (0/135 min Z2) (w tym 2× po sile) • cel sesji: 45 min
> Buduj bazę tlenową w Strefie 2 (123–137 bpm) przez ok. 45 min.

To zgadza się z podziałem tygodnia: 3 sesje strefy 2 po 45 min, w tym 2 po sile, bez interwałów.

### Decyzja dnia → cardio

Na dziś zapisałem testowy poranek bez H9: sen i gotowość.

| Poranek | Dziś | Nagłówek cardio | Opis |
|---|---|---|---|
| Sen 5,5 h, gotowość 4 | „Lekki dzień” | „… • lekki dzień: do 30 min Z2” | „Decyzja dnia: lekki dzień — spokojny marsz lub Strefa 2 do 30 min (bez interwałów).” |
| Sen 4 h, gotowość 2 | „Odpoczynek” | „… • dziś odpoczynek” | „Decyzja dnia: odpoczynek — pomiń dziś sesję cardio i zadbaj o regenerację.” |

Na koniec ustawiłem sen 8 h i gotowość 8, żeby Dziś znów pokazywało „Decyzja dnia: pełny plan”. Wpis poranka z 09.12.2026 zostaje jako dane testowe.

Przy przywracaniu „8” omyłkowo trafiło w pole wagi. Walidacja to odrzuciła („Podaj wagę 40–250 kg”), nic się nie zapisało, a ostatnia waga to nadal 80,0 kg z 29.11.

### Trening → Siła

Karty stagnacji nie ma. To zgodne z oczekiwaniem: historia trenera została wyczyszczona w Etapie 0, więc nie ma sesji do oceny.

## 4. NIE sprawdzono na telefonie (i dlaczego)

- **Zbieranie HRR60 i wiersz „HRR60 −X bpm”**: potrzebny H9 na klatce i sesja GPS. Pas był rozłączony, a sesji w terenie nie da się zrobić z biurka.
- **F3** (powrót na ekran w ciągu 60 s): z tego samego powodu.
- **Zachowanie przy zablokowanym ekranie w trakcie 60 s**: to, że usługa H9 trzyma proces przy życiu, wynika tylko z czytania kodu.
- **Statusy progresji** („progresja”, „wysoki dryf”, „mało strefy 2”) i limit interwałów: potrzebne sesje ≥ 20 min z tętnem. Logikę sprawdziłem sondą na JVM (F1, F2).
- **Karta stagnacji i przycisk „Wybierz zamiennik”**: potrzebne ≥ 4 sesje tego samego ćwiczenia bez postępu.
- **Karta higieny w stanie „kompletne ✓”**: potrzebne 3 ważenia, 3 poranne pomiary H9 i talia w ostatnich 7 dniach.

**Propozycja jednej sesji testowej z H9** (po poprawce F1–F3):
1. Spacer ≥ 25 min w strefie 2.
2. „Zakończ GPS”, potem stać 60 s w pasie.
3. Na liście sprawdzić: % w strefie 2, Pa:HR, m/skurcz, HRR60.
4. Następnego dnia sprawdzić, czy cel sesji zmienił się zgodnie z regułą.

## 5. Do zrobienia przed scaleniem

1. **T1**: poprawić konstruktory w dwóch testach (dodatek A).
2. **F1**: limit nie niższy niż baza i prawdziwy przyrost w tekście, z testem dla priorytetu 1.
3. Ponowna bramka: `./gradlew assembleGpt testDebugUnitTest --rerun-tasks` oraz `GptCatalogTest`. Oczekiwane minimum: 2663 / 2645 / 0 / 18 plus nowe testy F1.
4. Zalecane w tym etapie: **F2** (cel od wykonanego czasu i okno 14 dni) i **F3** (jedna instancja serwisu).
5. Można później: F4–F6.

Bez zmian w UI ponowna wizyta na telefonie nie jest potrzebna. Wystarczy sesja z H9 z sekcji 4.

Dane testowe do usunięcia przed prawdziwym użyciem: poranek z 09.12.2026 (sen 8 h, gotowość 8), plus pozycje z wcześniejszych raportów („Testowe wyciskanieR” i inne).

## Dodatek A. Minimalna poprawka testów (użyta tylko w kopii tymczasowej)

```diff
--- a/app/src/test/java/com/bioos/domain/cardio/CardioProgressionTest.kt
+++ b/app/src/test/java/com/bioos/domain/cardio/CardioProgressionTest.kt
@@ -22,15 +22,8 @@ class CardioProgressionTest {
         strength: Int = 3,
         zone2Prio: Int = 2,
         intervals: Int = 1
-    ) = UserProfile(
-        sex = Sex.MALE,
-        ageYears = 38,
-        heightCm = 180,
-        weightKg = 82f,
-        goal = Goal.RECOMP,
-        experience = Experience.INTERMEDIATE,
+    ) = com.bioos.domain.profile.validProfile().copy(
         trainingDays = trainingDays,
-        equipment = setOf(Equipment.GYM),
         priorities = TrainingPriorities(strength = strength, zone2 = zone2Prio, intervals = intervals)
     )
--- a/app/src/test/java/com/bioos/domain/readiness/MeasurementGuideTest.kt
+++ b/app/src/test/java/com/bioos/domain/readiness/MeasurementGuideTest.kt
@@ -35,9 +35,9 @@
-            WeightEntry("2026-12-03", 100L, 81.4f),
-            WeightEntry("2026-12-06", 200L, 81.2f),
-            WeightEntry("2026-12-08", 300L, 81.1f)
+            WeightEntry("2026-12-03", 81.4f),
+            WeightEntry("2026-12-06", 81.2f),
+            WeightEntry("2026-12-08", 81.1f)
@@ -76,9 +76,9 @@
-            WeightEntry("2026-12-04", 100L, 81.4f),
-            WeightEntry("2026-12-06", 200L, 81.2f),
-            WeightEntry("2026-12-08", 300L, 81.1f)
+            WeightEntry("2026-12-04", 81.4f),
+            WeightEntry("2026-12-06", 81.2f),
+            WeightEntry("2026-12-08", 81.1f)
```

Po tej poprawce zostają nieużywane importy (`Sex`, `Goal`, `Experience`, `Equipment`, `UserProfile`). To tylko ostrzeżenia, ale warto je usunąć.

## Dodatek B. Sonda progresji

Tymczasowy `ReviewCardioProgressionProbeTest`: profil `validProfile()` z 3 dniami i priorytetami siła 3 / strefa 2 = 1–3 / interwały 1. Wypisywał `CardioProgression.recommend` dla przypadków z F1 i F2. Wyniki są w tabeli F1 i w liście F2. Nie trafił do repozytorium.

## 6. Po poprawce `d4b430a` (T1, F1–F6)

### Bramka JVM **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt testDebugUnitTest --rerun-tasks` | **BUILD SUCCESSFUL** (4 min 3 s) |
| `testDebugUnitTest`: uruchomione / zaliczone / nieudane / pominięte | **2665 / 2647 / 0 / 18** |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest --rerun-tasks` | **1 / 1 / 0** |

**Bramka Etapu 2 jest w 100% zielona.**

- Względem przebiegu z kopii tymczasowej (2663) przybyły 2 testy w `CardioProgressionTest`.
- Klasy z tego etapu i z poprzednich uwag:

| Klasa | Wynik |
|---|---|
| `CardioProgressionTest` | 7/7 |
| `MeasurementGuideTest` | 3/3 |
| `CardioIndicatorsTest` | 5/5 |
| `CardioSessionTextTest` | 7/7 |
| `WeeklyCorrectionTest` | 37/37 |
| `SquatHistoryTest` | 2/2 (trzeci zielony przebieg z rzędu) |

Uwaga do polecenia: filtr `--tests com.bioos.ui.settings.GptCatalogTest` kończy się błędem „No tests found for given includes”. Test leży w `app/src/testGpt/java/com/bioos/data/products/GptCatalogTest.kt`, pakiet `com.bioos.data.products`. Wynik powyżej pochodzi z poprawnej nazwy.

### Ocena poprawek **[kod] [sonda]**

| Uwaga | Ocena |
|---|---|
| T1 | **OK.** Oba testy używają `validProfile().copy(...)` i dwuargumentowego `WeightEntry`, a nieużywane importy usunięto. |
| F1 | **OK co do liczb.** `maxMin = maxOf(baseMin, priorityCap)`: przy priorytecie 1 cel zostaje 60 min ze statusem „utrzymaj 60 min (górna granica celu)”; jest na to test. Tekst: patrz R1. |
| F2 | **OK.** Ocena tylko z 14 dni, a po przerwie powrót do bazy z komunikatem. Cel liczony od mediany wykonanego czasu + 5 min, nie niżej niż baza i nie niżej niż wykonane (do 60 min). Sesja 20 min zostaje przy bazie. Testy na 20 min, 3×60 min i 90 dni. |
| F3 | **OK.** Pamięć podręczna i licznik odświeżeń są w `companion object`, więc każda instancja widzi unieważnienie. Do tego wspólna instancja `BioOsApp.cardioSessions`. |
| F4 | **OK.** Odliczanie 60 → 1 s na ekranie Cardio. Próbki dalej co 15 s (15, 30, 45, 60 s, w oknie 45–75 s). Na końcu „zapisany ✓” albo „niepełny: brak sygnału z pasa H9”, a po 8 s napis znika. |
| F5 | **OK.** Etykieta „min cardio”. |
| F6 | **OK.** „1 dzień temu” / „N dni temu”, „3–4 sesje” / „≥ 5 sesji”, KDoc zgodny z kodem. |

Sonda po poprawce (`ReviewCardioProgressionProbe2Test`, tymczasowa, usunięta po przebiegu; sesje stabilne: 90% w strefie 2, dryf +2%):

| Priorytet strefy 2 | Sesje (ostatnie 14 dni) | Cel | Status i komunikat |
|---|---|---|---|
| 1 | brak | 60 | STEADY, „Buduj bazę… ok. 60 min” |
| 1 | 1 × 60 min | 60 | STEADY, „utrzymaj 60 min (górna granica celu)” |
| 2 | 1 × 45 min | 50 | PROGRESS, „+5 min (cel: 50 min)” ✓ |
| 2 | 1 × 50 min | 50 | PROGRESS, „**+5 min** (cel: 50 min)”, choć zrobiono już 50 |
| 2 | 1 × 60 min albo 3 × 60 min | 60 | PROGRESS, „**+15 min** (cel: 60 min)”, choć zrobiono już 60 |
| 2 | 1 × 75 min | 60 | PROGRESS, „**+15 min** (cel: 60 min)”, mniej niż zrobione (górna granica 60) |
| 3 | 1 × 60 min | 60 | PROGRESS, „**+10 min** (cel: 60 min)”, choć zrobiono już 60 |
| 2 | 1 × 20 min | 45 | STEADY, „krótsza od bazy — dąż do pełnych 45 min” ✓ |
| 2 | najnowsza 20 min, starsza 60 min | 60 | PROGRESS, „+15 min (cel: 60 min)” |
| 2 | 1 × 45 min sprzed 90 dni | 45 | STEADY, „Przerwa… wracamy do bazowego czasu 45 min” ✓ |

### R1 · P3 · „Progresja o +X min” liczona od bazy, a nie od wykonanego czasu **[sonda]**

Po F2 cel zależy od tego, co faktycznie zrobiono, ale przyrost w komunikacie i status `PROGRESS_DURATION` nadal liczą się od bazy (`actualDelta = rawTarget − baseMin`). W 5 z 11 przypadków sondy aplikacja pisze „progresja o +X min”, choć cel jest równy wykonanemu czasowi albo niższy.

Liczby celu są rozsądne, więc to nie blokuje zamknięcia. Propozycja na później:
- przyrost = `rawTarget − medianRounded`;
- gdy ≤ 0, status `STEADY` i „utrzymaj X min (górna granica celu)”;
- test dla sesji 50 i 60 min przy priorytecie 2.

Do rozważenia przy okazji: przy dwóch sesjach mediana bierze dłuższą (20 i 60 min dają cel 60). Bezpieczniej byłoby wziąć krótszą albo najnowszą.

### Telefon

Nie sprawdzałem ponownie, bo polecenie dotyczyło tylko bramki JVM.

- APK z `d4b430a` jest zbudowany, ale **nie zainstalowany**: vivo ma nadal `c0c099c`.
- `adb` widzi telefon jako „unauthorized”, bo serwer adb uruchomił się na nowo i trzeba zatwierdzić „Zezwolić na debugowanie USB” na telefonie.
- Odliczania HRR60 (F4) i wspólnej pamięci podręcznej (F3) i tak nie da się sprawdzić bez H9 i sesji w terenie. Sesja testowa z sekcji 4 pozostaje aktualna; przed nią trzeba zainstalować APK z `d4b430a`.

### Decyzja

**Etap 2 można zamknąć.** Bramka jest zielona (2665 / 2647 / 0 / 18, `GptCatalogTest` 1/1), a T1 i F1–F6 są poprawione.

Zostaje R1 (P3, komunikat progresji) i obserwacja stagnacji po deloadzie. Do sprawdzenia na telefonie z H9 po instalacji `d4b430a`:
- HRR60 i odliczanie;
- % w strefie 2;
- Pa:HR;
- m/skurcz;
- zmiana celu następnego dnia.

Gałęzie `work/phase0-foundation`, `work/phase1-indicators` i `work/phase2-autopilot` nie są scalone z `main`; to decyzja Twoja albo Lead Engineera.
