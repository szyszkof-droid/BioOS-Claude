# GPT BioOS: propozycja „autopilota” treningu, cardio i diety (do decyzji, NIC nie wdrożono)

8 grudnia 2026. Podstawa: [przegląd z testami na vivo](PRZEGLAD_GPT_BIOOS_2026-12-08.md), `CLAUDE.md` (decyzje 1–93) i [ocena źródeł Fineli i Livsmedelsverket](ZRODLA_FINELI_I_LIVSMEDELSVERKET.md). Status: propozycja, wdrożenie dopiero po decyzji użytkownika.

## 0. Co rozumiem jako cel

Ty dostarczasz dane: serie, tętno z H9, w przyszłości dane z bieżni (prędkość, nachylenie, przewyższenie), wagę, obwody, jedzenie, sen. Aplikacja sama:

1. **ustala i zmienia plan** siły i cardio (dni, ćwiczenia, serie, ciężary, czas i intensywność cardio);
2. **pilnuje sylwetki** (waga i talia), żeby masa nie była „zalewaniem tłuszczem”;
3. **dobiera kalorie i makro do Twoich efektów**, a nie do schematu z internetu;
4. robi to **zgodnie z badaniami**, z jawnym „dlaczego” przy każdej zmianie i bez udawania lekarza.

Zasada nr 1 z `CLAUDE.md` zostaje: liczby i decyzje liczy kod (reguły z testami), AI tylko tłumaczy.

## 1. Stan obecny w skrócie

| Obszar | Co już się dostosowuje | Czego brakuje |
|---|---|---|
| Siła | Ciężar i powtórzenia (double progression), deload, +serie z korekty tygodniowej | Dobór dni, ćwiczeń i limitu serii na sesję. Plan nie reaguje na wyniki; „kolana” usuwają całą grupę |
| Cardio | Strefa 2 z porannego tętna (po kliknięciu) | Jakakolwiek pętla. Tempo, tętno i przewyższenie nie zmieniają niczego. Trzy różne „strefy 2” |
| Sylwetka | Reguły 1–9 tygodniowej korekty (waga, talia, biceps, klatka) | Tempo przyrostu w % masy ciała; sygnał sytości |
| Kalorie | Adaptacyjne TDEE z trendu wagi i spożycia po ok. 2–3 tygodniach | Start ze sztywnego wzoru (×1,35 + 300 kcal). Tryb bez pełnego logowania |
| Białko | Stałe 2,0 g/kg na masie | Zakres zamiast stałej liczby |

## 2. Architektura: „trener w kodzie”

```
DANE (Ty)                    WSKAŹNIKI (kod)                   DECYZJE (kod)                WYJAŚNIENIE (AI/tekst)
serie, RIR, ciężar      ->   trend wyników ćwiczenia/grupy ->  tygodniowy planer         -> raport niedzielny
H9: tętno, R-R          ->   tętno w strefie, HRR60, DFA-α1    dzienny korektor (opcja)  -> „dlaczego dziś tak”
bieżnia: v, nachylenie  ->   koszt O2 (ACSM), v@tętno, dryf -> progres cardio             -> co zmieniono, o ile
waga, talia, obwody     ->   % masy/tydz., talia/wzrost     -> kalorie i makro
jedzenie, sytość        ->   rzeczywiste TDEE               -> limity bezpieczeństwa
```

Każda decyzja ma:
- **regułę** w `domain/` z testem;
- **limit** (np. max 2 zmiany tygodniowo, max ±10% czasu cardio na tydzień);
- **powód z liczbami**;
- **przycisk „cofnij”**.

Tryb „autopilot” stosuje zmiany sam, ale tylko w ramach limitów. Brak danych oznacza: plan bez zmian i komunikat „za mało danych”.

## 3. Siła: co aplikacja ma robić sama

1. **Podział tygodnia według priorytetu, z minimum z badań.** Najwyższy priorytet siły daje co najmniej 3 dni siłowe przy 4+ dniach treningowych. Limit serii na grupę mięśniową na sesję (domyślnie ok. 8–10) i limit długości sesji ustawiany przez Ciebie, np. 60–75 min. Nadwyżka przechodzi na kolejny dzień, nie do jednej sesji.
   - Przy tej samej objętości tygodniowej rozłożenie jej na więcej dni nie kosztuje nic, bo częstotliwość ma znikomy wpływ (Pelland i in.).
   - Dziś dostajesz 2 dni po 42 serie.
2. **Objętość sterowana wynikami (autoregulacja).** Co tydzień dla każdej grupy:
   - wyniki rosną i nie ma objawów zmęczenia → +1–2 serie (do górnej granicy);
   - stoją 2 tygodnie → bez zmian;
   - spadają przy rosnącym RPE → −serie albo deload.
   - To rozwinięcie istniejącego `FatigueDetector` i `volume_adjustment`, nie nowy mechanizm.
3. **Wybór ćwiczeń z historii.** Ćwiczenie bez postępu przez 3 sesje jest wymieniane na zamiennik na początku następnego bloku, nie w środku. „Kolana” (i inne ograniczenia) oznaczają **wariant przyjazny stawowi** (np. suwnica z ograniczonym zakresem, przysiad do wysokiej ławki, hip-thrust) z informacją, a nie usunięcie grupy. Bez diagnozy, zgodnie z zakazami.
4. **RIR bez domyślnej wartości.** Ty wybierasz RIR. Domyślne „2” przy każdej serii robi z progresji fikcję.
   - RIR szacujemy trafniej blisko upadku i przy niższych powtórzeniach (Zourdos i in.).
   - Aplikacja może porównać deklarowany RIR z wynikiem kolejnej serii i podpowiedzieć „to był raczej RIR 1”.
5. **Blok liczony od pierwszego treningu, nie od pierwszego otwarcia.** Restart po ≥ 14 dniach przerwy, rotacja dni tylko po wykonaniu ćwiczeń z planu.
6. **Dzienny korektor (opcja do włączenia).** Przy złym śnie i gotowości: −20% serii albo zamiana na spokojne cardio. Domyślnie wyłączony, bo przewaga treningu sterowanego HRV jest w badaniach mała albo nieistotna. Decyzja 22 to uwzględnia.

## 4. Cardio: pętla, która faktycznie się uczy

**Dane:**
- **H9:** tętno i R-R.
- **Bieżnia na siłowni (Bluetooth FTMS):** prędkość (0,01 km/h), nachylenie (0,1%), przewyższenie, dystans.
  - Charakterystyka „Treadmill Data” FTMS nie niesie bieżącego tętna, więc tętno weźmiemy z H9.
  - Najpierw trzeba sprawdzić, czy konkretna bieżnia na Twojej siłowni nadaje FTMS (część maszyn ma tylko ANT+ albo własny system producenta).
- **GPS** w terenie.

**Wskaźniki liczone kodem:**
- **Koszt tlenowy z prędkości i nachylenia** (równania metaboliczne ACSM dla chodu i biegu). Bieżnia przestaje być „tylko prędkością”: 5 km/h pod górę 8% i 9 km/h po płaskim dają porównywalną liczbę.
- **Wydolność przy stałym tętnie:** „jaka prędkość i nachylenie przy 130 bpm” albo koszt O2 na uderzenie serca. Trend tygodniowy to Twój główny wskaźnik postępu.
- **Dryf tętna (Pa:HR):** pierwsza połowa sesji kontra druga. Progi 5% / 10% pochodzą z praktyki trenerskiej, nie z walidacji, dlatego służą jako **propozycja**, nie wyrok.
- **Spadek tętna 60 s po wysiłku** (HRR60): trend.
- **Próg tlenowy z H9 (DFA-α1 z R-R, wartość 0,75 ≈ VT1):** do zaplanowania. Badania pokazują dobrą zgodność z wymianą gazową, także dla pasa piersiowego, ale tylko w stanie niezmęczonym i przy czystym zapisie R-R. Dla H9 trzeba to sprawdzić osobnym testem, bo walidacje robiono głównie na innych pasach. Wynik oznaczony „estymacja”.

**Decyzje:**
1. **Strefa 2 jest jedna.** Z progu (DFA-α1 albo test), a gdy go brak, z Karvonena 50–62% HRR z tętna spoczynkowego z H9. Zawsze z „testem mowy” jako kontrolą. Stały % HRR różni się bardzo między osobami, a autorzy zalecają próg indywidualny (Meixner 2025).
2. **Progres czasu:** po 2–3 sesjach z dryfem < 5% i stabilną gotowością → +10% czasu sesji, aż do celu tygodniowego (120–150 min wg priorytetu). Dryf > 10% albo gorsza gotowość → bez zmian.
3. **Progres na bieżni:** aplikacja **sama podaje prędkość i nachylenie** na następną sesję, z ostatnich sesji (zależność tętno ↔ koszt O2), tak żeby trafić w strefę. Gdy przy tym samym tętnie idziesz szybciej, podnosi prędkość albo nachylenie.
4. **Interwały (priorytet > 0):** 4×4 min w 85–95% HRmax (protokół norweski), progres prędkością lub nachyleniem. Nigdy w 24 h przed ciężkim dniem nóg.
5. **Siła i cardio razem:** strefa 2 po treningu siłowym albo w inny dzień. Wg meta-analizy Schumann 2022 trening łączony nie hamuje masy ani siły maksymalnej, osłabia natomiast siłę eksplozywną, zwłaszcza w tej samej sesji. Ciężkie nogi i bieg mocniej się kłócą niż rower.
6. **Bezpieczeństwo:** tętno ponad HRmax albo nagłe skoki R-R oznaczają komunikat informacyjny i propozycję przerwania. Bez diagnozowania, zgodnie z zakazami.

## 5. Sylwetka, kalorie i makro: „do Twoich efektów”

**Pętla tygodniowa** (rozbudowa istniejących `AdaptiveCalories` i `WeeklyCorrection`):

1. **Cel tempa w % masy ciała, nie w kg:**
   - masa: +0,25–0,5% tygodniowo (dla 80 kg to 0,2–0,4 kg); początkujący bliżej górnej granicy, zaawansowani dolnej (Iraki i in. 2019);
   - redukcja: −0,5–1% tygodniowo.
2. **Strażnik talii:** waga rośnie, talia rośnie szybciej niż przewiduje przyrost mięśni, obwody ramion i klatki stoją → obniżenie naddatku. Te reguły 2 i 4 już istnieją. Dodatkowo stosunek talia/wzrost jako sygnał ostrzegawczy.
3. **Kalorie z rzeczywistości:** średnia zjedzonych kcal minus zmiana masy × 7700 kcal/kg, czyli istniejące adaptacyjne TDEE. Start nie z „×1,35 + 300”, tylko z ostrożnego wzoru i pierwszej korekty po 14 dniach. Zmiana max raz w tygodniu, o 100–200 kcal.
4. **Białko: zakres 1,6–2,0 g/kg zamiast stałego 2,0.** Korzyść z białka wypłaszcza się ok. 1,6 g/kg, z górną granicą przedziału ok. 2,2 g/kg (Morton i in. 2018). 200 g przy 80 kg to 2,5 g/kg: nie szkodzi, ale zapycha i zabiera miejsce węglowodanom, czyli Twoje „chodzisz przejedzony”. Tłuszcz 0,6–1,0 g/kg, reszta to węglowodany.
5. **Sygnał sytości (1–5, jeden dotyk rano).** Przy stałym przejedzeniu i dobrym tempie przyrostu aplikacja nie dokłada kalorii. Proponuje rozłożenie na więcej posiłków albo bardziej kaloryczne, mniej objętościowe produkty. To reguła komfortu w granicach celu, nie metoda z badań.

**Dwa tryby, bo ma być „na maxa prosto”:**
- **Dokładny** (jak dziś): logujesz jedzenie, a aplikacja liczy rzeczywiste TDEE.
- **Prosty (nowy):** codziennie tylko waga, co tydzień talia, jedzenie bez liczenia albo z listy stałych posiłków. Korekta jest wtedy **konkretna i jedzeniowa**: „waga +0,6 kg/tydz. i talia +0,8 cm → od jutra bez jednej kromki do kolacji (≈ −150 kcal)”. Do sterowania wystarczy trend wagi i talii; dokładne liczenie przyspiesza tylko start.

## 6. Baza produktów: dlaczego język „przeskakuje” i co proponuję

**Przyczyna:** baza startowa to USDA SR Legacy (7793 pozycji) z oryginalnymi angielskimi opisami, pokazywanymi wprost w przepisach, wyborze produktu i szkicu. Polski słownik (455 pozycji) służy do dopasowania, a nie do wyświetlania.

**Propozycja „mało, ale prawdziwie”:**

1. **Polska baza podstawowa (ok. 400–600 produktów ogólnych):** mąki, kasze, mleko, twarogi, mięsa, warzywa, owoce, oleje i smalec, przyprawy. Każdy produkt ma:
   - polską nazwę;
   - **jedno sprawdzone źródło liczb** (USDA, Fineli, CIQUAL albo Matvaretabellen; kontrola kcal ≈ 4B + 9T + 4W);
   - polskie miary (łyżka, szklanka, sztuka);
   - źródło widoczne małym drukiem.
   - Angielska nazwa tylko w „źródło: …”. To pokrywa zdecydowaną większość domowego gotowania.
   - **Kandydaci na nowe źródła liczb** (szczegóły w [ocenie źródeł](ZRODLA_FINELI_I_LIVSMEDELSVERKET.md)):
     - **Livsmedelsverket** (Szwecja): CC BY 4.0, publiczne API, 2606 pozycji z kodami EuroFIR i nazwami angielskimi, analizy z 2025–2026. Dostępne od razu. Ma smalec (884 kcal), kasze, mąki, zsiadłe mleko.
     - **Fineli** (Finlandia, THL): CC BY 4.0 wg katalogu otwartych danych. Strona blokuje automatyczne pobieranie (Cloudflare), więc paczkę trzeba pobrać ręcznie w przeglądarce. Najpewniej ma jednostki porcji (łyżka, łyżeczka, dl, sztuka), co jest przydatne dla polskich miar; do sprawdzenia po pobraniu.
2. **Produkty z marką:** jak dziś, Open Food Facts PL v3 + skaner kodu + zdjęcie etykiety. To jedyne „prawdziwe” dane dla konkretnego produktu.
3. **Twoje produkty i dania na pierwszym miejscu w wynikach.** Po kilku tygodniach to one pokrywają większość dziennika.
4. **Surowy USDA ukryty w zwykłym wyszukiwaniu,** dostępny tylko jako źródło liczb dla bazy podstawowej i w „szukaj dalej”.
5. **Polskie tabele (NIZP PZH / IŻŻ)** byłyby najlepsze, ale nie są otwarte. Tylko jeśli zdobędziesz legalny plik (decyzja 61: odłożone).

**Szybka poprawka przed tym wszystkim:** wyświetlać nazwę z polskiego słownika, gdy pozycja ma polski alias. To usuwa większość angielskich nazw bez zmiany danych.

## 7. Kolejność prac (każdy krok z testami, potem próba na vivo; start dopiero po Twoim sygnale)

| Faza | Zakres | Po co |
|---|---|---|
| 0. Fundament | Błędy z raportu: jedna strefa 2 (C1), rotacja (C5), start bloku (C6), limit serii i 3 dni siły (C2), „kolana” jako warianty (C3), smalec i szacunek AI (C7–C8), Wstecz (C9) | Bez tego autopilot liczyłby na złych danych |
| 1. Wskaźniki | Podsumowanie sesji cardio (śr. tętno, tempo, czas w strefie, dryf, HRR60), trend wyników na grupę, tempo przyrostu w % masy | Dane, z których korzystają decyzje |
| 2. Autopilot tygodniowy | Objętość i ćwiczenia z wyników, progres czasu cardio, białko 1,6–2,0 g/kg, tryb prosty diety | „Myśli za Ciebie” w granicach limitów |
| 3. Bieżnia | Spike na Twojej maszynie (FTMS czy ANT+), zapis prędkości, nachylenia, przewyższenia + H9, koszt O2 (ACSM), zalecenia prędkości i nachylenia | Precyzyjne cardio na siłowni |
| 4. Próg z H9 | DFA-α1 z R-R podczas spokojnego cardio, porównanie z testem mowy; „estymacja” | Indywidualna strefa 2 |
| 5. Baza PL | Polskie nazwy z aliasów (szybko), potem baza podstawowa 400–600 pozycji | Polski język, mniej wieloznaczności |

**Czego aplikacja nie będzie robić:** diagnozować, obiecywać efektów zdrowotnych ani zmieniać planu bez danych. Przy objawach (ból w klatce, zawroty, ból stawu) ma przerwać i odesłać do lekarza lub fizjoterapeuty.

## 8. Źródła (sprawdzone w wyszukiwarce 8.12.2026, wg abstraktów)

- Rogers i in. 2021, DFA-α1 a VT1: https://www.frontiersin.org/articles/10.3389/fphys.2020.596567/full · walidacja pasa piersiowego (2025): https://pubmed.ncbi.nlm.nih.gov/37916488/
- Meixner i in. 2025, zmienność stref 2: https://pubmed.ncbi.nlm.nih.gov/40225831/
- Schumann i in. 2022, trening łączony: https://pubmed.ncbi.nlm.nih.gov/34757594/
- Trening sterowany HRV, meta-analiza: https://www.ncbi.nlm.nih.gov/pmc/articles/PMC8507742/
- Pelland i in., objętość i częstotliwość (preprint): https://sportrxiv.org/index.php/server/preprint/view/460
- Zourdos i in., skala RIR i jej trafność: https://pubmed.ncbi.nlm.nih.gov/28301439/ · https://pubmed.ncbi.nlm.nih.gov/30747900/
- Iraki i in. 2019, żywienie poza sezonem (tempo przyrostu, makro): https://pmc.ncbi.nlm.nih.gov/articles/PMC6680710/
- Tanaka 2001 i Nes 2013 (HRmax): https://pubmed.ncbi.nlm.nih.gov/11153730/ · https://pubmed.ncbi.nlm.nih.gov/22376273/
- Bluetooth FTMS (specyfikacja): https://files.bluetooth.com/download/ftms_v1-0-1
- Fineli, licencja CC BY 4.0 (strona Uniwersytetu Helsińskiego): https://www.helsinki.fi/en/infrastructures/climate-smart-food-and-nutrition/services/food-consumption-and-nutrient-intake
- Podawane z wiedzy, bez sprawdzania w tej sesji: Morton i in. 2018 (białko, meta-analiza, Br J Sports Med), równania metaboliczne ACSM (chód i bieg), Helgerud i in. 2007 (interwały 4×4).
