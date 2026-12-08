# GPT BioOS · wersja do weryfikacji

[Instrukcja dla Claude, 76 plansz Stitch, dokumentacja i APK na vivo](docs/WERYFIKACJA_GPT_BIOOS.md)

# BioOS — instrukcja użytkownika

BioOS to aplikacja na Androida do treningu siłowego, żywienia i regeneracji (pas Polar H9). Działa **offline**; internet jest potrzebny tylko
funkcjom AI. Nie jest poradą medyczną — to narzędzie pomocnicze, a decyzje o zdrowiu podejmujesz Ty (w razie wątpliwości: lekarz).

## Zakładki

| Zakładka | Do czego |
|---|---|
| **Dziś** | poranny briefing: gotowość, decyzja dnia, pomiar HRV, trening, cel kcal i makro, stan pasa H9 i przypomnień |
| **Siła** | plan tygodnia, trening dnia z sugerowanym ciężarem, timer przerw |
| **Cardio** | sesje terenowe z GPS i tętnem |
| **Dieta** | dziennik posiłków, cel kcal (adaptacyjny), własne dania |
| **Kuchnia** | rozmowa tekstowa z asystentem, który układa szkic dania z Twoich produktów; zapis do dziennika dopiero po Twoim potwierdzeniu |
| **Ciało** | pomiary obwodów, zdjęcia, wykresy trendu |
| **Check-in** | tygodniowy raport z propozycjami zmian i przypomnienie niedzielne |

## Jak mierzyć (protokół)

Dokładność wyników zależy od tego, że mierzysz **tak samo za każdym razem**.

**Waga** — rano, po toalecie, przed jedzeniem i piciem, w tej samej (lub żadnej) odzieży. Wpisuj codziennie. Liczy się trend
(średnia z 7 dni), nie pojedynczy wynik; wahania ±1 kg z dnia na dzień to woda i zawartość jelit.

**Obwody** — raz w tygodniu, najlepiej w niedzielę rano:
1. Miękka miarka krawiecka, przylegająca „na styk” (snug), bez wcinania się w skórę.
2. Pomiar po spokojnym **wydechu**, na rozluźnionych mięśniach.
3. Zawsze ta sama strona ciała i te same miejsca (talia: na wysokości pępka; klatka: na sutkach; biceps: najszerszy punkt, ramię rozluźnione).
4. **Każdy obwód mierzysz dwa razy** — aplikacja liczy średnią. Gdy dwa odczyty różnią się mocno, powiadomi Cię.

**Zdjęcia** — przód, bok, tył; to samo światło, ta sama odległość i tło, to samo ustawienie ciała. Zdjęcia zostają w prywatnym katalogu
aplikacji (nie w galerii) i nigdy nie są wysyłane do AI.

**HRV (poranny pomiar z pasem H9)** — zakładka Dziś → „Start pomiaru”:
1. Zwilż elektrody pasa, załóż go na klatkę, połącz pas (karta H9).
2. Połóż się na plecach, oddychaj spokojnie, nie mów i nie ruszaj się. Najpierw 30 s przygotowania, potem 3 min pomiaru.
3. Trzymaj telefon przy sobie — **H9 nie ma pamięci**, bez telefonu pomiar przepadnie.
4. Pomiar jest odrzucany z komunikatem, gdy jest za mało poprawnych uderzeń albo za dużo zakłóceń (powyżej 15%).
Norma HRV to średnia z poprzednich 7 dni (min. 3 dni pomiarów). Pierwsze dni aplikacja tylko zbiera dane.

**Sen i gotowość** — po przebudzeniu wpisz godziny snu i gotowość 1–10 (Dziś). Aplikacja nie mierzy snu.

## Decyzja dnia (Dziś)

Z trzech czynników — HRV względem normy, sen i Twoja gotowość — aplikacja wybiera: **pełny plan**, **−20% objętości**, **lekki dzień** albo
**odpoczynek**. Decyduje najsłabszy czynnik; do odpoczynku potrzebne są co najmniej dwa niskie czynniki, a jeden bardzo niski daje lekki dzień.
Progi: HRV 90/80/70% normy, sen 7/6/5 h, gotowość 7/5/3. To **podpowiedź** — plan w zakładce Siła nie zmienia się sam.
Bez danych porannych aplikacja pokazuje plan bez zmian i mówi, że danych brakuje.

## Płeć, bezpieczeństwo i wzory
- **Płeć w profilu** (kobieta / mężczyzna; „Płeć do obliczeń: BMR, tętno maksymalne, normy żywienia”) nie ma wartości domyślnej. Wpływa na: BMR (Mifflin-St Jeor: stała +5 dla mężczyzn, −161 dla kobiet),
  tętno maksymalne (kobiety: Gulati 206 − 0,88 × wiek; mężczyźni: Tanaka 208 − 0,7 × wiek; własne HRmax ma pierwszeństwo), dolną granicę kalorii (kobieta 1400, mężczyzna 1800; cel nigdy nie jest niższy od BMR),
  domyślną wielkość skoku ciężaru oraz normy żywienia. Wszystkie te progi są w jednym pliku: `domain/profile/SexParams.kt`.
- **Profile sprzed tej funkcji** pokazują ekran „Uzupełnij profil” (wybór płci + „Rozumiem”). Do czasu wyboru cele kalorii są liczone ostrożnie (niższy szacunek zapotrzebowania, wyższa dolna granica) i opisane jako przybliżone; stary wybór „nie podaję” został zamieniony na brak wyboru.
- **Bezpieczeństwo:** aplikacja nie jest przeznaczona dla osób w ciąży ani karmiących piersią — wtedy cele kalorii, makro i trening wymagają porady lekarza lub dietetyka. W onboardingu i w profilu jest to zastrzeżenie z polem „Rozumiem”.
- **Małe skoki ciężaru** (1,25 kg zamiast 2,5 kg) dla ćwiczeń z hantlami i izolowanych: domyślnie włączone dla kobiet i osób zaawansowanych, do zmiany w profilu.
- **Normy mikroelementów zależne od płci i wieku** pochodzą z książki „Normy żywienia dla populacji Polski” (patrz sekcja „Mikroelementy i normy”); bez wyboru płci nie są pokazywane.
- Waga zmienia się z powodów niezwiązanych z tkanką (woda, jelita, sól, sen, stres), dlatego każda zmiana opiera się na trendzie z co najmniej 2 tygodni (opis jest też w raporcie Check-inu).

## Cykl (opcjonalny dziennik)
- Dostępny w Ustawieniach tylko dla płci „kobieta” (dla mężczyzny i do czasu wyboru płci ukryty i nieaktywny), domyślnie wyłączony. Zapisujesz początki (i końce) miesiączki; aplikacja liczy odstępy i pokazuje status:
  *za mało danych* (<4 początki), *regularny* (≥3 odstępy, wszystkie 21–35 dni, rozstęp ≤ 7 dni → prognoza z przedziałem ±2 dni), *nieregularny*, *przerwa*, *prognozy wyłączone ręcznie* (jedna opcja, bez podawania powodu).
- **Cykl jest wyłącznie informacyjny**: nie zmienia automatycznie planu treningowego ani kalorii. Wpływa tylko na: adnotację o możliwych wahaniach wagi (wykres wagi i Check-in, gdy jest prognoza); ostrożność Tygodniowej Korekty
  (gdy porównywane tygodnie wagi wypadają w różnych fazach, sygnał wagi jest „niepewny”: zmiana OBNIŻAJĄCA kalorie (mniejsza nadwyżka, większy deficyt) czeka tydzień albo wymaga zgodnego trendu z 4 tygodni — do wyboru, można wyłączyć; podwyższenie kalorii nie czeka);
  oraz regułę bezpieczeństwa o najwyższym priorytecie: status **„Przerwa”** (od ostatniego początku minęło więcej niż 60 dni (sztywno); tylko gdy śledzenie jest włączone i prognozy nie są wyłączone ręcznie)
  przy deficycie kalorii wstrzymuje dalsze obniżanie kalorii i pokazuje komunikat o konsultacji z lekarzem lub dietetykiem (bez diagnozy).
- **Przypomnienie o spodziewanym początku** to opcja włączana ręcznie (1–3 dni przed, o 9:00): działa tylko przy aktywnej prognozie, na tej samej infrastrukturze co przypomnienie niedzielne (alarm dokładny + zapas WorkManager, ustawienia baterii vivo).
  Powiadomienie jest neutralne („Przypomnienie z BioOS”, bez treści, bez widoku na ekranie blokady).
- **Prywatność:** dane cyklu (daty, statusy, prognozy) NIE trafiają do AI, promptów, streszczeń rozmów ani logów (pilnuje tego test). Raporty Check-inu nie zawierają dat ani statusów cyklu.
- **Kopia zapasowa:** dane cyklu trafiają do kopii JSON bazy (tabela `cycle_period`). Przełącznik „Uwzględnij dane cyklu w kopii zapasowej” (domyślnie włączony) pozwala je pominąć. Plik kopii leży na telefonie i może trafić na komputer;
  po wyłączeniu historia cyklu nie będzie w kopii i nie odtworzy się po przywróceniu kopii. Pozostałe tabele kopii bez zmian.

## Tygodniowa Korekta (Check-in) — jak działa algorytm

Raz w tygodniu (najlepiej w niedzielę, po pomiarach) aplikacja porównuje **trend wagi** (średnia ostatnich 7 dni z poprzednimi 7), **obwody**
(talia z 2 tygodni; biceps, klatka, udo z 2–4 tygodni), **adherence** (ile dni białko na celu, ile treningów wykonano), a gdy są dane —
**siłę**, **HRV** i **sen**. Na tej podstawie proponuje **najwyżej 2 zmiany**. Nic nie dzieje się bez Twojej zgody: każdą zmianę
**przyjmujesz** (aplikacja ją wykonuje) albo **odrzucasz**. Raport z liczbami i uzasadnieniem po polsku zostaje w historii.

**Kolejność ważności: bezpieczeństwo > adherence > reguły.**

Zasady bezpieczeństwa:
- Potrzebne min. 2 tygodnie trendu; bez nich raport mówi „za mało danych” i nic nie zmienia.
- Kalorie zmieniane najwyżej **raz na 7 dni**, w granicach bezpiecznych (dolna granica 1800 kcal).
- **Adherence poniżej 70%** → najpierw adherence, bez zmian kalorii i objętości.
- HRV spada 2 tygodnie z rzędu i sen < 6 h → propozycja **deloadu** zamiast progresji.
- Brak danych o adherence diety (nie logujesz białka) = zmiany kalorii są wstrzymane.

**Masa (reguły 1–5):**
1. Waga +0,25…+0,5 kg/tydz., talia stabilna, mięśnie rosną → **idealnie, bez zmian**.
2. Waga > +0,5 kg/tydz. i talia rośnie > 1 cm w 2 tyg. → zmniejszenie naddatku o 150 kcal (200 przy talii > 1,5 cm).
3. Wszystko stoi 2 tygodnie → +150 kcal naddatku (maks. +350) i +2 serie dla najwolniej rosnącej grupy.
4. Waga i talia rosną, a biceps nie → to tłuszcz, nie mięśnie: kalorie do poziomu utrzymania.
5. Biceps odstaje od klatki o ≥ 1 cm w 4 tyg. → +2…+4 serie bicepsa na początku sesji.

**Redukcja (reguły 6–9):**
6. Waga −0,25…−0,5 kg/tydz., talia spada, mięśnie trzymają → **idealnie**.
7. Waga spada > 0,7 kg/tydz. i obwody mięśni spadają → deficyt za duży: +150 kcal (+200 przy > 1 kg/tydz.).
8. Waga i talia stoją 2 tygodnie → deficyt głębiej o 150 kcal; gdy deficyt jest na granicy — zalecenie ok. 2000 kroków dziennie.
9. Waga spada, ale siła spadła o ≥ 5% → chronimy mięśnie: nie pogłębiamy deficytu, +2 serie dla najsłabszej grupy.

**Utrzymanie (M1–M5):**
- M1 waga ±0,25 kg/tydz. i talia ±0,5 cm → bez zmian. M2 waga rośnie 2 tyg. i talia ≥ +1 cm → −150 kcal.
- M3 waga spada 2 tyg., a siła nie rośnie → +150 kcal. M4 siła −5% i waga spada → +150 kcal (ma pierwszeństwo przed M3).
- M5 biceps i klatka rosną przy stabilnej talii → rekompozycja, bez zmian. Bez pomiarów obwodów w utrzymaniu nie ma żadnych zmian.

Kalorie zmienia ten sam silnik, który liczy cel na ekranie Dieta; objętość — ten sam planer co w Sile. Białko i makro wynikają z wagi i celu,
nie z korekty tygodniowej.

## Kuchnia (czat + szkic dania)

1. **Produkty** (ikona pudełka w górnym pasku): dodaj swoje produkty — z etykiety (wpisz/podyktuj klawiaturą albo zdjęcie), kodem kreskowym
   (skaner) lub z Open Food Facts. Wartości są na 100 g; przy produktach liczonych w sztukach (np. jajko) wpisz też **wagę jednej sztuki**.
2. **Kuchnia → Nowa rozmowa**: napisz np. „200 g serka wiejskiego Piątnica, 10 g kakao Deco Moreno, 2 jajka”. Asystent dodaje składniki do **szkicu**
   (panel na dole). Wszystko, co nie dotyczy jedzenia („umyłeś już łazienkę?”), jest ignorowane i wypisane w sekcji „Zignorowane”.
3. **Liczby kcal/makro/mikro zawsze liczy aplikacja** z bazy produktów — nigdy model. Gdy model poda taką liczbę w odpowiedzi, aplikacja ją usuwa.
   „Nieznany produkt” (brak w bazie) i „mikro niekompletne” (brak wartości ≠ zero) są oznaczone w szkicu; nieznany składnik blokuje zapis.
4. **Pytania asystenta**: przy kilku pasujących produktach wybierasz przyciskiem; przy braku wagi sztuki wpisujesz ją raz (zapisuje się przy produkcie).
5. **Zapis**: „Zapisz do dziennika” (wybierz typ posiłku; opcjonalnie ile gramów zjadłeś) → okno z opisem policzonym przez aplikację → „Potwierdź zapis”.
   Po zapisie szkic zostaje: możesz „Zapisz jako danie”, **„Cofnij ostatni zapis”** albo zacząć „Nowy szkic”. Zapis tego samego szkicu dwa razy jest zablokowany.
6. **Co idzie do dostawcy AI**: Twoje wiadomości w rozmowie i lista składników szkicu (nazwy i gramy, bez wartości odżywczych), do dostawcy i modelu z Ustawień,
   z Twoim kluczem. Dźwięk nie jest nagrywany ani wysyłany. Możesz usunąć rozmowę razem z transkryptami (lista rozmów).
7. **Diagnoza**: przełącznik „Pokaż surową odpowiedź modelu” (z kopiowaniem). Gdy odpowiedź AI ma zły format, aplikacja to zgłasza i używa prostych reguł
   (tylko lista składników z ilościami). Brak klucza/modelu → przycisk przejścia do Ustawień; brak sieci → „Ponów”.

### Dodawanie produktów w Kuchni (automatyczna drabina)
Gdy asystent dostaje składnik, którego nie ma w Twoich produktach, szuka sam, w tej kolejności: **Twoje i startowe (USDA) → polska baza społeczności → Open Food Facts online (po włączeniu przełącznika) → szacunek AI**.
Pyta Cię tylko wtedy, gdy nic nie znajdzie, wynik jest niespójny albo naprawdę niejednoznaczny. Wynik tury to jedno zdanie, np. „Dodano 4 składniki (2 z bazy, 1 z internetu, 1 szacunek AI !) — do sprawdzenia.”
- **Szacunek AI (!)**: osobne zapytanie o wartości na 100 g dla produktu spoza baz. Kod sprawdza zakresy i spójność kcal z makroskładnikami (odpowiedzi niespójne są odrzucane). Produkt zapisuje się ze źródłem „szacunek AI”, „do potwierdzenia”, z wykrzyknikiem;
  sumy dostają adnotację „zawiera szacunki AI”. Jednym stuknięciem „Potwierdź” albo „Popraw”. W tekście odpowiedzi czatu nadal nie ma liczb odżywczych.
- **Polska baza społeczności**: Ekran Produkty → „Polska baza społeczności”. Źródłem jest oficjalny eksport Open Food Facts (ok. **1,5 GB** skompresowany, dane z całego świata; brak eksportu tylko dla Polski), z którego aplikacja zostawia produkty sprzedawane w Polsce
  (ok. 40 tys.), z kompletnymi wartościami odżywczymi, w małej bazie z wyszukiwaniem pełnotekstowym (odmiany, literówki). Pobieranie wymaga Twojej zgody (pokazuję rozmiar); możesz też wskazać plik już pobrany. Po imporcie działa offline; „Aktualizuj” powtarza import.
  Dane: Open Food Facts (openfoodfacts.org), licencja bazy ODbL, zawartość produktów CC BY-SA — wkład społeczności, mogą być błędne.
- **Pisownia i warianty**: „deco moreno” znajduje „DecoMorreno” (łączenie i rozdzielanie słów, podwójne litery, literówki). Przy wielu wariantach produktu (np. serek wiejski Piątnica: naturalny, lekki, bez laktozy, z dodatkami)
  wybierany jest najtypowszy — bez dopisków, chyba że je wpiszesz; w szkicu widać pełną nazwę z marką, a „Inny wariant” pokazuje pozostałe z kcal/100 g i zamienia jednym stuknięciem.
- **Waga sztuki**: domyślne wagi (jajko, banan, jabłko, ząbek czosnku…) pochodzą z pliku porcji USDA i są oznaczone jako domyślne; Twoja ręczna waga ma pierwszeństwo.

### Brakujące produkty i wyszukiwanie w internecie
- Kolejność szukania: **własne produkty → baza startowa (USDA) → zapisane wcześniej z internetu → Open Food Facts po nazwie → ręczne dodanie**. Pierwszy poziom z trafieniem kończy szukanie.
- Wyszukiwanie w internecie jest **wyłączone, dopóki go nie włączysz** (zapytam przy pierwszym użyciu; przełącznik w Ustawieniach, w czacie Kuchni i na ekranie Produkty). Do Open Food Facts idzie tylko nazwa produktu.
- Produkt z internetu zapisuje się jako **„do potwierdzenia”** (dane społeczności) i tak jest oznaczony w szkicu i w sumach, dopóki nie dotkniesz „Potwierdziłem z opakowaniem”. Twoich produktów to nie nadpisuje.
- Brakujące produkty w rozmowie są na jednej karcie: Szukaj w internecie / Skanuj / Dodaj ręcznie / Pomiń.
- **Baza startowa**: na ekranie Produkty „Importuj bazę startową (USDA)” pobiera publiczny plik USDA FoodData Central (ok. 6 MB) i dodaje ~70 podstawowych produktów z polskimi nazwami; liczby pochodzą z pliku USDA.

## Mikroelementy i normy (Dieta, Check-in)
- Śledzimy 15 składników: błonnik, sód, potas, magnez, cynk, selen, witamina D, omega-3, żelazo, wapń, fosfor, B12, C, E i foliany. Wartości pochodzą z produktów (źródło i pewność każdej wartości; ręczne > Open Food Facts > USDA > USDA z kategorii > szacunek AI).
- Jednostki z bazy startowej USDA (sprawdzone w pliku SR Legacy): **foliany w DFE** (nutrient 1190 „Folate, DFE”; wcześniej była suma „Folate, total”, która zaniżała produkty wzbogacane kwasem foliowym, np. ryż biały 231 zamiast 387 µg) — brak DFE w pliku = brak wartości, nie zgadywanie. **Witamina E**: plik ma tylko alfa-tokoferol (mg), bez α-TE, więc wartość jest przybliżona i tak oznaczona w UI. Po aktualizacji baza startowa jest importowana ponownie sama (wersja odświeżenia 2).
- Dieta → „Mikroelementy dziś”: suma dnia z jednego źródła (dziennik), % normy, „niekompletne” (któryś produkt nie ma tej wartości — suma i procent to dolna granica; brak danych nigdy nie jest liczony jako zero) i „!” (w sumie są szacunki AI lub katalogu offline).
- „Nisko od 3 dni”: średni % normy z 3 ostatnich PEŁNYCH dni poniżej 70% w każdym z nich (brak wpisów z któregoś dnia = brak flagi). Pokazuje też Check-in. To informacja o diecie, nie diagnoza.
- **Typ normy w UI:** przy każdym składniku z procentem widać typ normy źródła: **RDA** = zalecane spożycie (pokrywa zapotrzebowanie prawie wszystkich osób), **AI** = wystarczające spożycie (gdy źródło nie ma danych na RDA; błonnik, witamina D i E, potas).
- **Sód to tylko informacja:** źródło podaje dla dorosłych AI 1500 mg/dobę jako wartość wystarczającą — nie limit i nie cel (nadmiar sodu jest szkodliwy, a niskie spożycie rzadko oznacza niedobór). Dlatego sód jest pokazywany jako „X mg (AI 1500 mg)”, bez procentu, bez liczenia do „w normie” (mianownik to 13 składników, nie 14) i bez flagi „nisko od 3 dni”. Potas i pozostałe składniki bez zmian.
- **Źródło norm (główne):** *Normy żywienia dla populacji Polski*, NIZP PZH-PIB, **wydanie 2024** (wg opisu na stronie PZH; plik bez strony tytułowej), **tabele zbiorcze** (plik trzymany lokalnie jako `docs/normy-zywienia-2024.pdf`, poza repozytorium). Wartości RDA (zalecane spożycie) albo AI (wystarczające spożycie) dla dorosłych 19+ lat, osobno dla kobiet i mężczyzn:
  błonnik (AI) — tab. 21, s. 447; witamina D (AI) i witamina E (AI) — tab. 23, s. 449; witamina C (RDA) — tab. 24, s. 450; foliany (RDA) i B12 (RDA) — tab. 26, s. 452;
  wapń, fosfor, magnez, żelazo (RDA) — tab. 27, s. 453; cynk, selen (RDA) — tab. 28, s. 454; sód i potas (AI) — tab. 29, s. 455 (numeracja stron książki).
  Witamina D: źródło podaje µg, aplikacja liczy w IU (1 µg = 40 IU). Witamina E w mg równoważnika α-tokoferolu, foliany w µg równoważnika folianów (DFE).
- **Źródło awaryjne:** *Normy żywienia dla populacji Polski i ich zastosowanie*, red. M. Jarosz, E. Rychlik, K. Stoś, J. Charzewska, NIZP-PZH, Warszawa 2020 (Jarosz i in.; plik lokalny `docs/normy-zywienia.pdf`). Aplikacja bierze wartość z 2024, a gdy jej w 2024 brak (grupa składnik × płeć × wiek) — z 2020; każdy wpis ma wydanie, tabelę i stronę (`MicroNorm.citation`).
  Wydanie 2020: błonnik — tab. 5, s. 164; witamina D — tab. 2, s. 180; witamina E — tab. 3, s. 184; witamina C — tab. 5, s. 196; foliany — tab. 12, s. 229; B12 — tab. 13, s. 235; wapń, fosfor, magnez, żelazo — tab. 1, s. 277; cynk, selen — tab. 2, s. 289; sód i potas — tab. 1, s. 338.
  Obecnie wartości dla wszystkich 15 składników są w obu wydaniach identyczne (sprawdzone na obrazach stron), więc 2020 jest tylko zabezpieczeniem.
- Omega-3: źródło nie podaje normy na sumę omega-3 w mg (jest 250 mg DHA+EPA i ALA 0,5% energii), więc % normy nie jest pokazywany. Normy dla ciąży i karmienia piersią pominięto (aplikacja do nich nie służy); poniżej 19 lat brak norm.
- Normy są osobne dla kobiet i mężczyzn; bez wyboru płci (profil do uzupełnienia) % normy nie jest pokazywany.
- Po aktualizacji aplikacja sama odświeża bazę startową USDA (jeśli była zaimportowana; wymaga internetu, w razie braku ponawia przy następnym starcie), żeby produkty dostały nowe mikro.

## Moje dania i Moje przepisy (zakładki w Produktach)
- Produkty | Moje dania | Moje przepisy. Danie i przepis to to samo: przepis to danie z krokami (czas, porcje, notatki, tagi, ulubione). Wartości odżywcze zawsze liczy aplikacja ze składników z bazy produktów.
- Lista: szukaj (nazwa, tag, składnik), ulubione (gwiazdka), „Ostatnio użyte”, filtry „do 15/30/45 min” i „B ≥ 20/30/40 g na porcję”, sortowanie. Akcje: Dodaj porcję (do dziennika: porcje albo gramy, typ posiłku), Edytuj, Duplikuj, Usuń.
- Nowy przepis: (1) ręcznie — nazwa, składniki z wyszukiwarką produktów i gramaturą, kroki, porcje, czas, tagi; (2) w czacie Kuchni przycisk „Zapisz jako przepis” (dopisujesz kroki); (3) „Wklej tekst przepisu” — AI porządkuje tekst w składniki, kroki i czas (do AI idzie wklejony tekst), a składniki dopasowuje baza produktów; pozycje z szacunków AI lub z internetu są oznaczone „!”, brak ilości trzeba uzupełnić. Dostajesz szkic do poprawki — nic nie jest zapisane bez „Zapisz”. Linki i zrzuty ekranu dojdą później.
- Dania i przepisy ze składnikami z bazy są w eksporcie i imporcie „Bazy produktów” (import nie nadpisuje dań o tej samej nazwie).
- Dieta → „Mikroelementy dziś”: zwinięta lista z podsumowaniem i chipami wyróżnionych składników (domyślnie: kobieta — żelazo, wapń, foliany, wit. D; mężczyzna — cynk, magnez, potas, wit. D; zmiana w Ustawieniach). To ogólne zalecenia dla osób trenujących, nie wynik norm; nie wpływają na obliczenia ani plany.

### Przepis w Kuchni i tryb gotowania
- Na karcie przepisu (Produkty → Moje przepisy): **Gotuj** (tryb gotowania) i **Otwórz w Kuchni** (rozmowa powiązana z przepisem; gdy już są rozmowy o tym przepisie, wybierasz „Wznów ostatnią”, starszą albo „Nowa rozmowa”). Lista przepisów ma sekcję „Ostatnio otwierane”.
- W rozmowie widzisz składniki z gramaturami i kroki. Prośby o zmianę (porcje, podmiana, dodanie/usunięcie składnika, edycja kroku) są tylko **propozycjami**: pokazuję różnicę względem oryginału (składniki: stare vs nowe z różnicą kcal i makro liczoną przez aplikację; kroki: było → jest). Dopiero „Zapisz zmiany” (po dodatkowym potwierdzeniu) nadpisuje oryginał; „Zapisz jako nowy przepis (wariant)” zostawia oryginał bez zmian; „Odrzuć” cofa szkic.
- Tryb gotowania: duży tekst jednego kroku, Wstecz / Powtórz / Dalej, ekran nie wygasa, zmiana liczby porcji w locie (tylko widok), minutniki (podpowiedź z tekstu kroku, np. „15 minut”, albo 1/5/10/15 min) z powiadomieniem na ekranie blokady o neutralnej treści. Do działania w tle wymagana jest zgoda na powiadomienia; vivo może opóźniać alarmy, jeśli BioOS ma ograniczoną baterię (patrz instrukcja w Check-in).

## Przypomnienia

Niedziela 08:00: „Czas na pomiary — 3 minuty” (Check-in → przełącznik). Na telefonach vivo wykonaj kroki z karty „Instrukcja vivo”
(autostart, brak ograniczeń baterii, blokada w ostatnich aplikacjach). Przycisk **„Testowy alarm za 2 minuty”** sprawdza, czy alarm
naprawdę dochodzi na Twoim telefonie.

## AI i Twoje dane

- Klucze API wpisujesz Ty; są przechowywane lokalnie, w zaszyfrowanym magazynie telefonu. Nazwy modeli też wpisujesz Ty (Ustawienia).
- Co dokładnie jest wysyłane i kiedy — **Ustawienia / Trener AI → „Jakie dane idą do AI?”**. Dane do trenera zawsze najpierw oglądasz w podglądzie JSON.
- Zasady przetwarzania danych zależą od dostawcy (i planu). Przeczytaj warunki wybranego dostawcy, zanim wyślesz dane o zdrowiu.
- **Kalorie i makro od AI to szacunek, nie dane z tabel.** Wpisy z AI i z katalogu offline są oznaczone „do potwierdzenia” — potwierdź
  je albo popraw liczby (kod sprawdza też, czy kcal zgadzają się z makro). Nie ma jeszcze bazy wartości odżywczych (np. USDA) — patrz CLAUDE.md.

## Co może nie działać bez dłuższych danych

- Trend wagi i pierwszy sensowny raport: ok. 2 tygodnie wpisów wagi. Trend obwodów: pomiary w odstępie ok. 2 tygodni.
- Norma HRV: 3 dni pomiarów. Reguła deloadu (HRV + sen): ≥ 2 pomiary HRV w każdym z 3 tygodni i ≥ 3 wpisy snu w 7 dniach.
- Trend siły: min. 2 ćwiczenia z katalogu, każde z 2 sesjami w obu 4-tygodniowych oknach.
- Kroki: gdy aplikacja nie działała o północy, podział kroków między dni jest szacunkiem (oznaczony „~”).

## Fleksja polska (rozpoznawanie składników w przepisach)
Odmiany słów (mąka/mąki/mące, masło/masła/maśle, puder/pudru, jajko/jajek, drożdże/drożdży…) rozpoznaje zamknięty leksykon `app/src/main/assets/lexicon_pl.tsv` (forma → lemat), zbudowany offline skryptem `tools/build_lexicon.py` z **PoliMorf/Morfologik** (BSD 2-clause, © 2016 Marcin Miłkowski; oryginalna licencja w `app/src/main/assets/LEXICON_NOTICE.txt`), słownictwa z nazw produktów bazy PL, słownika USDA i własnej listy kulinarnej (`tools/lexicon/culinary_extra.txt`). Zrzut słownika: `tools/lexicon/Dump.java`.

## Dla programisty: budowa i testy

- Wymagania: JDK z Android Studio (obecnie 25), Android SDK 36, plik `local.properties` z `sdk.dir=...` (nie jest w repo).
- Budowa i testy: `./gradlew assembleDebug test --rerun-tasks`. NIE zmieniać wersji Gradle/AGP (patrz `CLAUDE.md`).
- Decyzje projektowe i stan prac: `CLAUDE.md` (decyzje 1–73), plan V2: `BioOS-V2-PLAN.md`.
- Klucze AI: wpisywane w ustawieniach aplikacji (BYOK), nigdy w repo ani w kodzie.
- Poza repozytorium (nie ma ich tu): nagrania i raporty spike'a głosowego, klucze, baza polskiej społeczności `off_pl.db`
  (budowana `tools/build_off_pl.py` z eksportu Open Food Facts), PDF-y norm żywienia (`docs/`).
- Testy BLE (Polar H9), mikrofon/VAD, alarmy i ustawienia vivo wymagają fizycznego telefonu (vivo X100 Ultra, Android 16).
- Dane źródłowe w assetach: USDA FoodData Central (domena publiczna), Matvaretabellen (CC BY 4.0), CIQUAL (CC BY 4.0) — pliki `*_NOTICE.txt`.
