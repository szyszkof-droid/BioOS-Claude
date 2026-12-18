# Weryfikacja Etapu 17 (`358e3c8`): przestronny pasek „Szukaj produktu” i dyktowanie wielu produktów

**Data:** 18.12.2026
**Gałąź:** `work/phase17-picker-layout-and-multi-voice`, commit `358e3c8` (oparty na `main` `3ed81c0`)
**Werdykt:**
- Pierwsza bramka była czerwona: 1 test UI nie był dostosowany do zwijanych chipów.
- Za zgodą użytkownika poprawiłem sam test w osobnym commicie `cde239b`. Po poprawce bramka jest zielona.
- Scalone do `main` jako `93833ab` i wypchnięte. Build z `main` jest zainstalowany na vivo V2366GA.
- Oba punkty z polecenia działają na telefonie, także w trybie samolotowym.
- Jest jedno nowe znalezisko: podyktowanie samej marki („piątnica”) dodaje konkretny produkt bez pytania. Szczegóły w sekcji „Znalezisko”.

## Bramka

### 1. Pierwszy przebieg: czysta kopia `358e3c8`, `--rerun-tasks`

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | 2805 uruchomionych / 2786 zaliczonych / **1 nieudany** / 18 pominiętych |
| └ nieudany | `PickerTests.usuwanieJednegoChipsaPrzyWieluProduktachZIdZeroUsuwaTylkoTenJeden`: „Expected exactly '1' node but could not find any node that satisfies: (Text … contains 'Chleb wiejski (Mister) ×')” |
| `PickerTests` uruchomiony osobno | 3/4: ten sam test, ten sam błąd, czyli błąd jest powtarzalny |
| `Phase17PickerAndMultiVoiceTest` | 5/5 |
| `Phase16DietaVoiceLocalMatchTest` | 8/8 |
| `PolishDiacriticsTest` | 2/2 |
| `AndroidRegexSafetyTest` | 4/4 |
| `GptCatalogTest` (`testGptUnitTest`, leży w `app/src/testGpt/`) | 1/1 |
| `assembleGpt` (bez lintVital) | BUILD SUCCESSFUL |

**Przyczyna.** Etap 17 domyślnie zwija chipy wybranych produktów (`showSelectedChips = false`), żeby lista wyników miała więcej miejsca. Chipy rozwija stuknięcie w „Wybrano (N)” (`testTag` `picker_selected_toggle`). Test szukał chipa bez rozwijania listy. Logika aplikacji jest poprawna, nieaktualny był test.

**Poprawka (`cde239b`, tylko `PickerTests.kt`).** Za zgodą użytkownika test:
1. sprawdza, że chipy są domyślnie schowane (nowa asercja);
2. stuka „Wybrano (N)”;
3. dalej sprawdza to samo co wcześniej.

Żadna asercja nie jest osłabiona. Diff jest też w `phase17_pickertests_fix.diff` w folderze roboczym.

Uwaga: w wariancie gpt wszystkie 4 testy `PickerTests` padają z błędem „Unable to resolve activity … LAUNCHER”. To znany błąd środowiska Robolectric w gpt, który jest też na `main`. Tego testu nie było na liście z polecenia; uruchomiłem go dodatkowo.

### 2. Drugi przebieg: czysta kopia `cde239b`, `--rerun-tasks`

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość, 1. przebieg | 2805 / 2786 / **1** / 18: `RecipesFlowTests.blednaGramaturaNieZapisujePrzepisuAPrzecinekZachowujeUlamek`, `IndexOutOfBoundsException: Index 11, size 11` w `LazyList` (mierzenie w Compose) |
| `RecipesFlowTests` osobno, 5 razy | 8/8 za każdym razem |
| `testDebugUnitTest`, całość, **2. świeży przebieg** | **2805 / 2787 / 0 / 18**, BUILD SUCCESSFUL |
| └ `Phase17PickerAndMultiVoiceTest` / `Phase16…` / `PolishDiacriticsTest` / `AndroidRegexSafetyTest` / `PickerTests` / `RecipesFlowTests` / `SettingsNavigationTest` | 5/5, 8/8, 2/2, 4/4, 4/4, 8/8, 9/9 |
| `testGptUnitTest`, celowane: `GptCatalogTest`, Phase17, Phase16, PolishDiacritics, AndroidRegexSafety | 20/20 (`GptCatalogTest` 1/1) |
| `assembleGpt` | BUILD SUCCESSFUL |

`RecipesFlowTests` jest niestabilny i nie jest to regresja Etapu 17. Ten test obejmuje formularz przepisu (`RecipeFormScreen`), a Etap 17 nie zmienia ani tego ekranu, ani testu. Pasek wyboru produktu w tym teście się nie otwiera. W pierwszym pełnym przebiegu na `358e3c8` test przeszedł, osobno przeszedł 5 razy na 5, a drugi pełny przebieg jest zielony.

## Scalenie i instalacja

- Na świeżym `origin/main` (`3ed81c0`) wykonałem `git merge --no-ff cde239b`, co dało commit `93833ab`. Drzewo jest identyczne z `cde239b` (`git diff --quiet`).
- Push: `3ed81c0..93833ab  HEAD -> main`.
- Gałąź `work/phase17-…` na origin została bez zmian (`358e3c8`). Poprawka testu jest w `main` przez scalenie.
- `assembleGpt` z `main` `93833ab`: APK 129 610 370 B.
- Instalacja przez `adb install -r`, potwierdzona przyciskiem „Continue installing”: `Success`, `lastUpdateTime=2026-12-18 17:31:26`.
- **Rewizja potwierdzona sumą:** SHA-256 `base.apk` na telefonie i APK z `main` są równe `b9bf2f544e521570d0d4859f04716227df8fa8a2ef39774f808593e523e49a8f`.

## Test na vivo

Frazy były odtwarzane głosem syntetycznym z komputera (Microsoft Paulina), przez systemowe rozpoznawanie mowy Google.

### (1) „Szukaj produktu” z otwartą klawiaturą i 2 wybranymi produktami

Stan testu był taki jak na telefonie przed instalacją: wpis „jablko”, wybrane „Jabłko” i „Jabłko (Carrefour)”, klawiatura otwarta.

| | Stary build (`main` `3ed81c0`) | Nowy build (`main` `93833ab`) |
|---|---|---|
| Wysokość listy wyników przy otwartej klawiaturze | **156 px** (y 660–816): ok. 1 wynik | **522 px** (y 822–1344): ok. 3,5 wyniku, czyli ok. 3,3 razy więcej |
| Co zajmuje miejsce | nagłówek paska z X i „Sprawdź w OFF”, pole na dole, wskazówka 3 linie, „Wybrano (2)” z rozwiniętymi chipami | pole z mikrofonem na górze, jedna linia akcji (Nowy, Szacunek AI, Sprawdź w OFF), lista, zwinięty pasek „Wybrano (2) ˄” z „Podaj ilości (2) →” |
| Przewinięcie listy | – | klawiatura się chowa (`mInputShown` `true` → `false`), wpis zostaje, lista rośnie do 1374 px |
| „Wybrano (2)” | – | stuknięcie rozwija chipy („Jabłko (Carrefour) ×”, „Jabłko ×”), drugie je zwija |

Chowanie klawiatury przy przewijaniu zadziałało dwa razy, w dwóch osobnych próbach.

### (2a) Mikrofon w „Szukaj produktu”: „serek wiejski piątnica i banan”

| Próba | Wynik |
|---|---|
| Sieć włączona (Wi-Fi i LTE) | „Dodano głosem z lokalnej bazy: 2.”; Wybrano (2) → (4); nowe chipy „Serek wiejski (Piątnica) ×” i „Banan, surowy ×”; pole wyszukiwania wyczyszczone |
| **Tryb samolotowy** (`airplane_mode_on=1`, 0 sieci) | ten sam wynik: „Dodano głosem z lokalnej bazy: 2.”, „Serek wiejski (Piątnica)” i „Banan, surowy”. Rozpoznanie mowy też działało offline. |

Uwaga o rozpoznawaniu offline przy głosie syntetycznym:
- 2 próby dały „Nie rozumiem” (głos zaczynał mówić, zanim mikrofon był gotowy);
- 2 razy rozpoznało „piątnica iwana” zamiast „piątnica i banan”. Wtedy aplikacja niczego nie dodała, tylko wpisała frazę do pola z wynikami. To poprawne zachowanie przy braku pewnego dopasowania;
- gdy mowa ruszała po otwarciu okna nasłuchu, wynik był poprawny.

### (2b) „Dodaj głosem” w Diecie: „serek wiejski piątnica i banan”, w trybie samolotowym

Okno „Posiłek podyktowany głosem” od razu pokazuje 2 karty, bez AI:
- „Z BAZY · POLSKA BAZA OFF”: **Serek wiejski (Piątnica)**, „Zamiast: serek wiejski piątnica”, 100 g, 97 kcal · B 11 g · W 2 g · T 5 g;
- „Z BAZY · USDA FOODDATA CENTRAL”: **Banan, surowy**, „Zamiast: banan”, 100 g, 89 kcal · B 1 g · W 23 g · T 0 g;
- przycisk **„Dodaj z bazy do dziennika (186 kcal)”**.

### Logcat i stan telefonu

- **Logcat:** obejmuje cały test (17:31:37–17:43).
  - Proces BioOS (PID 22202, bez restartu przez cały test) nie zapisał żadnej linii; build gpt na tej ścieżce nie loguje. Dlatego logcat **nie dowodzi** braku wywołań AI i sieci.
  - Dowodem pracy bez sieci jest test w trybie samolotowym, a w kodzie ścieżka `matchDictatedProducts` → `DietaVoiceMatcher.matchAll` nie wywołuje `searchOnline` ani `estimateAi`.
  - Brak awarii i ANR BioOS w dziennikach main, system i crash. „AIza” występuje 0 razy.
- **Dane:**
  - Okno Diety zamknąłem przyciskiem „Zamknij”, bez zapisu.
  - Dziennik bez zmian (Spożyto 285 kcal przed testem i po nim).
  - Produkty dodane głosem w wyszukiwarce usunąłem z wybranych. Do bazy produktów nic nie trafiło (`adoptOnPick=false`).
- **Tryb samolotowy:** włączony ok. 17:35–17:43, potem wyłączony. Wi-Fi i LTE wróciły (`WIFI CONNECTED`, `MOBILE[LTE] CONNECTED`). W trakcie wyskoczył systemowy arkusz vivo „全球上网服务” (brak sieci); zamknąłem go przyciskiem „Dismiss”.
- **Stan na koniec:** BioOS na „Szukaj produktu” z wpisem „jablko” i wybranymi „Jabłko (Carrefour)” i „Jabłko”, czyli tak jak przed instalacją. Ten wybór jest trzymany tylko w pamięci (`BatchLogDraftStore`), instalacja go wyczyściła, więc odtworzyłem go ręcznie.

## Znalezisko: sama marka dodaje konkretny produkt (do decyzji)

Podyktowanie „**piątnica oraz banan**” w wyszukiwarce, w trybie samolotowym, dodało do wybranych „**Śmietana 18% (Piątnica)**” i „Banan, surowy”. Nie było pytania „Który produkt marki Piątnica?”. Wcześniej zdarzyło się to też raz przypadkiem, gdy rozpoznawanie ucięło początek frazy.

- Zasada z decyzji 32 („sama marka → pytanie”) i „nic nie jest podmieniane bez wyboru” nie jest tu zachowana.
- Logika dopasowania (`DietaVoiceMatcher.matchAll`) pochodzi z Etapu 16, więc w Diecie fraza „piątnica” prawdopodobnie też da kartę „Z bazy · Śmietana 18%”. Tego nie sprawdzałem na telefonie.
- Etap 17 sprawia, że w wyszukiwarce produkt trafia od razu do wybranych.
- Do dziennika nic nie idzie bez „Podaj ilości” i zapisu, a chip jest widoczny po rozwinięciu „Wybrano (N)”.
- Nie poprawiałem tego. To do Twojej decyzji.

Drobna uwaga (od Etapu 5, nie z Etapu 17): okno „Odrzucić wybrane produkty?” ma tekst „Masz 4 wybranych produktów…”. To forma osobowa i błędna odmiana dla 2–4.

## NIE sprawdzono na telefonie

- **Zapis do dziennika:** nie klikałem „Podaj ilości” ani „Dodaj z bazy do dziennika”, żeby nie dodawać wpisów.
- **Prawdziwy głos użytkownika:** tylko głos syntetyczny z głośnika komputera.
- **Fraza z ilościami** („200 g serka i 2 banany”), **nazwy z „z/ze”** („owsianka z bananem i miodem”) i **ułamki** („2 i pół jajka”): sprawdzone tylko testami JVM (`Phase17PickerAndMultiVoiceTest`).
- **Frazy niejednoznaczne** w wyszukiwarce („Dodano głosem z bazy: N · wybierz pozostałe poniżej.”) i **wykluczenia z Profilu** przy dyktowaniu: tylko testy JVM.
- **Mikrofon w pasku bez listy wybranych** (np. „Zmień produkt” w Kuchni, przepisie i daniu, tryb „Podyktuj nazwę produktu”): nie sprawdzałem.
- **Brak wywołań AI i sieci przy włączonej sieci** potwierdza tylko kod i wynik identyczny z trybem samolotowym. Logcat tego nie pokazuje, bo proces nie loguje.
