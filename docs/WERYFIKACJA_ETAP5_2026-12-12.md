# Weryfikacja Etapu 5: Dieta, poprawki UX (`efa5978`)

**Gałąź:** `origin/work/phase5-diet-ux-polish` @ `efa5978`, rodzic `eb3af17` (= `main`).

**Kiedy:** 12.12.2026.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE jest gotowe do scalenia z `main`.**

- **`efa5978` się nie kompiluje.** Kod aplikacji ma 3 błędy kompilacji, a kod testów 2 kolejne. Na oryginalnym commicie nie uruchomił się żaden test ani `assembleGpt`.
- **Po 5 drobnych poprawkach kompilacji** (tylko w kopii roboczej, nic nie wypchnięte) pełne testy dają **2706 uruchomionych / 2685 zaliczonych / 3 nieudane / 18 pominiętych**. Wszystkie 3 porażki to testy interfejsu niedopasowane do celowo zmienionych napisów.
- **Na telefonie** (APK z tej poprawionej kopii) prawie wszystkie zgłoszone poprawki działają. Szczegóły i uwagi są niżej.

## 1. Bramka

### `efa5978` bez zmian

Po `./gradlew --stop` każda z komend kończy się **BUILD FAILED** już na kompilacji, z liczbą testów 0:
- `testDebugUnitTest --rerun-tasks`;
- `SettingsNavigationTest` uruchomiony osobno;
- 6 wskazanych klas testów;
- `GptCatalogTest`;
- `assembleGpt`.

**Błędy kompilacji (do poprawienia przez Lead Engineera):**

| # | Miejsce | Błąd | Poprawka sprawdzona w kopii |
|---|---|---|---|
| C1 | `NewScannerScreen.kt:715` | dosłowny znak nowej linii wewnątrz `errors.joinToString("…")` („Expecting '\"'”) | `errors.joinToString("\n")` |
| C2 | `BatchLogDraftStore.kt:60` | `PolishText.normalize` nie istnieje | `PolishText.fold(...)` (małe litery bez polskich znaków, zgodne z rdzeniami `ryz`, `kasz`, …) |
| C3 | `NewDietaScreen.kt:175` | `eaten.proteinG` na typie `MacroSums?` | `eaten?.proteinG ?: 0` |
| C4 | `ScannerDiaryTest.kt:65` (test) | `ScannerLogger(s) { … }`: lambda trafia teraz do nowego ostatniego parametru `adopt`, a nie do `todayKcal` | `ScannerLogger(s, todayKcal = { … })` |
| C5 | `LogEditTest.kt:57` (test) | nazwa testu zawiera „:”, niedozwolony w nazwach na JVM | „(Nazwa - N g)” zamiast „(Nazwa: N g)” |

Diff z poprawkami: `phase5_compile_fix.diff` (kopia w folderze roboczym).

### Kopia `efa5978` z poprawkami C1–C5

| Krok | Wynik |
|---|---|
| `testDebugUnitTest --rerun-tasks` (po `--stop`) | **BUILD FAILED: 2706 / 2685 / 3 / 18** |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `Phase5DietUxTest`, `ProductPickerControllerTest`, `AmountInputTest`, `LogEditTest`, `ProductSearchTest`, `PolishProductDisplayTest` | 62 / 62 / 0 |
| `testGptUnitTest --tests GptCatalogTest` | 1 / 1 / 0 |
| `assembleGpt` | OK (APK 12.12 01:25) |

**3 porażki (powtarzalne; to testy niedopasowane do celowych zmian interfejsu, nie błędy działania):**
- `NewScannerTests.wyszukiwanieNadKartaWynikuWybranyProduktDajeKarte` (`:138`): test szuka „Dodaj produkt · Drugie śniadanie”, a nagłówek to teraz „Dodaj · Drugie śniadanie”.
- `NewScannerTests.wybranySzacunekMoznaPoprawicUsunacLubWrocicDoZapytania` (`:175`): test szuka „Usuń produkt”, a przycisk nazywa się teraz „Usuń z bazy”.
- `PickerTests.ikonyMajaPolaDotykoweCoNajmniej48dpIKrzyzykZamyka` (`:93`): test szuka ikony z opisem „Dodaj jako nowy produkt”, a w jej miejscu jest teraz przycisk tekstowy „Nowy”.

## 2. Telefon **[vivo]**

APK: `efa5978` z poprawkami C1–C5, zainstalowany 12.12 o 01:26:27 (okno vivo „Continue installing” potwierdzone). Tekst wpisywany dotykami klawiatury Gboard.

| Scenariusz | Wynik |
|---|---|
| „pomidor” | ✓ „Pomidor, surowy · 18 kcal · baza referencyjna (USDA)” na 2. miejscu; wyżej tylko wcześniej zapisane „Pomidory całe (Pudliszki)”; zupy „Pan Pomidor” zniknęły z góry listy |
| „ogórek” (wpisane z „ó”) | ✓ „Ogórek ze skórką, surowy · 15 kcal · baza referencyjna (USDA)” na 2. miejscu |
| „twaróg, masło, jajka, chleb, pomidor” | ✓ grupy z nagłówkami („„twaróg” (10)”, „Pokaż więcej (6)”), po 4 wyniki; pole wieloliniowe z „×” (czyści pole) i „Nowy” |
| Pasek wybranych | ✓ jeden poziomy, przewijany wiersz; panel dużo niższy niż wcześniej |
| Odznaczanie | ✓ „×” na chipsie i „✓” na liście. **Raz** jedno dotknięcie „Chleb (Mister) ×” usunęło też „Pomidor, surowy” (5 → 3); 2 kolejne próby działały poprawnie (patrz U1) |
| „Twoje produkty” | ✓ 47 przed testem, 50 po; doszły tylko 3 produkty zapisane do dziennika. Podglądane, odznaczone („Chleb (Mister)”) i wybrane w Kuchni się nie dopisały |
| Pasek zakładek | ✓ ukryty w wyszukiwarce i w oknie ilości |
| „Zamknij” i systemowe Wstecz z niezapisanym wyborem | ✓ okno „Odrzucić wybrane produkty? Masz 5 wybranych produktów bez zapisania do dziennika.” z „Zostań” / „Odrzuć i zamknij” |
| Szkic po wyjściu z aplikacji (Home) i powrocie | ✓ wybór i wszystkie ilości zostały |
| „2 szt.” (jajka) | ✓ „2 szt. × 55 g = 110 g ! — założenie: jajko M (55 g) → 154 kcal” |
| „2 kromki” (chleb) | ✓ „2 kromki × 35 g = 70 g ! — założenie: kromka pieczywa → 191 kcal” |
| „1 łyżka” (masło) | ✓ „1 łyżka = 15 g ! — założenie: masło/tłuszcz (15 g) → 112 kcal” |
| „1 szt” (pomidor; banan w Kuchni) | ✓ 120 g (średni pomidor) / 120 g banana |
| Suchy ryż 200 g | ✓ „Uwaga: 200 g suchego produktu to 708 kcal — sprawdź, czy nie chodziło o wagę po ugotowaniu.” |
| ✓ na klawiaturze | ✓ przechodzi do ilości następnego produktu; klawiatura zostaje |
| Zapis z brakującą ilością | ✓ przewija do karty chleba, czerwone pole i „Uzupełnij ilość dla: Chleb (Dan Cake)” |
| Zapis serii | ✓ „+658 kcal” (179 + 112 + 154 + 191 + 22), przyciski „Cofnij” i „Wróć do dziennika” |
| „Cofnij” całej serii | ✓ druga seria (ryż + jogurt, +795 kcal) cofnięta: „Cofnięto 2 wpisów z dziennika.”, dzień wrócił do 658 kcal. Przy pierwszej serii przycisk zniknął, zanim do niego dotarłem (patrz U3) |
| Ołówek przy wpisie w Dzienniku | ✓ od razu pełny ekran „Edycja wpisu” z posiłkiem, godziną, ilością, „Zapisz”, „Anuluj” i „Usuń wpis”; twaróg 150 → 200 g dał 238 kcal, dzień 658 → 717 |
| Tryb prosty | ✓ „Białko dziś: 55 g z 128–160 g” z paskiem postępu (55 g = białko śniadania) |
| Etykieta sytości | ✓ jedna linia („Sytość dziś: 3/5 · W sam raz”), przyciski 1–5 nie przeskakują (y = 1491 przy każdej wartości); ponowne kliknięcie czyści |
| Kuchnia, „Do potwierdzenia” | ✓ polska nazwa „Banan, surowy” (było „Bananas, raw”) |
| Kuchnia, pole „ilość” / „Ustaw” | ⚠ dalej prawie całe pod stałym panelem wpisywania (widać ok. 12 px). Po dotknięciu pole samo wysuwa się nad klawiaturę z podpowiedzią „np. 200 ml, 1 łyżka, 150 g” |
| „Twoje produkty”, nazwy | ✓ polskie nazwy: „Kapusta kiszona”, „Majonez klasyczny”, „Pieprz czarny mielony”, „Sól kuchenna”, „Żelki owocowe”; sortowanie po nazwie polskiej |

### Uwagi z telefonu

- **U1 · P2 · Jedno dotknięcie „×” usunęło 2 produkty (raz, nieodtworzone).**
  - Przy 5 wybranych dotknięcie „Chleb (Mister) ×” zaraz po przewinięciu wiersza chipsów dało „Wybrano (3)”: zniknął też „Pomidor, surowy”.
  - Oba produkty miały id = 0 (OFF i baza referencyjna). Według `isSameBatchProduct` nie są „tym samym produktem”, więc przyczyny nie ustaliłem.
  - Dwie kolejne próby (z przewinięciem i bez) działały poprawnie.
  - Propozycja: test interfejsu usuwania chipsa przy kilku produktach z id = 0 (OFF + baza referencyjna) i przewiniętym wierszu.
- **U2 · P2 · Kuchnia: pole ilości pod panelem wpisywania.** Pole i „Ustaw” są widoczne tylko na około 12 px, dopóki się ich nie dotknie. Propozycja: przewinąć do pierwszej pozycji „brak ilości” po dodaniu albo zwinąć panel, gdy w szkicu są pozycje do uzupełnienia.
- **U3 · P3 · „Cofnij” po zapisie serii bez odliczania.** Przycisk znika po `DiaryUndo.WINDOW_MS` bez widocznego licznika (w dzienniku jest „Cofnij (9 s)”), a obok jest długi tekst do przeczytania. Propozycja: „Cofnij (n s)” jak w dzienniku.
- **U4 · P3 · Odmiana.** „Cofnięto 2 wpisów z dziennika.” powinno brzmieć „Cofnięto 2 wpisy”: 2–4 wpisy, 5+ wpisów.
- **U5 · P3 · Sytość bez podpowiedzi o czyszczeniu.** Ponowne kliknięcie nadal czyści, ale napis „kliknij ponownie, aby wyczyścić” zniknął. Propozycja: krótka podpowiedź pod przyciskami albo przycisk „Wyczyść”.
- **U6 · P3 · Przewinięcie do brakującej ilości nie ustawia kursora w polu.** Trzeba je jeszcze dotknąć.
- **U7 · P3 · Resztki angielskiej nazwy i kolejność liter.** „Spices, marjoram, dried” jest dalej po angielsku. Sortowanie nie uwzględnia polskiej kolejności liter („Płatki…” stoi po „Pomidor…”); pomógłby `Collator` dla `pl`.

## NIE sprawdzono na telefonie

- Szkicu po zabiciu procesu: `BatchLogDraftStore` trzyma stan w pamięci procesu. Wyjście przez Home i powrót sprawdziłem.
- Przełączania zakładek w trakcie wyboru: pasek jest teraz ukryty, więc nie ma jak tego zrobić.
- „Pokaż więcej” w grupie wyników: nie klikałem.
- Ołówka przy starym wpisie bez składników (sprzed v35, ręcznym, z szacunku AI). Wpisy z tego testu mają składniki.
- Zapisu dania z Kuchni („Przegląd przed zapisem”), „Wiele z foto”, skanu, głosu i AI (bez płatnego AI i zdjęć).

## Stan telefonu po teście

- Dziennik 12.12 pusty, sytość wyczyszczona, tryb prosty (jak przed testem).
- Rozmowa w Kuchni z testu usunięta.
- W „Twoich produktach” zostały 3 produkty zapisane do dziennika w teście: Jajka (Ferma Drobiu Adaszak), Chleb (Dan Cake), Pomidor, surowy.
- Na telefonie jest APK `efa5978` **z poprawkami C1–C5**, czyli nieoficjalny build.

## Do zrobienia przed scaleniem

1. Lead Engineer poprawia błędy kompilacji C1–C5 (diff wyżej) i aktualizuje 3 testy interfejsu do nowych napisów („Dodaj · …”, „Usuń z bazy”, „Nowy”).
2. Ponowna pełna bramka na commicie z gałęzi (0 błędów). Wtedy gotowe do scalenia z `main`, o ile nie trzeba czekać na U1–U2.
3. U1 (test usuwania chipsa przy kilku produktach z id = 0) i U2 (pole „Ustaw” w Kuchni) najlepiej w tym samym kroku. U3–U7 mogą poczekać.

## 3. Weryfikacja `b5f86af` (poprawki C1–C5, U1–U7) **[uruchomione] [kod]**

### Werdykt

**`b5f86af` znowu się nie kompiluje, więc gałęzi NIE scalam.** Na telefonie nic nie instalowałem, bo oficjalnego APK z `b5f86af` nie da się zbudować. `main` zostaje na `eb3af17`.

C1–C5 są poprawione: C4 przez zmianę kolejności parametrów `ScannerLogger` (`adopt` przed `todayKcal`), a 3 testy interfejsu zaktualizowano. Nowy błąd kompilacji pochodzi z poprawki U2.

### Bramka (czysta kopia `b5f86af`, po `./gradlew --stop`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest --rerun-tasks` | **BUILD FAILED na kompilacji: 0 testów** |
| `SettingsNavigationTest` osobno | BUILD FAILED na kompilacji |
| `testGptUnitTest --tests GptCatalogTest` | BUILD FAILED na kompilacji |
| `assembleGpt` | BUILD FAILED (`compileGptKotlin`) |

**Błąd C6:** `NewKitchenBody.kt:148–151` (przewijanie do „Do potwierdzenia”, U2) używa wariantów, których `ConfirmCard` nie ma: `ConfirmCard.Pending`, `.item.status`, `ConfirmCard.PieceWeight.q`, `ConfirmCard.Skipped` i `.u.seq`.
- Prawdziwe warianty są w `ConfirmModel.kt:33`: `Line(item)`, `SkippedUtterance(item)`, `PieceWeight(question)` i `Other(question)`.
- Kompilator zgłasza też „'when' expression must be exhaustive”.
- **Proponowana poprawka:** `val firstConfirmKey = cards.firstOrNull()`. To klasy `data`, więc klucz `LaunchedEffect` zmienia się przy zmianie pierwszej karty. Diff: `phase5b_kitchen_fix.diff`.

### Informacyjnie: kopia `b5f86af` + jedna linia C6 (nie jest bramką)

- **Kompilacja** aplikacji i testów: OK.
- **`testDebugUnitTest --rerun-tasks`:** **2707 / 2688 / 1 / 18**.
  - Pada nowy test U1: `PickerTests.usuwanieJednegoChipsaPrzyWieluProduktachZIdZeroUsuwaTylkoTenJeden`, „expected:<4> but was:<5>”. Kliknięcie chipsa nie usunęło niczego.
  - Test klika „Chleb wiejski (Mister) ×”, który jest trzecim chipsem w poziomym, przewijanym wierszu, prawdopodobnie poza widocznym obszarem. Bez `performScrollTo()` kliknięcie może trafić poza wiersz.
  - Do wyjaśnienia przez Lead Engineera: czy poprawić test (przewinąć do chipsa), czy kliknięcie chipsa naprawdę nie działa. Przed tym testu U1 nie da się uznać za potwierdzony.
- **Na telefonie z tą kopią nic nie sprawdzałem.** Polecenie wymagało oficjalnego APK z gałęzi bez lokalnych poprawek.

### NIE sprawdzono na telefonie

Wszystkich punktów U1–U7 z `b5f86af` (brak oficjalnego APK). Na telefonie nadal jest nieoficjalny build `efa5978` z poprawkami C1–C5 z sekcji 1–2.

### Do zrobienia

1. Lead Engineer: C6 (np. `cards.firstOrNull()` jako klucz) i test U1 (przewinięcie do chipsa przed kliknięciem albo poprawka zachowania).
2. Ponowna bramka na czystym commicie z gałęzi. Przy 0 błędach: oficjalny APK na vivo, kontrola U1–U7, scalenie do `main` i APK z `main` na vivo.

## 4. Weryfikacja `831c770` i scalenie do `main` **[uruchomione] [vivo]**

### Werdykt

**Bramka zielona (0 nieudanych) i kontrola U1–U7 na telefonie OK.** `work/phase5-diet-ux-polish` scalone do `main` przez przewinięcie: `origin/main` przeszło z `eb3af17` na **`831c770`**. Na vivo został APK zbudowany z `main`.

`831c770` = `b5f86af` + poprawka C6 (`firstConfirmKey = cards.firstOrNull()`, tak jak proponowano) + test U1 przewija do chipsa (`performScrollTo()`) przed kliknięciem.

### Bramka (czysta kopia `831c770`, po `./gradlew --stop`, 12.12 przed 10:18)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL (3 min 50 s): **2707 / 2689 / 0 / 18** |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| 6 klas Etapu 5 (`Phase5DietUxTest` i in.) | 62 / 62 / 0 |
| `testGptUnitTest --tests com.bioos.data.products.GptCatalogTest` | 1 / 1 / 0 |
| `assembleGpt` | OK (APK 10:18:02) |

W poleceniu było `com.bioos.app.GptCatalogTest`; klasa jest w pakiecie `com.bioos.data.products`. Rano telefon zniknął z ADB, więc kontrolę zrobiłem wieczorem. Gałąź się w tym czasie nie zmieniła i bramki nie powtarzałem.

### Telefon (APK z `831c770` z bramki, zainstalowany 21:59:41)

| Punkt | Wynik |
|---|---|
| U1 | 5 wybranych, w tym 4 z id = 0: Ogórek ze skórką, Pomidory suszone i Pomidory w puszce (USDA) oraz Chleb (Mister) (OFF). Usunięcie „Ogórek… ×” daje 5 → 4, a „Pomidory suszone ×” 4 → 3; za każdym razem znika tylko jeden chips, pozostałe produkty z id = 0 zostają |
| Pasek „Wybrano” | jeden wiersz, napisy chipsów się nie nakładają; rozwinięta grupa ma „Zwiń” |
| U2 (Kuchnia) | po wysłaniu „banan” karta „Do potwierdzenia” sama się przewija; pole „ilość” i „Ustaw” są widoczne bez szukania (dół karty lekko przycięty, ale pole i przycisk są w pełni dostępne) |
| U3 | „Cofnij (6 s)” → „Cofnij (1 s)”: licznik odlicza, okno ok. 10 s |
| U4 | „Cofnięto 2 wpisy z dziennika.” |
| U5 | pod przyciskami 1–5: „Dotknij ponownie wybranej cyfry, aby wyczyścić.”; przyciski nie przeskakują; ponowne dotknięcie czyści |
| U6 | zapis przy brakującej ilości przewija do „Pomidory w puszce”, podświetla pole na czerwono, ustawia w nim kursor i otwiera klawiaturę |
| U7 | „Majeranek suszony”; kolejność „Pieprz… → Płatki owsiane → Pomidor, surowy → Pomidory…”, „Żelki” po „Ziemniaki” |

### Stan telefonu na koniec

- APK z `main` zbudowany z czystej kopii `origin/main` = `831c770` (`assembleGpt` 22:18), zainstalowany 22:18:46.
- „Interfejs i aplikacja” pokazuje „Rewizja kodu: 831c770” (bez „+zmiany”), „Data kompilacji: 2026-12-12 22:16”.
- Dziennik 12.12 pusty, sytość wyczyszczona, tryb dokładny (jak przed kontrolą), rozmowa z Kuchni usunięta.
- „Twoje produkty”: 57. Z tej kontroli doszły Chleb (Mister) i Pomidory w puszce. Pozostałe nowe pozycje (np. Olej kokosowy, Olej słonecznikowy, Oliwa z oliwek, Smalec) nie pochodzą z moich testów.

### NIE sprawdzono na telefonie

- „Wiele z foto”: zgodnie z poleceniem zostaje na osobny test z kluczem API.
- Szkicu po zabiciu procesu.
- Ołówka przy starych wpisach bez składników.
