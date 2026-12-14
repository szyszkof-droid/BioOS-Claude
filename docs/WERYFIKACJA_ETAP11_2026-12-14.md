# Weryfikacja Etapu 11: szlif modułu „Trening”, Atlasu i Cardio (`fa536e4`)

**Gałąź:** `origin/work/phase11-training-polish` @ `fa536e4`, rodzic `ca28321` (= `main`). 1 commit, 25 plików (+961/−103), bez zmian w Gradle/AGP i bez migracji Room. Nowe: `StrengthRestTimer` (+ odbiornik w manifeście), `Phase11TrainingPolishTest`.

**Kiedy:** 14.12.2026, 18:30–19:15.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE scalone.** Bramka Gradle jest czerwona: testy jednostkowe się nie kompilują (4 błędy w 2 plikach testowych). Kod aplikacji kompiluje się, a `assembleGpt` przechodzi.

Na telefonie (APK z `fa536e4`) wszystkie sprawdzone poprawki działają z jednym wyjątkiem: „Wstecz” w Atlasie (Drobne 9) nie działa na ścieżkach z Treningu.

`main` zostaje na `ca28321`.

## Bramka (czysta kopia `fa536e4`, po `./gradlew --stop`, `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest` (całość) | ✗ **BUILD FAILED** — `:app:compileDebugUnitTestKotlin` |
| `testGptUnitTest --tests "*GptCatalogTest" --tests "*Phase11*"` | ✗ **BUILD FAILED** — `:app:compileGptUnitTestKotlin` (te same błędy) |
| `SettingsNavigationTest` osobno | ✗ **BUILD FAILED** (te same błędy) |
| `assembleGpt` | ✓ BUILD SUCCESSFUL, APK 18:36:41 |

Testy nie uruchomiły się, więc liczby to 0 / 0 / 0. Bramkę w tle zatrzymało środowisko z powodu braku pamięci na komputerze. Osierocony skrypt dokończył jednak krok 4 (`assembleGpt` → „BUILD SUCCESSFUL in 33s”) i zatrzymał demony Gradle.

**Dokładny log błędu** (identyczny w krokach 1–3):

```
> Task :app:compileDebugUnitTestKotlin FAILED
e: file:///C:/Gry/gpt%20bioos%20najnowsze/wt-p11/app/src/test/java/com/bioos/ui/TodayBaselineLayoutTests.kt:69:96 No value passed for parameter 'onOpen'.
e: file:///C:/Gry/gpt%20bioos%20najnowsze/wt-p11/app/src/test/java/com/bioos/ui/TodayBaselineLayoutTests.kt:69:103 Argument type mismatch: actual type is 'kotlin.Function0<kotlin.Unit>', but 'kotlin.Boolean' was expected.
e: file:///C:/Gry/gpt%20bioos%20najnowsze/wt-p11/app/src/uiTests/java/com/bioos/ui/NewTodayTests.kt:51:195 No value passed for parameter 'onOpen'.
e: file:///C:/Gry/gpt%20bioos%20najnowsze/wt-p11/app/src/uiTests/java/com/bioos/ui/NewTodayTests.kt:51:202 Argument type mismatch: actual type is 'kotlin.Function0<kotlin.Unit>', but 'kotlin.Boolean' was expected.
```

**Przyczyna:**
- W `NewTodayScreen.kt:55` nowy parametr `sessionActive: Boolean = false` dopisano na końcu konstruktora `NewTrainingState`, **po** `onOpen: () -> Unit`.
- Testy budują stan z lambdą końcową: `NewTrainingState(null, null, null, BioTone.NEUTRAL, false) {}`.
- Lambda wiąże się teraz z ostatnim parametrem (`Boolean`), a `onOpen` zostaje bez wartości.
- `TodayModule` przekazuje parametry po nazwie, dlatego kod aplikacji się kompiluje.

**Proponowana poprawka (1 linia, kod aplikacji, testy bez zmian):** przesunąć `sessionActive` przed `onOpen`. Diff w `C:\Gry\gpt bioos najnowsze\phase11_test_compile_fix.diff`:

```diff
-class NewTrainingState(val summary: String?, val weekNote: String?, val hint: String?, val hintTone: BioTone, val loading: Boolean, val onOpen: () -> Unit, val sessionActive: Boolean = false)
+class NewTrainingState(val summary: String?, val weekNote: String?, val hint: String?, val hintTone: BioTone, val loading: Boolean, val sessionActive: Boolean = false, val onOpen: () -> Unit)
```

Poprawki **nie sprawdzono** Gradle'em: komputer miał mało wolnej pamięci (3,3 GB z 32 GB), a środowisko zatrzymało bramkę. Wymaga ponownej bramki.

## Przegląd kodu przed bramką

- **Usuwanie sesji siłowej:**
  - `deleteStrengthSession` w jednej transakcji kasuje serie sesji i wiersz `workout_sessions` tylko dla `type = 'STRENGTH'`; typ jest zapisywany jako `SessionType.name`;
  - zapisy tętna sesji kasuje `ForeignKey.CASCADE`.
- **Usuwanie własnego ćwiczenia:** `CustomExerciseLibrary.delete` usuwa jedną pozycję i odwołania do niej w zamiennikach innych własnych ćwiczeń. Serie w historii zostają.
- **Alarm przerwy:**
  - `StrengthRestTimer`: `setExactAndAllowWhileIdle`, a bez zgody `setAndAllowWhileIdle`; kanał `IMPORTANCE_HIGH`, neutralna treść, `VIBRATE` i `SCHEDULE_EXACT_ALARM` w manifeście;
  - alarm anulują: „Pomiń”, `clearRestState` (koniec, anulowanie, cofnięcie ostatniej serii, gdy nic nie zostaje).
- **„Dlaczego ten ciężar”:** `StrengthFormat.polishReason` zamienia kropkę dziesiętną na przecinek tylko w uzasadnieniu progresji (bez dat).

## Telefon (APK `fa536e4` z kopii bramki, zainstalowany 18:37:23, „Rewizja kodu: fa536e4”)

| Punkt | Wynik |
|---|---|
| **Ważne 1: timer przerwy** | ✓ Po zapisie serii alarm `RTC_WAKEUP` w `dumpsys alarm`, potem HOME (aplikacja w tle). Po 60 s (18:48:26):<br>• powiadomienie „Przerwa zakończona · Czas na kolejną serię.” (kanał `strength_rest_timer`, ważność wysoka);<br>• wibracja systemowa 610 ms i wzór aplikacji 646 ms.<br>Stuknięcie otwiera ekran aktywnej serii, powiadomienie znika. „Pomiń” → alarmy aplikacji 1 → 0. „Zakończ trening” → 1 → 0 |
| **Ważne 2 i Drobne 19: limit ciężaru** | ✓ 99999 i 501 → „Podaj realistyczny ciężar (maks. 500 kg).”, zapis wyłączony; 500 dozwolone. 500 kg przy zaleceniu 25 kg → okno „Potwierdź ciężar · Wpisano 500 kg — to ponad 2× zalecany ciężar (25 kg). Na pewno zapisać?” [Popraw / Zapisz]. 0 kg → „Wpisano 0 kg przy ćwiczeniu z zalecanym obciążeniem (25 kg)…”. „Popraw” niczego nie zapisuje („Czas sesji · —”) |
| **Ważne 3: cofanie, edycja, anulowanie, usuwanie** | ✓ szczegóły w kolejnych wierszach |
| — „Cofnij ostatnią serię” | ✓ „Cofnięto ostatnią serię (Rozpiętki na maszynie (Butterfly)).”, w sesji 2 → 1 seria |
| — edycja serii w sesji (ołówek) | ✓ okno „Edytuj serię” [Usuń serię / Anuluj / Zapisz]. Walidacja: 600 kg → „! Podaj realistyczny ciężar (maks. 500 kg).”, RIR 11 → „! RIR (zapas powtórzeń) musi być w zakresie 0–10.”, zapis wyłączony. 12 → 11 powt. → „Zaktualizowano serię: 22,5 kg × 11 (RIR 2).” |
| — anulowanie | ✓ „Anuluj trening (usuń sesję)” → „Anulować trening? Wszystkie zapisane serie tej sesji zostaną trwale usunięte. Dzień planu pozostanie bez zmian.” [Wróć / Usuń sesję] → „Anulowano i usunięto sesję treningową.”, alarmy 0, plan „Dzień 1 z 3” |
| — edycja w podsumowaniu | ✓ 22,5 × 12 → × 10: tonaż 270 → 225 kg, „Powtórzenia · 10” |
| — „Usuń sesję” w podsumowaniu | ✓ „Usunąć sesję treningową? Sesja i wszystkie jej serie zostaną trwale usunięte z historii. Tej operacji nie można cofnąć.” → historia bez tej sesji |
| — **stara sesja testowa 14.12 15:05** | ✓ **usunięta** nowym „Usuń sesję” (8 min 1 s, 520 kg, Butterfly 22,5 × 12 i 25 × 10) → „Historia sesji (0)”, Postępy → Historia „Brak zakończonych sesji…” |
| **Ważne 4 i Drobne 11: bieżnia** | ✓ 5,5 km/h, nachylenie „6,,0”, tętno 130 → „Podaj prędkość (0,5–25 km/h), nachylenie (0–30%) oraz śr. tętno (50–220 bpm).”, nic nie zapisane. Poprawny wpis → „14.12.2026 · 5,5 km/h · 6,0% · 130 bpm”. „Usuń” → „Usunąć sesję bieżni? Sesja z dnia 14.12.2026 (5,5 km/h, 6,0%) zostanie usunięta.” [Anuluj / Usuń]. Po usunięciu lista pusta i znika „Zapisano sesję … ✓” |
| **Ważne 5, 6 i Drobne 17: własne ćwiczenie** | ✓ szczegóły w kolejnych wierszach |
| — błędne tempo | ✓ „abc” → pomarańczowe „! Niepoprawne tempo. Użyj 4 wartości rozdzielonych myślnikiem, np. 3-1-1-0 lub 3-0-X-0.” |
| — wyjście ze zmianami | ✓ „Wstecz” ze zmianą → „Niezapisane zmiany · Wprowadzone dane ćwiczenia nie zostały zapisane.”: przy błędnym formularzu [Odrzuć / Zostać], przy poprawnym „Anuluj” → [Odrzuć / Zostać / Zapisz] |
| — „Usuń ćwiczenie” | ✓ „Usunąć własne ćwiczenie? Ćwiczenie „Testowe wyciskanieR” zostanie usunięte z listy własnych. Zapisane serie w historii pozostaną bez zmian.” → **„Testowe wyciskanieR” usunięte**, zostało tylko „Wyciskanie hantli na skosie 30°” |
| Odmiana „serie” | ✓ Dziś „Full Body A (dzień 1 z 3) • 7 ćwiczeń, 23 serie”; Siła „Dopasowano do limitu 75 min (−4 serie; bazowo ~86 min)”; historia „2 serie” |
| Limit 45 min | ✓ „Nie mieści się w 45 min (minimum 2 serie na ćwiczenie) — szac. ~48 min (przycięto −13 serii).” Przywrócono 75 min |
| „Dlaczego ten ciężar” | ✓ „Pierwsze podejście: konserwatywny ciężar startowy (47,5 kg) i 9 powt. Po sesji ciężar zostanie dobrany na podstawie wyniku.” |
| Dziś w trakcie sesji | ✓ „Kontynuuj trening” |
| Plan w trakcie sesji | ✓ baner „SESJA W TOKU · Czas: 06:21 · Zapisane: 1 seria · • Rozpiętki na maszynie (Butterfly) · 1 seria” |
| „Kontynuuj trening” | ✓ wraca do ostatniego ćwiczenia (Butterfly „Seria 2”), nie do przysiadu z planu |
| Pierwsza seria | ✓ „Przerwa przed serią: — · Szczyt: —” |
| Pole ciężaru po zapisie | ✓ „22,5” (przecinek) zamiast „25.0” |
| Historia sesji | ✓ wiersz „8 min · 2 serie · 520 kg” |
| **Atlas: „Wstecz” zamyka najpierw kartę** | ✗ **nie działa na ścieżkach z Treningu.** Z karty „i” → „Otwórz w Atlasie” oraz z wyboru ćwiczenia → „Atlas ćwiczeń” (+ inne ćwiczenie z listy) pierwsze „Wstecz” zamyka cały Atlas. Warunek `BackHandler(enabled = panelOpen && (parentKeys.isNotEmpty() \|\| openedFor == null))` (`NewAtlasRoute.kt:114`) działa tylko, gdy Atlas otwarto bez konkretnego ćwiczenia, a obie ścieżki z Treningu otwierają go dla ćwiczenia |
| Wstecz z Cardio | ✓ Dziś → Trening (Siła) → Cardio → „Wstecz” = Dziś (bez kroku przez Siłę) |
| Mapa Cardio | ✓ przeciągnięcie jednym palcem po mapie przewija stronę (o 560 px); przycisk „Przesuwaj mapę” → „Przesuwanie mapy: wł.” (strona stoi, palec przesuwa mapę) i z powrotem |
| Karta Cardio | ✓ ujednolicona: bez niebieskich tekstów, kolory BioOS |
| Powiadomienie GPS | ✓ „Sesja GPS trwa · Trwa zapis trasy i tętna. Zakończ w zakładce Cardio.” |
| H9 po końcu sesji | ✓ „Zakończ GPS” i „Zakończ trening”: powiadomienie „Wyszukiwanie pasa H9…” znika od razu, `BioLog` „Polar H9: rozłączono na żądanie” |
| `BioLog` | ✓ „Siła: zapisano / zaktualizowano / cofnięto serię”, „anulowano i usunięto sesję”, „zakończono sesję”, „zaktualizowano serię w historii”, „usunięto sesję treningową”, „Bieżnia: zapisano / usunięto sesję”, „Cardio GPS: rozpoczęto / zakończono / usunięto sesję”. Brak błędów i wyjątków aplikacji w logcat |
| **Etap 10: „23 serie” na Dziś** | ✓ |
| **Etap 10: okno kroków** | ✓ „Kroki dziś: 0 · Odczyt z zapisanego stanu…”; w kodzie drugi wariant tekstu też bez „(TYPE_STEP_COUNTER)” |
| **Etap 10: błąd nad przyciskiem** | ✓ `today:checkin`, sen 25 → „Zapisz poranek”: „Sen: podaj liczbę godzin od 0 do 16.” także w pasku tuż nad przypiętym przyciskiem. Wyjście: „Niezapisane zmiany” → „Odrzuć”, nic nie zapisane |
| **Etap 10: komunikaty H9** | ✓ „Połącz” bez paska: „Szukanie Polar H9…”, „Łączenie z paskiem — zwilż elektrody i załóż pas.”. Po 3 próbach (19:09:38) zostaje tylko „Nie znaleziono pasa H9 — sprawdź, czy jest założony i zwilżony.” i „Połącz”; zielony napis znika, powiadomień brak |

### Uwagi drobne (nowe, nie blokują)

1. **Atlas „Wstecz”** — jak wyżej. Propozycja: przy otwartej karcie innego ćwiczenia niż `openedFor` zamykać najpierw kartę; przy karcie `openedFor` można zostawić powrót do planu.
2. **Podwójna wibracja na koniec przerwy.** Kanał powiadomienia ma własny wzór wibracji, a `notifyDone` dodatkowo woła `vibrateDone`: 610 ms + 646 ms jedna po drugiej. Wystarczy jedna.
3. **Alarm po „Cofnij ostatnią serię”.** Gdy w sesji zostają inne serie, alarm przerwy po cofniętej serii nie jest anulowany ani przestawiany: `undoLastSet` woła `clearRestState()` tylko przy pustej sesji. Powiadomienie „Przerwa zakończona” przyjdzie wtedy dla serii, której już nie ma. Wniosek z kodu; na telefonie cofałem po „Pomiń”, więc alarmu nie było.
4. **„Cofnij ostatnią serię” bez potwierdzenia** (jedno stuknięcie usuwa serię). Dopuszczalne przy jasnym komunikacie, do decyzji.
5. **Pełny check-in bez zapisanego poranka.** Przypięty przycisk to „Pomiń dziś”, także po wpisaniu wartości. „Zapisz i wróć” pokazuje się dopiero przy istniejącym wpisie.

## Sprzątanie i stan końcowy

- **Usunięte (nowymi przyciskami):**
  - stara sesja siłowa 14.12 15:05;
  - 2 sesje siłowe z tej weryfikacji (jedna przez „Anuluj trening”, druga przez „Usuń sesję”);
  - wpis bieżni;
  - 2 sesje GPS;
  - ćwiczenie „Testowe wyciskanieR”.
- **Stan:**
  - „Historia sesji (0)”, Postępy → Historia bez sesji, lista „Ostatnie” pusta;
  - własne ćwiczenia: tylko „Wyciskanie hantli na skosie 30°”;
  - plan „Dzień 1 z 3 · Full Body A”, limit 75 min, „Słabszy dzień” wyłączony;
  - GPS: „Brak zapisanych sesji”, bieżnia bez wpisów.
- **Nie zapisano:** zmian w formularzu własnego ćwiczenia, poranka (dziennik i poranek 14.12 puste, ostatnia waga 80,0 kg z 29.11).
- **Telefon:** H9 rozłączony, brak powiadomień, alarmów i usług aplikacji.
- **Zainstalowana wersja:** na vivo **zostaje APK z `fa536e4`** (nie z `main`). Schemat bazy jest bez zmian, więc powrót do `main` albo instalacja poprawionej wersji nie wymaga migracji.

## NIE sprawdzono na telefonie

- **Ekranu blokady.** Telefon ma PIN, którego nie wpisuję, więc test tła zrobiłem przez HOME. Treść powiadomienia jest publiczna (`VISIBILITY_PUBLIC`), ale jego widoku na zablokowanym ekranie nie oglądałem.
- **Alarmu przy dłuższym uśpieniu telefonu (Doze)** i przy odebranej zgodzie na dokładne alarmy (zgoda przyznana).
- **Alarmu po „Cofnij ostatnią serię”** przy pozostałych seriach (uwaga 3, tylko kod).
- **Komunikatu błędu przy „Zapisz i wróć”** (wymaga zapisanego poranka; ten sam pasek co przy „Pomiń dziś”).
- **Prawdziwego tętna z H9 i bieżni FTMS**, trasy GPS na zewnątrz.
- **Testów jednostkowych** — nie skompilowały się.
