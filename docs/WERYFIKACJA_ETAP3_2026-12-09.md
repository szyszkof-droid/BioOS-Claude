# Weryfikacja Etapu 3: `work/phase3-diet-multiphotos` @ `d37802a` (9 grudnia 2026)

Oznaczenia: **[uruchomione]** = świeży przebieg na tym komputerze, **[kod]** = z czytania kodu, **[vivo]** = sprawdzone na telefonie vivo V2366GA.

## 0. Werdykt

**Bramka JVM jest zielona: 2669 / 2651 / 0 / 18, `GptCatalogTest` 1/1, `assembleGpt` OK.**

Pierwszy przebieg łączony (`assembleGpt testDebugUnitTest`) padł na braku pamięci kompilatora Kotlina. To problem środowiska, nie kodu (sekcja 1). Osobny przebieg `testDebugUnitTest --rerun-tasks` jest zielony.

Poprawka R1 z Etapu 2 jest dobra i ma testy.

**„Wiele z foto” działa na telefonie, ale ma błąd w danych (D1, P1).** Przycisk „Dodaj wszystkie dopasowane do dziennika” zapisuje jako *zjedzoną* ilość wagę netto z opakowania. Gdy wagi nie widać, wpisuje domyślne **100 g**. Pozycja jest „gotowa do dodania”, zanim użytkownik poda ilość.

To łamie decyzję 41 (brak domyślnych porcji i wag). Przy zdjęciu zakupów jedno stuknięcie wpisuje do dziennika całe opakowania.

Do tego D2 (P2): produkty liczone w porcjach są przeliczane z gramów przez wymyślone 100 g.

**Etapu 3 nie scalałbym przed poprawą D1 i D2.** D1 wymaga też Twojej decyzji, co zdjęcie wielu produktów ma oznaczać (sekcja 5).

## 1. Bramka JVM **[uruchomione]**

| Komenda | Wynik |
|---|---|
| `./gradlew assembleGpt testDebugUnitTest --rerun-tasks` (przebieg łączony) | `assembleGpt` OK (APK 10:41); `compileDebugKotlin` **FAILED**: `OutOfMemoryError: GC overhead limit exceeded` w kompilatorze Kotlina (wewnętrzny błąd przy `DraftLineRow`, plik spoza Etapu 3) |
| `./gradlew --stop`, potem `./gradlew testDebugUnitTest --rerun-tasks` (osobno, jak w poleceniu) | **BUILD SUCCESSFUL** (3 min 21 s): **2669 / 2651 / 0 / 18** |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest --rerun-tasks` | **1 / 1 / 0** |

- Względem Etapu 2 (2665) przybyły 4 testy: `MultiProductPhotoTest` 3 i `MultiProductPhotoServiceTest` 1.
- `CardioProgressionTest` ma nadal 7 testów, z nowymi asercjami R1. `SquatHistoryTest` 2/2 (czwarty zielony przebieg z rzędu).

**Brak pamięci.** W przebiegu łączonym `compileDebugKotlin` i `compileGptKotlin` szły równolegle w demonie Kotlina z `-Xmx3072m` (`gradle.properties`). Etap 3 dokłada ok. 1200 linii, co wystarczyło do przekroczenia limitu.

Po zatrzymaniu demonów osobny przebieg przechodzi. Jeśli to się powtórzy, można podnieść `kotlin.daemon.jvmargs` do 4 GB. Ustawień budowania nie zmieniałem.

## 2. Uwagi z kodu

### R1 (z Etapu 2) · OK **[kod]**

- `actualDelta = rawTarget − medianRounded`;
- przy dwóch sesjach mediana bierze krótszą (`(size − 1) / 2`).

Testy obejmują przypadki z mojej sondy:
- 50 min daje „utrzymaj 50 min (górna granica celu)”;
- 3 × 60 min daje „utrzymaj 60 min”;
- 20 + 60 min daje cel 45 i „krótsza od bazy”.

### D1 · P1 · Do dziennika trafia waga opakowania albo domyślne 100 g, bez podania ilości **[kod] [vivo]**

- `MultiProductPhoto.kt:74–77`: `formatInitialGrams` = gramatura odczytana z opakowania, a gdy jej nie ma, `DEFAULT_GRAMS = 100.0`. Pozycja dopisana ręcznie dostaje `"100"` (`MultiProductPhotoView.kt:207`).
- `isReadyToAdd` (`MultiProductPhoto.kt:61`) jest prawdą bez żadnego wpisu użytkownika, więc „Dodaj wszystkie dopasowane (N) do dziennika” dodaje wszystko naraz.
- Waga netto opakowania to nie jest zjedzona ilość. Opis na ekranie i prompt wprost mówią o „produktach na blacie”, „zakupach”, „półce w lodówce” i „składnikach przed gotowaniem”. Zdjęcie zakupów (np. serek 500 g, ryż 1 kg) jednym stuknięciem wpisze do dziennika całe opakowania.
- **Decyzja 41:** „Brak domyślnych kcal/makro/wag … usunięto domyślne porcje (120 g)”. Domyślne 100 g to dokładnie taka wartość.
- **vivo:** ręczna pozycja „banan” dała „Bananas, raw … Dopasowano ✓” i od razu „gotowe do dodania: 1” z 100 g. Po wyborze posiłku: „Dodano do dziennika (1 poz., +89 kcal): Bananas, raw: 100 g”. Ilości nie podawałem. Wpis potem usunąłem.

Propozycja:
1. Pole „Gramy” puste i wymagane: bez ilości pozycja nie jest gotowa.
2. Waga z opakowania jako podpowiedź-chip „Całe opakowanie: 500 g”, przyjmowana jednym stuknięciem świadomie.
3. Test: pozycja bez wpisanej ilości nie trafia do `readyToSave`.

Co zdjęcie wielu produktów ma oznaczać (posiłek czy zakupy lub składniki), to Twoja decyzja (sekcja 5).

### D2 · P2 · Produkty liczone w porcjach przeliczane przez wymyślone 100 g **[kod]**

- `MultiProductPhotoView.kt:304`: `portionW = pieceWeightG ?: 100.0`, potem `portions = grams / portionW` w zakresie 0,5–20. Dla produktu porcjowego bez wagi porcji „100” z pola daje 1 porcję, „200” daje 2 porcje. To przelicznik bez danych.
- `:438`: podgląd „dla X g: Y kcal” liczy `kcal × g / 100`, a produkt porcjowy ma wartości **na porcję**.
- Decyzje 46 i 51: produkty porcjowe wpisujemy liczbą porcji i pomijamy je w daniach i czacie.

Propozycja (jedna z dwóch):
- dla `portionBased` pole „Porcje” zamiast „Gramy”, bez zapasowego 100;
- albo wykluczyć takie produkty z „Wiele z foto”, tak jak z czatu.

### D3 · P3 · Mylący napis przy pozycji wpisanej ręcznie **[vivo]**

Pozycja z „+ Dopisz pozycję ręcznie” powstaje z `partialRead = true`. Po dopasowaniu pokazuje „częściowy odczyt z opakowania — sprawdź nazwę”, choć niczego nie odczytano.

### D4 · P3 · Dopasowanie bez marki bez informacji **[kod]**

`MultiProductPhotoService.kt:73`: gdy „nazwa + marka” nie daje wyniku, kod szuka po samej nazwie. Wynik (np. ogólny produkt USDA albo typowy z OFF) nie ma notatki, że marka została pominięta. Użytkownik może myśleć, że to produkt tej marki.

Propozycja: notatka „dopasowano bez marki X”.

### D5 · P3 · „Jakie dane idą do AI” nie obejmuje nowej funkcji **[kod]**

- `AiDataCatalog.kt:44` opisuje tylko „Zdjęcie posiłku … zmniejszone do 1024 px”.
- Nowa funkcja wysyła zdjęcie 1600 px (JPEG 88) i wskazówkę tekstową, a przy błędzie głównego dostawcy także do zapasowego klucza Groq (`AiBridge.kt:263–269`). Decyzja 26 wymaga, żeby ekran opisywał, co idzie do AI.
- Nagłówek karty mówi „Gemini / AI Vision” niezależnie od dostawcy wybranego w Ustawieniach.

### D6 · P3 · Zdjęcie wczytywane w pełnej rozdzielczości na wątku UI **[kod]**

`MultiProductPhotoView.kt:108, 120`: `BitmapFactory.decodeFile` / `decodeStream` bez `inSampleSize`, w wywołaniu zwrotnym aparatu i galerii (wątek UI). Zdjęcie 50 MP to ok. 200 MB w pamięci, więc grozi zawieszenie albo OOM. Orientacja z EXIF jest pomijana.

Propozycja: dekodować z `inSampleSize` do ok. 1600 px na `Dispatchers.IO`.

### D7 · P3 · Po zbiorczym dodaniu odznaczane są też pozycje odrzucone **[kod]**

`MultiProductPhotoView.kt:326`: `addedIds = items.filter { it.isReadyToAdd }` obejmuje także pozycje, które `diary.add` odrzucił. Te znikają z listy „do dodania”, choć nie trafiły do dziennika.

Propozycja: zbierać identyfikatory faktycznie dodanych pozycji.

### Testy

- `MultiProductPhotoServiceTest` ma jeden test (pewne kontra nieznane).
- Bez testów: `rematchItem`, `selectCandidate` z adopcją, cofnięcie do nazwy bez marki, wykluczenia (`EXCLUDED`) i D1 (brak ilości).

### Co jest dobre **[kod]**

- **Zasada nr 1 zachowana:**
  - model zwraca tylko nazwy, marki i gramaturę, a prompt zabrania liczenia kcal i makro;
  - wartości pochodzą z bazy przez ten sam `SharedResolver` co czat i import;
  - wykluczenia z Profilu działają (`EXCLUDED`, pozycja odznaczona).
- **Pochodzenie danych:** adopcja przez `adoptOnline` sama kieruje pozycje referencyjne do `adoptCatalog` (USDA i inne), a typowe z OFF do `adoptTypical`. Niepotwierdzone produkty z odchyleniem są blokowane.
- **AI tylko po świadomym działaniu:** zdjęcie idzie do AI dopiero po zrobieniu zdjęcia lub wyborze z galerii, a plik z aparatu jest kasowany po wczytaniu.
- **Parser** jest odporny: markdown, obiekt lub tablica, usuwanie duplikatów, limit 20 pozycji, gramatura tylko w zakresie 1–5000 g.

## 3. Telefon **[vivo]**

APK zbudowany z `d37802a` (`assembleGpt` 10:41), zainstalowany o 10:49 na `com.bioos.platform.gpt`. Vivo poprosiło o potwierdzenie „Continue installing” dla instalacji z USB; potwierdziłem, bo to ta zlecona instalacja. Starej aplikacji `com.bioos.platform` nie ruszałem.

- **Dieta → „Skan kodu”:** trzecia zakładka „Wiele z foto” jest widoczna obok „Kod kreskowy” i „Etykieta”. Na karcie są:
  - nagłówek „Zdjęcie wielu produktów (Gemini / AI Vision)”;
  - opis;
  - pole wskazówki;
  - przyciski „Zrób zdjęcie produktów”, „Z galerii” i „+ Dopisz pozycję ręcznie”.
- **Ścieżka ręczna:**
  - „banan” po „Dopasuj po nazwie” daje „Bananas, raw · Dopasowano ✓ · 89 kcal … na 100 g → dla 100 g: 89 kcal”;
  - pod spodem napis z D3;
  - posiłek nie jest wybrany z góry (wejście ze skanu kodu); przycisk mówi „Wybierz posiłek powyżej (gotowe: 1)”;
  - po wyborze „Przekąska” zapis działa (D1).
- **Sprzątanie:**
  - testowy wpis usunąłem z dziennika („Spożyto —”);
  - produkt „Bananas, raw” (USDA) został w Moich produktach jako adoptowana pozycja referencyjna.
- **Obserwacja do sprawdzenia przy okazji:** w edycji tak dodanego wpisu jest napis „Ten wpis nie ma zapisanej ilości — możesz zmienić nazwę i liczby”, choć zapisano 100 g. Nie sprawdzałem, czy zwykły skaner kodu zachowuje się tak samo (to może nie być zmiana z Etapu 3).

## 4. NIE sprawdzono na telefonie (i dlaczego)

- **Rozpoznawanie ze zdjęcia przez AI** (aparat, galeria, odczyt nazw i gramatur, pozycje niepełne): potrzebne prawdziwe produkty przed aparatem. Zdjęcie zostałoby wysłane do dostawcy AI z Twoim kluczem, czego bez Twojej zgody nie robię.
- **Pozycje „Wybierz wariant”** (wybór kandydata i adopcja), „Wykluczone w profilu”, „Wybierz z katalogu”, „Użyj w Kuchni” i chip „Wiele z foto” w trybie wyszukiwania.
- **D6** (duże zdjęcie, obrót EXIF) i **D7** (odrzucona pozycja w zbiorczym zapisie).

**Proponowany test z Twoim udziałem** (po poprawce D1):
1. Zdjęcie 4–5 produktów z widocznymi markami: jeden z gramaturą, jeden z zasłoniętą nazwą, jeden owoc.
2. Sprawdzić odczyt, dopasowanie i to, czy aplikacja wymaga ilości przed dodaniem.
3. Koszt to jedno zapytanie do dostawcy AI.

## 5. Do zrobienia przed scaleniem

1. **D1:** pole ilości puste i wymagane, waga opakowania tylko jako podpowiedź, z testem.
2. **D2:** porcje zamiast gramów dla produktów porcjowych (albo wykluczenie ich), bez zapasowego 100 g.
3. **Twoja decyzja:** czy zdjęcie wielu produktów to **posiłek** (do dziennika, z ilością zjedzoną) czy **zakupy lub składniki** (np. tylko do Kuchni albo do produktów, bez dziennika)? Od tego zależy, czy przycisk zbiorczego dodawania do dziennika ma w ogóle być domyślną akcją.
4. Zalecane: D3–D7 i brakujące testy z sekcji 2.
5. Ponowna bramka: `./gradlew testDebugUnitTest --rerun-tasks`, `GptCatalogTest`, `assembleGpt`, a po zmianach UI krótki test na vivo.

Dane testowe z tej weryfikacji: produkt „Bananas, raw” (USDA) w Moich produktach. Wpis w dzienniku jest już usunięty.

## 6. Po poprawce `5efb634` (D1–D7 i pamięć kompilatora)

### Bramka JVM **[uruchomione]**

Kolejno, po `./gradlew --stop`:

| Komenda | Wynik |
|---|---|
| `./gradlew testDebugUnitTest --rerun-tasks` | **BUILD FAILED: 2671 / 2652 / 1 / 18** |
| `./gradlew :app:assembleGptDebug` | **BUILD FAILED**: takie zadanie nie istnieje („task 'assembleGptDebug' not found in project ':app'. Some candidates are: 'assembleDebug'”) |
| `./gradlew assembleGpt` | OK (APK 11:40) |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest --rerun-tasks` | **1 / 1 / 0** |

**Bramka jest czerwona przez jeden test.** Nieudany test to `MultiProductPhotoServiceTest > resolveDetectedItems dopasowuje pozycje z pustym polem ilosci oraz notatka fallbacku marki i obsluga wykluczen`. Asercja w `MultiProductPhotoServiceTest.kt:102`:

```
expected:<[pozycja wykluczona z produktów spożywczych]>
but was:<[Pominięto (pozycja wykluczona z produktów spożywczych). Możesz zmienić frazę lub odznaczyć.]>
```

- Kod notatki dla pozycji wykluczonej się nie zmienił (`MultiProductPhotoService`, gałąź `Excluded`). Błąd jest w oczekiwaniu testu. Wygląda na to, że commit znów powstał bez uruchomienia testów.
- Asercja pada w środku testu, więc dalsze sprawdzenia (ponowne dopasowanie po poprawie nazwy, wybór kandydata, adopcja) się nie wykonały.
- **Sprawdziłem je osobno:** tymczasowo zamieniłem tylko tę asercję na `assertTrue(drafts[4].note!!.contains("pozycja wykluczona z produktów spożywczych"))` i uruchomiłem samą klasę. Wynik: **1 / 1 / 0**. Plik od razu przywróciłem; na gałęzi `work/phase3-diet-multiphotos` nic nie zmieniłem.
- Po tej jednej poprawce bramka powinna dać 2671 / 2653 / 0 / 18. Trzeba to potwierdzić świeżym przebiegiem.

**Polecenie budowania trzeba poprawić.** W projekcie nie ma wariantu `gptDebug`; APK gpt buduje `./gradlew assembleGpt`.

**Pamięć:** `org.gradle.jvmargs` i `kotlin.daemon.jvmargs` podniesione do 4 GB (`gradle.properties`). Komputer ma 31,6 GB RAM, więc to bezpieczne. Wszystkie cztery przebiegi poszły bez braku pamięci (testy i APK budowane po kolei).

### Ocena poprawek

| Uwaga | Ocena |
|---|---|
| D1 | **OK [kod] [vivo]** Pole ilości jest puste: pozycje z AI dostają `gramsText = ""`, a ręczne `""`. Etykieta „Gramy (wymagane)”. Gotowość wymaga podanej ilości (`toDiaryDecision`). Waga z opakowania to tylko chip „Całe opakowanie: X g”. `DEFAULT_GRAMS` usunięte; jest test „domyślne puste pole ilości nie jest gotowe do zapisu”. |
| D2 | **OK [kod]** Dla `portionBased` pole „Porcje (etykieta porcji)”, przyciski −/1 porcja/+, podgląd kcal × porcje, `DiaryDecision.Ready(portions = …)` bez przeliczania przez 100 g. Produkty porcjowe nie mają „Użyj w Kuchni”. Jest test. |
| D3 | **OK [kod] [vivo]** Pozycja ręczna ma `partialRead = false`; po poprawie nazwy flaga znika. |
| D4 | **OK [kod]** Notatka „dopasowano bez marki X”; sprawdzona testem (fałszywy rozstrzygacz). |
| D5 | **OK [kod] [vivo]** Nowy wpis w `AiDataCatalog`: „Zdjęcie wielu produktów („Wiele z foto”)” — zdjęcie 1600 px (JPEG 88%) i wskazówka, bez profilu, wagi i dziennika. Ogólna notka o zapasowym kluczu Groq (`BACKUP_NOTE`) już istniała. Nagłówek karty pokazuje aktywnego dostawcę. |
| D6 | **OK [kod]** Dekodowanie przez istniejący `LabelPhotoFile.decode` (`inSampleSize` do 1600 px, obrót wg EXIF) w `withContext(Dispatchers.IO)`; plik z aparatu kasowany w `finally`. |
| D7 | **OK [kod] [vivo]** Odznaczane są tylko identyfikatory zwrócone jako `ScanLogResult.Added`. |

Testy: `MultiProductPhotoTest` ma 5 testów (dodane D1 i D2), `MultiProductPhotoServiceTest` 1 rozbudowany (D3, D4, wykluczenia, wybór kandydata, adopcja); ten drugi pada na asercji opisanej wyżej.

### Telefon **[vivo]**

APK z `5efb634` (`assembleGpt` 11:40) zainstalowany o 11:41. Vivo znów zapytało o zgodę na instalację z USB; potwierdziłem, bo to zlecona instalacja.

- **Nagłówek:** „Zdjęcie wielu produktów (Google Gemini)”, czyli aktywny dostawca (D5). Opis: „Aby dodać produkt do dziennika, podaj zjedzoną ilość (lub kliknij podpowiedź z opakowania) i wybierz posiłek.”
- **„+ Dopisz pozycję ręcznie”:** pole „Gramy (wymagane)” jest puste (D1).
- **„banan” po „Dopasuj po nazwie”:**
  - wynik „Bananas, raw · Dopasowano — podaj ilość (g)”, bez napisu o częściowym odczycie (D3);
  - podsumowanie „Pozycji: 1 • dopasowano: 1 • z podaną ilością: 0 • brakuje ilości: 1”;
  - przycisk zablokowany: „Podaj ilość przy dopasowanych produktach” (D1).
- **Po wpisaniu 120 g:** „Dopasowano i podano ilość ✓”, podgląd „dla 120 g: 107 kcal”, przycisk „Wybierz posiłek powyżej (gotowe: 1)”.
- **Po „Przekąska” i „Dodaj gotowe pozycje (1) do dziennika”:**
  - „Dodano do dziennika (1 poz., +107 kcal): Bananas, raw: 120 g”;
  - pozycja odznaczona (D7, przypadek pozytywny);
  - wpis potem usunąłem z dziennika.
- **Drobiazg (P3):** odznaczona, już dodana pozycja pokazuje status „Dopasowano — podaj ilość (g)”, bo `isReadyToAdd` jest fałszem dla odznaczonej. Lepiej: „Dodano do dziennika ✓”.

**NIE sprawdzono na telefonie:**
- chip „Całe opakowanie: X g” i notatka „dopasowano bez marki” — pojawiają się tylko po odczycie zdjęcia przez AI (zdjęcie produktów z Twoim kluczem, bez Twojej zgody tego nie robię);
- produkt porcjowy w tym widoku (D2);
- dekodowanie dużego zdjęcia i obrót EXIF (D6);
- odrzucenie zapisu jednej z pozycji (D7, przypadek negatywny).

Te elementy są sprawdzone tylko w kodzie i testach.

### Decyzja

**Etapu 3 jeszcze nie zamykam:** bramka ma 1 nieudany test.

Do zrobienia:
1. Poprawić asercję w `MultiProductPhotoServiceTest.kt:102` (np. `contains` albo pełny tekst „Pominięto (…). Możesz zmienić frazę lub odznaczyć.”).
2. Ponowić `./gradlew testDebugUnitTest --rerun-tasks`, `GptCatalogTest` i `assembleGpt`.

Merytorycznie D1–D7 są poprawione. Ponowny test na telefonie nie jest potrzebny, jeśli zmieni się tylko test.

Otwarte pytanie z sekcji 5 pkt 3 (posiłek czy zakupy lub składniki) zostaje bez odpowiedzi. Obecne rozwiązanie zakłada posiłek z wymaganą ilością zjedzoną, co jest bezpieczne.

## 7. Zamknięcie bramki: `2d16187`

Zakres `2d16187`:
- poprawiona asercja w `MultiProductPhotoServiceTest.kt:102` (pełny tekst „Pominięto (…). Możesz zmienić frazę lub odznaczyć.”);
- status „Dodano do dziennika ✓” dla odznaczonych, zapisanych już pozycji (`savedItemIds`, czyszczone przy nowym zdjęciu).

### Bramka JVM **[uruchomione]**

Kolejno, po `./gradlew --stop`:

| Komenda | Wynik |
|---|---|
| `./gradlew testDebugUnitTest --rerun-tasks` | **BUILD SUCCESSFUL** (3 min 32 s): **2671 / 2653 / 0 / 18** |
| `./gradlew testGptUnitTest --tests com.bioos.data.products.GptCatalogTest --rerun-tasks` | **1 / 1 / 0** |
| `./gradlew assembleGpt` | **BUILD SUCCESSFUL** (APK 12:07) |

**Bramka Etapu 3 jest w 100% zielona.**

| Klasa | Wynik |
|---|---|
| `MultiProductPhotoServiceTest` | 1/1 |
| `MultiProductPhotoTest` | 5/5 |
| `CardioProgressionTest` | 7/7 |
| `SquatHistoryTest` | 2/2 (piąty zielony przebieg z rzędu) |

Liczby zgadzają się z przewidywaniem z sekcji 6 (2671 / 2653 / 0 / 18).

### Ocena zmiany **[kod]**

Status „Dodano do dziennika ✓” jest OK.

Drobiazg (P3, bez wpływu na zamknięcie): pozycja odznaczona ręcznie (niezapisana) z wpisaną ilością pokazuje „Dopasowano — podaj ilość (g)”. Dzieje się tak, bo `toDiaryDecision()` zwraca `null` dla odznaczonych. Lepiej np. „Odznaczono — nie trafi do dziennika”.

### Telefon

Nie instalowałem `2d16187`; polecenie dotyczyło tylko bramki JVM. Na vivo jest `5efb634`, który różni się od `2d16187` tylko statusem odznaczonej pozycji. Do sprawdzenia przy okazji: po zapisie pozycja pokazuje „Dodano do dziennika ✓”.

### Decyzja

**Etap 3 można zamknąć.** D1–D7 są poprawione, a bramka jest zielona.

Otwarte:
- pytanie, czy zdjęcie wielu produktów to posiłek, czy zakupy lub składniki (sekcja 5 pkt 3; obecnie posiłek z wymaganą ilością);
- test „Wiele z foto” na prawdziwym zdjęciu z Twoim kluczem AI, po Twojej zgodzie.

Gałęzie `work/phase0-foundation` … `work/phase3-diet-multiphotos` nie są scalone z `main`; to decyzja Twoja albo Lead Engineera.
