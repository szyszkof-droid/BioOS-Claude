# Weryfikacja Etapu 13: polish Ustawień i Produktów (`09fd98d`)

**Gałąź:** `origin/work/phase13-settings-products-polish`, rodzic `a0bcb71` (= `main`).
- Commit Leada `09fd98d` zmienia 34 pliki (+505/−135).
- Gradle i Room są bez zmian (schemat v37).
- Nowy test: `Phase13SettingsProductsPolishTest` (8 testów).
- Etap odpowiada na raport `TEST_USTAWIENIA_PRODUKTY_2026-12-17.md` (Ważne 1–4, Drobne 1–22).

**Kiedy:** 17.12.2026, 18:20–20:00.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE scalone. `main` zostaje na `a0bcb71`.**

1. **Bramka jest czerwona.** W pełnym `testDebugUnitTest` 2 testy z 2772 nie przechodzą.
   - Oba są w `SettingsNavigationTest` i szukają starej etykiety „Dolny/Górny próg strefy 2”.
   - Commit zmienił ją na „… zakresu cardio”, a test poprawił tylko w etykiecie HRmax.
   - Po samej poprawce etykiet w teście bramka jest zielona (dane niżej).
2. **Migawka przed resetem trenera w praktyce nie powstaje** (nowe Ważne 2).
   - `saveUndoSnapshot` zapisuje do katalogu `databases/bioos_restore`.
   - Ten katalog tworzy tylko `prepare()`, czyli przywracanie bazy z pliku.
   - Na telefonie, na którym nikt nie przywracał kopii, reset przejdzie bez migawki. Okno potwierdzenia obiecuje coś innego.
3. **Regresja znacznika jakości** (nowe Ważne 3). Poprawne wpisy z baz referencyjnych z alkoholem dostają „⚠ kcal nie zgadza się z makroskładnikami”. Na vivo widać to przy USDA „Wino czerwone”, 85 kcal.

Wszystkie punkty z polecenia sprawdzone na vivo działają (tabela „Telefon”). Poprawki są gotowe jako dwa diffy (sekcja „Poprawki”).

## Bramka

Czysta kopia `09fd98d`, po `./gradlew --stop`, z `--rerun-tasks`.

| Komenda | Wynik (uruchomione / zaliczone / nieudane / pominięte) |
|---|---|
| `testDebugUnitTest` (całość) | ✗ **2772 / 2752 / 2 / 18** |
| nieudane | `SettingsNavigationTest.zmianaHrmaxPrzeliczaPodgladAZapisProgówWymagaPotwierdzenia`: „Failed to assert … could not find any node … 'Dolny próg strefy 2'” |
| | `SettingsNavigationTest.otwarcieUstawienOddzielnyZapisProfiluIProgówOrazAnulowanieEksportu`: „Failed to perform text input … 'Dolny próg strefy 2'” |
| w tym zielone | `Phase13SettingsProductsPolishTest` 8/8, `Phase12ProgressAndDietUxTest` 12/12, `RoutesTest` 18/18, `AiParsersTest` 25/25, `BodyRepositoryTest` 14/14, `AndroidRegexSafetyTest` 4/4, `CoachNavigationTest` 2/2, `TrainingPlanNavigationTest` 6/6, `SexTest` 14/14 |
| `testGptUnitTest` (całość) | ✗ 2780 / 2386 / **376** / 18. **Te same 376 błędów jest na `main` `a0bcb71`** (2772 / 2378 / 376 / 18): porównanie list nazw testów daje zbiory identyczne |
| przyczyna 376 błędów | środowisko testów wariantu gpt, np. 258 × „Unable to resolve activity for Intent … LAUNCHER”, 28 × „WorkManager is not initialized properly” |
| w tym zielone (gpt) | `GptCatalogTest` 1/1, `Phase13…` 8/8, `Phase12…` 12/12 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | ✗ 9 / 7 / 2 |
| `assembleGpt` | ✓ BUILD SUCCESSFUL (APK 18:36:07, 129 397 346 B) |
| **`09fd98d` + sama poprawka etykiet w teście** (`phase13_test_fix.diff`) | ✓ `testDebugUnitTest` **2772 / 2754 / 0 / 18**; `SettingsNavigationTest` na zimno 9/9; `testGptUnitTest` z tymi samymi 376 błędami co `main` |
| **`09fd98d` + wszystkie poprawki** (`phase13_followup_fix.diff`) | ✓ `testDebugUnitTest` **2773 / 2755 / 0 / 18** (`Phase13…` 9/9, `RoutesTest` 18/18, `SettingsNavigationTest` 9/9, `SquatHistoryTest` 2/2); `SettingsNavigationTest` na zimno 9/9; `testGptUnitTest` 2781 / 2387 / 376 / 18, zbiór błędów identyczny jak na `main`; `assembleGpt` ✓ |
| przebieg pośredni | Wcześniejszy przebieg pełnego `testDebugUnitTest` z poprawkami: jednorazowo padł `SquatHistoryTest`. To ten sam niestabilny test UI co w Etapie 9. Osobno przeszedł 2× 2/2, a w końcowym pełnym przebiegu też przeszedł |

Dotychczasowa bramka uruchamiała w wariancie gpt tylko `GptCatalogTest` i testy etapu. Pełny `testGptUnitTest` nie przechodzi od dawna i nie jest to regresja Etapu 13. Warto to rozwiązać osobnym zadaniem.

## Telefon

APK `09fd98d`, zainstalowany 18:37:28. Ekran „Interfejs i aplikacja” pokazuje:
- „5.0.0-BioOS-GPT”;
- „Data kompilacji: 17.12.2026 18:35”;
- „Rewizja kodu: 09fd98d”.

| Punkt z polecenia | Wynik |
|---|---|
| **Ustawienia: dolny pasek** | ✓ W Ustawieniach i ich podstronach (np. Tętno i kalorie) żadna zakładka nie jest podświetlona. Na ekranie Dziś „DZIŚ” jest zielone (porównanie zrzutów). Uwaga: Drobne 4 |
| **Modele AI: „Groq”** | ✓ czip „Groq”, bez „(Darmowy)” |
| **Usuwanie klucza API** | ✓ W edytorze klucza Gemini (tylko zrzuty ekranu, bez „Pokaż”) jest „Usuń zapisany klucz”. Otwiera okno „Usunąć zapisany klucz API? Usunięcie klucza dla Google Gemini wyłączy funkcje AI korzystające z tego dostawcy do czasu wpisania nowego klucza.” z przyciskami [Anuluj] i czerwonym [Usuń klucz]. Okno zamknięte systemowym „Wstecz”; „Klucz API zapisany” został. Ścieżki kasowania klawiaturą nie testowałem (Drobne 1) |
| **„Jakie dane idą do AI?”** | ✓ Opis posiłku: „W Kuchni nagranie audio jest rejestrowane lokalnie i wysyłane do transkrypcji (STT) do wybranego dostawcy (Gemini lub Groq Whisper)”. Nowe pozycje: „Zdjęcia etykiety produktu („Dodaj ze zdjęć”)”, „Szacowanie produktu, wagi sztuki i mikroelementów” („Oszacuj AI”), „Asystent kuchenny i dyktowanie w Kuchni” (STT i propozycja przepisu), „Przepis (tekst, link URL, tłumaczenie), jadłospis i propozycja posiłku” |
| **Tętno i kalorie: tabela 5 stref** | ✓ Z2 134–145 bpm ma zwykły kolor. Na niebiesko zostały tylko „Zapisany zakres cardio (cel tlenowy) 123–137 bpm” i „Zakres treningowy · Karvonen 50–62% HRR 123–137 bpm”. Pola nazywają się „Dolny/Górny próg zakresu cardio”. Ekran „Wybierz wzór HRmax” ma tę samą tabelę, też bez niebieskiej Z2 |
| **Baner błędu i podświetlenie pól** | ✓ Puste „Tętno spoczynkowe”, potem „Zapisz ustawienia”: karta ostrzeżenia „! Progi tętna wymagają dodatnich liczb całkowitych. Korekta kcal może być liczbą całkowitą lub pozostać pusta.” jest bezpośrednio nad przyciskiem i widoczna bez przewijania, a pole ma czerwoną ramkę. Nic nie zapisano: po wyjściu z Ustawień i powrocie dalej 64 bpm, progi 123/137, 118, 155, korekta pusta |
| **Głos** | ✓ „Wybrany głos: Głos polski (offline · ODA)”. Lista: „Głos polski #1 (offline · ODA)”, „#2 (offline · BMG)”, „#3 (sieciowy · ODA)” … „#10 (offline · AFB)”. Nic nie wybierałem |
| **Kopia i eksport: przywracanie** | ✓ karta z ostrzegawczą ramką i etykietą „ODTWARZANIE BAZY · ZASTĘPUJE BIEŻĄCE DANE”, opis „Podmienia całą lokalną bazę danych (przed podmianą tworzona jest migawka do cofnięcia).”, czerwony przycisk „Wybierz kopię SQLite” |
| **Folder kopii automatycznych** | ✓ „Najpierw wybierz folder kopii powyżej, aby włączyć kopie automatyczne.” |
| **CSV z datą** | ✓ „Dziennik posiłków i makro” otwiera systemowy zapis z nazwą `bioos_dieta_dziennik_20261217.csv`. Anulowałem; plików nie przybyło |
| **Preferencje: bazy referencyjne** | ✓ „Wbudowane bazy referencyjne”: USDA (SR Legacy) 6781, Matvaretabellen 2026 2114, CIQUAL 2020 2294, „Polska baza Open Food Facts: 23601 produktów (offline + cotygodniowe paczki delta)” |
| **Aplikacja: wersja i daty** | ✓ wersja bez „BIOGem”. OFF: „zrzut bazowy z 22.11.2026 … W zrzucie bazowym: 21967 produktów OK, 1015 z ostrzeżeniem „dane niespójne w OFF” (razem 22982). Aktualnie w bazie na telefonie: 23601 (uwzględnia cotygodniowe paczki zmian delta OFF).” |
| **CIQUAL_NOTICE** | ✓ „Źródło: … pobrane 20.11.2026”, „Właściciel: ANSES (… sécurité sanitaire …)”, „Cytowanie: …”, bez roboczej uwagi |
| **Reset historii trenera** | ✓ Sekcja jest na dole, z ostrzegawczą ramką i czerwonym przyciskiem, z pełną listą: sesje siłowe, cardio z trasami GPS, plan i blok, korekty objętości, check-in, HRV, ręczna korekta kalorii. Okno ma tę samą listę, obietnicę migawki i czerwony przycisk „Resetuj historię”. Zamknięte „Wstecz”, **resetu nie wykonałem** (dane produkcyjne). Migawka: Ważne 2 |
| **Produkt z niespójnymi kcal** | ✓ Testowy „ZZ Test P13”, B 10 / T 5 / W 20. Przy kcal 950: czerwone pole „Kalorie (kcal)” i „Kalorie na 100 g: od 0 do 905.”. Przy kcal 500, przed zapisem: „Niespójne kalorie i makroskładniki — Liczby się nie zgadzają: 500 kcal, ale makro (B/W/T) dają ok. 165 kcal (różnica 67%)… możesz zapisać produkt mimo ostrzeżenia.” z przyciskami [Wróć do edycji] i [Zapisz mimo to]. „Wróć” zostawia ⚠ w formularzu. „Zapisz mimo to” daje „Zapisano: ZZ Test P13. ⚠ …” |
| **Znacznik na karcie** | ✓ czerwony znacznik „kcal nie zgadza się z makroskładnikami” i ostrzegawcza ramka karty |
| **Usuwanie produktu** | ✓ „Usunąć produkt? „ZZ Test P13” zniknie z Twojej bazy produktów. Wpisy w dzienniku żywienia zostają bez zmian.”, po potwierdzeniu znów 90 produktów |
| **Twoje produkty a nowy znacznik** | ✓ żaden z 90 produktów nie dostał „kcal nie zgadza się”. Są tylko 2 wcześniejsze „dane niespójne w OFF” (Nescafé Crema, Ser złoty mazur) |
| **Pływające przyciski** | ✓ Na dole listy Produktów jest wolne miejsce pod „Więcej”, więc „Skanuj kod” i „Dodaj własny” nie zasłaniają kart. Pełna lista „Wszystkie produkty (90)” nie ma pływających przycisków. Na pierwszej karcie u góry listy „Dodaj własny” nadal zasłania „Usuń” do pierwszego przewinięcia (tak jak przed zmianą) |
| **Bez mylących ✓ / !** | ✓ „Dodaj ze zdjęć”, „Zjedzone”, „Gotuj” bez ✓. „! Sprawdzone” zastąpione przez „Potwierdź” (bez „!”) |
| **kcal na porcję na karcie dania** | ✓ Testowe „ZZ Danie P13” (Banan, surowy 200 g, 2 porcje): „178 kcal · B 2 g • 2 porcje (89 kcal, B 1 g/porcję)” |
| **„Wstecz” w „Nowe danie”** | ✓ Z wpisaną nazwą: „Odrzucić niezapisane zmiany? Wprowadzone dane nie zostały jeszcze zapisane.” [Zostań] [Odrzuć]; „Zostań” zachowuje formularz. Pusty formularz i edycja bez zmian zamykają się bez pytania. Danie usunięte z potwierdzeniem („Usunąć „ZZ Danie P13”? Wpisy w dzienniku zostają bez zmian.”), znów 0 dań |
| Logcat | ✓ 53 046 linii: **0 × „AIza”**, 0 linii „key=” z PID aplikacji, 0 × `FATAL EXCEPTION`, 0 × ANR. Z aplikacji tylko `E qdgralloc` i ostrzeżenia `WindowOnBackDispatcher`. **0 wywołań AI** |

## Nowe uwagi

### Ważne

**1. Czerwona bramka: nieaktualne etykiety w `SettingsNavigationTest`** (opis w „Werdykcie”). Poprawka: `phase13_test_fix.diff`, 6 linii.

**2. Migawka przed resetem nie powstaje, dopóki nie istnieje katalog `bioos_restore`.**
- `DatabaseRestore.saveUndoSnapshot` używa `directory(context)` bez `mkdirs()`. Katalog tworzy wyłącznie `prepare()`, czyli wybór pliku do przywrócenia.
- `DatabaseSnapshot.create` → `SQLiteDatabase.openOrCreateDatabase(target)` nie utworzy brakującego katalogu. Pojawia się `SQLiteCantOpenDatabaseException`, wyjątek jest łapany, wynik to `false`.
- Skutek: reset wykonuje się bez migawki i pokazuje zwykły komunikat sukcesu (bez wzmianki o migawce). Okno obiecywało coś innego: „Przed resetem aplikacja utworzy automatyczną migawkę bazy danych (możesz ją cofnąć …)”.
- Na tym telefonie przycisk „Cofnij do poprzedniej migawki” jest niewidoczny, więc pliku cofnięcia nie ma. Czy katalog istnieje, nie da się sprawdzić bez `run-as` (aplikacja nie jest debuggable).
- Dowód w JVM (Robolectric, test resetu w `SettingsNavigationTest` z logiem `ShadowLog`): bez `mkdirs()` jest „Cannot open database … (DatabaseSnapshot.kt:15)”, czyli otwarcie pliku migawki.
- Po dodaniu `mkdirs()` Robolectric dochodzi dalej i pada przy pierwszym `CREATE TABLE` w migawce (SQLITE_CANTOPEN). To ograniczenie środowiska JVM:
  - ta sama `DatabaseSnapshot.create` działa na telefonie w „Zapisz kopię SQLite” (ostatnia kopia 08.12.2026, 2,40 MB), gdzie celem jest świeżo utworzony katalog tymczasowy;
  - żaden test JVM nigdy nie wywoływał `DatabaseSnapshot.create`.
- Pełny reset z migawką i cofnięciem trzeba sprawdzić na urządzeniu na danych testowych, nie na produkcyjnych.

**3. Regresja: znacznik „kcal nie zgadza się z makroskładnikami” na poprawnych danych referencyjnych.**
- `DataQuality.effectiveQualityNote` sprawdza teraz bilans Atwatera (4·B + 4·W + 9·T) dla **każdego** produktu, także USDA, Matvaretabellen i CIQUAL. Na `main` znacznik dostawały tylko wyniki OFF (`annotate` w `OffPlImport`).
- Kalorie z alkoholu (7 kcal/g) i polioli nie wynikają z B/W/T. Na vivo w wyborze składnika: „Wino czerwone · 85 kcal/100 g • baza referencyjna (USDA) • ⚠ kcal nie zgadza się z makroskładnikami”.
- Ten sam znacznik obniża pozycję przy sortowaniu w „Wiele z foto” (`MultiProductPhotoService`: `compareBy { effectiveQualityNote != null }`). Po dodaniu takiej pozycji do własnych produktów karta dostałaby czerwony znacznik i ostrzegawczą ramkę na stałe.
- Poprawka: sprawdzać bilans tylko dla danych spoza baz referencyjnych (`!ProductSource.isReference(p.source)`). Własne wpisy, etykiety i OFF zostają objęte kontrolą. Test dodany.

### Drobne

1. **Klucz API przy kasowaniu klawiaturą.**
   - Każda zmiana pola zapisuje się od razu, więc kasowanie znak po znaku zapisuje coraz krótszy klucz.
   - Okno pojawia się dopiero przy pustym polu, a „Anuluj” zostawia ostatni 1-znakowy fragment, a nie pierwotny klucz.
   - Przycisk „Usuń zapisany klucz” działa poprawnie.
   - Poprawka: zapamiętać klucz przy otwarciu edytora i przywrócić go przy „Anuluj” lub zamknięciu okna.
   - Ustalone z kodu; na telefonie nie testowałem, żeby nie uszkodzić klucza.
2. **Korekta kalorii poza migawką.** Ręczna korekta względem TDEE jest w `ConfigRepository` (EncryptedSharedPreferences), nie w bazie, więc cofnięcie migawki jej nie przywróci. Okno resetu wymienia ją wśród usuwanych danych i jednocześnie obiecuje cofnięcie, co sugeruje pełny powrót. Poprawka: jedno zdanie w oknie.
3. **Nieaktualny opis eksportu produktów.** „Kopia zapasowa i eksport”: opis „Licencje w pliku: Open Food Facts (ODbL) i USDA FoodData Central (domena publiczna).” jest nieaktualny, bo plik zawiera już też Matvaretabellen i CIQUAL (`ProductsLicenses`).
4. **„DZIŚ” z innej zakładki otwiera ostatnio otwarte Ustawienia.** Na vivo: Ustawienia → Dieta → „DZIŚ” pokazuje Ustawienia bez podświetlonej zakładki. Pamięć podekranu zakładki była już wcześniej, ale teraz pasek nie wiąże Ustawień z Dziś, więc wygląda to jak błędne przejście. Drugie stuknięcie otwiera Dziś. Poprawka w `RouteState.selectTab` z testem w `RoutesTest`.
5. **Resztka nazwy „Z2”.** Przełącznik „Wyjście z Z2 podczas cardio” dotyczy zakresu 123–137 bpm, a w tabeli Z2 to 134–145 bpm. Poprawka: „Wyjście z zakresu cardio”.
6. **Szkic na stronie Tętno i kalorie.** Niezapisany szkic (puste pole z czerwoną ramką) zostaje po wyjściu do listy Ustawień i ponownym wejściu. Znika dopiero po wyjściu z Ustawień. Stan `rememberSaveable` jest na poziomie całego ekranu Ustawień; było tak już na `main`. Nie ma tego w diffie.
7. **Styl „Usuń zapisany klucz”.** To zielony przycisk tekstowy (GHOST), a nie styl ostrzegawczy jak inne operacje usuwające. Nie ma tego w diffie.
8. **Opisy baz referencyjnych.**
   - Podtytuł „Produkty i preferencje” („Dziennik poprawek i wyróżnione mikroelementy”) nie wspomina nowej sekcji baz referencyjnych.
   - W tej sekcji zdanie „Te bazy są wbudowane w aplikację (tylko do odczytu)” obejmuje też polską bazę OFF, a ona jest pobierana i aktualizowana co tydzień.
   - Nie ma tego w diffie.
9. **Lista głosów.** Wybrany głos nie jest oznaczony na liście, a „Wybrany głos” nie ma numeru z listy. Kody (ODA, BMG, JMK) nadal nic nie mówią. Nie ma tego w diffie.

## Poprawki (gotowe diffy, niezacommitowane na gałęzi Leada)

Pliki w folderze roboczym:

- **`phase13_test_fix.diff`**: tylko etykiety w `SettingsNavigationTest` (6 linii). Wystarcza, żeby bramka była zielona.
- **`phase13_followup_fix.diff`** zawiera powyższe oraz:
  - `DatabaseRestore.saveUndoSnapshot`: `mkdirs()` (Ważne 2);
  - `BioOsApp.resetTrainerHistory`: przy nieudanej migawce komunikat ostrzegawczy „! … tego resetu nie można cofnąć”; `AppInterfaceSettings`: komunikaty z „!” w kolorze ostrzeżenia i zdanie o korekcie kalorii (Drobne 2);
  - `DataQuality.effectiveQualityNote` bez bilansu dla baz referencyjnych, z testem w `Phase13SettingsProductsPolishTest` (Ważne 3);
  - `AiSettingsScreen.KeyEditor`: „Anuluj” przywraca klucz z chwili otwarcia edytora (Drobne 1);
  - `ProductBackupCards`: cztery licencje (Drobne 3);
  - `RouteState.selectTab` z testem w `RoutesTest` (Drobne 4);
  - `WorkoutZoneSettings`: „Wyjście z zakresu cardio” (Drobne 5).

Rozważałem przerwanie resetu przy nieudanej migawce. Odrzuciłem to, bo w JVM migawka nigdy się nie udaje (opis w Ważne 2), więc jedyny test resetu przestałby sprawdzać sam reset. Przy działającym `mkdirs()` ścieżka ostrzeżenia zostaje na rzadkie awarie, np. brak miejsca.

## Stan końcowy telefonu

- Na telefonie zostaje zainstalowany APK `09fd98d` (nie `main`). Ekran Dziś, dziennik 17.12 pusty („Spożyto brak danych”).
- Produkty 90 (testowy usunięty), dania 0 (testowe usunięte), przepisy 1.
- `Download` i `Documents`: listing identyczny przed i po (md5 `f14e9622…`), żadnego pliku eksportu.
- Alarmy BioOS 1 → 1 (bez zmian), powiadomienia 0, usługi 0.
- Klucz Gemini zapisany, dostawca bez zmian.
- Tętno: 64 bpm, zakres 123–137, próg przerwy 118, alert 155, korekta pusta (bez zmian).
- Resetu nie wykonywałem. 0 wywołań AI.

Po scaleniu poprawionej wersji trzeba zainstalować APK z `main`.

## NIE sprawdzono na telefonie

- **Reset historii trenera z migawką i cofnięcie migawki.** Wykonanie na danych produkcyjnych jest zabronione. Ścieżkę przeanalizowałem w kodzie i w JVM (Ważne 2).
- **Przyciski w oknach potwierdzenia** „Usuń klucz”, „Resetuj historię” i „Anuluj” w oknie klucza: otwierałem okna i zamykałem je systemowym „Wstecz”.
- **Kasowanie klucza klawiaturą** (Drobne 1): uszkodziłoby zapisany klucz.
- **Faktyczny zapis CSV** (otwarty systemowy zapis, potem anulowanie), import i przywracanie bazy.
- **„Zapisz mimo to” dla produktu porcjowego**, przeliczenie „na 100 g” z podglądem, funkcje AI w Produktach (Oszacuj AI, zdjęcia etykiety) oraz STT w Kuchni.
- **„Wstecz” w edycji istniejącego dania po zmianie** oraz przycisk „Anuluj” w formularzu dania. Kod: „Anuluj” zamyka bez pytania, co jest zamierzone jako wyraźna rezygnacja.
- **TalkBack, duża czcionka, tryb jasny.**
