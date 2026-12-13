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
- „płatki owsiane” → 2 wyniki: „Płatki owsiane (Carrefour) · zapisane wcześniej z internetu · do potwierdzenia !” i USDA.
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
   - „Sprawdź w Open Food Facts” zastępuje wyniki lokalne wynikami z internetu (znikają „Carrefour” i USDA).
   - Edytowany składnik nie jest przewijany do widoku: pasek mówi „Edytujesz: Płatki owsiane, suche”, a na ekranie widać masło i mleko.
   - **Propozycja (UI):** wyniki na co najmniej połowę ekranu (albo arkusz dolny), wyniki z internetu dopisywane pod lokalne, przewinięcie do edytowanej karty.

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
6. **Domyślny posiłek w „Zjedzone”.** O 21:22 domyślnie zaznaczony był „obiad”, choć przepis ma tag „śniadanie”.
7. **Etykieta ilości we wpisie.** Po zmianie banana 60 → 40 g wpis nadal pokazuje „165 g · 278 kcal” i „(165 g z 330 g)”, choć składniki ważą teraz mniej.
8. **Licznik „składniki do sprawdzenia” bez wskazania.** Po zatwierdzeniu wszystkich przypisań karta przepisu nadal pokazuje „3 składniki do sprawdzenia”, bez informacji które.
9. **Koszt i przejrzystość wywołań AI.**
   - Klasyfikacja intencji czatu wysyła 2405 tokenów, żeby dostać 14.
   - „Dodaj do szkicu” uruchamia w tle 4 dodatkowe wywołania (prawdopodobnie mikro), a `BioLog` nie podaje celu wywołania.
   - Propozycja: dopisać do wpisu `AI/gemini` cel (np. `cel=mikro produkt=…`).
10. **Mało miejsca w formularzu przepisu.** 2 rzędy zakładek Diety u góry plus przypięty dół zostawiają na treść około 1/3 ekranu.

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

## NIE sprawdzono na telefonie

- „Gotuj” (tryb gotowania), „Otwórz w Kuchni”, „Duplikuj”, „☆ Ulubione”, „Pokaż składniki i kroki”.
- Importu z linku i przepisu obcojęzycznego.
- W czacie: „Dopasuj do mojego celu”, „Przegląd przed zapisem”, wyboru twarogu i zapisu szkicu do dziennika (nic z czatu nie trafiło do dziennika).
- „Zmień produkt” w edycji wpisu dziennika (sprawdziłem tylko zmianę ilości).
- Trybu kuchennego (mikrofon) i dyktowania.
- Czy na telefonie jest lokalna polska baza OFF. Wyszukiwarka dla „płatki owsiane” nie pokazała pozycji „baza PL”, tylko zapisany produkt, USDA i wyniki internetowe.
- Zachowania bez internetu, przy błędzie AI i przy braku klucza.
- Zapisu „Moich domyślnych” po 2 takich samych poprawkach.
