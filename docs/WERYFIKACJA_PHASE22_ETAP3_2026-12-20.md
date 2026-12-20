# Etap 3 (Phase 22): zgodność ze specyfikacją — przepisy, import z linków, propozycje z Kuchni, tryb gotowania

**Data:** 20.12.2026
**Gałąź:** `work/phase22-stage1-diet-checkin` (lokalna, niewypchnięta), commit Etapu 3 `0d9adf0`. Commit oparty na `64607c5` (Etap 2) → `9a16f9f` (Etap 1) → `03bef87` → `main` `722bdbd`.

**Werdykt:**
- Wszystkie 7 punktów specyfikacji jest zrobionych, a każdy ma test jednostkowy (8 nowych testów).
- Istniejących testów nie zmieniano. Pełny `./gradlew test` jest zgodny z `main` we wszystkich wariantach, a debug jest bez błędów.
- Są cztery świadome odstępstwa od dosłownego brzmienia polecenia, każde z uzasadnieniem (sekcja „Odstępstwa”).

## Punkt po punkcie

| # | Wymaganie | Stan | Gdzie (plik:linia w `0d9adf0`) | Test |
|---|---|---|---|---|
| 1 | `MAX_PAGE_TEXT = 30_000` | ✅ | `RecipeLink.kt:15` (równe `RecipePrompts.MAX_TEXT`, więc tekst nie jest ucinany drugi raz) | `RecipeLinkTest`: „dlugi wpis blogowy …” |
| 1 | Długi tekst: początek z tytułem plus okno wokół pierwszego `RECIPE_START` | ✅ | `RecipeLink.kt:219` (`RECIPE_START`), `:231` (`PageText.fit`: 1500 znaków początku + okno od 2000 znaków przed nagłówkiem) | jw. (85 tys. znaków wstępu → tytuł, „Składniki (na 8 porcji):”, składniki i kroki są w tekście, środek wstępu pominięty, ≤ 30 000) |
| 2 | `NAME_FIRST_QTY` („Jajka 2 szt.”, „Czosnek 2 ząbki”, „Oliwa 1 łyż.”) | ✅ | `RecipeCompleteness.kt:20` | `ImportRobustnessTest`: „kompletnosc - nazwa przed iloscia …” |
| 2 | `ABBR_END` (kropka skrótu jednostki na końcu linii) | ✅ | `RecipeCompleteness.kt:22` | jw. („1 cebula, 1 szt.”; zdanie kroku z kropką nadal nie jest składnikiem) |
| 2 | `STOP_SECTION` w `stepLines` | ✅ | `RecipeCompleteness.kt:36`, `:48` | jw. (wskazówki i wartości odżywcze po krokach odcięte; także „Notes” po angielsku) |
| 3 | `check()` i `checkAgainstSource()`: °F→°C, inch→cm, fl oz/cup→ml, lb/oz→g w tolerancji | ✅ | `UnitConv.kt:72` (`MetricEquivalence`: °C ±5, reszta ±6% albo ±5 jednostek), `:133`, `:161` | `ForeignRecipeTest`: „straznik liczb - poprawne przeliczenia …” |
| 3 | Nadal odrzuca przekłamania | ✅ | jw. (liczba musi mieć jednostkę metryczną tego samego wymiaru) | jw.: 350°F→360°F, 8 oz→300 g, 2 cups→1 l, „180” bez °C i 220°C dla 400°F są odrzucane |
| 4 | Przymiotniki między czasownikiem a posiłkiem | ✅ | `RecipeProposal.kt:67` (`ADJECTIVES`, 0–2 słowa, bez przyimków i spójników) | `RecipeProposalTest`: „intencja - przymiotniki …” („zaproponuj szybki obiad…”, „wymyśl lekką kolację”) |
| 4 | `LEADS_WITH_PROPOSAL` (`true` mimo ≥ 2 ilości) | ✅ | `RecipeProposal.kt:77`, `:86` | jw. („zaproponuj obiad z 200 g kurczaka i 100 g ryżu” → `true`) |
| 4 | „100 g ryżu i 2 jajka, daj przepis” nadal `false` | ✅ | — | istniejący test bez zmian + nowy test („200 g kurczaka i 100 g ryżu, zaproponuj obiad”, „zaproponuj zamiennik dla 100 g masła…” → `false`) |
| 5 | `PRODUCT_FAT_PCT` (0–2 przymiotniki, bez ma/zawiera/daje) | ✅ | `NumberGuard.kt:30` (`NOT_PRODUCT`), `:36`, `:39` | `NumberGuardTest`: „etykiety produktow z procentem tluszczu …” (wszystkie 4 przykłady z polecenia) |
| 5 | „Dodaj 30 g białka jajka.” i samo „50% tłuszczu” nadal wykrywane | ✅ | — | istniejący test bez zmian + nowy test „procent tluszczu jako wartosc odzywcza …” |
| 6 | `isOptionalSeasoning` nie blokuje zapisu ani szkicu; przyprawy do `RecipeMeta.notes` | ✅ (szkic: patrz odstępstwa) | `RecipeProposalService.kt:41`, `:52`, `:55`; `KitchenChatController.kt:957`, `:966`, `:978` | `RecipeProposalTest`: „przyprawa do smaku bez dopasowania …” |
| 7 | Kolejność: HIDE → SHOW → BACK, PREV/NEXT → REPEAT | ✅ | `CookingVoiceCommands.kt:111–117` | `Phase14StepsKitchenCookingTest`: „komendy glosowe w Gotuj …” („wróć do składników” → składniki, „przeczytaj następny krok” → dalej) |
| 7 | `stoper\w*` w `CANCEL_TIMER`, `TIMER_HINT`, `TIMER_BARE_NUM` | ✅ | `CookingVoiceCommands.kt:35` (`TIMER_WORD`) i trzy wzorce | jw. („stoper 10 minut”, „stoper na 3”, „wyłącz stoper”, „stoper stop”) |
| 7 | `STEP_WORDS` do 20 | ✅ | `CookingVoiceCommands.kt` (11–20: główne, porządkowe i dopełniacz, z polskimi znakami i bez) | jw. (11, 15, 19, 20) |
| 7 | `TimerHints`: półtorej/półtora godziny 90, pół minuty 0,5, „godziny”, od najdłuższych fraz | ✅ | `CookingController.kt:37–47` (`WORD_TIMES`) | jw. |
| 8 | Testy do każdego z 7 punktów | ✅ | 8 nowych testów w 6 plikach z polecenia | — |
| — | Bez nieograniczonych `+`/`*` w lookbehindach | ✅ | nowe lookbehindy: `(?<![\d.,/])`, `(?<![\p{L}])`, `(?<!\p{L})` | `AndroidRegexSafetyTest` 4/4 |

## Odstępstwa od dosłownego brzmienia (świadome)

1. **Granica słowa przed kropką skrótu (pkt 2).** Polecenie mówi o `\b\.?`. Użyto `(?!\p{L})\.?` (ta sama kolejność: najpierw granica, potem opcjonalna kropka).
   - Powód: na JVM (JDK 19+) `\b` i `\w` obejmują tylko znaki ASCII, a na Androidzie (ICU) — Unicode. Po „ż” w „łyż.” `\b` na JVM nie dopasuje, więc testy i telefon zachowywałyby się różnie.
   - `(?!\p{L})` działa tak samo na obu platformach i jest już stosowane w `CookingVoiceCommands` / `TimerHints`.
2. **`HIDE_INGREDIENTS` (pkt 7).** W kodzie nie było osobnego wzorca ani akcji „ukryj składniki”: fraza siedziała w `BACK_TO_STEP`.
   - Dodano wzorzec `HIDE_INGREDIENTS` („ukryj / schowaj (listę) składników”), który daje `BackToStep`.
   - We wzorcach składników `\w*` zamieniono na `\p{L}*`. Na JVM „składników” urywało się na „ó”, przez co „wróć do składników” w ogóle nie trafiało w składniki.
3. **„godziny” (pkt 7).** Dodane jako `godzin[ęay]` = 60 min (np. „około godziny”). Przed nim jawnie „dwie / trzy / cztery godziny” (120 / 180 / 240), bo inaczej „minutnik na dwie godziny” dawałby 60 minut.
4. **Szkic przy przyprawie „do smaku” (pkt 6).** Szkic Kuchni nie ma pola notatek (`RecipeMeta` jest dopiero przy zapisie przepisu).
   - Przy „Dodaj do szkicu” przyprawa jest pomijana, a jej nazwa trafia do komunikatu.
   - Przy „Zapisz jako przepis” trafia do `RecipeMeta.notes` jako „Do smaku (bez ilości, poza sumami): …”.

**Dodatkowo, potrzebne do pkt 1:** `HtmlText.plain` łamie linię także po `</h1>`…`</h6>`. Bez tego `<h2>Składniki</h2><ul>…` sklejało się z pierwszym składnikiem w jedną linię i zakotwiczenie nie zadziałałoby na typowej stronie. `RECIPE_START` uznaje tylko linię-nagłówek: zdanie we wstępie typu „Składniki oraz przepis podaję poniżej.” nie przesuwa okna.

**Skutek uboczny kolejności z pkt 7:** „zacznij od nowa” daje teraz `Next` („zacznij”), a nie `Repeat` („od nowa”). Żaden test tego nie sprawdzał; do decyzji, czy „od nowa” ma wracać do kroku 1.

## Wynik testów (świeży przebieg na drzewie z `0d9adf0`)

Komenda: `./gradlew test --rerun-tasks --continue --max-workers=1`. Przy równoległej kompilacji trzech wariantów demon Kotlina z limitem 4 GB kończy się `OutOfMemoryError`, więc kompilacja idzie szeregowo; `gradle.properties` jest bez zmian.

| Wariant | Uruchomione | Zaliczone | Nieudane | Pominięte | Względem `main` 722bdbd |
|---|---|---|---|---|---|
| debug | 2852 | 2834 | **0** | 18 | — |
| gpt | 2860 | 2466 | 376 | 18 | ten sam zbiór 376 nazw testów, 0 nowych |
| release | 2580 | 2529 | 33 | 18 | ten sam zbiór 33 nazw, 0 nowych (wszystkie „Unable to resolve activity … LAUNCHER”) |

Klasy etapu w debug: `RecipeLinkTest` 14/14, `ImportRobustnessTest` 8/8, `ForeignRecipeTest` 13/13, `RecipeProposalTest` 15/15, `NumberGuardTest` 12/12, `Phase14StepsKitchenCookingTest` 11/11, `AndroidRegexSafetyTest` 4/4, `RecipeKitchenTest` 14/14.

**Przebieg w gpt:**
- W pierwszym pełnym przebiegu nowy test przyprawy padł w gpt. Przyczyna: w buildzie gpt `KitchenChatController.send(text)` to wpisywanie produktów bez AI, a propozycja przepisu powstaje tylko przez „Zapytaj AI” (`askAi = true`).
- Test wysyła teraz prośbę przez `send(..., askAi = true)`, tak jak ten przycisk. Po tej zmianie zrobiono drugi pełny przebieg, ten z tabeli.
- Z tej samej przyczyny 6 starszych testów propozycji przez kontroler pada w gpt także na `main`; nie były zmieniane.

## Commity gałęzi (nad `main` 722bdbd)

- `03bef87`: zmiana danych w jednym teście Check-in, osobno od Etapu 1. Przechodzi też na `main`.
- `9a16f9f`: Etap 1, Dieta / AdaptiveCalories / Check-in.
- `64607c5`: Etap 2, trening siłowy.
- `0d9adf0`: Etap 3, ten raport.

## NIE sprawdzono na telefonie

Wszystko powyżej działa na razie tylko w testach JVM. Gałąź nie jest scalona ani zainstalowana na vivo (na telefonie jest build z `main` z Etapu 21).

- **Import długiego bloga z prawdziwego linku:** czy na prawdziwej stronie nagłówek składników jest w osobnej linii i okno trafia w przepis.
- **Kompletność na prawdziwych stronach:** ostrzeżenia „odpowiedź niepełna” przy listach „nazwa przed ilością”.
- **Tłumaczenie przepisu angielskiego przez AI:** czy ostrzeżenia „do poprawy” znikają, gdy model sam przeliczy °F i cup.
- **Propozycja przez „Zapytaj AI”:** z przyprawą „do smaku” spoza bazy — zapis przepisu i notatka; „Dodaj do szkicu” i komunikat.
- **Odpowiedzi Kuchni z „X% tłuszczu”:** czy nazwy produktów nie są zastępowane znacznikiem.
- **Komendy głosowe w „Gotuj” z mikrofonem:** „wróć do składników”, „przeczytaj następny krok”, „stoper…”, „krok piętnasty”, „półtorej godziny”, przy rozpoznawaniu mowy na vivo.
