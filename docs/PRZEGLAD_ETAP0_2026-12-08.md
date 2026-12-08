# Przegląd Etapu 0: `work/phase0-foundation` @ `8afed05` (8 grudnia 2026)

**Recenzent:** Claude (Claude Code).
**Zakres:** `git diff 8c20d06..8afed05` (28 plików, +349 / −59), kompilacja i testy JVM, telefon.

**Oznaczenia:**
- **[uruchomione]**: potwierdzone uruchomieniem;
- **[kod]**: wynika z czytania kodu;
- **[vivo]**: wymaga telefonu.

## 0. Werdykt

**Etap 0 nie przechodzi. Gałąź nie kompiluje się**, więc nie da się uruchomić testów ani zainstalować aplikacji. **[uruchomione]**

Po samej naprawie kompilacji zostałyby 3 błędy logiczne o priorytecie P1 (B1–B3), w tym jeden, który kompilator przepuści bez ostrzeżenia.

Na kopii z minimalnymi poprawkami kompilacji testy pokazały też:
- **5 nowych testów nieudanych** w wariancie debug (B11, B12);
- 1 nowy test nieudany w wariancie gpt (B13);
- **niedziałającą poprawkę C20**.

Sekcja 5 zawiera listę zmian do ponownego wypchnięcia.

## 1. Kompilacja: 16 błędów **[uruchomione]**

Komenda: `./gradlew testGptUnitTest`. Wynik: `:app:compileGptKotlin FAILED`.

| Plik:linia | Błąd | Przyczyna i poprawka |
|---|---|---|
| `BioOsApp.kt:191–193` | `customExercises`, `delete`, `it` | Nie ma `configRepository.customExercises`, a `CustomExerciseLibrary` nie ma metody `delete`. Lista to `customExerciseLibrary.definitions.value`; usuwania trzeba by dopisać. Zalecenie: usunąć cały blok (B8). |
| `BioOsApp.kt:196` | `effectiveMaxHr` | Brak importu `com.bioos.domain.cardio.effectiveMaxHr`. **Uwaga na B1.** |
| `BioOsApp.kt:202`, `MainActivity.kt:546` | `.last` | `zone2Karvonen` zwraca `Pair<Int, Int>`: zamiast `.last` użyć `.second`. |
| `BioOsApp.kt:205` | `morningDraft.clear()` | `MorningDraft` nie ma `clear()`. Dopisać albo wyzerować pola. |
| `CardioGpsModule.kt:228` | `TraceDistance` | Nie istnieje. W tym samym pliku jest `computeTotalDistance(points)`. |
| `AppInterfaceSettings.kt:111` | `Alignment` | Brak importu `androidx.compose.ui.Alignment`. |
| `AppInterfaceSettings.kt:126–132` | `suspend { clear: Boolean -> … }`, `launch`, `action` | Funkcja `suspend {}` przyjmuje tylko lambdę bez argumentów. Trzeba nadać typ jawnie, np. `val f: (suspend (Boolean) -> String)? = if (app != null) { c -> app.resetTrainerHistory(c) } else null`, i dodać import `kotlinx.coroutines.launch`. |

Weryfikacja: po tych 6 poprawkach (kopia robocza poza repo, bez commita) `compileGptKotlin` przechodzi. Wyniki testów tej kopii są w sekcji 3.

W kopii od razu poprawiłem też kolejność argumentów z B1 (inaczej kalibracja dawałaby bzdurę) i pominąłem blok „Testowe*” (B8).

## 2. Błędy logiczne (zostają po naprawie kompilacji)

### B1 · P1 · Odwrócone argumenty Karvonena: strefa 2 ≈ 84–89 bpm **[kod]**

**Gdzie:**
- `BioOsApp.resetTrainerHistory`: `zone2Karvonen(p.effectiveMaxHr(...), cfg.restingBpm)`;
- `MainActivity.kt:538–541` (`saveProfileDraft`): `zone2Karvonen(outcome.profile.effectiveMaxHr(effFormula), latest.restingBpm)`.

**Przyczyna:** sygnatura to `zone2Karvonen(ageYears, restingBpm, maxHrOverride, sex)`. HRmax trafia jako **wiek**. Oba argumenty są typu `Int`, więc po dodaniu importu i zmianie `.last` na `.second` kod się skompiluje.

**Skutek:** profil 38 lat → wiek 181 → HRmax z Tanaki 208 − 0,7 × 181 ≈ 81 → rezerwa (81 − 64) podniesiona do minimum 40 → **strefa 2 = 84–89 bpm**. Stanie się tak przy każdym zapisie profilu z domyślną strefą i przy każdym resecie trenera. To odwrotność celu poprawki C1.

**Poprawka:** `zone2Karvonen(p.ageYears, restingBpm, p.effectiveMaxHr(formula), p.sex)`, tak jak w `HeartZoneSettings.kt:43` i `TodayModule.kt:327`. Do tego test jednostkowy (profil 38 lat, spoczynkowe 64 → 123–137).

### B2 · P1 · Systemowe Wstecz przeskakuje między dwoma ekranami bez końca **[kod]**

**Gdzie:** `MainActivity.kt:160`: `BackHandler(enabled = nav.current != AppRoute.TODAY) { nav.back() }`. `RouteState.back()` (`AppRoute.kt:107`) wywołuje `go(previous)`, a `go` ustawia `previous = current`.

**Odtworzenie:**
1. Dziś → Dieta → Siła.
2. Wstecz → Dieta (teraz `previous` = Siła).
3. Wstecz → Siła.
4. Wstecz → Dieta… i tak w kółko.

**Skutek:** do Dziś da się wrócić tylko paskiem. Bez tego Wstecz nie zamknie aplikacji z żadnego ekranu poza Dziś.

**Poprawka:** np. dla głównych ekranów zakładek Wstecz = `go(TODAY)`, a `back()` tylko dla plansz bez własnej zakładki (zgodnie z opisem w KDoc). Ewentualnie prawdziwy stos tras. Dołożyć test nawigacji (`SettingsNavigationTest` albo nowy) dla sekwencji 3 ekranów.

### B3 · P1 · „Reset historii trenera” kasuje historię diety, której nie da się odtworzyć **[kod]**

**Gdzie:** `BioDao.resetTrainerHistory()` czyści też tabele, których tekst w aplikacji nie wymienia:
- `daily_goal_snapshot` (dzienny cel kcal i makro);
- `goal_result` (KCAL / PROTEIN / FAT / CARBS / STEPS);
- `day_status` (waga zapisana / zapisy kompletne).

**Skutek:**
- Dialog obiecuje, że „produkty, dania, przepisy i dziennik diety pozostają bez zmian”, a znika historia celów żywieniowych.
- Decyzja 82 w CLAUDE.md: migawek celów „wstecz nie odtworzymy”.
- `day_status` odbuduje się przy starcie tylko 60 dni wstecz.
- To dane pod przyszłe serie i odznaki (decyzja 84).

**Poprawka:** te trzy tabele usunąć z resetu (nie są historią trenera). Jeżeli mają być czyszczone, to osobną, jawnie opisaną opcją.

### B4 · P2 · Reset domyślnie kasuje ograniczenia stawów **[kod]**

**Gdzie:**
- `AppInterfaceSettings`: `clearInjuries` startuje jako `true`, gdy wpis istnieje;
- `BioOsApp.resetTrainerHistory(clearInjuries: Boolean = true)`.

**Skutek:** u prawdziwego użytkownika z kontuzją kolan jedno „Resetuj historię” usuwa ograniczenie. Generator planu znowu dobierze ćwiczenia na uda bez ostrzeżenia.

**Poprawka:** pole zaznaczenia domyślnie **wyłączone** i parametr domyślnie `false`. Kasowanie ograniczeń tylko świadomym kliknięciem; jest już do tego przycisk „Wyczyść ograniczenia” w Profilu.

### B5 · P2 · C1 naprawione tylko częściowo **[kod]**

1. **Onboarding nie kalibruje strefy.** `OnboardingScreen` zapisuje przez `SaveProfileAction` bez kodu z `saveProfileDraft`. Nowy użytkownik ma 110–128 do pierwszego zapisu profilu w Ustawieniach albo do resetu.
2. **Wykrywanie stanu „nieskalibrowana” po wartościach 110/128.** Ktoś, kto świadomie ustawił 110–128, dostanie nadpisanie. Pewniej: flaga „strefa ustawiona ręcznie” albo `null` = automatyczna.
3. **Po pierwszej kalibracji zmiana wieku lub HRmax nie przelicza strefy.** Gdy `clearFormula = true`, a strefa nie jest już na 110/128, kod zapisuje config z niezmienioną strefą.
4. **Reset nadpisuje strefę zawsze,** także wpisaną ręcznie (np. z testu laboratoryjnego). Reset historii nie powinien zmieniać ustawień użytkownika.
5. **Tętno spoczynkowe** w kalibracji to nadal `config.restingBpm` (domyślnie 64), a nie mediana z porannych pomiarów. To część C1 z raportu i jest nadal otwarte.

### B6 · P2 · Tempo na liście sesji tylko przy tętnie **[kod]**

**Gdzie:** `CardioSessionText.line`: `pacePart = if (r.avgBpm != null) pace(...) else ""`.

**Skutek:** sesja GPS bez H9 nie pokazuje tempa, choć tempo nie zależy od tętna.

**Poprawka:** liczyć tempo niezależnie. Dodać test `CardioSessionText` (z tętnem i bez, granice 100 m i 30 s).

### B7 · P3 · Średnie tętno liczone przez wczytanie całej telemetrii **[kod]**

**Gdzie:** `CardioSessionService.observeRecent` wczytuje `getTelemetryForSession` dla każdej z 20 sesji przy każdej emisji. Godzina sesji to ok. 1200 punktów, więc 20 sesji daje dziesiątki tysięcy wierszy.

**Poprawka:** jedno zapytanie SQL, np. `SELECT sessionId, AVG(bpm) … WHERE bpm > 0 GROUP BY sessionId`.

### B8 · P3 · Kod produkcyjny usuwa ćwiczenia po prefiksie nazwy „Testowe” **[kod]**

Logika testowa nie powinna trafiać do aplikacji: prawdziwe ćwiczenie o takiej nazwie zniknie przy resecie. API do usuwania nie istnieje, co jest jednym z błędów kompilacji.

Dane testowe z telefonu (np. „Testowe wyciskanieR”) usuniemy przed użyciem razem z resztą (sekcja 11 raportu z przeglądu). Zalecenie: usunąć blok.

### B9 · P3 · Higiena testów **[kod]**

- **`MeasureAndIgnoredTest`:** asercja rozluźniona do `(Ok && "!") || (NeedAmount && "podaj gramy")`. Następna linia wymaga 13,8 g, więc gałąź `NeedAmount` i tak nie przejdzie. Zostawić jedną, ścisłą asercję (zasada z CLAUDE.md: bez rozluźniania asercji).
- **Brak testów dla nowej logiki:**
  - C1: kalibracja, która przepuściła B1;
  - C2: nowa reguła 3 dni w `WeeklySplitTest`;
  - C5: rotacja tylko po serii z planu;
  - reset w `BioDao`: które tabele znikają, a które zostają, co przepuściło B3;
  - nawigacja Wstecz, co przepuściło B2;
  - tempo i średnie tętno;
  - okno artefaktów w `HeartRateHub`;
  - filtr postoju GPS.
- **`SettingsNavigationTest`** sprawdza tylko otwarcie i anulowanie okna resetu. Brak testu, że reset czyści właściwe tabele, a profil, waga, obwody i produkty zostają.

### B10 · P3 · Zmiany spoza opisu etapu **[kod]**

- **`TrainingService.recommendationFor`:** ćwiczenia własne dostają mały skok ciężaru (`SexParams.SMALL_STEP_KG`), gdy `smallStepsEnabled`. Tej zmiany nie ma w opisie etapu i nie ma do niej testu.
- **`newUi`** wymuszony (`NewUiFlag(..., initial = true).also { it.set(true) }`) dla **wszystkich** wariantów, także `debug` i `release` aplikacji `com.bioos.platform`, nie tylko `gpt`. Do potwierdzenia przez użytkownika, czy stara aplikacja też ma przejść na nowy interfejs. Przy okazji `set(true)` zapisuje preferencje przy każdym starcie.
- **Usunięte z UI „Testy rozpoznawania”** (`LabelEvalSection`, `RecipeEvalSection`). Decyzje 45 i 52 opisują je jako narzędzia oceny. Kod został, ale nic go nie wywołuje: albo usunąć, albo zostawić dostęp w trybie diagnostycznym. Do decyzji użytkownika.
- **`CardioGpsModule`:** `maxOf(totalDistanceMeters, dystans z bazy)` wybiera większą z dwóch wartości. Uzasadnienie niejasne: przy szumie wygrywa wersja zawyżona. Lepiej jedno źródło (baza po filtrze).

### B11 · P2 · Regresja C8: komunikat błędu formularza przepisu wyświetla się dwa razy **[uruchomione]**

**Gdzie:** `RecipeForm.kt`. Nowy `Text(error)` nad przyciskami dodano obok starego `item { Text(error) }` na końcu listy, zamiast go przenieść.

**Skutek:** na ekranie ten sam błąd jest dwa razy. Padają 4 testy `RecipesFlowTests` („Expected exactly '1' node but found '2'”):
- `blednaGramaturaNieZapisujePrzepisuAPrzecinekZachowujeUlamek`;
- `iloscWspolnaDlaOpcjiWymagaPotwierdzeniaPrzedZapisem`;
- `listaPrzegladuWyroznia_DoWyboruINieznaneIBlokujeZapisDoDecyzji`;
- `zatwierdzPewneCofnijIBlokadaZapisuDoZatwierdzenia`.

**Poprawka:** usunąć `item { Text(e) }` z listy i zostawić komunikat nad przyciskami.

### B12 · P2 · C20 nie jest naprawione, a przeniesienie zakładek psuje inny test **[uruchomione]**

**Gdzie:** `NewScannerScreen.kt`. `BioSegmentedTabs` przeniesiono nad gałąź `searching`, ale warunek `if (!fromSearch)` został.

**Skutek:**
- `LabelManualNavigationTest` **nadal nie przechodzi** (timeout po 10 s, jak przed zmianą).
- Dochodzi nowa porażka `NewScannerTests#wybranySzacunekMoznaPoprawicUsunacLubWrocicDoZapytania`: zakładki „Kod kreskowy / Etykieta” są teraz widoczne w trybie wyszukiwania, a test (i dotychczasowy projekt) oczekuje, że ich tam nie ma.

**Poprawka:** cofnąć przeniesienie zakładek. Przyczyna C20 to warunek `!fromSearch`, który odcina drogę do etykiety po wejściu z wyszukiwania. Zgodnie z raportem z przeglądu to decyzja użytkownika: zamierzone czy brak drogi.

### B13 · P3 · `GptCatalogTest` po C7 **[uruchomione]**

`expected:<22980> but was:<22981>`. Limit 905 kcal wpuszcza o jeden produkt więcej do katalogu startowego gpt. To oczekiwany skutek C7. Liczbę w teście trzeba zaktualizować z komentarzem, który to produkt (sprawdzić, czy to rzeczywiście smalec 902 kcal).

## 3. Testy **[uruchomione]**

| Przebieg | Uruchomione | Nieudane | Pominięte |
|---|---:|---:|---:|
| `8afed05` bez zmian, `testGptUnitTest` | 0 (błąd kompilacji) | – | – |
| Baza `8c20d06`, `testGptUnitTest --rerun-tasks` | 2649 | **378** | 18 |
| Kopia z poprawkami kompilacji, `testGptUnitTest --rerun-tasks` | 2649 | **376** | 18 |
| Baza (`fde62d4` = `8c20d06` w kodzie), `testDebugUnitTest` (przegląd z rana) | 2641 | 4 | 18 |
| Kopia z poprawkami kompilacji, `testDebugUnitTest --rerun-tasks` | 2641 | **6** | 18 |

**`testGptUnitTest` nie nadaje się na bramkę.** W wariancie gpt nieudanych jest ok. 377 testów także na bazie, więc nie jest to skutek Etapu 0:
- testy Compose nie mają aktywności testowej („Unable to resolve activity … ComponentActivity”), bo `ui-test-manifest` jest podpięty tylko do debug;
- WorkManager nie jest zainicjalizowany;
- testy Kuchni widzą katalog startowy gpt.

Bramka powinna być taka:
- `./gradlew testDebugUnitTest --rerun-tasks` (zasada 1 z CLAUDE.md);
- `assembleGpt` (żeby skompilować źródła gpt);
- `GptCatalogTest` osobno.

Jeżeli testy gpt mają być bramką, trzeba je najpierw naprawić osobnym krokiem: wykluczyć testy UI, tak jak dla release, albo dodać `ui-test-manifest` dla gpt.

**Debug, porównanie z bazą (4 → 6 nieudanych):**
- **Naprawione (3):** `RecipeServiceTest`, `MeasureAndIgnoredTest` (z uwagą B9), `CyclePrivacyTest`.
- **Nadal nieudane (1):** `LabelManualNavigationTest` (C20, B12).
- **Nowe nieudane (5):** `RecipesFlowTests` ×4 (B11), `NewScannerTests` ×1 (B12).

**Gpt, porównanie z bazą:** te same 3 naprawione i jeden nowy nieudany, `GptCatalogTest` (B13).

## 4. Telefon (vivo): NIE wykonano

- Nie ma czego zainstalować: `installGpt` wymaga kompilacji.
- Telefon był niepodłączony na początku przeglądu; podłączony później.
- Celowo nie instalowałem kopii z moimi poprawkami: wynik na telefonie dotyczyłby wtedy innego kodu niż ten, który wypchnięto (m.in. z poprawionym B1).

Do sprawdzenia na vivo po poprawionym commicie:
1. Profil i sprzęt: widoczne „kolana” (podsumowanie sekcji, karta „Zapisany profil”, wiersz na liście Ustawień), przycisk „Wyczyść ograniczenia”.
2. Reset historii trenera:
   - znikają sesje, serie, ślady GPS, plan, blok, korekty, raporty check-in, poranne HRV i gotowość;
   - zostają profil, waga, obwody, zdjęcia, produkty, dania, przepisy, dziennik i (po poprawce B3) cele dnia;
   - sprawdzenie przez kopię bazy z telefonu (`run-as`) przed i po.
3. Strefa 2 po resecie i po zapisie profilu: dla profilu testowego (38 lat, 64 bpm, Tanaka) **123–137 bpm**, nie 84–89.
4. Nowy plan: profil 4 dni, priorytety 3/2/0 → podział „Siła: 3 dni” (`round(2,4) = 2` podniesione do 3), plan Full Body 3 dni, mniej serii na sesję niż 38–42.
5. Wstecz: Dziś → Dieta → Siła → Wstecz ×3 → Dziś → Wstecz zamyka aplikację.
6. Sesja GPS na postoju: brak fałszywego dystansu (wcześniej 0,02 km w 7 min), punkty tętna zapisane bez GPS, średnie tętno i tempo na liście.

## 5. Lista do ponownego wypchnięcia (dla Głównego Inżyniera)

1. 16 błędów kompilacji (sekcja 1). Blok „Testowe*” usunąć zamiast naprawiać.
2. B1: kolejność argumentów `zone2Karvonen` w obu miejscach + test.
3. B2: Wstecz bez przeskakiwania + test.
4. B3: reset bez `daily_goal_snapshot`, `goal_result`, `day_status` + test DAO (tabele usunięte / zachowane).
5. B4: ograniczenia domyślnie NIE kasowane.
6. B5 (pkt 1–4): kalibracja także w onboardingu, flaga zamiast wartości 110/128, reset bez nadpisywania ręcznej strefy.
7. B6: tempo niezależne od tętna.
8. B9: ścisła asercja w `MeasureAndIgnoredTest` i testy nowej logiki.
9. B11: jeden komunikat błędu w `RecipeForm`.
10. B12: cofnąć przeniesienie zakładek skanera. C20 zostaje otwarte do decyzji użytkownika.
11. B13: zaktualizować liczbę w `GptCatalogTest`.
12. Przed wypchnięciem uruchomić `./gradlew assembleGpt testDebugUnitTest --rerun-tasks` i `--tests com.bioos.data.products.GptCatalogTest` dla gpt. Liczby (uruchomione / zaliczone / nieudane) wpisać w opis commita (zasada 1 z CLAUDE.md). Oczekiwane: 0 nieudanych poza `LabelManualNavigationTest`, jeżeli C20 czeka na decyzję.

## 6. Co jest dobre

- **C2:** reguła minimum 3 dni siły przy ≥ 4 dniach i najwyższym priorytecie siły jest prosta i spójna z resztą `WeeklySplitCalculator`.
- **C3 / ograniczenia:**
  - widoczne w trzech miejscach;
  - ostrzeżenie „Aktywne ograniczenia w generatorze planu”;
  - przycisk czyszczenia w formularzu.
- **C5:** rotacja dnia tylko po serii ćwiczenia z planu. Zamienniki są zapisywane w planie, więc ich serie liczą się jako „z planu”. Jest też jasny komunikat dla sesji spoza planu.
- **C6:** blok treningowy nie startuje bez planu; po wygenerowaniu pierwszego planu blok liczony jest od dziś.
- **C7, C12, C13:** poprawki punktowe i trafne. Zapis samej nazwy szacunku AI nie potwierdza go z opakowaniem.
- **C8:** formatowanie gramów jest poprawne, ale komunikat błędu jest zdublowany (B11).
- **C14:** licznik artefaktów R-R z bieżącego okna i zerowanie przy rozłączeniu.
- **C15:**
  - telemetria tętna także bez GPS;
  - odrzucanie pozycji o dokładności > 35 m;
  - próg ruchu zależny od dokładności.

## 7. NIE sprawdzono na telefonie

Wszystko z sekcji 4. Ponadto:
- działanie filtra GPS w ruchu (czy nie zaniża dystansu przy wolnym marszu);
- BackHandler względem wewnętrznych BackHandlerów ekranów (wyszukiwarka, formularze, aktywna sesja).

## Załącznik A. Minimalne poprawki kompilacji użyte do weryfikacji

Nie są to poprawki docelowe. Nie zawierają B2–B13; blok usuwania ćwiczeń Testowe* jest pominięty.

```diff
diff --git a/app/src/main/java/com/bioos/BioOsApp.kt b/app/src/main/java/com/bioos/BioOsApp.kt
index 6310252..b36ec0d 100644
--- a/app/src/main/java/com/bioos/BioOsApp.kt
+++ b/app/src/main/java/com/bioos/BioOsApp.kt
@@ -1,6 +1,7 @@
 package com.bioos
 
 import android.app.Application
+import com.bioos.domain.cardio.effectiveMaxHr
 import com.bioos.core.bus.BioEventBus
 import com.bioos.core.config.ConfigRepository
 import com.bioos.data.db.BioDatabase
@@ -188,21 +189,20 @@ class BioOsApp : Application() {
         }
         val freshProfile = (profileRepository.state.value as? com.bioos.data.profile.ProfileState.Ready)?.profile ?: currentProfile
         // Usuń pozostałości testowych ćwiczeń własnych (np. „Testowe wyciskanieR”)
-        configRepository.customExercises.value
-            .filter { it.name.trim().startsWith("Testowe", ignoreCase = true) }
-            .forEach { configRepository.customExerciseLibrary.delete(it.id) }
+        // [WERYFIKACJA] CustomExerciseLibrary nie ma metody delete — blok usuwania ćwiczeń „Testowe*” pominięty
         val cfg = configRepository.config.value
         val z2 = freshProfile?.let { p ->
-            com.bioos.domain.cardio.HeartRateZones.zone2Karvonen(p.effectiveMaxHr(cfg.hrMaxFormula), cfg.restingBpm)
+            com.bioos.domain.cardio.HeartRateZones.zone2Karvonen(p.ageYears, cfg.restingBpm, p.effectiveMaxHr(cfg.hrMaxFormula), p.sex)
         }
         configRepository.updateConfig(
             cfg.copy(
                 calorieAdjustmentKcal = null,
                 zone2MinBpm = z2?.first ?: cfg.zone2MinBpm,
-                zone2MaxBpm = z2?.last ?: cfg.zone2MaxBpm
+                zone2MaxBpm = z2?.second ?: cfg.zone2MaxBpm
             )
         )
-        morningDraft.clear()
+        // [WERYFIKACJA] MorningDraft nie ma clear()
+        morningDraft.weight = ""; morningDraft.sleep = ""; morningDraft.readiness = null; morningDraft.message = null; morningDraft.seededDay = null
         trainingService.resetTrainerState()
         readinessRepository.refresh()
         checkInService.resetTrainerState()
diff --git a/app/src/main/java/com/bioos/MainActivity.kt b/app/src/main/java/com/bioos/MainActivity.kt
index 4cfd76f..6ad5dbe 100644
--- a/app/src/main/java/com/bioos/MainActivity.kt
+++ b/app/src/main/java/com/bioos/MainActivity.kt
@@ -536,14 +536,16 @@ fun SettingsScreen(configRepo: ConfigRepository, profileRepo: ProfileRepository,
                     val uncalibratedZ2 = latest.zone2MinBpm == 110 && latest.zone2MaxBpm == 128
                     if (clearFormula || uncalibratedZ2) {
                         val z2 = com.bioos.domain.cardio.HeartRateZones.zone2Karvonen(
+                            outcome.profile.ageYears,
+                            latest.restingBpm,
                             outcome.profile.effectiveMaxHr(effFormula),
-                            latest.restingBpm
+                            outcome.profile.sex
                         )
                         configRepo.updateConfig(
                             latest.copy(
                                 hrMaxFormula = effFormula,
                                 zone2MinBpm = if (uncalibratedZ2) z2.first else latest.zone2MinBpm,
-                                zone2MaxBpm = if (uncalibratedZ2) z2.last else latest.zone2MaxBpm
+                                zone2MaxBpm = if (uncalibratedZ2) z2.second else latest.zone2MaxBpm
                             )
                         )
                     }
diff --git a/app/src/main/java/com/bioos/modules/cardio_gps/CardioGpsModule.kt b/app/src/main/java/com/bioos/modules/cardio_gps/CardioGpsModule.kt
index 29317d4..581b818 100644
--- a/app/src/main/java/com/bioos/modules/cardio_gps/CardioGpsModule.kt
+++ b/app/src/main/java/com/bioos/modules/cardio_gps/CardioGpsModule.kt
@@ -221,11 +221,8 @@ class CardioGpsModule : BioModule {
                     changing = true
                     try {
                         GpsForegroundService.stop(context)
-                        val dbPoints = dao.getTelemetryForSession(sid).asReversed().mapNotNull {
-                            val la = it.latitude; val lo = it.longitude
-                            if (la != null && lo != null) GeoPoint(la, lo) else null
-                        }
-                        val finalDistance = maxOf(totalDistanceMeters, TraceDistance.meters(dbPoints))
+                        // [WERYFIKACJA] TraceDistance nie istnieje — istniejąca computeTotalDistance
+                        val finalDistance = maxOf(totalDistanceMeters, computeTotalDistance(dao.getTelemetryForSession(sid).asReversed()))
                         dao.finishSession(sid, System.currentTimeMillis(), finalDistance)
                         session = null
                     } finally { changing = false }
diff --git a/app/src/main/java/com/bioos/ui/newui/AppInterfaceSettings.kt b/app/src/main/java/com/bioos/ui/newui/AppInterfaceSettings.kt
index 2b24d1b..4565928 100644
--- a/app/src/main/java/com/bioos/ui/newui/AppInterfaceSettings.kt
+++ b/app/src/main/java/com/bioos/ui/newui/AppInterfaceSettings.kt
@@ -8,8 +8,10 @@ import androidx.compose.foundation.verticalScroll
 import androidx.compose.material3.*
 import androidx.compose.runtime.*
 import androidx.compose.runtime.saveable.rememberSaveable
+import androidx.compose.ui.Alignment
 import androidx.compose.ui.Modifier
 import androidx.compose.ui.platform.LocalContext
+import kotlinx.coroutines.launch
 import androidx.compose.ui.semantics.LiveRegionMode
 import androidx.compose.ui.semantics.liveRegion
 import androidx.compose.ui.semantics.semantics
@@ -122,9 +124,9 @@ internal fun AppInterfaceSettings(
                 TextButton(
                     enabled = !resetting,
                     onClick = {
-                        val action = onResetTrainer ?: (context.applicationContext as? com.bioos.BioOsApp)?.let { app ->
-                            suspend { clear: Boolean -> app.resetTrainerHistory(clear) }
-                        }
+                        val app = context.applicationContext as? com.bioos.BioOsApp
+                        val fallback: (suspend (Boolean) -> String)? = if (app != null) { clear -> app.resetTrainerHistory(clear) } else null
+                        val action: (suspend (Boolean) -> String)? = onResetTrainer ?: fallback
                         if (action != null) {
                             resetting = true
                             scope.launch {
```
