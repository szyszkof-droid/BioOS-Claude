# Weryfikacja Etapu 20 (`1b87a1f`): restart po `BOOT_COUNT`, limit celu w trybie wzoru, współczynnik 1,35

**Data:** 19.12.2026
**Gałąź:** `work/phase20-steps-reboot-and-formula-cap`, commit `1b87a1f` (oparty na `main` `ef1a563`)
**Werdykt:**
- Bramka w 100% zielona. Scalone do `main` jako `075a1b4` i wypchnięte.
- Build z `main` jest zainstalowany na vivo V2366GA; rewizja potwierdzona sumą.
- Na telefonie nie było skoku kroków ani fałszywej notatki o restarcie, także po trybie samolotowym. Wyjaśnienie pokazuje „× 1,35”, a cel dnia jest poprawny.

## Co zmienia `1b87a1f`

1. **`StepsTracker` / `StepCounterManager`:**
   - restart rozpoznawany po `Settings.Global.BOOT_COUNT`, zapisywanym w stanie jako `boot_count`;
   - w tej samej sesji telefonu spadek odczytu czujnika (np. zdarzenie FIFO w złej kolejności) **nie** ustawia już `base = 0`, więc nie dolicza całego licznika od startu telefonu. Wyjątek to twarde wyzerowanie czujnika (spadek poniżej połowy i poniżej 2000);
   - zapasowa reguła dla starszych zapisów bez `boot_count`: restart tylko przy `total < lastTotal` albo przesunięciu czasu startu **do przodu** o ponad 120 s (wcześniej w obie strony).
2. **`DailyTargets.targetKcal`:** cel w trybie wzoru mieści się w przedziale [dolna granica, 4500 kcal] (`CEILING_KCAL`, spójne z `AdaptiveParams`); kroki ujemne są pomijane.
3. **`AdaptiveCalories`:** współczynnik w wyjaśnieniu jest formatowany z dwoma miejscami po przecinku (`n2`), czyli „1,35”.
4. **Testy:** nowy `Phase20StepsRebootAndFormulaCapTest` (6). Istniejących testów nie zmieniano.

## Bramka (czysta kopia `1b87a1f`, `--rerun-tasks`)

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | **2817 uruchomionych / 2799 zaliczonych / 0 nieudanych / 18 pominiętych**, BUILD SUCCESSFUL |
| `Phase20StepsRebootAndFormulaCapTest` | 6/6 |
| `StepsTrackerTest` / `DailyTargetsTest` / `AdaptiveCaloriesTest` | 18/18, 7/7, 32/32 |
| `Phase14StepsKitchenCookingTest` | 10/10 |
| `Phase19PickerRecentProductsTest` / `Phase17PickerAndMultiVoiceTest` / `PolishDiacriticsTest` / `AndroidRegexSafetyTest` | 3/3, 8/8, 2/2, 4/4 |
| `RecipesFlowTests` / `SettingsNavigationTest` / `SquatHistoryTest` | 8/8, 9/9, 2/2 |
| `testGptUnitTest`, celowane (`GptCatalogTest`, Phase20, StepsTracker, DailyTargets, AdaptiveCalories, Phase14, PolishDiacritics, AndroidRegexSafety) | **80/80** (`GptCatalogTest` 1/1) |
| `assembleGpt` (gałąź, bez lintVital) | BUILD SUCCESSFUL |

## Scalenie i instalacja

- Na świeżym `origin/main` (`ef1a563`) wykonałem `git merge --no-ff 1b87a1f`, co dało commit `075a1b4`. Drzewo jest identyczne z `1b87a1f`.
- Push: `ef1a563..075a1b4  HEAD -> main`.
- `assembleGpt` z `main`: APK 129 626 754 B, SHA-256 `f9cb8ca36b3a5adf2d9ec8b1896fb4e863625b0dd33e831f3966d8ab069209b0`.
- `adb install -r`, potwierdzone przez „Continue installing” (przycisk doładował się z opóźnieniem): `Success`, `lastUpdateTime=2026-12-19 21:49:06`.
- **SHA-256 `base.apk` na telefonie = APK z `main`** (`f9cb8ca3…`).

## Test na vivo

### Telefon

- `Settings.Global.BOOT_COUNT` = **58**, czyli wartość dostępna na vivo. Bez zmian przed i po trybie samolotowym.
- `uptime`: 8 dni 19 h, bez restartu.
- `btime` w `/proc/stat` = **1796952939**, dokładnie tyle samo co 18.12 o 19:47. Zegar ścienny nie przesunął się względem startu systemu, także po dzisiejszym trybie samolotowym.
  - Wniosek: skok kroków z 18.12 (51 739) najpewniej spowodował spadek odczytu czujnika (`total < lastTotal`), a nie zmiana czasu.
  - Etap 20 zabezpiecza oba przypadki. Mechanizmu z 18.12 nie da się już potwierdzić notatką, bo dzień się zmienił.

### Ekran Dziś i okno „Kroki dziś”

| Moment | Kroki dziś | Notatka w oknie |
|---|---|---|
| Stary build `ef1a563`, 21:47 | 6 608 | (nie otwierano) |
| Nowy build `075a1b4`, po instalacji, 21:49 | **6 608** | „Odczyt z zapisanego stanu — odświeży się przy następnym kroku.” |
| Po „Odśwież” (opróżnienie bufora czujnika) | 6 608 | j.w. (krokomierz vivo zgłasza zdarzenie tylko przy nowych krokach) |
| Po trybie samolotowym (ok. 20 s włączony, potem Wi-Fi i LTE wróciły), ok. 21:51 | **6 608** | j.w., **bez notatki o restarcie** |

- Nie było skoku kroków ani fałszywej notatki „Telefon był restartowany” / „Wartość uwzględnia restart telefonu”.
- Okno zamykano przyciskiem „Zamknij”; z „Ręcznej korekty” nie korzystano.

### Dieta → „Więcej” → „Cel kalorii — dlaczego”

- „Za mało danych na adaptacyjny cel kalorii — cel z wzoru (**Mifflin-St Jeor × 1,35** + kroki + korekta dla celu).”
- „Cel na dziś (Masa, 198 cm, 80,0 -> 82,0 kg, 6608 kr.)”, **3066 kcal**: round(1853 × 1,35) = 2502, plus round(6608 × 0,04) = 264, plus 300 (korekta dla masy). Wynik poprawny, poniżej limitu 4500.
- „Więcej” zwinięto z powrotem.

### Logi i dane

- Logcat (main, system, crash): 0× „AIza”; brak awarii i ANR BioOS; w 92 liniach procesu brak wpisów o sieci, AI i wyjątkach.
- Na telefonie nic nie zapisywałem: tylko odczyty, „Odśwież” i tryb samolotowy, po którym Wi-Fi i LTE wróciły.
- **Bez zmian od 19.12, ok. 21:20 (do decyzji użytkownika):** produkt „Jabłko” (USDA) przyjęty do bazy produktów przy teście Etapu 19 nadal jest w bazie. Usunięcie zablokowało zabezpieczenie trybu automatycznego.

## NIE sprawdzono na telefonie

- **Pierwsze prawdziwe zdarzenie krokomierza na nowym buildzie.**
  - Krokomierz vivo zgłasza wartość tylko przy nowych krokach, a w czasie testu telefon leżał.
  - Ścieżka z zapisanym stanem bez `boot_count` (pierwszy odczyt po aktualizacji, reguła zapasowa) i późniejsza ścieżka z `BOOT_COUNT` są sprawdzone tylko testami JVM.
  - Do sprawdzenia: po kilkudziesięciu krokach liczba w „Kroki dziś” powinna rosnąć o liczbę kroków, bez skoku o tysiące.
- **Spadek odczytu czujnika w tej samej sesji** (przyczyna z 18.12): tylko testy JVM, nie da się go wywołać ręcznie.
- **Restart telefonu** (zmiana `BOOT_COUNT`): nie robiono, bo wymaga restartu telefonu użytkownika.
- **Limit 4500 kcal** w trybie wzoru: tylko testy JVM (na telefonie cel 3066 kcal, poniżej limitu).
- Zmiana dnia o północy z nowym stanem (`boot_count` zapisany): tylko testy JVM.
