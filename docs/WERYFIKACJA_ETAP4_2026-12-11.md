# Weryfikacja Etapu 4: `work/phase4-treadmill-diet-polish` @ `a5b90b9` (11 grudnia 2026)

Oznaczenia: **[uruchomione]** = świeży przebieg na tym komputerze, **[kod]** = z czytania kodu, **[vivo]** = sprawdzone na telefonie vivo V2366GA.

Zakres commitu (21 plików, +2079 / −14):
- polskie nazwy pozycji referencyjnych (USDA, Matvaretabellen, CIQUAL);
- tryb prosty diety i sytość 1–5 z przedziałem białka;
- bieżnia: kalkulator ACSM, parser i skaner Bluetooth FTMS, autopilot prędkości i nachylenia;
- DFA-α1 na żywo z R-R pasa H9 i estymacja VT1.

`main` stoi na `d249b98` (Etapy 0–3 już scalone), więc scalenie Etapu 4 byłoby przewinięciem o jeden commit.

## 0. Werdykt

**Bramka JVM jest czerwona: `testDebugUnitTest` 2696 / 2677 / 1 / 18.** Nie przechodzi `SexTest`, który pilnuje, żeby w tekstach aplikacji nie było form typu „zrobiłem/zapisałem”. Test uznał słowo „masłem” z nowych tekstów trybu prostego za taką formę (K1, sekcja 2).

`GptCatalogTest` 1/1, `assembleGpt` OK.

**Zgodnie z poleceniem nie scaliłem gałęzi do `main`.**

Z jednolinijkową poprawką testu (dopisanie „masłem” do dozwolonych słów) cała bramka jest zielona: **2696 / 2678 / 0 / 18** (osobna kopia robocza, nic nie wypchnięte).

Przegląd kodu w punktach z polecenia, bez błędów krytycznych:
- **Rozpoznawacz:** zamrożony rozpoznawacz nie ma regresji. Pomiar zbiorów kontrolnych z bazą PL daje identyczny wynik na `d249b98` i `a5b90b9`.
- **Równania ACSM:** poprawne.
- **Parser FTMS `0x2ACD`:** zgodny ze specyfikacją, łącznie z odwróconym bitem 0.
- **DFA-α1:** bramka artefaktów 5% i etykieta „estymacja” są na miejscu.
- **`EnergyMath`:** nietknięty.

**Na telefonie działa wszystko, co dało się sprawdzić bez bieżni i pasa:**
- przełącznik trybu diety;
- sytość;
- przedział białka;
- polska nazwa pozycji USDA;
- kalkulator ACSM (wynik zgodny z ręcznym rachunkiem);
- zapis sesji i rekomendacja (zgodna z ręcznym rachunkiem).

**Uwagi do poprawy:**
- **P2, przed pierwszym użyciem FTMS na siłowni:**
  - E1: dane z kolejnych pakietów FTMS się nadpisują;
  - E2: skaner łączy się z pierwszą znalezioną bieżnią i skanuje bez limitu czasu.
- **P3:**
  - E3: możliwy wyjątek przy dolnej granicy strefy 2 poniżej 50 bpm;
  - E4: błędna „pozycja źródłowa” przy starych produktach USDA;
  - E5: zapisanej sesji bieżni ani sytości nie da się usunąć ani poprawić;
  - E6: drobiazgi.

**Decyzja:** po K1 Etap 4 można scalić. E1 i E2 trzeba poprawić przed pierwszym treningiem z bieżnią przez Bluetooth.

## 1. Bramka JVM **[uruchomione]**

Kolejno, po `./gradlew --stop`, bez równoległych zadań:

| Komenda | Wynik |
|---|---|
| `./gradlew :app:testDebugUnitTest --rerun-tasks` | **BUILD FAILED** (3 min 11 s): **2696 / 2677 / 1 / 18** |
| `./gradlew :app:testGptUnitTest --tests "com.bioos.data.products.GptCatalogTest" --rerun-tasks` | BUILD SUCCESSFUL: **1 / 1 / 0** |
| `./gradlew :app:assembleGpt` | BUILD SUCCESSFUL (APK 11.12 15:33:50) |
| kopia `a5b90b9` + poprawka K1 (1 linia w `SexTest.kt`), `testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL (3 min 17 s): **2696 / 2678 / 0 / 18**, `SexTest` 14/14 |

- Nieudany test: `SexTest` › „w tekstach aplikacji nie ma form rodzajowych 1 osoby”. Komunikat: `SimpleDietAdvisor.kt:134: masłem`, `:152: masłem`, `:153: masłem`.
- Nowe testy przechodzą wszystkie:

  | Test | Wynik |
  |---|---|
  | `TreadmillAcsmAndFtmsTest` | 5/5 |
  | `DfaAlpha1Test` | 4/4 |
  | `SimpleDietAdvisorTest` | 7/7 |
  | `PolishProductDisplayTest` | 6/6 |

  Względem `d249b98` (2674) przybyły 22 testy.
- `SquatHistoryTest` 2/2 (siódmy zielony przebieg z rzędu).
- 18 pominiętych to te same co wcześniej, m.in. pomiary zbiorów kontrolnych bez bazy PL („brak bazy PL”). Dlatego rozpoznawacz zmierzyłem osobno (sekcja 2a).

## 2. Uwagi z kodu

### K1 · P1 · Czerwony `SexTest` przez słowo „masłem” **[uruchomione] [kod]**

- `SexTest.kt:146–163` szuka w źródłach słów zakończonych na `łem`/`łam` (forma 1. osoby). „Masłem” (narzędnik od „masło”) pasuje do tego wzorca, choć nie jest formą osobową.
- Teksty w `SimpleDietAdvisor.kt`:
  - `:134`: „1 kromkę pieczywa z masłem”;
  - `:152`: „koktajl z bananem i masłem orzechowym”;
  - `:153`: „banan z masłem orzechowym”.
- Poprawka (sprawdzona na kopii, daje zieloną bramkę):
  ```diff
  -        val allowedWords = setOf("ródłem", "tyłem", "Wysyłam", "wysyłam")
  +        val allowedWords = setOf("ródłem", "tyłem", "Wysyłam", "wysyłam", "masłem", "Masłem")
  ```
- Druga możliwość to przeredagowanie trzech tekstów, ale „masło orzechowe” w narzędniku i tak wróci w kolejnych poradach.

### 2a. Punkty z polecenia

**Zamrożony rozpoznawacz (ControlSet / RecognizerEval): bez regresji** **[kod] [uruchomione]**
- Commit nie zmienia żadnego pliku rozpoznawacza, słownika (`ingredient_dict.tsv`), zbiorów kontrolnych ani `gold/`.
- `IngredientDict.catalog` dalej buduje produkty z angielskim `name`; polska nazwa idzie do nowego pola `polishLabel`. Wyświetlana nazwa (`displayName`) zmienia się tylko w interfejsie i komunikatach.
- W rozpoznawaczu i zbiorach kontrolnych `displayName` nie jest używany.
- **Pomiar:** `ControlSet*Test` i `RecognizerEvalTest` z bazą PL (`BIOOS_PL_FILE` = kopia `off_pl_v2.tsv.gz` spoza repo) na `d249b98` i na `a5b90b9`. Wydruk obu przebiegów jest **identyczny co do znaku**. Przykładowo zbiór 2: 310 wierszy, pewne 246, błędne 14 = 5,7% wśród pewnych.

**Równania ACSM: poprawne** **[kod] [vivo]**
- Wzory w `TreadmillAcsm.compute`:
  - chód: VO₂ = 0,1·v + 1,8·v·G + 3,5;
  - bieg: VO₂ = 0,2·v + 0,9·v·G + 3,5;
  - v w m/min, G jako ułamek;
  - MET = VO₂/3,5;
  - kcal/min = VO₂·kg/200.
- Wartości są ograniczone do sensownego zakresu: nachylenie 0–30%, prędkość 0–25 km/h.
- Na telefonie wyniki zgadzają się z ręcznym rachunkiem (sekcja 3).
- Uwaga P3: tryb AUTO przełącza na równanie biegu powyżej 6,5 km/h, a w interfejsie nie ma wyboru „chód/bieg”. Szybki marsz 7 km/h policzy się jak bieg. ACSM zaleca równanie biegu dopiero od ok. 8 km/h, a między 6 a 8 km/h według faktycznego sposobu poruszania się.

**Parser FTMS Treadmill Data `0x2ACD`: zgodny ze specyfikacją** **[kod]**
- **Bit 0 (More Data):** pole prędkości jest w pakiecie, gdy bit 0 = 0. Parser czyta je przy `flags and 1 == 0`. Test sprawdza oba przypadki.
- **Pola w kolejności bitów 1–10:**

  | Bit | Pole | Rozmiar |
  |---|---|---|
  | 1 | średnia prędkość | uint16 |
  | 2 | dystans | uint24 |
  | 3 | nachylenie i kąt rampy | 2 × sint16, 0x7FFF = brak |
  | 4 | przewyższenie | 2 × uint16 |
  | 5 | tempo chwilowe | uint8 |
  | 6 | tempo średnie | uint8 |
  | 7 | energia | 5 B |
  | 8 | tętno | uint8 |
  | 9 | MET | uint8 |
  | 10 | czas | uint16 |

  Rozmiary i kolejność zgadzają się z FTMS v1.0.
- Ucięty pakiet daje wynik częściowy, bez wyjątku. Bity 11–12 (czas pozostały, siła/moc) leżą za czasem, więc ich pominięcie niczego nie przesuwa.

**DFA-α1: bramka artefaktów ≤ 5% i etykieta „estymacja” są na miejscu** **[kod]**
- `DfaAlpha1.compute` liczy odsetek artefaktów przez istniejący `RrFilter`. Powyżej 5% zwraca `TOO_NOISY` bez wartości α1, z komunikatem „zwilż elektrody pasa H9”. Poniżej 120 czystych uderzeń zwraca `INSUFFICIENT_DATA`.
- Algorytm to standardowe DFA (skale 4–16, odcięcie trendu liniowego, nachylenie log F(n) do log n). Progi stref:
  - α1 > 0,80: poniżej VT1;
  - 0,70–0,80: okolice VT1;
  - 0,50–0,70: powyżej VT1;
  - poniżej 0,50: wysoka intensywność.
- Każdy wynik OK ma w opisie „estymacja” i „sprawdź testem mowy”; `Vt1Estimate.note` też.
- Na ekranie Cardio α1 liczy się tylko w aktywnej sesji, z ostatnich 180 uderzeń. `estimateVt1Bpm` nie jest jeszcze podpięty do interfejsu.

**Brak nadpisania `EnergyMath`** **[kod] [vivo]**
- Commit nie zmienia `EnergyMath.kt` ani `DailyTargets.kt`.
- `SimpleDietAdvisor` tylko zwraca poradę. Nie zapisuje celów kcal ani korekty kalorii.
- Tryb prosty zamienia na dziś kartę „Spożyto / Pozostało” na kartę porady. Po powrocie do trybu dokładnego cele są te same (2802 kcal, B 160 / T 80 / W 360 g).

### E1 · P2 · Dane z kolejnych pakietów FTMS się nadpisują **[kod]**

- `TreadmillFtmsScanner.kt:175–180`: `handleBytes` zastępuje cały `latest` nowym pakietem.
- Specyfikacja pozwala bieżni podzielić dane na kilka powiadomień: pierwsze z bitem More Data = 1 nie ma prędkości. Przy domyślnym MTU (20 B ładunku) pakiet z flagami, prędkością, dystansem, nachyleniem, przewyższeniem, energią i czasem (22 B) musi zostać podzielony.
- Wtedy co drugi pakiet ma `speedKmh = null`: na karcie znika prędkość i wyliczenie VO₂, a nachylenie skacze między wartością a brakiem.
- Propozycja: łączyć pola z nowego pakietu z poprzednim stanem (`new.x ?: old.x`). Do tego test na parze pakietów.

### E2 · P2 · Skaner łączy się z pierwszą znalezioną bieżnią i skanuje bez końca **[kod] [vivo]**

- `TreadmillFtmsScanner.kt:72–75`: pierwszy wynik skanowania z serwisem `0x1826` od razu dostaje połączenie. Na siłowni z kilkoma bieżniami FTMS może to być cudza bieżnia. Prędkość i nachylenie byłyby wtedy obce, a aplikacja tego nie pokaże.
- Skanowanie w trybie `SCAN_MODE_LOW_LATENCY` nie ma limitu czasu. Na vivo po 24 s bez bieżni nadal było „Szukam bieżni Bluetooth FTMS (0x1826)…”, a zatrzymał je dopiero „Rozłącz FTMS”.
- Propozycja:
  - lista znalezionych urządzeń (nazwa i siła sygnału) albo potwierdzenie „Połączyć z X?”;
  - limit skanowania ok. 30 s z komunikatem „nie znaleziono”.
- Drobiazg: skaner żyje tak długo jak ekran Cardio (`remember` + `onDispose { stop() }`), więc przejście na inną zakładkę rozłącza bieżnię.

### E3 · P3 · Wyjątek przy dolnej granicy strefy 2 poniżej 50 bpm **[kod]**

- `TreadmillAcsm.kt:100`: `restingBpm.coerceIn(35, zone2Target.first - 15)`. Gdy dolna granica strefy 2 jest mniejsza niż 50, maksimum wypada poniżej minimum i `coerceIn` rzuca `IllegalArgumentException`.
- Wywołanie jest w `remember` karty bieżni, więc ekran Cardio by się wysypał, o ile zapisana jest choć jedna sesja bieżni.
- Ręczne pole „Strefa 2 od” w ustawieniach (`MainActivity.kt:977`) nie ma walidacji. Literówka „11” zamiast „110” wystarczy.
- Propozycja: `coerceIn(35, maxOf(35, zone2Target.first - 15))` albo `return null` przy nierealnej strefie, plus test.

### E4 · P3 · Przy starych produktach USDA „pozycja źródłowa” pokazuje polską nazwę **[kod] [vivo]**

- Nowa reguła zapasowa w `UsdaSourceInfo.description` (`UsdaImport.kt:291`) bierze ostatni alias z przecinkiem i wielką literą.
- Produkt „Bananas, raw” zapisany przed Etapem 4 ma takie aliasy: „banan, banany, banana, bananas, Banan, surowy”. Reguła wybiera więc „Banan, surowy”.
- **vivo:** „Źródło: USDA FoodData Central, SR Legacy (wydanie kwiecień 2018) • pozycja źródłowa: „Banan, surowy” • wartości na 100 g z tej pozycji”. Według kodu przed tym commitem dopisku „pozycja źródłowa” przy tym produkcie w ogóle nie było. Angielski opis to tu po prostu `name`.
- Propozycja: najpierw `UsdaNameMap.rules.firstOrNull { it.description == p.name }`, a w ostatniej regule pomijać aliasy, które są polską nazwą z `UsdaNameMap`.
- Pokrewne: na liście produkt nazywa się „Banan, surowy”, a w formularzu „Edytuj” pole „Nazwa” ma „Bananas, raw”. To spójne z kodem (`name` się nie zmienia), ale może dziwić.

### E5 · P3 · Sesji bieżni i sytości nie da się usunąć ani poprawić **[kod] [vivo]**

- Sesje bieżni (do 10) i sytość (do 14 dni) są w SharedPreferences (`treadmill_logs_raw`, `satiety_log_raw`), nie w Room.
- W interfejsie nie ma usuwania ani edycji. Pomyłka w tętnie (np. 145 zamiast 115) zostaje i przez ostatnią sesję wyznacza kierunek autopilota. Sytości nie da się cofnąć, tylko zmienić na inną liczbę.
- Propozycja: lista ostatnich sesji z „Usuń” (wystarczy w rozwiniętym kalkulatorze).

### E6 · Drobiazgi **[kod] [vivo]**

- **Białko dwa razy na karcie trybu prostego:** w objaśnieniu i w osobnym wierszu „Białko docelowe”.
- **Rozjazd tekstu z progami w masie:** porada „utrzymaj” pojawia się już od +0,15%/tydz., a nagłówek mówi „Tempo masy w celu (+0,25–0,50%/tydz.)”.
- **Kropka w polach kalkulatora:** pola mają domyślnie „5.5” / „6.0”, a reszta aplikacji używa przecinka. Przecinek przy wpisywaniu działa.
- **Brak górnej granicy prędkości przy zapisie:** obliczenie i tak przycina wartość do 25 km/h.
- **Literówka w KDoc** `TreadmillFtmsScanner`: „Pozwala na spike na bieżni”.

## 3. Telefon **[vivo]**

APK z `a5b90b9` (`assembleGpt`, 15:33:50) zainstalowany 11.12 o 15:35:15. vivo poprosiło o „Continue installing”; potwierdziłem, bo instalacja była w poleceniu. Wcześniej adb widział telefon jako `unauthorized`, bo Android po kilku dniach bez połączenia cofnął zgodę. Po potwierdzeniu zgody na telefonie adb działał.

| Co | Wynik |
|---|---|
| Dieta, tryb dokładny | Karta „Sytość i tryb diety” z przyciskiem „Przełącz na tryb prosty”, pięcioma przyciskami sytości i „Przedział białka: 128–160 g/dzień”. Dla 80 kg i celu „Masa” to 1,6–2,0 g/kg, zgadza się. |
| Sytość 3 | „Sytość dziś: 3/5 (W sam raz)”, przycisk 3 zaznaczony, wartość zostaje po zmianie trybu. |
| Przełącz na tryb prosty | Karta „Tryb prosty diety”: „Zbieram trend wagi (0/3 w tym tyg., 1/3 w poprz.)”, „Waż się codziennie rano…”, „Białko docelowe: 128–160 g/dzień (1,6–2,0 g/kg)”, sytość 3/5. Karta „Spożyto/Pozostało” na dziś schowana. |
| Tryb dokładny (powrót) | Wraca karta „Spożyto — / 2 802 kcal” i pasek sytości. |
| Polska nazwa USDA, „Twoje produkty” | Zapisany 9.12 „Bananas, raw” wyświetla się jako **„Banan, surowy”** (89 kcal, USDA FoodData Central). Informacja o źródle ma błąd E4. |
| Polska nazwa USDA, wyszukiwarka dziennika | „banan” daje „Banan, surowy · 89 kcal/100 g · baza startowa (USDA)” nad pozycjami z polskiej bazy. |
| Cardio: karta „Bieżnia · FTMS i koszt O₂ (ACSM)” | Bez sesji: „Połącz bieżnię Bluetooth (FTMS) albo zapisz 1 sesję poniżej…”, „Niepołączono z bieżnią FTMS”, przyciski „Skanuj bieżnię FTMS” i „Kalkulator i zapis”. |
| Kalkulator: 5,5 km/h, 6% | „ACSM (chód): 22,6 ml/kg/min (6,5 MET)”. Ręcznie: v = 91,67 m/min; 9,17 + 9,90 + 3,5 = 22,57; 22,57 / 3,5 = 6,45. Zgadza się. |
| Kalkulator: 9,0 km/h, 0% | „ACSM (bieg): 33,5 ml/kg/min (9,6 MET)”. Ręcznie: 0,2 · 150 + 3,5 = 33,5; 9,57 MET. Zgadza się. |
| Kalkulator: 5,5 km/h, 6%, 145 bpm | „… · 0,156 ml O₂/skurcz”. Ręcznie: 22,57 / 145 = 0,1557. Zgadza się. |
| Zapis sesji | „Zapisano sesję (5,5 km/h, 6,0%, 145 bpm) ✓” |
| Rekomendacja na kolejną sesję | „Następna sesja: 5,5 km/h · nachylenie 4,0% (ok. 19,3 ml O₂/kg/min)” i „Ostatnie śr. tętno (145 bpm) było powyżej Strefy 2 (123–137 bpm) — lekko obniżam obciążenie.” Ręcznie (spoczynkowe 64 bpm): koszt netto 19,07 / 81 bpm = 0,235 na bpm; cel 130 bpm daje 19,04, po ograniczeniu −15% wychodzi 19,18; nachylenie (19,18 − 3,5 − 9,17) / 165 = 3,95% → 4,0%, co daje 19,27 ml/kg/min. Zgadza się co do znaku. |
| Skanuj bieżnię FTMS (bez bieżni w pobliżu) | „Szukam bieżni Bluetooth FTMS (0x1826)…” i przycisk „Rozłącz FTMS”. Po 24 s nadal szuka (E2). „Rozłącz FTMS” wraca do „Niepołączono z bieżnią FTMS”. Bez pytania o zgodę, bo zgoda Bluetooth już była. |

**Dane testowe, które zostały na telefonie** (`com.bioos.platform.gpt`; wariant `gpt` nie jest debuggable, więc `run-as` nie działa, a interfejs nie ma usuwania, E5):
- sesja bieżni 11.12: 5,5 km/h, 6,0%, 145 bpm. Karta bieżni pokazuje przez nią rekomendację „5,5 km/h · nachylenie 4,0%”;
- sytość 3/5 z 11.12.

Tryb diety przywróciłem na „dokładny”. Formularza edycji „Bananas, raw” nie zapisywałem (wyjście bez zmian). Oba wpisy znikną przy czyszczeniu danych przed prawdziwym użyciem, razem z resztą danych testowych.

**NIE sprawdzono na telefonie:**
- połączenie z prawdziwą bieżnią FTMS, odczyt na żywo i podział pakietów (E1): w pobliżu nie było bieżni;
- DFA-α1 na żywo: wymaga aktywnej sesji cardio z pasem H9 na ciele;
- porady trybu prostego z trendem wagi (dodaj/odejmij/utrzymaj) i wpływ sytości: na telefonie jest tylko 1 ważenie z 14 dni, więc widać jedynie „Zbieram trend wagi”;
- polskie nazwy pozycji Matvaretabellen i CIQUAL oraz nazwy w czacie Kuchni, imporcie przepisu i „Wiele z foto”;
- adopcja nowej pozycji USDA z polską nazwą i angielskim aliasem: wymagałaby zapisu kolejnego produktu; jest sprawdzona testem `PolishProductDisplayTest`;
- ekran Cardio przy strefie 2 poniżej 50 bpm (E3): nie zmieniałem ustawień stref.

## 4. Do zrobienia przed scaleniem

1. **K1:** dopisać „masłem”/„Masłem” do `allowedWords` w `SexTest.kt:149` (albo przeredagować 3 teksty) i wypchnąć.
2. Po zielonej bramce scalić `work/phase4-treadmill-diet-polish` do `main` (przewinięcie z `d249b98`).

Przed pierwszym treningiem z bieżnią przez Bluetooth:

3. **E1:** łączenie pól z kolejnych pakietów FTMS i test na parze pakietów.
4. **E2:** wybór bieżni z listy albo potwierdzenie oraz limit czasu skanowania.

Przy okazji: E3 (zabezpieczenie i test), E4 (opis źródła), E5 (usuwanie sesji), E6.

Otwarte z poprzednich etapów, bez zmian:
- czy „Wiele z foto” to posiłek, czy zakupy lub składniki;
- test na prawdziwym zdjęciu z Twoim kluczem (tylko za zgodą);
- K3 z Etapu 3 („+” zapisuje produkt w „Moich produktach”);
- porządek końców linii (`.gitattributes`).

## 5. Weryfikacja poprawek `3c000b6` (K1, E1–E6) **[uruchomione] [kod] [vivo]**

### Werdykt

**Bramka jest znowu czerwona: `testDebugUnitTest` 2699 / 2679 / 2 / 18.** Nie scaliłem gałęzi do `main`.

1. **E3 nie jest poprawione, tylko dostało test.** Nowy test `recommendNext zwraca null zamiast wyjatku przy nierealnej dolnej granicy strefy 2 (E3)` pada na `IllegalArgumentException: Cannot coerce value to an empty range: maximum -4 is less than minimum 35` (`TreadmillAcsm.kt:100`). Plik `TreadmillAcsm.kt` w tym commicie się nie zmienił.
2. **`SettingsNavigationTest` › `preferencjeProduktowOdswiezajaPropozycjeIZapamietujaDecyzjeOnline` przekroczył czas oczekiwania** (`ComposeTimeoutException … 10000 ms`, `SettingsNavigationTest.kt:385`). `3c000b6` nie zmienia ustawień. Test okazał się niestabilny niezależnie od Etapu 4 (szczegóły niżej).

Pozostałe poprawki są dobre w kodzie. Na telefonie działa wszystko, co było do sprawdzenia: E4, E5, E2 oraz przełącznik Auto/Chód/Bieg i przecinki.

**Z jednolinijkowym zabezpieczeniem E3 pełna bramka jest zielona: 2699 / 2681 / 0 / 18** (kopia robocza, nic nie wypchnięte).

### Bramka

Kolejno, po `./gradlew --stop`:

| Komenda | Wynik |
|---|---|
| `./gradlew :app:testDebugUnitTest --rerun-tasks` | **BUILD FAILED** (3 min 27 s): **2699 / 2679 / 2 / 18** |
| `./gradlew :app:testGptUnitTest --tests "com.bioos.data.products.GptCatalogTest" --rerun-tasks` | BUILD SUCCESSFUL: **1 / 1 / 0** |
| `./gradlew :app:assembleGpt` | BUILD SUCCESSFUL (APK 11.12 16:27:31) |
| kopia `3c000b6` + zabezpieczenie E3 (2 linie w `TreadmillAcsm.kt`), `testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL: **2699 / 2681 / 0 / 18** |
| `3c000b6`, sam `SettingsNavigationTest` (2 przebiegi) | 9 / 8 / 1 w obu, ale za każdym razem inny test: `preferencjeProduktow…` (`:385`), potem `interfejsPokazujeWersjeILicencje…` (`:416`) |
| `d249b98` (dzisiejszy `main`), sam `SettingsNavigationTest` (2 przebiegi) | 9 / 8 / 1 w obu: `interfejsPokazujeWersjeILicencje…` (`:416`) |

Przybyły 3 testy: E1 i E3 w `TreadmillAcsmAndFtmsTest`, E4 w `PolishProductDisplayTest`.

Proponowana poprawka E3 (sprawdzona na kopii, daje zieloną bramkę):

```diff
     ): TreadmillTarget? {
+        // nierealna strefa 2 (literówka w ustawieniach, odwrócony zakres): brak rekomendacji zamiast wyjątku w coerceIn
+        if (zone2Target.first < 50 || zone2Target.last <= zone2Target.first) return null
         val valid = recentLogs.filter { it.speedKmh > 0.5 && it.avgBpm in 50..220 }
```

Plik z poprawką: `phase4_e3_fix.diff` (kopia w folderze roboczym).

**`SettingsNavigationTest`:** ten test jest niestabilny już na `main` (`d249b98`). Uruchomiony osobno padł we wszystkich 4 przebiegach (2 na `d249b98`, 2 na `3c000b6`), zawsze na przekroczeniu 10 s w `waitUntil`, za każdym razem na jednym z dwóch testów. W pełnych przebiegach zwykle przechodzi: zielony w pełnych bramkach `d249b98`, `a5b90b9` (dwa przebiegi z poprawką K1) i `3c000b6` z poprawką E3; padł tylko w pełnej bramce `3c000b6`. To nie jest regresja Etapu 4, ale przez niego wynik bramki zależy od przypadku. Propozycja: osobny commit stabilizujący, np. dłuższy limit w `waitFor` albo `rule.waitForIdle()` przed `waitUntil`, żeby bramka była powtarzalna.

### Poprawki w kodzie **[kod]**

| Uwaga | Stan | Co zrobiono |
|---|---|---|
| K1 | OK | `masłem`/`Masłem` w `allowedWords` (`SexTest.kt:149`), dokładnie jak w propozycji |
| E1 | OK | `FtmsTreadmillSample.mergeWith` łączy pola (`nowe ?: stare`); skaner łączy każdy pakiet z poprzednim stanem; test na parze pakietów (prędkość z pierwszego, nachylenie i czas z drugiego) |
| E2 | OK | Skan zbiera listę bieżni posortowaną po sile sygnału; połączenie dopiero po kliknięciu „Połącz: nazwa (RSSI dBm)”; limit 30 s (`Handler.postDelayed`, kasowany przy każdym zatrzymaniu) z komunikatem „nie znaleziono” albo „wybierz bieżnię z listy” |
| E3 | **NIE** | Jest tylko test; `recommendNext` bez zmian, test pada |
| E4 | OK | `UsdaSourceInfo.description` najpierw sprawdza, czy `name` to angielski opis z `UsdaNameMap`; reguła zapasowa pomija polskie nazwy z `UsdaNameMap`; test na „Bananas, raw” |
| E5 | OK | Ponowne kliknięcie zaznaczonej sytości czyści dzisiejszy wpis; w rozwiniętym kalkulatorze lista 5 ostatnich sesji z „Usuń” |
| E6 | OK | Białko raz na karcie trybu prostego; próg porady „utrzymaj” w masie podniesiony do +0,25%/tydz. (zgodny z nagłówkiem); przecinki w polach; walidacja prędkości 0,5–25 km/h i nachylenia 0–30%; przełącznik Auto/Chód/Bieg (dla podglądu i odczytu na żywo); literówka w KDoc poprawiona |

Uwagi drobne (nie blokują):
- Czyszczenie sytości działa tylko dla dzisiejszego dnia. Wpisu z poprzedniego dnia nie da się już wyczyścić. Ostatni wpis testowy był z dzisiaj, więc tu nie przeszkadzało.
- Wybór chód/bieg nie trafia do zapisanej sesji ani do autopilota (`recommendNext` dalej sam rozpoznaje chód lub bieg po prędkości).
- Lista sesji pokazuje 5 z maks. 10 zapisanych. Starsze da się usunąć dopiero po usunięciu nowszych.

### Telefon **[vivo]**

APK z `3c000b6` zainstalowany 11.12 o 16:28:28 (vivo „Continue installing” potwierdzone, bo instalacja była w poleceniu).

| Co | Wynik |
|---|---|
| E5, Dieta: sytość | Przed: „Sytość dziś: 3/5 (W sam raz · kliknij ponownie, aby wyczyścić)” (wpis testowy z 11.12). Po kliknięciu 3: „Sytość dziś (1 = głodny, 5 = przejedzony):”, żaden przycisk nie zaznaczony; zostaje tak po wyjściu z Diety i powrocie. |
| E6, tryb prosty | Białko jeden raz („Optymalny przedział białka dla 80,0 kg: 128–160 g/dzień (1,6–2,0 g/kg).”). Powrót do trybu dokładnego. |
| E4, Produkty i dania | „Banan, surowy” → „Źródło: USDA FoodData Central, SR Legacy (wydanie kwiecień 2018) • pozycja źródłowa: „Bananas, raw” • wartości na 100 g z tej pozycji”. |
| E2, Skanuj bieżnię FTMS | „Szukam bieżni Bluetooth FTMS (0x1826, maks. 30 s)…”, przycisk „Zatrzymaj skan”. Po ok. 30 s samo: „Nie znaleziono bieżni FTMS w pobliżu (limit 30 s).”, przycisk wraca do „Skanuj bieżnię FTMS”. Mój pomiar: zmiana widoczna w odczycie po 35 s, przy odczytach ekranu co kilka sekund. |
| E2/E6, kalkulator | Przełącznik „Auto / Chód / Bieg”, pola „5,5” i „6,0” z przecinkiem. 5,5 km/h i 6%: „Bieg” daje „ACSM (bieg): 26,8 ml/kg/min (7,7 MET) · 0,185 ml O₂/skurcz” (ręcznie 18,33 + 4,95 + 3,5 = 26,78; 26,78 / 145 = 0,185). „Chód” i „Auto” dają 22,6 (6,5 MET). |
| E5, Cardio: lista sesji | „Ostatnie zapisane sesje bieżni: 2026-12-11 · 5,5 km/h · 6,0% · 145 bpm” z „Usuń”. Po „Usuń” lista znika, a karta wraca do „Połącz bieżnię Bluetooth (FTMS) albo zapisz 1 sesję poniżej…” (bez rekomendacji); zostaje tak po wyjściu z Cardio i powrocie. |

**Dane testowe z 11.12 są usunięte:** sytość 3/5 i sesja bieżni 5,5 km/h, 6%, 145 bpm. Tryb diety: dokładny.

**NIE sprawdzono na telefonie:**
- lista znalezionych bieżni i połączenie z wybraną (E2): w pobliżu nie ma bieżni FTMS;
- łączenie podzielonych pakietów (E1): sprawdzone tylko testem;
- wyjątek przy strefie 2 poniżej 50 bpm (E3): nie zmieniałem ustawień stref; błąd potwierdza test JVM;
- próg porady „utrzymaj” w trybie prostym (E6): na telefonie jest za mało ważeń na trend.

### Decyzja

**`3c000b6` nie przechodzi bramki, więc nie scalam do `main`.**

Do zrobienia:
1. **E3:** dodać zabezpieczenie w `TreadmillAcsm.recommendNext` (diff wyżej) i wypchnąć.
2. **`SettingsNavigationTest`:** ustabilizować osobnym commitem (problem jest już na `main`). Scalenie dopiero po pełnym zielonym przebiegu `--rerun-tasks` na commicie z gałęzi.
3. Po zielonej bramce na commicie z gałęzi scalić `work/phase4-treadmill-diet-polish` do `main`.

## 6. Weryfikacja `717a9b0` (E3) i `00bc0c0` (stabilizacja `SettingsNavigationTest`) **[uruchomione] [kod]**

### Werdykt

**Bramka jest czerwona już na pierwszym kroku.** `SettingsNavigationTest` uruchomiony osobno: **9 / 7 / 2 / 0**. Nie scaliłem gałęzi do `main` i nie instalowałem APK. `main` zostaje na `d249b98`.

- **E3 jest poprawione.** Pełny zestaw testów jest zielony: 2699 / 2681 / 0 / 18. `GptCatalogTest` i `assembleGpt` też przechodzą.
- **Dłuższe limity czasu z `00bc0c0` nie stabilizują testu.** Przyczyną nie jest wolna maszyna. Wynik odczytu zapisany w tle z wątku IO czasem nie dociera do ekranu. Opis i poprawka sprawdzona na kopii są niżej.

### Bramka

Kolejno, po `./gradlew --stop` (kopia gałęzi na `00bc0c0`):

| Komenda | Wynik |
|---|---|
| `./gradlew :app:testDebugUnitTest --tests "com.bioos.ui.SettingsNavigationTest" --rerun-tasks` | **BUILD FAILED (3 min): 9 / 7 / 2 / 0.** Pady: `interfejsPokazujeWersjeILicencje…` (`:419`) i `preferencjeProduktow…` (`:387`), oba `ComposeTimeoutException` po pełnych 25 000 ms |
| `./gradlew :app:testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL (2 min 49 s): **2699 / 2681 / 0 / 18**. `SettingsNavigationTest` przechodzi 9/9 w 12 s |
| `./gradlew :app:testGptUnitTest --tests "com.bioos.data.products.GptCatalogTest" --rerun-tasks` | BUILD SUCCESSFUL: **1 / 1 / 0** |
| `./gradlew :app:assembleGpt` | BUILD SUCCESSFUL (APK 11.12 22:25:44) |

### E3 **[kod]**

`recommendNext` zwraca `null`, gdy `zone2Target.first < 60`, gdy `last <= first` albo gdy `last > 230`. Dodatkowo `coerceIn(35, maxOf(35, first - 15))`: przy tej osłonie jest to nadmiarowe, ale nieszkodliwe. Próg 60 bpm jest ostrzejszy niż moja propozycja (50), ale realna strefa 2 zawsze go przekracza. Przy `null` miejsca wywołania (`CardioGpsModule` ×2, `TreadmillSectionCard`) po prostu nie pokazują rekomendacji. Test E3 z `3c000b6` przechodzi.

### `SettingsNavigationTest`: przyczyna **[uruchomione]**

**Kiedy pada:**
- `00bc0c0` wydłuża limit z 10 do 25 s i dodaje `waitForIdle()`. To nie pomaga: przy porażce test czeka pełne 25 s, a w udanym przebiegu ten sam warunek spełnia się po 1–2 ms. Nic tu nie jest wolne, test po prostu stoi.
- Osobno, zaraz po `./gradlew --stop`, test padł w **4 z 6** przebiegów. Przy rozgrzanym Gradle przeszedł 2 z 2, a w pełnym zestawie przechodzi.

**Co pokazała diagnostyka** (tymczasowe logi tylko w kopii roboczej):
- Okno „Krój pisma Inter” jest otwarte, ale tekst stoi na „Wczytywanie…”.
- Logi z `produceState` pokazują, że plik został odczytany (4470 znaków) i `value` zostało ustawione. Stało się to jednak na wątku `DefaultDispatcher-worker-N`, a nie na głównym.
- `compose-ui-test` 1.7.6 uruchamia efekty na `UnconfinedTestDispatcher`. Po `withContext(Dispatchers.IO)` nie wraca on na wątek główny, więc stan Compose jest zapisywany z wątku IO.
- W przebiegach, które padają, ten zapis nigdy nie trafia na ekran. Nie pomaga `waitForIdle()`, opróżnienie głównej pętli, `mainClock.advanceTimeByFrame()` / `advanceTimeBy(1000)` ani `Snapshot.sendApplyNotifications()`. Żaden wątek IO nie pracuje i nie ma połkniętego wyjątku.
- Ten sam wzorzec występuje w „Produkty i preferencje” (`QualitySettings.kt`). Po `clearAll()` i `suggestions()`, które są funkcjami zawieszającymi, `message`, `onCleared()` i `result` są ustawiane na wątku, na którym wróciła kontynuacja.
- Na telefonie efekty Compose działają na wątku głównym, więc ten problem dotyczy środowiska testowego, a nie użytkownika. To wniosek z działania dyspozytorów; na telefonie tego nie sprawdzałem.

**Odrzucona poprawka:** `createAndroidComposeRule<ComponentActivity>(effectContext = StandardTestDispatcher())`. Daje **9 / 0 / 9**: wszystkie testy padają na „Cannot access database on the main thread”, bo zapytania Room uruchamiają się wtedy na wątku głównym.

### Proponowana poprawka (2 pliki, bez zmian w testach)

Wynik operacji w tle jest przypisywany do stanu na wątku głównym. Na telefonie nic się nie zmienia, bo efekty i tak działają na wątku głównym. W teście zapis przechodzi przez główną pętlę Robolectric.

```diff
--- a/app/src/main/java/com/bioos/ui/newui/AppInterfaceSettings.kt
         val body by produceState<String?>(null, notice) {
-            value = withContext(Dispatchers.IO) {
+            val text = withContext(Dispatchers.IO) {
                 try {
                     context.assets.open(notice.asset).bufferedReader(Charsets.UTF_8).use { it.readText() }
                 } catch (_: IOException) {
                     "! Nie udało się odczytać dokumentu."
                 }
             }
+            // zapis stanu na wątku głównym: w testach (UnconfinedTestDispatcher) kontynuacja wraca na wątku IO i zapis bywa gubiony
+            withContext(Dispatchers.Main) { value = text }
         }
--- a/app/src/main/java/com/bioos/ui/quality/QualitySettings.kt
+import kotlinx.coroutines.Dispatchers
+import kotlinx.coroutines.withContext
-    fun reload() { scope.launch { stats = runCatching { app.correctionLog.stats() } } }
+    fun reload() { scope.launch { val r = runCatching { app.correctionLog.stats() }; withContext(Dispatchers.Main) { stats = r } } }
-  … scope.launch { app.correctionLog.clearAll(); message = "Dziennik usunięty."; onCleared(); reload() } …
+  … scope.launch { app.correctionLog.clearAll(); withContext(Dispatchers.Main) { message = "Dziennik usunięty."; onCleared(); reload() } } …
-        result = runCatching { app.correctionLog.suggestions(app.choiceMemory.all().map { it.phraseKey }.toSet()) }
+        val r = runCatching { app.correctionLog.suggestions(app.choiceMemory.all().map { it.phraseKey }.toSet()) }
+        withContext(Dispatchers.Main) { result = r } // zapis na wątku głównym (patrz AppInterfaceSettings)
```

Pełny plik: `phase4_settings_flaky_fix.diff` (kopia w folderze roboczym).

**Sprawdzenie na kopii `00bc0c0` z tą poprawką:**

| Przebieg | Wynik |
|---|---|
| z logami, osobno, 4 × po `--stop` z `--rerun-tasks` | 4 × **9 / 9 / 0**. Odczyt na `DefaultDispatcher-worker`, przypisanie na „SDK 35 Main Thread”; licencja widoczna po 1–2 ms |
| czysta wersja (diff wyżej), osobno, 2 × po `--stop` z `--rerun-tasks` | 2 × BUILD SUCCESSFUL: **9 / 9 / 0** (2 min, 2 min 4 s) |
| czysta wersja, pełny `testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL (3 min 37 s): **2699 / 2681 / 0 / 18** |

Bez poprawki 4 z 6 takich przebiegów osobno padało. Sześć zielonych z rzędu przy tej częstości porażek to mocny sygnał, ale nie dowód.

**NIE sprawdzono na telefonie:** okna licencji i usuwania dziennika poprawek po tej zmianie (zmiana nie dotyczy działania na telefonie; APK `00bc0c0` nie był instalowany).

### Decyzja

**`00bc0c0` nie przechodzi pierwszego kroku bramki, więc nie scalam do `main` i nie instaluję APK.**

Do zrobienia:
1. Lead Engineer wprowadza poprawkę wyżej albo równoważną (zapis stanu po operacjach w tle na wątku głównym) i wypycha ją.
2. Powtarzam całą bramkę na commicie z gałęzi. Przy 0 błędach scalam `work/phase4-treadmill-diet-polish` do `main` i instaluję finalny APK `gpt`.

## 7. Weryfikacja `eb3af17` i scalenie do `main` **[uruchomione] [kod]**

### Werdykt

**Bramka jest zielona (0 błędów). `work/phase4-treadmill-diet-polish` scalone do `main` przez przewinięcie: `origin/main` przeszło z `d249b98` na `eb3af17`.**

`eb3af17` zmienia te same 2 pliki co poprawka z sekcji 6 (`AppInterfaceSettings.kt`, `QualitySettings.kt`). Kod jest identyczny z proponowanym diffem, inna jest tylko treść jednego komentarza.

### Bramka

Kolejno, po `./gradlew --stop` (czysta kopia gałęzi na `eb3af17`):

| Komenda | Wynik |
|---|---|
| `./gradlew :app:testDebugUnitTest --tests "com.bioos.ui.SettingsNavigationTest" --rerun-tasks` | BUILD SUCCESSFUL (2 min 8 s): **9 / 9 / 0 / 0** |
| `./gradlew :app:testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL (2 min 54 s): **2699 / 2681 / 0 / 18** |
| `./gradlew :app:testGptUnitTest --tests "com.bioos.data.products.GptCatalogTest" --rerun-tasks` | BUILD SUCCESSFUL (1 min 8 s): **1 / 1 / 0** |
| `./gradlew :app:assembleGpt` | BUILD SUCCESSFUL (29 s), APK 11.12 23:19:25 |

Pierwszy krok uruchamia `SettingsNavigationTest` osobno zaraz po zatrzymaniu Gradle. Bez poprawki ten wariant padał w 4 z 6 przebiegów. Z poprawką przeszedł tu oraz wcześniej 6 razy na kopii (sekcja 6).

### Telefon **[vivo]**

APK z `eb3af17` zainstalowany 11.12 o 23:45:30. Najpierw trzeba było ponownie zatwierdzić debugowanie USB na telefonie. Okno vivo „Continue installing” potwierdziłem, bo instalacja była w poleceniu.

| Co | Wynik |
|---|---|
| Ustawienia → Interfejs i aplikacja | „5.0.0-BIOGem-PRO-GPT”, „Data kompilacji: 2026-12-11 23:18”, „Rewizja kodu: eb3af17”, „Schemat bazy: v37” |
| Źródła i licencje → Krój pisma Inter | Okno od razu pokazuje treść licencji („Copyright 2020 The Inter Project Authors … SIL Open Font License, Version 1.1”), bez wiszącego „Wczytywanie…”; „Zamknij” działa |

**NIE sprawdzono na telefonie:**
- usuwania dziennika poprawek po zmianie z `eb3af17` (nie usuwałem dziennika na telefonie);
- rzeczy wymienionych jako niesprawdzone w sekcji 5 (wybór bieżni FTMS z listy, łączenie podzielonych pakietów, wyjątek E3, próg porady „utrzymaj”).
