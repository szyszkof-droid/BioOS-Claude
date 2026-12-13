# Test „Wiele z foto” na prawdziwym zdjęciu (13.12.2026)

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`, APK z `main` @ `a50199a`. Dostawca AI: Google Gemini (klucz użytkownika; klucza nie odczytywałem ani nie logowałem).

**Ścieżka:** Dieta → „Dodaj do śniadania” → „Wiele z foto”.

**Zdjęcie:** zrobione przez użytkownika o 14:25 (aparat w aplikacji, kopia w galerii). Zdjęcie wysłano do Gemini 2 razy:
- raz przez „Zrób zdjęcie produktów” (użytkownik);
- raz przez „Z galerii” (ja, do pomiaru czasu i sprawdzenia powtarzalności).

## Podsumowanie

**Przepływ działa od zdjęcia do dziennika:**
- AI rozpoznało wszystkie 5 produktów oraz szósty, prawdziwy produkt z tła (Nescafé), bez halucynacji. JSON sparsował się bez błędu, w około 5,5 s.
- Pola gramatury są domyślnie puste, a podpowiedź z opakowania wypełnia pole dopiero po kliknięciu.
- Dziennik dostał poprawne gramatury i sumy.

**Krytycznych błędów nie ma.** Do poprawy są głównie:
- dopasowanie do bazy: 2 z 5 produktów z czytelną nazwą i marką trafiły do „Do ręcznej poprawy”;
- dane z internetowego OFF: niespójne makro sera bez ostrzeżenia;
- błędna gramatura opakowania odczytana przez AI (jogurt 330 g zamiast 250 g).

## 1. Odpowiedź AI

| | Przebieg 1 (użytkownik, aparat) | Przebieg 2 (ja, „Z galerii”) |
|---|---|---|
| Czas | nie da się zmierzyć z logów (ścieżka zdjęć nie zapisuje `BioLog`) | **ok. 5,5 s** od wyboru zdjęcia do listy, w tym ok. 2,8 s do napisu „Analizuję…” (pomiar odczytami ekranu, ±1,5 s) |
| Parsowanie | bez błędu | bez błędu |
| Pozycje | 6 | 6 |

| Na zdjęciu | Odczyt AI (przebieg 1 / 2) | Ocena |
|---|---|---|
| Jogurt wysokobiałkowy naturalny, Carrefour Extra (kubek 250 g) | „Jogurt naturalny wysokobiałkowy Carrefour Extra” / „Jogurt wysokobiałkowy naturalny Carrefour Extra”, **gramatura 330 g** | ✓ nazwa i marka; ✗ gramatura (na wieczku 250 g, odczyt ze zdjęcia w niskiej rozdzielczości, ale nie 330) |
| Skyr naturalny, Piątnica (częściowo zasłonięty jogurtem) | „Skyr naturalny Piątnica” (w 2. przebiegu z flagą „częściowy odczyt z opakowania — sprawdź nazwę”), bez gramatury | ✓ |
| Śmietana 18%, Piątnica | „Śmietana 18% do zupy Piątnica”, 200 g | ✓ produkt i gramatura; dopisek „do zupy” (prawdopodobnie z drobnego napisu na wieczku) utrudnił dopasowanie |
| Majonez Lekki, Winiary | „Majonez lekki Winiary” / „Majonez Lekki Winiary” | ✓ |
| Ser Złoty Mazur w plastrach, Mlekpol (150 g) | „Ser Złoty Mazur w plastrach Mlekpol”, 150 g | ✓ nazwa, marka i gramatura |
| Nescafé Crema (słoik w tle, spoza listy użytkownika) | „Nescafe Crema” / „Kawa rozpuszczalna Crema Nescafé” (2. przebieg z flagą częściowego odczytu) | ✓ prawdziwy produkt, nie halucynacja |

**Wynik:** 5/5 produktów z listy plus 1 poprawnie wykryty produkt z tła. Pominięte 0, halucynacje 0, uciętych nazw brak. Gramatury: 2 dobre (śmietana 200 g, ser 150 g), 1 błędna (jogurt 330 g), 2 bez odczytu. Między przebiegami różnią się tylko szyk słów i flaga `partial`.

## 2. Dopasowanie do bazy

Oba przebiegi: **MATCHED 3 · AMBIGUOUS 0 · UNKNOWN 3** („Pozycji: 6 • dopasowano: 3 • do wyboru/poprawy: 3”).

| Pozycja | Status | Produkt |
|---|---|---|
| Jogurt Carrefour | MATCHED | „Wysokobiałkowy Jogurt Naturalny (Carrefour Extra)”, 62 kcal, B 6 g/100 g. Uwaga: etykieta podaje 20 g białka na 250 g, czyli 8 g/100 g, więc wartości w bazie mogą dotyczyć innego wariantu |
| Skyr Piątnica | MATCHED | „Skyr naturalny (Piątnica)”, 64 kcal, B 12 g |
| Majonez lekki Winiary | MATCHED | „Majonez lekki (Winiary)”, 340 kcal |
| Śmietana 18% „do zupy” Piątnica | **UNKNOWN** | brak; dopiero po ręcznej poprawie nazwy (krok a) |
| Ser Złoty Mazur Mlekpol | **UNKNOWN** | brak w lokalnej bazie; znaleziony dopiero w wyszukiwarce, w internetowym OFF (krok b) |
| Nescafé Crema | UNKNOWN | brak (poprawnie, to nie produkt do posiłku) |

- **Etap 7:** wszystkie nazwy polskie, żadnych angielskich dopasowań z baz referencyjnych. Dopasowane produkty mają markę zgodną ze zdjęciem.

## 3. Gramatura

- **Pola „Gramy (wymagane)” są domyślnie puste** (wszystkie 6 kart). Aplikacja nie zgaduje zjedzonej ilości.
- **Chip „Całe opakowanie: N g” pokazuje gramaturę odczytaną przez AI.** Po kliknięciu (śmietana, 200 g) pole dostaje „200” i od razu pojawia się „→ dla 200 g: 378 kcal”. Zmiana na 30 g przelicza na „57 kcal”.
- **Pole gramów otwiera klawiaturę numeryczną.** Ułatwia to wpisywanie, ale uniemożliwia jednostki (to zamierzone).

## 4. Interakcje roztargnionego użytkownika

| Krok | Wynik |
|---|---|
| a) poprawa nazwy + „Dopasuj po nazwie” | „Śmietana 18% do zupy Piątnica” → „śmietana 18%” → MATCHED „Śmietana 18% — typowa wartość OFF !” (189 kcal, „typowa wartość z 27 produktów OFF, rozrzut 188–189 kcal/100 g”). Edycja w jednowierszowym polu była uciążliwa: kursor stanął w środku długiej nazwy i po kasowaniu zostało „śmietana 18iątnica” |
| b) „Wybierz z katalogu” | wyszukiwarka otwiera się z **pustym polem**; po wpisaniu „złoty mazur” są 2 wyniki z **internetu (OFF)**: „Złoty mazur (Mlekpol)” i „Ser złoty mazur (Mlekpol)”, oba 347 kcal. Wybrany drugi → MATCHED („Wybrano: Ser złoty mazur (Mlekpol)”). **Rekord ma niespójne makro:** B 26, T 27, **W 17 g**/100 g. 4B + 9T = 347 kcal, a 4B + 9T + 4W = 415 kcal, więc W 17 g to błąd danych (twardy ser ma ok. 0 g węglowodanów). Brak ostrzeżenia |
| c) usuń / odznacz | „Usuń” przy Nescafé usuwa od razu, bez potwierdzenia i bez cofania (6 → 5). Odznaczenie majonezu: „Odznaczono — nie trafi do dziennika”, licznik „dopasowano” spada o 1 |
| d) „+ Dopisz pozycję ręcznie” | karta „Nowa pozycja · Do ręcznej poprawy” z podpowiedzią „Wpisz nazwę lub fragment nazwy i kliknij „Dopasuj po nazwie””. „chleb żytni” → MATCHED „Chleb żytni — typowa wartość OFF !” (227 kcal, z 37 produktów). Pole nazwy ma etykietę „Nazwa ze zdjęcia”, choć to wpis ręczny |
| e) ilości i posiłek | jogurt 150, skyr 140, śmietana 30, ser 40, chleb 70 g. Przycisk „Wybierz posiłek powyżej (gotowe: 5)” bez posiłku nic nie robi; posiłek nie był wybrany z góry, mimo wejścia przez „Dodaj do śniadania”. Po „Śniadanie” jest „Dodaj gotowe pozycje (5) do dziennika” → „Dodano do dziennika (5 poz., +538 kcal)”; karty mają „Dodano do dziennika ✓” (bez ryzyka podwójnego dodania) |

## 5. Dziennik

| Wpis | Gramy | kcal | B / T / W | Oczekiwane (z wartości na 100 g) |
|---|---|---|---|---|
| Wysokobiałkowy Jogurt Naturalny (Carrefour Extra) | 150 | 93 | 9 / 3 / 8 | 93 · 9 / 3 / 7,5 ✓ |
| Skyr naturalny (Piątnica) | 140 | 90 | 17 / 0 / 6 | 89,6 · 16,8 / 0 / 5,7 ✓ |
| Śmietana 18% — typowa wartość OFF ! | 30 | 57 | 1 / 5 / 1 | 56,7 · 0,8 / 5,4 / 1,2 ✓ |
| Ser złoty mazur (Mlekpol) | 40 | 139 | 10 / 11 / 7 | 138,8 · 10,4 / 10,8 / **6,8** (W z błędnego rekordu OFF) |
| Chleb żytni — typowa wartość OFF ! | 70 | 159 | 4 / 2 / 28 | 158,9 · 4,1 / 2,0 / 28 ✓ |
| **Śniadanie / dzień** | | **537** | **41 / 21 / 49** | 537,0 · 41,0 / 21,2 / 49,2 ✓ |

**Rozbieżność zaokrągleń:** potwierdzenie zapisu i okno usuwania pokazują 538 kcal (suma zaokrąglonych pozycji), a nagłówek dnia 537 (suma dokładna).

**Sprzątanie:** 5 wpisów testowych usunięte (ilości były wymyślone na potrzeby testu, nie prawdziwy posiłek), dziennik 13.12 pusty, tryb diety przywrócony do prostego.

## 6. Uwagi

### Krytyczne

Brak. Przepływ od zdjęcia do dziennika działa, a liczby w dzienniku są zgodne z danymi produktów.

### Ważne

1. **Dopasowanie: produkty z czytelną nazwą i marką lądują w UNKNOWN.**
   - „Śmietana 18% do zupy Piątnica” (dopisek z etykiety) i „Ser Złoty Mazur w plastrach Mlekpol” (nie ma go w lokalnej bazie PL).
   - Propozycja (dopasowanie): przed UNKNOWN próbować kolejno:
     1. fraza bez opisów („do zupy”, „w plastrach”, „naturalny”…);
     2. sama nazwa + marka;
     3. ta sama wyszukiwarka co „Wybierz z katalogu” (z internetem, gdy włączony), z wynikami jako **AMBIGUOUS z kandydatami** zamiast pustego UNKNOWN.
   - Ser zostałby wtedy znaleziony automatycznie.
2. **AI zgaduje gramaturę opakowania.**
   - Jogurt: 330 g zamiast 250 g z wieczka. Kliknięcie podpowiedzi zapisałoby zawyżoną porcję.
   - Propozycja (prompt): „podaj `grams` tylko, gdy liczba z jednostką g/ml jest wyraźnie czytelna na zdjęciu; inaczej null” oraz pole `grams_confidence`.
   - Propozycja (UX): chip opisany jako „z odczytu AI — sprawdź” albo z „!”.
3. **Dane z internetowego OFF bez kontroli spójności.**
   - „Ser złoty mazur (Mlekpol)”: W 17 g/100 g przy 347 kcal (4B + 9T + 4W = 415).
   - Propozycja (dopasowanie / wyszukiwarka): ta sama kontrola energii co w pliku offline (decyzja 75, 20% / 25 kcal) także dla wyników online; niespójne oznaczać „dane niespójne w OFF” i spychać na dół listy.
   - Do sprawdzenia też jogurt Carrefour: B 6 g/100 g w bazie, a etykieta mówi 8 g/100 g.
4. **Brak diagnostyki wywołania Vision.** `callVision` nie zapisuje do `BioLog` modelu, tokenów ani czasu, co ścieżka tekstowa robi. Propozycja: ten sam wpis (bez klucza), żeby dało się mierzyć czas i koszt.

### Drobne

1. **Rozjechane etykiety pól.** „Gramy (wymagane)” w wąskim polu łamie się w środku słowa („wymagan / e”), a „Nazwa ze zdjęcia (popraw ręcznie)” zajmuje 2 linie.
2. **Uciążliwa edycja nazwy.** Pole jest jednowierszowe i długa nazwa jest ucięta, więc kursor trudno postawić na końcu. Propozycja: pole do 2–3 linii i przycisk „×”.
3. **Mylący styl przycisku.** „Dopasuj po nazwie” na kartach UNKNOWN jest zielony z ✓ i wygląda na wykonany. Lepiej zwykły przycisk akcji.
4. **Pusta wyszukiwarka w „Wybierz z katalogu”.** Propozycja: wstawić nazwę z karty.
5. **Brak domyślnego posiłku.** Przy wejściu przez „Dodaj do śniadania” posiłek „Śniadanie” powinien być wybrany z góry.
6. **Etykieta przy wpisie ręcznym.** Karta „+ Dopisz pozycję ręcznie” ma pole „Nazwa ze zdjęcia”; lepiej „Nazwa produktu”.
7. **Usuwanie bez cofania.** „Usuń” na karcie działa od razu, bez „Cofnij”.
8. **Zaokrąglenia.** Potwierdzenie i okno usuwania pokazują 538 kcal, a nagłówek dnia 537.
9. **Duplikaty z internetowego OFF.** „Złoty mazur (Mlekpol)” i „Ser złoty mazur (Mlekpol)” (te same kcal) nie są scalane.

## Co działa świetnie

- **AI:** wszystkie produkty rozpoznane (6/6 z tłem), polskie nazwy i marki, flaga `partial` przy zasłoniętym Skyrze, 0 halucynacji, JSON parsowany bez błędu, około 5,5 s.
- **Gramatura:** puste pola gramatury plus podpowiedź z opakowania po kliknięciu, z przeliczeniem kcal na żywo.
- **Dopasowanie po ręcznej poprawie:** trafia w rekordy „typowa wartość OFF” z pokazanym pochodzeniem (liczba produktów, rozrzut, data zrzutu).
- **Działania na kartach:** odznaczenie, usunięcie i ręczne dopisanie działają, a liczniki na górze się aktualizują.
- **Zapis:** wymaga posiłku; po zapisie karty mają „Dodano do dziennika ✓”, więc nie ma podwójnego dodania.
- **Dziennik:** poprawne gramatury i sumy makro.

## NIE sprawdzono

- Ścieżki AMBIGUOUS (żadna pozycja nie była „do wyboru”).
- Przycisku „Użyj w Kuchni” oraz pola „Wskazówka do zdjęcia”.
- Zdjęcia z luźnym owocem lub warzywem bez etykiety (na zdjęciu były tylko opakowania).
- Zachowania bez internetu, przy błędzie AI i przy braku klucza.
- Kosztu (tokeny niewidoczne, patrz uwaga ważna 4). Zdjęcie wysłano do Gemini 2 razy.
- Czy produkty wybrane w teście (np. „Ser złoty mazur (Mlekpol)” z internetu, rekordy typowe) zostały dopisane do „Twoich produktów”.
