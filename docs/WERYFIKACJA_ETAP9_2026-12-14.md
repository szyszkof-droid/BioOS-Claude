# Weryfikacja Etapu 9: szlif Kuchni i Przepisów (`35cd969`)

**Gałąź:** `origin/work/phase9-kitchen-recipes-polish` @ `35cd969`, rodzic `188c45c` (= `main`). 1 commit, 32 pliki, bez zmian w Gradle/AGP, bez usuniętych testów.

**Kiedy:** 14.12.2026.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE scalone.** `35cd969` się nie kompiluje: jeden błąd jest w kodzie aplikacji, jeden w nowym teście. Po ich poprawieniu w kopii roboczej pada jeszcze 1 test.

**Na telefonie wszystkie punkty z listy przechodzą**, z kilkoma uwagami drobnymi. Sprawdzałem na APK z kopii roboczej (`35cd969` + 2 poprawki kompilacji), nie z gałęzi.

**Stan:**
- `main` zostaje na `188c45c`;
- na vivo przywrócony APK z `main` („Rewizja kodu: 188c45c”, kompilacja 2026-12-13 20:11, zainstalowany 09:40:32).

## Błędy (do poprawy przez Leada)

1. **Kompilacja aplikacji.**

   ```
   > Task :app:compileGptKotlin FAILED
   e: .../app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt:432:153 Unresolved reference 'Border'.
   ```

   W `BioTokens` nie ma `Border`; ramka nazywa się `Outline` (`BioTokens.kt:24`). Poprawka: `BioTokens.Border` → `BioTokens.Outline`.

2. **Kompilacja testów.**

   ```
   > Task :app:compileGptUnitTestKotlin FAILED
   e: .../Phase9KitchenRecipesPolishTest.kt:76:35 Unresolved reference 'SchemaOrg'.   (też 77, 78, 79)
   ```

   `cleanWpOf` jest w `object JsonLdRecipe` (`RecipeLink.kt`). Poprawka: `SchemaOrg.cleanWpOf` → `JsonLdRecipe.cleanWpOf` (4 miejsca).

3. **Nieaktualny test** (po 1 i 2: `testDebugUnitTest --rerun-tasks` = 2738 / 2719 / **1** / 18).

   ```
   RecipeProposalTest > prosba o przepis przelacza na prompt tworczy, wynik strukturalny, miary na gramy, wartosci z kodu FAILED
       java.lang.AssertionError at RecipeProposalTest.kt:126
   ```

   Linia 126 oczekuje `"2 łyżka miód (≈ 42 g)"`. Nowe `ProposalIngredient.inflectUnit` poprawnie daje „2 łyżki”. Poprawka: zmienić oczekiwanie na `"2 łyżki miód (≈ 42 g)"`. To zgodne z zamierzoną zmianą, a nie rozluźnienie asercji.

Wszystkie 3 poprawki (3 pliki, 6 linii) są w `phase9_compile_fix.diff` w folderze roboczym, poza repo.

## Bramka

**Na niezmienionym `35cd969`:** każdy krok kończy się `BUILD FAILED` na błędzie 1.

**Na kopii roboczej z 3 poprawkami (świeże przebiegi, `--rerun-tasks`):**

| Komenda | Wynik |
|---|---|
| `testGptUnitTest --tests` 6 wskazanych klas | **81 / 81 / 0**: `Phase9KitchenRecipesPolishTest` 10/10, `RecipeQuantityTest` 8/8, `RecipeLinkTest` 13/13, `ProductPickerControllerTest` 11/11, `LogEditServiceTest` 25/25, `SexTest` 14/14 |
| `testDebugUnitTest` (całość) | **2738 / 2720 / 0 / 18** (`RecipeProposalTest` 13/13) |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `assembleGpt` | OK (APK 09:00) |
| `testGptUnitTest` (całość) | 2746 / 2351 / 377 / 18 przy 2 poprawkach (bez poprawki 3): **376 z tych porażek jest też na `main`**, patrz niżej |

### `testGptUnitTest` w całości jest czerwony także na `main`

Punkt odniesienia `188c45c`, `testGptUnitTest --rerun-tasks`: **2736 / 2342 / 376 / 18**. Etap 9 (po poprawkach 1 i 2) dokłada dokładnie 1 porażkę, czyli `RecipeProposalTest` z punktu 3. Nic nie naprawia ani nie psuje poza nią.

Dotąd w wariancie `gpt` uruchamialiśmy tylko `GptCatalogTest`, dlatego tego nie było widać.

| Typ (376 na `main`) | Liczba | Przyczyna |
|---|---|---|
| Testy UI (Robolectric): `Unable to resolve activity … androidx.activity.ComponentActivity` | 258 | `ui-test-manifest` jest tylko `debugImplementation` (`app/build.gradle.kts:122`), a testy UI są wyłączone tylko dla `testReleaseUnitTest` (linia 136), nie dla `gpt` |
| `WorkManager is not initialized properly` | 28 | jak wyżej, konfiguracja testów wariantu `gpt` |
| Testy Kuchni (m.in. `KitchenChatControllerTest` 18, `KitchenBrainTest` 11, `ToolLoopAndSearchTest` 9, `BrandMergeTest` 8, `OnlineMissingTest` 7, `RecipeProposalTest` 6) | 90 | w `testDebugUnitTest` przechodzą. Przyczyny w wariancie `gpt` nie diagnozowałem (ma własne `src/gpt/assets` i `res`) |

**Wniosek:**
- Warunku „`testGptUnitTest` w 100% zielony” nie da się dziś spełnić niezależnie od Etapu 9.
- Do decyzji: albo bramka zostaje jak dotąd (`testDebugUnitTest` w całości + `GptCatalogTest` w wariancie `gpt`), albo osobny krok naprawi testy wariantu `gpt` (np. `ui-test-manifest` także dla `gpt` i wyłączenie testów UI lub ich konfiguracja).

## Telefon (APK `35cd969` + 2 poprawki kompilacji, zainstalowany 09:05:29)

| Punkt z listy | Wynik |
|---|---|
| Import z linku (mojegotowanie.pl, JSON-LD, „Udostępnij”) | ✓ 3,1 s, **„Dane ze znaczników przepisu na stronie (bez AI).”**; „of” usunięte („200 g ryż”); 1 szt. cebula **≈ 110 g** („założono średnia cebula (110 g/szt.)”); 2 szczypty soli **≈ 1 g**, od razu „Sól kuchenna” (bez margaryny Delma); 350 ml woda **≈ 350 g** („założona gęstość: woda (1 g/ml)”) |
| Import z tekstu (AI) | ✓ 5,7 s; `BioLog`: `AI/gemini cel=przepis … 682/498/null/1180`; 1 banan **≈ 120 g** („założono średni banan bez skórki”); 2 łyżki mleka → po wyborze „Mleko 2%” od razu **≈ 30,9 g** |
| Brak angielskich nazw | ✓ danie: „Banan, surowy 120 g”, „Sól kuchenna 0.5 g”; edycja wpisu dziennika: „Banan, surowy”, „Sól kuchenna”, „30,9 g”, „0,5 g”. „Bananas, raw” ani „Salt, table” nie występują |
| „Dodaj do szkicu” z propozycji AI | ✓ 6/6 pozycji, banan 120 g jest w szkicu; twaróg chudy w „! DO POTWIERDZENIA (1)” z 3 kandydatami. AI tym razem podało banana z wagą, więc ścieżki „składnik całkiem bez gramatury” na telefonie nie było (pokrywa ją test) |
| Pełnoekranowy pasek „Zmień produkt” | ✓ zajmuje cały ekran pod zakładkami. „ryż biały”: 19 wyników lokalnych (Twoje, polska baza, USDA) |
| „Sprawdź w OFF” | ✓ wyniki lokalne zostają na górze, a nowy wynik z internetu („Ryż biały długoziarnisty (Dobre Plony) · internet”) jest dopisany na końcu |
| „Zatwierdź pewne” czyści błąd | ✓ „Zapisz” → „… 6 pozycji czeka na zatwierdzenie.”; po „Zatwierdź pewne (6)” komunikat znika, zapis przechodzi |
| Odznaki „Do sprawdzenia”, ciemne karty | ✓ „! Do sprawdzenia: wybierz produkt / ilość przybliżona — sprawdź i potwierdź”; karty ciemne (BioOS), pola z ramką |
| Tryb gotowania | ✓ **pełny ekran** (bez zakładek Diety i dolnego paska), cały krok 1 widoczny, **bez dublowania tekstu**, `KEEP_SCREEN_ON`. Krok 2: **„↓ Przewiń w dół, aby przeczytać cały krok”**, znika po przewinięciu. Krok 3 po przewiniętym kroku 2 **zaczyna się od góry**. Minutnik 1 min → „Minutnik / Czas minął.”, a **„Zakończ” usuwa powiadomienie** (0 powiadomień aplikacji) |
| Przegląd przed zapisem (5 porcji) | ✓ „Przepis na 5 porcji (całość 1342 g) — wybierz porcję lub wpisz gramy:”, chipy **„✓ 1 porcja (268 g)”** / „2 porcje (536 g)” / „Cały posiłek (1342 g)”, do dziennika 291 kcal (1458,1 / 5); posiłek o 09:20 = śniadanie |
| Okno „Zjedzone” | ✓ ciemne, zielone zaznaczenia, domyślnie **śniadanie** (tag przepisu i pora dnia); „Dodano do dziennika: … (1 z 1 porcji) — 601 kcal.” |
| Wiersz „Dyktuj składniki / ✓ Zapytaj AI” | ✓ ciemny, aktywny tryb zielony (patrz Drobne 1) |
| Przyciemnienie pod rozwiniętym FAB-em | ✓ |
| Odmiany | ✓ „5 porcji”, „3 kroki”, „9 składników”, „6 pozycji czeka”, „Dane ze znaczników” |
| `cel=` w `BioLog` | ✓ `cel=przepis` (import, propozycja), `cel=mikro` (uzupełnianie mikro po „Dodaj do szkicu”) (patrz Drobne 2) |

### Uwagi drobne (nie blokują)

1. **Podwójny znaczek na chipie.** Aktywny chip ma „✓ ✓ Zapytaj AI”: ikona `BioChip` w tonie OK plus „✓” w tekście (`DictationButton.kt`, `text = if (askAi) "✓ Zapytaj AI"`).
2. **Zła etykieta `cel=`.** Tura czatu Kuchni (2405/30 tokenów) jest oznaczona `cel=mikro`. Heurystyka w `KitchenAdapters.kt:242–249` szuka słowa „mikroelement” w promptcie, a prompt systemowy czatu zawiera je w zasadach (mikro tylko jako podpowiedź). Lepiej przekazywać cel jawnie z miejsca wywołania.
3. **Kropki dziesiętne zostały w dwóch miejscach.** Lista składników na karcie dania („Mleko 2% … 30.9 g, Sól kuchenna 0.5 g”) i tekst propozycji AI („2 łyżki mąka pszenna (≈ 15.9 g)”, „(≈ 4.5 g)”).
4. **Etykieta gęstości mleka.** „30 ml × założona gęstość: mleko (1,0 g/ml)”, a wynik 30,9 g wymaga 1,03 g/ml. Gęstość jest zaokrąglona w etykiecie.
5. **Odmiana.** „założono średnia cebula (110 g/szt.)” → „średnią cebulę”.
6. **Nieaktualna notka.** Przy „1 szt. filet z kurczaka” po wpisaniu 250 g zostaje czerwone „podano sztuki, a nie znam wagi sztuki — wpisz gramy”.

## Sprzątanie

- **Usunięte dane testowe:**
  - wpis w dzienniku 14.12 (601 → 0 kcal);
  - danie „Omlet owsiany z bananem”;
  - przepisy „Ryż z kurczakiem i warzywami” i „Omlet owsiany z bananem”;
  - rozmowy w Kuchni („Przepis: Ryż…”, „Puszysty omlet…”).
- **Produkty dopisane przez test** (Curry, Mieszanka warzyw (Bonduelle), Pierś z kurczaka bez skóry, Ryż biały długoziarnisty, Woda) usunięte; licznik wrócił z 82 do 77, zgodnie z listą sprzed testów.
- **Bez zmian względem stanu sprzed testu:** 1 przepis („Ciapkapusta”), 0 dań, 2 rozmowy użytkownika, tryb diety prosty, brak powiadomień aplikacji.
- **Nie dało się cofnąć:** „Banan, surowy” ma teraz uzupełnione mikro (15/15, z wywołań AI po „Dodaj do szkicu”), a dziennik poprawek ma kolejne zdarzenia z testu (pojedynczo nieusuwalne).
- Na vivo przywrócony APK z `main` (`188c45c`).

## NIE sprawdzono na telefonie

- Niezmienionego `35cd969` (nie da się go zbudować).
- Ścieżki „Dodaj do szkicu” dla składnika całkiem bez gramatury (AI podało wszystkie ilości).
- „Zjedzone” w gramach i edycji ilości we wpisie (sprawdzone wczoraj na `188c45c`).
- Minutnika przy zablokowanym ekranie, sterowania głosem, trybu kuchennego (mikrofon).
- Przepisu obcojęzycznego i importu z linku bez danych schema.org (ścieżka z AI).

## Etap 9, poprawka (`7291e01`) **[uruchomione] [vivo]**

**Werdykt: scalone.** `origin/main` przewinięty z `188c45c` na **`7291e01`** (cała gałąź: `35cd969` + `7291e01`). Na vivo czysty APK z `main` („Rewizja kodu: 7291e01”, „Data kompilacji: 2026-12-14 10:55”, zainstalowany 10:57:36).

Zakres poprawki: 3 blokery z tej weryfikacji (`BioTokens.Outline`, `JsonLdRecipe.cleanWpOf`, oczekiwanie „2 łyżki miód” w `RecipeProposalTest`) i 6 uwag drobnych. 9 plików, +20/−14, nowa asercja gęstości „1,03 g/ml” w `Phase9KitchenRecipesPolishTest`.

### Bramka (czysta kopia `7291e01`, po `./gradlew --stop`, `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest` (całość), przebieg 1 | 2738 / 2719 / **1** / 18. Padł `SquatHistoryTest.squatSetsAppearInOrderUnderTheCorrectTrainingDate` (`ComposeTimeoutException: Condition still not satisfied after 10000 ms`, test UI historii Siły, którego Etap 9 nie dotyka) |
| `SquatHistoryTest` osobno, 3 razy (`--rerun`) | 2/2, 2/2, 2/2 |
| `testDebugUnitTest` (całość), przebieg 2 | **2738 / 2720 / 0 / 18** (zgodnie z oczekiwaniem) |
| w tym | `Phase9KitchenRecipesPolishTest` 10/10, `RecipeProposalTest` 13/13, `RecipeQuantityTest` 8/8, `RecipeLinkTest` 13/13, `ProductPickerControllerTest` 11/11, `LogEditServiceTest` 25/25, `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `testGptUnitTest --tests …GptCatalogTest --tests …Phase9KitchenRecipesPolishTest` | 10 / 10 / 0, ale tylko Phase9. Filtr `com.bioos.domain.products.GptCatalogTest` z polecenia nie istnieje (test jest w `com.bioos.data.products`), a Gradle go pominął bez błędu |
| `testGptUnitTest --tests "*GptCatalogTest"` | 1 / 1 / 0 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `assembleGpt` | OK (APK 10:17) |

**`SquatHistoryTest` jest niestabilny pod obciążeniem pełnego przebiegu:** jednorazowe przekroczenie 10 s, osobno 3/3, drugi pełny przebieg zielony. Do obserwacji. Jeśli wróci, warto wydłużyć `waitUntil` albo przejść na `mainClock`.

### Telefon (APK `7291e01` z kopii bramki, zainstalowany 10:30:29)

| Punkt | Wynik |
|---|---|
| Chip „Zapytaj AI” | ✓ jeden ptaszek („✓ Zapytaj AI”, ikona `BioChip`) |
| `cel=` w `BioLog` | ✓ tura czatu `cel=czat` (2405/14), odpowiedź końcowa `cel=odpowiedz`, propozycja i import `cel=przepis`, uzupełnianie mikro po „Dodaj do szkicu” `cel=mikro` (3 wywołania) |
| Gęstość mleka | ✓ „30 ml × założona gęstość: mleko (1,03 g/ml) !” → ≈ 30,9 g |
| Waga sztuki | ✓ „przybliżone ! — przyjęto: średnia cebula (110 g/szt.) !” (import z linku mojegotowanie.pl) |
| Przecinki dziesiętne | ✓ karta dania: „… Mleko 2% … 30,9 g, Sól kuchenna 0,5 g”; propozycja AI: „1 łyżka cukier (≈ 12,7 g)”, „1 łyżeczka proszek do pieczenia (≈ 4,6 g)” |
| Notka „… wpisz gramy” | ✓ „1 szt. filet z kurczaka”: przed wpisaniem „podano sztuki, a nie znam wagi sztuki — wpisz gramy” i „! Do sprawdzenia: wpisz gramaturę”; po wpisaniu 250 obie znikają |
| Smoke | ✓ import z tekstu (AI) 5,8 s; przepis → „Zrobione” 330 g → danie 601 kcal; „Dodaj do szkicu” z propozycji ze składnikiem **bez ilości** („1 łyżka szczypiorek (brak ilości — uzupełnij)”): pozycja nie znika, trafia do „! DO POTWIERDZENIA (2)” jako „Szczypiorek — brak ilości — Podaj ilość (gramy)” z polem i „Ustaw”; szkic ma 6/6 pozycji |

**Uwagi drobne (nowe, nie blokują):**
- W jednej propozycji AI linia „250 mleko (kilka pasujących produktów)” jest bez jednostki: model nie podał `unit`.
- Pytanie „Zaproponuj placuszki … smażone na łyżeczce oleju” (z ilością) dodało składniki do istniejącego szkicu zamiast przygotować propozycję. To zgodne z decyzją 47 (lista z ilościami = tryb szkicu), ale dla użytkownika może być zaskakujące.

### Sprzątanie

- **Usunięte:**
  - szkic importu z linku;
  - przepis i danie „Omlet owsiany z bananem”;
  - 2 rozmowy w Kuchni z 14.12.
- **6 produktów dopisanych przez test usunięte** (Curry, Pierś z kurczaka bez skóry, Proszek do pieczenia, Ryż biały długoziarnisty, Szczypiorek, Woda); licznik 83 → 77, zgodnie z listą sprzed testów.
- **Bez zmian względem stanu sprzed testu:** dziennik 14.12 pusty, 1 przepis („Ciapkapusta”), 0 dań, 2 rozmowy użytkownika, tryb diety prosty, brak powiadomień aplikacji.
- **Nie dało się cofnąć:** mikro uzupełnione przez AI w istniejących produktach (np. masło typowe OFF: „mikro: 12 z szacunku AI !”).

### NIE sprawdzono na telefonie

- APK z czystego `main` sprawdzony tylko co do rewizji (ten sam commit co APK z kontroli).
- „Zjedzone” w gramach i „Przegląd przed zapisem” na `7291e01` (bez zmian względem `35cd969`, sprawdzone rano).
