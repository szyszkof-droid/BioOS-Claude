# Weryfikacja Etapu 21 (`61d794f` + `b1a1e30`): ochrona przed nierealną wagą sztuki, naprawa wagi z USDA, założenie kulinarne w Kuchni

**Data:** 19.12.2026
**Gałąź:** `work/phase21-kitchen-piece-weight-guard`. Autor oddał `61d794f` (oparty na `main` `075a1b4`). Na gałęzi jest też moja poprawka testu `b1a1e30`, dodana za zgodą użytkownika.

**Werdykt:**
- Pierwsza bramka znalazła 1 nowy czerwony test, tylko w wariancie gpt. Przyczyną była zamierzona zmiana zachowania. Test poprawiłem (`b1a1e30`), a druga bramka jest w 100% zgodna z `main`.
- Scalone do `main` jako `722bdbd` i wypchnięte.
- Build z `main` jest zainstalowany na vivo bez czyszczenia danych; rewizja potwierdzona sumą.
- Na telefonie „2 banany” w Kuchni daje **236 g** (2 × 118 g z USDA), a nie 4 g.
  - W „Więcej” widać „Waga 1 szt.: 118 g (USDA)”.
  - Uszkodzona waga 2 g przy „Banan, surowy” naprawiła się sama na **118 g**.

## Co zmienia `61d794f`

1. **`AssumedCulinaryMeasures`:**
   - każde założenie kulinarne ma teraz dolną granicę wiarygodności `minPlausibleG`: jajko 20 g, banan 30 g, jabłko 30 g, pomidor 8 g, marchew 8 g, cebula 15 g i inne;
   - nowe funkcje: `implausiblePieceWeightError` (komunikat „… wygląda na pomyłkę — wpisz wagę jednej sztuki w gramach (np. ok. 120 g), nie liczbę sztuk”) i `isImplausibleStoredPieceWeight`;
   - jajko przepiórcze (`przepior`, `quail`) nie dostaje założenia 55 g.
2. **Odczyt wagi sztuki:**
   - zapisana waga, która wygląda na pomyłkę, jest pomijana i zastępowana założeniem kulinarnym w miejscach: `DefaultKitchenToolExecutor.gramsOf` (z notatką „Zapisana waga 1 szt. (… g) wyglądała na pomyłkę — przyjęto: …”), `AmountInput`, `DietaVoiceMatcher.resolveGramsText`, `StrictIngredientMatcher`;
   - w trybie lokalnym (`localOnly`), gdy produkt nie ma wagi sztuki, Kuchnia przyjmuje założenie kulinarne z „!” zamiast pytać.
3. **Zapis wagi sztuki:**
   - nierealną wagę odrzucają `ProductRepository.save`, `ProductRepository.setPieceWeight`, narzędzie `SetPieceWeight` i pole odpowiedzi na pytanie o wagę sztuki (`KitchenChatController.answerPieceWeight`);
   - małe produkty bez założenia (np. czosnek 3 g, jajko przepiórcze 10 g) zostają dozwolone.
4. **Naprawa istniejących rekordów:**
   - `ProductRepository.adoptCatalog` przy istniejącym rekordzie referencyjnym (`refreshReferenceMeasures`) uzupełnia brakującą wagę sztuki albo zastępuje nierealną wagą z katalogu, np. 2 g na 118 g, oraz uzupełnia brakujące miary domowe;
   - poprawna własna waga użytkownika zostaje;
   - `StarterImport` również nie zachowuje nierealnej wagi.
5. **UI Kuchni** (`NewKitchenBody`): w rozwinięciu pozycji jest nowa linia „Waga 1 szt.: X g (USDA | zapisana)”.
6. **Testy:** nowy `Phase21KitchenPieceWeightGuardTest` (8 testów).

## Bramka 1: czysta kopia `61d794f`, `--rerun-tasks`

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | **2825 uruchomionych / 2807 zaliczonych / 0 nieudanych / 18 pominiętych**, BUILD SUCCESSFUL |
| `Phase21KitchenPieceWeightGuardTest` / `KitchenToolExecutorTest` / `ProductRepositoryTest` / `StarterImportTest` | 8/8, 34/34, 12/12, 5/5 |
| `PolishDiacriticsTest` / `AndroidRegexSafetyTest` | 2/2, 4/4 |
| `testGptUnitTest`, **pełny** | 2833 testy, **377 nieudanych** |
| `testGptUnitTest`, pełny na `main` `075a1b4` (porównanie) | 2825 testów, 376 nieudanych (znane błędy środowiska Robolectric w wariancie gpt: „LAUNCHER”, „WorkManager is not initialized”) |
| Różnica zbiorów | **+1 tylko na gałęzi:** `KitchenChatControllerTest` „waga sztuki - pole liczbowe, zla wartosc zostawia pytanie, dobra zapisuje wage i dodaje 2 sztuki”; 0 tylko na `main` |
| `testGptUnitTest`, celowane (`GptCatalogTest` + 6 klas z polecenia) | 66/66 (`GptCatalogTest` 1/1) |
| `assembleGpt` | BUILD SUCCESSFUL |

### Diagnoza nowego błędu

- Błąd: `java.util.NoSuchElementException: List is empty.` w `KitchenChatControllerTest.kt:94` (`c.state.value.questions.single()`).
- **Przyczyna:**
  - w buildzie gpt wpisany tekst, który wygląda na listę składników, idzie lokalnym dyktowaniem bez AI (`KitchenBrain.kt:222`, `BUILD_TYPE == "gpt" && isDictation(...)`), czyli z `localOnly = true`;
  - od Etapu 21 tryb lokalny przyjmuje dla jajek bez zapisanej wagi założenie 55 g/szt. („jajko M”), więc „2 jajka” trafia od razu do szkicu jako 110 g;
  - pytanie o wagę sztuki, którego oczekuje test, już się nie pojawia.
- W wariancie debug ten sam test przechodzi, bo idzie ścieżką AI (atrapa LLM, `localOnly = false`), gdzie pytanie nadal jest.
- Wniosek: to skutek zamierzonej zmiany Etapu 21 (założenie w trybie offline), a nie usterka środowiska.

### Decyzja i poprawka `b1a1e30`

Zapytałem użytkownika. Wybrał „Popraw test i jedź dalej”.

W tym jednym teście jajka zastąpiłem produktem bez założenia kulinarnego: „Kiwi”, dodanym do fixture jako id 12. Test dalej sprawdza w obu wariantach:
- pytanie o wagę sztuki;
- zła wartość „abc” zostawia pytanie i daje błąd;
- „55” zapisuje wagę przy produkcie, a w szkicu jest 110 g.

Kod produkcyjny jest bez zmian. Przed commitem sama klasa przeszła w debug 27/27; w gpt test „waga sztuki” przechodzi, a 18 pozostałych błędów to te same, co na `main`.

## Bramka 2: czysta kopia `b1a1e30`, `--rerun-tasks`

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | **2825 / 2807 / 0 nieudanych / 18 pominiętych**, BUILD SUCCESSFUL |
| `Phase21KitchenPieceWeightGuardTest` / `KitchenChatControllerTest` / `KitchenToolExecutorTest` / `ProductRepositoryTest` / `StarterImportTest` | 8/8, 27/27, 34/34, 12/12, 5/5 |
| `PolishDiacriticsTest` / `AndroidRegexSafetyTest` | 2/2, 4/4 |
| `Phase20…` / `Phase19…` / `Phase17…` / `Phase16DietaVoiceLocalMatchTest` | 6/6, 3/3, 8/8, 8/8 |
| `RecipesFlowTests` / `SettingsNavigationTest` / `SquatHistoryTest` / `PickerTests` (debug) | 8/8, 9/9, 2/2, 4/4 |
| `testGptUnitTest`, **pełny** | 2833 testy, 376 nieudanych. **Zbiór identyczny z `main` `075a1b4`: 0 nowych, 0 brakujących** |
| `testGptUnitTest`, celowane | **66/66** (`GptCatalogTest` 1/1) |
| `assembleGpt` | BUILD SUCCESSFUL |

## Scalenie i instalacja

- Poprawkę `b1a1e30` wypchnąłem na gałąź: `61d794f..b1a1e30`.
- Na świeżym `origin/main` (`075a1b4`) wykonałem `git merge --no-ff b1a1e30`, co dało commit `722bdbd`. Drzewo jest identyczne z `b1a1e30`.
- Push: `075a1b4..722bdbd  HEAD -> main`.
- `assembleGpt` z `main`: APK 129 643 138 B, SHA-256 `3a87168bc3b1ad46c34ca78a3579a7bb7e127e70bf89461f3d310e9a9b81c509`.
- `adb install -r`, **bez czyszczenia danych**, potwierdzone przez „Continue installing”: `Success`, `lastUpdateTime=2026-12-19 23:26:29`.
  - `firstInstallTime` jest bez zmian (29.11.2026), więc dane aplikacji zostały.
- **SHA-256 `base.apk` na telefonie = APK z `main`** (`3a87168b…`).

## Test na vivo

### Przed dodaniem bananów: źródło „4 g”

Odczyt robiłem w Dieta → „Produkty i dania” → Produkty, z wyszukiwaniem „banan”.

- Nowy widok Produktów **nie pokazuje** na karcie „• sztuka X g”. Tak było tylko w starym `ProductsScreen`.
- Wagę sztuki odczytałem w formularzu „Edytuj” (pole „Waga jednej sztuki”) i zamknąłem go przyciskiem „Anuluj”, bez zapisu.

| Moment | „Banan, surowy” (USDA FoodData Central, „Bananas, raw”) | „Banan” (Open Food Facts, kod 2000000151182) |
|---|---|---|
| Stary build `075a1b4`, ok. 23:00 | **2 g** | puste |
| Nowy build `722bdbd`, po instalacji, przed Kuchnią | **2 g** | (nie sprawdzano ponownie) |

- **Źródło „4 g” jest potwierdzone:** 2 szt. × zapisana waga 2 g.
  - Na liście w Kuchni był szkic użytkownika „Nowy szkic · 19 gru, 22:04” z dwiema pozycjami „Banan, surowy · z mowy · **4 g** · USDA”, po 3,6 kcal.
  - Wartość 2 g jest fizycznie niemożliwa dla banana; najpewniej w pytaniu o wagę sztuki wpisano liczbę sztuk zamiast gramów.
- Nie da się ustalić, kto i kiedy zapisał 2 g: build gpt nie ma `run-as`, a stary UI nie pokazywał pochodzenia wagi.

### Kuchnia: „2 banany”

Test robiłem w nowej rozmowie („Nowy szkic · 19 gru, 23:28”): wpisałem „2 banany” i stuknąłem „Wyślij”.
- W buildzie gpt to lokalne dyktowanie, bez AI.
- Szkic użytkownika z 22:04 zostawiłem bez zmian.

| Sprawdzenie | Wynik |
|---|---|
| Odpowiedź | „Dodano 1 składnik (1 z bazy).” |
| Pozycja w szkicu | „Banan, surowy · **236 g** · USDA”, 210 kcal, B 2,6 · T 0,8 · W 53,9 (USDA 118 g × 2; nie 4 g) |
| „Więcej” na pozycji | „**Waga 1 szt.: 118 g (USDA)**”, plus „Zmień ilość (obecnie 236 g)” |

### Produkty po dodaniu: naprawa wagi

- „Banan, surowy” → „Edytuj” → pole „Waga jednej sztuki”: **118** (wcześniej 2). Formularz zamknąłem przyciskiem „Anuluj”.
- **Waga naprawiła się automatycznie.** Ścieżka w kodzie:
  1. `resolveShared` dopasowuje pozycję katalogu USDA;
  2. `adoptOnline` przekazuje ją do `adoptCatalog`;
  3. `refreshReferenceMeasures` zapisuje przy istniejącym rekordzie wagę 118 g z katalogu (`pieceWeightDefault`, stąd „(USDA)”).

### Przy okazji: kroki (Etap 20)

- Ekran Dziś pokazał 6 609 kroków, wobec 6 608 o 21:51.
- Krokomierz zgłosił prawdziwy krok i liczba wzrosła o 1, bez skoku.
- To częściowo zamyka punkt „pierwsze zdarzenie krokomierza” z raportu Etapu 20.

### Logi i dane

- Logcat (main, system, crash): 0× „AIza”; brak awarii i ANR BioOS; w 121 liniach procesu brak wyjątków i wpisów o sieci.
- **Posprzątane:** moją rozmowę testową „Nowy szkic · 19 gru, 23:28” usunąłem („Usuń rozmowę” → „Usuń rozmowę”).
- **Zostaje, bo to zamierzony skutek naprawy:** waga sztuki „Banan, surowy” = 118 g (USDA), zamiast 2 g.
- **Bez zmian:**
  - szkic użytkownika „Nowy szkic · 19 gru, 22:04”. Nadal ma 2 × „Banan, surowy” po **4 g**, bo gramy zapisane w szkicu nie przeliczają się wstecz. Do poprawy przez „Zmień ilość” albo do usunięcia, według decyzji użytkownika;
  - produkt „Jabłko” (USDA) z testu Etapu 19 nadal jest w bazie i czeka na decyzję użytkownika.
- Przy wyszukiwaniu wpisałem raz przez pomyłkę „bananbanan” (pole zachowało poprzedni tekst). Jedno stuknięcie trafiło w zakładkę „Moje dania”. Nic nie zostało zapisane ani zaznaczone.

## Uwagi

1. **Zmiana zachowania w buildzie gpt.**
   - Wpisane albo podyktowane w Kuchni „2 jajka”, „2 banany”, „2 pomidory” itd. dla produktu **bez** zapisanej wagi sztuki dostaje od razu założenie kulinarne z „!” (np. „Przyjęto: jajko M (55 g) (55 g/szt.) !”), zamiast pytania „Ile gramów waży jedna sztuka?”.
   - Założenie nie jest zapisywane przy produkcie, więc każde kolejne użycie znów korzysta z założenia.
   - To zamierzona zmiana Etapu 21; z jej powodu zmieniłem test w `b1a1e30`.
   - Drobiazg: tekst notatki dla jajka powtarza wagę: „jajko M (55 g) (55 g/szt.)”.
2. **Znalezisko z przeglądu kodu, niesprawdzone na telefonie.** Linia „Waga 1 szt.: X g (…)” w `NewKitchenBody` pokazuje wagę zapisaną przy produkcie bez sprawdzania, czy jest wiarygodna.
   - Gdy nierealna waga nie zostanie naprawiona (np. produkt własny OWN z 2 g; naprawa w `adoptCatalog` dotyczy tylko rekordów referencyjnych), pozycja zostanie policzona z założenia 120 g/szt.
   - Mimo to „Więcej” pokaże wtedy „Waga 1 szt.: 2 g (zapisana)”, czyli coś niezgodnego z gramaturą.

## NIE sprawdzono na telefonie

- **Dyktowanie głosem** „2 banany”: sprawdzone tylko wpisanie tekstu. W buildzie gpt oba wejścia idą tym samym lokalnym `applyDictation`; różni je tylko `allowBareNames`.
- **Tryb samolotowy:** test był lokalny (bez AI), ale z włączoną siecią.
- **Ścieżka z notatką „Zapisana waga 1 szt. (2 g) wyglądała na pomyłkę — przyjęto: …”:** na telefonie rekord naprawił się przy dopasowaniu, zanim policzono gramy, więc ta notatka się nie pojawiła. Sprawdzają ją tylko testy JVM.
- **Odrzucanie nierealnej wagi** przy zapisie (formularz produktu, pole „Ile gramów waży jedna sztuka?”, narzędzie `SetPieceWeight`): tylko testy JVM. Na telefonie nie zapisywałem celowo złych wag do bazy użytkownika.
- **Naprawa przez `StarterImport`** (ponowny import bazy startowej) oraz ścieżki `AmountInput` i `DietaVoiceMatcher` (Dieta → dyktowanie, „Zmień ilość” w sztukach): tylko testy JVM.
- **Inne produkty z założeniami** (jajko, pomidor, jabłko…) na telefonie: nie sprawdzano.
