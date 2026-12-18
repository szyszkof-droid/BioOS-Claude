# Weryfikacja Etapu 18 (`c09b99f`): rozbijanie dyktowania bez przecinków i wspólny rozstrzygacz

**Data:** 18.12.2026
**Gałąź:** `work/phase18-voice-inline-split-and-shared-match`, commit `c09b99f` (oparty na `main` `93833ab`)
**Werdykt:**
- **Bramka czerwona, NIE scalono.** 4 stałe błędy pochodzą z nowego kodu w `DietaVoiceMatcher`.
- Decyzja użytkownika: stop, raport dla autora.
- `main` zostaje na `93833ab`. Na telefonie nic nie instalowano ani nie zmieniano.

## Co zmienia `c09b99f`

1. `BioOsApp.productCatalog` dostaje `shared = strictMatcher` i `defaultRef` („Moje domyślne” z `ChoiceMemory`). Wcześniej `resolveShared` dla tego katalogu zawsze zwracał `Unknown`. Zmiana dotyczy dyktowania w Diecie, mikrofonu w „Szukaj produktu” i innych miejsc korzystających z `app.productCatalog`. Czat Kuchni miał już ten rozstrzygacz przez `KitchenWiring`.
2. `DietaVoiceMatcher.splitInlineQuantities`: rozbija frazy bez przecinków przed kolejną ilością („banan dwa jajka i 100 ml mleka” daje 3 pozycje).
3. `DietaVoiceMatcher.matchOne` ma nową kolejność: Room → słownik (`resolveShared`, w tym „twoje domyślne”) → polska baza OFF → baza referencyjna → najlepsza lista kandydatów.

## Bramka (czysta kopia `c09b99f`, `--rerun-tasks`)

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | 2808 uruchomionych / 2785 zaliczonych / **5 nieudanych** / 18 pominiętych, BUILD FAILED |
| `Phase17PickerAndMultiVoiceTest` | **5/8**, 3 nieudane |
| `Phase16DietaVoiceLocalMatchTest` | **7/8**, 1 nieudany |
| `AndroidRegexSafetyTest` / `PolishDiacriticsTest` | 4/4, 2/2 |
| `PickerTests` / `RecipesFlowTests` / `SettingsNavigationTest` | 4/4, 8/8, 9/9 |
| `SquatHistoryTest` | 1/2 w pełnym przebiegu (`ComposeTimeoutException`); **osobno 2/2 i 2/2**, czyli znana niestabilność |
| `testGptUnitTest`, celowane (`GptCatalogTest`, Phase17, Phase16, AndroidRegexSafety, PolishDiacritics) | 19/23: te same 4 błędy Phase16/17; `GptCatalogTest` **1/1** |
| `assembleGpt` (bez lintVital) | BUILD SUCCESSFUL |

Phase16 przechodził 8/8 na `main` (bramka Etapu 17). Błędy pojawiły się więc w `c09b99f`. Trzy z czterech nieudanych testów to nowe testy dopisane w tym samym commicie, czyli kod nie spełnia własnych testów.

## Diagnoza 4 stałych błędów

### Błąd 1: `splitInlineQuantities` rozcina ilość na końcu frazy

- **Testy:**
  - `Phase17PickerAndMultiVoiceTest.splitInlineQuantities nie rozrywa procentow ani gramatury na koncu` (linia 239): `expected:<[zupa babci krysi 300 g]> but was:<[zupa babci krysi, 300 g]>`;
  - `Phase16DietaVoiceLocalMatchTest.nieznane danie domowe nie dostaje falszywego dopasowania i nie wola sieci` (linia 198): `expected:<1> but was:<2>`.
- **Przyczyna** (`DietaVoiceMatcher.kt`, linie 49–53): `inlineAmount` ma trzy alternatywy: liczba z jednostką, sama miara albo sama liczba z `(?![\p{L}\d%.,/])`.
  - Dla „ 300 g” pierwsza alternatywa („300 g”) nie przechodzi, bo po niej nie ma `\s+\p{L}` (koniec frazy).
  - Silnik wraca więc do trzeciej alternatywy: „300” jako samej liczby, po której jest spacja i litera „g”.
  - Jednostka zostaje uznana za początek nazwy nowego produktu.
- **Sprawdzone tym samym wyrażeniem w Javie:**

| Wejście | Wynik |
|---|---|
| „zupa babci krysi 300 g” | `[zupa babci krysi, 300 g]` (błąd) |
| „banan dwa jajka” | `[banan, dwa jajka]` (OK) |
| „banan 2 jajka 100 ml mleka” | `[banan, 2 jajka, 100 ml mleka]` (OK) |

- **Kierunek poprawki:** gałąź „sama liczba” nie może pasować, gdy po liczbie stoi jednostka. Przykładowo: ujemne wyprzedzenie `(?!\s*$inlineUnit(?![\p{L}\d]))` przy trzeciej alternatywie.

### Błąd 2: czasownik po „i” zostaje osobną pozycją

- **Test:** `Phase17PickerAndMultiVoiceTest.dyktowanie mieszane z iloscia i bez ilosci rozbija i przelicza poprawnie` (linia 124): dla „zjadłem 200 g serka wiejskiego piątnica i wypiłem 150 ml corona extra” `expected:<2> but was:<3>`.
- **Przyczyna:**
  1. `splitConjunctions` daje „200 g serka wiejskiego piątnica” i „wypiłem 150 ml corona extra”.
  2. `splitInlineQuantities` (linia 166) robi z drugiej części „wypiłem” i „150 ml corona extra”: przed ilością jest tekst z literami, więc zostaje pozycją.
  3. Usuwanie czasownika (linia 167) działa dopiero potem, a `leadingVoiceVerb` (linie 32–34) wymaga `\s+` po czasowniku. Samo „wypiłem” bez spacji nie pasuje i zostaje pozycją.
- Ten sam problem dotyczy „dodaj”, „zjadłem”, „wlej”, „weź” i innych czasowników po „i”/„oraz”.
- **Kierunek poprawki:** usuwać czasownik przed `splitInlineQuantities` albo pomijać fragment złożony wyłącznie z czasownika.

### Błąd 3: wynik z OFF kończy dopasowanie przed bazą referencyjną

- **Test:** `Phase17PickerAndMultiVoiceTest.remis w OFF nie blokuje jednoznacznego trafienia z bazy referencyjnej i respektuje twoje domyslne` (linia 250).
  - Dla „banan” przy OFF = [„Banan BIO” (A), „Banan suszony” (B)] i bazie referencyjnej = [„Banan”] oczekiwano referencyjnego „Banan”.
  - Wynik to **„Banan suszony” (OFF, 346 kcal)**.
- **Przyczyna** (linie 390–403): w kroku 3 `AutoPick.best` zwraca `Pick.One` dla OFF, a linia 397 robi wtedy od razu `return`. Krok 4, baza referencyjna (linia 406), nie jest sprawdzany.
- Test zakłada, że para z OFF to remis (`Pick.Ambiguous`), ale `AutoPick` wybiera jeden produkt, i to wariant suszony. Wybór „suszonego” zamiast „BIO” dla frazy bez stanu też jest do sprawdzenia (`Qualifiers.typical` / `VariantRank`).
- Na telefonie słownik w kroku 2 prawdopodobnie rozstrzygnie „banan” wcześniej, więc ten przypadek dotyczy fraz spoza słownika. Tego nie sprawdzano.
- **Kierunek poprawki:** decyzja projektowa autora. Albo OFF ma oddawać pierwszeństwo jednoznacznemu trafieniu referencyjnemu dla fraz bez marki, albo test ma inne założenie.

## Czego nie robiłem

- Nie poprawiałem kodu ani testów; decyzja użytkownika: raport dla autora.
- Nie scalałem, nie wypychałem `main` i nie instalowałem buildu. Telefon jest w stanie z Etapu 17 (`main` `93833ab`).
- Nie robiłem testu dyktowania „banan dwa jajka i 100 ml mleka” na telefonie, bo warunek „wszystko zielone” nie był spełniony.

## NIE sprawdzono na telefonie

- Cały Etap 18:
  - podział „banan dwa jajka i 100 ml mleka” na 3 pozycje;
  - dopasowanie „Banan” i „Jajko kurze”;
  - warianty mleka i „Moje domyślne”;
  - praca bez sieci i bez AI.
- Wpływ podpięcia `strictMatcher` i `defaultRef` do `app.productCatalog` na wyszukiwarkę i kolejność wyników w „Szukaj produktu” oraz w innych miejscach korzystających z tego katalogu.
