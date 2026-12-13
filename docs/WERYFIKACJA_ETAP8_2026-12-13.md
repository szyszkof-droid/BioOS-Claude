# Weryfikacja Etapu 8: „Wiele z foto”, jakość OFF, BioLog Vision (`bbfb2ae`)

**Gałąź:** `origin/work/phase8-multiphoto-off-polish` @ `bbfb2ae`, rodzic `a50199a` (= `main`).

**Kiedy:** 13.12.2026.

## Werdykt

**Bramka zielona (0 nieudanych), a kontrola na vivo przeszła.** Gałąź scalona do `main` przez przewinięcie: `origin/main` przeszło z `a50199a` na **`bbfb2ae`**. Na vivo został APK z `main` („Rewizja kodu: bbfb2ae”).

Uwagi niżej są niekrytyczne.

## Bramka (czysta kopia `bbfb2ae`, po `./gradlew --stop`, z `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest --tests …Phase8MultiPhotoAndOffTest` | 5 / 5 / 0 |
| `testDebugUnitTest` z 5 klasami (`MultiProductPhotoTest` 5, `MultiProductPhotoServiceTest` 1, `OffParserTest` 5, `ProductPickerControllerTest` 11, `OnlineSearchTest` 14) | 36 / 36 / 0 |
| `testDebugUnitTest` (całość) | **2725 / 2707 / 0 / 18**, w tym `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `testGptUnitTest --tests …GptCatalogTest` (test leży w zestawie `testGpt`, nie w `testDebugUnitTest`) | 1 / 1 / 0 |
| `assembleGptDebug` | takiego zadania nie ma (`gpt` to typ buildu, nie flavor), więc zbudowano odpowiednik `assembleGpt`: OK |

## Telefon (APK z `bbfb2ae`, zainstalowany 15:43:29; zdjęcie z galerii z 14:25:57, ponownie wysłane do Gemini)

| Punkt | Wynik |
|---|---|
| Wejście Dziennik → „Dodaj do śniadania” → „Wiele z foto” | ✓ nagłówek „Dodaj · Śniadanie”; po analizie posiłek „✓ Śniadanie” zaznaczony domyślnie |
| `BioLog` | ✓ `AI/gemini-vision model=gemini-3.1-flash-lite zdjecia=1 czas=1651ms finish=STOP tokeny(wejscie/wyjscie/myslenie/razem)=1475/336/null/1811 dlugosc=946` (bez klucza); cała ścieżka od wyboru zdjęcia do listy ok. 5,5 s |
| Śmietana 18% | ✓ MATCHED „Śmietana 18% (Piątnica)” z adnotacją „dopasowano po uproszczeniu „Śmietana 18% Piątnica”” |
| Ser Złoty Mazur | ✓ „Wybierz wariant (1)” z kandydatem „Ser złoty mazur (Mlekpol) (347 kcal)” zamiast pustego UNKNOWN |
| Pole nazwy | ✓ pełna szerokość, zawijane, przycisk „×” („Wyczyść nazwę”) |
| Pole ilości | ✓ etykieta „Gramy”, po ustawieniu kursora podpowiedź „wymagane”; pełna szerokość |
| Chip wagi | ✓ „! Opakowanie: 330 g (odczyt AI — sprawdź)” (bursztynowy). Działania przy `grams_confidence=low` nie dało się zaobserwować: żadna pozycja nie miała niskiej pewności, Skyr nie ma chipa |
| Niespójny rekord OFF | ✓ świeży wynik z internetu „Ser złoty mazur (Mlekpol) · 347 kcal/100 g · internet (Open Food Facts) · do potwierdzenia ! · ⚠ dane niespójne w OFF”; duplikat z zapisaną kopią scalony do jednej pozycji. Spójny wariant „Złoty mazur (Mlekpol)” (W 0 g) jest bez ostrzeżenia, słusznie |
| „Wybierz z katalogu” | ✓ wyszukiwarka z wpisaną frazą z karty („Ser Złoty Mazur w plastrach Mlekpol”) |
| „Usuń” | ✓ pasek „Usunięto „Kawa Nescafe Crema”.” z „Cofnij”; „Cofnij” przywraca kartę (5 → 6) |
| Suma po zapisie | ✓ baner „Dodano do dziennika (5 poz., +413 kcal)” = nagłówek dnia „SPOŻYTO 413” |
| Siła → Historia sesji (0) | ✓ karta „Brak zapisanych sesji.” |

## Uwagi (niekrytyczne)

1. **P2 · Jogurt nie dopasowuje się automatycznie.** Dwa prawie identyczne warianty Carrefour Extra (62 i 62,2 kcal) dają „Wybierz wariant (2)” zamiast automatycznego dopasowania jak przed Etapem 8. Propozycja: przy wariantach różniących się o mniej niż ~2% kcal wybierać pierwszy i pokazywać „inny wariant”.
2. **P2 · Szum wśród kandydatów.** Nescafé ma 5 kandydatów, w tym „Kakao Creme (Kaufland)” i kremy orzechowe (dopasowanie „Crema” ↔ „Creme/Krem”).
3. **P2 · Gramatura jogurtu nadal 330 g.** AI podaje 330 g (na wieczku 250 g); teraz z opisem „odczyt AI — sprawdź”, więc ryzyko jest jawne.
4. **P2 · Brak wstecznej kontroli spójności.** Rekord „Ser złoty mazur (Mlekpol)” zapisany w „Twoich produktach” przed Etapem 8 (W 17 g, niespójny) nie ma ostrzeżenia. Propozycja: liczyć kontrolę spójności także dla zapisanych produktów źródła OFF.
5. **P3 · Pasek „Usunięto … Cofnij” poza ekranem.** Pojawia się na górze listy, przy podsumowaniu; przy usuwaniu karty z dołu jest niewidoczny.
6. **P3 · Rozbieżna suma w oknie usuwania.** Okno usuwania wpisu w dzienniku nadal pokazuje sumę zaokrągloną („414 → 321”) przy nagłówku 413.

## Stan końcowy

- `main` = `bbfb2ae`. APK z czystego `main` (`assembleGpt` 16:03) zainstalowany 16:03:46; „Rewizja kodu: bbfb2ae”, „Data kompilacji: 2026-12-13 16:02”.
- Wpisy testowe (5) usunięte, dziennik 13.12 pusty, tryb diety prosty (jak przed testem).
- Zdjęcie wysłano do Gemini raz (1811 tokenów). Raz wykonano zapytanie do OFF po nazwie („złoty mazur”, „ser złoty mazur”).

## NIE sprawdzono na telefonie

- Chipa wagi przy `grams_confidence=low` (nie wystąpił).
- Robienia nowego zdjęcia (zgodnie z poleceniem użyto galerii).
- „Użyj w Kuchni”.

## Etap 8b: warianty, filtr szumu, wsteczna kontrola OFF, przypięte „Cofnij”, suma w oknie usuwania (`94a0ad6`) **[uruchomione] [vivo]**

**Werdykt: NIE scalone.** Bramka zielona, 4 z 5 punktów na telefonie przechodzą, ale filtr szumu dla Nescafé nie działa na nazwie z Etapu 8. `main` zostaje na `bbfb2ae`. Na vivo jest APK z `94a0ad6` (gałąź, nie `main`).

### Bramka (czysta kopia `94a0ad6`, po `./gradlew --stop`, z `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest --tests …Phase8MultiPhotoAndOffTest` | 8 / 8 / 0 (zgodnie z oczekiwaniem) |
| `ProductCardModelTest` 10, `MultiProductPhotoServiceTest` 1, `ProductPickerControllerTest` 11 | 22 / 22 / 0 |
| `testDebugUnitTest` (całość) | **2728 / 2710 / 0 / 18**, w tym `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `testGptUnitTest --tests "*GptCatalogTest"` | 1 / 1 / 0 |
| `assembleGpt` | OK (APK 16:35) |

### Telefon (APK z `94a0ad6`, zainstalowany 16:36:28; to samo zdjęcie z galerii, raz do Gemini: 1584 ms, 1815 tokenów)

| Punkt | Wynik |
|---|---|
| Wsteczna kontrola OFF | ✓ Produkty → „złoty mazur”: zapisany wcześniej „Ser złoty mazur (Mlekpol)” (347 kcal, W 17 g) ma czerwony znacznik „dane niespójne w OFF”. Spójny „Złoty mazur (Mlekpol)” (W 0 g) jest bez znacznika |
| Jogurt Carrefour Extra | ✓ z zastrzeżeniem. Tym razem AI odczytało „…Carrefour Extra” i jogurt dopasował się od razu, bez sekcji wariantów. Po wpisaniu nazwy z Etapu 8 („Jogurt wysokobiałkowy naturalny Carrefour”) i „Dopasuj po nazwie”: MATCHED „Wysokobiałkowy Jogurt Naturalny (Carrefour Extra) 62 kcal”, adnotacja „dopasowano (inny zbliżony wariant poniżej)”, sekcja „Inny wariant w bazie (stuknij, aby zmienić):”. Stuknięcie 2% zmienia produkt (62,2 kcal), a 62 kcal przechodzi pod spód |
| Nescafé bez szumu | **✗.** Odczyt AI w tym przebiegu: „Kawa rozpuszczalna Crema Nescafe” → 4 kandydatów: „Kawa”, dwie Inki (kawa zbożowa), Jacobs Krönung. Bez kremów, ale też bez właściwej „Nescafé Crema”. Po wpisaniu nazwy z Etapu 8 („Kawa Nescafe Crema”) i „Dopasuj po nazwie”: **„Krem orzechowy z kawałkami orzechów (Go on)”, „Krem z orzechów ziemnych z kawałkami (Go Vege)” ×2 na górze**, a „Nescafé Crema (Nestlé) (296 kcal) ⚠” na końcu. „Kakao Creme” odpadło |
| Przypięte „Cofnij” | ✓ usunięcie ostatniej karty (Nescafé) pokazuje „Usunięto „Kawa Nescafe Crema”. [✓ Cofnij]” przypięte u dołu ekranu, bez przewijania; „Cofnij” przywraca kartę |
| Okno usuwania wpisu | ✓ po zapisie 5 pozycji: SPOŻYTO 413, okno „413 → 320 kcal”; dalej nagłówek 230 = „przed” w następnym oknie (230 → 173 → 139 → 0) |

### Przyczyna błędu Nescafé (potwierdzona testem)

`MultiProductPhotoService.strictTokenMatch` uznaje słowa za zgodne, gdy jeden rdzeń jest prefiksem drugiego (od 4 znaków). `PolishText.canon("kawa")` = „kawa”, `canon("kawałkami")` = „kawałk”, więc „kawałkami” spełnia wymóg kategorii „kawa” i dopasowanie słowa z zapytania. Istniejący test 8b używa skróconej nazwy „Krem orzechowy” (bez „z kawałkami orzechów”), dlatego przechodzi. Prawdziwe rekordy z bazy mają pełną nazwę.

Tymczasowy test z nazwami z telefonu na niezmienionym `94a0ad6`: **FAILED** (`brand=null: Krem orzechowy z kawałkami orzechów`).

**Propozycja poprawki** (diff `phase8b_nescafe_noise_fix.diff` w folderze roboczym, poza repo): prefiks rdzenia tylko dla rdzeni od 5 znaków albo przy różnicy 1 znaku, plus test regresji `Phase8bFallbackNoiseTest` z pełnymi nazwami. W kopii roboczej: test z telefonu i testy Phase8/MultiPhoto 15/15, pełny `testDebugUnitTest --rerun-tasks` **2729 / 2711 / 0 / 18**. Na telefonie poprawki NIE sprawdzano.

### Uwagi (niekrytyczne)

1. Baner po zapisie: „+413 kcal … • Dziś razem: 414 kcal” przy SPOŻYTO 413. „Dziś razem” sumuje zaokrąglone wpisy (93+90+58+34+139), czyli ten sam rozjazd o 1 kcal, który 8b usunął z okna usuwania.
2. „Nescafé Crema (Nestlé)” ma teraz ⚠ (wsteczna kontrola), więc nawet po poprawce będzie ostatnia na liście. To zgodne z decyzją 75, ale jedyny właściwy kandydat jest oznaczony jako niespójny.
3. Odczyt AI tego samego zdjęcia różni się między przebiegami („…Carrefour” / „…Carrefour Extra”, „Kawa Nescafe Crema” / „Kawa rozpuszczalna Crema Nescafe”), więc punkty zależne od nazwy sprawdzałem też przez „Dopasuj po nazwie” z nazwą z Etapu 8.
4. W „Produktach” przycisk „+ Dodaj własny” i „Skanuj kod” zasłaniają dolną kartę wyników (np. znaczniki „Ser złoty mazur”).

### Stan końcowy

- `main` = `bbfb2ae` (bez zmian). Na vivo APK z `94a0ad6`.
- Wpisy testowe (5) usunięte, dziennik 13.12 pusty, tryb diety prosty.
- W „Twoich produktach” mogła przybyć adopcja „Jogurt Wysokobiałkowy Naturalny 2% (Carrefour Extra)” (wybrana jako wariant).

### NIE sprawdzono na telefonie

- Proponowanej poprawki filtra (tylko JVM).
- Chipa wagi przy `grams_confidence=low` (nie wystąpił).

## Etap 8b, poprawka: filtr „kawa”/„kawałkami” i suma w banerze (`188c45c`) **[uruchomione] [vivo]**

**Werdykt: scalone.** Bramka zielona, a oba punkty poprawki potwierdzone na telefonie. `origin/main` przewinięty z `bbfb2ae` na **`188c45c`** (cała gałąź `work/phase8b-multiphoto-off-polish`: `94a0ad6` + `188c45c`).

Zakres poprawki względem `94a0ad6`:
- `strictTokenMatch`: prefiks rdzenia tylko przy różnicy ≤ 2 znaków (rdzenie od 5 znaków) albo ≤ 1 znaku (rdzenie 4-znakowe), więc „kawa” ≠ „kawałk(ami)”.
- Test 8b P2-2 z pełnymi nazwami z bazy („Krem orzechowy z kawałkami orzechów” Go on, „Krem z orzechów ziemnych z kawałkami” Go Vege) dla `brand` = „Nescafe” i `null`, plus `rematchItem` na miksie: zostaje tylko „Nescafé Crema”.
- `MainActivity`: `todayKcal` w banerze liczony przez `ExactMacroSums` (jak nagłówek SPOŻYTO), a nie przez sumę zaokrąglonych wpisów.

### Bramka (czysta kopia `188c45c`, po `./gradlew --stop`, z `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest --tests …Phase8MultiPhotoAndOffTest` | 8 / 8 / 0 |
| `… Phase8MultiPhotoAndOffTest` + `MultiProductPhotoServiceTest` | 9 / 9 / 0 (8 + 1) |
| `testDebugUnitTest` (całość) | **2728 / 2710 / 0 / 18**, w tym `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `testGptUnitTest --tests "*GptCatalogTest"` | 1 / 1 / 0 |
| `assembleGpt` | OK (APK 20:00) |

Liczba testów bez zmian względem `94a0ad6` (2728), bo poprawka rozbudowuje istniejący test 8b P2-2, a nie dodaje nowego.

### Telefon (APK z `188c45c`, zainstalowany 20:00:48; to samo zdjęcie z galerii, raz do Gemini: 2688 ms, 1818 tokenów)

| Punkt | Wynik |
|---|---|
| Nescafé bez szumu | ✓ Tym razem AI odczytało „Nescafé Crema” i karta od razu dopasowała „Nescafé Crema (Nestlé)” (296 kcal, „⚠ dane niespójne w OFF”). Po „Wyczyść nazwę”, wpisaniu z klawiatury „Kawa Nescafe Crema” i „Dopasuj po nazwie”: „Wybierz wariant (1)”, **jedyny kandydat „Nescafé Crema (Nestlé) (296 kcal) ⚠”**. Brak kremów orzechowych „z kawałkami” i „Kakao Creme” (w `94a0ad6` na tej samej frazie były 3 kremy na górze) |
| Baner po zapisie a SPOŻYTO | ✓ Ten sam zestaw co w 8b: jogurt 150 g, skyr 140 g, śmietana 18% 30 g, majonez lekki 10 g, „Złoty mazur (Mlekpol)” 40 g. Wpisy po zaokrągleniu: 93 + 90 + 58 + 34 + 139 = 414, dokładnie 413,0. Baner: „Dodano do dziennika (5 poz., +413 kcal): … • **Dziś razem: 413 kcal**” (w `94a0ad6`: 414). Nagłówek **SPOŻYTO 413**, „Śniadanie 413 kcal” |
| Okno usuwania (sprzątanie) | ✓ przy okazji: 413 → 320 → 230 → 173 → 139 → 0, zgodnie z nagłówkiem |

Jogurt tym razem dopasował się od razu do wariantu 62 kcal („…Carrefour Extra”). Rozjazd zaokrągleń jest ten sam co przy wariancie 62,2 kcal, bo decydują skyr (89,6), śmietana (57,6) i ser (138,8).

### Uwagi

- Jedynym kandydatem dla „Kawa Nescafe Crema” jest „Nescafé Crema (Nestlé)” z ⚠ („dane niespójne w OFF”). Działa zgodnie z decyzją 75, ale użytkownik nie ma tu „czystej” alternatywy.
- Odczyt AI tego samego zdjęcia znów był inny (teraz „Nescafé Crema”, wcześniej „Kawa Nescafe Crema” / „Kawa rozpuszczalna Crema Nescafe”).

### Stan końcowy

- `main` = `188c45c`.
- Wpisy testowe (5) usunięte, dziennik 13.12 pusty („SPOŻYTO —”), tryb diety prosty.
- APK z czystego `main` = `188c45c` (`assembleGpt` 20:13, świeża kopia), zainstalowany 20:37:02. „Interfejs i aplikacja”: „Rewizja kodu: 188c45c”, „Data kompilacji: 2026-12-13 20:11”. Pierwsza próba instalacji o 20:13 nie przeszła: telefon zniknął z ADB, a po podłączeniu był „unauthorized”. Udało się po zatwierdzeniu debugowania USB na telefonie.

### NIE sprawdzono na telefonie

- „Wsteczna kontrola OFF”, sekcji wariantów jogurtu i przypiętego „Cofnij” nie powtarzałem na `188c45c` (poprawka ich nie dotyka; sprawdzone na `94a0ad6`).
- Banera po zapisie z innego miejsca niż „Wiele z foto” (skaner, etykieta). Zmiana jest w `todayKcal` w `MainActivity`, wspólnym dla `ScannerLogger`, ale sprawdziłem tylko „Wiele z foto”.
