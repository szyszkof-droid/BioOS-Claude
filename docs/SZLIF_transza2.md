# Szlif transzy 2 — co zostało niespójne (tylko lista, bez zmian w kodzie)

Źródła: kod (grep, odczyt plików) i ustalenia z testów na telefonie z poprzednich etapów. Pozycje oznaczone „[telefon?]” wynikają z kodu, a nie z oglądania ekranu w tej sesji. Skala: **wysiłek** S (< 1 h, 1 plik), M (kilka plików + testy), L (nowy układ/ekran). **Ryzyko**: n (tylko prezentacja), ś (dotyka logiki/stanu), w (dotyka zapisu danych).

## A. Szybkie, bezpieczne (S, ryzyko n) — jeden commit
1. **Opis dostępności FAB „Skan kodu” w Diecie** (`NewDietaScreen.kt:94`): „Skanuj kod kreskowy (otwiera Produkty ze skanerem)” — zbyt długi i techniczny; zostawić „Skanuj kod kreskowy”. Analogicznie „Szukaj produktu” (`:95`, dwa zdania) → „Szukaj produktu i dodaj do dziennika”.
2. **Numeracja zdjęć w „Do AI trafią”** (`AiSendPlan.photos`): numery to stałe `id` zdjęcia, nie kolejność na ekranie; po usunięciu zdjęcia 2 linia mówi „zdjęcie 1 i 3”, a na ekranie są dwie miniatury (1, 2). Poprawka: numerować według pozycji na ekranie (mapowanie id → indeks w `photos`), bez zmiany logiki wysyłki. Test na usunięciu środkowego zdjęcia.
3. **Etykieta „Ostatnie zdarzenie” przy przypomnieniu porannym**: po poprawce `lastStatus` brzmi „Ostatnie zdarzenie: Włączone, następne około …” — nazwa pola nie pasuje do tekstu stanu; rozdzielić na „Stan:” (włączone/wyłączone + termin) i „Ostatnie zdarzenie:” (odpalenie) albo zmienić etykietę na „Status”.
4. **Karta „Serie”: brak informacji „dziś w toku”** — decyzja 2h mówiła, że bieżący dzień nie jest oceniany, ale karta tego nie mówi; dopisać jedną linię pomocniczą pod nagłówkiem („Dziś w toku — liczą się dni do wczoraj”). Teksty `StreakTexts` bez zmian.
5. **Odstępy i teksty pomocnicze na planszach nowego układu**: ujednolicić `fontSize` pomocniczych (11/12/13 sp występują wymiennie: karta Treningu 11 sp, karta Serie 12 sp, Poranek 12–13 sp) do jednej skali tokenów; ujednolicić odstępy między kartami na Dziś (10 dp) a w Diecie/Produktach [telefon?].

## B. Średnie (M, ryzyko n lub ś)
6. **`TodayLogCard` w starym stylu Material** (`ui/nutrition/TodayLogCard.kt`, używana w Diecie nowego układu z 2c): jedyna większa karta na planszy Dieta, która nie używa `BioCard`/tokenów (inna czcionka rozmiarów, przyciski tekstowe zamiast `BioButton`/`BioChip`). Wymaga testów charakteryzujących (jak 2c0), bo ta sama karta jest w starym układzie; wersja nowa jako osobny composable z flagą. Ryzyko ś: potwierdzenie, edycja, usunięcie z cofnięciem — przyciski zapisu.
7. **Karty H9 i HRV w nowym „Dziś”** (`MorningHrvCard`, `H9Card`, `RemindersStatus` — Material3 `Card`): wewnątrz nowej planszy wyglądają inaczej niż reszta. Przejdą w transzy 3 (plansza „Dziś: pomiar HRV, Polar H9”), więc tu tylko odnotowane.
8. **Ustawienia** (sekcja „Przypomnienie poranne” w tokenach nowego UI nie jest, używa `MaterialTheme.typography`; reszta Ustawień to stary Material) — spójny wygląd wymaga osobnego etapu „Ustawienia” (L); w szlifie: tylko wyrównanie nagłówka sekcji do pozostałych.
9. **Edycja wpisu BEZ składników** (ręczne, szacunki AI, sprzed v35): nie ma edycji typu posiłku i godziny (znane ograniczenie z 118). Możliwa osobna, mała edycja samych metadanych (typ/godzina) bez składników — ryzyko w (zapis do dziennika), wymaga planu i zgody.
10. **Pamięć podekranów** w zakładkach Trening/Postępy: stuknięcie zakładki wraca do ostatniego podekranu (Dieta zawsze Dziennik — decyzja 125). Do decyzji, czy ujednolicić (zawsze pierwszy podekran) — dotyczy też trybu „powrót z powiadomienia GPS” (patrz KROK 0 transzy 3).
11. **Dolny pasek**: 5 zakładek w nowym układzie, 7 przewijanych w starym — OK; do sprawdzenia [telefon?] przesunięcie pozycji przy wąskich ekranach i dostępność etykiet.

## C. Duże (L, ryzyko ś/w) — osobne etapy, nie szlif
12. **„Przepis: przegląd składników”** (`RecipeFormScreen`, tryb ścisły) i dialogi `MadeDialog`, `AddPortionDialog`, wklejanie/link — nadal stary układ (decyzja 116/117); przebudowa formularza = nowy układ planszy + testy charakteryzujące.
13. **Stare moduły Diety** pod „Więcej” (jadłospis AI, zdjęcie + opis, `MealInputBlock` — „Dodaj wpisany posiłek” ZAWSZE wywołuje AI, brak ścieżki ręcznej) — funkcjonalna niespójność, nie wizualna.
14. **Plansze Historia i Odznaki** z projektu (poza 2h) — wymagają danych treningu/cardio/kroków, których nie ma (brak dziennych wyników i celu kroków).
15. **Check-in niedzielny („Tydzień”)** — w projekcie jest plansza `Checkin`; w kodzie stary ekran Check-in (poza poranną kartą z 2g). Osobny etap.

## D. Do sprawdzenia na telefonie przed szlifem [telefon?]
- Kontrast i rozmiar pomocniczych tekstów 11–12 sp na vivo X100 Ultra.
- Czy `Dialog` na vivo nadal ma przesunięte marginesy w pozostałych dialogach (edycja wpisu już ominięta renderowaniem wprost) — dotyczy `MadeDialog`, `AddPortionDialog`, wklejania.
- Rozmiar celów dotykowych (≥ 48 dp) w starych kartach wewnątrz nowych plansz (HRV, H9, `TodayLogCard`).

## Proponowana kolejność
Commit 1: pozycje 1–5 (S, n). Commit 2: 6 (osobno, z testami charakteryzującymi). Potem decyzje użytkownika w sprawach 9 i 10. Pozycje 7, 8, 12–15 wchodzą w transzę 3 lub w osobne etapy.
