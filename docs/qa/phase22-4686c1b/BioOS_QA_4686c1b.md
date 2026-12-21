# GPT BioOS · Audyt QA po etapie 22

21 grudnia 2026 · [szyszkof-droid/BioOS-Claude · main · 4686c1bafd295fc45028bb39585e6df2677dd223](https://github.com/szyszkof-droid/BioOS-Claude/commit/4686c1bafd295fc45028bb39585e6df2677dd223)

## 1. Podsumowanie ogólne

**120 scenariuszy · 63 PASS · 29 RYZYKO · 28 BUG · 22 różne błędy · 7 P0**

### Co działa dobrze

Przy typowej sesji treningowej aplikacja odróżnia doświadczenie, pomija lekkie rozgrzewki i przywraca bazę po jednym słabszym dniu. Poprawnie rozpoznaje zwykłe dołożenie ciężaru. Check-in uwzględnia rosnącą klatkę i udo. W Kuchni można lokalnie poprawić ilość, zamienić produkt i usunąć cebulę. Nawigacja po 18 krokach i równoległe odliczanie działają w symulacji.

### Co blokowałbym przed wydaniem

Siedem błędów P0 może zmienić cel, ilość, temperaturę albo czas bez odpowiedniego ostrzeżenia. Najpierw zabezpieczyłbym przyjmowanie korekt po zmianie profilu, polskie wartości dziesiętne, przypisanie gramów do produktów i interpretację jednostek gotowania. Są to priorytety QA na podstawie skutku i możliwości wykrycia przez użytkownika.

### Jak czytać liczby

120 wierszy to dobrane, często skrajne przypadki. 28 wierszy BUG prowadzi do 22 różnych problemów. Jedna przyczyna może dotyczyć kilku wypowiedzi. Wyniki nie opisują odsetka awarii u rzeczywistych użytkowników. Część scenariuszy obejmuje kilka wariantów kontrolnych.

| Obszar | Łącznie | PASS | RYZYKO | BUG |
| --- | --- | --- | --- | --- |
| Trening siłowy | 20 | 13 | 5 | 2 |
| Kalorie i Check-in | 24 | 14 | 6 | 4 |
| Kuchnia | 22 | 11 | 5 | 6 |
| Import i przepisy | 23 | 12 | 4 | 7 |
| Gotowanie | 14 | 8 | 2 | 4 |
| Dziennik Diety | 17 | 5 | 7 | 5 |
| Łącznie | 120 | 63 | 29 | 28 |

### Weryfikacja i ograniczenia

**Wersja i zakres**  
Audyt z 21 grudnia 2026 r. obejmuje main po scaleniu etapu 22 z 20 grudnia. Kod, pliki danych i testy pobrano z tego samego commitu. Wszystkie odsyłacze wskazują tę wersję. Nie zmieniano repozytorium.

**Uruchomienie**  
JDK 21, Kotlin 2.0.21, JVM 17, JUnit 4.13.2, coroutines 1.9.0. Wybrane źródła skompilowano poza Gradle. BuildConfig.BUILD_TYPE ustawiano na gpt lub kontrolnie debug. Skrypt pomija adaptery Room i HTTP, adnotacje Androida oraz kod interfejsu. Wydziela czysty model formularza i magazyn szkicu. Zastępuje m.in. logowanie i nieużywaną warstwę cyklu.

**Granice dowodu**  
Nie było SDK Androida ani emulatora. Nie uruchomiono APK, ekranów Compose, pełnego Room, alarmów systemowych, mikrofonu, STT ani TTS. Testy mowy zaczynają się od tekstu. Model i pobranie HTML zastąpiono ustalonymi odpowiedziami. Oceniono decyzje i walidację, bez pomiaru jakości zewnętrznego modelu lub rzeczywistej strony. Wiersze UI wskazują odczyt kodu ekranu.

**Dane produktów**  
Mała baza ma kontrolowane aliasy, masy i gęstości. Dodatkowo zbudowano indeks 11 189 produktów z plików projektu, w tym 7793 rekordy USDA przed filtrowaniem, 4408 Matvare/Ciqual i 453 pozycje słownika. Wykorzystano też leksykon PL i typical_off. To różne zbiory o częściowo innym zakresie. Nie wczytano prywatnej historii, pełnego sklepowego OFF PL ani lokalnych preferencji. Dopasowanie produktu może zależeć od telefonu.

**Dane treningowe**  
Próby progresji używają zakresu 8–12 i kroku 2,5 kg, aby odtworzyć podany przykład. Katalog ma domyślnie 6–12 dla ruchów złożonych i 8–15 dla izolowanych. Trend i detektor badano na bench_bb, bench_db oraz incline_db. RIR to zapas powtórzeń, RPE = 10 − RIR. e1RM to szacowany maksymalny ciężar jednego powtórzenia.

**Dane kaloryczne**  
W C01–C09 porównano funkcje na kontrolowanych sygnałach. Profil bazowy to mężczyzna, 38 lat, 196 cm, 80 kg. W C01 stan 3050 zmieniono 9 dni wcześniej, 14 dni spożycia po 2250, 21 dni wagi i osobno podane obwody. W Check-inie założono spełniony próg białka. Próby usług C10–C14 korzystają z profilu testowego 30 lat, 180 cm, 80 kg i symulowanego kalendarza. TDEE to szacowane całkowite dzienne zapotrzebowanie. Korekta względem TDEE i faktyczna zmiana celu dnia to różne liczby.

**Wyniki testów repozytorium**  
W obu przebiegach wspólna grupa przeszła 379/379. Przy ustawieniu gpt druga grupa dała 235/259, a po kompilacji od zera 234/259. W sumie 614/638 i 613/638. Po kontrolnej kompilacji z debug druga grupa przeszła 259/259. Pełnego zestawu Android i Gradle nie uruchamiano.

**Skąd różnica**  
Powtarzalne niepowodzenia dotyczą KitchenBrainTest (11), OfflineModeTest (5), RecipeProposalTest (6) i VoiceKitchenTest (2). Przykładowo send bez askAi w gpt przechodzi drogą produktu, a część testów oczekuje odpowiedzi modelu. Po ponownej kompilacji doszedł test zajętego asystenta. W trzech osobnych powtórkach tej klasy dodatkowego niepowodzenia nie było. Te wyniki nie są liczbą błędów użytkowych.

**Moje sprawdzenia**  
8 prób integracyjnych JUnit z atrapami zakończyło się i zwróciło dane do oceny. Osobny pakiet 27 testów akceptacyjnych obejmuje wszystkie 22 problemy. Dwie kontrole pozytywne przeszły. 25 asercji oczekiwanego zachowania nie przeszło na tej wersji, w tym 3 warianty B18 i 2 warianty B12. Każdy identyfikator B01–B22 można wyszukać w logu red.txt. Tych liczb nie dodano do wyników repozytorium.

## 2. Tabela scenariuszy

PASS oznacza zgodność w podanym zakresie. RYZYKO oznacza zależność od danych, celowe ograniczenie, niespójny UX albo potrzebę decyzji produktowej. BUG oznacza powtarzalną błędną transformację danych lub naruszenie reguły. Podpowiedź w edytorze można poprawić przed zapisem.

A — qa1, trening i korekta. S — intres, usługi i kontrolery. F — food, dyktowanie, przepisy i gotowanie. Z — assets, indeks plików projektu i formularz. J — red, dodatkowe asercje. R — oryginalny test. UI — odczyt kodu ekranu. Oznaczenia po literze wskazują wiersz lub frazę w logu z paczki. Identyfikatory w logach mają odrębną numerację.

### Trening siłowy

Próg przemęczenia to minimum 3 porównywalne ćwiczenia, minimum 2 sesje na ćwiczenie w każdym z dwóch okien 14 dni, wzrost RPE o co najmniej 0,7 i spadek najlepszego e1RM o ponad 3%. Potrzebne są co najmniej 2 objawowe ćwiczenia i przynajmniej połowa porównywanych. Trend ogólny używa dwóch okien 28 dni. Check-in analizuje sen i HRV osobno.  
[Exercise.kt · L68](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Exercise.kt#L68) · [Volume.kt · L197](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L197) · [TrainingService.kt · L201](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/strength/TrainingService.kt#L201) · [StrengthTrend.kt · L61](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L61) · [WeeklyCorrection.kt · L60](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L60)

| Obszar | Scenariusz | Status | Krótki wynik | Dowód i kod |
| --- | --- | --- | --- | --- |
| Trening | **T01** · Początkujący, 3 serie 60 kg × 15, RIR 4 | **PASS** | Podwójny krok. Następny cel 65 × 8. | A T01 · [Progression.kt · L152](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L152) |
| Trening | **T02** · Średniozaawansowany, ten sam wynik | **PASS** | Jeden krok. Następny cel 62,5 × 8. | A T02 · [Progression.kt · L152](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L152) |
| Trening | **T03** · 20 × 4 RIR 5 i 55 × 5 RIR 4 przed dwiema 60 × 12 | **PASS** | Obie rozgrzewki odrzucone, również ta powyżej 90% ciężaru. ADD_LOAD 62,5 × 8. | A T03 · [Progression.kt · L104](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L104) |
| Trening | **T04** · Przerwanie treningu po samych rozgrzewkach | **RYZYKO** | Po odrzuceniu wszystkich serii wraca cały zestaw. HOLD_FAILED 55 × 8 może zaniżyć bazę. | A T09 · [Progression.kt · L104](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L104) |
| Trening | **T05** · 60 × 12 → „czuję się słabiej” → 54 × 10 RIR 3 | **PASS** | Kolejny trening 60 × 12. Progresja czeka na pełną sesję. | A T04 · [Progression.kt · L130](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L130) · [StrengthModule.kt · L208](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/modules/strength/StrengthModule.kt#L208) |
| Trening | **T06** · Deload bez zmiany ciężaru, 60 × 12 → 60 × 8 RIR 3 | **PASS** | Powrót do 60 × 12. Flaga deload w samej decyzji zwraca DELOAD. | A T05/T08 · [Progression.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L117) |
| Trening | **T07** · Dwie celowo lekkie sesje po 54 × 10 RIR 3 | **RYZYKO** | Druga staje się bazą. Następny cel 54 × 11. Brakuje jawnego oznaczenia intencji. | A T06 · [Progression.kt · L130](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L130) |
| Trening | **T08** · Słabsza sesja 54 × 10, ale ostatnia seria RIR 1 | **PASS** | Wysoki wysiłek wyklucza automatyczny powrót. HOLD 54 × 10. | A T07 · [Progression.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L117) |
| Trening | **T09** · 60 × 12 → 62,5 × 8 na trzech ćwiczeniach | **PASS** | Surowe e1RM 84,0 → 79,17 kg, skorygowana zmiana 0%. PROGRESSING dla pary, zmęczenie 0/3. | A T11/T14/T14b · [StrengthTrend.kt · L56](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L56) · [Volume.kt · L197](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L197) |
| Trening | **T10** · Trzy sesje 60 × 12, potem udane 62,5 × 8 | **BUG** | B01. Mimo 0% trendu status STAGNANT, licznik 3 i sugestia podmiany lub deloadu. | A T12 · [StrengthTrend.kt · L85](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L85) · [Progression.kt · L231](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L231) |
| Trening | **T11** · Przed 62,5 × 8 dodaję 57 × 4 RIR 4 | **PASS** | Przy tej lżejszej rozgrzewce detektor nadal pokazuje 0/3. | A T15 · [Volume.kt · L223](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L223) |
| Trening | **T12** · Na każdym z 3 ćwiczeń dokładam przed trzema 62,5 × 8 jedną 62,5 × 4 RIR 4 | **BUG** | B02. Tylko ta seria zmienia zmęczenie z 0/3 na 3/3. To ten sam ciężar co roboczy. | A T15c · [Volume.kt · L223](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L223) · [Progression.kt · L104](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L104) |
| Trening | **T13** · Pojedynczy lżejszy dzień 54 × 10 po 60 × 12 | **RYZYKO** | Progresja chroni bazę, trend ćwiczenia pokazuje REGRESSING i −14,3%. | A T04/T13 · [StrengthTrend.kt · L85](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L85) |
| Trening | **T14** · Realny spadek na 3 ćwiczeniach, 60 × 12 RIR 3 → 9, 8, 7 RIR 1 | **PASS** | Zmęczenie 3/3. Sygnał w 4. tygodniu bloku uruchamia deload ok. 45% objętości. W oknie 28 dni pozostał wcześniejszy rekord, więc trend 0%. | A T10-decline/T16 · [Volume.kt · L197](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L197) · [Volume.kt · L103](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L103) · [StrengthTrend.kt · L61](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L61) |
| Trening | **T15** · Tygodniowe HRV 50 → 45 → 40, sen 5,5 h i dieta 1/7 | **PASS** | Oddzielna reguła R0 wygrywa z pozostałymi. Check-in proponuje deload. | A T21 · [WeeklyCorrection.kt · L60](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L60) |
| Trening | **T16** · Po zwiększeniu ciężaru do 62,5 kg tylko 5, 4, 3 powtórzenia | **PASS** | Wynik poniżej zakresu. Ochrona ADD_LOAD nie maskuje problemu, 3/3. | A T10-below · [Volume.kt · L197](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L197) |
| Trening | **T17** · 21 dni choroby po udanej sesji 60 × 12 | **RYZYKO** | Sama przerwa nie koryguje obciążenia. Cel 62,5 × 8, kalendarz bloku pokazuje tydzień 4 z 5. | A T16/T17 · [TrainingService.kt · L241](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/strength/TrainingService.kt#L241) · [Progression.kt · L97](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L97) · [Volume.kt · L103](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L103) |
| Trening | **T18** · Ponowne wygenerowanie po zmianie siłowni na hantle, potem dom | **PASS** | Hantle dopuszczają także HOME. Plan HOME używa tylko HOME. Sprawdzono nowy plan, bez automatycznej migracji starego. | A T18 · [PlanGenerator.kt · L89](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/PlanGenerator.kt#L89) · [TrainingService.kt · L136](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/strength/TrainingService.kt#L136) |
| Trening | **T19** · Plan zawiera nieznane ID albo brak dnia 66 | **RYZYKO** | Z 8 pozycji zostaje 7, nieznany dzień daje pustą listę. Bez awarii, ale brak wyjaśnienia w wyniku funkcji. | A T18b · [PlanGenerator.kt · L239](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/PlanGenerator.kt#L239) |
| Trening | **T20** · Klatka +1,6 cm w 4 tygodnie, biceps 0. Plan ograniczony do klatki i pleców | **PASS** | Brak dodatkowych serii bicepsa. Po włączeniu grupy do oceny reguła R5 dodaje 3 serie. | A T19/T20 · [WeeklyCorrection.kt · L244](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L244) · [CheckInService.kt · L125](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L125) |

### Kalorie i Check-in

W C15–C16 symulowano odczyty wagi, bez przypisywania im fizjologicznej przyczyny. Dla kontroli użyto stałych 80 kg i tych samych obwodów. Sprawdzano reguły programu, bez oceny medycznej ich progów.  
[SignalsBuilder.kt · L33](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L33) · [AdaptiveCalories.kt · L110](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L110) · [CheckInService.kt · L100](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L100)

| Obszar | Scenariusz | Status | Krótki wynik | Dowód i kod |
| --- | --- | --- | --- | --- |
| Check-in | **C01** · Masa, spożycie 2250 przy celu 3050, 80 → 79,9 kg, talia −0,6 cm, mięśnie w górę | **RYZYKO** | Adaptacja szacuje TDEE 2372 i ustawia 2800. Osobno Check-in uznaje rekompozycję za IDEAL i nie podnosi kalorii. Nie ma wspólnej oceny przyczyny niedojadania. | A D01/D02 · [AdaptiveCalories.kt · L123](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L123) · [WeeklyCorrection.kt · L172](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L172) |
| Check-in | **C02** · Waga stoi, talia −0,6, biceps 0, klatka +0,5 i udo +0,4 cm | **PASS** | IDEAL, rekompozycja bez zmiany. Wystarczają inne rosnące obwody. | A D03 · [WeeklyCorrection.kt · L172](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L172) |
| Check-in | **C03** · +0,4 kg/tydz., talia +0,8 cm, biceps 0, klatka i udo po +0,6 cm | **PASS** | NO_CHANGE. Brak automatycznego cięcia za sam biceps. | A D04 · [WeeklyCorrection.kt · L172](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L172) |
| Check-in | **C04** · Jak wyżej, lecz wszystkie obwody mięśni stoją | **PASS** | R4 sprowadza nadwyżkę do zera. | A D05 · [WeeklyCorrection.kt · L172](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L172) |
| Check-in | **C05** · +0,7 kg/tydz., talia +1,2 cm i jednoczesny wzrost mięśni | **PASS** | R2 zmniejsza nadwyżkę o 150 kcal. W tym wariancie szybki wzrost ma pierwszeństwo. | A D06 · [WeeklyCorrection.kt · L172](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L172) |
| Check-in | **C06** · Stagnacja, realizacja celu białka 4/7, trening 3/3 | **PASS** | Zmiana kalorii odłożona, zostaje +2 serie bicepsa. Filtry działają osobno. | A D07 · [WeeklyCorrection.kt · L60](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L60) |
| Check-in | **C07** · Ta sama stagnacja, białko 7/7, trening tylko 1/3 | **PASS** | Brak dodatkowych serii, nadwyżka +75 do pułapu +350. | A D08 · [WeeklyCorrection.kt · L60](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L60) · [WeeklyCorrection.kt · L407](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L407) |
| Check-in | **C08** · 132 g białka dziennie przy 80 kg, czyli 1,65 g/kg | **PASS** | MASS 7/7, CUT 0/7, MAINTAIN 7/7. Cele 160, 176 i 144 g. Progi zaliczenia 80%, 85%, 85%. | A D12 · [CheckInService.kt · L219](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L219) · [SignalsBuilder.kt · L66](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L66) |
| Check-in | **C09** · MASS → CUT → MAINTAIN przy tych samych danych, bez ręcznego nadpisania | **PASS** | 2800 → 2550 → 2372 kcal. Zmiana celu otwiera ponowną ocenę. Nadal działa limit kroku. | A D13 · [AdaptiveCalories.kt · L206](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L206) · [SaveProfileAction.kt · L26](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/profile/SaveProfileAction.kt#L26) |
| Check-in | **C10** · Rano refresh, potem raport i akceptacja tego dnia przy spożyciu 3200 | **PASS** | Sam podgląd nie zapisuje celu. Naddatek +275 → +125, cel spada od razu o 150 kcal. | R 298–317 · [CheckInServiceTest.kt · L298](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/test/java/com/bioos/data/checkin/CheckInServiceTest.kt#L298) · [CalorieTargetService.kt · L87](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/nutrition/CalorieTargetService.kt#L87) |
| Check-in | **C11** · Raport z dnia zmiany akceptuję nazajutrz | **PASS** | Akceptacja skuteczna, data stanu przypada na dzień akceptacji. Osobny nowy raport po wczorajszej zmianie silnika odkłada korektę. | R 319–335, S previous day · [CheckInServiceTest.kt · L319](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/test/java/com/bioos/data/checkin/CheckInServiceTest.kt#L319) · [CheckInService.kt · L207](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L207) |
| Check-in | **C12** · 14 dni po 4100 kcal, +0,6 kg/tydz., akceptuję −150 w dniu raportu lub następnego dnia | **RYZYKO** | 2703 → rano 2953 → po akceptacji 3203. Naddatek poprawnie spada, lecz TDEE 3336 daje drugi krok +250. Przy akceptacji dziś to łącznie +500 jednego dnia. | S double · [CalorieTargetService.kt · L89](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/nutrition/CalorieTargetService.kt#L89) · [AdaptiveCalories.kt · L218](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L218) |
| Check-in | **C13** · Po raporcie MASS zapisuję profil CUT i akceptuję starą sugestię | **BUG** | B03. Do redukcji wraca +125 względem TDEE. Cel po zmianie profilu 2551 → 2651 kcal. | S goal · [CheckInService.kt · L169](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L169) · [SaveProfileAction.kt · L26](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/profile/SaveProfileAction.kt#L26) |
| Check-in | **C14** · W trybie FORMULA akceptuję korektę w niedzielę i kolejną w poniedziałek | **BUG** | B04. Obie zastosowane. Naddatek +300 → +150 → +100 mimo reguły 7 dni. | S first/again formula · [CheckInService.kt · L207](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L207) · [CalorieTargetService.kt · L62](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/nutrition/CalorieTargetService.kt#L62) |
| Check-in | **C15** · Ostatni dzień +2 kg, talia +0,8 cm i brak wzrostu mięśni | **RYZYKO** | Silnik odrzuca 1 skok, cel 2548 jak bez skoku. Check-in +0,29 kg/tydz., R4 zamiast braku zmian. | A D09 n=1 · [AdaptiveCalories.kt · L110](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L110) · [SignalsBuilder.kt · L25](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L25) |
| Check-in | **C16** · Dwa ostatnie dni po +2 kg, reszta jak wyżej | **RYZYKO** | Silnik odrzuca 2 skoki, 2548 kcal. Check-in +0,57 kg/tydz. i R4. Przy 3 dniach filtr odrzuca 2, cel 2534. | A D09 n=2/3 · [AdaptiveCalories.kt · L110](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L110) · [SignalsBuilder.kt · L25](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L25) |
| Check-in | **C17** · Talia 85 → 86 cm po 9, 10, 14 i 21 dniach | **PASS** | 9 dni daje brak sygnału, pozostałe odstępy po +1,0 cm. | A D10 · [SignalsBuilder.kt · L42](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L42) · [BodyMeasurements.kt · L101](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/body/BodyMeasurements.kt#L101) |
| Check-in | **C18** · Te same +1 cm po 22, 25, 28 i 35 dniach | **RYZYKO** | Wyniki +0,6, +0,6, +0,5 i brak. Przeliczanie na 14 dni dopiero powyżej 21 dni daje skok przy 21 → 22. | A D10 · [SignalsBuilder.kt · L42](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L42) |
| Check-in | **C19** · Ostatnie dwa obwody sprzed 74 i 60 dni | **RYZYKO** | Nadal +1 cm jako sygnał dwutygodniowy. Para jest rozstawiona poprawnie, ale dawno nieaktualna. | A D11 · [BodyMeasurements.kt · L101](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/body/BodyMeasurements.kt#L101) · [CheckInService.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L117) |
| Check-in | **C20** · Tylko 9 z 14 dni z wpisami kalorii | **PASS** | Przejście na FORMULA, bez zapisu nowego stanu adaptacyjnego. | A D18 · [AdaptiveCalories.kt · L123](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L123) |
| Check-in | **C21** · 100 000 kroków przy masie 80 kg | **PASS** | Wzór 2784 → 4500 kcal. Przy adaptacji zostaje 2800, kroki nie są doliczane drugi raz. | A D14/D19 · [DailyTargets.kt · L24](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L24) · [DailyTargets.kt · L51](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L51) |
| Check-in | **C22** · Kobieta 65 lat, 150 cm, 50 kg, CUT, BMR 952. Drugi profil 165 kg, 6500 kcal spożycia | **PASS** | W pierwszym przypadku oba tryby trzymają dolny limit 1400. W drugim TDEE 5266, po ograniczeniu kroku cel 4182. | A D14–D16 · [AdaptiveCalories.kt · L188](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L188) · [DailyTargets.kt · L22](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L22) |
| Check-in | **C23** · Sprawdzam sumę makro przy 1400 kcal i ponownie przy 2962 kcal | **BUG** | B05. 110/40/200 g B/T/W daje 1600 kcal. Przy 145 kg 319/116/200 g daje 3120 kcal zamiast 2962. | A D14 · [EnergyMath.kt · L37](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/EnergyMath.kt#L37) |
| Check-in | **C24** · Skorygowany profil 100 kg, 196 cm, 38 lat, wczorajszy stan MASS 1900 | **BUG** | B06. Blokada zwraca 1900 mimo nowej granicy 2040. Test ze wstrzykniętym starym stanem. | A D17 · [AdaptiveCalories.kt · L210](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L210) · [DailyTargets.kt · L51](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L51) |

### Kuchnia

W gpt zwykłe wysłanie tekstu w trybie Produkt uruchamia lokalne dyktowanie. Przełącznik AI kieruje treść do rozmowy, a osobny mikrofon listy używa dictate. Ścieżka sesji głosowej sendForVoice rozważa także edycje i kontrolę transkryptu. Próby S dict dotyczą bezpośrednio KitchenBrain.dictate.  
[KitchenChatScreen.kt · L126](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/kitchen/KitchenChatScreen.kt#L126) · [NewKitchenBody.kt · L232](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/newui/NewKitchenBody.kt#L232) · [KitchenChatController.kt · L325](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L325) · [KitchenBrain.kt · L221](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L221)

| Obszar | Scenariusz | Status | Krótki wynik | Dowód i kod |
| --- | --- | --- | --- | --- |
| Kuchnia | **K01** · „dwieście pięćdziesiąt gramów piersi z kurczaka i półtorej szklanki ryżu” | **PASS** | Parser rozdziela 250 g i 1,5 szklanki. Bez masy szklanki w katalogu testowym ryż czeka na ilość. Dane referencyjne dają 293,2 g ryżu. | S dict 1, F K1, Z REF · [IngredientDictation.kt · L128](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128) · [MeasureResolver.kt · L209](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L209) |
| Kuchnia | **K02** · „kurczak 200 g ryż 100 g oliwa 15 ml” | **PASS** | Trzy poprawne wpisy bez sieci. 200 g, 100 g, 13,65 g przy gęstości 0,91 g/ml. | S dict 2 · [IngredientDictation.kt · L206](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L206) · [KitchenBrain.kt · L369](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L369) |
| Kuchnia | **K03** · „200 ml mleka 3,2% i serek wiejski 5% tłuszczu i 2 plastry sera żółtego” | **BUG** | B07. Mleko i serek stają się jedną nazwą. W kontrolowanej bazie 206 g serka i 40 g sera, brak mleka. | F K3, S dict 3 · [IngredientDictation.kt · L206](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L206) |
| Kuchnia | **K04** · „dwa banany dwa jajka i pół kostki twarogu” | **PASS** | 240, 110 i 125 g. Ostatni wynik wymaga przyjęcia 250 g na kostkę. | S dict 4 · [IngredientDictation.kt · L249](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L249) · [DefaultKitchenToolExecutor.kt · L111](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/DefaultKitchenToolExecutor.kt#L111) |
| Kuchnia | **K05** · „25 dkg wołowiny mielonej 10% tłuszczu, 3 ząbki czosnku, puszka pomidorów, garść szpinaku, sól i pieprz do smaku, piecz 25 minut w 180 stopniach” | **BUG** | B08. Mięso 250 g, czosnek 150 g przy główce 50 g, jeden pomidor 120 g. Szpinak wymaga masy, przyprawy jako jedna nierozpoznana pozycja. Pieczenie pominięte w liście produktów. | S dict 5/10/11 · [IngredientDictation.kt · L249](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L249) · [KitchenBrain.kt · L392](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L392) |
| Kuchnia | **K06** · „1 kromka chleba żytniego, pół awokado, szczypta soli” | **RYZYKO** | 35 i 90 g. W szkicu testowym sól nierozpoznana. Samo dopasowanie referencyjne soli daje szacunkowe 0,5 g. | S dict 6, Z REF · [IngredientDictation.kt · L249](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L249) · [MeasureResolver.kt · L209](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L209) |
| Kuchnia | **K07** · „dwiescie piecdziesiat gramow kurczaka i poltorej szklanki ryzu” | **PASS** | Parser odzyskuje obie ilości bez znaków diakrytycznych. Bez oceny rzeczywistej jakości STT. | F K15 · [IngredientDictation.kt · L128](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128) |
| Kuchnia | **K08** · „200 g ryżu, nie, jednak 150 g” | **PASS** | W szkicu pozostaje jeden ryż 150 g. Brak wywołania modelu. | S dict 7 · [IngredientDictation.kt · L128](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128) |
| Kuchnia | **K09** · „200 g ryżu i pół banana” | **BUG** | B07. Jedna nazwa „ryżu i pół banana” z ilością 200 g. Drugi składnik ginie mimo jawnego „pół”. | F K30 · [IngredientDictation.kt · L206](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L206) |
| Kuchnia | **K10** · Tryb AI, „zaproponuj szybki obiad z 200 g kurczaka i 100 g ryżu” | **PASS** | Jedno wywołanie ścieżki propozycji. Szkic pusty do kliknięcia. PASS dotyczy rozpoznania intencji. | S ask 0 · [KitchenBrain.kt · L170](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L170) · [RecipeProposal.kt · L83](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L83) |
| Kuchnia | **K11** · Ten sam tekst w domyślnym polu Produkt wariantu gpt | **RYZYKO** | Brak wywołania AI. Powstały dwie pozycje, pierwsza zawiera tekst prośby. Przełącznik AI zmienia działanie. | S ask 3 · [KitchenChatScreen.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/kitchen/KitchenChatScreen.kt#L117) · [KitchenChatController.kt · L297](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L297) |
| Kuchnia | **K12** · Tryb AI, „wymyśl lekką kolację białkową bez laktozy do 15 minut” | **RYZYKO** | Intencja poprawna. Podstawiona odpowiedź z mlekiem 2% i czasem 35 min przeszła przy pustych wykluczeniach profilu. Brak walidacji tych wymagań z rozmowy. | S ask 1/5 · [RecipeProposal.kt · L162](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L162) · [KitchenBrain.kt · L170](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L170) |
| Kuchnia | **K13** · „100 g ryżu i 2 jajka, daj przepis” | **BUG** | B10. Reguła świadomie wybiera listę. Lokalnie pojawia się też produkt „daj przepis” 0 g. Z AI brak dedykowanej ścieżki, testowy JSON nie pasuje do zwykłego czatu. | S dict 8/ask 2, F K19 · [RecipeProposal.kt · L83](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L83) · [KitchenBrain.kt · L369](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L369) |
| Kuchnia | **K14** · Ryż 100 g oraz kurkuma, tymianek i pieprz ziołowy bez obu pól ilości, brak przypraw w katalogu | **PASS** | Propozycja gotowa do zapisu. Trzy nazwy w notatce, w szkicu sam ryż, bez trzech pytań o gramy. | S ask 0 · [RecipeProposalService.kt · L41](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/RecipeProposalService.kt#L41) · [KitchenChatController.kt · L950](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L950) |
| Kuchnia | **K15** · Kurkuma z jednostką „do smaku” zamiast dwóch pustych pól | **RYZYKO** | Bezpośredni zapis zablokowany. Po dodaniu do szkicu jest pozycja z 0 g. To inny format niż wymagany w instrukcji modelu. | S ask 6 · [RecipeProposal.kt · L14](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L14) · [RecipeProposalService.kt · L41](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/RecipeProposalService.kt#L41) |
| Kuchnia | **K16** · Propozycja z ryżem i filetem z dorsza bez ilości lub z taką samą piersią kurczaka | **BUG** | B09. Nierozpoznany dorsz trafia do pominiętych przypraw, rozpoznana pierś ma 1 g. W obu wariantach możliwy zapis. | S ask 4/8 · [RecipeProposal.kt · L14](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L14) · [RecipeProposalService.kt · L41](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/RecipeProposalService.kt#L41) |
| Kuchnia | **K17** · Offline, 100 g ryżu i 50 g cebuli → „zamień ryż na makaron” → „usuń cebulę” | **PASS** | W szkicu 100 g makaronu. Zero wywołań modelu. Test edycji istniejącego szkicu. | S edit · [KitchenChatController.kt · L297](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L297) · [SpeechEdits.kt · L35](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/SpeechEdits.kt#L35) |
| Kuchnia | **K18** · „zwiększ porcje ×2” w lokalnym szkicu | **BUG** | B10. Tekst staje się dodatkowym składnikiem 0 g. Nie zmienia ilości makaronu. | S edit/dict 12 · [SpeechEdits.kt · L35](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/SpeechEdits.kt#L35) · [IngredientDictation.kt · L128](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128) |
| Kuchnia | **K19** · Wywołanie samego narzędzia zmiany porcji z 2 do 4 | **PASS** | Ryż 100 → 200 g. Masa po ugotowaniu 400 → 800 g. Szkic przeliczony proporcjonalnie. | S scale · [DefaultKitchenToolExecutor.kt · L818](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/DefaultKitchenToolExecutor.kt#L818) |
| Kuchnia | **K20** · Brak sieci podczas żądania propozycji AI | **PASS** | NETWORK, brak nowej propozycji i brak zmian w pustym szkicu. Edycja lokalna nadal działa w osobnej próbie. | S ask 7 · [KitchenBrain.kt · L170](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenBrain.kt#L170) |
| Kuchnia | **K21** · „Zapisz jako danie” na karcie AI oraz osobne wywołanie zapisu szkicu | **RYZYKO** | 2 dania, 0 przepisów. Etykieta karty prawidłowa, komunikat wskazuje błędną zakładkę. Dla zapisu ręcznego sprawdzono metodę, dostępności dialogu z UI nie potwierdzono. | S route, UI · [ProposalCard.kt · L45](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/kitchen/ProposalCard.kt#L45) · [KitchenLiveScreen.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/kitchen/KitchenLiveScreen.kt#L117) · [KitchenChatController.kt · L984](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L984) · [RecipesScreen.kt · L69](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipesScreen.kt#L69) |
| Kuchnia | **K22** · Odpowiedź zawiera „3,2%”, „5% tłuszczu” i „Porcja ma 500 kcal” | **PASS** | Filtr zachowuje opis produktu, usuwa twierdzenie o kaloriach z tekstu AI. | F K36 · [NumberGuard.kt · L43](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/NumberGuard.kt#L43) |

### Import i przepisy

Odczyt HTML, kontrola kompletności, odpowiedź modelu, dopasowanie produktu i formularz to osobne etapy. Wiersze o blogach opisują tekst i licznik po stronie kodu. Nie przedstawiają przepisu wygenerowanego przez model.  
[RecipeLinkService.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeLinkService.kt#L93) · [RecipeLink.kt · L209](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L209) · [RecipeImport.kt · L120](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeImport.kt#L120)

| Obszar | Scenariusz | Status | Krótki wynik | Dowód i kod |
| --- | --- | --- | --- | --- |
| Przepisy | **I01** · Krótki polski przepis ze znacznikami JSON-LD | **PASS** | Powstaje szkic bez AI. Dwa jajka 100 g, chleb wymaga wyboru. PASS dotyczy odczytu struktury. | Z SHORT · [RecipeLinkService.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeLinkService.kt#L93) |
| Przepisy | **I02** · Krótki czytelny przepis HTML bez znaczników, mniej niż 300 znaków | **RYZYKO** | Odrzucony jako brak przepisu. Można wkleić tekst ręcznie. | Z SHORT raw · [RecipeLinkService.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeLinkService.kt#L93) |
| Przepisy | **I03** · Średni wpis 2834 znaki, Ciasto, Nadzienie, Sos, Wskazówki | **PASS** | Zachowany koniec i dwa kroki. Podtytuły nie trafiają do listy składników. Osobna utrata „szkl.” w I08. | F I blog 2834 · [RecipeLink.kt · L209](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L209) · [RecipeCompleteness.kt · L42](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeCompleteness.kt#L42) |
| Przepisy | **I04** · Blog 22 934 znaki, długi wstęp przed „Składniki” oraz trzy sekcje końcowe | **PASS** | Koniec przepisu zachowany. Sekcje dodatkowe zostają w tekście, licznik kroków zatrzymuje się na „Wskazówkach”. | F I blog 22934 · [RecipeLink.kt · L231](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L231) · [RecipeCompleteness.kt · L42](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeCompleteness.kt#L42) |
| Przepisy | **I05** · Blog 41 432 znaki z właściwym nagłówkiem za limitem | **PASS** | Po skróceniu 3930 znaków. Obecne nagłówek i ostatnia czynność. | F I blog 41432 · [RecipeLink.kt · L231](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L231) |
| Przepisy | **I06** · Spis treści z osobnym „Składniki”, potem 36 tys. znaków wstępu i właściwa sekcja | **BUG** | B22. Do dalszej obróbki trafia 30 000 znaków bez jajek i ostatniego kroku. | F I duplicate HTML · [RecipeLink.kt · L209](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L209) · [RecipeLink.kt · L231](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L231) |
| Przepisy | **I07** · Po przygotowaniu od razu „Przechowywanie” i „Wartości odżywcze” | **RYZYKO** | Zdanie o trzymaniu w lodówce liczy się jako trzeci krok w kontroli kompletności. Nie dowodzi to dopisania kroku przez AI. | F I blog 377/22877 · [RecipeCompleteness.kt · L42](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeCompleteness.kt#L42) |
| Przepisy | **I08** · „Mąka pszenna - 1,5 szkl.” oraz pełne „1,5 szklanki” | **BUG** | B11. Skrót daje NO_AMOUNT i 4/5 pozycji w kontroli. Pełne brzmienie ok. 198,13 g dla dobranej mąki. | F I, Z REF · [QuantityGrammar.kt · L120](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/ingredients/QuantityGrammar.kt#L120) · [RecipeCompleteness.kt · L27](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeCompleteness.kt#L27) |
| Przepisy | **I09** · „Jajka 2 szt.” i „1/2 łyżeczki proszku do pieczenia” | **PASS** | Odpowiednio 100 g i 2,3 g dla produktów referencyjnych. Ułamek i szyk odwrócony odczytane. | Z REF · [RecipeImport.kt · L85](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeImport.kt#L85) · [StrictIngredientMatcher.kt · L167](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/StrictIngredientMatcher.kt#L167) |
| Przepisy | **I10** · Angielski Chicken pie w JSON-LD | **PASS** | NeedsAi z treścią do potwierdzenia. Rozpoznaje język i nie uruchamia tłumaczenia bez zgody. | Z EN · [RecipeLinkService.kt · L103](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeLinkService.kt#L103) |
| Przepisy | **I11** · 350°F, 9-inch pan, 1.5 cups milk, 12 oz chicken, 1 lb beef | **PASS** | Obie kontrole akceptują 175°C, 23 cm, 360 ml, 340 g, 454 g. Własne zaokrąglenia w tekście kroku to 175°C, 23 cm, 365 ml, 340 g, 455 g. | F I · [UnitConv.kt · L91](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L91) · [UnitConv.kt · L198](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L198) |
| Przepisy | **I12** · 25 → 26 minut przy poprawnym 350°F → 175°C | **PASS** | Oba warianty kontroli ostrzegają. Tak samo końcowy parser z oryginalnym krokiem. | F I, J control · [UnitConv.kt · L133](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L133) · [RecipeImport.kt · L195](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeImport.kt#L195) |
| Przepisy | **I13** · 12 oz → 355 g albo 370 g oraz 350°F → 180°C | **RYZYKO** | 355 g i 180°C mieszczą się w tolerancji, 370 g odrzucone. Mała zmiana może przejść zgodnie z regułą. | F I · [UnitConv.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L117) |
| Przepisy | **I14** · „Bake 25 min at 350°F” → „Piecz 25 min w 350°C” i „25 min” → „25 godzin” | **BUG** | B12. Obie kontrole milczą. W pełnym parserze pozostaje 350°C bez ostrzeżenia. | F I, J B12 · [UnitConv.kt · L133](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L133) · [UnitConv.kt · L161](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L161) · [RecipeImport.kt · L195](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeImport.kt#L195) |
| Przepisy | **I15** · Po tłumaczeniu dochodzi „i jeszcze 7 min” | **BUG** | B13. Porównanie pary kroków przepuszcza nową liczbę. Wariant bez oryginalnych kroków wykrywa ją w tym przykładzie. | F I, J B13 · [UnitConv.kt · L133](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L133) |
| Przepisy | **I16** · W tłumaczeniu znika 25 minut, zostaje prawidłowe 175°C | **RYZYKO** | Kontrola pary ostrzega. Porównanie z całym źródłem działa w drugą stronę, pominięcia nie wykrywa. | F I · [UnitConv.kt · L161](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L161) |
| Przepisy | **I17** · „2 tbsp olive oil” → „30 ml oliwy” | **BUG** | B14. Obie kontrole ostrzegają, konwerter kroku zostawia tbsp. Parser składnika prawidłowo liczy ok. 27,39 g z gęstości. | F I, Z REF · [UnitConv.kt · L91](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L91) · [UnitConv.kt · L198](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L198) |
| Przepisy | **I18** · Własna szynka 300 g/szt. i chleb 600 g/szt. Proszę o 2 plastry i 2 kromki | **BUG** | B15. Import i formularz dają 600 oraz 1200 g. Dla tych samych danych Dieta sugeruje 30 i 70 g. | Z FORM · [StrictIngredientMatcher.kt · L167](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/StrictIngredientMatcher.kt#L167) · [RecipeForm.kt · L600](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt#L600) |
| Przepisy | **I19** · Banan ma błędne 2 g/szt. Wybieram go w formularzu dla „2 banany” | **BUG** | B16. Formularz daje 4 g, automat importu oraz Dieta 240 g. | Z FORM · [RecipeForm.kt · L600](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt#L600) · [MeasureResolver.kt · L146](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L146) |
| Przepisy | **I20** · Dwie łyżki oliwy, 13,5 g na łyżkę, duża masa całej butelki | **PASS** | Import, formularz i Dieta zgodnie zwracają 27 g. | Z FORM · [RecipeForm.kt · L600](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt#L600) · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) |
| Przepisy | **I21** · Tworzę własny przepis, 18 kroków, 4 porcje. Edytuję 250 → 300 g twarogu | **PASS** | Po ponownym zapisie ten sam ID i jeden przepis. Migawka zawiera 300 g twarogu i 20 g pestek. | S recipe · [RecipeService.kt · L64](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeService.kt#L64) · [RecipeService.kt · L103](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeService.kt#L103) |
| Przepisy | **I22** · Danie 600 kcal i 45 g białka, po ugotowaniu 400 g, 4 porcje | **PASS** | Na 100 g i na porcję 150 kcal i 11,25 g białka. Połowa 200 g, 300 kcal i 23 g białka po zaokrągleniu. | F I macros · [DishCalc.kt · L8](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/DishCalc.kt#L8) · [PortionCalc.kt · L83](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/PortionCalc.kt#L83) |
| Przepisy | **I23** · Nie podaję masy po gotowaniu dla tego samego dania | **PASS** | Użyto surowych 300 g, 200 kcal/100 g i flagi przybliżenia masy. | F I fallback · [DishCalc.kt · L8](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/DishCalc.kt#L8) |

### Gotowanie

Zegar testowy przesuwano ręcznie. Sprawdzono zarówno sekwencję kroków 1–18, jak i skoki między krokami. Przełączanie listy i wybór ostatniego minutnika odwzorowano na podstawie obsługi akcji w Compose. Tekst odczytu pochodzi z kontrolera.  
[CookingModeScreen.kt · L341](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L341) · [CookingController.kt · L105](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L105)

| Obszar | Scenariusz | Status | Krótki wynik | Dowód i kod |
| --- | --- | --- | --- | --- |
| Gotowanie | **G01** · Start od listy składników i przejście całego przepisu 18 kroków | **PASS** | „Zacznij” otwiera 1. Przejście przyciskiem kolejno 1–18 bez pominięć. | F C all steps, UI · [CookingModeScreen.kt · L341](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L341) · [CookingController.kt · L105](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L105) |
| Gotowanie | **G02** · „przeczytaj następny krok”, „powtórz”, „cofnij krok” | **PASS** | Kolejno 2, 2 i 1. „Przeczytaj” nie przechwytuje polecenia przejścia dalej. | F C · [CookingVoiceCommands.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) · [CookingController.kt · L105](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L105) |
| Gotowanie | **G03** · „krok dwunasty”, „krok osiemnasty”, „dalej”, „krok 19” | **PASS** | Skoki na 12 i 18. Dwa wyjścia poza zakres dają komunikaty i pozostawiają krok 18. | F C · [CookingController.kt · L105](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L105) |
| Gotowanie | **G04** · „wróć do składników”, „schowaj składniki”, „pokaż składniki”, „wróć do kroku” | **PASS** | Widok listy włączony, wyłączony, włączony, wyłączony. Numer 18 zachowany. | F C, UI · [CookingVoiceCommands.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) · [CookingModeScreen.kt · L341](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L341) |
| Gotowanie | **G05** · Na kroku 12 „ustaw timer na 12 minut”, na 18 „stoper na półtorej godziny” | **PASS** | Dwa niezależne odliczania 720 000 i 5 400 000 ms, oznaczone krokiem. „Stoper” oznacza minutnik. | F C · [CookingVoiceCommands.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) · [CookingController.kt · L124](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L124) |
| Gotowanie | **G06** · „minutnik na pół minuty” | **BUG** | B17. Czas 30 000 ms prawidłowy, tekst potwierdzenia podaje 1 min. Lektor dostaje ten tekst po włączeniu odczytu. | F C, UI · [CookingController.kt · L124](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L124) · [CookingModeScreen.kt · L270](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L270) |
| Gotowanie | **G07** · Przy 3 aktywnych odliczaniach „anuluj stoper” | **PASS** | Usuwa ostatnie, czyli 30 s. Pozostają 12 i 90 min. Nie ma wyboru wcześniejszego po nazwie w tej komendzie. | F C, UI · [CookingModeScreen.kt · L379](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L379) · [CookingController.kt · L105](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L105) |
| Gotowanie | **G08** · Ponowne 30 s, sprawdzenie upływu po 30 s i 12 min | **PASS** | Krótkie odliczanie zgłasza koniec dokładnie raz. Po 12 min dla długiego zostaje 78 min. | F C +30s/+12m · [CookingController.kt · L134](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L134) |
| Gotowanie | **G09** · „minutnik na dwadzieścia pięć minut” oraz „timer na dwanaście minut” | **BUG** | B18. Dla 25 uruchamia 5 minut. Przy „dwanaście” nie rozpoznaje komendy. | F C · [CookingVoiceCommands.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) |
| Gotowanie | **G10** · „ustaw timer na 1 godzinę i 30 minut” i „minutnik na 2 minuty 30 sekund” | **BUG** | B18. Ustawia 60 zamiast 90 min oraz 2 zamiast 2,5 min. | F C · [CookingController.kt · L53](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L53) · [CookingVoiceCommands.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) |
| Gotowanie | **G11** · „stoper na poltorej godziny”, „timer na 1,5 godziny”, „ustaw timer 25 godzin” | **BUG** | B18. Odpowiednio 60, 90, 25 min. Ostatnie przekracza dozwolone 24 h i zmienia jednostkę. | F C · [CookingVoiceCommands.kt · L93](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) · [CookingController.kt · L53](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L53) |
| Gotowanie | **G12** · Wyjście z ekranu z dwoma aktywnymi minutnikami i ponowne otwarcie | **RYZYKO** | Ekran przy usunięciu z kompozycji anuluje alarmy. Nowy kontroler ma krok 1 i pustą listę. Przejścia aplikacji w tło nie badano. | F C reset, UI · [CookingModeScreen.kt · L135](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L135) · [CookingModeScreen.kt · L90](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L90) |
| Gotowanie | **G13** · W gotowaniu skaluję 4 → 8 porcji i kończę | **RYZYKO** | 300/20 g zmienia się na ekranie w 600/40 g. Migawka i ścieżka „Zrobiłem” nadal używają oryginału. Samo „zakończ gotowanie” wraca do listy. | S recipe, F C, UI · [CookingController.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L117) · [RecipesScreen.kt · L97](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipesScreen.kt#L97) · [RecipeService.kt · L111](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeService.kt#L111) |
| Gotowanie | **G14** · „Zrobiłem” według oryginału, 400 g i 4 porcje, zjadłem 2 porcje | **PASS** | Całość 476,8 kcal. Warstwa zapisu otrzymuje 200 g i 239 kcal. To oddzielne wywołanie po zakończeniu gotowania, z atrapą dziennika. | S recipe · [RecipeService.kt · L111](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeService.kt#L111) · [DishService.kt · L132](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/DishService.kt#L132) · [PortionCalc.kt · L83](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/PortionCalc.kt#L83) |

### Dziennik Diety

Dyktowanie posiłku otwiera edytor z gramaturami. Mikrofon wyszukiwarki przekazuje listę produktów i resztę zapytań. Wartości w scenariuszach D03–D17 oznaczają podpowiedzi przed ręcznym potwierdzeniem.  
[NutritionModule.kt · L260](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/modules/nutrition/NutritionModule.kt#L260) · [AiMealIngredientsDialog.kt · L99](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/nutrition/AiMealIngredientsDialog.kt#L99) · [ProductPickerController.kt · L383](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/products/ProductPickerController.kt#L383)

| Obszar | Scenariusz | Status | Krótki wynik | Dowód i kod |
| --- | --- | --- | --- | --- |
| Dieta | **D01** · Otwieram wyszukiwarkę z pustym polem po wcześniejszych wyborach | **PASS** | Kolejność od najnowszego to szynka, mleko, banan. Najczęściej używany banan jest trzeci. Limit 15. | F F37, UI · [ProductPickerController.kt · L100](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/products/ProductPickerController.kt#L100) · [ProductPicker.kt · L521](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/products/ProductPicker.kt#L521) |
| Dieta | **D02** · Szybkie dodanie kolejnego produktu bez zamknięcia wyszukiwarki | **PASS** | Obsługa przekazuje już wybrany produkt lub wynik pickWithoutClosing albo pickTransient. PASS dla przepływu zdarzeń, bez kliknięcia na urządzeniu. | UI · [ProductPicker.kt · L295](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/products/ProductPicker.kt#L295) · [ProductPickerController.kt · L337](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/products/ProductPickerController.kt#L337) |
| Dieta | **D03** · „banan dwa jajka” | **RYZYKO** | Dwie pozycje, ilość jaj poprawna. Dla samego banana podpowiedź 100 g, choć katalog ma 118 g na sztukę. Brak „jeden” zmienia wynik. | F F7, Z REFVOICE · [DietaVoiceMatcher.kt · L159](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) · [AiMenuIngredients.kt · L258](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AiMenuIngredients.kt#L258) |
| Dieta | **D04** · „2 banany” | **PASS** | 236 g dla wpisu referencyjnego po 118 g. Przy braku masy używane jest 2 × 120 g. | Z REFVOICE, F F8 · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) · [MeasureResolver.kt · L98](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L98) |
| Dieta | **D05** · „dwieście pięćdziesiąt gramów kurczaka i dwie kromki chleba” | **PASS** | 250 i 70 g. W katalogu referencyjnym trzy propozycje kurczaka do wyboru. W małej bazie wybrana pierś. | F F9, Z REFVOICE · [DietaVoiceMatcher.kt · L217](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L217) |
| Dieta | **D06** · „3 plastry szynki i 200 ml mleka 2%” | **RYZYKO** | W indeksie referencyjnym szynka 45 g, mleko do wyboru z podpowiedzią 200. W małej bazie szynka nierozpoznana, mleko 206 g. Zapytanie nadal zawiera „plastry”. | F F10, Z REFVOICE · [AiMenuIngredients.kt · L247](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AiMenuIngredients.kt#L247) · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) |
| Dieta | **D07** · Tę samą frazę mówię przez mikrofon wyszukiwarki | **RYZYKO** | Kontroler zwraca produkt Mleko 2% i nierozwiązane „plastry szynki”. Sam wynik szybkiego wyboru nie przenosi ilości. | F F38 · [ProductPickerController.kt · L383](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/products/ProductPickerController.kt#L383) · [ProductPicker.kt · L162](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/products/ProductPicker.kt#L162) |
| Dieta | **D08** · „2,5 kg ziemniaków”, kontrola „2.5 kg ziemniaków” | **BUG** | B19. Przecinek daje fragment „2” z podpowiedzią 100 i 5000 g ziemniaków. Z kropką prawidłowe 2500 g. | F F12/F33 · [DietaVoiceMatcher.kt · L159](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) |
| Dieta | **D09** · „1,5 szklanki mleka” i „200 ml mleka 3,2%” | **BUG** | B19. Pierwsze rozbite na „1” i 5 szklanek, podpowiedź 1250 g. Z drugiego powstaje osobna pozycja „2%”. | F F13/F24, Z REFVOICE · [DietaVoiceMatcher.kt · L159](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) |
| Dieta | **D10** · „kurczak 200 g ryż 100 g oliwa 15 ml” w Diecie | **BUG** | B20. W bazie testowej kurczak 100 g, ryż 200 g, oliwa 100 g. Kuchnia rozpoznaje tę kolejność poprawnie. | F F2, S dict 2 · [DietaVoiceMatcher.kt · L105](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L105) |
| Dieta | **D11** · „200 g ryżu, nie, jednak 150 g” w Diecie | **BUG** | B21. Pozostaje 200 g i osobne „nie”. Końcowa korekta ginie. | F F16 · [DietaVoiceMatcher.kt · L159](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) · [IngredientDictation.kt · L128](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128) |
| Dieta | **D12** · STT „200 g kurczkaa i 100 g ryszu” | **RYZYKO** | W małej bazie kurczak rozpoznany, ryż nierozwiązany. Obie liczby zachowane. | F F14 · [DietaVoiceMatcher.kt · L217](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L217) |
| Dieta | **D13** · „2 batoniki”, w bazie brak masy sztuki i brak znanej miary | **RYZYKO** | Dopasowany produkt z podpowiedzią 100 g łącznie. Nie uzyskano rzeczywistej masy obu sztuk. | F F11 · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) · [AiMenuIngredients.kt · L258](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AiMenuIngredients.kt#L258) |
| Dieta | **D14** · „2 banany” z błędnym wpisem 2 g/szt. | **PASS** | Dolny próg wykrywa podejrzaną wagę. Zamiast 4 g pojawia się szacunek 240 g. | F F36, Z FORM · [MeasureResolver.kt · L137](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L137) · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) |
| Dieta | **D15** · „2 banany” przy już zapisanym 2000 g/szt. | **RYZYKO** | 4000 g bez sygnału podejrzenia z funkcji weryfikującej. Symulacja uszkodzonej wartości, bez sprawdzania możliwości jej ręcznego zapisu. | F F36 · [MeasureResolver.kt · L137](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L137) · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) |
| Dieta | **D16** · „1 puszka pomidorów” | **BUG** | B08. Dieta wyszukuje „pomidorów” i wybiera surowy pomidor 123 g. Import zachowuje CAN i wskazuje produkt konserwowy. Jego 164 g także wymaga weryfikacji z opakowaniem. | Z REFVOICE/REF · [IngredientDictation.kt · L249](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L249) · [DietaVoiceMatcher.kt · L159](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) |
| Dieta | **D17** · „półtorej szklanki ryżu” ze znaną i nieznaną masą szklanki | **RYZYKO** | Dla produktu referencyjnego 293,2 g. Przy braku danych sugestia 375 g. W Kuchni ten drugi przypadek wymagał podania ilości. | Z REFVOICE, F F1, S dict 1 · [DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) · [AiMenuIngredients.kt · L258](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AiMenuIngredients.kt#L258) |

## 3. Wykryte błędy

Poniżej każdy błąd opisano raz. Identyfikator łączy go ze wszystkimi scenariuszami odtwarzającymi ten sam problem.

### B03 · P0 · Stary raport masy zmienia cel po przejściu na redukcję

**Scenariusze**  
C13

**Wejście**  
Wygeneruj raport MASS z rekomendacją +125, zapisz poprawny profil CUT, odśwież kalorie, zaakceptuj zmianę z raportu MASS.

**Obecnie**  
Zapis profilu zeruje ręczną korektę. Decyzja o starym raporcie ponownie wpisuje +125 kcal względem TDEE. Wynik Applied, cel 2551 → 2651. Brak porównania celu raportu z aktualnym profilem.

**Oczekiwane zachowanie**  
Przed zapisem odczytać bieżący profil i unieważnić nieaktualną korektę. Pokazać opcję ponownego przeliczenia. Test ma potwierdzić brak zmiany celu i nadpisania.

**Kod**  
[CheckInService.kt · L169 · CheckInService.decide](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L169) · [CheckInService.kt · L226 · CheckInService.apply](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L226) · [SaveProfileAction.kt · L26 · SaveProfileAction.run](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/profile/SaveProfileAction.kt#L26) · [WeeklyCheckIn.kt · L147 · ChangeCard](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/newui/WeeklyCheckIn.kt#L147)

### B04 · P0 · Ograniczenie jednej korekty co 7 dni nie działa w trybie FORMULA

**Scenariusze**  
C14

**Wejście**  
Przy zbyt małej liczbie danych dla adaptacji zaakceptuj R2 w niedzielę 22.03.2026 i ponownie w poniedziałek 23.03 na danych tej samej klasy.

**Obecnie**  
Oba wyniki Applied, +300 → +150 → +100. Stan adaptacyjny jest pusty. Wczesny zwrot true omija przegląd zaakceptowanych raportów. Dodatkowo przegląd używa daty utworzenia raportu.

**Oczekiwane zachowanie**  
Trwale zapisywać datę faktycznej akceptacji. Sprawdzać ją przed wyjątkiem dla automatycznego odświeżenia, także bez stanu adaptacyjnego. Osobno testować odroczoną akceptację.

**Kod**  
[CheckInService.kt · L207 · CheckInService.isKcalChangeAllowedForCheckIn](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/checkin/CheckInService.kt#L207) · [CalorieTargetService.kt · L62 · CalorieTargetService.kcalChangeAllowed](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/nutrition/CalorieTargetService.kt#L62) · [AdaptiveCalories.kt · L90 · AdaptiveCalories.changeAllowed](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L90)

### B06 · P0 · Zablokowany cel omija aktualną dolną granicę

**Scenariusze**  
C24

**Wejście**  
Wstrzyknij wczorajszy stan MASS 1900 kcal. Profil po korekcie ma 100 kg, 196 cm i 38 lat. Bieżące minimum to 2040.

**Obecnie**  
Propozycja uwzględnia ograniczenia, ścieżka blokady zwraca stare 1900 bez kontroli. Tyle przejmuje cel dnia. Test dotyczy spójności z zastanym stanem, bez odtwarzania całej historii jego powstania.

**Oczekiwane zachowanie**  
Przed zwróceniem zablokowanego celu zastosować aktualne granice, zapisać normalizację i podać przyczynę. Sprawdzić również wartość ponad maksimum.

**Kod**  
[AdaptiveCalories.kt · L123 · AdaptiveCalories.evaluate](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L123) · [AdaptiveCalories.kt · L210 · blokada celu](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L210) · [DailyTargets.kt · L51 · DailyTargets.forToday](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L51)

### B12 · P0 · Błędna jednostka temperatury lub czasu przechodzi kontrolę

**Scenariusze**  
I14

**Wejście**  
„Bake 25 min at 350°F” → „Piecz 25 min w 350°C”. Drugi przypadek „25 min” → „25 godzin”.

**Obecnie**  
Identyczna liczba wyczerpuje sprawdzenie zanim porównane zostaną jednostki. Obie kontrole zwracają zero ostrzeżeń. Pełny parser zachowuje 350°C.

**Oczekiwane zachowanie**  
Porównywać wartość, wielkość fizyczną i jednostkę po normalizacji. Oryginał 350°F powinien dać ok. 175°C według konwertera projektu. Błędne przeliczenie wymaga jawnego ostrzeżenia przed gotowaniem.

**Kod**  
[UnitConv.kt · L133 · TranslationGuard.check](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L133) · [UnitConv.kt · L161 · TranslationGuard.checkAgainstSource](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L161) · [RecipeImport.kt · L120 · RecipeParser.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeImport.kt#L120) · [UnitConv.kt · L198 · StepUnits.convert](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L198)

### B18 · P0 · Timer uruchamia inną długość niż podana

**Scenariusze**  
G09, G10, G11

**Wejście**  
„Dwadzieścia pięć minut”, „1 godzinę i 30 minut”, „2 minuty 30 sekund”, „25 godzin”.

**Obecnie**  
Kolejno 5 min, 60 min, 2 min i 25 min. Pierwsze dopasowanie lub sam fragment liczby wystarcza do uruchomienia. Po odrzuceniu niedozwolonej długości działa jeszcze ścieżka gołej liczby.

**Oczekiwane zachowanie**  
Rozpoznawać cały czas i sumować jednostki. Oczekiwane 25, 90, 2,5 min. Przy 25 godzinach odmówić ustawienia i poinformować o limicie. Nie uruchamiać krótszego zamiennika.

**Kod**  
[CookingVoiceCommands.kt · L93 · CookingVoiceCommands.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingVoiceCommands.kt#L93) · [CookingController.kt · L53 · TimerHints.minutesIn](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L53)

### B19 · P0 · Polski przecinek dziesiętny dzieli produkt

**Scenariusze**  
D08, D09

**Wejście**  
„2,5 kg ziemniaków”, „1,5 szklanki mleka”, „200 ml mleka 3,2%”.

**Obecnie**  
Podział przed parserem rozrywa zapis liczby. Możliwe 5000 g zamiast 2500 g, pięć szklanek zamiast półtorej oraz dodatkowa pozycja „2%”. To wartości edytora przed zatwierdzeniem.

**Oczekiwane zachowanie**  
Ochronić przecinek między cyframi, ujednolicić go z kropką, zachować przecinek jako separator wyliczenia. Testować również dwa kolejne produkty po przecinku.

**Kod**  
[DietaVoiceMatcher.kt · L159 · DietaVoiceMatcher.parseVoiceItems](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159)

### B20 · P0 · Ilość trafia do sąsiedniego produktu

**Scenariusze**  
D10

**Wejście**  
„kurczak 200 g ryż 100 g oliwa 15 ml” w głównym dyktowaniu Diety.

**Obecnie**  
Podział przed każdą kolejną liczbą tworzy „kurczak”, „200 g ryż”, „100 g oliwa 15 ml”. Ostatni fragment może dać 100 g oliwy. Każdy produkt z testowej bazy jest dopasowany.

**Oczekiwane zachowanie**  
Rozpoznać szyk przed podziałem. Utrzymać 200 g, 100 g i 15 ml, następnie przeliczyć płyn według gęstości. Dodać wspólne testy zgodności z Kuchnią.

**Kod**  
[DietaVoiceMatcher.kt · L105 · DietaVoiceMatcher.splitInlineQuantities](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L105) · [DietaVoiceMatcher.kt · L159 · DietaVoiceMatcher.parseVoiceItems](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) · [IngredientDictation.kt · L206 · IngredientDictation.splitConjunctions](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L206)

### B01 · P1 · Udane zwiększenie ciężaru nalicza stagnację

**Scenariusze**  
T10

**Wejście**  
Trzy treningi 60 × 12, następnie 62,5 × 8 w zakresie.

**Obecnie**  
Iloczyn 720 spada do 500. Licznik rośnie do 3 i ma pierwszeństwo przed poprawnym rozpoznaniem progresu. Pojawia się sugestia zmiany ćwiczenia lub deloadu, bez automatycznego deloadu z tej flagi.

**Oczekiwane zachowanie**  
Udany krok zwiększenia ciężaru zeruje licznik. Użyć tej samej reguły dla trendu i stagnacji, zachować kontrolę powtórzeń poniżej minimum.

**Kod**  
[Progression.kt · L228 · DoubleProgression.bestScore](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L228) · [Progression.kt · L231 · DoubleProgression.stalledSessions](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L231) · [StrengthTrend.kt · L85 · StrengthTrend.analyzeExercises](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L85)

### B02 · P1 · Seria wstępna może wywołać fałszywe przemęczenie

**Scenariusze**  
T12

**Wejście**  
Trzy ćwiczenia. W poprzednim oknie dwa treningi 60 × 12 RIR 3. W nowym trzy treningi z trzema seriami 62,5 × 8 RIR 1. Dodaj tylko 62,5 × 4 RIR 4 przed pracą.

**Obecnie**  
Skrócona seria spełnia definicję rozgrzewki progresji. W detektorze obniża minimum na najwyższym ciężarze do 4. RPE nadal rośnie z 7 do 8,25. Ochrona znika i wynik zmienia się z 0/3 na 3/3. To sygnał do automatycznego deloadu.

**Oczekiwane zachowanie**  
Najpierw wybrać serie robocze osobno dla każdej sesji, potem liczyć RPE, minimum i e1RM. Ten sam przypadek bez serii wstępnej i z nią powinien mieć taki sam wynik.

**Kod**  
[Volume.kt · L223 · FatigueDetector.summarize](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L223) · [Volume.kt · L197 · FatigueDetector.evaluate](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L197) · [Progression.kt · L104 · DoubleProgression.workingSets](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L104) · [Volume.kt · L103 · Mesocycle.evaluate](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L103)

### B05 · P1 · Kalorie i makroskładniki są jednocześnie nieosiągalne

**Scenariusze**  
C23

**Wejście**  
Sprawdź profil CUT, 50 kg i cel 1400 kcal, bez kroków.

**Obecnie**  
110 g białka, 40 g tłuszczu i 200 g węglowodanów daje 1600 kcal. Minimalne 800 kcal na węglowodany nadpisuje realny pozostały budżet 600 kcal.

**Oczekiwane zachowanie**  
Uzgodnić regułę pierwszeństwa. Jeżeli minima są obowiązkowe, przeliczyć cały cel lub zgłosić konflikt. Dla zatwierdzonych celów różnica sumy i kcal powinna wynikać wyłącznie z zaokrągleń.

**Kod**  
[EnergyMath.kt · L37 · EnergyMath.macros](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/EnergyMath.kt#L37) · [DailyTargets.kt · L37 · DailyTargets.today](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L37) · [DailyTargets.kt · L51 · DailyTargets.forToday](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DailyTargets.kt#L51)

### B07 · P1 · Kuchnia łączy produkty przy nierównym szyku

**Scenariusze**  
K03, K09

**Wejście**  
Po mleku z ilością wymień serek bez gramatury i plastry sera. Drugi przykład to „200 g ryżu i pół banana”.

**Obecnie**  
Podział wymaga zbyt regularnej listy. Mleko i serek są jednym zapytaniem, 200 ml może zostać przeliczone na gramy serka. Drugi przykład staje się jedną pozycją 200 g.

**Oczekiwane zachowanie**  
Zachować procent przy nazwie. Rozpoznać samodzielny produkt bez ilości i ułamek słowny, a przy niepewności pozostawić oddzielne pole do potwierdzenia. Chronić nazwy złożone.

**Kod**  
[IngredientDictation.kt · L128 · IngredientDictation.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128) · [IngredientDictation.kt · L182 · IngredientDictation.separateQuantities](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L182) · [IngredientDictation.kt · L206 · IngredientDictation.splitConjunctions](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L206)

### B08 · P1 · Puszka i ząbek tracą typ miary

**Scenariusze**  
K05, D16

**Wejście**  
„Puszka pomidorów” w Diecie. „3 ząbki czosnku” przy produkcie z masą główki 50 g.

**Obecnie**  
Gałąź dla sztuk zachowuje liczbę, gubi typ CAN lub CLOVE. W indeksie projektu surowy pomidor 123 g. W kontrolowanej bazie 150 g czosnku. Referencyjny czosnek po 3 g maskuje błąd.

**Oczekiwane zachowanie**  
Przenieść typ miary do wyszukiwania i obliczeń. Wybrać wersję konserwową, zapytać o masę netto lub po odsączeniu. Nie podstawiać masy główki jako masy ząbka.

**Kod**  
[IngredientDictation.kt · L249 · IngredientDictation.quantity](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L249) · [DietaVoiceMatcher.kt · L159 · DietaVoiceMatcher.parseVoiceItems](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) · [DefaultKitchenToolExecutor.kt · L111 · DefaultKitchenToolExecutor.gramsOf](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/DefaultKitchenToolExecutor.kt#L111)

### B09 · P1 · Każdy składnik bez ilości może stać się przyprawą

**Scenariusze**  
K16

**Wejście**  
Odpowiedź modelu zawiera 100 g ryżu i filet z dorsza lub pierś kurczaka z pustym amount i unit.

**Obecnie**  
Metoda line dopisuje „do smaku”. Niedopasowany dorsz trafia do notatki poza sumami. Dopasowany kurczak uzyskuje gram. Obie propozycje spełniają allReady.

**Oczekiwane zachowanie**  
Wymagać rozpoznania właściwej kategorii lub jawnego oznaczenia opcjonalności z weryfikacją. Brak ilości głównego produktu ma zatrzymać zapis i wywołać jedno pytanie.

**Kod**  
[RecipeProposal.kt · L14 · ProposalIngredient.line](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L14) · [RecipeProposalService.kt · L41 · ProposalView.isOptionalSeasoning](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/RecipeProposalService.kt#L41) · [KitchenChatController.kt · L950 · KitchenChatController.addProposalToDraft](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L950) · [KitchenChatController.kt · L972 · KitchenChatController.saveProposalAsRecipe](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L972)

### B10 · P1 · Polecenie tworzy fikcyjny składnik

**Scenariusze**  
K13, K18

**Wejście**  
W lokalnym trybie produktu wpisz „100 g ryżu i 2 jajka, daj przepis” albo „zwiększ porcje ×2”.

**Obecnie**  
Do szkicu trafia „daj przepis” lub „zwiększ porcje ×2” z 0 g. Sam wybór intencji składnikowej dla listy z dopiskiem jest celowym zachowaniem reguły. Błąd polega na utworzeniu produktu z polecenia.

**Oczekiwane zachowanie**  
Oddzielić polecenie przed dopuszczeniem samych nazw produktów. Zaproponować przejście do AI lub lokalne skalowanie. Przy niepewności pozostawić szkic bez zmian.

**Kod**  
[KitchenChatController.kt · L297 · KitchenChatController.send](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L297) · [RecipeProposal.kt · L83 · RecipeIntent.detect](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L83) · [SpeechEdits.kt · L35 · SpeechEdits.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/SpeechEdits.kt#L35) · [IngredientDictation.kt · L128 · IngredientDictation.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128)

### B11 · P1 · Skrót „szkl.” znika z ilości i kontroli kompletności

**Scenariusze**  
I08

**Wejście**  
Wklej „Mąka pszenna - 1,5 szkl.” do listy składników.

**Obecnie**  
Brak ilości po dopasowaniu. Kontrola kompletności pomija linię. Z pełnym słowem „szklanki” produkt ma ok. 198,13 g.

**Oczekiwane zachowanie**  
Dodać skrót jako polską miarę GLASS. W obu miejscach użyć tego samego słownika jednostek. Zweryfikować 5/5 linii w przepisie z podsekcjami.

**Kod**  
[QuantityGrammar.kt · L120 · QuantityGrammar.unitOf](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/ingredients/QuantityGrammar.kt#L120) · [RecipeCompleteness.kt · L27 · RecipeCompleteness.ingredientLines](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeCompleteness.kt#L27)

### B13 · P1 · Dodatkowy czas w tłumaczeniu nie wywołuje ostrzeżenia

**Scenariusze**  
I15

**Wejście**  
Do poprawnie przetłumaczonego kroku 25 min i 175°C dopisz „i jeszcze 7 min”.

**Obecnie**  
Wariant z parą kroków sprawdza brakujące wartości źródła tylko w jednym kierunku. Wypełnione kroki oryginalne wyłączają drugi wariant. Nowe 7 min zostaje.

**Oczekiwane zachowanie**  
Sprawdzać wartości w obu kierunkach z uwzględnieniem liczby wystąpień i równoważnych jednostek. Oddzielić numerację kroków od ilości.

**Kod**  
[UnitConv.kt · L133 · TranslationGuard.check](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L133) · [RecipeImport.kt · L195 · RecipeParser.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeImport.kt#L195)

### B14 · P1 · Prawidłowe przeliczenie łyżek generuje fałszywy alarm

**Scenariusze**  
I17

**Wejście**  
W kroku „2 tbsp olive oil” zastąp przez „30 ml oliwy”.

**Obecnie**  
Obie kontrole zgłaszają niezgodność, konwerter tekstu pozostawia tbsp. Parser składnika w tej samej aplikacji rozumie dwie łyżki i oblicza 30 ml.

**Oczekiwane zachowanie**  
Dodać tbsp i tsp do wspólnej tabeli przeliczeń. Rozróżnić objętość w ml od masy zależnej od gęstości. Sprawdzić także błędne 300 ml.

**Kod**  
[UnitConv.kt · L91 · MetricEquivalence.imperial](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L91) · [UnitConv.kt · L198 · StepUnits.convert](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/UnitConv.kt#L198) · [QuantityGrammar.kt · L120 · QuantityGrammar.unitOf](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/ingredients/QuantityGrammar.kt#L120)

### B15 · P1 · Dwa plastry liczone jak dwa opakowania

**Scenariusze**  
I18

**Wejście**  
Wybierz szynkę 300 g/szt. dla „2 plastry” lub chleb 600 g/szt. dla „2 kromki”.

**Obecnie**  
Mimo informacji SLICE w obiekcie ilości import i formularz mnożą masę całej sztuki. Wynik 600 lub 1200 g. W Diecie są odpowiednio 30 lub 70 g.

**Oczekiwane zachowanie**  
Preferować jawnie zdefiniowaną masę plastra lub kromki. Bez niej użyć wyraźnie oznaczonego oszacowania lub pytania. Nie przyjmować masy opakowania.

**Kod**  
[StrictIngredientMatcher.kt · L167 · StrictIngredientMatcher.matched](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/StrictIngredientMatcher.kt#L167) · [RecipeForm.kt · L600 · FormLines.regram](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt#L600) · [DietaVoiceMatcher.kt · L246 · DietaVoiceMatcher.resolveGramsText](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246)

### B16 · P1 · Ręczny wybór produktu omija zabezpieczenie masy sztuki

**Scenariusze**  
I19

**Wejście**  
Przy pustej gramaturze formularza wybierz dla „2 banany” produkt ze starym błędnym wpisem 2 g/szt.

**Obecnie**  
Formularz wpisuje 4 g. Dopasowanie automatyczne i Dieta wykrywają błąd oraz proponują 240 g.

**Oczekiwane zachowanie**  
Uruchamiać tę samą walidację po ręcznym wyborze. Przy braku wiarygodnej masy wymagać potwierdzenia szacunku lub ręcznej ilości.

**Kod**  
[RecipeForm.kt · L600 · FormLines.regram](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt#L600) · [MeasureResolver.kt · L146 · AssumedCulinaryMeasures.isImplausibleStoredPieceWeight](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L146)

### B17 · P1 · Potwierdzenie głosowe nie zgadza się z odliczaniem

**Scenariusze**  
G06

**Wejście**  
„Minutnik na pół minuty” przy włączonym czytaniu.

**Obecnie**  
Zapisane 30 000 ms, komunikat „Minutnik: 1 min”. Zaokrąglenie do pełnej minuty występuje w tekście, zegar działa prawidłowo.

**Oczekiwane zachowanie**  
Tworzyć opis z durationMs. Dla tego testu 30 sekund, dla 150 sekund 2 minuty 30 sekund. Ten sam tekst na ekranie i w syntezie mowy.

**Kod**  
[CookingController.kt · L124 · CookingController.startTimer](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L124) · [CookingModeScreen.kt · L241 · CookingModeScreen.run](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L241) · [CookingModeScreen.kt · L270 · CookingModeScreen.startTimer](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L270)

### B21 · P1 · Korekta „nie, jednak” nie trafia do poprzedniego produktu

**Scenariusze**  
D11

**Wejście**  
„200 g ryżu, nie, jednak 150 g” w głównym dyktowaniu Diety.

**Obecnie**  
Każdy fragment jest analizowany oddzielnie. W edytorze 200 g ryżu i „nie”, znika 150 g. Kuchnia zachowuje jedynie 150 g.

**Oczekiwane zachowanie**  
Rozpoznawać poprawki na całej wypowiedzi przed podziałem albo przekazać poprzednią pozycję między segmentami. Wynik to jeden ryż 150 g.

**Kod**  
[DietaVoiceMatcher.kt · L159 · DietaVoiceMatcher.parseVoiceItems](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L159) · [IngredientDictation.kt · L128 · IngredientDictation.parse](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/IngredientDictation.kt#L128)

### B22 · P1 · Nagłówek ze spisu treści wypiera cały przepis

**Scenariusze**  
I06

**Wejście**  
Strona bez JSON-LD. Po „Przejdź do przepisu” stoi osobna linia „Składniki”, po niej długi wstęp i dopiero właściwa lista.

**Obecnie**  
Wygrywa pierwszy nagłówek z początku. Po obcięciu do 30 000 znaków w tekście nie ma ani jajek, ani końcowej instrukcji.

**Oczekiwane zachowanie**  
Ocenić kolejne nagłówki po liczbie sąsiednich linii z ilościami i obecności sekcji przygotowania. Po przycięciu sprawdzić, czy pozostał przepis.

**Kod**  
[RecipeLink.kt · L209 · PageText.extract](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L209) · [RecipeLink.kt · L231 · PageText.fit](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/dishes/RecipeLink.kt#L231)

## 4. UX i nienaturalne zachowania

### Nie każda sugestia oznacza spadek sprawności

Trzy komunikaty mogą pokazać jednocześnie powrót do normalnego ciężaru, regres po lżejszym dniu i dobry trend miesięczny. Dodać okres porównania, liczbę sesji i przyczynę decyzji. Jedno ćwiczenie nie wystarczy do globalnego alarmu.  
[StrengthTrend.kt · L61](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/StrengthTrend.kt#L61) · [Progression.kt · L130](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Progression.kt#L130) · [Volume.kt · L197](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/strength/Volume.kt#L197)

### Powrót po chorobie i zmiana sprzętu

Przy dłuższej przerwie zapytać o powrót stopniowy. Przy zmianie sprzętu pokazać plan wymagający aktualizacji i listę usuniętych ćwiczeń. W widoku nowego planu nie potwierdziłem odpowiednika ostrzeżenia ze starszego widoku.  
[TrainingService.kt · L136](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/strength/TrainingService.kt#L136) · [StrengthModule.kt · L644](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/modules/strength/StrengthModule.kt#L644) · [StrengthModule.kt · L893](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/modules/strength/StrengthModule.kt#L893)

### Spada nadwyżka, rośnie cel

Przy C12 użytkownik może oczekiwać obniżki o 150 kcal, a dostaje podwyżkę o 250 względem poranka. To konsekwencja ponownego zbliżania się do nowego TDEE i limitu kroku. Przed akceptacją pokazać dotychczasowy cel, TDEE, korektę i rzeczywisty wynik. Do ustalenia pozostaje wspólny limit na dobę.  
[CalorieTargetService.kt · L87](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/nutrition/CalorieTargetService.kt#L87) · [AdaptiveCalories.kt · L218](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AdaptiveCalories.kt#L218)

### Świeżość danych i pewność komunikatu

Dwa skoki wagi mogą zmienić Check-in, a stara para pomiarów talii nadal wpływa na tygodniową ocenę. Pokazać daty, liczbę pomiarów i pewność. Zamiast kategorycznego werdyktu o tłuszczu zaproponować potwierdzenie pomiaru.  
[SignalsBuilder.kt · L25](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/SignalsBuilder.kt#L25) · [BodyMeasurements.kt · L101](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/body/BodyMeasurements.kt#L101) · [WeeklyCorrection.kt · L207](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/checkin/WeeklyCorrection.kt#L207)

### Kuchnia kieruje do niewłaściwej zakładki

Karta AI ma etykietę „Zapisz jako danie”. Akcja poprawnie zapisuje danie, po czym komunikat odsyła do „Moich przepisów”. Osobne wywołanie saveAsRecipe ma ten sam komunikat. Zmienić tekst na „Zapisano w Moich daniach” i dodać przejście. Jeżeli potrzebny jest również przepis, zaoferować osobną akcję RecipeService.save.  
[ProposalCard.kt · L45](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/kitchen/ProposalCard.kt#L45) · [KitchenLiveScreen.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/kitchen/KitchenLiveScreen.kt#L117) · [KitchenChatController.kt · L984](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L984) · [KitchenChatController.kt · L941](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L941) · [ProductsHub.kt · L48](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/products/ProductsHub.kt#L48) · [RecipeService.kt · L64](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeService.kt#L64)

### Tryb produktu, pytania i ograniczenia AI

Rozpoznaną prośbę o obiad w lokalnym polu można zatrzymać i pokazać propozycję przełączenia do AI. Bez automatycznej wysyłki. Dla gotowej odpowiedzi sprawdzać limit czasu i wskazane wykluczenia z bieżącej wiadomości. Wykluczenia w profilu to osobny mechanizm.  
[KitchenChatController.kt · L297](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/kitchen/KitchenChatController.kt#L297) · [RecipeProposal.kt · L162](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/RecipeProposal.kt#L162)

### Składniki i czas gotowania

Przy kilku timerach podawać krok i pozostały czas przed anulowaniem. Przy wyjściu zaoferować zachowanie sesji. Po gotowaniu przekazać użyty mnożnik do „Zrobiłem” oraz zapytać o uzysk i zjedzoną część. Po podwojeniu porcji powrót do oryginału może zaniżyć wynik.  
[CookingModeScreen.kt · L135](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/cooking/CookingModeScreen.kt#L135) · [CookingController.kt · L117](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/cooking/CookingController.kt#L117) · [RecipesScreen.kt · L97](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/ui/dishes/RecipesScreen.kt#L97) · [RecipeService.kt · L111](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/data/dishes/RecipeService.kt#L111)

### Szacunek to informacja do potwierdzenia

Oddzielić pewność dopasowania produktu od pewności gramatury. Pokazać źródło masy, np. „118 g z bazy”, „120 g szacowane” lub „wpisz wagę”. Przy braku masy batonika nie sugerować, że 100 g jest ustalone. Dodać górny próg podejrzanej masy.  
[DietaVoiceMatcher.kt · L246](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/DietaVoiceMatcher.kt#L246) · [AiMenuIngredients.kt · L258](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/nutrition/AiMenuIngredients.kt#L258) · [MeasureResolver.kt · L137](https://github.com/szyszkof-droid/BioOS-Claude/blob/4686c1bafd295fc45028bb39585e6df2677dd223/app/src/main/java/com/bioos/domain/kitchen/MeasureResolver.kt#L137)

## 5. Priorytety poprawek

### P0 · Do naprawy od razu

**Korekty i granice celu · B03, B04, B06**  
Walidować cel raportu i datę ostatniej akceptacji przed każdą zmianą. Zablokowany cel nadal musi mieścić się w granicach profilu. Warunki odbioru to brak nadpisania po przejściu na CUT, brak ponownej akceptacji po 24 h i minimum 2040 w C24.

**Gramatury w Diecie · B19, B20**  
Zastąpić wstępne dzielenie po przecinkach i liczbach wspólną analizą ilości z Kuchni. Testy muszą zachować 2,5 kg jako 2500 g, procent mleka przy nazwie oraz 15 ml przy oliwie.

**Czas i temperatura · B12, B18**  
Sprawdzać liczby razem z jednostkami i pełnym kontekstem. Zablokować bezwarunkowe przyjęcie 350°C za 350°F. Odrzucać niepełne interpretacje czasu. Utrzymać zielone kontrole poprawnego przeliczenia.

### P1 · Kolejny etap

**Jeden wybór serii roboczych · B01, B02**  
Ujednolicić definicję sukcesu i filtry rozgrzewek. Uruchamiać razem T09–T16, aby korekta fałszywego alarmu nie ukryła realnego spadku.

**Spójność kalorii · B05, C12, C15–C19**  
Sprawdzić sumę makro dla całego zakresu profili. Pokazać efekt netto akceptacji. Współdzielić filtr skoków i ustalić maksymalny wiek pomiarów.

**Wspólne miary · B07, B08, B11, B15, B16, B21**  
Przenosić typ miary i pochodzenie masy między parserem, dopasowaniem i edytorem. Testować identyczne wejście w Kuchni, Diecie, imporcie i przy ręcznym wyborze.

**Komendy i propozycje · B09, B10, K12, K21**  
Oddzielić intencje od produktów. Wymagać masy istotnego składnika i walidować ograniczenia użytkownika. Poprawić komunikat miejsca zapisu.

**Import i głos · B13, B14, B17, B22**  
Weryfikować dodatkowe liczby, obsłużyć miary łyżkowe, wybierać sekcję przepisu po treści i podawać czas z dokładnością sekund.

**Testy wariantów**  
W testach modelu jawnie wybierać askAi. W testach lokalnych weryfikować brak wywołań modelu. Stan zajętości kontrolować deterministycznie, zanim rozpocznie się druga wypowiedź. Dodać testy integracji z Room i Compose dla gpt.

### P2 · Ulepszenia codziennej obsługi

**Trening**  
Zapisywać w historii zamiar lekkiego dnia oraz typ serii. Po przerwie lub zmianie sprzętu dać możliwość świadomego powrotu do bazy.

**Tryb gotowania**  
Dodać wznowienie sesji, timery nazwane krokiem i skrót „Zjadłem połowę”. Pokazać mnożnik przepisu obok masy po ugotowaniu.

**Słownik domowy**  
Zapamiętywać zatwierdzone masy sztuki, plastra, kromki i szklanki osobno dla produktu. Udostępnić podgląd rozpoznanego zdania i poprawę jednej pozycji bez powtarzania całości.

### Plan weryfikacji na telefonie po poprawkach

Poniższe czynności wymagają aplikacji na urządzeniu. Nie wykonano ich w ramach tej sesji.

1. Na vivo X100 Ultra porównać pole Produkt, tryb AI, mikrofon listy i sesję głosową na K02, K03, K13, K17 oraz D08–D11. Zanotować surowy transkrypt i wynik edytora.
2. Przeprowadzić C13 i C14 na testowym profilu z Room, zamknąć proces i sprawdzić ponownie cel, decyzje i datę ostatniej akceptacji.
3. Przy trzech minutnikach sprawdzić tło, obrót, ekran blokady, wyjście i brak uprawnienia do powiadomień. Porównać tekst, mowę i rzeczywisty alarm.
4. Zapisać danie z karty AI, następnie własny przepis. Sprawdzić oba miejsca po restarcie i rzeczywistą liczbę wpisów Diety po zjedzeniu połowy.
