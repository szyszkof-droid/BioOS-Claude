# KROK 0 — etap 2g: plansza „Dziś: check-in poranny”

Stan: tylko czytanie kodu, ZERO zmian w kodzie. Data: 2026-11-27. Czeka na akceptację.

## 1. Fakty z kodu (stan dzisiejszy)

**Powiadomienie 06:30 NIE ISTNIEJE.** W kodzie jest tylko:
- niedzielne przypomnienie 08:00 („Czas na pomiary — 3 minuty”, `CheckInReminder`, AlarmManager + zapas WorkManager, dedup po dniu, kanał IMPORTANCE_HIGH, widoczność domyślna — nie ustawiona jawnie);
- przypomnienie cyklu 09:00 (opcjonalne, neutralne, `VISIBILITY_SECRET`);
- minutniki gotowania.
„Poranny briefing 06:30” z CLAUDE.md (sekcja UX) jest celem, nie funkcją. Tak samo nie ma przypomnienia o porannym HRV.

**Trasa po stuknięciu powiadomienia:** `PendingIntent.getActivity(MainActivity)` bez trasy i bez extras (decyzja 107): aplikacja startuje na Dziś albo zostaje na bieżącej trasie. `MainActivity.onNewIntent` obsługuje dziś tylko `ACTION_SEND` (udostępnianie przepisu).

**Karta „Poranek” na Dziś (2b):** waga (pole), sen (godziny), `ReadinessSlider` 1–10 z „nie wybrano”, decyzja dnia (`DayDecider`), `MorningHrvCard` osobno. „Zapisz poranek” = `MorningSaver`: najpierw walidacja WSZYSTKICH wypełnionych pól (jedno błędne = nic nie jest zapisywane), potem po kolei `ProfileRepository.recordWeight` → `weight_log` (jeden wpis na dzień, NADPISUJE dzisiejszy), `ReadinessRepository.recordSubjective` dla snu i dla gotowości (pominięte pole zachowuje dotychczasową wartość; `morning_readiness`, jeden wiersz na dzień). Porażka jednego kroku nie przerywa następnych; wynik: „Zapisano: … NIE zapisano: waga (powód)”.
„Pomiń dziś” NIE istnieje.

**Serie i „dzień niepełny”:** waga zapisana rano trafia do `weight_log` → `day_status.weightLogged` → seria WAGA (≥ 5 dni w 7). Sen, gotowość i HRV nie wchodzą do serii i NIE wpływają na „dzień niepełny” (to wyłącznie ≥ 1000 kcal z dziennika). Sen i HRV czyta Check-in tygodniowy (reguła „HRV spada 2 tyg. + sen < 6 h”) i `DayDecider`.

## 2. Projekt planszy „Dziś: check-in poranny”

- Ten SAM komponent co karta „Poranek” (`NewMorningCard`), pełnoekranowo: nagłówek „Dziś: check-in poranny”, waga (przecinek dziesiętny), sen, suwak gotowości 1–10 (bez wartości domyślnej), „Zmierz HRV (3 min)” jako osobne wejście do istniejącego protokołu (opcjonalne, wymaga H9), decyzja dnia po zapisie.
- Przyciski w dolnym pasku akcji (jak w edycji wpisu): główny **„Zapisz poranek”** (nieaktywny, gdy wszystkie pola puste — powód w jednej linii), drugi **„Pomiń dziś”**.
- „Zapisz poranek” = ISTNIEJĄCE zapisy po kolei (`MorningSaver`), bez nowego serwisu i modelu danych; waga wyłącznie przez `weight_log` (decyzja 12).
- Nazwy: „Poranek” (dzienny) vs „Tydzień” (Tygodniowa Korekta).

## 3. „Pomiń dziś” — propozycja

Tylko zamyka ekran (powrót na Dziś), BEZ zapisu stanu i bez nowej logiki. Skutek uboczny: karta „Poranek” na Dziś nadal jest dostępna; powiadomienie (jeśli powstanie) nie wraca tego dnia (dedup po dniu jak w niedzieli).

## 4. Zachowanie po częściowym zapisie — propozycja

Ekran zostaje otwarty i pokazuje wynik z `MorningSaver` („Zapisano: sen, gotowość. NIE zapisano: waga (powód)”). Zapisane pola oznaczone „zapisano ✓” (dalej edytowalne), niezapisane zachowują wpisaną wartość i błąd przy polu; ponowne „Zapisz poranek” próbuje tylko to, co się zmieniło/nie zapisało. Zamknięcie dopiero przyciskiem „Gotowe” (po pełnym sukcesie: powrót na Dziś z decyzją dnia).

## 5. Pytania do decyzji

1. **Powiadomienie poranne:** dodajemy je teraz (06:30, ta sama infrastruktura co niedzielne: AlarmManager + WorkManager, dedup po dniu), czy 2g to tylko ekran i wejście z Dziś? To NOWA funkcja (decyzja 19 obejmuje tylko niedzielę). Godzina ustawiana w Ustawieniach (domyślnie 06:30, wyłączone do włączenia przez użytkownika)?
2. **Treść i ekran blokady:** neutralny tekst „Poranek — 1 minuta” z `VISIBILITY_SECRET` (jak cykl; waga i sen to dane wrażliwe) czy widoczny tekst?
3. **Trasa po stuknięciu:** nowa trasa `today:checkin` (plansza pełnoekranowa nad zakładkami, wstecz = Dziś) czy tylko przewinięcie karty „Poranek” na Dziś? Rekomendacja: osobna trasa, ten sam komponent.
4. **Po pełnym sukcesie:** zamykamy plansze i wracamy na Dziś (z decyzją dnia widoczną na karcie), czy zostajemy z podsumowaniem?
5. **Drugi check-in tego samego dnia:** ekran otwiera się z dzisiejszymi wartościami (waga, sen, gotowość) i przyciskiem „Zaktualizuj poranek”; waga NADPISUJE dzisiejszy wpis (tak działa `recordWeight`). Dopuszczamy zmianę wagi z tego samego dnia, czy blokujemy po pierwszym zapisie (waga wpływa na adaptacyjne kalorie)?
6. **Brak zgody na powiadomienia (Android 13+):** prośba w kontekście (po włączeniu przypomnienia w Ustawieniach), z komunikatem i drogą ręczną (karta „Poranek” na Dziś). Zgoda?
7. **HRV w check-inie:** tylko link do istniejącego protokołu, bez zmiany `HrvProtocolParams`; po powrocie z pomiaru plansza odświeża HRV dnia. Czy HRV ma być widoczny na planszy, gdy H9 nie jest połączony („opcjonalne, wymaga paska”)?
8. **Wejście z Dziś:** karta „Poranek” zostaje na Dziś jak dziś, a plansza to dodatkowe wejście z powiadomienia i przycisk „Otwórz check-in poranny” na karcie? Czy karta ma się chować po zapisie poranka?

## 6. Scenariusze do sprawdzenia (po implementacji)

1. Poprawny zapis (waga + sen + gotowość): komunikat, wartości w `weight_log` i `morning_readiness`, powrót na Dziś.
2. Pusty ekran: „Zapisz poranek” nieaktywny z powodem; „Pomiń dziś” zamyka bez zapisu.
3. Błędna waga (np. 20 albo 400 kg, przecinek/kropka): komunikat z nazwą pola, nic nie zapisane.
4. Brak snu (tylko waga + gotowość): zapis częściowy zamierzony, sen bez zmiany.
5. Zapis częściowy (wymuszony błąd jednego kroku): ekran zostaje, „Zapisano: … NIE zapisano: …”, ponowienie.
6. Brak zgody na powiadomienia: prośba w kontekście, odmowa = komunikat, wejście ręczne działa.
7. Powiadomienie przy zablokowanym telefonie: treść wg decyzji 2, stuknięcie po odblokowaniu otwiera planszę (nie zgubione przy `CLEAR_TOP`).
8. Drugi check-in tego samego dnia: wartości dziś, aktualizacja, brak duplikatu wpisu wagi.
9. Wejście z powiadomienia, gdy aplikacja jest w tle / zabita (vivo): trasa dociera, plansza się otwiera.
10. Stary układ (flaga wyłączona) bez zmian.

Test na telefonie: waga NIE jest zapisywana w testach (decyzja 120); zapis snu/gotowości tylko po osobnej zgodzie z planem.
