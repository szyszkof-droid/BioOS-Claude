# Weryfikacja poprawki Etapu 15 (`dee6203`) i scalenie do `main`

**Data:** 18.12.2026
**Gałąź:** `work/phase15-kitchen-replace-spices-ml`, commit `dee6203` (poprawka do `5bd508d`)
**Werdykt:** scalone do `main` jako `c38de35` i wypchnięte. Build z `main` jest zainstalowany na vivo V2366GA.

## Co zmienia `dee6203`

1. `SpeechEdits.kt`: wzorzec `META_TARGET` kończy się na `(?![\p{L}\d])` zamiast `\b`. Dzięki temu „Zmień nazwę / wagę / gramaturę na …” nie jest już odczytywane jako zamiana składnika. Hipoteza z raportu `WERYFIKACJA_ETAP15_2026-12-18.md` się potwierdziła: `\b` na JDK 25 nie działa po polskiej literze.
2. `Phase15KitchenReplaceSpicesMlTest`:
   - doszły asercje dla „Zmień wagę na 200 g” i „Zmień gramaturę na 150 g”;
   - test niejednoznacznej zamiany używa teraz „grzyby suszone” i dwóch produktów grzybowych w katalogu testowym, zamiast „serek wiejski”, który aplikacja wybiera sama.
3. `AmountInputTest`: dwie asercje sprawdzają teraz „podaj gramy” **i brak** „albo ml”. To zaostrzenie testu, nie jego poluzowanie.

## Bramka (czysta kopia `dee6203`, `--rerun-tasks`)

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | 2792 uruchomione / 2774 zaliczone / **0 nieudanych** / 18 pominiętych, BUILD SUCCESSFUL |
| `Phase15KitchenReplaceSpicesMlTest` (debug i gpt) | 9/9 |
| `AmountInputTest` (debug i gpt) | 13/13 |
| `SpeechEditsTest` (debug) | 7/7 |
| `GptCatalogTest` (gpt) | 1/1 |
| `SquatHistoryTest` (debug, w pełnym przebiegu) | 2/2 |
| `SettingsNavigationTest`, debug od zimnego startu | 9/9 |
| `SettingsNavigationTest`, **gpt** | **0/9**: `IllegalStateException: WorkManager is not initialized properly` |
| `SettingsNavigationTest`, gpt na `main` `650641a` (porównanie) | 0/9, ten sam zbiór testów i ten sam komunikat |
| `assembleGpt` (bez lintVital) | BUILD SUCCESSFUL, APK 129 544 834 B |

**`SettingsNavigationTest` w wariancie gpt.** Te testy nie przechodzą w wariancie gpt także na `main`. To błąd środowiska Robolectric w tym wariancie (WorkManager nie jest zainicjalizowany) i był już na liście 376 stałych błędów pełnego `testGptUnitTest`. Nie pochodzi z tej gałęzi. Warunek „bramka w 100% zielona” formalnie nie był spełniony, więc zapytałem użytkownika. Zdecydował: „Scal mimo to”.

## Scalenie i instalacja

- `git merge --no-ff dee6203` na świeżym `origin/main` (`650641a`), commit `c38de35`. Drzewo jest identyczne z `dee6203` (`git diff --quiet`).
- Push: `650641a..c38de35  HEAD -> main`, fast-forward.
- `assembleGpt` z `main` `c38de35`: BUILD SUCCESSFUL.
- Instalacja na vivo `adb install -r`, potwierdzona w oknie „Continue installing”: `Success`, `lastUpdateTime=2026-12-18 13:05:20`, `versionName=5.0.0-BioOS-GPT`.
- **Rewizja potwierdzona sumą:** SHA-256 zainstalowanego `base.apk` na telefonie zaczyna się od `6fd3be4abf602e57`, tak samo jak APK zbudowany z `c38de35`.
- Po restarcie komputera telefon miał status `unauthorized`. Użytkownik sam zatwierdził debugowanie USB; PIN-u nie wpisywano.

## Sprzątanie

- Nie dodano żadnych danych testowych: na telefonie była tylko instalacja.
- Worktree `wt-p15` i `wt-main15` usunięte po zakończeniu.

## NIE sprawdzono na telefonie

- **Build z `main` nie był uruchamiany po instalacji.** Na pierwszym planie był komunikator użytkownika i nie chciałem przerywać mu pracy. Nie ma więc smoke testu startu ani sprawdzenia logcat po starcie.
- **Zmiana `META_TARGET` z `dee6203`** („Zmień nazwę / wagę / gramaturę na …” nie zamienia składnika) jest sprawdzona tylko testami JVM, nie na telefonie.
- Funkcje Etapu 15 (zamiana w czacie Kuchni, Zrazy, Corona 150 ml, mąka) były sprawdzane na buildzie `5bd508d`; zob. `WERYFIKACJA_ETAP15_2026-12-18.md`. Na buildzie z `main` nie powtarzano tych kroków.
- **Zamiana głosem** w Trybie kuchennym nadal jest niesprawdzona: wymaga wypowiedzi użytkownika.
