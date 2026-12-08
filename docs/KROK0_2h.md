# KROK 0 — etap 2h: seria i odznaka na ekranie „Dziś”

Tylko analiza. Żadnych zmian w kodzie. Czekam na akceptację i odpowiedzi na pytania z końca dokumentu.

## 1. Stan faktyczny

- Silnik `domain/history/Streaks.kt` jest gotowy i przetestowany (decyzja 94), ale **nie ma żadnego odbiorcy w kodzie produkcyjnym** (grep: tylko definicje). Nic go dziś nie wywołuje, więc 2h to także pierwsze podpięcie: odczyt danych → konwersja przez `Streaks.weightDays/entriesDays/kcalDays` → `Streaks.evaluate` → karta.
- Wejścia (tabele Room, bez UI): `day_status` (dzień, `weightLogged`, `entriesComplete`, `loggedKcal`) i `goal_result` (dzień × KCAL/PROTEIN/FAT/CARBS/STEPS: cel, wartość, procent, status). Odczyt: `BioDao` zapytania `day_status WHERE dayKey >= …` oraz `goal_result` po zakresie dni.
- Dane powstają od 2026-11-24 (v34/v35). `DayStatusRecorder` przy starcie przelicza 60 dni wstecz z istniejących danych (waga z `weight_log`, wpisy z dziennika), więc seria wagi i wpisów może mieć historię sprzed 24.11. `goal_result` powstaje tylko dla dni z migawką celu (od 24.11), więc seria kalorii ma najwyżej ok. 4–5 dni.

## 2. Jak silnik liczy każdą serię

Wspólne zasady: dzień zaliczony = seria +1; dzień bez wpisów (`NO_DATA`) **zawiesza** serię (ani +1, ani wpadka); dzień odpoczynku (`REST`) nie przerywa i nie wydłuża.

| Seria | Reguła dnia | Dane | Dziś możliwa? |
|---|---|---|---|
| Waga rano | zaliczony, gdy w 7 dniach (łącznie z tym dniem) waga zapisana w ≥ 5; inaczej wpadka „zapisana tylko w N z 7”; brak wiersza `day_status` = brak danych | `day_status.weightLogged` | TAK |
| Kompletne wpisy | `entriesComplete` (≥ 1000 kcal, ta sama reguła co `AdaptiveCalories`/`GoalEvaluator`) = zaliczony; wiersz bez kompletu = wpadka; brak wiersza = zawieszenie | `day_status` | TAK |
| Kalorie w celu | procent celu: ±5% zaliczony, ±5–10% zaliczony „z uwagą”, > ±10% wpadka; brak procentu = brak danych | `goal_result` (KCAL, `percent`) | TAK, ale krótka historia |
| Trening | ≥ 90% planu; odpoczynek planowy nie przerywa | brak dziennych wyników w bazie | NIE |
| Cardio | j.w. | brak celu dziennego | NIE |
| Kroki | j.w. | `step_history` ma kroki, ale aplikacja nie ma docelowej liczby kroków (cel = NULL, decyzja 18/82) | NIE |

Uwagi: (a) próg „z uwagą” w serii kalorii (±5/±10%) jest inny niż w `goal_result` (±15%); seria czyta wyłącznie `percent`, więc nie ma konfliktu, ale etykiety „w celu” na Dziś (±15%?) i w serii (±10%) mogłyby się rozjechać — trzeba to nazwać uczciwie; (b) „dzień niepełny” (< 1000 kcal): w serii wpisów to wpadka, w serii kalorii `GoalEvaluator` daje `NO_DATA` (dzień niepełny nie jest oceniany) → zawieszenie, nie wpadka.

## 3. Tarcza i ranga w silniku

- Ranga z długości serii: Brąz 3, Srebro 9, Złoto 21, Platyna 42, Diament 90.
- Tarcza: pierwsza wpadka w oknie 7 dni nie zmienia serii; druga w < 7 dni od poprzedniej obniża serię o połowę (w dół, min. 1 gdy seria > 0). „Tarcza dostępna” = w ostatnich 7 dniach (do ostatniego dnia danych) nie było wpadki.
- `SeriesStatus` niesie: seria, ranga, `daysToNext` + `nextRank`, `shieldAvailable`, ostatnia wpadka z powodem i skutkiem, liczba dni „z uwagą”, komunikat z `StreakTexts` (zatwierdzone).
- Uwaga implementacyjna: tarcza liczy okno od ostatniego dnia WCZEŚNIEJSZEJ wpadki do dnia danych, a dni zawieszone (`NO_DATA`) nie przesuwają „ostatniego dnia danych” — zawieszenie nie „leczy” tarczy. Do potwierdzenia, czy tak ma zostać.

## 4. Co karta może pokazać uczciwie

- Jedna karta „Seria” na Dziś, dwie serie możliwe do policzenia: **Waga rano** i **Kompletne wpisy** (obie z `day_status`, mogą mieć historię od 60 dni). **Kalorie w celu** — dopiero po kilku dniach danych; do czasu ≥ 3 ocenionych dni lepiej nie pokazywać (albo pokazać jako „zbieram dane”).
- Treść: nazwa serii (np. „Waga rano — 4 dni”), odznaka rangi (tylko jeśli ≥ 3 dni; poniżej: „zaczynasz serię”), „do następnej: N dni (Srebro)”, stan tarczy („tarcza gotowa” / „tarcza zużyta do dd.mm”), ostatnia wpadka z powodem, jeśli to ostatnie zdarzenie.
- Brak danych ≠ 0: seria z 0 dni i brakiem jakiegokolwiek wiersza = „brak danych”, nie „0 dni”.
- NIE pokazujemy: treningu, cardio, kroków (brak danych dziennych/celu) — żadnych liczb zastępczych ani pustych placeholderów z zerem; w projekcie karty trzeba je wyciąć albo schować do „wkrótce” bez liczb.

## 5. Zakres 2h a ekrany Historia/Odznaki

Propozycja: 2h = TYLKO karta serii na Dziś (+ połączenie danych z silnikiem + testy). Plansze „Historia” i „Odznaki” (lista rang, kalendarz dni, szczegóły wpadek) są POZA zakresem 2h (osobny etap po ocenie karty). Karta może mieć stuknięcie „Szczegóły” tylko jako rozwinięcie w miejscu (ostatnia wpadka z powodem), bez nowych tras.

## 6. Wpływ „dnia niepełnego”

- Seria wpisów: dzień niepełny = wpadka (powód „mniej niż 1000 kcal”). Ryzyko: dzień, w którym użytkownik nic nie jadł do wieczora, jest „wpadką” dopiero po zakończeniu dnia; bieżący dzień nie powinien być oceniany (do decyzji — pytanie 3).
- Seria kalorii: dzień niepełny = brak danych (zawieszenie).
- Seria wagi: dzień niepełny nie ma znaczenia (liczy się waga).

## 7. Scenariusze

1. Brak danych (nowa instalacja): karta „Seria zacznie się po pierwszych wpisach”, bez liczb.
2. Pierwsza seria: 1–2 dni → brak odznaki, „do Brązu: N dni”.
3. Przerwa (dzień bez wpisów): seria zawieszona, nie przerwana; komunikat „bez wpisów — seria czeka”.
4. Pierwsza wpadka w 7 dniach: seria bez zmian, „tarcza zużyta”, tekst `FIRST_FAILURE`.
5. Druga wpadka w < 7 dniach: seria o połowę, tekst `SECOND_FAILURE`, rang spada, jeśli próg niżej.
6. Zawieszenie przy braku wpisów przez wiele dni: seria stoi; po powrocie liczy dalej.
7. Zmiana dnia (północ): wczoraj zamknięty i oceniony, dziś jeszcze nieoceniany; karta odświeża się o północy (jak `rememberDayKey`).
8. Waga: 5 z 7 dni — pierwszy dzień wystarczający zaliczy dopiero, gdy okno ma 5 wpisów; wcześniej wpadki „zapisana tylko w N z 7” w pierwszym tygodniu użytkowania (do decyzji — pytanie 2).

## 8. Pytania do decyzji

1. Które serie pokazać na Dziś: tylko Waga + Wpisy (rekomendacja), czy też Kalorie (po ≥ 3 ocenionych dniach)?
2. Pierwszy tydzień serii wagi: okno 7 dni daje „wpadki” u kogoś, kto dopiero zaczął. Liczyć serię od pierwszego dnia z wagą (okno tylko po osiągnięciu 7 dni historii), czy zostawić regułę jak w silniku?
3. Czy bieżący (niezakończony) dzień jest oceniany? Rekomendacja: nie — seria liczy dni do wczoraj; dziś pokazuje się jako „dziś: w toku”.
4. Wpadka wpisów przy dniu niepełnym (< 1000 kcal): zostawić wpadkę, czy zawiesić (jak w kaliach)?
5. Tarcza a zawieszenie: czy dni bez wpisów mają przesuwać okno tarczy (leczyć ją), czy nie (jak dziś)?
6. Jedna karta z przełączaniem serii (chipy) czy kilka mini-kart w pionie? Wpływ na wysokość ekranu Dziś.
7. Nazwa i ton: „Seria” + nazwa („Waga rano”) i odznaka tylko od Brązu — zgoda? Teksty z `StreakTexts` bez zmian?
8. Trening/cardio/kroki: ukryć całkowicie do czasu, aż powstaną dzienne cele (rekomendacja), czy pokazać „wkrótce”?
