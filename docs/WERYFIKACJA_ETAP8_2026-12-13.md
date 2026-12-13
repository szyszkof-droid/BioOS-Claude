# Weryfikacja Etapu 8: „Wiele z foto”, jakość OFF, BioLog Vision (`bbfb2ae`)

**Gałąź:** `origin/work/phase8-multiphoto-off-polish` @ `bbfb2ae`, rodzic `a50199a` (= `main`).

**Kiedy:** 13.12.2026.

## Werdykt

**Bramka zielona (0 nieudanych), a kontrola na vivo przeszła.** Gałąź scalona do `main` przez przewinięcie: `origin/main` przeszło z `a50199a` na **`bbfb2ae`**. Na vivo został APK z `main` („Rewizja kodu: bbfb2ae”).

Uwagi niżej są niekrytyczne.

## Bramka (czysta kopia `bbfb2ae`, po `./gradlew --stop`, z `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest --tests …Phase8MultiPhotoAndOffTest` | 5 / 5 / 0 |
| `testDebugUnitTest` z 5 klasami (`MultiProductPhotoTest` 5, `MultiProductPhotoServiceTest` 1, `OffParserTest` 5, `ProductPickerControllerTest` 11, `OnlineSearchTest` 14) | 36 / 36 / 0 |
| `testDebugUnitTest` (całość) | **2725 / 2707 / 0 / 18**, w tym `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `testGptUnitTest --tests …GptCatalogTest` (test leży w zestawie `testGpt`, nie w `testDebugUnitTest`) | 1 / 1 / 0 |
| `assembleGptDebug` | takiego zadania nie ma (`gpt` to typ buildu, nie flavor), więc zbudowano odpowiednik `assembleGpt`: OK |

## Telefon (APK z `bbfb2ae`, zainstalowany 15:43:29; zdjęcie z galerii z 14:25:57, ponownie wysłane do Gemini)

| Punkt | Wynik |
|---|---|
| Wejście Dziennik → „Dodaj do śniadania” → „Wiele z foto” | ✓ nagłówek „Dodaj · Śniadanie”; po analizie posiłek „✓ Śniadanie” zaznaczony domyślnie |
| `BioLog` | ✓ `AI/gemini-vision model=gemini-3.1-flash-lite zdjecia=1 czas=1651ms finish=STOP tokeny(wejscie/wyjscie/myslenie/razem)=1475/336/null/1811 dlugosc=946` (bez klucza); cała ścieżka od wyboru zdjęcia do listy ok. 5,5 s |
| Śmietana 18% | ✓ MATCHED „Śmietana 18% (Piątnica)” z adnotacją „dopasowano po uproszczeniu „Śmietana 18% Piątnica”” |
| Ser Złoty Mazur | ✓ „Wybierz wariant (1)” z kandydatem „Ser złoty mazur (Mlekpol) (347 kcal)” zamiast pustego UNKNOWN |
| Pole nazwy | ✓ pełna szerokość, zawijane, przycisk „×” („Wyczyść nazwę”) |
| Pole ilości | ✓ etykieta „Gramy”, po ustawieniu kursora podpowiedź „wymagane”; pełna szerokość |
| Chip wagi | ✓ „! Opakowanie: 330 g (odczyt AI — sprawdź)” (bursztynowy). Działania przy `grams_confidence=low` nie dało się zaobserwować: żadna pozycja nie miała niskiej pewności, Skyr nie ma chipa |
| Niespójny rekord OFF | ✓ świeży wynik z internetu „Ser złoty mazur (Mlekpol) · 347 kcal/100 g · internet (Open Food Facts) · do potwierdzenia ! · ⚠ dane niespójne w OFF”; duplikat z zapisaną kopią scalony do jednej pozycji. Spójny wariant „Złoty mazur (Mlekpol)” (W 0 g) jest bez ostrzeżenia, słusznie |
| „Wybierz z katalogu” | ✓ wyszukiwarka z wpisaną frazą z karty („Ser Złoty Mazur w plastrach Mlekpol”) |
| „Usuń” | ✓ pasek „Usunięto „Kawa Nescafe Crema”.” z „Cofnij”; „Cofnij” przywraca kartę (5 → 6) |
| Suma po zapisie | ✓ baner „Dodano do dziennika (5 poz., +413 kcal)” = nagłówek dnia „SPOŻYTO 413” |
| Siła → Historia sesji (0) | ✓ karta „Brak zapisanych sesji.” |

## Uwagi (niekrytyczne)

1. **P2 · Jogurt nie dopasowuje się automatycznie.** Dwa prawie identyczne warianty Carrefour Extra (62 i 62,2 kcal) dają „Wybierz wariant (2)” zamiast automatycznego dopasowania jak przed Etapem 8. Propozycja: przy wariantach różniących się o mniej niż ~2% kcal wybierać pierwszy i pokazywać „inny wariant”.
2. **P2 · Szum wśród kandydatów.** Nescafé ma 5 kandydatów, w tym „Kakao Creme (Kaufland)” i kremy orzechowe (dopasowanie „Crema” ↔ „Creme/Krem”).
3. **P2 · Gramatura jogurtu nadal 330 g.** AI podaje 330 g (na wieczku 250 g); teraz z opisem „odczyt AI — sprawdź”, więc ryzyko jest jawne.
4. **P2 · Brak wstecznej kontroli spójności.** Rekord „Ser złoty mazur (Mlekpol)” zapisany w „Twoich produktach” przed Etapem 8 (W 17 g, niespójny) nie ma ostrzeżenia. Propozycja: liczyć kontrolę spójności także dla zapisanych produktów źródła OFF.
5. **P3 · Pasek „Usunięto … Cofnij” poza ekranem.** Pojawia się na górze listy, przy podsumowaniu; przy usuwaniu karty z dołu jest niewidoczny.
6. **P3 · Rozbieżna suma w oknie usuwania.** Okno usuwania wpisu w dzienniku nadal pokazuje sumę zaokrągloną („414 → 321”) przy nagłówku 413.

## Stan końcowy

- `main` = `bbfb2ae`. APK z czystego `main` (`assembleGpt` 16:03) zainstalowany 16:03:46; „Rewizja kodu: bbfb2ae”, „Data kompilacji: 2026-12-13 16:02”.
- Wpisy testowe (5) usunięte, dziennik 13.12 pusty, tryb diety prosty (jak przed testem).
- Zdjęcie wysłano do Gemini raz (1811 tokenów). Raz wykonano zapytanie do OFF po nazwie („złoty mazur”, „ser złoty mazur”).

## NIE sprawdzono na telefonie

- Chipa wagi przy `grams_confidence=low` (nie wystąpił).
- Robienia nowego zdjęcia (zgodnie z poleceniem użyto galerii).
- „Użyj w Kuchni”.
