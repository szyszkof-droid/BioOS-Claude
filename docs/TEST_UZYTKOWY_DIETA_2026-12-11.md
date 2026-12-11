# Test użytkowy: Dieta i wpisywanie produktów (GPT BioOS `eb3af17`)

**Kiedy:** noc z 11 na 12.12.2026, na telefonie 12.12 od 00:04 do 00:40.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`, APK z `eb3af17` (zainstalowany 11.12 o 23:45:30).

**Jak:**
- Wcieliłem się w roztargnionego użytkownika.
- Tekst wpisywałem dotknięciami klawiszy na klawiaturze ekranowej Gboard (PL, z rzędem cyfr), jak człowiek. Widać więc autokorektę i podpowiedzi klawiatury: Gboard sam poprawił np. „malso” na „maslo” i „ryz” na „ryż”.
- Nie używałem płatnego AI, mikrofonu, skanu ani zdjęć.

**Oznaczenia:**
- **[vivo]**: sprawdzone na ekranie;
- **[kod]**: przyczyna ustalona w kodzie `origin/main` = `eb3af17`.

## Podsumowanie

**Rdzeń działa i liczy poprawnie.** Wyszukiwanie po przecinku z literówkami, zbiorcze ilości, okno usuwania z bilansem, cofanie i nawigacja Wstecz są dobre. Wszystkie sumy dnia i posiłków zgadzały się po każdej edycji, usunięciu i cofnięciu.

**Najbardziej przeszkadzają 4 rzeczy:**
1. **Szkic dodawania wielu produktów przepada bez ostrzeżenia** po dotknięciu innej zakładki. Pasek zakładek jest tuż pod przyciskiem zapisu.
2. **Ołówek przy wpisie nie pozwala zmienić ilości.** Dla wpisów dodanych przed chwilą twierdzi, że „wpis nie ma zapisanej ilości”. Zmiana „150 g” na „200 g” w polu „Nazwa” kończy się komunikatem „Zmieniono nazwę wpisu.”, ale nic się nie zmienia. Działający edytor ilości jest ukryty pod przyciskiem „Składniki”.
3. **Lokalna baza nie ma świeżego pomidora ani świeżego ogórka.** Są tylko przetwory, zupy i ogórki kiszone, a „pomidor surowy” zwraca pusty wynik.
4. **Ilości w sztukach i miarach domowych prawie nie działają.** Podpowiedź pod polem proponuje „2 szt.”, ale „2 szt” jajek, „1 szt” banana, „lyzka” masła i „1 kromka” chleba kończą się prośbą o gramy.

## Przebieg i ocena krok po kroku

### 1. Śniadanie: 5 produktów naraz i poprawki po fakcie **[vivo]**

**Start.** Dziennik 12.12 był pusty, a aplikacja była w **trybie prostym**. Przełączyłem na tryb dokładny, żeby widzieć sumy. „Dodaj do śniadania” otwiera „Dodaj produkt · Śniadanie” z polem „Szukaj produktu” i wskazówką o wpisywaniu po przecinku.

**Wpisanie `twarog, malso, jajko, chleb, pomidor`:**
- Literówki są tolerowane: „twarog” daje Twaróg, „malso” daje Masło. Później „piers z kurczaka” znalazło „Pierś z kurczaka”, czyli polskie znaki nie są wymagane.
- Pole jest jednowierszowe. Dotknięcie przy prawym końcu długiego tekstu ustawia kursor **przed ostatnią literą**, więc dopisanie albo usuwanie dało „pomidorr”, a potem „pomidor swiezyr”. Brakuje przycisku „wyczyść” w polu; trzeba przytrzymać Backspace.
- Wyniki to jedna długa lista bez nagłówków fraz. Twaróg zajmuje pierwsze 10 pozycji, a do „pomidor” trzeba kilka razy przewinąć.

**„pomidor”:**
- Najpierw pojawiają się „Krupnik (Pan Pomidor)”, „Ogórkowa (Pan Pomidor)” i „Pomidorowa”, czyli trafienia po marce. Potem są pomidory z puszki, soki i suszone.
- **Świeżego pomidora nie ma w ogóle.** „pomidor swiezy” daje tylko „Sok pomidorowy ze świeżych pomidorów”, a „pomidor surowy” kończy się komunikatem „Nie znaleziono „pomidor surowy”. Zmień wpis, dodaj produkt (plus) albo poproś o szacunek AI.” Sam komunikat jest dobry.
- To samo z „ogorek”: tylko ogórki kiszone i konserwowe.
- W Kuchni dla „banan” jest „Banan, surowy · baza startowa (USDA)”. Baza startowa istnieje, ale brakuje w niej podstawowych warzyw.

**Zaznaczanie szybkim „+” i zmiany zdania:**
- Panel „Wybrano (n)” z chipsami i przyciskiem „Podaj ilości (n) →” jest czytelny.
- Chip „×” odznacza produkt: zaznaczyłem pomidory z puszki, potem je odznaczyłem i wziąłem ogórki kiszone.
- Za drugim podejściem zamieniłem „Masło (Łosickie)” na ogólne masło.
- **Zaznaczenia przetrwały zmianę i wyczyszczenie zapytania.** To bardzo dobre.
- Przy 5 chipsach panel jest przypięty i zajmuje około 1/3 okna, więc pod nim widać tylko 3–4 wyniki.

**Okno zbiorczych ilości („Wybrane produkty (5)”):**
- Działa dobrze:
  - posiłek jest wstępnie zaznaczony;
  - przy każdym polu jest podpowiedź „np. 150 g, 200 ml, 2 szt.”;
  - podgląd liczy się na żywo, np. „150 g → 179 kcal · B 25,5 g · T 6,3 g · W 5,1 g”;
  - „150” bez jednostki jest liczone jako gramy, a „80g” bez spacji też działa;
  - ramki rozróżniają kartę uzupełnioną (zielona) i brakującą (bursztynowa);
  - nieaktywny przycisk pokazuje postęp: „Podaj ilość dla wszystkich produktów (2/5)”.
- Błędne wartości:
  - masło „lyzka”: „„lyzka Masło”: nie znam gęstości ani wagi tej miary — podaj gramy albo ml.” (to samo dla ogólnego masła 82%);
  - jajka „2 szt”: „Nie znam wagi sztuki „Jajka M” — podaj gramy.”;
  - chleb zostawiony pusty: przycisk nieaktywny. Dotknięcie nieaktywnego przycisku nic nie robi i nie przewija do brakującego pola.
- Klawisz ✓ na klawiaturze zamyka ją zamiast przejść do ilości następnego produktu.

**Utrata szkicu:**
- W pierwszym podejściu, podczas poprawiania pól, przypadkowe dotknięcie dolnego paska przeniosło mnie do „Postępy”. Spowodował to mój skrypt: dotknął miejsca klawisza Backspace, zanim otworzyła się klawiatura.
- Po powrocie do Diety **cały szkic zniknął**: 5 wybranych produktów i wpisane ilości. Nie było pytania ani ostrzeżenia, a Śniadanie znowu było „jeszcze pusto”. Musiałem zacząć od nowa.
- W „Postępach” nic się nie zapisało. Sprawdziłem: „Ostatni wpis: 80 kg · 29.11.2026”, talia i klatka „Poprzednio: —”.

**Zapis:**
- „Dodaj osobno do dziennika (5)” daje komunikat „Dodano osobno do dziennika (5 poz., +573 kcal): …”, „Dziś razem: 573 kcal”. Zgadza się z moim rachunkiem: 179 + 154 + 159 + 6 + 75.
- Po zapisie zostaję w oknie dodawania; do Dziennika trzeba wrócić przez „Zamknij”.
- Tu nie ma „Cofnij”; przy pojedynczym dodaniu jest.

**W Dzienniku:**
- SPOŻYTO 573 / 2 804 kcal, Śniadanie 573 kcal, B 45 g.
- Dokładnie białka jest 44,3 g, bo sumowane są zaokrąglone pozycje. To drobna niespójność.
- Każda pozycja ma bursztynowy znacznik „! OFF” bez wyjaśnienia, co oznacza.

**Zmiana ilości po fakcie:**
- **Ołówek („Edytuj wpis”)** rozwija kartę o rozjechanym układzie: tekst jest ściśnięty w wąskiej kolumnie, a obok zostaje dużo pustego miejsca.
  - Karta pokazuje szum w rodzaju „K:brak danych Mg:brak danych Zn:brak danych Se:brak danych”, pole „Nazwa” z treścią „Twaróg (Polmlek): 150 g” i komunikat **„Ten wpis nie ma zapisanej ilości — możesz zmienić nazwę i liczby („Popraw liczby”).”** Przycisku „Popraw liczby” w karcie nie ma.
  - Zmieniłem w „Nazwie” „150 g” na „200 g” i nacisnąłem „Zapisz”. Pojawiło się **„Zmieniono nazwę wpisu.”, ale wpis dalej brzmi „Twaróg (Polmlek): 150 g · 179 kcal”**, a suma dnia się nie zmieniła.
  - Ikona ołówka w rozwiniętej karcie tylko ją zwija.
  - Dolny pasek „Skan kodu / Szukaj / Dodaj głosem” zasłania dół karty.
- **„Składniki”** otwiera właściwy ekran „Edycja wpisu”: posiłek, godzina, „Zmień ilość (g, ml, łyżka, szt.) albo wybierz inny produkt”, pole „Ilość” i „Razem po zmianach” liczone na żywo.
  - Twaróg 150 → 200 g dał 238 kcal, a dzień wzrósł z 573 do 632 kcal.
  - Chleb 70 → „1 kromka” dał „Podaj dokładną ilość w gramach, ml albo sztukach.” Po wpisaniu 35 g było 79 kcal, a dzień 552 kcal.
  - Ten edytor jest bardzo dobry, ale **schowany pod niepozorną etykietą „Składniki”**.

**Usuwanie:**
- Okno „Usunąć wpis z posiłku?” jest wzorcowe: pokazuje wpływ na bilans („−6 kcal”, „Spożycie po usunięciu: 552 → 546 kcal”), liczbę pozostałych wpisów i informację „Wpis można przywrócić przez 10 s.”
- Pasek „Usunięto wpis · … · Cofnij (9 s)” jest na górze, widoczny i z odliczaniem.
- Ogórki usunąłem na stałe. Odczekałem, robiąc w tym czasie zrzut ekranu, i pasek zniknął.
- Masło usunąłem i od razu cofnąłem. Wróciło na to samo miejsce, a suma wróciła do 546 kcal.

**Pojedyncze dodanie:**
- „jogurt natur” → „Jogurt naturalny (Piątnica)”, dotknięcie wiersza, ekran produktu, „150 g”, „Wpis: 87 kcal…”, „Dodaj do dziennika”. Wynik: „Dodano do dziennika: … 150 g (87 kcal)”, „Dziś razem: 633 kcal”, z przyciskiem „Cofnij”.
- Na ekranie produktu:
  - czerwony przycisk **„Usuń produkt”** nie mówi, czy usuwa produkt z tego dodawania, czy z bazy;
  - **„+ Dobierz kolejny produkt” z zielonym ptaszkiem** wygląda jak zaznaczony przełącznik;
  - przycisk zapisu jest częściowo pod dolnym paskiem.
- W wynikach „Jogurt naturalny (Zott)” występuje dwa razy z tą samą wartością kcal.

### 2. Cofanie się i nawigacja z wyszukiwarki **[vivo]**

| Sytuacja | Wynik |
|---|---|
| Obiad → „Dodaj” → wpisanie „kurczak pier” → Wstecz | 1. Wstecz chowa klawiaturę, 2. Wstecz wraca do **Dziennika** (nie do „Produktów”) ✓ |
| Obiad, 1 produkt: wybór „Filet z piersi kurczaka (Pikok)” → ekran produktu → Wstecz | Powrót do wyszukiwarki z zachowanym zapytaniem ✓. Potem 150 g → „+170 kcal”, dzień 803 kcal ✓, Wstecz z potwierdzenia → Dziennik ✓ |
| Kolacja, 2 produkty: „ryz, brokul” → ryż biały + brokuł → „Podaj ilości (2)” → Wstecz | Powrót do wyboru, „Wybrano (2)” zachowane ✓. Potem 200 g + 150 g → „+767 kcal”, dzień 1 570 kcal ✓, Wstecz → Dziennik ✓ |

Uwagi:
- Po każdym powrocie Dziennik jest przewinięty **na samą górę**, więc do Obiadu i Kolacji trzeba za każdym razem przewijać od nowa.
- „Ryż biały (Sonko)” ma 354 kcal/100 g, czyli wartość dla suchego ryżu, bez żadnej informacji o tym. Porcja „200 g” (typowa dla ugotowanego ryżu) dała 708 kcal i 159 g węgli bez żadnego ostrzeżenia.
- Samo otwarcie podglądu produktu (kurczak) zapisało go w „Twoich produktach”: na liście zmienił się z „polska baza” na „zapisane wcześniej z internetu”. Szerzej w P2-7.

### 3. Kuchnia: ręczne wybieranie składników **[vivo]**

- „Nowa rozmowa”: na dole jest pole „Produkt, np. serek wiejski” z „Wyślij”, przycisk „Dyktuj składniki” i osobny przycisk „Zapytaj AI” (nie używałem). „Wyślij” bez „Zapytaj AI” dobiera składniki lokalnie z katalogu (`KitchenChatScreen.kt`). Wysłałem „banan”, a szkic dostał „Banan · brak ilości” w sekcji „! DO POTWIERDZENIA (1)”.
- **„Zmień produkt” otwiera wybór „Szukaj produktu”:**
  - **zajmuje cały ekran** między nagłówkiem a paskiem zakładek;
  - przy otwartej klawiaturze lista zmniejsza się nad nią (około 6 wyników) i nic nie jest zasłonięte ani ucięte;
  - polska nazwa USDA jest czytelna: „Banan, surowy · 89 kcal/100 g · baza startowa (USDA)”, szarym kolorem zamiast czerwonego „do potwierdzenia”;
  - obok jest jednak drugi „Banan” (89 kcal, „zapisane wcześniej z internetu”), co wygląda jak duplikat;
  - „pomidor” w tym wyborze też nie ma świeżego pomidora.
- **Po wybraniu „Banan, surowy” polska nazwa znika:**
  - karta „Do potwierdzenia” pokazuje **„Bananas, raw”**;
  - komunikat błędu też: „Nie znam wagi sztuki „Bananas, raw” — podaj gramy.” (po wpisaniu „1 szt”);
  - w „Szkicu posiłku” niżej ten sam produkt to „Banan, surowy”.
- Pole „ilość” i „Ustaw” pozycji do potwierdzenia są **prawie całe pod stałym panelem wpisywania** (Dyktuj / Zapytaj AI / pole), który zajmuje około 1/4 ekranu. Trzeba przewinąć.
- Po wpisaniu „120” i „Ustaw”: „Banan, surowy · 120 g · USDA · 106,8 kcal” ✓. „Więcej” pokazuje źródło („pozycja źródłowa: „Bananas, raw””) ✓.
- „platki owsiane 50 g” wpisane jedną linią od razu dało „Płatki owsiane (Carrefour) · 50 g · 181,5 kcal”, a szkic 288,3 kcal ✓. To bardzo wygodne.
- Szkicu Kuchni nie zapisywałem do dziennika. Rozmowę usunąłem.

### 4. Sytość, tryby i sumy dnia **[vivo]**

- Sytość:
  - 3 → „Sytość dziś: 3/5 (W sam raz · kliknij ponownie, aby wyczyścić)”;
  - 4 → „4/5 (Syty · …)”.
  - Przy „W sam raz” etykieta zawija się na 2 linie i przyciski 1–5 przeskakują o około 44 px.
- Tryb prosty:
  - pokazuje „TRYB PROSTY DIETY”, trend wagi, zalecenie ważenia i zakres białka „128–160 g/dzień (1,6–2,0 g/kg)”;
  - sytość 4/5 zostaje, posiłki dalej mają kcal;
  - **nie pokazuje, ile białka już zjedzono**, choć zakres białka to główna rada tego trybu.
- Powrót do trybu dokładnego: wszystko na miejscu.
- **Sumy po wszystkich edycjach, usunięciach i cofnięciach się zgadzają:**
  - Śniadanie 633 kcal (238 + 154 + 79 + 75 + 87), B 58 · T 31 · W 29;
  - Obiad 170 kcal;
  - Kolacja 767 kcal (708 + 59);
  - Dzień 1 570 kcal, B 111 · T 37 · W 194, „Pozostało 1 234 kcal”.

  Nic się nie zdublowało ani nie zniknęło.

### 5. Sprzątanie **[vivo]**

- **Usunięte wszystkie 8 dzisiejszych wpisów:** twaróg, jajka, chleb, masło, jogurt, kurczak, ryż i brokuł. Ogórki usunąłem wcześniej w teście. Okna usuwania pokazały spadek od 1 570 do 0 kcal. Po upływie 10 s Dziennik pokazuje „SPOŻYTO —” i puste posiłki.
- **Sytość wyczyszczona** ponownym kliknięciem 4. Widać „Sytość dziś (1 = głodny, 5 = przejedzony):” bez zaznaczenia.
- **Tryb diety przywrócony do prostego**, w którym zastałem aplikację.
- **Rozmowa Kuchni z 12.12 usunięta** (okno „Usunąć rozmowę?” z ostrzeżeniem o transkryptach). Rozmowy z 8 i 9.12 zostały, bo są z wcześniejszych testów.
- **Zostało:** produkty dopisane podczas testu do „Twoich produktów”, których lista urosła do 47. Są wśród nich m.in. Brokuł (Biedronka), Chleb (Oskroba), Filet z piersi kurczaka (Pikok), Jajka M (Kubiaczyk), Jogurt naturalny (Piątnica), Ogórki kiszone (Kuchnia Polska), Pomidory całe (Pudliszki), Płatki owsiane (Carrefour) i Ryż biały (Sonko). Nie usuwałem ich, bo polecenie obejmowało dziennik i sytość. Mogę je usunąć osobno.

## Uwagi

### P1: blokują albo gubią pracę

**P1-1. Szkic dodawania wielu produktów przepada przy zmianie zakładki.** **[vivo]**
- 5 wybranych produktów z wpisanymi ilościami zniknęło bez ostrzeżenia po przejściu do innej zakładki i powrocie.
- Przycisk „Dodaj osobno do dziennika” leży tuż nad paskiem zakładek, więc o pomyłkę łatwo.
- Propozycja:
  - trzymać szkic per posiłek (ViewModel albo zapis w bazie) i przywracać go po powrocie;
  - przy wyjściu z niezapisanym wyborem pytać: „Odrzucić wybór 5 produktów?”;
  - na ekranie dodawania ukryć pasek zakładek albo odsunąć od niego przycisk.

**P1-2. Ołówek przy wpisie nie zmienia ilości, a zmiana nazwy po cichu nie działa.** **[vivo] [kod]**
- **Przyczyna:**
  - wpisy produktowe mają opis w formacie „nazwa: 150 g” (`ProductLogTitle.kt:12`);
  - `LogEdit.parse` rozpoznaje tylko „Nazwa (150 g)” (`LogEdit.kt:17`);
  - przez to `TodayLogCard` pokazuje „Ten wpis nie ma zapisanej ilości…” (`TodayLogCard.kt:111`) i oferuje tylko zmianę nazwy.
- Zapis zmienionej nazwy dał „Zmieniono nazwę wpisu.” (`TodayLogCard.kt:119`), ale ani nazwa, ani wartości się nie zmieniły. Tego nie zdiagnozowałem w kodzie.
- Karta edycji ma rozjechany układ (wąska kolumna, „K:brak danych…”) i jest zasłonięta dolnym paskiem.
- Propozycja:
  - ołówek przy wpisie ze składnikami (`ingredientsJson != null`) ma otwierać ekran „Edycja wpisu”, czyli ten spod „Składniki”;
  - `LogEdit.parse` ma rozumieć też „nazwa: N g”;
  - usunąć mylący komunikat;
  - wyjaśnić, czemu zmiana nazwy się nie zapisuje.

**P1-3. Brak świeżych warzyw w lokalnej bazie.** **[vivo]**
- „pomidor”, „pomidor surowy”, „pomidor swiezy” i „ogorek” nie dają świeżego warzywa, tylko przetwory, zupy i ogórki kiszone. Bez AI albo własnego produktu nie da się wpisać typowego śniadania.
- Propozycja:
  - uzupełnić bazę startową USDA z polskimi nazwami o podstawowe warzywa i owoce: pomidor, ogórek, papryka, sałata, rzodkiewka, marchew, jabłko itd.;
  - przy pojedynczym słowie stawiać ogólny produkt surowy przed trafieniami po marce, np. przed „Krupnik (Pan Pomidor)”.

### P2: wyraźne tarcie

**P2-1. Sztuki i miary domowe.**
- Podpowiedź pod polem proponuje „2 szt.”, ale nie działa:
  - „2 szt” jajek M;
  - „1 szt” banana (choć USDA ma średniego banana, 118 g);
  - „lyzka” masła;
  - „1 kromka” chleba.

  Wszystkie kończą się prośbą o gramy.
- Propozycja: domyślne wagi dla typowych produktów, np. jajko M ≈ 50–55 g części jadalnej, banan ≈ 120 g, kromka ≈ 35 g, łyżka masła ≈ 15 g, łyżeczka ≈ 5 g. Gdy wagi brak: pytanie w miejscu „Ile waży 1 szt.? [__ g] · zapamiętaj”.

**P2-2. Wyniki przy kilku frazach.**
- Problem:
  - nie ma nagłówków fraz;
  - pierwsza fraza zajmuje cały ekran;
  - panel „Wybrano (5)” zjada około 1/3 okna.
- Propozycja:
  - sekcje „malso → Masło (3)”, zwijane, z „pokaż więcej”;
  - limit 3–5 wyników na frazę;
  - chipsy wyboru w jednym poziomym, przewijanym wierszu.

**P2-3. Ranking.** Dla „pomidor” trafienia po marce (Pan Pomidor) są przed produktem. Dopasowanie do marki powinno ważyć mniej niż dopasowanie do nazwy.

**P2-4. Angielskie nazwy USDA.**
- W Kuchni karta „Do potwierdzenia” i komunikat błędu pokazują „Bananas, raw” zamiast „Banan, surowy”.
- W „Twoich produktach” starsze pozycje USDA są po angielsku: „Candies, gumdrops…”, „Spices, pepper, black”, „Sauerkraut, canned…”, „Salad dressing, mayonnaise…”.
- Lista jest sortowana po nazwie angielskiej, więc „Cebula, surowa” stoi po „Olej…”, a „Cukier” po „Spices…”.
- Propozycja: wszędzie używać `displayName`, sortować po nim i uzupełnić `polishLabel` dla starszych produktów.

**P2-5. Kuchnia: pole ilości pod panelem wpisywania.** Pole i „Ustaw” pozycji do potwierdzenia chowają się pod stałym panelem. Propozycja: przewijać do pozycji wymagającej ilości albo zwijać panel, gdy fokus jest w szkicu.

**P2-6. Suchy ryż bez oznaczenia.** 200 g ryżu daje 708 kcal bez ostrzeżenia. Propozycja:
- oznaczać produkty sypkie jako „(suchy)” i proponować wariant „ugotowany”;
- ostrzegać przy pojedynczej pozycji powyżej około 600 kcal.

**P2-7. Zaznaczenie albo podgląd zapisuje produkt na stałe.**
- „Twoje produkty” urosły do 47.
- Trafiły tam też produkty tylko zaznaczone i odznaczone (Pomidory całe (Pudliszki)) albo tylko podejrzane (kurczak przed zapisem).
- Propozycja: dopisywać produkt do „Twoich produktów” dopiero przy zapisie do dziennika.

**P2-8. Niejasne przyciski.**
- „+” obok pola wyszukiwania to „Dodaj jako nowy produkt”, a wskazówka każe „dodawać je przyciskiem „+””, mając na myśli „+” przy wynikach.
- „Wiele z foto” i „+ Dobierz kolejny produkt” są zielone z ptaszkiem i wyglądają na włączone.
- Czerwone „Usuń produkt” na ekranie dodawania nie mówi, czy usuwa z bazy.
- Bursztynowe „! Potwierdzone z opakowaniem” brzmi jak stan, a jest akcją.
- Propozycja: tekst „Nowy produkt” zamiast drugiego „+”, „Usuń z dodawania” zamiast „Usuń produkt”, „Potwierdź z opakowaniem” jako akcja, bez ptaszków na zwykłych przyciskach.

**P2-9. Tryb prosty nie pokazuje spożytego białka.** Propozycja: „Białko dziś: 111 g z 128–160 g” z paskiem.

### P3: drobne

1. **Klawisz ✓ w polu ilości** zamyka klawiaturę zamiast przejść do następnego produktu. Propozycja: `ImeAction.Next`, a na ostatnim polu „Gotowe”.
2. **Długie zapytanie w jednym wierszu:** kursor trudno postawić na końcu. Propozycja: pole do 3 linii i przycisk „×” (wyczyść).
3. **Nieaktywny przycisk zapisu** nic nie robi po dotknięciu. Propozycja: przewinąć do pierwszego brakującego pola i je podświetlić.
4. **Po zapisie zbiorczym:**
   - zostaje ekran potwierdzenia, więc do dziennika wraca się dopiero przez „Zamknij”;
   - brak „Cofnij”, który jest przy pojedynczym dodaniu.

   Propozycja: wrócić do Dziennika z paskiem „Dodano 5 pozycji · Cofnij”.
5. **Powrót do Dziennika przewija na górę.** Propozycja: przewinąć do posiłku, do którego dodawano.
6. **Sumy makro z zaokrąglonych pozycji:** B 45 g wobec dokładnych 44,3 g. Propozycja: sumować wartości niezaokrąglone.
7. **Oznaczenia danych:**
   - czerwone „do potwierdzenia !” przy prawie każdym wyniku jest alarmujące;
   - „! OFF” w dzienniku nie ma wyjaśnienia.

   Propozycja: neutralny kolor, a kolor ostrzegawczy tylko dla rzeczywistych rozbieżności; podpowiedź „OFF = Open Food Facts, dane społeczności”.
8. **Duplikaty w wynikach:** „Jogurt naturalny (Zott)” dwa razy, „Banan” i „Banan, surowy” z tym samym kcal.
9. **Komunikat „„lyzka Masło”: nie znam…”** skleja wpis z nazwą. Lepiej: „Nie znam wagi łyżki dla „Masło” — podaj gramy.”
10. **Etykieta sytości „W sam raz”** zawija się i przesuwa przyciski 1–5.
11. **Nagłówek „Dodaj produkt · Śniadanie”** łamie się na 3 linie obok „Wiele z foto” i „Zamknij”.
12. **Pasek „Cofnij” po usunięciu trwa 10 s.** To wystarczy, gdy patrzy się na ekran. Przy roztargnieniu można dodać „Ostatnio usunięte” w dzienniku dnia.

## Co działa świetnie

- Wyszukiwanie po przecinku z tolerancją literówek i braku polskich znaków.
- Zaznaczenia przetrwały zmianę zapytania.
- W oknie zbiorczych ilości:
  - podgląd kcal liczy się na żywo;
  - postęp „(2/5)” jest widoczny;
  - ramki rozróżniają stan pól;
  - „150” bez jednostki to gramy;
  - komunikaty błędów są konkretne.
- Okno usuwania z wpływem na bilans, pasek „Cofnij (n s)” na górze i przywracanie na to samo miejsce.
- Ekran „Edycja wpisu” (spod „Składniki”): przeliczenie na żywo, zmiana posiłku i godziny.
- Wstecz zawsze prowadzi logicznie: z wyszukiwarki do Dziennika, ze szczegółów do wyników, z okna ilości do wyboru (z zaznaczeniami), z potwierdzenia do Dziennika.
- Kuchnia: wybór produktu na cały ekran, klawiatura niczego nie zasłania, a „platki owsiane 50 g” wpisuje się jedną linią.
- Sumy dnia i posiłków zawsze się zgadzały.

## NIE sprawdzono na telefonie

- Dodawania głosem i dyktowania w Kuchni, skanu kodu, „Wiele z foto”, „Szacunek AI” i „Zapytaj AI”: wykluczone poleceniem (bez płatnego AI, bez zdjęć).
- Zapisu dania z Kuchni do dziennika („Przegląd przed zapisem”): szkic tylko zbudowałem i usunąłem.
- Ołówka przy wpisie dodanym pojedynczo (jogurt, kurczak). Ten sam format opisu („nazwa: N g”) wskazuje na ten sam problem P1-2, ale to wniosek z kodu.
- Drugiego śniadania, Przekąski oraz innych dni (‹ ›).
- Wpływu zaznaczonej sytości na porady i trend.
- Usuwania produktów dopisanych podczas testu do „Twoich produktów” (zostały).

## Incydent podczas testu

Mój skrypt dotknął miejsca klawisza Backspace, zanim otworzyła się klawiatura, i trafił w zakładkę „POSTĘPY”. Kolejne dotknięcia mogły trafić w ekran „Ciało”, w tym w okolice „Zapisz pomiary” przy pustych polach. Sprawdziłem, że nic się nie zapisało: „Ostatni wpis: 80 kg · 29.11.2026”, talia i klatka „Poprzednio: —”. Potem skrypt pisał już tylko przy potwierdzonej, widocznej klawiaturze. To zdarzenie pokazało jednak realny problem P1-1.
