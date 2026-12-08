# KROK 0 — transza 3 (Trening): tylko analiza, bez zmian w kodzie

Plansze z projektu „BioOS projekt interfejsu” (pliki `TreningPlan`, `TreningInfo`, `TreningDodaj`, `Atlas`, `Cardio`, `H9`; w projekcie jest też `Trening` = plansza „seria”, której nie ma na Twojej liście — odnotowana niżej). Kod: `modules/strength/StrengthModule.kt` (636 linii, jeden composable `RenderScreen` ze stanem w środku), `ExerciseAtlasSheet.kt` (228), `modules/cardio_gps/CardioGpsModule.kt` (340), `sensors/GpsForegroundService.kt`, `modules/today/H9Card.kt` + `MorningHrvCard.kt`, trasy `ui/nav/AppRoute.kt` (przełącznik „Siła | Cardio i GPS” już istnieje: `NewTab.TRAINING → STRENGTH, CARDIO`).

## 1. Mapa: plansza → composable → stan w kodzie

| Plansza (projekt) | Dziś w kodzie | Zgodność |
|---|---|---|
| **Trening: dzisiejszy plan** (`TreningPlan`) | `StrengthModule.RenderScreen`: karta „Dzisiejszy trening” (l. 378–440), karta „Blok treningowy”, karta planu (generowanie/dni), „Czuję się słabiej” (Switch), wiersze ćwiczeń | układ inny; elementy są |
| **Trening: informacje o ćwiczeniu, ikona „i”** (`TreningInfo`) | ikona `Info` przy wierszu planu: ustawia `exerciseName` ORAZ `showAtlas = true` → inline `ExerciseAtlasCard` daleko niżej w `LazyColumn` | projekt: panel dolny „i”; nie istnieje |
| **Trening: ćwiczenie spoza planu** (`TreningDodaj`) | sekcja „Inne ćwiczenie (poza planem)”: chipy kategorii (★ Ulubione, Moje ostatnie, grupy mięśni) + chipy ćwiczeń (l. 487–501) + pole „Aktualne ćwiczenie” | projekt: osobna plansza z jedną ścieżką |
| **Trening: Atlas ćwiczeń** (`Atlas`) | `ExerciseAtlasCard` (inline w Sile, `ExerciseAtlasViewModel`) | projekt: osobna plansza + panel szczegółów |
| **Trening: cardio i GPS** (`Cardio`) | `CardioGpsModule.RenderScreen` | zbliżone; elementy z projektu brakujące |
| **Dziś: pomiar HRV, Polar H9** (`H9`) | `MorningHrvCard` + `H9Card` (karty w „Dziś”, wiele stanów protokołu) | projekt: osobna plansza „Pomiar HRV” z trasą wstecz |
| (poza listą) **Trening: seria** (`Trening`) | pola tekstowe Ciężar/Powt./RIR + „Zapisz serię (start przerwy)” (l. 517–625) | projekt: kroki ± zamiast pól, kółko przerwy, „Pomiń” |

## 2. Elementy planszy, których NIE ma w kodzie

**Plan dnia:** nagłówek „Full Body A · 7 ćwiczeń · 30 serii” w jednej linii (są osobno, w karcie); dwie ikony 48 dp w wierszu (i, ⇄) — ikona „i” jest, ale otwiera co innego; FAB „+ Dodaj ćwiczenie”; obwód „aktywne ćwiczenie” (jest tło, nie obrys).
**Panel „i”:** „Dlaczego ten ciężar” w panelu (dziś wiersz „Dlaczego: …” pod każdym ćwiczeniem), sekcja TECHNIKA (3 wskazówki — dane są w `ExerciseCatalog.cues`), przyciski „Otwórz w Atlasie” i „⇄ Zamień ćwiczenie” w panelu.
**Dodaj ćwiczenie:** jedno pole szukania nad trzema zakładkami (★ Ulubione | Ostatnie | Grupy mięśni) — dziś są osobne chipy + osobne pole nazwy; przycisk „Dodaj” przy każdym wierszu; gwiazdka ulubionych przy wierszu (dziś tylko w polu nazwy); „Dodaj własne ćwiczenie”; przycisk „Atlas”; „Wybierz ćwiczenie” (nieaktywny do wyboru).
**Atlas:** miniatury 56 dp w liście i 84 dp w panelu; panel szczegółów z ZAMIENNIKAMI (dane są w katalogu, UI Atlasu ich nie pokazuje); gwiazdka „Dodaj do ulubionych” w panelu; „Użyj w treningu”. Obecny Atlas ma też to, czego projekt nie przewiduje: pełne wyszukiwanie w 870+ ćwiczeniach Free-Exercise-DB (angielskie nazwy), animację/porównanie dwóch faz, kroki „jak wykonać”, link do wideo — do decyzji, co zostaje.
**Cardio:** karta „Kroki dziś — cel 8 000” (w aplikacji NIE MA celu kroków — decyzja 18/82; cel byłby liczbą wymyśloną); karta „Strefa 2 (tydzień) 95 min, cel 120 min” (cel tygodniowy jest w `WeeklySplit`, ale **brak obliczania faktycznych minut w strefie 2 z telemetrii** — nowa logika, nowe testy); trzeci segment „Historia” w przełączniku Trening (dziś Historia sesji jest chipem w Sile; cardio nie ma historii); badge „brak sygnału z H9”; „Śledź: WŁ”; podgląd mapy (jest prawdziwa mapa osmdroid — projekt to makieta).
**H9 / HRV:** pierścień odliczania z RMSSD „na żywo”, karta „Polar H9 · połączony / bateria / sygnał / Zmień”, karta „ostatni pomiar + trend 7 dni”, „Przerwij” i „Zapisz po zakończeniu”. W kodzie: fazy `Idle/Preparing/Recording/Saving/Done/Failed`, instrukcja 4 kroków, przycisk „Start pomiaru”, „Anuluj”. „Zapisz po zakończeniu” w projekcie jest nieaktywny — protokół zapisuje sam po końcu (decyzja 21); do wyjaśnienia.

## 3. Krytyczne przepływy do zachowania (stan faktyczny)

1. **GPS jako usługa pierwszoplanowa** (`GpsForegroundService`, typ `location`, START_STICKY; po zabiciu procesu wznawia aktywną sesję z bazy). Start tylko po zgodzie na lokalizację (`rememberPermissionGate`); `activeSessionId` czytany z bazy przy wejściu na ekran.
2. **UWAGA — „powiadomienie GPS wraca na Trening → Cardio” NIE działa dziś:** powiadomienie usługi (`notification()`) nie ma `contentIntent`; tekst mówi „Zakończ w zakładce Cardio”, ale stuknięcie niczego nie otwiera. To luka funkcjonalna, nie regresja. Naprawa jest tania (mamy `MorningReminder.EXTRA_ROUTE`/`RouteIntent`/`pendingRoute`, trasa `cardio_gps` istnieje) — ale to zmiana zachowania usługi, więc osobny commit i zgoda.
3. **Zapis serii** (`dao.insertStrengthSet` w `NonCancellable`, tworzenie sesji przy pierwszej serii, start H9 przy pierwszej serii, auto-przejście do następnego ćwiczenia, „Zakończ” → `finishSession` + `training.finishDay`).
4. **Plan treningu** (`TrainingService`: `workoutFor`, `swapExercise`, `generatePlan`, `refreshBlock`, `isStale`).
5. **Polar H9** (`H9Control.start/stop`, bramki Bluetooth, `PolarH9Manager`, `HeartRateHub`, protokół HRV `MorningHrvService`, surowe R-R zapisywane ZAWSZE).
6. **Czerwone tło alertu tętna** w Sile (`isHighHrAlert`), bramka „zielone światło”, HRR60, korekta live — logika liczbowa wewnątrz composable.

## 4. Pięć źródeł `exerciseName` (to nie cztery)
`exerciseName` jest jednym `remember` w `RenderScreen` i zapisują go: (1) tap w wiersz planu, (2) ikona „i” (+ `showAtlas`), (3) chipy „Inne ćwiczenie” (`ownCatalog`: ulubione / moje ostatnie / grupy), (4) Atlas (`onSelectExercise`: z katalogu, z Free-Exercise-DB jako `ExerciseRef(null, name)`), (5) pole tekstowe „Aktualne ćwiczenie”, oraz dwa automaty: pierwsze ćwiczenie planu po wczytaniu i auto-przejście po wykonaniu serii. Z `exerciseName` wynika `currentRef` (`ExerciseRef.fromName`), od którego zależą: rekomendacja (`recommended`, `weightText`, `repsText` — nadpisywane przy każdej zmianie), przerwa, ulubione, zapis serii (`exerciseId`). Konsekwencja: **każda zmiana ćwiczenia nadpisuje wpisane ciężar i powtórzenia** (efekt `LaunchedEffect(currentRef.key, …)`); przy przeprojektowaniu trzeba zdecydować, czy to zachować.

## 5. Plan etapów (od najmniejszego ryzyka)

| Etap | Zakres | Ryzyko | Warunek wejścia |
|---|---|---|---|
| **3.0** | Testy charakteryzujące Siły (dziś **brak testów UI** Siły; w `uiTests` nie ma żadnego): zrzut tekstów starego układu, rozpoznanie wierszy planu, zapis serii na fałszywym DAO, auto-przejście, „Czuję się słabiej”. Wydzielenie widoku z `RenderScreen` jak 2c0 (`StrengthInputs`/`PlanDayView`) bez zmiany zachowania | ś (refaktor 550 linii stanu) | start |
| **3.1** | **H9/HRV**: nowa plansza „Pomiar HRV” z trasą (`today:hrv`) — ten sam `MorningHrvService`; karta urządzenia „Polar H9 · połączony/bateria” z `H9Card`; tylko prezentacja | n–ś (nie zmienia protokołu; zapis R-R bez zmian) | 3.0 niepotrzebne |
| **3.2** | **Atlas jako osobna plansza**: lista + panel szczegółów + zamienniki (dane z `ExerciseCatalog`) + gwiazdka; ten sam `ExerciseAtlasViewModel`; wejście z Treningu i z „Otwórz w Atlasie” | n–ś | decyzja o 870+ bazie |
| **3.3** | **Plan dnia**: nowy układ wierszy (tap = wybór aktywnego, „i” = panel, ⇄ = zamiana), nagłówek, „Czuję się słabiej”, FAB „+ Dodaj ćwiczenie”; panel „i” z „Dlaczego ten ciężar” + technika + „Otwórz w Atlasie” | ś | 3.0 + 3.2 |
| **3.4** | **„Dodaj ćwiczenie”**: jedna ścieżka (szukaj + Ulubione/Ostatnie/Grupy), zastępuje chipy i pole nazwy; JEDNO miejsce ustawiania `exerciseName` z poza planu | ś–w (zmiana źródeł `exerciseName`) | 3.3 |
| **3.5** | **Zapis serii** (plansza „Trening: seria”: kroki ±, przerwa kołem, „Pomiń”) | **w** (zapis serii treningowych) | osobna zgoda; testy na fałszywym DAO |
| **3.6** | **Cardio i GPS**: nowy układ kart; mapa osmdroid zostaje w `AndroidView`; brak karty „cel kroków”; minuty w strefie 2 z telemetrii (nowa logika w `domain/`, z testami) tylko po decyzji | ś (mapa, usługa pierwszoplanowa) | 3.0; decyzja o celu kroków |
| **3.7** | (osobny commit) `contentIntent` powiadomienia GPS → trasa Cardio | ś (usługa FGS) | zgoda |

Kolejność proponowana: 3.0 → 3.1 → 3.2 → 3.3 → 3.4 → 3.6 → 3.7 → 3.5 (zapis serii na końcu, bo to dane treningowe).

## 6. Ryzyka szczegółowe
- **StrengthModule** trzyma ~25 wartości `remember` i efektów (sesja, przerwa, H9, rekomendacje); wydzielenie widoku bez zmiany kolejności efektów jest delikatne (tak jak `NutritionModule` w 2c0). Efekt `LaunchedEffect(currentRef.key, workout, feelWeak, …)` nadpisuje `weightText`/`repsText` — łatwo go złamać przy zmianie źródeł nazwy.
- **Zapis serii** używa `NonCancellable` i uruchamia H9 przy pierwszej serii (`H9Control.start`); obejście = ryzyko utraty serii/sesji.
- **Cardio**: `MapView` w `AndroidView` + `DisposableEffect` na cyklu życia; zmiana kompozycji nie może przeładować mapy ani zgubić `followGps`. Telemetria zapisywana w usłudze co 3 s niezależnie od UI.
- **Atlas**: zdjęcia pobierane z sieci przy wejściu (`loadImages`), bitmapy w pamięci; w nowym układzie miniatury w liście = wielokrotne pobieranie (cache/downsampling istnieje dla jednego obrazu).
- **H9**: przepływ HRV zależy od stanu `MorningHrvService` (singleton w aplikacji) — nowa plansza musi go czytać, nie tworzyć własnego.
- **Dialog na vivo** (przesunięte marginesy) — panele dolne „i”/Atlas robić jako element układu, nie `Dialog` (jak w 2e1).

## 7. Pytania do decyzji
1. **Panel „i”** = dolny panel w obrębie ekranu (nie `Dialog`)? Czy tap w wiersz planu nadal tylko wybiera ćwiczenie (bez otwierania panelu)?
2. **Atlas**: zostaje pełne wyszukiwanie w 870+ ćwiczeniach (angielskie nazwy, `ExerciseRef(null, name)`) czy tylko katalog ze stałymi ID (jak w projekcie)? Co z animacją faz i wideo?
3. **„Użyj w treningu” z Atlasu** dla ćwiczenia spoza katalogu: dodać do planu dnia, czy tylko ustawić jako bieżące (jak dziś)?
4. **Zmiana ćwiczenia nadpisuje ciężar i powtórzenia** (dziś zawsze): zachować, czy nie nadpisywać wpisanych ręcznie wartości?
5. **Cel kroków 8 000 w Cardio**: nie istnieje w aplikacji — pominąć kartę celu (rekomendacja) czy dodać cel kroków do Profilu (wymaga decyzji o liczbie i jej źródle)?
6. **Karta „Strefa 2 (tydzień)”**: liczyć minuty z telemetrii (wymaga nowej logiki i definicji: próbkowanie 3 s, tylko sesje GPS?) czy pominąć do czasu decyzji?
7. **Trzeci segment „Historia”** w przełączniku Trening: dodać (Siła | Cardio i GPS | Historia, jak w projekcie `Cardio`) czy zostawić przełącznik dwuelementowy (projekt `TreningPlan` ma dwa)? Dwie plansze projektu są sprzeczne.
8. **Powiadomienie GPS**: dodać `contentIntent` → Cardio teraz (osobny commit), czy później?
9. **Zapis serii** (plansza „Trening: seria” z krokami ±): wdrażamy w transzy 3 (etap 3.5, na końcu, ze zgodą na zapisy testowe), czy poza transzą?
10. **Czerwone tło alertu tętna i panel „TRENER LIVE”** (nie ma ich w projekcie): zachować w nowym układzie w obecnej formie?

## 8. Scenariusze do sprawdzenia (każdy etap)
Zestaw: **poprawny, pusty, błędny, przerwany, brak zgody, w tle, zabita aplikacja, brak internetu**.

**3.0 (testy + wydzielenie widoku):** poprawny — te same teksty planu przed i po; pusty — brak planu („Nie masz jeszcze planu”), trening bez ćwiczeń; błędny — niepoprawny ciężar/powtórzenia/RIR (komunikaty jak dziś); przerwany — aktywna sesja przy ponownym wejściu na ekran (wznowienie, rotacja ekranu); brak zgody — brak zgody Bluetooth przy pierwszej serii (komunikat, seria zapisana); w tle — przerwa liczona po powrocie, haptyka; zabita aplikacja — aktywna sesja z bazy; brak internetu — plan i zapis serii działają offline.
**3.1 (HRV/H9):** poprawny — pomiar 3 min do końca, zapis R-R i wyniku; pusty — brak połączenia z paskiem (przycisk nieaktywny z powodem); błędny — jakość poniżej progu (≥ 100 par, ≤ 15% artefaktów): wynik odrzucony, R-R zapisane; przerwany — „Anuluj” w przygotowaniu i w nagrywaniu (nic nie zapisane poza surowymi), rozłączenie paska w trakcie; brak zgody — Bluetooth odmówiony (komunikat po stuknięciu); w tle — ekran wygaszony w trakcie 3 min, rozmowa przychodząca; zabita aplikacja — proces zabity w trakcie (brak zapisu, uczciwy komunikat po powrocie); brak internetu — bez wpływu.
**3.2 (Atlas):** poprawny — ćwiczenie z katalogiem i zdjęciami; pusty — wyszukiwanie bez wyników, ćwiczenie własne bez opisu; błędny — brak dopasowania w Free-Exercise-DB; przerwany — zamknięcie panelu w trakcie ładowania zdjęć, obrót; brak zgody — n/d; w tle — powrót do Atlasu po tle (bitmapy zwolnione?); zabita aplikacja — powrót na plan, wybrane ćwiczenie odtworzone; **brak internetu** — zdjęcia nie ładują się: komunikat, opis i wskazówki działają offline.
**3.3 (plan dnia):** poprawny — wybór aktywnego ćwiczenia, zamiana ⇄, panel „i” z „Dlaczego ten ciężar” (dla ćwiczenia z planu i spoza); pusty — bez planu / brak alternatywy dla zamiany (komunikat `NoAlternative`); błędny — plan nieaktualny (`isStale`), „Wygeneruj od nowa” z potwierdzeniem; przerwany — zamiana w trakcie trwającej sesji; brak zgody — n/d; w tle/zabita — plan i wybór z bazy; brak internetu — działa.
**3.4 (dodaj ćwiczenie):** poprawny — Ulubione/Ostatnie/Grupy, dodanie z katalogu i własnego; pusty — brak ulubionych/ostatnich; błędny — nazwa pusta/duplikat/zbyt długa; przerwany — wyjście bez wyboru (`exerciseName` bez zmian); brak zgody — n/d; w tle/zabita — wybór zapisany w stanie; brak internetu — katalog lokalny działa, Free-Exercise-DB po stronie lokalnej.
**3.6 (Cardio/GPS):** poprawny — start GPS, trasa, zakończenie, dystans; pusty — brak punktów GPS (mapa bez trasy), brak sygnału H9; błędny — brak fixa GPS; przerwany — „Zakończ GPS” w trakcie, wyłączenie lokalizacji w systemie; brak zgody — lokalizacja odmówiona (sesja się nie tworzy, komunikat), Bluetooth odmówiony (GPS działa bez tętna); **w tle — usługa pierwszoplanowa, powiadomienie, telemetria co 3 s przy wygaszonym ekranie**; **zabita aplikacja — usługa wznawia sesję (START_STICKY) i ekran odczytuje aktywną sesję z bazy**; brak internetu — GPS działa, kafelki mapy się nie ładują (komunikat/pusta mapa, trasa nadal rysowana).
**3.7 (powiadomienie GPS):** poprawny — stuknięcie otwiera Trening → Cardio; w tle/zabita — trasa dociera przy `onNewIntent`/`onCreate`; zablokowany telefon — po odblokowaniu; sesja już zakończona — ekran bez aktywnej sesji.
**3.5 (zapis serii):** poprawny — zapis serii, start przerwy, auto-przejście; pusty — brak ciężaru/powtórzeń (komunikaty); błędny — poza zakresem; przerwany — zamknięcie ekranu w trakcie zapisu (`NonCancellable`), „Zakończ” bez serii; brak zgody — Bluetooth (seria zapisana, komunikat); w tle — przerwa i haptyka; zabita aplikacja — sesja i serie z bazy; brak internetu — działa. WSZYSTKIE testy zapisu na telefonie tylko po Twojej zgodzie z planem (zasada procesowa).

## 9. Czego NIE sprawdzono w tej analizie
Nie uruchamiałem Siły, Atlasu, Cardio ani H9 na telefonie; wnioski z kodu i z plików projektu. Nie zweryfikowałem, jak wygląda nowy układ przy aktywnej sesji siłowej (stan „w trakcie”). Nie mierzyłem rozmiaru ani czasu ładowania Atlasu (zdjęcia z sieci). Nie sprawdzałem, czy telemetria GPS jest zapisywana poprawnie przy wygaszonym ekranie na vivo (to scenariusz do testu w etapie 3.6).
