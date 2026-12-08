# Przegląd GPT BioOS — commit `fde62d4`, wersja 2 (8 grudnia 2026)

Zakres: tylko przegląd i raport. W kodzie nic nie zmieniono (commit dodaje wyłącznie dokumenty w `docs/`). Przegląd wykonał Claude (Claude Code) na zlecenie użytkownika. Powiązane: [propozycja autopilota](PROPOZYCJA_AUTOPILOT_2026-12-08.md), [ocena Fineli i Livsmedelsverket](ZRODLA_FINELI_I_LIVSMEDELSVERKET.md).

Wersja 2 powtarza cały przegląd od nowa, już z testami na telefonie. Każde twierdzenie z wersji 1 zostało sprawdzone, a rozstrzygnięcia są w sekcji 9 („Konfrontacja z poprzednią odpowiedzią”).

## 0. Jak sprawdzano

| Oznaczenie | Znaczenie |
|---|---|
| **[telefon]** | Sprawdzone na vivo V2366GA (Android 16, 1080×2400) w głównym GPT BioOS. Telefon sterowany przez ADB, stan ekranu czytany z drzewa dostępności i zrzutów. |
| **[uruchomione]** | Uruchomione na komputerze: budowa i testy. |
| **[kod]** | Wniosek z lektury kodu, bez uruchomienia. |
| **[niesprawdzone]** | Wymaga pasa H9 na klatce, siłowni albo dłuższej próby. |

- **APK.** Zainstalowany `com.bioos.platform.gpt` pobrany z telefonu ma SHA-256 `CB57CA6B…2B6E`, identyczny z `artifacts/GPT-BioOS.apk` i z instrukcją **[telefon]**.
- **Budowa.** `gradlew :app:assembleGpt` przechodzi z pominięciem `lintVital*`. Lint w AGP 8.7.3 nie działa na JDK 25 z Android Studio (`IllegalArgumentException: 25.0.4`), co jest opisane w `CLAUDE.md` **[uruchomione]**.
- **Testy.** Szczegóły w sekcji 7.
- **Profil testowy na telefonie:** mężczyzna, 38 lat, 198 cm, 80 kg, cel masa, siłownia, średnio zaawansowany, 4 dni, priorytety siła 3 / strefa 2 = 2 / interwały 0, ograniczenie „kolana”, wykluczenie „Mięso”.

## 1. Szczera opinia

Rdzeń siłowy jest porządny i działa na telefonie dokładnie tak, jak opisuje kod: progresja, uzasadnienia, odporność zapisu na zabicie procesu i zmiana nazwy w Atlasie. Słabe są trzy rzeczy:

1. **Plan, który generator układa dla realnego profilu.** Tutaj: 2 dni Full Body po 38–42 serie, bez ćwiczenia na czworogłowe.
2. **Cardio.** Nie ma pętli adaptacyjnej, a „strefa 2” ma w aplikacji trzy różne wartości.
3. **Ścieżki, w których błąd interfejsu cicho zmienia dane albo je blokuje.** Smalec się nie zapisuje, zmiana nazwy szacunku AI potwierdza go po cichu, sesja spoza planu przeskakuje dzień planu.

Dokumentacja (75/76 plansz „Gotowa”, „358 z 359 testów”) brzmi lepiej, niż wynika z prób. Część różnic nie jest jednak wadą, tylko świadomą decyzją zapisaną w `CLAUDE.md`.

### Pięć najważniejszych rzeczy do poprawy

1. **Jedna definicja strefy 2 i koniec ze sztywnymi wartościami domyślnymi.** Dziś „Cel strefy 2” to sztywne 110–128 bpm, propozycja Karvonena to 123–137 bpm, a tabela pięciu stref nazywa „Z2” zakres 134–145 bpm. Alerty i kolor śladu GPS działają na 110–128 **[telefon]**.
2. **Generator planu.** Najwyższy priorytet siły przy 4 dniach daje tylko 2 dni siłowe po 42 serie (ok. 1,5–2 h na sesję), a ograniczenie „kolana” usuwa całą grupę czworogłowych bez zamiennika **[telefon]**.
3. **Cardio.** Tempo i tętno z sesji nie wpływają na nic, a lista sesji nie pokazuje nawet średniego tętna i tempa (plansza 24 w Stitch je ma) **[telefon]** **[kod]**.
4. **Rotacja i blok treningowy.**
   - Sesja z samym ćwiczeniem spoza planu przesuwa plan na następny dzień **[telefon]**.
   - Blok liczy tygodnie od pierwszego otwarcia aplikacji: plan wygenerowany dziś startuje w „tygodniu 2 z 5” **[telefon]**.
   - Przerwa w środku bloku nie jest obsługiwana **[kod]**.
5. **Integralność danych w Diecie i Kuchni oraz nawigacja.**
   - Smalec z USDA jest odrzucany (902 kcal > limit 900) **[telefon]**.
   - Zmiana nazwy szacunku AI ustawia go jako „potwierdzony” **[telefon]** **[kod]**.
   - Pole gramów pokazuje `0,19999999999999998` **[telefon]**.
   - Systemowe Wstecz zamyka aplikację z ekranów Trening i Pomiar HRV **[telefon]**.

## 2. Siła: dane → decyzja → kod → efekt

| Dane użytkownika | Decyzja aplikacji | Gdzie w kodzie | Przykład (status) |
|---|---|---|---|
| Dni + priorytety | Dni siły = `round(dni × siła / suma)`, min. 2; nadwyżka dni idzie do strefy 2, zanim trafi do siły | `WeeklySplitCalculator.compute` | 4 dni, priorytety 3/2/0 → „Siła: 2 dni · Strefa 2: 3× ok. 45 min (1 po treningu siłowym)” **[telefon]** |
| Liczba dni siłowych | Split: ≤ 3 Full Body, 4 Góra/Dół, 5 PPL | `PlanGenerator.splitFor` | 2 dni → Full Body A/B **[telefon]** |
| Poziom + priorytet siły | Serie/grupa/tydzień: śr.-zaaw. 10–16, start od dolnej granicy, szczyt wg priorytetu | `VolumePlanner.weeklySets`, `PlanSets.forWeek` | Full Body A: 9 ćwiczeń, 42 serie; B: 38 serii (tydzień 2) **[telefon]** |
| Sprzęt | Filtr katalogu | `ExerciseCatalog.available` | Siłownia → sztanga, wyciąg **[telefon]** |
| Ograniczenia („kolana”) | Usuwa każde ćwiczenie z `jointStress` KNEE | `PlanGenerator.generate` | Wszystkie 5 ćwiczeń QUADS wypadło, dzień A bez ćwiczenia na czworogłowe **[telefon]** **[kod]** |
| Wykluczenia jedzeniowe | Pomijają ćwiczenia z takim słowem w nazwie (≥ 4 znaki) | `excludedByTerms` | „Mięso” nic nie wycina (decyzja 14) **[kod]** |
| Masa ciała | Ciężar startowy = ułamek masy ciała | `ProgressionSpec.startWeight` | 80 kg → wyciskanie 40 kg × 9, RDL 47,5 kg × 9 **[telefon]** |
| Historia serii | Double progression: ciężar i powtórzenia (wybór ćwiczeń bez zmian) | `DoubleProgression.next`, `TrainingService.workoutFor` | Patrz przykład niżej **[telefon]** |
| RIR | RPE = 10 − RIR. Dokładanie ciężaru: **maksymalne** RPE serii ≤ 8. Dokładanie powtórzeń: **średnie** RPE ≤ 8 | `MAX_RPE_FOR_PROGRESS` | RIR jest **domyślnie zaznaczony na 2** (RPE 8, dokładnie próg), a potem pamięta ostatnią wartość **[telefon]** |
| „Słabszy dzień” | −10% ciężaru na dziś, bez zmiany zalecenia | `feelWeakWeight` | **[kod]** |
| Ręczna zmiana pól | Zapisuje się to, co wpisane; następne zalecenie liczone z zapisu | `SetWriter`, `StrengthModule` | Zalecone 30 kg zmienione ręcznie na 27,5 kg → zapis 27,5 **[telefon]** |
| Opuszczony / niepełny trening | Rotacja po „Zakończ trening”, jeśli w sesji jest **jakakolwiek** seria | `StrengthModule.kt:410` | 2 z 42 serii → następny dzień B; sesja z samym ćwiczeniem spoza planu → dzień B pominięty **[telefon]** |
| Energia (ocena sesji 1–5) | Zapis w notatce sesji (`BioOS/1 energia=N`), **brak wpływu** | `StrengthSessionSummary.kt:25` | **[kod]** |
| Sen / gotowość / HRV dnia | Tylko tekst „Decyzja dnia” (decyzja 22: celowo podpowiedź) | `DayDecider`, `TodayModule` | Sen 4 h + gotowość 2 → „odpoczynek”, a obok „Zacznij trening” z pełnymi 38 seriami **[telefon]** |
| HRV ↓ 2 tygodnie + sen < 6 h | Proponowany deload (~45% objętości) w Tygodniowej Korekcie | `WeeklyCorrection.decideCore` | **[kod]** |
| RPE ↑ przy sile ↓ | Automatyczny deload od 3. tygodnia bloku | `FatigueDetector`, `Mesocycle.evaluate` | **[kod]** |
| Tętno w serii (HRR60) | Tylko w tej samej sesji: < 12 bpm → sugestia 92% ciężaru | `LiveCoach` | Bez pasa niewidoczne **[telefon]** |

### Przykład 27,5 kg × 12 (wyciskanie sztangi leżąc, zakres 6–12, krok 2,5 kg) **[telefon]**

- **2 × 27,5 × 12 przy RIR 2**, potem nowa sesja: pole „Cel: **30 kg × 6** · zakres 6–12”, czyli `ADD_LOAD`.
- **27,5 × 12 przy RIR 2 i 27,5 × 12 przy RIR 1**, potem nowa sesja: „Cel: **27,5 kg × 12**”, czyli `HOLD_HARD`. W karcie „Informacje”: „Górna granica 12 powt. osiągnięta, ale RPE 9 > 8 — zostaję przy 27.5 kg. Powtórz z zapasem ≥ 2 powt.”
- **Uwagi:**
  - Zalecenie liczy się z sesji poprzedniej. W trakcie bieżącej sesji pole „Cel” się nie zmienia, i tak ma być.
  - Uzasadnienie pisze „27.5” z kropką, a pola „27,5” z przecinkiem.

### Własne ćwiczenie i zmiana nazwy **[telefon]**

- **Atlas → Edytuj ćwiczenie → nowa nazwa:** historia zostaje. Po serii 20 kg × 10 przy RIR 2 nowa sesja proponuje **20 kg × 11**.
- **Ołówek „Edytuj nazwę ćwiczenia” na ekranie aktywnej serii NIE zmienia nazwy.** Przełącza na nowe ćwiczenie bez historii („Seria 1”, cel 0 kg × 9). Łatwo pomylić te dwie funkcje.
- **Definicje własnych ćwiczeń są poza kopią bazy** (SharedPreferences) **[kod]**.

## 3. Cardio: dane → decyzja → kod → efekt

| Dane | Decyzja | Kod | Efekt (status) |
|---|---|---|---|
| Wiek, płeć | HRmax: Tanaka (M) / Gulati (K) albo wybrany wzór | `effectiveMaxHr`, `HrMaxFormula` | 38 lat → 181 (Tanaka); Nes/HUNT 187 **[telefon]** |
| Tętno spoczynkowe | Do 3 poranków z pasem w 7 dniach: **sztywne 64** z ustawień | `UserProfileConfig.restingBpm = 64` | „Tętno spoczynkowe 64 bpm z ustawień… 0 z 3” **[telefon]** |
| ≥ 3 poranki H9 (z dzisiejszym) | Mediana. „Spoczynkowe” = średnie tętno z 3 minut, nie minimum | `ReadinessMath.cardioResting`, `HrvRecording` | **[kod]** (wymaga pasa) |
| Strefa 2 (propozycja) | Karvonen 50–62% HRR | `zone2Karvonen` | 123–137 (Tanaka), 126–140 (Nes). Podgląd = zapis = po restarcie **[telefon]** |
| Strefa 2 (zapisany cel, alerty, kolor śladu) | **Sztywne 110–128**, dopóki nie kliknie się „Zastosuj” | `UserProfileConfig.zone2Min/MaxBpm` | **[telefon]** |
| „Pięć stref” | Z1 50–60%, Z2 60–70% HRR | `referenceZones` | „Z2 · Baza tlenowa 134–145 bpm” **[telefon]** |
| Brak pasa | Komunikat „Brak aktualnego sygnału z pasa H9”; pomiar HRV zablokowany; ponowne łączenie co 30 s bez końca | `PolarH9Manager.scheduleReconnect` | „Ponowne łączenie (próba 10) za 30 s” **[telefon]** |
| Pas gubi sygnał w trakcie | Pomiar HRV przerwany po > 10 s; alert strefy kasowany po > 5 s | `MorningHrvService`, `WorkoutZoneGate` | **[kod]** (wymaga pasa) |
| GPS | Punkt co 3 s z ostatniej pozycji, bez filtra dokładności | `GpsForegroundService.begin` | 7 min na leżącym telefonie = 0,02 km fałszywego dystansu **[telefon]** |
| Tempo, dystans, tętno sesji | **Bez wpływu**; lista pokazuje tylko „data • czas • km” | `CardioSessionText.line` | „08.12.2026 18:15 • 7 min • 0,02 km” **[telefon]** |
| Priorytety | Stałe tabele (strefa 2: 120/135/150 min, 2–3 sesje) | `WeeklySplitCalculator` | **[kod]** |

**Przykład jednej osoby (ten profil):**
- **Start:** HRmax 181 → propozycja 123–137, ale alerty działają na 110–128.
- **Trzy poranki z H9 (np. 58, 56, 54):** mediana 56 → propozycja 120–135 **[kod, wyliczone]**, dalej tylko po „Zastosuj”.
- **Kilka tygodni cardio:** szybsze tempo przy tym samym tętnie **nie zmieni** czasu, intensywności ani częstotliwości sesji.

**Siła i cardio nawzajem:** strefa 2 jest „dokładana po treningu siłowym”, a HRV ze snem może wywołać deload siłowy. Sesje cardio nie liczą się do adherence ani do wykrywania zmęczenia.

**Ocena metod w świetle badań (źródła sprawdzone w sieci 8.12.2026, sekcja 10):**
- **HRmax z wieku.** Tanaka i Nes mają błąd standardowy ok. 10–11 bpm, więc dla jednej osoby zakres jest szeroki. Test wysiłkowy z pasa ma sens, ale wymaga więcej niż jednej próbki (sekcja 5, błąd C6).
- **Strefa 2 jako stały % HRR lub HRmax.** Bardzo różni się między osobami, a autorzy zalecają VT1 albo test progowy. 50–62% HRR to rozsądny, ostrożny start, ale tylko start. Proponuję dodać „test mowy” jako potwierdzenie i opcję wpisania tętna z VT1/LT1.
- **Trening łączony (siła + tlen).** Wg meta-analizy Schumann 2022 nie hamuje przyrostu mięśni ani siły maksymalnej, osłabia natomiast siłę eksplozywną, zwłaszcza w tej samej sesji. Reguła „strefa 2 po treningu siłowym” jest więc w porządku dla celu „masa”. Na poziomie włókien efekt bywa jednak widoczny (Lundberg 2022).
- **Trening sterowany HRV.** Zysk względem planu stałego jest mały albo nieistotny. Decyzja 22 („podpowiedź, nie automat”) jest zgodna z dowodami, a opcja „zastosuj” powinna zostać dobrowolna.
- **Postęp w cardio.** Najprostsza uczciwa reguła: tempo przy tętnie w strefie i dryf tętna (Pa:HR) w drugiej połowie sesji. Progi 5% / 10% pochodzą z praktyki trenerskiej (TrainingPeaks), nie z walidacji, dlatego aplikacja ma je **proponować**, nie wymuszać.

## 4. Dane zbierane, które dziś na nic nie wpływają

- Tempo, dystans i punkty GPS (poza kolorem śladu).
- Tętno sesji cardio (nawet nie jest uśredniane).
- Szczyt i start tętna w serii, przerwa przed serią.
- Ocena „Energia 1–5” po treningu.
- Surowe R-R (poza akceptacją pomiaru).
- Kroki.
- e1RM (tylko wykresy, zgodnie z założeniem).
- Wynik testu HRmax poza samym HRmax.
- Sen i gotowość, poza podpowiedzią, AI i jedną regułą deloadu.

## 5. Błędy i problemy (priorytet, skutek, odtworzenie, miejsce, poprawka)

**C1 · P1 — Trzy różne „strefy 2” i sztywne wartości domyślne** **[telefon]**
- **Skutek:** alerty i kolor śladu w sesji GPS używają 110–128 bpm u każdego. Ekran tętna nazywa „Z2” zakres 134–145, a propozycja to 123–137.
- **Odtworzenie:** nowy profil → Trening → Cardio i GPS → porównaj z Ustawienia → Tętno i kalorie.
- **Miejsce:** `UserProfileConfig.kt:19–23`, `HeartRateZones.zone2Karvonen`, `referenceZones` (`HrMaxFormula.kt`).
- **Poprawka:** jedna funkcja strefy; cel liczony z profilu od pierwszego uruchomienia; w tabeli pięciu stref zakres spokojnego cardio podpisany tak samo jak w Cardio.

**C2 · P1 — Generator planu: 2 dni przy najwyższym priorytecie siły, 38–42 serie na sesję, brak szacunku czasu** **[telefon]**
- **Skutek:** sesja trwa realnie ok. 1,5–2 h; przy 5. tygodniu bloku liczba serii jeszcze rośnie.
- **Odtworzenie:** profil 4 dni, siła 3, strefa 2 = 2 → Wygeneruj plan.
- **Miejsce:** `WeeklySplitCalculator.compute` (wolne dni idą najpierw do strefy 2), `PlanSets.forWeek` (brak limitu serii na sesję).
- **Poprawka:**
  - przy sile 3 dawać co najmniej 3 dni siłowe;
  - limit serii na grupę na sesję (np. ok. 8–10) z przeniesieniem nadwyżki na kolejny dzień;
  - szacowany czas sesji jak na planszy 35.
- **Podstawa:** przy tej samej objętości tygodniowej częstotliwość ma znikomy wpływ (Pelland i in.), więc rozłożenie serii nic nie kosztuje.

**C3 · P2 — „kolana” usuwa całą grupę czworogłowych** **[telefon]** **[kod]**
- **Skutek:** brak treningu ud z przodu, a notatka o tym znika po wygenerowaniu planu.
- **Miejsce:** `PlanGenerator.generate`, `ExerciseCatalog` (wszystkie QUADS mają KNEE).
- **Poprawka:** stopniować obciążenie stawu (np. suwnica z ograniczonym zakresem, box squat do wysokiej ławki) albo pytać; notatkę zapisywać przy planie.
- **Zastrzeżenie:** nie diagnozujemy (zakazy w `CLAUDE.md`).

**C4 · P1 — Cardio bez pętli adaptacyjnej, sesja bez średniego tętna i tempa** **[telefon]** **[kod]**
- **Skutek:** pytanie „co zmieni się po tygodniach” ma odpowiedź „nic”.
- **Miejsce:** `CardioSessionText`, `CardioGpsModule`, brak reguły w `domain/`.
- **Poprawka:** średnie tętno, tempo i czas w celu dla każdej sesji (plansza 24); po 3 sesjach propozycja „+10% czasu”, gdy dryf tętna jest mały (sekcja 3).

**C5 · P2 — Sesja spoza planu albo niepełna przesuwa rotację** **[telefon]**
- **Odtworzenie:** Dzień B → Dodaj ćwiczenie spoza planu → 1 seria → Zakończ trening → plan pokazuje dzień A.
- **Miejsce:** `StrengthModule.kt:410` (`hadSets`).
- **Poprawka:** rotować tylko, gdy wykonano serie ćwiczeń tego dnia planu; przy częściowym dniu zapytać.

**C6 · P2 — Blok treningowy** **[telefon]** **[kod]**
- **Skutek:** startuje przy pierwszym otwarciu aplikacji (decyzja 87c znana autorom), więc pierwszy trening wypada w „tygodniu 2 z 5”, a deload przychodzi po 3 tygodniach treningu. Przerwa w środku bloku też nie cofa objętości.
- **Miejsce:** `TodayModule` (`refreshBlock` bez planu), `Mesocycle.evaluate`.
- **Poprawka:** zaczynać blok przy wygenerowaniu planu albo przy pierwszej serii; restart po ≥ 14 dniach bez serii.

**C7 · P2 — Smalec (USDA „Lard”, 902 kcal) odrzucany** **[telefon]**
- **Skutek:** wybór „Lard” w przepisie kończy się komunikatem „dane są niespójne”, wyświetlanym na dole formularza, poza ekranem.
- **Odtworzenie:** Dieta → Produkty i dania → Moje przepisy → Ciapkapusta → Przejrzyj składniki → „Lard”.
- **Miejsce:** `ProductValidation.MAX_KCAL_100G = 900`, `ProductRepository.adoptCatalog`, `RecipeForm.kt` (komunikat `error` na końcu listy).
- **Poprawka:** limit 905 jak dla OFF (decyzja 75); błąd pokazywać przy składniku.
- **Uwaga:** wynik „smalec 51,2 g” z instrukcji nie powtarza się tą drogą.

**C8 · P2 — Zmiana nazwy szacunku AI potwierdza go** **[telefon]** **[kod]**
- **Skutek:** żeby zapisać nową nazwę, trzeba zaznaczyć „Liczby sprawdzone z opakowaniem”. Zapis ustawia `confirmed = true`, więc znika „do potwierdzenia !”, a zostaje samo „szacunek AI !”. To wpływa na oznaczenia „z uwagą” w historii celów.
- **Miejsce:** `ProductRepository.save` (`confirmed = true`), `ProductsScreen.kt:593`.
- **Poprawka:** zmiana samej nazwy bez wymogu potwierdzenia i bez zmiany `confirmed`.

**C9 · P2 — Systemowe Wstecz zamyka aplikację** **[telefon]**
- **Skutek:** dzieje się tak z planu dnia (Trening) i z „Pomiar HRV” otwartego z Cardio. Kolejne stuknięcie trafia w inną aplikację.
- **Miejsce:** `MainActivity.kt` (brak `BackHandler` dla `AppRoute`; jest tylko w Ustawieniach, linia 561).
- **Poprawka:** `BackHandler { nav.back() }` dla tras innych niż Dziś.
- Dodatkowo: z wyboru produktu w Dzienniku Wstecz wraca do „Produkty i dania” zamiast do Dziennika.

**C10 · P2 — Ustawienia i definicje ćwiczeń poza kopią zapasową** **[kod]**
- **Skutek:** tętno spoczynkowe, strefa 2, wzór HRmax, wynik testu i własne ćwiczenia (SharedPreferences) nie trafiają do kopii SQLite ani eksportu, a `allowBackup=false`. Przy zmianie telefonu te ustawienia przepadają.
- **Poprawka:** dołączyć je do eksportu.

**C11 · P2 — Testy zależne od pamięci** **[uruchomione]**
- **Skutek:** bez `maxHeapSize` JVM testów dostaje 512 MB. Wynik: `OutOfMemoryError`, raz przebieg niepełny (2591 testów), raz zawieszony.
- **Miejsce:** `app/build.gradle.kts` (brak `tasks.withType<Test> { maxHeapSize = "3g" }`).
- **Poprawka:** ustawić limit (z 3 GB: 2 min, wynik powtarzalny).

**C12 · P3 — Pole „Gramy” majeranku: `0,19999999999999998`** **[telefon]**
- **Miejsce:** `RecipeForm.kt` (pole `grams` bez formatowania).
- **Poprawka:** formatować liczbę jak w etykiecie („0,2”).

**C13 · P3 — „100 g boczku… – lub więcej” traktowane jako alternatywa „lub”** **[telefon]**
- **Skutek:** pojawia się wymóg potwierdzenia „ilości wspólnej”, choć to nie jest alternatywa.
- **Miejsce:** `Alternatives` / parser linii.
- **Poprawka:** wyjątek dla „lub więcej / lub mniej”.

**C14 · P3 — H9 łączy się w tle bez końca i ma mylący opis** **[telefon]** **[kod]**
- **Skutek:**
  - start GPS uruchamia też usługę H9;
  - po zakończeniu GPS usługa zostaje z notyfikacją „Pas H9 aktywny” i ponawia łączenie co 30 s;
  - opis dostępności ikony mówi „Polar H9: połączony” także w stanie „łączenie”.
- **Miejsce:** `CardioGpsModule.kt:244`, `PolarH9Manager.scheduleReconnect`, `H9Description.kt:6`.
- **Poprawka:** zatrzymać H9 razem z GPS, jeśli to GPS go włączył; limit prób; osobny opis „łączenie”.

**C15 · P3 — Fałszywy dystans GPS** **[telefon]** **[kod]**
- **Skutek:** ok. 3 m/min na postoju.
- **Miejsce:** `GpsForegroundService.begin`, `computeTotalDistance`.
- **Poprawka:** pomijać punkty o dokładności > 20 m i przyrosty poniżej dokładności; nie zapisywać ostatniej pozycji, gdy nie ma nowej.

**C16 · P3 — Dwie różne mediany tętna spoczynkowego** **[kod]**
- **Skutek:** Dziś liczy medianę bez dzisiejszego dnia i bez walidacji zakresu; Cardio z dzisiejszym dniem i tylko z sesji HRV. Przycisk „Użyj … BPM w strefach” na Dziś nie sprawdza, czy wartość jest < HRmax.
- **Miejsce:** `ReadinessMath.restingBaseline` vs `cardioResting`, `TodayModule.kt:319–327`.

**C17 · P3 — HRmax z jednej próbki paska** **[kod]**
- **Skutek:** artefakt 225 bpm mieści się w zakresie 120–230 i trwale ustawia HRmax.
- **Miejsce:** `HrTestScreen`, `recordMaxHeartRate`.
- **Poprawka:** wymagać kilku próbek z rzędu.

**C18 · P3 — Tygodniowa Korekta może dodać serie grupie, której nie ma w planie** **[kod]**
- **Skutek:** reguła 3 może wybrać QUADS (udo rośnie najwolniej). Przy „kolanach” dodatkowe serie nic nie robią, a zajmują jedno z 2 miejsc na zmianę.
- **Miejsce:** `WeeklyCorrection.laggingVolume`.

**C19 · P3 — Przyciski pływające zasłaniają „Zrobione” i „Ulubione” na karcie przepisu** **[telefon]**
- **Skutek:** po przewinięciu przyciski są dostępne, więc niewygodne, ale nie blokuje.

**C20 · P3 — Test `LabelManualNavigationTest` nie przechodzi** **[uruchomione]** **[kod]**
- **Przyczyna:** `NewScannerScreen.kt:158` ukrywa zakładkę „Etykieta”, gdy skaner otwarto z wyszukiwania.
- **Do decyzji:** zamierzone (wtedy test do poprawy) czy brak drogi do etykiety z tego wejścia.

**C21 · P3 — Pozostałe testy, które nie przechodzą** **[uruchomione]**
- `RecipeServiceTest` (17,8 vs 18 g) i `MeasureAndIgnoredTest` (pieprz 13,8 g): testy nieaktualne wobec poprawek z instrukcji.
- `CyclePrivacyTest`: `DatabaseSnapshot.kt` nie jest na liście dozwolonych plików. Do Twojej decyzji, nie wyciszać.

## 6. Interfejs i Stitch

**Przeszedłem na telefonie:**
- Dziś (bez danych i z porankiem);
- Profil;
- Trening: plan, generowanie, aktywna seria z klawiaturą, Wstecz, zabicie procesu i powrót, zakończenie, podsumowanie, ćwiczenie spoza planu, własne ćwiczenie, Atlas;
- Cardio: przed sesją, odmowa dokładnej lokalizacji, sesja w tle przy zablokowanym ekranie, zakończenie, lista;
- Pomiar HRV bez pasa;
- Ustawienia tętna (Nes/HUNT);
- Dieta: wyszukiwanie „twarog” z klawiaturą, szacunek AI, edycja, anulowanie i usunięcie, powrót;
- Moje przepisy: olej lub smalec, pieprz, majeranek.

**Mapa 76 plansz:** jest kompletna (76/76 numerów, 76 plików `code.html`). Obrazy porównałem dla plansz 15, 24 i 35. Pozostałe numery odpowiadają ekranom, które otworzyłem, ale bez porównania obrazu.

| Plansza | Różnica | Czy przeszkadza |
|---|---|---|
| **15 Aktywna seria** | W aplikacji zostaje nagłówek „BioOS / Trening”, przełącznik Siła/Cardio i dolny pasek; Stitch ma pełny ekran. Przy otwartej klawiaturze widać ok. 750 px treści, pole „Powtórzenia” chowa się pod przyciskiem zapisu (trzeba przewinąć). | Tak, lekko: dodatkowe przewijanie przy każdej serii. Sam przycisk „Zapisz serię” zostaje nad klawiaturą, co jest dobre. |
| **24 Cardio i GPS** | Brak średniego tętna i tempa przy sesjach. Stitch podpisuje strefę „60–70% HRR” przy liczbach z 50–62%. | Tak: brakuje danych potrzebnych do oceny postępu. |
| **35 Dzisiejszy plan** | Brak „Szac. czas”. | Tak, pośrednio: ukrywa zbyt długie sesje. |
| **44 Podsumowanie** | Zgodne (tonaż, serie, RPE, ocena energii). | Nie. |
| **11 Powiadomienia** | Status „Wymaga poprawki” wg dokumentacji. | Nie testowałem punktualności. |

**Odstępstwa, które pomagają na telefonie:**
- przycisk „Zapisz serię” przyklejony nad klawiaturą;
- wyszukiwanie bez polskich znaków („sztangi lez” znajduje „leżąc”);
- lista wyników przy klawiaturze ma ok. 840 px i 6 pozycji;
- wynik AI wraca do zapytania i posiłku.

**Brak danych i brak urządzenia:** czytelne komunikaty („brak danych porannych”, „Brak aktualnego sygnału z pasa H9”, „Do rozpoczęcia pomiaru potrzebny jest aktualny sygnał H9”).

**Drobiazgi:**
- przycisk oddalania mapy „−” pod paskiem „Zakończ GPS”;
- wskazówka o uprawnieniach mówi „BioOS”, a na telefonie są dwie aplikacje („BioOS” i „GPT BioOS”).

## 7. Kod, baza, prywatność, testy

**Testy:**

| Przebieg | Wynik |
|---|---|
| 1: domyślna pamięć | 2591 / 4 nieudane / 19 pominiętych, z `OutOfMemoryError` w logu (przebieg niepełny) |
| 2: `cleanTestDebugUnitTest testDebugUnitTest`, domyślna pamięć | ≥ 13 nieudanych, zawieszony po OOM, przerwany |
| 3: `--init-script` z `allprojects { tasks.withType(Test).configureEach { maxHeapSize = "3g" } }` (plik poza repo), `testDebugUnitTest --rerun` | **2641 uruchomionych / 2619 zaliczonych / 4 nieudane / 18 pominiętych**, 2 min 4 s |

- Testy Compose (`uiTests`) liczą się do tego zestawu.
- `androidTest` nie był uruchamiany.

**Baza:** v37, schematy w repo, testy migracji, bez `fallbackToDestructiveMigration` **[kod]**. Zapis serii i sesji przetrwał zabicie procesu **[telefon]**.

**Usługi w tle:**
- GPS jako usługa `location` działa przy zablokowanym ekranie (żądanie wysokiej dokładności co 3 s) **[telefon]**.
- H9: patrz C14.
- Wznowienie GPS po zabiciu procesu (`START_STICKY`, sesja z bazy) **[kod]**. Na Androidzie 14+ start usługi lokalizacji z tła może być zablokowany **[niesprawdzone]**.

**Prywatność:**
- `allowBackup=false`, brak ruchu nieszyfrowanego.
- Payload do AI z podglądem.
- Mikrofon jest potrzebny: głos w Kuchni i tryb kuchenny (decyzje 48 i 93).
- Repozytorium jest prywatne (API GitHuba zwraca 404 bez logowania).

## 8. Co działa dobrze i warto zachować

- Double progression z uzasadnieniem — działa dokładnie wg kodu **[telefon]**.
- Zapis serii odporny na zabicie procesu; po restarcie sesja wraca **[telefon]**.
- Zmiana nazwy w Atlasie zachowuje historię **[telefon]**.
- Wyszukiwanie odporne na brak polskich znaków; przycisk zapisu nad klawiaturą **[telefon]**.
- Szacunek AI wyraźnie oznaczony „!”; usunięcie z potwierdzeniem; powrót przywraca kontekst **[telefon]**.
- Uczciwe stany „brak danych” zamiast zer **[telefon]**.
- Liczby liczy kod, nie AI; decyzje zapisane w `CLAUDE.md`; dużo testów domeny.

## 9. Konfrontacja z poprzednią odpowiedzią (wersja 1)

| Twierdzenie z wersji 1 | Wynik w wersji 2 |
|---|---|
| Przykład 27,5 kg: 30 × 6 oraz 27,5 × 12 | **Potwierdzone na telefonie.** |
| Zmiana nazwy własnego ćwiczenia zachowuje historię | **Potwierdzone** (przez Atlas). **Nowe:** ołówek na serii to nie zmiana nazwy. |
| „P1: gotowość nie wpływa na trening” | Działanie **potwierdzone**, ale to **świadoma decyzja 22**, nie błąd. Przeniesione do rekomendacji. |
| Cardio bez adaptacji | **Potwierdzone**, a do tego lista sesji bez tętna i tempa. |
| Blok kalendarzowy | **Potwierdzone** i poszerzone: blok startuje od pierwszego otwarcia aplikacji. |
| Dwie mediany spoczynkowe; średnia z 3 minut; HRmax z jednej próbki | Bez zmian **[kod]**, bez pasa nie da się sprawdzić na telefonie. |
| „Wyjątek lint: przyczyna nieustalona” | **Ustalona:** JDK 25 vs AGP 8.7.3 (opisane w `CLAUDE.md`). |
| „2591 testów, 4 nieudane” | **Niepełne:** przebieg miał OOM. Pełny: 2641 / 4 / 18 przy 3 GB. |
| „RECORD_AUDIO zbędne, bo głos odłożony” | **Błędne:** mikrofon jest używany w Kuchni. |
| „Definicje własnych ćwiczeń poza kopią” | **Potwierdzone** i poszerzone o ustawienia tętna. |
| Plansze: „75 gotowych” bez porównania | **Uzupełnione:** różnice na planszach 15, 24, 35. |
| Brak testów Diety i Kuchni | **Wykonane:** nowe błędy C7, C8, C12, C13, C19. |
| Nieuwzględnione wcześniej | C1 (trzy strefy 2), C2–C3 (plan 42 serie, brak ud), C5 (rotacja), C9 (Wstecz), C11 (pamięć testów), C14–C15 (H9 i GPS w tle), domyślny RIR 2. |
| Wycofane w trakcie tej sesji | Podejrzenie, że skala gotowości 1–10 jest niedostępna dla czytnika ekranu — jest dostępna jako suwak. |

## 10. Źródła (sprawdzone w wyszukiwarce 8.12.2026, z abstraktów; pełnych tekstów nie czytano)

- Tanaka i in. 2001, *Age-predicted maximal heart rate revisited*: https://pubmed.ncbi.nlm.nih.gov/11153730/
- Nes i in. 2013, HUNT Fitness Study: https://pubmed.ncbi.nlm.nih.gov/22376273/
- Meixner i in. 2025, *Zone 2 Intensity: individual variability*: https://pubmed.ncbi.nlm.nih.gov/40225831/
- Progi wentylacyjne vs zakresy %HRR: https://pmc.ncbi.nlm.nih.gov/articles/PMC8456830/
- Schumann i in. 2022, trening łączony: https://pubmed.ncbi.nlm.nih.gov/34757594/
- Lundberg i in. 2022, hipertrofia włókien przy treningu łączonym: https://www.ncbi.nlm.nih.gov/pmc/articles/PMC9474354/
- Trening sterowany HRV, meta-analizy: https://www.ncbi.nlm.nih.gov/pmc/articles/PMC8507742/ i https://www.ncbi.nlm.nih.gov/pmc/articles/PMC7663087/
- Pelland i in., dawka objętości i częstotliwości (preprint): https://sportrxiv.org/index.php/server/preprint/view/460
- Skala RIR (Zourdos 2016, Helms 2016) i trafność RIR: https://pubmed.ncbi.nlm.nih.gov/28301439/ · https://pubmed.ncbi.nlm.nih.gov/30747900/
- Dryf tętna (praktyka trenerska): https://www.trainingpeaks.com/learn/articles/aerobic-endurance-and-decoupling/

## 11. Dane testowe pozostawione na telefonie (do usunięcia przed użyciem)

**Trening:**
- wygenerowany plan Full Body A/B;
- 3 sesje siłowe: wyciskanie 2 × 27,5 × 12 (RIR 2/2), wyciskanie 27,5 × 12 (RIR 2/1), „Testowe wyciskanieR” 20 × 10;
- własne ćwiczenie „Testowe wyciskanieR”.

**Cardio i poranek:**
- sesja GPS 7 min;
- poranek: sen 4 h, gotowość 2;
- HRmax: wzór Nes/HUNT, cel strefy 2 126–140.

**Uprawnienia:** zgody na Bluetooth i dokładną lokalizację udzielone w trakcie prób.

**Usunięte i bez zmian:**
- produkt testowy „twarog AI test” usunięty (zapytanie AI z nazwą „twarog” zostało wysłane do skonfigurowanego dostawcy);
- przepis „Ciapkapusta” bez zmian (edycja anulowana).

## 12. Czego nie sprawdzono

- Pomiar HRV i cardio z założonym H9.
- Utrata sygnału pasa w trakcie.
- Trzy kolejne poranki.
- Punktualność przypomnień (plansza 11).
- Synchronizacja z maszyną na siłowni.
- Głos i Live.
- Skaner i OCR.
- Pozostałe 71 plansz porównane tylko z mapą, bez obrazu.
- `androidTest` na telefonie.
- Moduły Kuchni czytane wybiórczo.
