# Weryfikacja Etapu 15: zamiana składnika w Kuchni, przyprawy w przepisie, ml → g (`5bd508d`)

**Gałąź:** `origin/work/phase15-kitchen-replace-spices-ml`, rodzic `650641a` (= `main`).
- Commit `5bd508d` zmienia 18 plików (+628/−77).
- Bez zmian w Gradle i bez migracji Room.

**Kiedy:** 18.12.2026, 10:00–10:50.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE scalone. `main` zostaje na `650641a`.**

- Bramka jest czerwona: 4 nowe nieudane testy, wszystkie z tego commitu.
- Kompilacja i `assembleGpt` przechodzą.
- Na vivo (build `5bd508d`) wszystkie punkty tekstowe działają poprawnie:
  - zamiana w czacie Kuchni (3 warianty),
  - Zrazy: pieprz i papryka jako 2 składniki, bez nagłówka „Składniki”,
  - Corona 150 ml → 150 g „!”,
  - mąka „podaj gramy” bez „albo ml”.
- Zamiany **głosem** nie sprawdzono (szczegóły niżej).

## Bramka (świeże przebiegi, czyste kopie robocze)

| # | Komenda | Wynik (uruchomione / zaliczone / nieudane / pominięte) |
|---|---|---|
| 1 | `5bd508d` `:app:testDebugUnitTest --rerun-tasks` | **2792 / 2769 / 5 / 18 — BUILD FAILED** |
| 2 | `5bd508d` `:app:testGptUnitTest` (całość) | 2800 / 2402 / 380 / 18 |
| 2a | `650641a` (`main`) `:app:testGptUnitTest` (całość, dla porównania) | 2791 / 2397 / 376 / 18 |
| 3 | `5bd508d` `:app:testGptUnitTest --tests "*Phase15KitchenReplaceSpicesMlTest" --tests "com.bioos.data.products.GptCatalogTest"` | **10 / 8 / 2 / 0 — BUILD FAILED** |
| 4 | `SettingsNavigationTest`, zimny start | 9 / 9 / 0 / 0 |
| 5 | `:app:assembleGpt -x lintVital…` | BUILD SUCCESSFUL (APK 129 544 834 B) |

**Zestaw nieudanych `testGptUnitTest`.**
- 376 błędów środowiskowych jest identycznych jak na `main`.
- Różnica to dokładnie te same 4 nowe błędy co w `testDebugUnitTest`.

**Piąty błąd w `testDebugUnitTest`.**
- `SquatHistoryTest › squatSetsAppearInOrderUnderTheCorrectTrainingDate`: `ComposeTimeoutException` w `SquatHistoryTest.kt:116`.
- Ten commit nie zmienia Siły, więc to wygląda na niestabilny test UI.
- Uruchomiony osobno na tej samej kopii (`:app:testDebugUnitTest --rerun-tasks --tests "com.bioos.ui.SquatHistoryTest"`) przechodzi: 2 / 2 / 0. To niestabilność testu, nie błąd Etapu 15.

## Nieudane testy (dokładnie)

### 1. `Phase15KitchenReplaceSpicesMlTest` › „speech gate i speech edits rozpoznaja warianty zamiany skladnika” (linia 64)

```
java.lang.AssertionError: expected null, but was:<Replace(target=nazwę, replacement=zupa, hasQuantity=false)>
```

**Objaw.** `SpeechEdits.parse("Zmień nazwę na zupa")` zwraca zamianę produktu „nazwę” na „zupa”. Test oczekuje `null`.

**Prawdopodobna przyczyna (hipoteza, nie sprawdzona osobnym uruchomieniem).**
- `SpeechEdits.kt:23`: `META_TARGET = Regex("""^(?:ilość|…|wagę|…|gramaturę|…|nazwę|nazwe|…)\b""")`.
- Od JDK 19 `\b` w `java.util.regex` działa tylko dla ASCII (tak jak `\w`). Bramka działa na JDK 25.
- Po słowie zakończonym polską literą (nazwę, wagę, gramaturę, ilość) granica `\b` więc nie występuje i wykluczenie nie działa. Wersje bez ogonków („nazwe”, „wage”) przechodzą.
- Na Androidzie (regex ICU) `\b` może zachowywać się inaczej. Tego nie sprawdzono.

**Kierunek poprawki.** Zamiast `\b` użyć `(?![\p{L}\d])`.

### 2. `Phase15KitchenReplaceSpicesMlTest` › „zamiana na niejednoznaczny produkt parkuje pozycje do wyboru w miejscu starej linii” (linia 128)

```
java.lang.AssertionError: Simulated(message=Zamiana: Jajka 60 g → Serek wiejski naturalny (Piątnica) 60 g: −25,2 kcal, … Zamiana zastosowana w szkicu., …
```

**Objaw.** Test oczekuje `ToolResult.Ambiguous` dla „Zamień jajka na serek wiejski”. Wykonawca wybrał „Serek wiejski naturalny (Piątnica)” i zamianę zastosował.

**Przyczyna: założenie testu jest błędne.**
- `KitchenTestKit` ma dwa serki wiejskie: naturalny (Piątnica) i light (Mlekovita).
- `VariantRank` (decyzja 32) wybiera wariant typowy bez pytania.
- Na tym samym zachowaniu opiera się istniejący `KitchenToolExecutorTest:21`.

**Na vivo prawdziwy przypadek niejednoznaczny działa.** „zamień majonez winiary na grzyby suszone” odkłada pozycję jako „do wyboru” (3 opcje) w miejscu starej linii.

**Kierunek poprawki.** W teście użyć frazy z różnymi produktami o tym samym kluczu typowości albo dodać takie produkty do zestawu.

### 3–4. `AmountInputTest` (linie 52 i 68)

Asercje:
- „produkt bez gestosci i bez wagi lyzki - prosba o gramy, bez domyslnego 1 g na ml”,
- „produkt jeszcze nieznany - tylko gramy albo plyn o znanej gestosci z nazwy”.

```
assertTrue(bad(AmountInput.parse("200 ml", prod("Mąka pszenna"))).contains("podaj gramy albo ml"))   // :52
assertTrue(bad(AmountInput.parse("200 ml", null, "mąka")).contains("podaj gramy albo ml"))           // :68
```

**Przyczyna: stare asercje.**
- Etap 15 celowo zmienił komunikat na „… na gramy — podaj gramy.” (bez „albo ml”), zgodnie z zadaniem.
- Starych testów nie zaktualizowano.

**Kierunek poprawki.** Sprawdzać „podaj gramy” i brak „albo ml”, tak jak robi to nowy test etapu. To jest przejście na nowe wymaganie, nie rozluźnienie asercji.

## Vivo (build `5bd508d` z gałęzi, nie `main`)

APK z czystej kopii `5bd508d` (`assembleGpt`) zainstalowano o 10:23:53. Przed instalacją sprawdzono ekran: Dziś, bez otwartego formularza.

### Kuchnia, czat (tekst)

Szkic zawierał „grzyby suszone 15 g”, przypisane do „Grzyby suszone Shii-take (Asia Style)”.

| Polecenie | Wynik |
|---|---|
| „zamień grzyby suszone na majonez winiary” | ✅ W miejscu starej pozycji jest „majonez winiary (Winiary) 15 g · OFF” (ilość zachowana). Komunikat: „Zamiana: Grzyby suszone Shii-take 15 g → majonez winiary (Winiary) 15 g: +62,4 kcal, białko −1,8 g, tłuszcz +11,1 g, węglowodany −7,7 g. Razem po zamianie: 105 kcal. Zamiana zastosowana w szkicu.” Pozycje: 1. |
| „zamień majonez winiary na grzyby suszone” (fraza niejednoznaczna) | ✅ Pozycja „grzyby suszone, 15 g” czeka w szkicu jako „do wyboru” w miejscu majonezu (3 opcje, „Nic nie jest zaznaczone”). Bez duplikatu. |
| „zamień grzyby suszone na 30 g majonezu winiary” (nowa gramatura) | ✅ Wynik: „majonez winiary (Winiary) 30 g”, 210 kcal. „Zamiana: … 15 g → majonez winiary (Winiary) 30 g: +167,4 kcal … Razem po zamianie: 210 kcal.” |

### Tryb kuchenny (mowa)

**Zamiany głosem NIE sprawdzono.**
- Tryb kuchenny ruszył. Rozpoznawanie działa: logcat `STT/gemini model=gemini-3.1-flash-lite`, więc pole modelu STT nie blokuje już startu.
- Rozpoznano dwie wypowiedzi, ale żadna nie była moim poleceniem z głośnika komputera:
  - „dodaj 200 g jogurtu Pilos” (nagrana 4 s po starcie, zanim zacząłem mówić),
  - „Dodaj 20 g grzyby suszone.”.
- Obie się dodały: Jogurt naturalny (Pilos) 200 g „z mowy” oraz grzyby suszone 20 g „do wyboru”.
- Polecenie TTS „Zamień majonez winiary na grzyby suszone.” nie zostało rozpoznane.
- Najpewniej przy telefonie mówiła osoba, a syntezator z komputera był za cichy (tak było też wcześniej).

### Ponowny import „Zrazy” (Wklej link → `https://aniagotuje.pl/przepis/zrazy`)

Strona nie ma danych schema.org, więc tekst (8567 znaków) poszedł do AI po potwierdzeniu.

Logcat:

```
Import przepisu: proba 3: model zwrocil 12 skladnikow, zaakceptowano 12, odrzucono 0 []; krokow 9; w tekscie widac ok. 7 skladnikow i 21 krokow; niepelna=true
```

- ✅ **Pieprz i papryka to dwa osobne składniki**, każdy z własną ilością:
  - „pół łyżeczki pieprzu (≈ 1,15 g) !”: Pieprz czarny mielony, domyślny wybór przyprawy „!”, 2,5 ml, masa z miary USDA „!”;
  - „płaska łyżeczka słodkiej papryki (≈ 2,3 g)”: Papryka słodka mielona.
  - Wspólne „Z tekstu: „przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki””.
  - Razem 12 pozycji z 11 linii strony.
- ✅ **Nagłówek „Składniki” zniknął.** Pierwsza pozycja ma „Z tekstu: „około 700 g chudszej wołowiny - na osiem zrazów”” (wcześniej było „Składniki około 700 g …”).
- Uwaga spoza Etapu 15: ostrzeżenie „! kroki: 9 z ok. 21 zdań w tekście”. To kontrola kompletności z decyzji 53, model po 3 próbach dał 9 kroków.
- Szkic importu usunięto. Na liście zostały: Zrazy (id 10, bez zmian) i Ciapkapusta.

### Ilość „150 ml” (Dieta → Szukaj produktu, bez dodawania do dziennika)

| Produkt | Wynik |
|---|---|
| Corona Extra (Corona), OFF | ✅ „150 ml = 150 g ! — 150 ml × 1,00 g/ml (założenie: napój)”, wpis 63 kcal ! |
| Mąka pszenna (Kaufland), polska baza OFF | ✅ „Nie znam gęstości produktu „Mąka pszenna” do przeliczenia „150 ml” na gramy — podaj gramy.” (bez „albo ml”) |
| Mąka pszenna, baza startowa USDA (dla porównania) | „150 ml = 79,3 g”: waga kubka z danych USDA, bez pytania i bez „!” |

Wyszukiwanie zamknięto bez zapisu. Dziennik z 18.12 ma 0 wpisów.

## Sprzątanie i stan telefonu

**Dane testowe usunięte:**
- szkic importu „Zrazy”,
- rozmowa „Nowy szkic · 18 gru, 10:31”,
- dwa produkty zapisane przez Kuchnię przy wyborze grzybów: „Suszone grzyby Mun - krojone” i „Suszone grzyby Shiitake - krojone” (Tan-Viet, id 134 i 135). Zostały tylko w polskiej bazie.

**Do decyzji: produkt id 136 „Jogurt naturalny (Pilos)”, OFF.**
- Zapisany o 10:34:47 z cudzej wypowiedzi „dodaj 200 g jogurtu Pilos”.
- Zostawiony; można go usunąć jednym stuknięciem.

**Kontrola kopią bazy** (SQLite tylko do odczytu, `kopie_vivo_2026-12-17\etap15_po_testach.sqlite`; plik z telefonu usunięty) w porównaniu z kopią z 09:22:
- przepisy bez zmian (2),
- rozmowy Kuchni: tylko „Przepis: Zrazy”,
- zero wpisów w dzienniku z 18.12.

**Pozostałe kontrole:**
- Download i Documents bez zmian w porównaniu ze stanem przed testem.
- Logcat: 0× „AIza”.
- 0 aktywnych powiadomień BioOS, brak usługi pierwszoplanowej.
- Aplikacja na ekranie Dziś.

**Na telefonie jest build `5bd508d` z gałęzi, nie `main`.**
- Etap 15 nie zmienia schematu Room, więc powrót do `650641a` nie grozi utratą danych.
- Powrót na prośbę użytkownika.

**Obserwacja bez diagnozy:** „Kroki dziś: 0” o 10:45 (tak samo rano).

## NIE sprawdzono na telefonie

- Zamiana składnika **głosem** (Tryb kuchenny i „Dyktuj składniki”). Zdanie musi wypowiedzieć użytkownik, np. „zamień grzyby suszone na majonez winiary” i „zamień grzyby suszone na 30 g majonezu”.
- Zachowanie `SpeechEdits` na Androidzie (regex ICU), w tym „Zmień nazwę na …” i „Zmień wagę na …”, czyli przypadek z błędu nr 1.
- Gęstość z kategorii OFF (`LiquidDensity.fromCategories`, nowe `categories_tags`).
  - Corona Extra została zapisana rano, przed tą wersją, więc gęstość wzięła się najpewniej z nazwy lub marki (lista piw).
  - Do sprawdzenia: świeży skan napoju lub soku spoza listy nazw.
- Zamiana pozycji nieznanej albo bez gramatury na znany produkt (sprawdzona tylko w teście JVM).
- Rozdzielanie przypraw w innym przepisie niż Zrazy i ścieżka JSON-LD z linią „przyprawy: A; B”.
- „Gotuj” (`CookingModeScreen`, zmiana o 1 linię).
