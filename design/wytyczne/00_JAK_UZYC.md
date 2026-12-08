# Zestaw dla Google Stitch — jak użyć

Cel: dopracować warstwę wizualną (UI/UX) natywnej aplikacji Android (Jetpack Compose, Material 3, tryb ciemny, jedna ręka, język polski). Stitch ma dostać **kierunek estetyczny + system projektowy + listę ekranów**, a wynik (HTML/CSS lub eksport do Figmy) wracamy do implementacji w Compose.

## 1. Co wkleić / wgrać (kolejność)
1. **Prompt główny**: wklej `STITCH_01_prompt_glowny.md` (angielski prompt + polskie teksty).
2. **System projektowy**: wklej lub wgraj `STITCH_02_system_projektowy.md` (kolory, typografia, promienie, odstępy, komponenty).
3. **Ekran bazowy (baseline)**: wgraj 1–2 zrzuty z `zrzuty_wybrane/`: najpierw `01_dzis_gora.png` (plansza „Dziś” — najważniejsza) i `13_atlas_panel_otwarty.png` (najświeższy stan nowego stylu). Poproś o **jeden** ekran, ustal kierunek, dopiero potem kolejne.
4. **Lista ekranów**: `STITCH_03_lista_ekranow.md` — podawaj po jednym ekranie z opisem stanów.
5. **Zasady treści i ograniczenia**: `STITCH_04_zasady_i_ograniczenia.md` (copy bezosobowe, markery „!”, brak wymyślonych liczb, implementowalność w Compose).

## 2. Co jest Twoje do zdecydowania przed wysłaniem
- Zrzuty w `zrzuty_wybrane/` to **prawdziwe dane osobowe** (waga, cele kcal, profil). Zakryj je albo zastąp danymi przykładowymi (projekt `../projekt_interfejsu/project/*.dc.html` ma już dane przykładowe, np. 71,4 kg, 1 240 z 2 100 kcal — można je wyrenderować w przeglądarce i zrobić zrzut jako bezpieczną alternatywę).
- Nie wgrywaj zrzutów z danymi zdrowotnymi do narzędzi, którym nie ufasz; prompt i tokeny są bezpieczne (bez danych osobowych).

## 3. Proces (jak w odpowiedzi Stitch)
1. **Design system + styl bazowy** — Stitch proponuje paletę/typografię/siatkę na podstawie tokenów; **zablokuj** kolory i Inter (są ustalone).
2. **Ekran bazowy**: „Dziś” (mobile-first, strefa kciuka). Akceptacja kierunku.
3. **Iteracje**: Dieta (dziennik) → Kuchnia (słucham + szkic) → Trening (plan dnia, seria) → Postępy → Ustawienia (największy dług wizualny).
4. Za każdym razem proś o **stany**: pusty / z danymi / błąd / brak danych („—”) / do potwierdzenia („!”) / trwa (nagrywanie, pomiar, GPS).
5. **Eksport**: HTML/CSS (lub Figma) + zrzuty. Wynik przynieś do rozmowy z Claude Code: zostanie przełożony na tokeny `BioTokens` i komponenty Compose małymi krokami (flaga „Nowy interfejs”, stary układ bez zmian).

## 4. Zawartość folderu
- `STITCH_01_prompt_glowny.md`, `STITCH_02_system_projektowy.md`, `STITCH_03_lista_ekranow.md`, `STITCH_04_zasady_i_ograniczenia.md`
- `zrzuty_wybrane/` — 13 zrzutów (dane osobowe! patrz wyżej)
- Projekt referencyjny (osobno w paczce): `../projekt_interfejsu/project/` — 32 plansze HTML z poprzedniej iteracji projektu (źródło układów i polskich tekstów).
