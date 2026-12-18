# Weryfikacja Etapu 19 (`d93fc10`): „Ostatnio używane” w pustej wyszukiwarce Diety

**Data:** 18.12.2026
**Gałąź:** `work/phase19-picker-recent-products`, commit `d93fc10` (na Etapie 18 `c09b99f`, ten na `main` `93833ab`)
**Werdykt:**
- **Bramka czerwona, NIE scalono.** Testy samego Etapu 19 są zielone.
- Pada wyłącznie tych samych 4 stałych błędów z Etapu 18, których ta gałąź nie poprawia.
- Decyzja użytkownika: stop, raport dla autora.
- `main` zostaje na `93833ab`. Na telefonie nic nie instalowano ani nie zmieniano.

## Co zmienia `d93fc10` (względem `c09b99f`)

1. `ProductPickerController.loadRecent`:
   - przy otwarciu paska wczytuje do 15 ostatnio używanych produktów (`catalog.usageForDictation()` + `catalog.all()`);
   - kolejność: od najnowszego, potem po liczbie użyć;
   - działa z filtrem wykluczeń z Profilu.
2. `ProductPickerBar`: przy polu krótszym niż 2 znaki i braku wyników wyświetla sekcję „Ostatnio używane” (`picker_recent_list`) z tymi samymi wierszami (`HitRow`, kliknięcie i „+”).
3. `BioOsApp.productCatalog` dostaje `usage = { UsageReader.read(dao) }`. To zmienia też kolejność wyników wyszukiwania w miejscach korzystających z `app.productCatalog` (`orderByUsage`).
4. `MainActivity`: trzy paski „Szukaj produktu” dostają wykluczenia z Profilu (`ProfileExclusions.of(profile)`).

## Bramka (czysta kopia `d93fc10`, `--rerun-tasks`)

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | 2811 uruchomionych / 2788 zaliczonych / **5 nieudanych** / 18 pominiętych, BUILD FAILED |
| `Phase19PickerRecentProductsTest` | **3/3** |
| `ProductPickerControllerTest` | **11/11** |
| `Phase17PickerAndMultiVoiceTest` | **5/8**: 3 nieudane, te same co w Etapie 18 |
| `Phase16DietaVoiceLocalMatchTest` | **7/8**: 1 nieudany, ten sam co w Etapie 18 |
| `PolishDiacriticsTest` / `AndroidRegexSafetyTest` | 2/2, 4/4 |
| `PickerTests` / `SettingsNavigationTest` / `SquatHistoryTest` | 4/4, 9/9, 2/2 |
| `RecipesFlowTests` | 7/8 w pełnym przebiegu: `zakladkiPrzepisyIGotujZListy`, „Condition still not satisfied after 5000 ms” (linia 64). **Osobno 8/8 trzy razy**, czyli niestabilność pod obciążeniem; Etap 19 nie dotyka przepisów |
| `testGptUnitTest`, celowane (`GptCatalogTest`, Phase19, ProductPickerControllerTest, Phase17, Phase16, AndroidRegexSafety, PolishDiacritics) | 33/37: te same 4 błędy Etapu 18; `GptCatalogTest` **1/1** |
| `assembleGpt` (bez lintVital) | BUILD SUCCESSFUL |

## Błędy blokujące (z Etapu 18, bez zmian)

Diagnoza jest w `WERYFIKACJA_ETAP18_2026-12-18.md`. `DietaVoiceMatcher.kt` w `d93fc10` jest identyczny jak w `c09b99f`.
1. `splitInlineQuantities` rozcina „zupa babci krysi 300 g” na „zupa babci krysi” i „300 g”: alternatywa „sama liczba” w `inlineAmount` łapie „300” przed jednostką „g”. Padają `Phase17…splitInlineQuantities nie rozrywa procentow ani gramatury na koncu` i `Phase16…nieznane danie domowe nie dostaje falszywego dopasowania i nie wola sieci`.
2. „…i wypiłem 150 ml corona extra” daje 3 pozycje: czasownik jest usuwany dopiero po `splitInlineQuantities`, a `leadingVoiceVerb` wymaga spacji po czasowniku. Pada `Phase17…dyktowanie mieszane z iloscia i bez ilosci rozbija i przelicza poprawnie`.
3. „banan” z OFF [„Banan BIO”, „Banan suszony”] i bazą referencyjną [„Banan”] daje „Banan suszony” (346 kcal): `Pick.One` z OFF kończy funkcję przed bazą referencyjną. Pada `Phase17…remis w OFF nie blokuje jednoznacznego trafienia z bazy referencyjnej i respektuje twoje domyslne`.

## NIE sprawdzono na telefonie

- **„Ostatnio używane” w Dieta → Szukaj** przy pustym polu: czy lista pojawia się od razu, czy działają „+” (dodanie do wybranych) i kliknięcie (karta produktu). Bramka nie przeszła, więc nie było instalacji.
- Kolejność i zawartość listy na prawdziwym dzienniku. Według kodu źródłem użyć (`UsageReader.read`) są:
  - tylko wpisy dziennika z zapisanymi składnikami (`ingredientsJson`, od Room v35);
  - korekty z wyborem produktu.

  Wpisy ręczne, szacunki AI i wpisy sprzed v35 się nie liczą. Lista bierze produkty z `catalog.all()`, czyli tabeli `products` bez produktów porcjowych. Przy dzienniku bez takich wpisów lista będzie pusta i sekcja się nie pokaże.
- Wpływ `usage` na kolejność wyników wyszukiwania i wykluczeń z Profilu w paskach „Szukaj produktu”.
- Cały Etap 18 (patrz raport Etapu 18).
