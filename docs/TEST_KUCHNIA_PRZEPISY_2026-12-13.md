# Test „Kuchnia i Przepisy” na vivo (13.12.2026)

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`, APK z `main` @ `188c45c`. Kod bez zmian. Dostawca AI: Google Gemini (`gemini-3.1-flash-lite`, klucz użytkownika; klucza nie odczytywałem ani nie logowałem, logcat filtrowany).

**Ścieżki:**
- Dieta → Produkty i dania → Moje przepisy → „Dodaj przepis” → „Z tekstu”;
- Zrobione → Moje dania → Zjedzone → Dziennik → „Edytuj wpis”;
- Kuchnia → Nowa rozmowa → „Zapytaj AI”.

Tekst wpisywałem klawiaturą ekranową (Gboard), jak użytkownik.

**Stan przed testem:**
- 1 przepis użytkownika („Ciapkapusta”), 0 dań, 69 „Twoich produktów”;
- pusty dziennik 13.12, 2 rozmowy w Kuchni (8 i 9 grudnia);
- „Moje domyślne” 0.

## Podsumowanie

**Cały przepływ działa:** tekst → AI → szkic przepisu → zapis → „Zrobione” (danie) → „Zjedzone” (dziennik) → edycja składników wpisu.
- Liczby są spójne na każdym etapie: przepis 592 kcal, pół dania 296 kcal, w dzienniku i nagłówku SPOŻYTO 296, a po edycji składnika 278 wszędzie.
- AI odpowiada szybko (1,7 s import, 2,0 s propozycja) i nie podaje własnych liczb odżywczych.

**Krytycznych błędów nie ma.** Do poprawy są głównie:
- sztuki bez wagi (banan) w imporcie i czacie;
- składnik po cichu znikający ze szkicu Kuchni;
- angielskie nazwy produktów z katalogu USDA w daniu i we wpisie;
- miara „łyżki” niezamieniana na gramy po wyborze wariantu;
- bardzo małe okno wyników w pasku wyboru produktu.

**Część 2 (14.12, bez AI):** sprawdzone import z linku, „Gotuj”, „Ulubione”, „Duplikuj”, „Otwórz w Kuchni”, „Przegląd przed zapisem” i „Zmień produkt” we wpisie. Wszystko działa, liczby się zgadzają (1454 → 290 → 287 kcal = SPOŻYTO). Doszły 3 ważne uwagi:
- w „Gotuj” nowy krok otwiera się przewinięty i jego początek jest ukryty;
- „Przegląd przed zapisem” domyślnie zapisuje cały garnek z przepisu na 5 porcji;
- miary w imporcie z linku: „2 szczypty” = 0,5 g, woda w ml bez gramów, margaryna jako jedyny kandydat dla soli.

## 1. Import przepisu z tekstu (AI)

Wpisany tekst (300 znaków):

```
Omlet owsiany z bananem
Składniki na 1 porcję
3 jajka
50 g płatków owsianych
1 banan
10 g masła
2 łyżki mleka
szczypta soli
Przygotowanie
1. Jajka roztrzep z mlekiem, płatkami i solą.
2. Na patelni rozpuść masło, wlej masę i smaż 3 minuty z każdej strony.
3. Podawaj z bananem pokrojonym w plasterki.
```

| | Wynik |
|---|---|
| Czas | **ok. 5,8 s** od „Uporządkuj” do szkicu (napis „Porządkuję…” widoczny). Samo wywołanie AI trwało 1,7 s (`AI/przepis start` 21:09:53.671 → odpowiedź 21:09:55.356); około 4 s przed wywołaniem bez wpisu w logu |
| `BioLog` | `AI/gemini model=gemini-3.1-flash-lite finish=STOP tokeny(wejscie/wyjscie/myslenie/razem)=682/498/null/1180 limit=16384 temp=0.1 schemat=true` oraz `Import przepisu: proba 1: model zwrocil 6 skladnikow, zaakceptowano 6, odrzucono 0 []; krokow 3; w tekscie widac ok. 6 skladnikow i 3 krokow; niepelna=false` |
| Struktura | nazwa, 1 porcja, czas 6 min, tagi „śniadanie, omlet”, 3 kroki dosłownie z tekstu. Bez duplikatów i bez angielskich nazw w szkicu |

| Linia | Rozpoznanie | Produkt w szkicu | Gramy | Ocena |
|---|---|---|---|---|
| 3 jajka | pewne, przybliżone ! | Jajko kurze, całe, surowe | ≈ 150 g („waga sztuki 50 g z danych produktu”) | ✓ |
| 50 g płatków owsianych | pewne | Płatki owsiane, suche (USDA) | 50 | ✓ |
| 1 banan | pewne, **brak gramatury** | Banan, surowy | — („podano sztuki, a nie znam wagi sztuki — wpisz gramy”) | ✗ (patrz Ważne 1) |
| 10 g masła | pewne, do potwierdzenia ! | Masło (ekstra, ok. 82%) — typowa wartość OFF ! (68 produktów, rozrzut 744–753 kcal) | 10 | ✓ |
| 2 łyżki mleka | do wyboru, bez domyślnego | Mleko 1,5% / 2% / 3,2% — typowa wartość OFF ! („brak danych dla: mleko 0,5%”) | — | ✓ wybór; ✗ po wyborze 2% nadal „brak gramatury” (Ważne 4) |
| szczypta soli | pewne, przybliżone ! | Sól kuchenna | ≈ 0,5 g („umowna mała ilość”) | ✓ |

Po uzupełnieniu banana (120 g) i mleka (30 g) oraz podmianie płatków (punkt 2) szkic pokazał **592 kcal • B 28 • T 26 • W 60**. Przeliczenie ręczne z wartości na 100 g daje 592,3 kcal, więc zgadza się.

## 2. Edycja składnika przez wyszukiwarkę i zapis

**Podmiana płatków:**
- „Zmień produkt” przy płatkach otwiera pasek „Edytujesz: Płatki owsiane, suche”.
- „płatki owsiane górskie” → 1 wynik (USDA).
- „płatki owsiane” → w oknie paska widać tylko 2 pierwsze wyniki: „Płatki owsiane (Carrefour) · zapisane wcześniej z internetu · do potwierdzenia !” i USDA. Dalszej części listy nie przewinąłem. Poprawka z 14.12: ta sama fraza w większej wyszukiwarce edycji wpisu daje kilkanaście pozycji „polska baza (Open Food Facts)” (Crownfield, Lestello, Ecobi, Orisa…), więc baza PL działa, tylko wyniki chowały się pod małym oknem.
- „Sprawdź w Open Food Facts” → 4 wyniki z polskimi nazwami i markami. Wśród nich „Płatki owsiane (Młyn Kopytowa) 276 kcal · do potwierdzenia ! · **⚠ dane niespójne w OFF**”, więc znaczniki jakości działają.

**Wybór i zapis przepisu:**
- Wybór „Płatki owsiane (Vitanella)” podmienia produkt i **zachowuje 50 g**.
- „Zapisz” jest najpierw zablokowany: „4 pozycji czeka na zatwierdzenie”. Po „Zatwierdź pewne (4)” przepis się zapisał („Zapisano przepis: Omlet owsiany z bananem.”).
- Karta na liście: „6 min • 6 składników • 3 kroków”, „1 porcja”, „3 składniki do sprawdzenia”.

**Pamięć wyborów:**
- Wybory w formularzu nie trafiają po cichu do „Moich domyślnych” (nadal 0).
- Zapisują się jako zdarzenia w „Dzienniku poprawek” („mleko”, „płatki owsiane”). Propozycja domyślnego pojawia się dopiero po 2 takich samych poprawkach, zgodnie z kodem.

## 3. „Zrobione” → danie → dziennik

| Krok | Wynik | Oczekiwane |
|---|---|---|
| „Zrobione”: waga gotowego dania 330 g, 1 porcja | „Utworzono danie … z przepisu (Produkty → Moje dania): 592 kcal razem.” | 592 ✓ |
| Moje dania | „Omlet owsiany z bananem · 592 kcal · B 28 g · 1 porcja · wartości do potwierdzenia !” | ✓ |
| „Zjedzone” → Gramy 165 (z 330) → Do dziennika → śniadanie | „Dodano do dziennika: … (165 g z 330 g) — 296 kcal.” | 296 ✓ |
| Dziennik (tryb dokładny) | wpis 165 g · 296 kcal · B 14 · T 13 · W 30; **SPOŻYTO 296**, Śniadanie 296 kcal | połowa z 592 / 28 / 26 / 60 ✓ |
| „Edytuj wpis” → składniki | przeskalowane do połowy: jajko 75, płatki 25, banan 60, masło 5, mleko 15, sól 0,3 g; „Razem po zmianach 296 kcal (bez zmian)” | ✓ |
| Banan 60 → 40 g | „Razem po zmianach 278 kcal” na żywo; po „Zapisz” wpis 278 kcal, W 25 g, **SPOŻYTO 278** | 296 − 17,8 = 278,2 ✓ |
| Nieprawidłowa ilość („a”) | „Nie rozpoznano ilości. Wpisz np. 200 ml, 1 łyżka, 2 szt. albo 150 g.”; „Zapisz” wyłączony | ✓ |

## 4. Czat w Kuchni (1 zapytanie)

**Zapytanie:** Kuchnia → Nowa rozmowa → „Zapytaj AI” → „Zaproponuj szybkie śniadanie białkowe około 500 kcal z jajek i twarogu”.

| | Wynik |
|---|---|
| Czas | **ok. 5,9 s** do karty propozycji |
| `BioLog` | 2 wywołania: (1) intencja: `tokeny=2405/14/null/2419`, odpowiedź 57 znaków; (2) propozycja: `AI/przepis start … wejscie_znakow=2152`, `tokeny=725/554/null/1279 temp=0.1`, 2,0 s |
| Odpowiedź | „Puszysty omlet twarogowy z owocami”, 1 porcja, ok. 15 min. Składniki: 3 jajka, 150 g twarogu chudego, 2 łyżki mąki pszennej, 1 banan, 1 łyżeczka oleju rzepakowego, sól. 5 sensownych kroków i 3 wskazówki. AI nie podało liczb odżywczych |
| Wartości | liczone przez aplikację: „ok. 311 kcal • B 20 g • T 18 g • W 13 g ! — część składników bez danych w bazie, wartości niepełne”, „Do uzupełnienia: twaróg chudy, banan” |
| Przejście dalej | „Dodaj do szkicu” działa: szkic przemianowany na nazwę przepisu, kroki przeniesione, 5 pozycji, suma częściowa 312 kcal. Twaróg chudy „do wyboru” (Pilos / Delikate / Piątnica). „Zapisz jako danie” wyłączony do uzupełnienia |
| Dodatkowe wywołania | 4 krótkie wywołania Gemini (290–321 tokenów każde) w ciągu 3 s po „Dodaj do szkicu”. Log nie podaje celu; liczba odpowiada 4 przypisanym produktom, więc wygląda to na uzupełnianie mikro (decyzja 34) |
| Klawiatura | z otwartą klawiaturą pole pytania i przycisk „Wyślij” są widoczne, treść nad polem się przewija, nic nie jest ucięte |

## 5. UI, nawigacja, czytelność

- **„Wstecz” (systemowy) jest przewidywalny:**
  - rozmowa → lista rozmów → Dieta → Dziś;
  - edycja przepisu → lista przepisów.
- Zwiech i błędów nie było.
- Ekran importu z tekstem: przyciski „Uporządkuj” i „Wstecz” są widoczne nad klawiaturą.
- Formularz przepisu ma przypięty dół („Zapisz / Zostaw szkic / Usuń szkic”). Na górze stoją jednak 2 rzędy zakładek Diety, więc na treść zostaje około 1/3 wysokości ekranu (ok. 750 z 2400 px), a z komunikatem błędu jeszcze mniej.
- FAB-y zasłaniają przyciski kart. Szczegóły w uwagach drobnych.

## 6. Sprzątanie

| Co | Stan |
|---|---|
| Wpis w dzienniku | usunięty (okno: „278 → 0 kcal”); dziennik 13.12 pusty, SPOŻYTO „—” |
| Danie „Omlet owsiany z bananem” | usunięte (potwierdzenie: „Wpisy w dzienniku zostają bez zmian.”); „Moje dania” puste jak przed testem |
| Przepis „Omlet owsiany z bananem” | usunięty; został tylko „Ciapkapusta” |
| Rozmowa „Puszysty omlet twarogowy z owocami” | usunięta; w Kuchni 2 rozmowy użytkownika jak przed testem |
| Tryb diety | przywrócony prosty |
| „Moje domyślne” | 0 (bez zmian) |
| **Twoje produkty** | **69 → 77 (+8), NIE usunięte.** Import i czat adoptują produkty (USDA, typowe OFF, Vitanella z internetu). Bez listy sprzed testu nie da się pewnie odróżnić nowych od istniejących. Kandydaci: Banan, surowy; Jajko kurze, całe, surowe; Płatki owsiane, suche; Płatki owsiane (Vitanella); Masło — typowa wartość OFF; Mleko 2% — typowa wartość OFF; Sól kuchenna; Mąka pszenna; Olej rzepakowy |
| Dziennik poprawek | +2 zdarzenia z testu („mleko”, „płatki owsiane”). Pojedynczo nie da się ich usunąć, a „Usuń dziennik” skasowałby całą historię użytkownika, więc nie ruszane |
| Mikro produktów | możliwe wpisy z 4 wywołań AI po „Dodaj do szkicu” (patrz punkt 4) |

## 6b. Część 2 (14.12.2026): import z linku, Gotuj, Ulubione, Duplikuj, Otwórz w Kuchni, zmiana produktu we wpisie

Ta sama wersja (`main` @ `188c45c`), bez AI. Stan przed:
- 14.12 bez wpisów;
- 1 przepis („Ciapkapusta”), 0 dań, 77 produktów;
- 2 rozmowy w Kuchni.

**Import z linku (JSON-LD), wejście przez „Udostępnij”:**

| Krok | Wynik |
|---|---|
| „Udostępnij” adresu `https://www.mojegotowanie.pl/przepis/ryz-z-kurczakiem-i-warzywami-1` do BioOS (intencja `ACTION_SEND text/plain`, jak z przeglądarki) | otwiera się „Importuj przepis z linku” z wpisanym adresem ✓ |
| „Pobierz przepis” | **2,8 s**, „Dane z znaczników przepisu na stronie (bez AI)”, 0 wywołań AI w `BioLog` ✓ |
| Szkic | nazwa, **5 porcji** („dla 5 osób”), 40 min, link źródła i „Otwórz źródło w przeglądarce”; 9/9 składników, 3 kroki ✓ (pierwszy krok zaczyna się od „Ryż z kurczakiem i warzywami - przepis:”, tak jest w źródle) |
| Rozpoznanie | ryż → „Ryż biały długoziarnisty, surowy” (pewne); filet z kurczaka → do wyboru (pierś bez skóry / ze skórą); mieszanka warzyw → do wyboru (Asia Flavours, Bonduelle, brokuły); olej → do wyboru (rzepakowy, słonecznikowy, oliwa); pieprz i curry → pewne, 0,5 g „!”; cebula, sól, woda → patrz Ważne 8 |
| Uzupełnienie i zapis | pierś bez skóry 250 g, Bonduelle, rzepakowy, cebula 100 g, woda 350 g, sól z wyszukiwarki; „Zatwierdź pewne (5)” → „Zapisano przepis”. Razem **1454 kcal** (291 kcal/porcję) |

**Karta przepisu:**
- „Pokaż składniki i kroki” pokazuje miary z przepisu z gramaturą w nawiasie („1 szt. of cebula (≈ 100 g)”).
- „☆ Ulubione” → „★ Ulubione”, a filtr „Ulubione” pokazuje tylko ten przepis ✓.
- „Duplikuj” tworzy „… (kopia)”, bez gwiazdki, z usuwaniem przez potwierdzenie ✓.

**„Gotuj” (tryb gotowania):**
- Na ekranie: „Krok 1 z 3”, pasek postępu, „Porcje − 5 +”, „Składniki” i duży tekst kroku.
- „Minutnik z kroku: 15 min” jest wyczytany z treści ✓, a ekran nie gaśnie (`KEEP_SCREEN_ON`) ✓.
- Porcje 5 → 6: wszystkie składniki ×1,2 (250 → 300 g, 200 → 240 g, 400 → 480 g, 350 → 420 g, 0,5 → 0,6 g), z polskimi nazwami ✓. Zapisany przepis nadal ma 5 porcji ✓.
- Minutnik 1 min: „Krok 1: 0:55” z „Wyłącz”. Po około minucie przyszło powiadomienie „Minutnik / Czas minął.” (neutralne), a na ekranie „Krok 1: czas minął.” ✓.
- „Dalej” → kroki 2 i 3; na ostatnim kroku „Dalej” jest wyłączony, a „Zakończ” wraca do listy ✓. Problemy: Ważne 6, Drobne 11.

**„Otwórz w Kuchni” i „Przegląd przed zapisem”:**
- Powstaje rozmowa „Przepis: Ryż z kurczakiem i warzywami”: 9 pozycji, **1454,1 kcal** (tyle co przepis), kroki przepisu i komunikat „Szkic jest zgodny z zapisanym przepisem”. Bez wywołań AI ✓.
- „Przegląd przed zapisem”: „Wszystkie pozycje rozstrzygnięte”, domyślnie obiad i cały posiłek (Ważne 7).
- Porcja 266 g → **290 kcal** (266 / 1331,5 × 1454,1 = 290,5 ✓) → śniadanie → „Zapisano jako śniadanie ✓”. Przycisk zapisu jest potem zablokowany (kłódka), więc nie da się zapisać drugi raz ✓.
- Dziennik: wpis 266 g · 290 kcal · B 15 · T 8 · W 38 = **SPOŻYTO 290** (1/5 z 74,9 / 38,9 / 189 g) ✓.

**„Zmień produkt” w edycji wpisu dziennika:**
- Wyszukiwarka zajmuje prawie cały ekran, wyników jest dużo, w tym z „polskiej bazy (Open Food Facts)” ✓.
- „Pierś z kurczaka bez skóry, surowa” (USDA, 120 kcal) → „Filet z piersi kurczaka (Pikok)” (113 kcal, z Twoich produktów): ilość 49,9 g zostaje, „Razem po zmianach” 290 → **287 kcal** (oczekiwane 286,9) ✓. Po „Zapisz” wpis 266 g · 287 kcal, **SPOŻYTO 287** ✓.

**Sprzątanie 14.12:**
- Wpis usunięty (287 → 0), rozmowa „Przepis: …” usunięta, przepis i kopia usunięte (został „Ciapkapusta”).
- **5 produktów dopisanych przez dzisiejszy test usunięte**: Curry, Mieszanka warzyw (Bonduelle), Pierś z kurczaka bez skóry, surowa, Ryż biały długoziarnisty, surowy, Woda. Porównałem z pełną listą z 13.12 i licznik wrócił z 82 do 77.
- Powiadomienie minutnika zamknięte, tryb diety prosty, 14.12 bez wpisów.
- Dziennik poprawek ma 16 zdarzeń (+4 z 14.12: olej, filet z kurczaka, mrożona mieszanka warzyw, sól lub pierś; łącznie z 13.12 +6). Pojedynczo nie da się ich usunąć, więc ich nie ruszałem.

## 7. Uwagi

### Krytyczne

Brak. Liczby w przepisie, daniu, dzienniku i nagłówku zgadzają się na każdym etapie, nic nie zapisuje się bez potwierdzenia, a usuwanie ma potwierdzenia.

### Ważne

1. **„1 banan” (sztuki) bez gramatury, a „3 jajka” działają.** Ten sam problem jest w imporcie („podano sztuki, a nie znam wagi sztuki”) i w czacie („1 szt banan (brak ilości — uzupełnij)”).
   - **Przyczyna:** `tools/build_usda_asset.py:62` zapisuje do `usda_sr_legacy.tsv` najwyżej 3 porcje na pozycję (`len(portions[...]) < 3`).
     - Dla „Bananas, raw” (173944) zostają `cup, mashed=225|cup, sliced=150|extra small (less than 6" long)=81`.
     - `UsdaProductBuilder.pieceWeight` szuka etykiet zaczynających się od large/medium/each/whole/clove/slice/stalk/small, a „extra small” nie pasuje.
     - Jajko działa, bo „large” jest wśród pierwszych 3.
   - Ten sam mechanizm prawdopodobnie dotyka innych owoców i warzyw, u których pierwsze porcje to „cup”.
   - **Propozycja (zasób):** zachować w zasobie porcje „sztukowe” (large/medium/small/each…) niezależnie od limitu 3 albo zapisać osobną kolumnę z wagą sztuki. Do tego test regresji „1 banan” → ok. 118 g z „!”.
2. **Składnik znika ze szkicu Kuchni bez komunikatu.**
   - Propozycja AI ma 6 składników z bananem, a „Dodaj do szkicu” daje 5 pozycji: banana nie ma ani na liście, ani jako karty „Podaj ilość”, ani w „Pominięte”.
   - Kroki nadal mówią „Podawaj z … bananem”, a suma częściowa (312 kcal) jest zaniżona.
   - To łamie zasadę „nic nie znika bez widocznego powodu” (decyzja 68).
   - **Propozycja (czat/szkic):** składnik bez ilości dodawać jak w decyzji 50(1), jako „brak ilości” z kartą „Podaj ilość”.
3. **Angielskie nazwy produktów z katalogu USDA.**
   - W formularzu przepisu widać polskie nazwy („Banan, surowy”, „Sól kuchenna”).
   - W daniu (lista składników na karcie), w edycji wpisu dziennika i w propozycji domyślnego („„Banan” → Bananas, raw”) widać „Bananas, raw” i „Salt, table 0.5 g”.
   - Źródło: `UsdaProductBuilder.toProduct` ustawia `name = f.description` (opis angielski).
   - **Propozycja:** przy adopcji używać polskiej nazwy (alias, słownik albo reguła startowa), a opis USDA zostawić jako pozycję źródłową (decyzja 50(5)).
4. **„2 łyżki mleka” po wyborze wariantu nie przelicza się na gramy.**
   - Po wybraniu „Mleko 2% — typowa wartość OFF !” karta nadal ma „(brak gramatury)” i nie wyjaśnia dlaczego. Wpisałem 30 g ręcznie.
   - Rekord typowy OFF nie ma miar domowych ani gęstości. Decyzje 42 i 68 przewidują wtedy gęstość płynów (mleko 1,03) albo 1 g/ml z „!”.
   - **Propozycja:** po `afterPick` liczyć ilość z miary tym samym `QuantityResolver` z zapasem gęstości, a gdy się nie da, pokazać powód („nie znam gęstości — wpisz gramy”).
5. **Pasek wyboru produktu jest za ciasny.**
   - Okno wyników mieści około 1,5 pozycji (bez klawiatury), więc trzeba przewijać małą listę palcem.
   - „Sprawdź w Open Food Facts” zastępuje wyniki lokalne wynikami z internetu. Znikają „Carrefour”, USDA i kilkanaście pozycji z polskiej bazy, które przy tak małym oknie łatwo przeoczyć: zostały przeze mnie przeoczone 13.12, a widać je w pełnoekranowej wyszukiwarce edycji wpisu (14.12).
   - Edytowany składnik nie jest przewijany do widoku: pasek mówi „Edytujesz: Płatki owsiane, suche”, a na ekranie widać masło i mleko.
   - **Propozycja (UI):** wyniki na co najmniej połowę ekranu (albo arkusz dolny), wyniki z internetu dopisywane pod lokalne, przewinięcie do edytowanej karty. Wyszukiwarka w edycji wpisu dziennika już tak działa (pełny ekran).
6. **Tryb gotowania: nowy krok otwiera się przewinięty (14.12).**
   - Tekst kroku jest w małym przewijanym polu, bez wskaźnika przewijania. „Gotuj” nie jest pełnym ekranem: zostają 2 rzędy zakładek Diety i dolny pasek, więc przy dużej czcionce widać około 4 linii.
   - Po „Dalej” pole zachowuje przewinięcie z poprzedniego kroku. Krok 3 zaczął się od „…warzywami trzeba dokładnie wymieszać”, a początek „Na koniec trzeba dodać ugotowany ryż i przyprawy” był ukryty.
   - Przy gotowaniu łatwo przez to pominąć czynność.
   - **Propozycja:** przewijać do początku przy zmianie kroku; tryb gotowania na pełny ekran (decyzja 40); wskaźnik, że tekst jest dłuższy.
7. **„Przegląd przed zapisem” domyślnie zapisuje cały garnek (14.12).**
   - Szkic z przepisu na 5 porcji („Otwórz w Kuchni”) ma domyślnie „Cały posiłek”: 1454 kcal do dziennika jednym stuknięciem.
   - Na tym ekranie nie ma informacji o liczbie porcji ani opcji „1 porcja”, tylko pole „Zjedzona porcja (g)”.
   - „Masa ok. 1331,5 g” to masa surowych składników razem z 350 g wody, a nie gotowego dania, więc gramy porcji liczy się od niej.
   - **Propozycja:** dla szkicu z przepisu z porcjami domyślnie „1 porcja” (1/5) z przełącznikiem na gramy.
8. **Import z linku: miary i jeden kandydat-szum (14.12).**
   - „2 szczypty of sól” → jedyny kandydat „Delma ze szczyptą soli (Delma)” (margaryna). Po ręcznym wyborze „Sól kuchenna” ilość to 0,5 g zamiast 1 g, bo liczba szczypt jest pomijana.
   - „350 ml of woda” → „nie znam gęstości produktu — wpisz gramy”, choć dla wody 1 g/ml jest w `LiquidDensity` (decyzja 68).
   - „1 szt. of cebula” nie ma wagi sztuki: ta sama klasa co Ważne 1.
   - Źródło (mojegotowanie.pl) ma w każdej linii JSON-LD „of” („200 g of ryż”). Rozpoznanie mimo to zadziałało, ale „of” zostaje w etykietach przepisu.

### Drobne

1. **Nieaktualny komunikat.** Po „Zatwierdź pewne” pod przyciskami zostaje „… 4 pozycji czeka na zatwierdzenie”, choć zapis już przechodzi. Do tego odmiana: „4 pozycje”.
2. **Odmiana liczebników i przecinek dziesiętny.**
   - „6 składników • 3 kroków” (powinno być „3 kroki”).
   - W propozycji czatu „2 łyżka mąka pszenna (≈ 15.9 g)”, „1 łyżeczka olej rzepakowy (≈ 4.5 g)”, „3 szt jajka”.
   - W daniu „Salt, table 0.5 g” i w notce „umowna mała ilość 0.5 g”: kropka zamiast przecinka.
3. **Ekran „Importuj przepis z tekstu” przeczy zachowaniu.** Tekst mówi „niczego nie zapisuję bez Twojego potwierdzenia”, a szkic od razu ląduje na liście („Szkic importu jest zapisany na liście przepisów”). Do tego forma pierwszoosobowa (decyzja 29: bezosobowo).
4. **FAB-y zasłaniają przyciski kart.** „Dodaj przepis” zasłania „☆ Ulubione” i „Otwórz źródło”, a „Nowe danie” trzeci przycisk karty dania i koniec listy składników. Rozwinięte menu FAB („Z tekstu / Nowy przepis / Importuj z linku”) nachodzi na kartę bez przyciemnienia tła.
5. **Stary, liliowy kolor zaznaczenia.**
   - Okno „Zjedzone”: zaznaczone „Gramy”, „Do dziennika” i posiłek.
   - Przełącznik „Dyktuj składniki / Zapytaj AI”: aktywny „Zapytaj AI” jest szaroliliowy, a nieaktywny „Dyktuj” jaskrawo zielony, więc nie widać, który tryb jest włączony.
   - Karty składników w formularzu przepisu są szare, a pole „Gramy” nie ma ramki.
6. **Domyślny posiłek to zawsze „obiad”.** Tak było w „Zjedzone” o 21:22 (przepis z tagiem „śniadanie”) i w „Przeglądzie przed zapisem” o 07:42. Lepiej wybierać posiłek według pory dnia albo tagu.
7. **Etykieta ilości we wpisie.** Po zmianie banana 60 → 40 g wpis nadal pokazuje „165 g · 278 kcal” i „(165 g z 330 g)”, choć składniki ważą teraz mniej.
8. **Licznik „składniki do sprawdzenia” bez wskazania.** Po zatwierdzeniu wszystkich przypisań karta przepisu nadal pokazuje „3 składniki do sprawdzenia”, bez informacji które.
9. **Koszt i przejrzystość wywołań AI.**
   - Klasyfikacja intencji czatu wysyła 2405 tokenów, żeby dostać 14.
   - „Dodaj do szkicu” uruchamia w tle 4 dodatkowe wywołania (prawdopodobnie mikro), a `BioLog` nie podaje celu wywołania.
   - Propozycja: dopisać do wpisu `AI/gemini` cel (np. `cel=mikro produkt=…`).
10. **Mało miejsca w formularzu przepisu.** 2 rzędy zakładek Diety u góry plus przypięty dół zostawiają na treść około 1/3 ekranu.
11. **Tryb gotowania (14.12).**
    - Tekst kroku jest wyświetlony dwa razy: dużą czcionką i pod spodem mniejszą, zieloną („Krok 3 z 3: …”).
    - Skalowanie porcji nie zmienia liczb w treści kroku („350 ml wody” przy 6 porcjach). Zgodne z decyzją 40, ale warto to zaznaczyć.
    - Powiadomienie „Minutnik / Czas minął.” zostaje po „Zakończ”.
12. **Teksty (14.12).**
    - „Dane z znaczników przepisu na stronie” → „ze znaczników”.
    - „5 porcje” → „5 porcji”.
    - W edycji wpisu podmieniony produkt ma etykietę „Filet z piersi kurczaka”, bez marki (Pikok).
13. **Cel dnia zmienił się sam (14.12, poza modułem).**
    - Nagłówek „/ 3 250 kcal” o 07:43 zmienił się na „/ 2 802 kcal” o 07:48, bez zmiany ustawień, po zapisie i edycji wpisu w dzienniku.
    - Wygląda na to, że cel na nowy dzień przeliczył się dopiero po zdarzeniu w dzienniku, a wcześniej na 14.12 widać było cel z 13.12.
    - Do sprawdzenia (`CalorieTargetService`, zmiana dnia).

## Co działa dobrze

- **Import z tekstu:**
  - 6/6 składników i 3/3 kroków, czas, porcje i tagi, w 5,8 s (AI 1,7 s); kontrola kompletności w `BioLog`.
  - Polskie nazwy w szkicu, bez duplikatów.
  - Jasne statusy („przypisano automatycznie — niezatwierdzone”, „DO WYBORU — bez domyślnego”, „przybliżone !”) i fragment źródłowy „Z tekstu: …” przy każdej linii.
- **Typowe wartości OFF** z pochodzeniem (liczba produktów, rozrzut, data zrzutu) oraz uczciwe „brak danych dla: mleko 0,5%”.
- **Podmiana produktu:** gramatura zostaje. Znaczniki „do potwierdzenia !” i „⚠ dane niespójne w OFF” są widoczne w wynikach.
- **Zapis:** wymaga zatwierdzenia przypisań, a wybory nie stają się po cichu domyślnymi.
- **Spójność liczb:** przepis 592 → danie 592 → 165 g z 330 g = 296 → dziennik 296 = SPOŻYTO 296; po edycji składnika 278 wszędzie, makro zgodne.
- **Edycja składników wpisu:** przeskalowane ilości, podgląd „Razem po zmianach” na żywo, walidacja nieprawidłowej ilości.
- **Czat:** AI nie podaje liczb odżywczych, wartości liczy aplikacja z oznaczeniem „wartości niepełne”, kroki są przenoszone do szkicu.
- **Usuwanie:** przepis, danie, wpis i rozmowa usuwają się z potwierdzeniem i jasną informacją, co zostaje.
- **Import z linku (14.12):** „Udostępnij” z przeglądarki otwiera import z gotowym adresem; dane schema.org są czytane w 2,8 s bez AI.
- **„Gotuj” (14.12):** poprawne skalowanie porcji, minutnik wyczytany z kroku, neutralne powiadomienie, ekran nie gaśnie.
- **„Otwórz w Kuchni” (14.12):** szkic zgodny z przepisem co do kcal, bez AI; blokada podwójnego zapisu w „Przeglądzie przed zapisem”.
- **„Zmień produkt” we wpisie (14.12):** pełnoekranowa wyszukiwarka z bazą PL, ilość zostaje, liczby zgodne aż do nagłówka SPOŻYTO.

## NIE sprawdzono na telefonie

- Przepisu obcojęzycznego (tłumaczenie AI) i importu z linku bez danych schema.org (ścieżka z AI).
- W czacie: „Dopasuj do mojego celu”, wyboru twarogu i zapisu szkicu z propozycji AI do dziennika.
- Trybu kuchennego (mikrofon) i dyktowania.
- Sterowania „Gotuj” głosem oraz minutnika przy zablokowanym ekranie.
- Zachowania bez internetu, przy błędzie AI i przy braku klucza.
- Zapisu „Moich domyślnych” po 2 takich samych poprawkach.
