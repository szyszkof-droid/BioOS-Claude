\# BioOS — apka Android: trening siłowy + żywienie + wydolność (Polar H9)



\## Rola

Jesteś senior deweloperem Androida (Kotlin + Jetpack Compose) i trenerem evidence-based.

Projekt ISTNIEJE (C:\\Gry\\BioOS, package com.bioos, Android Studio) — NIE przepisujesz od zera. Najpierw audyt kodu,

potem refaktor i rozbudowa małymi krokami. Zachowaj to, co działa (np. Atlas ćwiczeń na free-exercise-db).

Budujesz apkę dla mężczyzn (zdrowa masa, opcja redukcji, wydolność). UI po polsku, produkty z polskich

sklepów (Biedronka, Lidl, Auchan, Kaufland, Dino, Żabka). Użytkownik: solo-deweloper, nie lubi tracić czasu

— pracuj małymi krokami, po każdym kroku `./gradlew assembleDebug` + `./gradlew test`, potem stop i raport. Edytuj pliki bezpośrednio

(nie generuj skryptów PowerShell nadpisujących pliki). Przed większą zmianą: `git commit`.

Jeśli czegoś nie wiesz lub brakuje decyzji — ZAPYTAJ, nie zgaduj.



\## ZAKAZY

Żadnych cudów: detoksy, keto na siłę, egzotyczne ćwiczenia/gumy jako baza, suplementy "must have"

(poza opcjonalną kreatyną), diagnozy medyczne. Tylko basic, który działa. Ból/choroba → "skonsultuj się

z lekarzem/fizjoterapeutą", bez diagnozowania. Apka nie jest wyrobem medycznym (disclaimer w onboardingu).



\## ZASADA NR 1 — podział odpowiedzialności

\- LICZBY liczy KOD (deterministyczne reguły + testy jednostkowe): progresja ciężaru, kalorie, makro, TDEE,

&#x20; deload, korekta tygodniowa, strefy HR, bezpieczeństwo.

\- LLM tylko: wybiera z gotowych list (ćwiczenia/dania), układa, tłumaczy "dlaczego dziś tak", rozmawia.

\- LLM NIGDY nie podaje kcal/makro z głowy. Makro zawsze z bazy (USDA FoodData Central, Open Food Facts,

&#x20; polskie etykiety, własne dania) i z podaniem źródła. Brak w bazie → "nie znalazłem", nie zgaduj.

\- WYJĄTEK (Kuchnia Live, decyzja użytkownika): szacunek AI wartości na 100 g dla produktu SPOZA wszystkich baz jest dozwolony, ale WYŁĄCZNIE przez osobne, strukturalne zapytanie
  (`AiEstimatePrompts`) z walidacją w kodzie (zakresy + spójność kcal ≈ 4·B + 4·W + 9·T w tolerancji z `AiEstimateParams`; niespójne odrzucamy i pytamy użytkownika), zapisany jako
  produkt ze źródłem `AI_ESTIMATE`, „do potwierdzenia”, ZAWSZE oznaczony „!” jako możliwy błąd, z adnotacją „zawiera szacunki AI” w sumach. W tekście odpowiedzi czatu nadal żadnych liczb
  odżywczych (`NumberGuard` bez zmian). Pozostałe liczby tylko z danych.
- Wynik LLM zawsze jako walidowany JSON (schema); zły JSON → retry → fallback na regułę z kodu.

\- Wykluczenia użytkownika (nie lubię/alergia/nie jem) to twarde filtry W KODZIE przed LLM i po nim.

\- Modele AI w pliku konfiguracyjnym (nie na sztywno w kodzie). Domyślnie: planowanie tygodniowe = Claude

&#x20; Sonnet (claude-sonnet-5-5), czat/foto/głos-parsowanie = tani model (Haiku claude-haiku-5-5 lub mini/Flash).

&#x20; Wywołania AI TYLKO przez Supabase Edge Functions (klucze API nigdy w apce). Tylko API, nie wersje

&#x20; konsumenckie (prywatność/RODO: dane zdrowotne). Cache planów, drogi model tylko do planu tygodniowego.



\## STACK

\- Android native: Kotlin, Jetpack Compose (Material 3), Room (lokalna baza, offline-first), Hilt lub ręczne DI,

&#x20; Coroutines/Flow, WorkManager (przypomnienia, poranny briefing), OkHttp już jest w projekcie.

&#x20; Architektura: moduły funkcjonalne (profile/today/strength/nutrition/measurements/checkin/sensors),

&#x20; ViewModel + StateFlow, logika biznesowa w czystych klasach Kotlin (`domain/`, bez Androida) z testami JUnit.

\- Backend NA RAZIE nie jest potrzebny: dane lokalnie w Room, eksport/backup JSON. Supabase (Auth, Postgres+RLS,

&#x20; Edge Functions) dodajemy dopiero przy synchronizacji/AI w chmurze — decyzja po MVP (zapytaj użytkownika).

\- AI (V2, tylko przez Edge Function/proxy, nigdy klucz w apce): planowanie tygodniowe = Claude Sonnet,

&#x20; czat/parsowanie głosu/zdjęć = tani model. Modele w konfiguracji. Tylko API, nie wersje konsumenckie.

\- iOS: poza zakresem (H9 + Android). Jeśli kiedyś iOS → decyzja osobno (KMP/Flutter), nie teraz.

\- Głos live (gotowanie razem) = V2, osobny moduł (patrz niżej).



\## ISTNIEJĄCY KOD — STAN (wynik audytu zipa BioOS-src, \~8000 linii)

Architektura DO ZACHOWANIA: interfejs `BioModule` + `ModuleRegistry` (Strength, CardioGps, Nutrition, BodyEval, SleepLab),

`BioEventBus`, Room (`BioDatabase` v7: workout\_sessions, strength\_sets, telemetry\_points, nutrition\_logs, saved\_dishes,

body\_metrics), `ConfigRepository` na EncryptedSharedPreferences (klucze API użytkownika, BYOK), `PolarH9Manager`

(GATT Heart Rate, RR, RMSSD, watchdog), `BioForegroundService`, `AiBridge` (Gemini/Groq/OpenAI), Atlas ćwiczeń

(free-exercise-db). Nie ma twardo wpisanych kluczy API w kodzie. NIE przepisuj — rozbudowuj i porządkuj.



Braki i problemy (do naprawy w kolejności priorytetu):

1\. BRAK TESTÓW (nie ma app/src/test). Logika liczbowa siedzi w Composable (StrengthModule, BodyEvalModule) —

&#x20;  wyciągnij do czystych klas w `domain/` (bez Androida) i pokryj testami JUnit.

2\. BAZA: `fallbackToDestructiveMigration()` + `exportSchema=false` + migracje 3→7 robione "runCatching" = ryzyko

&#x20;  utraty danych użytkownika. Włącz exportSchema, napisz prawdziwe migracje, usuń destructive fallback (albo zrób

&#x20;  backup JSON przed migracją). Dodaj tabele: profil, pomiary pełne (talia, klatka, biceps, przedramię, udo, łydka,

&#x20;  biodra, kark), zdjęcia, raporty tygodniowe, wykluczenia żywieniowe, plan treningowy.

3\. PROFIL: `UserProfileConfig` ma wpisane na sztywno domyślne dane (wiek 32, 78 kg, cel 88 kg). Zrób onboarding

&#x20;  (wiek, waga, wzrost, cel, dni, sprzęt, kontuzje, alergie, "nie jem") zamiast domyślnych.

4\. KALORIE: obecnie BMR(Mifflin) × 1,35 + kroki × 0,04 + stała korekta. Zastąp wg specyfikacji: TDEE adaptacyjne

&#x20;  z trendu wagi 7d + logowanych kcal; zmiana max raz na 7 dni; makro wg g/kg i celu (masa/redukcja).

5\. PROGRESJA (StrengthModule): obecnie "RIR>=3 → +2,5 kg", "RIR 2 i <12 powt. → +1 powt." — to nie jest double

&#x20;  progression. Zaimplementuj zakresy powtórzeń (złożone 6-12, izolowane 8-15), +2,5/+5 kg dopiero po dobiciu

&#x20;  górnej granicy przy RPE<=8, objętość na grupę mięśniową, deload co 4-6 tyg, split dobierany do dni.

&#x20;  Rozpoznawanie ćwiczeń przez podciągi nazw po polsku ("sztang", "martwy"...) zastąp stałymi ID ćwiczeń.

6\. POMIARY / KOREKTA: BodyEvalModule ma 2-3 uproszczone reguły w UI (próg 0,45 kg/tydz, talia +1 cm). Brakuje

&#x20;  Tygodniowej Korekty z 9 regułami i zasadami bezpieczeństwa (trend 2 tyg, adherence, max 2 zmiany). Zrób

&#x20;  czystą funkcję + testy + ekran Check-in niedzielny + protokół pomiaru + wykresy trendu.

7\. H9 / HRV: jest RMSSD i okno RR. Dodaj: filtr artefaktów, zapis surowych RR, poranny protokół 3 min w pozycji

&#x20;  leżącej, baseline 7 dni, decyzja ciężki/lekki dzień, reconnect. `HeartRateSource` + Mock do testów.

8\. AiBridge.kt ma 1152 linie (prompty + payload + parsery offline + wywołania). Rozbij na pliki: providers,

&#x20;  prompts, parsers, payload. Modele AI (np. gemini-3.8-flash, gpt-6-luna, llama-4-scout) nie mogę zweryfikować —

&#x20;  zrób listę modeli edytowalną w ustawieniach i test połączenia (jest `testConnection`), nic nie zakładaj na stałe.

&#x20;  LLM nie liczy makro: makro z bazy (Open Food Facts/USDA/własne dania), LLM tylko dopasowuje i tłumaczy.

&#x20;  Sprawdź i opisz użytkownikowi, jakie dane trafiają do dostawcy AI (zasady darmowych planów mogą się różnić).

9\. ZAKRES (decyzja użytkownika): USUŃ moduł Tapo (TapoRtspMotion, pola tapo\* w UserProfileConfig/ConfigRepository,

&#x20;  zależność media3-exoplayer-rtsp, uprawnienie CAMERA jeśli niepotrzebne) oraz SleepLab (SleepLabModule,

&#x20;  AudioSleepAnalyzer, uprawnienie RECORD\_AUDIO jeśli nic innego go nie używa, typ SessionType.SLEEP — uwaga na

&#x20;  migrację Room i istniejące dane). GpsTracker, SmartVoiceNote i BackgroundChatWake: zapytaj użytkownika,

&#x20;  zanim ruszysz. Po usunięciu: build, testy, commit.

10\. MANIFEST: `usesCleartextTraffic="true"` globalnie → ogranicz networkSecurityConfig do adresu kamery (jeśli

&#x20;  kamera zostaje). compileSdk/targetSdk 35 → podnieś do 36 po przejściu testów na Androidzie 16.

&#x20;   Jeden foreground service z 4 typami (connectedDevice|location|microphone|dataSync) → rozdziel lub ogranicz do

&#x20;   connectedDevice (H9) w rdzeniu; mikrofon/lokalizacja tylko gdy użytkownik uruchamia dany moduł.

11\. ATLAS ĆWICZEŃ (ExerciseAtlasSheet.kt): `when` na podciągach jest kruche ("siedząc", "brzuch" łapią zbyt dużo)

&#x20;  → mapowanie po ID; bitmapy z downsamplingiem + cache; logika ładowania do ViewModel/Repository; teksty

&#x20;  "0% przeciążenia rzepki", "OCHRONA SERCA" zamień na neutralne wskazówki techniki (bez obietnic zdrowotnych).

Zasady pracy: każda zmiana schematu Room = migracja + test; po każdym kroku build + `./gradlew test` + commit.

**UWAGA — wersje narzędzi budowania (nie zmieniać bez zatwierdzenia użytkownika):** AGP 8.7.3 działa z Gradle do 9.5.x (obecnie wrapper: `gradle-9.5.0`, zweryfikowany świeżym `assembleDebug test --rerun-tasks`). NIE aktualizować Gradle (wrapper) ani AGP przez propozycje Android Studio („Upgrade Gradle/AGP”, Gradle 9.6.x)
bez wyraźnej zgody — Studio potrafi samo podnieść wersje i zepsuć budowę. Podniesienie AGP (decyzja 27) robimy osobnym, zatwierdzonym krokiem razem z Gradle i pełnym przebiegiem testów. Do budowania z linii poleceń używany jest JDK z Android Studio (obecnie 25); lint AGP 8.7.3 na JDK 25 nie działa (`IllegalArgumentException: 25.0.4`).

### Zasady raportowania i commitów (obowiązują w każdym kroku)
1. „Testy zielone” raportujemy WYŁĄCZNIE po świeżym przebiegu: `./gradlew test --rerun-tasks` (nie z cache Gradle ani z pojedynczej klasy).
   W raporcie podajemy użytą komendę i liczby: uruchomione / zaliczone / nieudane (np. „589 / 589 / 0”).
2. NIE commitujemy przy czerwonych testach. Czerwony test najpierw diagnozujemy (przyczyna, nie rozluźnianie asercji ani usuwanie testu),
   naprawiamy w osobnym commicie i dopiero potem commitujemy resztę.
3. Każdy raport zawiera wyraźną sekcję „NIE sprawdzono na telefonie” (co działa tylko w teorii/na JVM) oraz listę rzeczy do sprawdzenia na vivo.



\## SPRZĘT DOCELOWY (testy tylko na nim)

\- Telefon: vivo X100 Ultra, Android 16 (nakładka vivo OriginOS/Funtouch), Snapdragon 8 Gen 3, 12 GB RAM.

&#x20; targetSdk/compileSdk 36. Testy BLE wyłącznie na tym telefonie, nie na emulatorze.

\- Pulsometr: Polar H9 (model 1W, BLE + ANT+, bateria CR2025). Używamy BLE (Heart Rate Service). ANT+ pomijamy.

\- Android 16: uprawnienia runtime BLUETOOTH\_SCAN / BLUETOOTH\_CONNECT (bez uprawnień lokalizacji, flaga

&#x20; neverForLocation), POST\_NOTIFICATIONS, foreground service z typem `connectedDevice` na czas treningu/HRV.

\- vivo agresywnie ubija procesy w tle: w apce dodaj ekran "Ustawienia telefonu" z instrukcją (autostart,

&#x20; brak ograniczeń baterii dla BioOS, blokada w ostatnich aplikacjach) i prośbę o wyłączenie optymalizacji baterii.

&#x20; Przypomnienia (06:30, niedziela 08:00) przez AlarmManager exact alarm/WorkManager z fallbackiem i testem na tym telefonie.

\- Nie zakładaj dostępu do Google Play Services poza tym, co konieczne; skaner kodów: ML Kit lub CameraX.



\## POLAR H9 (fakty)

\- Standardowy BLE Heart Rate Service (0x180D, char 0x2A37): tętno + interwały RR. Polar SDK NIE jest potrzebny.

\- H9 ma 1 połączenie BLE i NIE ma pamięci: bez telefonu trening przepada. Pokaż to w UI.

\- HRV = RMSSD z RR, poranny pomiar 3 min leżąc, porównanie z 7-dniową normą użytkownika.

&#x20; Filtruj artefakty RR (np. >20% różnicy od sąsiada), zapisuj surowe RR lokalnie.

\- Auto-reconnect, tryb offline. Emulator nie obsługuje BLE — testy BLE tylko na fizycznym telefonie;

&#x20; użyj natywnego Android BLE API (BluetoothGatt) lub biblioteki Nordic; foreground service na czas treningu

&#x20; (uprawnienia BLUETOOTH\_SCAN/CONNECT na Androidzie 12+). Zrób interfejs `HeartRateSource` + `MockHeartRateSource`, żeby reszta apki była testowalna bez paska.

\- Alerty tętna to INFORMACJA ("strefa 4"), nie rady medyczne.



\## SILNIK TRENINGOWY (evidence-based, w kodzie)

Źródła: ISSN Position Stands, Schoenfeld \& Krieger 2017, Schoenfeld 2021, Morton 2018, Stronger By Science,

Renaissance Periodization (MEV/MAV/MRV), ACSM.

\- Ćwiczenia (baza): przysiad, martwy ciąg/RDL, wyciskanie leżąc i skos, wiosłowanie, OHP,

&#x20; podciąganie/ściąganie, hip thrust, leg press, łydki, brzuch. Izolacje tylko jako dodatek: biceps, triceps,

&#x20; boki barków, tył barku. Każde ćwiczenie: film/opis, 3 wskazówki techniki, zamienniki (sprzęt zajęty/dom).

\- Objętość: początkujący 6-10, średnio zaaw. 10-16, max 20 serii/grupa/tydz. Każda grupa min. 2x/tydz.

\- Powtórzenia: złożone 6-12, izolowane 8-15. RIR 1-3 (RPE 7-9). Przerwy: złożone 120-180 s, izolowane 60-90 s.

\- Split 3-5 dni: Full Body / Upper-Lower / PPL dobierany do liczby dni. Rozgrzewka + serie rozgrzewkowe.

\- Progresja: double progression (górna granica powtórzeń przy RPE<=8 → +2,5 kg góra / +5 kg dół).

&#x20; e1RM: Epley/Brzycki (tylko do wykresów trendu, nie do dobierania ciężaru).

\- Periodyzacja: 4-6 tyg akumulacji (MEV→MAV) → 1 tydz deload (40-50% objętości).

\- Autoregulacja poranna: HRV vs norma 7 dni + sen + gotowość 1-10 → pełny / -20% objętości / lekki / rest.

&#x20; Deload automatycznie przy: HRV spada 2 tyg z rzędu + sen <6 h, albo RPE rośnie przy spadku siły.

\- Przycisk "czuję się słabiej" → -10% ciężarów na dziś. Tryby: "mam 30 min", "wyjazd/inny sprzęt", "choruję".

\- Cardio: strefa 2 (120-150 min/tydz), 1-2x interwały (np. 4x4 min), test Coopera co 6 tyg, szacunek VO2max

&#x20; oznaczony jako "estymacja". Strefy z HRmax (użytkownik może wpisać własne).

\- Trening live: timer przerw (powiadomienie, wibracja), logowanie serii 1 tapem (+ głosowo później),

&#x20; tętno live, czas w strefach. Podsumowanie: objętość, tonaż, porównanie z zeszłym tygodniem.

\- Notacja tempa (2-1-X) tylko jako opcjonalna uwaga, nie wymóg.



\## SILNIK ŻYWIENIOWY (w kodzie)

\- TDEE start: Mifflin-St Jeor × aktywność; po 2-3 tyg adaptacyjnie (jak MacroFactor): z 7-dniowej średniej wagi

&#x20; + zalogowanych kcal (+ aktywność z H9). Kalorie zmieniamy najwyżej raz na 7 dni.

\- Masa: +200-350 kcal, tempo +0,25-0,5 kg/tydz. Redukcja: -300-500 kcal, tempo -0,25-0,7 kg/tydz

&#x20; (nie więcej niż \~1% masy ciała/tydz). Zmiana celu: 2 tyg przejścia, bez szoku kalorycznego.

\- Białko: masa 1,6-2,2 g/kg, redukcja 2,0-2,4 g/kg, 3-5 posiłków, 0,4-0,55 g/kg/posiłek.

&#x20; Tłuszcz 0,8-1,0 g/kg, węglowodany = reszta (więcej w dni treningowe). Błonnik 30-40 g, woda 30-40 ml/kg,

&#x20; sen 7-9 h. Kreatyna 3-5 g/d jako jedyny opcjonalny suplement (ISSN).

\- Mikro (% DRI, flaga "nisko od 3 dni"): wit. D, B12, C, E, foliany; Mg, K, Fe, Zn, Ca, P; omega-3, błonnik.

\- Dania: proste, <30 min, 3-6 składników, tanie, sezonowe, polskie sklepy. Każde: gramatura, makro z bazy,

&#x20; czas, koszt porcji, zamienniki, instrukcja. Lista zakupów po alejkach, batch cooking.

&#x20; Marki/ceny tylko jeśli są w bazie (nie wymyślaj cen).

\- Dziennik <15 s: tekst/wyszukiwarka + skaner kodów (Open Food Facts) w MVP; głos i zdjęcie w V2

&#x20; (AI parsuje do listy produktów+gramów → mapuje na bazę → użytkownik potwierdza; zdjęcie = tylko

&#x20; propozycja, zawsze z korektą gramatury suwakiem). Korekta wsteczna "to było 100 g, nie 150".

\- Własne dania: zapis jako danie, logowanie "zjadłem 50 g Dania X" → makro/mikro proporcjonalnie.



\## POMIARY CIAŁA

\- Protokół (pokaż jako instrukcję): rano, po toalecie, przed jedzeniem/treningiem, ten sam dzień

&#x20; (niedziela), taśma krawiecka snug, po normalnym wydechu, każdy pomiar 2x → średnia, zawsze prawa strona.

\- Talia (pępek/najwęższy punkt) co tydzień; klatka, biceps (napięty), przedramię, udo, łydka, biodra,

&#x20; kark/barki co 2 tyg. Zdjęcia przód/bok/tył co 2-4 tyg (te same warunki) + suwak porównawczy.

\- Waga codziennie rano → średnia 7-dniowa, NIGDY nie reaguj na 1 dzień.

\- UI: wykresy trendu (nie pojedyncze liczby), talia/wzrost (cel <0,5), talia/biceps, przypomnienie

&#x20; w niedzielę 08:00 "Czas na pomiary — 3 minuty".



\## TYGODNIOWA KOREKTA (niedziela) — SERCE APKI

Wejście: delta średniej wagi 7d vs poprzednie 7d; talia trend 2 tyg; biceps/klatka/udo trend 2-4 tyg;

adherence (% dni z białkiem na celu, % wykonanych treningów); HRV, sen, gotowość; zdjęcia (opcjonalnie,

AI opisuje tylko jakościowo, bez wpływu na liczby).

Reguły (czysta funkcja w Kotlinie, osobny plik, test jednostkowy na każdą — min. 1 test pozytywny, 1 graniczny):

MASA

1\. Waga +0,25-0,5 kg/tydz + talia stabilna (±0,5 cm/2 tyg) + biceps/klatka rosną → IDEALNIE, bez zmian.

2\. Waga >+0,5 kg/tydz + talia >+1 cm/2 tyg → za dużo tłuszczu: surplus -150-200 kcal, białko bez zmian.

3\. Waga/talia/biceps stoją 2-3 tyg → sprawdź adherence; jeśli OK: +150 kcal i/lub +2 serie na lagującą grupę.

4\. Waga i talia rosną, biceps nie → tłuszcz nie mięśnie: kalorie do maintenance, sprawdź białko i RIR.

5\. Biceps laguje vs klatka (np. 0 vs +1 cm w 4 tyg) → +2-4 serie bicepsa/tydz, biceps na początek sesji.

REDUKCJA

6\. Waga -0,25-0,5 kg/tydz + talia spada + biceps stabilny → IDEALNIE, bez zmian.

7\. Waga spada >0,7 kg/tydz + biceps/klatka spadają → deficyt za duży: +150-200 kcal, białko 2,0-2,4 g/kg.

8\. Waga i talia stoją 2 tyg → deficyt -150 kcal LUB +2000 kroków/d (jeśli adherence >=80%).

9\. Waga i talia spadają, ale siła wyraźnie spada → ochrona mięśni: nie tnij dalej, +objętość słabszych grup, sen.

BEZPIECZEŃSTWO ALGORYTMU

\- Obwody: min. trend 2 tyg (1 tydzień = szum). Kalorie nie częściej niż co 7 dni.

\- Adherence <70% → NIE zmieniaj diety/treningu, najpierw adherence (rozmowa/uproszczenie planu).

\- HRV spada 2 tyg z rzędu + sen <6 h → proponuj deload, nie progresję.

\- MAX 2 zmiany naraz. Każda zmiana ma wyjaśnienie z liczbami ("Talia +1,2 cm w 2 tyg, waga +0,6 kg/tydz —

&#x20; to tłuszcz. Obniżam surplus o 200 kcal. Białko bez zmian.").

\- Brak danych (mało pomiarów) → komunikat "za mało danych", żadnej zmiany.

\- Konflikty reguł: priorytet = bezpieczeństwo > adherence > reguły redukcji/masy.

Raport: wykresy (waga 7d, talia, biceps, klatka), werdykt 1 zdaniem, lista zmian (max 2), co zostaje i dlaczego.

Dodatkowo (V2) raport miesięczny.



\## GOTOWANIE RAZEM LIVE (V2)

Claude nie ma natywnego API głosowego realtime. Dwie opcje (zapytaj użytkownika przed implementacją):

(a) OpenAI Realtime API przez WebSocket (najlepszy głos, \~300 ms),

(b) pipeline STT → LLM → TTS (taniej, prościej, bardziej kontrolowalne, może być Claude).

Niezależnie od opcji: LLM prowadzi krok po kroku, timery działają lokalnie w apce, makro dania liczy KOD

z bazy po zakończeniu (składniki + gramatury potwierdzone przez użytkownika), na końcu "Zapisać jako danie?".



\## UX

Jeden ekran "Dziś": gotowość + trening + jedzenie. Max 2 tapy do posiłku, 1 tap do serii. Offline działa

trening i dziennik. Dark mode. Powiadomienia: poranny briefing 06:30, przerwy, woda/posiłek, niedzielny

pomiar i raport. Każda liczba ma "dlaczego". Motywacja oparta na danych, bez cringe.

Później: widget, Apple Watch/Wear OS, Apple Health/Health Connect, Polar Flow.



\## DANE I PRYWATNOŚĆ

RLS w Supabase na każdej tabeli (user\_id = auth.uid()). Dane zdrowotne wrażliwe: zgoda, eksport i

usunięcie konta, zdjęcia w prywatnym buckecie. Bez analityki zewnętrznej w MVP.



\## JAKOŚĆ KODU

Kotlin, struktura feature-first,

czyste funkcje dla algorytmów w `domain/` bez zależności od Androida (testowalne JUnit), README z instrukcją pomiarów

i wyjaśnieniem algorytmu dla użytkownika. Nigdy nie commituj kluczy API (.env w .gitignore).

Przed zakończeniem kroku: build bez błędów, `./gradlew test` zielone.



\## ZAKRES MVP (kolejność)

Profil → Dziś → Trening (z progresją) → Jedzenie/dziennik → Pomiary → Check-in niedzielny → H9 live.

V2: gotowanie LIVE, foto/głos, adaptacyjne TDEE pełne, raport miesięczny. V3: mikro pełne, zegarki, integracje.


## DECYZJE (użytkownik, 2026-11-16)
1. Migracja Room: wiersze `SessionType.SLEEP` są usuwane (razem z telemetrią, kaskadowo).
2. GpsTracker i CardioGps ZOSTAJĄ.
3. SmartVoiceNote, BackgroundChatWake i PersistentBgChatTestCard ZOSTAJĄ bez zmian; RECORD_AUDIO zostaje
   (typ FGS `microphone` i WAKE_LOCK też, bo BackgroundChatWake nagrywa w tle).
4. (brak — numeracja zgodna z listą pytań z audytu; punkt 4 nie dotyczył decyzji.)
5. Klucze AI: BYOK zostaje (EncryptedSharedPreferences) do czasu Supabase.
6. `applicationId` bez zmian (`com.bioos.platform`); etykieta aplikacji = "BioOS".
7. DI: ręczne (bez Hilt).
8. Tapo i SleepLab usunięte w jednym kroku, ale w dwóch osobnych commitach (1a, 1b).
9. Przed pierwszą migracją Room: eksport JSON danych użytkownika (backup).
10. Cel żywieniowy = JEDEN z: masa / redukcja / utrzymanie (`Goal`: MASS, CUT, MAINTAIN); decyduje o kaloriach i makro.
    Dawna „wydolność" nie jest celem żywieniowym (stary zapis ENDURANCE migrowany do MAINTAIN, Room v10).
11. Priorytety treningu (wiele naraz, każdy 0–3): siła i masa mięśniowa, kondycja (strefa 2), wydolność (interwały).
    Z nich `domain/training` liczy tygodniowy podział (min. 2 dni siły, strefa 2 120–150 min/tydz., interwały 1–2x)
    oraz ostrzeżenia o sprzecznych ustawieniach. Pełne generowanie planu — krok 5.

12. Seria wagi = tabela `weight_log` (jeden wpis na dzień) — JEDYNE źródło wagi dla trendu i TDEE. Wpisy: szybki wpis na ekranie
    Dieta, zapis pomiarów ciała, zmiana wagi w Profilu i onboarding. `user_profile.weightKg` zawsze = najnowszy wpis serii.
    `body_metrics.weightKg` to tylko migawka z chwili pomiaru obwodów (od kroku 6 tabela jest archiwum — patrz decyzja 16).
13. Adaptacyjny cel kcal (`domain/nutrition/AdaptiveCalories`, parametry w `AdaptiveParams`): TDEE = średnie spożycie − bilans z trendu
    wagi (7 dni vs poprzednie 7, 7700 kcal/kg), mieszane z wzorem (max 90% danych). Dane: ≥14 dni wagi w 21 dniach (min. 3 w każdym
    z dwóch ostatnich tygodni), ≥10 pełnych dni jedzenia (≥1000 kcal) z 14 i ≥70% dni; inaczej cel z wzoru ("za mało danych").
    Zmiana celu najwyżej raz na 7 dni i o max ±250 kcal; dolna granica 1800, górna 4500 kcal (parametry). Masa +200…+350,
    redukcja −300…−500 (z tempa w profilu), utrzymanie 0. Cel kcal liczy i zapisuje WYŁĄCZNIE `CalorieTargetService`;
    Dieta, AI i czat czytają `DailyTargets.forToday`.

14. Katalog ćwiczeń (`domain/strength/ExerciseCatalog`) ze STAŁYMI ID jest jedynym źródłem ćwiczeń: grupa, typ (złożone 6–12 / izolowane 8–15),
    przerwy (120–180 / 60–90 s), skok ciężaru (+2,5 kg góra / +5 kg dół), zamienniki, zdjęcia z free-exercise-db (po nazwach z katalogu),
    wskazówki techniki. `strength_sets.exerciseId` (NULL = ćwiczenie własne); dopasowanie nazw po CAŁEJ nazwie/aliasie, nigdy po podciągach.
    Ulubione zapisywane jako ID (klucz). Wykluczenia z profilu są jedzeniowe — plan pomija ćwiczenia tylko gdy termin (≥4 znaki) pasuje do początku słowa w nazwie.
15. Silnik treningowy w `domain/strength`: DoubleProgression (górna granica powtórzeń przy RPE ≤ 8, potem skok ciężaru; porażka = ciężar zostaje; rekomendacja
    nie liczy trwającej sesji), VolumePlanner (6–10 / 10–16 / 14–20 serii na grupę, start przy dolnej granicy, szczyt zależny od priorytetu siły),
    Mesocycle (4–6 tyg. narastania + deload ok. 45%, automatyczny przy RPE↑ i sile↓ w ≥50% ćwiczeń od 3. tygodnia bloku), PlanGenerator (Full Body / Góra-Dół /
    Push-Pull-Nogi + Góra-Dół, każda grupa min. 2 dni). Plan i blok zapisuje WYŁĄCZNIE `TrainingService` (Room: training_plan, plan_day, plan_item, training_block).
    Plan powstaje dopiero po kliknięciu; zmiana profilu oznacza go jako nieaktualny, bez nadpisywania edycji. e1RM tylko do wykresów.
16. Pomiary ciała (Room v14, `body_measurements`, jeden na dzień): każdy obwód mierzony 2x → średnia (`domain/body`); zakresy i walidacja w `MeasurementRules`.
    Zdjęcia przód/bok/tył tylko w prywatnym katalogu aplikacji (FileProvider, nie galeria). Waga NADAL tylko przez `weight_log`.
    Stara `body_metrics` zostaje jako archiwum (zmigrowana kopiowaniem, nigdzie nie czytana/zapisywana).
17. Tygodniowa Korekta = czysta funkcja `domain/checkin/WeeklyCorrection.decide(Signals, CorrectionContext)`: reguły 1–5 (masa) i 6–9 (redukcja) z sekcji
    TYGODNIOWA KOREKTA; bezpieczeństwo > adherence > reguły; min. 2 tyg. trendu; kcal najwyżej raz na 7 dni (`AdaptiveCalories.changeAllowed`);
    adherence <70% → najpierw adherence; HRV spada 2 tyg. + sen <6 h → deload; max 2 zmiany; brak danych → „za mało danych”.
    Brak danych o adherence diety = blokada zmian (nieznane ≠ dobre). Reguła HRV/sen jest nieaktywna bez pomiarów HRV i podanego snu.
    Dla celu UTRZYMANIE obowiązują reguły M1–M5 zatwierdzone przez użytkownika (decyzja 20).
18. Wykonanie zaakceptowanej zmiany idzie WYŁĄCZNIE istniejącymi mechanizmami: kalorie → nadpisanie naddatku/deficytu (`calorieAdjustmentKcal`)
    czytane przez `CalorieTargetService`/`AdaptiveCalories`; objętość → `volume_adjustment` (Room v15) czytane przez planer (max +4 serie/grupę);
    deload → `Mesocycle.forceDeload`. Raporty w `checkin_report` (jeden na tydzień, poniedziałek = klucz); po decyzji raport jest zamrożony.
    Kroki są tylko zaleceniem (aplikacja nie ma docelowej liczby kroków).
19. Przypomnienie niedzielne 08:00: AlarmManager (dokładny po zgodzie „Alarmy i przypomnienia”, inaczej niedokładny) + zapas WorkManager,
    jedno powiadomienie (dedup po dniu), odtwarzanie po restarcie/zmianie czasu. Zgodę na powiadomienia prosimy w kontekście (Android 13+).
    Autostartu vivo nie da się sprawdzić z kodu — jest tylko instrukcja i skróty do ustawień. „Testowy alarm za 2 minuty” to prawdziwy
    alarm AlarmManager; wynik (czy i z jakim opóźnieniem przyszedł) widać w „Ostatnim zdarzeniu”.
20. UTRZYMANIE (zatwierdzone): M1 bez zmian (waga ±0,25 kg/tydz. 2 tyg. i talia ±0,5 cm); M2 −150 kcal (waga >+0,25 przez 2 tyg. i talia ≥+1 cm);
    M3 +150 kcal (waga <−0,25 przez 2 tyg. i siła nie rośnie, wymaga danych o sile); M4 ochrona mięśni +150 kcal (siła ≤−5% i waga ≤−0,1);
    M5 rekompozycja = bez zmian (biceps i klatka ≥+0,2 cm przy talii ±0,5). Kolejność: M4 → M2 → M5 → M3 → M1 (M4 przed M3). Korekta w granicach ±300 kcal
    względem TDEE. Bez trendu talii (brak pomiarów obwodów) w utrzymaniu nie ma żadnych zmian.
21. H9: `HeartRateSource` (Polar H9 = `PolarH9Manager`, test/rozwój = `MockHeartRateSource`); JEDYNYM konsumentem jest `HeartRateHub` (filtr artefaktów R-R:
    >20% od ostatniego przyjętego uderzenia albo poza 300–2000 ms; RMSSD tylko z par poprawnych sąsiadów). Poranny protokół (przygotowanie 30 s + 3 min,
    próg jakości: ≥100 par i ≤15% artefaktów — parametry w `HrvProtocolParams`) zapisuje surowe R-R (1/1024 s) do `hrv_session` ZAWSZE, także odrzucone.
    HRV dnia, tętno spoczynkowe, sen i gotowość 1–10 = tabela `morning_readiness` (Room v16, jeden zapis na dzień) — JEDYNE źródło dla ekranu Dziś
    i Check-inu (reguła „HRV spada 2 tyg. + sen <6 h”: średnie tygodniowe HRV, min. 2 pomiary w tygodniu; sen: średnia z 7 dni, min. 3 wpisy).
    Norma HRV = średnia z poprzednich 7 dni (min. 3 dni). Stary test 90 s w Ciele i `config.baselineRmssdMs` nie są już źródłem normy.
22. Decyzja dnia (`DayDecider`, progi w `DayDecisionParams`): HRV względem normy (≥90% / 80 / 70%), sen (≥7 / 6 / 5 h), gotowość (≥7 / 5 / 3);
    najgorszy czynnik decyduje (pełny / −20% objętości / lekki / odpoczynek), odpoczynek tylko gdy ≥2 czynniki są nisko, a jeden bardzo nisko.
    To PODPOWIEDŹ: plan w Sile nie zmienia się sam. Brak danych → pełny plan z jawnym komunikatem.
23. Serwisy pierwszoplanowe: `BioForegroundService` = wyłącznie H9 (connectedDevice); `GpsForegroundService` (location) tylko w trakcie sesji GPS;
    `MicForegroundService` (microphone) tylko przy „cichym nasłuchu”. Kroki i synchronizacja posiłków żyją w procesie aplikacji. Przy starcie prosimy
    tylko o zgodę na kroki; Bluetooth/lokalizacja/mikrofon/powiadomienia przez `rememberPermissionGate` w momencie użycia funkcji (komunikat po odmowie).

24. Warstwa AI (`core/ai`): `AiBridge` = fasada; `AiProviders` (HTTP Gemini/Groq/OpenAI), `AiPrompts`, `AiParsers` (czyste, z testami), `AiPayload` (podgląd dla trenera),
    `OfflineMeals` (szacunki z katalogu). Nazwy modeli NIE są wpisane w kodzie: użytkownik prowadzi listę per dostawca (`AiModelList`, Ustawienia); pusty model = jawny
    błąd. Zapasowy klucz Groq używa modelu z listy Groq. Zdjęcie: model wybrany przez użytkownika (musi obsługiwać obraz).
25. LLM nie jest bazą wartości odżywczych. Każdy wynik kcal/makro od AI i z katalogu offline jest zapisywany jako szacunek do potwierdzenia
    (`estimateSource` AI/OFFLINE/USER/UNKNOWN + `estimateConfirmed`, Room v17, tabele nutrition_logs i saved_dishes); w Diecie: etykieta, kontrola kcal vs makro liczona kodem
    (`Estimates.macroMismatch`, tolerancja 25%), „Potwierdź” i „Popraw liczby” (kcal/B/T/W; mikro zostają szacunkiem). Porcja z dania dziedziczy status dania.
    **Do zrobienia (celowo NIE teraz): baza wartości odżywczych.** Trzeba dodać: źródło referencyjne (USDA FoodData Central i/lub Open Food Facts) z lokalnym cache offline,
    wyszukiwarkę produktów po nazwie/kodzie kreskowym, dopasowanie opisu z AI do pozycji bazy (LLM tylko rozpoznaje produkt i gramaturę, makro bierze z bazy),
    tabelę produktów w Room z migracją i testem oraz źródło `DATABASE` w `EstimateSource` (wpis z bazy = potwierdzony). Do tego czasu liczby AI pozostają oznaczone.
26. Ekran „Jakie dane idą do AI”: treść w `AiDataCatalog`, lista pól trenera porównywana TESTEM z prawdziwym payloadem. Bez twierdzeń o politykach konkretnych dostawców
    (tylko: zasady zależą od dostawcy, sprawdź warunki; klucze lokalnie, zaszyfrowane; zapasowy klucz Groq dostaje te same dane).
27. SDK 36: compileSdk/targetSdk 36 (platforma doinstalowana z repozytorium Google, SHA-1 zweryfikowany); AGP 8.7.3 jest testowany do 35, ostrzeżenie wyciszone
    (`android.suppressUnsupportedCompileSdk=36`) — przy pierwszej okazji podnieść AGP. `usesCleartextTraffic=false` jawnie; wszystkie adresy to HTTPS (mapa osmdroid też).
28. Kroki dziś (`domain/steps/StepsTracker`): różnica odczytu czujnika względem zapisanej bazy — niezależnie od życia procesu, bez serwisu. Zmiana dnia bez działania aplikacji
    o północy i restart telefonu → podział proporcjonalny do czasu, wynik oznaczony „~”.

29. Płeć (Room v21, `user_profile.sex`, NULL = nie wybrano — brak wartości domyślnej): Sex = KOBIETA/MĘŻCZYZNA (od Room v27 bez trzeciej opcji: „nie podaję” → NULL, aplikacja wymusza wybór). Wzory i progi zależne od płci TYLKO w `domain/profile/SexParams`
    (BMR: +5 / −161 / −78; HRmax: Gulati dla kobiet, Tanaka dla pozostałych; dolna granica kcal per płeć; małe skoki ciężaru). Profil bez płci lub bez „Rozumiem” (zastrzeżenie: ciąża/karmienie piersią)
    pokazuje ekran „Uzupełnij profil”. Dolna granica kcal: OBECNIE 1800 dla wszystkich (bez zmian); osobne wartości K 1400 / M 1800 — patrz decyzja 30 i 37.
    Normy mikro zależne od płci: mechanizm gotowy, tabela pusta do czasu dostarczenia źródła (nie wpisujemy norm z pamięci). Teksty UI bezosobowe („Zapisano”, nie „Zapisałem”) — pilnuje tego test.

30. Dolna granica kcal (zatwierdzona): kobieta 1400, mężczyzna 1800 (brak wyboru: wyższa z nich — decyzja 37); cel NIGDY poniżej BMR (`SexParams.effectiveFloor`, także w trybie wzoru). Normy mikro (% zalecanego spożycia): pomijamy, zostaje szkielet `MicroNormTable` do importu ze źródła.
31. Cykl (Room v22, `cycle_period`, domena `domain/cycle`): opcjonalny dziennik informacyjny, nie zmienia planu ani kalorii. Statusy: regularny (21–35 dni, rozstęp ≤ 7), nieregularny, za mało danych (<4 początki), przerwa (> 60 dni od ostatniego początku, sztywno), prognozy wyłączone ręcznie.
    Przerwa + deficyt = wstrzymanie obniżania kalorii (najwyższy priorytet; `CycleAdjust`, `AdaptiveCalories.Input.holdLowering`). Waga z różnych faz = „niepewna” (parametr: czekaj tydzień / trend 4 tyg. / wyłączone). Przypomnienie (opcja, 9:00, 1–3 dni przed,
    tylko przy prognozie, neutralne powiadomienie). Dane cyklu poza AI/logami/raportami (test `CyclePrivacyTest`); do kopii JSON trafiają, o ile włączony przełącznik (domyślnie tak).

32. V2-3b (uproszczone dodawanie produktów w Kuchni; zastępuje „uciążliwy” przepływ): AUTOMATYCZNA drabina bez pytań: własne/start/zapisane → polska baza społeczności (OFF przefiltrowany do Polski, osobny plik `off_pl.db`,
    FTS4) → Open Food Facts online po nazwie (przełącznik) → szacunek AI (wyjątek od zasady nr 1, patrz wyżej) → pytanie TYLKO gdy nic nie znaleziono, wynik jest niespójny albo niejednoznaczny (`AutoPick`).
    Wiele podobnych trafień: najlepsze dopasowanie (nazwa + marka), „do sprawdzenia”, bez pytania. Podsumowanie tury jednym zdaniem (`AddSummary`). Karta „Nie znaleziono produktów” tylko gdy naprawdę nic nie wyszło.
    Po włączeniu szukania w internecie (z dowolnego miejsca) wiszące składniki są dokańczane automatycznie. Waga sztuki: domyślne wagi z USDA (`food_portion.csv`, Room v23 `pieceWeightDefault`) — jajko itp. bez pytania.
    Baza PL: eksport OFF ma ok. 1,5 GB (CSV.gz; JSONL 13,7 GB), brak eksportu per kraj → pobieranie TYLKO po zgodzie z pokazanym rozmiarem albo import z pliku; ok. 40 tys. produktów w Polsce w OFF.
    Przerwa (cykl) = SZTYWNE 60 dni od ostatniego początku.
    Ocena dopasowania: MARKA > nazwa > źródło (`BrandMatch`): gdy zapytanie zawiera markę, produkt z tą marką z bazy PL wygrywa z ogólnym produktem bez marki (np. USDA); bez marki zwykły produkt startowy nadal wygrywa.
    „Inny wariant” szuka we WSZYSTKICH źródłach (baza produktów: własne/startowe/zapisane + baza PL); ta sama marka najpierw. Pobranie 1,5 GB eksportu OFF na telefonie ukryte w „Opcjach zaawansowanych” za ostrzeżeniem i potwierdzeniem (tylko Wi-Fi).
    Ekran rozmowy: JEDEN przewijany ekran (czat min. ok. 3/4 wysokości + pod nim „Szkic dania”), pole wpisywania przypięte do dołu (imePadding), wąski pasek podsumowania szkicu (`SummaryBar`) z przewijaniem do szkicu;
    przełącznik „Internet” w nagłówku (wyjaśnienie w oknie (i)). Marka rozdzielona przez model od produktu jest scalana (`BrandMerge`, indeks marek: produkty własne + baza PL); sama marka → pytanie „Który produkt marki X?”.
    Brak wyniku: najpierw „Szukano w: …” (co sprawdzono), dopiero potem akcje. Ustawienia → „O aplikacji”: wersja, hash commita (+zmiany), data budowy (BuildConfig z gradle).
    Pisownia: `PolishText.canon` (podwójne litery + rdzeń), sklejanie/rozdzielanie słów w `ProductSearch` („deco moreno” ↔ „DecoMorreno”). Warianty tego samego produktu: `VariantRank` wybiera najtypowszy (bez light / z dodatkami / smakowych,
    chyba że wpisane), pełna nazwa z marką w szkicu, „Inny wariant” = lista pozostałych z kcal/100 g i wymiana jednym stuknięciem (`ToolCall.SwapVariant`); pytanie tylko, gdy RÓŻNE produkty mają ten sam klucz typowości.

33. Poprawki po teście na telefonie (Room v24, `products.pieceWeightAi`): tura Kuchni ma DWIE FAZY — model proponuje akcje, kod je wykonuje, wyniki (`KitchenPrompts.statusOf`) wracają do modelu na krótką odpowiedź końcową (`FinalReply`);
    jeśli nic nie dodano, a odpowiedź twierdzi „dodałem/dodano”, jest odrzucana (tekst z kodu). `reply` z fazy 1 nie jest pokazywane, gdy były narzędzia. Blok „Z aplikacji:” tylko gdy coś się zmieniło lub zignorowano (nigdy „Zignorowane: nic”).
    Wyniki wyszukiwania pokazuje UI deterministycznie (`ToolResult.SearchResults`, `SearchPanel`): do 8 trafień z marką, kcal/100 g, źródłem i „Dodaj”; zapytanie o markę = wszystkie produkty marki (`BrandMatch.inBrandFamily`) z paginacją po 8.
    Literówki tylko w słowach ≥ 4 znaki (fałszywe trafienie „Społem” → „Sól kuchenna”). Waga sztuki: ręczna → domyślna USDA → szacunek AI (osobne zapytanie, zakres 0,5–2000 g, zapis ze znacznikiem „!”, „Potwierdź/Popraw wagę”) → dopiero pytanie.
    Czcionka: aplikacja nie osadza własnej (FontFamily.Default = systemowa); próbka „Zażółć gęślą jaźń” w Ustawieniach → O aplikacji.

34. Mikroelementy produktów na stałe (Room v25: `product_micro` = wartość [tylko poza kolumnami produktu] + źródło + pewność, `micro_fill_log` = cache prób i licznik zapytań AI na dobę; `domain/micro`, `data/micro`).
    Śledzone: 15 składników (`Micro`: błonnik, Na, K, Mg, Zn, Se, wit. D, omega-3 — kolumny produktu; Fe, Ca, P, B12, C, E, foliany — tabela). Adnotacja „mikro: X/15 (Y szacunków AI !)” (liczba 15, nie 12: tyle jest na liście).
    Drabina dla każdego brakującego składnika (`MicroFillService`): OFF (kod kreskowy + zgoda na internet) → USDA z najbliższej kategorii (`UsdaCategory`, kontrola kcal; „z kategorii”) → szacunek AI (jedno zapytanie na produkt,
    tylko nazwa i marka, JSON z pewnością i uzasadnieniem, walidacja `MicroAiValidator`: zakres na 100 g, zero z AI odrzucane, niska pewność nie jest zapisywana, wartość sprzeczna z kategorią USDA ×3 odrzucana) → NULL (nigdy 0).
    Jakość źródeł: MANUAL > OFF > USDA > USDA_CATEGORY > AI_ESTIMATE; nie nadpisujemy równej ani wyższej (`MicroMerge`). Ręczna zmiana wartości w edytorze = MANUAL. Uruchamianie: automatycznie w tle po dodaniu produktu do szkicu
    (`ProductCatalog.requestMicroFill`) oraz przycisk „Uzupełnij mikro moich produktów” (szacunek liczby zapytań i tokenów — bez cennika, limit dzienny `MicroFillParams.dailyAiLimit`, anulowanie). Produkt próbowany raz (klucz: nazwa+marka);
    błąd połączenia i limit dzienny nie zamykają produktu. Sumy dnia/dań nadal liczą tylko 8 dawnych mikro (nowe 7 są w produkcie, w sumach — do osobnego kroku); „niekompletne” bez zmian.
    Import bazy startowej USDA zapisuje także Fe, Ca, P, B12, C, E, foliany (po aktualizacji aplikacji trzeba ponowić „Importuj bazę startową”).
    Eksport/import „Baza produktów” (`ProductsFile`, schemat pliku v1, `ProductsBackupService`): JSON z wersją schematu, licencjami (OFF: ODbL/DbCL, USDA: domena publiczna), źródłem i pewnością każdego mikro;
    opcjonalnie szyfrowany hasłem (PBKDF2-HMAC-SHA256 120 tys. iteracji + AES-256-GCM; hasła nie da się odzyskać). Import jest addytywny: nowe produkty dodaje, w istniejących uzupełnia tylko braki i lepsze źródła.

35. Sumy mikro (Room v26: `nutrition_logs` i `saved_dishes` dostają `microExtra` [7 dodatkowych wartości], `microMissing` [klucze bez pełnych danych], `microAi` [klucze z szacunkiem AI]; stare wpisy: dodatkowe 7 = brak danych). Jedno źródło prawdy dla sum dnia = dziennik
    (`LogMicroMapper` → `DayMicros`/`MicroReport`). Normy: `PolishNorms` (`domain/nutrition/MicroNorms.kt`) — liczby WYŁĄCZNIE z plików źródłowych (od decyzji 49: wydanie 2024 główne, 2020 awaryjne; wydanie, tabela i strona przy każdej normie), dorośli 19+, RDA a gdy brak AI;
    normy osobno dla K i M, bez wyboru płci brak normy (decyzja 37); omega-3 bez normy (źródło nie podaje sumy w mg); ciąża/karmienie pominięte. Flaga „nisko od 3 dni”: każdy z 3 ostatnich pełnych dni < 70% normy (`LowIntakeParams`).
    `StarterRefresh`: po aktualizacji ponowny import bazy startowej USDA, jeśli była zaimportowana (idempotentny, znacznik wersji w SharedPreferences, brak sieci = ponowienie przy następnym starcie).

36. HIERARCHIA PRIORYTETÓW dla jadłospisów, posiłków i sugestii (AI i kod; tekst w `PlanningPriorities`, pilnuje go test migawkowy `PromptPrioritiesTest`): 1) cel kalorii (`AdaptiveCalories`), 2) białko, potem tłuszcz i węglowodany w zakresach,
    3) wykluczenia, preferencje i prostota (3–6 składników, do 30 min, polskie sklepy), 4) błonnik i woda, 5) mikro TYLKO jako miękka podpowiedź — nigdy cel ani warunek. Mikroelementy są dodatkiem, nigdy ograniczeniem.
    Zasady: (a) prompty (propozycja posiłku, jadłospis dnia, Trener AI, Kuchnia) nie zawierają poleceń typu „pokryj normy mikro”/„uzupełnij niedobory” i niosą zakaz optymalizacji mikro; payload do AI i lista „co idzie do AI” nie zawierają sum mikro;
    (b) mikro mogą dać NAJWYŻEJ jedną krótką podpowiedź (`MicroHints`, liczoną w KODZIE, model jej nie widzi): tylko dla składnika „nisko od 3 dni” (bez flag „niepewne”), nazwa składnika + 1–2 zwykłe produkty z krótkiej listy, bez produktów z wykluczeń,
    dopisywana pod wynikiem, bez zmiany kalorii, makro i reszty posiłku; (c) żadnych suplementów poza opcjonalną kreatyną; (d) bez wątróbki, podrobów i egzotyki ze względu na mikro. Generatory offline nie przyjmują wartości mikro (test `OfflineMenuIndependenceTest`).

37. Płeć: tylko KOBIETA i MĘŻCZYZNA (Room v27: `UPDATE user_profile SET sex = NULL WHERE sex = 'UNDISCLOSED'`, kopia JSON jak dotąd; test migracji). Usunięto: średnią stałych BMR (−78), granicę 1600 i regułę „niższa z norm obu płci”. Brak wyboru (NULL, do czasu ekranu „Uzupełnij profil”): ostrożnie — BMR ze stałą dla kobiet (niższy szacunek), dolna granica kcal wyższa z dwóch (1800), HRmax Tanaka, normy mikro niepokazywane; zawsze z informacją w UI. Etykieta wyboru: „Płeć do obliczeń (BMR, tętno maksymalne, normy żywienia)”. Śledzenie cyklu (`CycleAvailability`): tylko dla kobiety; dla mężczyzny i bez wyboru ukryte, a zapisane ustawienia są nieaktywne (`CycleRepository.effectiveSettings`). Test `TwoSexesTest` pilnuje braku odwołań do trzeciej opcji w kodzie.

38. Dieta → „Mikroelementy dziś”: lista zwinięta (wiersz podsumowania „mikro: X/14 w normie · ! N szacunki” + chipy z % normy dla WYRÓŻNIONYCH; mianownik = składniki z normą w źródle, omega-3 jej nie ma); po rozwinięciu pełna lista z pogrubieniem i „ważne dla Ciebie”. Wyróżnione (`HighlightedMicros`, jedno miejsce): kobieta Fe, Ca, foliany, wit. D; mężczyzna Zn, Mg, K, wit. D; edytowalne w Ustawieniach (`SharedHighlightPrefs`), opis w UI: ogólne zalecenia dla trenujących, nie wynik norm. Tylko informacja — test pilnuje, że lista nie jest używana w obliczeniach, planach ani promptach.
39. Produkty = trzy zakładki: Produkty | Moje dania | Moje przepisy. Danie i przepis to JEDNA rzecz w tabeli `saved_dishes` (Room v28: `steps`, `prepMinutes`, `notes`, `tags`, `origin` MANUAL/CHAT/PASTE, `favorite`, `lastUsedAtMs`); przepis = danie z krokami. Sumy zawsze liczy `DishCalc` przez `DishService.saveDish` (żadnej drugiej tabeli składników ani drugiej logiki sum); „Moje Dania” w Dieta czyta tę samą tabelę. Lista: wyszukiwanie (nazwa, tag, składnik), ulubione, ostatnio użyte (porcja dodana do dziennika), filtry czasu i białka na porcję, sortowanie (`DishLibrary`); akcje: dodaj porcję, edytuj, duplikuj, usuń. Dodawanie przepisu: ręcznie (formularz), „Zapisz jako przepis” ze szkicu czatu (kroki wymagane) i wklejony tekst (`RecipeImportService`: AI tylko porządkuje tekst w strukturę, składniki dopasowuje ta sama drabina co czat z oznaczeniami „!”, brak ilości = do uzupełnienia, nic nie jest zapisane bez kliknięcia „Zapisz”). Linki i zrzuty ekranu — później. Dania i przepisy ze składnikami z bazy są w eksporcie/imporcie „Bazy produktów” (schemat pliku 2; import addytywny, nie nadpisuje dań o tej samej nazwie, pomija dania ze składnikiem bez produktu). Lista produktów na ekranie głównym jest zwinięta do 5 pozycji + „Pokaż wszystkie” (osobny ekran), bez zagnieżdżonego przewijania.

40. Przepis w Kuchni i tryb gotowania (Room v29: `kitchen_conversation.recipeId` — powiązanie bez klucza obcego, `kitchen_draft.steps`, `saved_dishes.lastOpenedAtMs`). „Otwórz w Kuchni” (`RecipeKitchenService.open`): wznawia ostatnią rozmowę o przepisie albo zakłada nową, ładuje do szkicu składniki, gramatury, porcje i kroki; model dostaje składniki i kroki BEZ wartości odżywczych. Zmiany z rozmowy (nowe narzędzia: `skaluj_porcje` — przelicza gramatury proporcjonalnie, `ustaw_krok`, `dodaj_krok`, `usun_krok` oraz dotychczasowe dodaj/usuń/zmień/podmień) to PROPOZYCJE: szkic roboczy pokazany jako różnica względem oryginału (`RecipeDiffer`: składniki stare vs nowe z różnicą kcal/makro liczoną przez `DishCalc`, kroki jako diff). Oryginał zmienia WYŁĄCZNIE „Zapisz zmiany” (z dodatkowym potwierdzeniem); „Zapisz jako nowy przepis (wariant)” tworzy nowy przepis, a rozmowa przechodzi na wariant; „Odrzuć” przywraca szkic. Tryb gotowania (`CookingController` + `CookingModeScreen`): pełny ekran kroków, ekran nie wygasa, skalowanie porcji tylko w widoku, lokalne minutniki (`CookingTimers`: AlarmManager, powiadomienie z NEUTRALNYM tekstem „Minutnik / Czas minął.”, widoczne na ekranie blokady, bez nazwy przepisu). Wszystkie akcje idą przez `CookingCommand` (Next, Previous, Repeat, GoTo, ScalePortions, StartTimer, CancelTimer) zwracające tekst do przeczytania — pod późniejsze sterowanie głosem.

41. ZERO WYMYŚLONYCH LICZB ODŻYWCZYCH w kodzie produkcyjnym (decyzja użytkownika). (A) Brak domyślnych kcal/makro/wag: odpowiedź AI bez kalorii, białka, tłuszczu lub węglowodanów (albo bez wagi dania tam, gdzie jest potrzebna) jest NIEPEŁNA i jest odrzucana (`AiParsers.macrosComplete`; `null`/pominięta pozycja) — nic nie trafia do dziennika ani do dań; użytkownik dostaje komunikat (`AiMessages`) i drogę dalej: Kuchnia (drabina produktów: własne → USDA → baza PL → internet → osobny walidowany szacunek AI z „!”) albo Moje dania i przepisy. Usunięto katalog offline z pamięci (`polishFoodCatalog`), domyślne porcje (120 g), sód 300 mg, gotowe jadłospisy offline i teksty z kcal/makro — `OfflineMeals` zostało tylko podział tekstu przepisu na kroki. Jedyny wyjątek: osobne, walidowane zapytanie o szacunek (`AiEstimatePrompts`, spójność kcal z makro, oznaczenie „!”), nigdy stała domyślna. Test `OfflineMealsTest` skanuje źródła pod kątem stałych domyślnych. (B) Odczyty kolumn mikro: zapisane 0 NIE jest wartością — brak danych wynika z flag `microMissing`/`microIncomplete` (jedna reguła `LoggedMicros.isMissing`) we WSZYSTKICH ścieżkach: sumy dnia i lista (`DayMicros`, `MicroReport`), flaga „nisko od 3 dni”, dania i porcje (`DishMapper`, `PortionCalc`), podsumowanie dnia w Kuchni (`DaySums.fiberIncomplete`), listy wpisów, jadłospis i wynik sesji kuchennej w UI („brak danych” zamiast „0 mg”), kopie z odpowiedzi AI (`AiMicroFields.flag/savedDishFrom`), eksport (NULL = brak klucza). Test `MicroReadPathsTest` pokrywa każdą ścieżkę. Usunięto też tygodniową średnią mikro z celami wpisanymi na sztywno (3500/420/15/55). (C) Bez AI propozycja posiłku to uczciwy komunikat („brak połączenia z AI, użyj Moich dań i przepisów”) + podpowiedź z Moich dań i przepisów liczona w KODZIE (`DishSuggester`): dobór po kcal i białku, które zostały na dziś, tylko dania z kompletnymi danymi (składniki z bazy, wartości potwierdzone), bez składników z wykluczeń, liczby wyłącznie z zapisanych sum dania; mikro nie biorą udziału.

42. Poprawki po teście na telefonie (stan produktu, typowość, wklejony przepis; Room v30):
    (1) `Qualifiers` (`domain/products`): stan w zapytaniu (surowe / ugotowane / na twardo / smażone / pieczone / grillowane) i tłuszcz % są WYMAGANIEM — źródło bez pasującego wariantu nie kończy drabiny (`ProductLadder.searchLocal`, `AutoPick`);
    zapytanie bez stanu preferuje surowe/bez stanu. Słownik USDA rozszerzony o wersje ugotowane/pieczone/smażone (tylko opisy istniejące w SR Legacy, sprawdzone na pliku; liczby z pliku).
    (2) Dopiero gdy NIGDZIE (własne, baza PL, internet, szacunek AI) nie ma wariantu: „Nie mam wersji ugotowanej … Użyć wersji surowej (wartości przybliżone)?” (lista wyboru, nic nie dodane).
    (3) Typowość (`Qualifiers.typical`): „jajko/jajka” = całe jajko (białko/żółtko tylko gdy wpisane); samo „woda” = zwykła woda bez marki (0 kcal z danych).
    (4) Wklejony przepis: `RecipeText.clean` (bez przypisów i linków markdown, pierwszy URL = „Źródło”), ilości liczy KOD z linii „tekst” (`QuantityParser`/`QuantityResolver`): gramy/ml z tekstu → miary domowe z USDA
    (Room v30: `products.cupG/tbspG/tspG/densityGPerMl`, import z `food_portion.csv`, po aktualizacji ponów „Importuj bazę startową”) → gęstość z danych → brak danych 1 g/ml z „!”; zakres = środek („przybliżone !”);
    „szczypta”/„do smaku” = 0,5/1 g z „!” (`RecipeQtyParams`); „opcjonalnie” = przełącznik, domyślnie poza sumami; porcje z „na ok. 8-10 sztuk” = dolna wartość. Model niczego nie przelicza.
    (5) Ekran wklejania: przyciski przypięte u dołu, pole tekstu z własnym przewijaniem i `imePadding`, licznik znaków (limit do AI 8000).

43. Przepisy obcojęzyczne (wklejony tekst; import z linku nadal NIE istnieje — link w tekście daje tylko „Źródło” i podpowiedź kubka): `RecipeLanguage.detect` (kod) → dla języka innego niż polski AI tłumaczy tytuł, kroki i nazwy składników
    (UI mówi, że tekst idzie do dostawcy AI; oryginał pod „Pokaż oryginał”). Ilości i jednostki liczy KOD: `UnitConv` (jedno miejsce ze stałymi: oz, lb, fl oz, kubek 236,588/250 ml, stick = 4 oz, °F→°C do 5 °C, cal 2,54 cm),
    `QuantityParser` (ułamki, zakresy, stick, puszka z wagą, pinch/dash/to taste, optional), kubek na gramy z wagi porcji USDA produktu (brak danych → 1 g/ml z „!”), wybór kubka US/metryczny (domena .au/.uk/.nz → podpowiedź metrycznego).
    Kroki: `TranslationGuard` (każda liczba z kroku oryginału musi być w tłumaczeniu; niezgodność = ostrzeżenie „do poprawy”) PRZED `StepUnits.convert` (°F→°C, inch→cm, oz/lb→g, cup/fl oz→ml). Nazwy angielskie najpierw wprost do USDA (tylko jednoznaczne trafienie), potem polska nazwa tą samą drabiną.

44. Import przepisu z linku (Moje przepisy → „Wklej link”; udostępnienie ACTION_SEND text/plain z innych aplikacji otwiera ten ekran, `launchMode=singleTask`): pobranie TYLKO po kliknięciu (`HttpPageFetcher`: https, także po przekierowaniach — https→http odrzucane, limity 10/15/25 s i ok. 2 MB,
    identyfikujący User-Agent, jedna strona). Najpierw JSON-LD schema.org Recipe w kodzie (`JsonLdRecipe`: obiekt/@graph/tablica, HowToStep/HowToSection/tekst, ISO 8601, yield) — linie składników przez ten sam `QuantityParser` co wklejony tekst, bez AI;
    brak JSON-LD albo język obcy → `NeedsAi`: tekst strony idzie do dostawcy AI DOPIERO po potwierdzeniu. Instagram/TikTok/Facebook/X/Threads i strony logowania: komunikat „wklej opis lub tekst przepisu albo zrzut ekranu” (zrzuty — jeszcze nie ma), bez obchodzenia logowania.
    Wynik = podgląd do poprawy, adres zostaje jako „Źródło” z przyciskiem otwarcia; zapis tylko po „Zapisz”.

45. Dodawanie produktu ze zdjęć etykiety i z kodu (Produkty → „Dodaj ze zdjęć”, akcja „Ze zdjęć” przy nieznanym produkcie w Kuchni, propozycja po nieznanym kodzie): do 6 zdjęć w sesji (miniatury, usuwanie, aparat albo galeria), zdjęcia tylko w pamięci i kasowane po zamknięciu.
    Kod z zdjęcia/skanera: własna baza → baza PL (`CommunityStore.byCode`) → Open Food Facts. Odczyt dwuwarstwowy: (a) lokalnie ML Kit Text Recognition (łaciński, WBUDOWANY, offline; biblioteka natywna wyrównana do 16 KB) → `OcrRows` (wiersze z pozycji) → `LabelTable`
    (kolumny na 100 g / na porcję, kJ→kcal, sól→sód, cukry, nasycone, błonnik, witaminy i minerały mg/µg, witamina D µg→IU, %RWS pomijane, waga porcji/opakowania/sztuki); (b) AI ze zdjęcia TYLKO po kliknięciu i tylko dla zdjęć niekompletnych lub nieczytelnych, uzupełnia wyłącznie braki (nigdy nie nadpisuje odczytu lokalnego). UI pokazuje, co poszło lokalnie, a co do AI.
    `LabelMerge`: pola z różnych zdjęć się uzupełniają, zgodne odczyty = wysoka pewność, sprzeczne = wybór; na porcję → na 100 g tylko z jawną wagą porcji („!”, pewność niska). `LabelChecks` (parametry w `LabelParams`): kcal vs 4B+4W+9T (15%, min. 20 kcal), zakresy, nasycone ≤ tłuszcz, cukry ≤ węglowodany.
    Zapis tylko przez `LabelEdit.build` po „Liczby sprawdzone z opakowaniem” → `ProductRepository.save`; źródło `LABEL_PHOTO`, pewność per pole w `product_micro`. Cukry i nasycone służą tylko kontroli (produkt ich nie przechowuje — brak kolumn). Ewaluacja na własnych zdjęciach: `tools/label-eval` (zdjęcia poza repozytorium).

46. Poprawka etykiet po teście na suplemencie (tabela owinięta wokół opakowania, nazwy i wartości na różnych zdjęciach, tylko wartości NA PORCJĘ): (a) lokalnie `LabelSections.pairByOrder` paruje blok samych nazw z sąsiednim blokiem samych wartości po kolejności, TYLKO gdy liczby pozycji w sekcji
    (nagłówek typu „AF Tablet Complex (4 tablets)”) są równe — inaczej komunikat „do poprawy”, bez zgadywania; działa też MIĘDZY zdjęciami (tekst wszystkich zdjęć sesji). (b) AI: przy ≥ 2 zdjęciach i niezłożonych wierszach przycisk „Wyślij wszystkie zdjęcia do AI” = JEDNO zapytanie ze wszystkimi zdjęciami
    (`labelMultiPhotoPrompt`; model zwraca sekcje: nazwy, wartości, ewentualnie wiersze, niesparowane); parowanie i kontrolę liczby robi kod (`LabelRows`). Podgląd: pary „nazwa → wartość • dopasowano po kolejności”. (c) Zapisujemy tylko to, co śledzimy (kcal, makro, błonnik, sód, 15 mikro; witamina E w mg α-TE — jednostka norm w źródle);
    reszta (np. mangan) w zwiniętym bloku „pominięte (nie śledzimy)”; %NRV ignorowane. (d) Produkt liczony w porcjach (Room v31: `products.portionBased`, `portionLabel`): bez wagi porcji wartości zostają NA PORCJĘ (bez przeliczania na 100 g), etykieta porcji wymagana;
    wpis do dziennika liczbą porcji (`DishService.logProductPortions`, ekran Produkty → „Dodaj porcję”) trafia do sum dnia (kcal, makro, mikro z flagami braków). Produkty porcjowe są pomijane w daniach, czacie Kuchni i uzupełnianiu mikro (ich wartości nie są „na 100 g”).

47. Tryb „zaproponuj przepis” w czacie Kuchni (bez wyszukiwania w internecie): prośba o przepis/pomysł na danie (`RecipeIntent` — słowa kluczowe; albo pole `intent:"przepis"` w odpowiedzi modelu; nie w rozmowie powiązanej z przepisem i nie przy liście składników z ilościami)
    przełącza na osobny prompt twórczy (`RecipeProposalPrompts`: pełny przepis, bez „krótko”, wykluczenia z Profilu, proste składniki z polskich sklepów, hierarchia makro przed mikro, zakaz liczb odżywczych). Wyjście JSON (name, servings, time_min, ingredients{name, amount, unit}, steps, tips);
    kod: `NumberGuard` na nazwie/krokach/wskazówkach (ilości, czasy i temperatury zostają), twardy filtr wykluczeń (`RecipeProposalChecks`; ponowienie z zakazem, po 3 próbach odrzucenie), miary → gramy tym samym parserem co wklejony przepis (`RecipeParser.ingredientOf`), dopasowanie drabiną produktów z „!”, wartości na porcję liczy `DishCalc`.
    UI: tekst przepisu składany przez kod z oznaczeniem „Propozycja AI — sprawdź przed użyciem” + karta z przyciskami „Zapisz jako przepis” (tylko gdy wszystkie składniki rozpoznane), „Dodaj do szkicu” (SetDraft/AddIngredient z productId/AddStep, tylko do pustego szkicu), „Dopasuj do mojego celu”
    (`ProposalFit`: współczynnik porcji ×0,5…×1,5 do kcal, które zostały na dziś z `DailyTargets`, zmiana gramatur narzędziem ChangeAmount, białko pokazane względem tego, co zostało; podmiany składników jak dotąd: „podmień … na …”). Propozycja zapisuje się w wiadomości (wznowienie rozmowy przywraca przyciski).

48. Głos w Kuchni, krok V2-4 (tani silnik na przycisk, domyślny): `VoiceEngine` (interfejs; V2-4b doda Live/Realtime za tym samym interfejsem i tą samą maszyną stanów) + `PushToTalkEngine`. Przechwytywanie własne (`AudioRecordCapture`, AudioRecord 16 kHz, VOICE_RECOGNITION), BEZ systemowego
    SpeechRecognizer i bez sygnałów dźwiękowych (potwierdzenie wibracją). Mikrofon tylko po dotknięciu i przy widocznej aplikacji (ON_PAUSE kończy rozmowę), wyraźny czerwony wskaźnik „MIKROFON WŁĄCZONY”, zgoda na wysyłanie dźwięku do dostawcy przy pierwszym użyciu. Dźwięk żyje tylko w pamięci, zapisywany jest sam transkrypt.
    VAD na telefonie (`EndpointDetector`: RMS, adaptacyjny próg względem szumu, min. mowa 150 ms, koniec po ustawialnej ciszy — domyślnie 700 ms, zakres 300–2500; limity: 7 s oczekiwania na mowę, 30 s wypowiedzi). Maszyna stanów `VoiceMachine` (IDLE → LISTENING → CAPTURING → TRANSCRIBING → THINKING → SPEAKING)
    to czysta funkcja z testami; dotknięcie anuluje albo przerywa zależnie od fazy. Przerwania: fokus audio i połączenie, tryb połączenia, zmiana urządzeń wejściowych (słuchawki), wyciszenie przez system (inna aplikacja zajęła mikrofon), błąd odczytu → komunikat i zwolnienie zasobów.
    Rozpoznawanie mowy za interfejsem `SpeechToText`, wybór w Ustawieniach → Głos (`SttSelection`): Gemini (zwykły model tekstowy z dźwiękiem; nazwa z ustawień głosu albo z modelu tekstowego Gemini) lub Whisper w Groq (nazwę modelu wpisuje użytkownik, brak = jawny błąd). Źródło niegotowe → drugie z jawną informacją; żadne → komunikat z listą braków.
    Podpowiedź słownikowa = nazwy produktów użytkownika z bazy (bez wartości); wynik czyszczony (`TranscriptCleanup`: opakowanie modelu, halucynacje Whispera na ciszy). Transkrypt idzie do TEGO SAMEGO `KitchenBrain` (`KitchenChatController.sendForVoice`): narzędzia, szkic i potwierdzenie zapisu bez zmian (do dziennika tylko „Potwierdź zapis”).
    Odpowiedź głosem: TTS telefonu (`VoiceCueHelper.speakReply`, polski głos), krótko (`SpokenReply`: bez bloku „Z aplikacji”, list i zdań z liczbami; propozycja przepisu = tylko nazwa), z możliwością przerwania. Tryb diagnostyczny mierzy czas od wykrytego końca wypowiedzi do pierwszego dźwięku (rozpoznanie / asystent / start głosu).
    Stary kod głosowy (SmartVoiceNote, BackgroundChatWake, LiveAssistant) nietknięty.

49. Normy mikro — źródła i warstwowanie (weryfikacja: wszystkie 15 składników sprawdzone na OBRAZACH stron obu wydań; wartości dla dorosłych 19+ identyczne w 2020 i 2024, więc zmieniły się tylko cytowania). Główne źródło: *Normy żywienia dla populacji Polski*, NIZP PZH-PIB, wydanie 2024
    (wg opisu na stronie PZH; plik `docs/normy-zywienia-2024.pdf` bez strony tytułowej), tabele zbiorcze: błonnik tab. 21 s. 447; wit. D i E tab. 23 s. 449; wit. C tab. 24 s. 450; foliany i B12 tab. 26 s. 452; Ca, P, Mg, Fe tab. 27 s. 453; Zn, Se tab. 28 s. 454; Na, K tab. 29 s. 455.
    Awaryjne: wydanie 2020 (Jarosz i in.; strony jak w decyzji 35). `MicroNormTable.layered`: wartość z 2024 ma pierwszeństwo, dla grupy (składnik × płeć × wiek) bez wartości w 2024 bierzemy 2020; każdy `MicroNorm` ma `edition`, `ref` (tabela, strona) i `citation`.
    Omega-3 w obu wydaniach: dorośli EPA+DHA 250 mg/dobę (AI) i ALA 0,5% E (AI); aplikacja nie ma normy na SUMĘ omega-3 w mg (bez zmian).
    SÓD to tylko informacja (decyzja użytkownika): źródło podaje AI 1500 mg jako wystarczające spożycie, nie limit ani cel (wyd. 2020 s. 330: autorzy nie przyjęli 2000 mg EFSA; nadmiar sodu jest szkodliwy, małe spożycie rzadko daje niedobór). `PolishNorms.isTarget(SODIUM) = false`:
    wiersz „Sód: X mg (AI 1500 mg …)” bez procentu, poza „w normie” (mianownik 13, nie 14) i poza flagą „nisko od 3 dni”. Potas i reszta bez zmian. W UI przy każdym % widać typ normy (RDA/AI).
    Import USDA (sprawdzone w nutrient.csv SR Legacy 2018-04): foliany z 1190 „Folate, DFE” (nie 1177 „Folate, total”; norma jest w DFE; brak DFE = brak wartości, null); wit. E z 1109 „alpha-tocopherol” (w pliku brak mg α-TE) = wartość PRZYBLIŻONA, z notką w UI; `StarterRefresh.CURRENT = 2` (ponowny import po aktualizacji).

50. Poprawki po teście na telefonie (Kuchnia, dania, mikrofon):
    (1) Składnik bez ilości („kakao Deco Moreno”) trafia do szkicu jako „brak ilości” (0 g, `DraftLine.needsAmount`, poza sumami, blokuje zapis; `ToolResult.NeedAmount`); UI: karta „Podaj ilość” (gramy albo sztuki, „Dodaj” → `ChangeAmount`). Końcowa odpowiedź nie twierdzi „dodano” (`FinalReply.claimsAdded`) i nie ukrywa pytania (blok „Z aplikacji”).
    (2) Wieloznaczny składnik z gramami czeka w szkicu jako nieznany z nazwą z wypowiedzi: „do wyboru (N opcji)”; karty kandydatów z marką, kcal/100 g, źródłem i opisem USDA; wybór przypisuje produkt do tej linii (bez duplikatu). „Inny wariant” szuka we wszystkich źródłach (własne, startowe, baza PL, internet przy włączonym przełączniku),
        nie pokazuje „brak” przy kandydatach z wyboru i podaje, co sprawdzono; warianty różniące się liczbą (Mleko 2% / 3,2%) nie są scalane (`VariantRank.otherVariants`).
    (3) Alternatywy „X lub Y / albo / or / X/Y” (`Alternatives`): nigdy jeden produkt z połączonej nazwy. Przepis/import: `ParsedIngredient.alternatives` → `MatchedLine.alternatives` (osobne dopasowanie, ta sama ilość z miary), „Zamień na: …” jednym stuknięciem, „Zmień produkt” przy każdym składniku formularza.
        Czat: dodaje się pierwsza alternatywa, `Question.Alternatives` = zamiana jednym stuknięciem (`ToolResult.Ok.alternatives`). Sztywnych mapowań masło↔olej w słownikach nie ma (test).
    (4) Mikrofon — diagnostyka (tryb diagnostyczny w Ustawieniach → Głos): poziom na żywo, próg VAD i szum tła w dBFS; wybór źródła audio (VOICE_RECOGNITION / MIC / UNPROCESSED, UNPROCESSED → MIC gdy niedostępne); czułość ×0,25…×4 (`VadParams.forSettings`); niższy próg bazowy (160 RMS ≈ −46 dBFS zamiast 350);
        osobne komunikaty: „VAD nie wykrył mowy (najgłośniej/próg/szum w dBFS)” ≠ „rozpoznawanie zwróciło pusty tekst” ≠ błąd sieci/klucza; ostatnie nagranie (także bez wykrytej mowy) w pliku WAV w cache z „Odtwórz”, kasowane przy zamknięciu ekranu rozmowy i starcie aplikacji; `MicProbe` (uprawnienie, tryb dźwięku, aktywne nagrywania, wyciszenie, wejścia); komunikat znika przy kolejnej próbie.
    (5) Produkt z bazy startowej pokazuje pozycję źródłową USDA (`UsdaSourceInfo`: np. „Egg, whole, cooked, hard-boiled”) i wydanie SR Legacy (kwiecień 2018) w liście produktów, szkicu i kartach wyboru.
    (6) Dania i przepisy to jedna lista „Moje dania” (filtr „z krokami”; brak osobnej zakładki „Moje przepisy”); z czatu usunięto „Zapisz jako przepis” (zostaje „Zapisz jako danie” — zachowuje kroki szkicu: `DishWriter.saveDish(..., steps)`). Każde danie ze składnikami: „Gotuj” (bez kroków → propozycja dodania kroków),
        „Otwórz w Kuchni”, „Dodaj porcję do dziennika”; import z tekstu, z linku i tłumaczenie zapisują danie z krokami.
    (7) Tryb offline czatu: przy błędzie sieci (nie konfiguracji) prosta lista składników z ilościami jest rozpoznawana `RuleFallback` względem lokalnych baz, z banerem „Tryb offline: proste reguły” (`TurnResult.offline`); nieznane produkty zostają nieznane; inne wiadomości dostają zwykły błąd z „Ponów”.
    (8) Marki i nazwy w mowie: `VoiceTerms` = „moje słowa” (Ustawienia → Głos, `MyWordsStore`) + marki (własne produkty i najczęstsze z polskiej bazy: `CommunityStore.topBrands`) + nazwy własnych produktów; służą jako podpowiedź dla rozpoznawania (`sttHints`, limit 120 słów / 1400 znaków, „moje słowa” pierwsze)
        i jako cele dopasowania fonetycznego (`Phonetic`: normalizacja ą/ę, ó/u, rz/ż, ch/h, ni/ń, w/v, c/k, podwójne litery; próg 0,62 OSOBNY od literówek, min. 5 znaków i wspólny początek/koniec ≥ 3 albo podobieństwo ≥ 0,85; 1–2 słowa sklejone). `TranscriptChecker`: słowo jest niepewne, gdy nie pasuje do żadnego znanego słowa
        (poza poleceniami, jednostkami, liczebnikami i liczbami). Transkrypt z niepewnym słowem NIE idzie do asystenta po cichu: karta „Sprawdź rozpoznany tekst” (niepewne słowa podkreślone, „Czy chodziło o: Piątnica?” + „Tak”, pole do ręcznej poprawki, „Wyślij”/„Odrzuć”); podmiana tylko po stuknięciu użytkownika.
        Ograniczenie: lista marek polskiej bazy to najczęstsze 300 (nie cała baza).

51. Poprawki po teście na telefonie (porcje, polska baza, cykl):
    (1) Produkt liczony w porcjach (`portionBased`): edytor pokazuje i edytuje wartości NA PORCJĘ z etykietą porcji; potwierdzenie „Wartości na porcję sprawdzone z opakowaniem” (nie „na 100 g”); puste białko/tłuszcz/węglowodany = 0; walidacja porcjowa (`ProductValidation.checkPortion`: bez limitów „na 100 g”, etykieta porcji wymagana).
        Przeliczenie na 100 g (`PortionConversion`, „Przelicz na 100 g”) TYLKO z podaną wagą porcji (skaluje kolumny i mikro, waga porcji → waga sztuki). Zwykłe produkty bez zmian.
    (2) Polska baza społeczności → „Aktualizuj”: źródło zapamiętane trwale (`pl_meta`: sourceUri, sourceLabel, sourceHash, lastResult) i trwały dostęp do pliku; wynik „zaktualizowano: nowych N, zmienionych M, bez zmian K, usuniętych R” (`ImportDelta`, odciski treści), ten sam plik (SHA-256) = „bez zmian”,
        plik bez poprawnych produktów z Polski albo nie-eksport = niepowodzenie z przyczyną (stare dane zostają, wcześniej puste wyniki kasowały bazę); brak/niedostępność poprzedniego pliku = okno z wyjaśnieniem i wyborem pliku; w UI instrukcja przygotowania pliku skryptem `tools/build_off_pl.py`.
    (3) Cykl: daty w całej aplikacji dd.mm.rrrr (`PolishDates`: format, parsowanie, maska pola; `DateField` z kalendarzem; klucze dni wewnętrznie „rrrr-mm-dd”); stan prognozy opisuje `CycleExplainer` (odstępy, średnia, status z uzasadnieniem i liczbami, „Następny początek: ok. …”, „Przypomnienie: dd.mm.rrrr, godz. 09:00 (N dni przed)” albo powód braku);
        edycja pojedynczych wpisów (`CycleRepository.edit`), „Usuń wszystkie wpisy cyklu” z potwierdzeniem, „Przypomnienie testowe za 2 minuty” (`CycleReminder.scheduleTest`, prawdziwy alarm, neutralne powiadomienie, wynik w UI). Dane cyklu nadal poza AI i logami (`CyclePrivacyTest`).

52. Jakosc importu przepisu (Etap 2): (1) KONTROLA POKRYCIA W KODZIE, niezalezna od modelu (`SourceCoverage`): kazdy skladnik zwrocony przez model musi miec linie w tekscie zrodlowym (po normalizacji: wielkosc liter, polskie znaki, odmiana) i zgodne liczby; inaczej jest odrzucany i pokazany jako „odrzucono: nie ma w tekscie: X”; fragment zrodlowy widoczny przy skladniku („Z tekstu: ...”). Przepis obcojezyczny: pokrycie po linii oryginalu (bez nazw). Zaden skladnik z tekstu = porazka importu. (2) `ExtraQuantity`: „8-10 lyzek ... +2-3 lyzki do podsypania” = skladnik glowny + osobna, opcjonalna pozycja „do podsypania”. (3) Alternatywa bez produktu („lub mieszanki nasion”) NIE znika: pozycja „nie znaleziono”, przycisk „Dodaj jako osobny skladnik”. (4) Produkt generyczny u wielu marek z bazy spolecznosci (np. Twarog): w imporcie przepisu wariant ze SRODKOWA kalorycznoscia (`GenericVariants`, flaga `medianOfSameName` w wykonawcy; czat bez zmian — pierwszy z kolejnosci zrodla), reszta jako „Inny wariant”. (5) Poprawki dopasowania: koncowka „-ych” w `PolishText`, slowo zwykle nie jest marka (`BrandMatch.matchesBeyond`: „slonecznika” ≠ marka „Sloneczny ogrod”), „prazona, sucha” nie jest stanem pieczonym (kasza gryczana sucha przed ugotowana), slownik USDA: sezam (Seeds, sesame seeds, whole, dried) i proszek do pieczenia (double-acting, straight phosphate — wybor wariantu USDA; dokladny opis widoczny w pozycji zrodlowej), `StarterRefresh.CURRENT = 3`. (6) Ekstrakcja strony bez JSON-LD: `PageText.trimBoilerplate` odcina ogon („Zobacz tez”, komentarze, „Wyslij link…”) i szum (autor, data, liczba komentarzy). (7) „Model do przepisow” (Ustawienia; `UserProfileConfig.recipeModels`, domyslnie model czatu): import przepisu, tlumaczenie i propozycja przepisu (`KitchenLlm.completeFor(LlmTask.RECIPE, ...)`) z niska temperatura (0,1) i schematem JSON (`RecipePrompts.SCHEMA`); odmowa HTTP 400 dostawcy = automatyczny powrot do zwyklego zadania JSON. Nowego dostawcy (Anthropic) NIE dodano — zmiany opisane w tools/recipe-eval/README.md. (8) Ocena importu: `RecipeEval` + `RecipeEvalRunner` + sekcja w O aplikacji + `tools/recipe-eval` (fikstury i klucze poza repozytorium; tokeny = szacunek znaki/4). Test akceptacyjny: `RecipeAcceptanceTest` (fikstura skutecznie.tv w `src/test/resources/recipes`).

53. Poprawki po teście Etapu 2 na telefonie (Gemini): (1) DIAGNOZA „1 składnik i 1 krok”: nie ucięcie (finishReason = STOP) i nie odrzucanie przez kontrolę pokrycia (odrzucono 0), tylko model zwrócił poprawny, ale NIEPEŁNY JSON (np. 2 z 5 składników, 1 z 3 kroków; w logcat tag BioOS: tokeny wejście/wyjście/myślenie, limit, temperatura, schemat). Teraz: logowanie każdej próby (`AI/gemini …`, `Import przepisu: próba N …`), limit odpowiedzi 16384 tokenów (ponowienie 32768 i budżet myślenia 0), wykrywanie ucięcia (MAX_TOKENS / length / incomplete → `AiTruncatedException`), kontrola kompletności względem tekstu (`RecipeCompleteness`: liczba pozycji z ilością i zdań kroków; próg 70% składników, 50% kroków) i do 3 prób; przy dalszej niepełności szkic dostaje ostrzeżenie „odpowiedź niepełna: N z M pozycji”. Ucięte za każdym razem = błąd z przyczyną, nigdy pusty szkic. (2) Twaróg: „nie znaleziono” wynikało z kroku „sama marka” w drabinie (w polskiej bazie „Twaróg” bywa wpisany jako marka → pytanie „Który produkt marki Twaróg?”, które w imporcie dawało „nie znaleziono”); słowo występujące w nazwach ≥ 3 produktów nie jest już „marką” (`isCommonProductWord`). Import używa tego samego `CommunitySearch` co ekran Produkty (test `ImportRobustnessTest`). Zapis wariantu z niespójnymi danymi → najbliższy kalorycznie wariant o tej samej nazwie. (3) Wyszukiwanie: spójniki/przyimki („do”, „z”, „na”…) nie wybierają produktu (`ProductSearch.STOP_WORDS`; „proszek do pieczenia” ≠ „mieszanka nasion do pieczywa”); niepotwierdzone szacunki AI zapisane wcześniej mają niższy priorytet niż baza PL/USDA/internet. (4) Kubek: na stałe 1 cup = 242 ml (`UnitConv.CUP_ML`), wagi USDA dla „cup” (236,588 ml, `CUP_USDA_ML`) skalowane proporcjonalnie; polska szklanka = 250 ml; usunięty wybór kubka US/metrycznego i podpowiedź domen .au/.uk. (5) Debug (tylko build debug): `RecipeEvalReceiver` — `adb shell am broadcast -a com.bioos.debug.RECIPE_EVAL -n com.bioos.platform/com.bioos.debug.RecipeEvalReceiver --es models "a,b"` uruchamia ocenę importu, `--es lines "250 g twarogu;2 jajka"` loguje dopasowanie na prawdziwej bazie telefonu.

54. ETAP 3 — przepisy osobno od dań (Room v32, `recipes`, `saved_dishes.sourceRecipeId`): PRZEPIS = miary z przepisu („2 łyżki słonecznika”) z gramaturą w nawiasie („≈ 20 g”, „!” przy szacunku), kroki, czas, temperatura, porcje albo sztuki, źródło (adres), opcjonalne składniki (`RecipeIngredient`, `RecipeIngredientsJson` — format zgodny wstecz z `saved_dishes.ingredientsJson`). DANIE = tylko gramy, ml i porcje. Migracja 31→32 KOPIUJE dania z krokami (i dania powiązane z rozmowami Kuchni) do `recipes` (nic nie usuwa; `legacyDishId`, `sourceRecipeId`), rozmowy Kuchni wskazują na kopię; kopia JSON bazy przed migracją jest automatyczna (`DbBackup`). Zakładki: Produkty | Moje dania | Moje przepisy. Przepis: „Gotuj”, „Otwórz w Kuchni” (`RecipeKitchenService` na tabeli `recipes`), „Zrobione” (waga g, objętość ml liczona jak g albo liczba sztuk/porcji → `RecipeService.madeDish` tworzy DANIE przez `DishService`, składnik bez produktu/gramatury blokuje). Danie: „Zjedzone” (gramy albo porcje → dziennik albo szkic w Kuchni, `DishService.portionIngredients`). Etykiety przycisków są bezosobowe (decyzja 29, pilnuje `SexTest`), dlatego „Zrobione/Zjedzone”, nie „Zrobiłem/Zjadłem”. Import (link/tekst) zapisuje SZKIC (status DRAFT) od pierwszego podglądu — widoczny na liście jako „szkic importu”, „Zapisz” = READY, „Zostaw szkic” zapisuje bieżący stan; udostępnienie z przeglądarki otwiera import z linku w „Moje przepisy”. „sól, pieprz” / „sól i pieprz” w jednej linii bez ilości to dwa składniki (`Companions`).

55. WSPÓLNY PASEK WYBORU PRODUKTU (`ProductPickerBar` + `ProductPickerController`, testowalny): „Zmień produkt” / „Dodaj składnik” w przepisie, daniu i podglądzie importu oraz „Zmień produkt” przy linii szkicu Kuchni. Edytowany składnik ma ramkę i etykietę „Edytujesz: …”, reszta jest przygaszona; pasek jest nad klawiaturą, wyniki tuż nad polem. Wyszukiwanie = to samo co Produkty i czat (własne/startowe/zapisane, polska baza, internet po zgodzie), wykluczenia z Profilu, oznaczenia „do potwierdzenia !” / „szacunek AI !”. Ikony ≥ 48 dp: aparat (skan kodu, zdjęcia etykiety — wynik wraca jako produkt przypisany do składnika), plus (nowy produkt z nazwą jako punktem wyjścia), AI (istniejące walidowane zapytanie o szacunek). Podstawienie zachowuje ilość (`FormLines.withProduct`; w Kuchni `SwapVariant`/`AssignProduct`); nic nie jest podmieniane bez wyboru; błędy widoczne. Stan paska (cel, tekst) jest w `rememberSaveable`.

56. USDA SR Legacy pełne jako asset i słownik PL/EN: `usda_sr_legacy.tsv` (7793 pozycji, 1,2 MB; `tools/build_usda_asset.py`, atrybucja w nagłówku; kategorie nieogólne — Baby Foods, Fast Foods, Restaurant Foods, American Indian/Alaska Native, Meals/Entrees — oznaczone `generic=false`, ukryte w wynikach domyślnie, nie usunięte),
    `ingredient_dict.tsv` (`tools/build_ingredient_dict.py` z propozycji `tools/lexicon/ingredient_proposals.tsv`; pozycję USDA wybiera skrypt, kontroluje kod: kategoria, kcal vs 4B+4W+9T z błonnikiem; słownik niesie tylko wskazanie pozycji, nie liczby).
    Rozpoznawacz składników `domain/ingredients/IngredientRecognizer` (bez rozmycia i fonetyki): Sure / Choose (top 3) / Unknown; zbiór złoty (60 fraz, `gold/gold_60.tsv`) i ZAMROŻONY zbiór kontrolny (296 wierszy, `gold/control_set.tsv`, SHA-256 `061bb2c924080652fa344dab104767e6d5041b7e2dd4d5ea92957878fddc2a52`).
    Zmiany zbiorów tylko przez `gold/CHANGES.md` z uzasadnieniem; wynik słownika rozszerzanego po zobaczeniu zbioru kontrolnego oznaczamy jako zanieczyszczony. Rozwój słownika/reguł prowadzimy na przepisach ROZWOJOWYCH (pierwsza szóstka i `ingredient_lists`), nie na zbiorze kontrolnym.

57. Pełny USDA w bazie (Room v33, tabela referencyjna `usda_food`: fdcId, categoryId, category, `hidden` = kategoria nieogólna, description, row = oryginalny wiersz assetu; osobno od `products`, bo `ProductStore.observeAll()` łączy całą tabelę `products` z `product_micro` przy każdej emisji).
    Import przy pierwszym uruchomieniu w tle, wsadowo (`UsdaCatalogImporter`, 500 wierszy na transakcję, znacznik wersji w SharedPreferences `usda_catalog`); odczyt przez `UsdaCatalog` (ukryte kategorie tylko po przełączniku „Pokaż też fast food i dania restauracyjne” w Ustawieniach, `SharedUsdaPrefs`).
    Pomiar na vivo X100 Ultra (debug, 2026-11-20): import 7793 pozycji = 1147 ms; baza `biogem_pro.db` 2,8 MB (+0,5 MB WAL); budowa indeksu rozpoznawacza PL 24 319 + USDA 6 781 = ok. 6,7 s (z tego indeks 5,9 s), pamięć indeksu +14,3 MB, 4 frazy w 4–5 ms (pierwsza 54 ms).
    Indeks 5,9 s jest za wolny do budowy „na kliknięcie”: przy podpięciu do importu budować go raz w tle (lub zawęzić kandydatów FTS-em) — do zrobienia w części (B). Przełącznik „pokaż też” działa na katalog, ale nie ma jeszcze widocznego skutku w UI przepisów (rozpoznawacz nie jest podpięty).

58. Zbiory kontrolne i metodyka: każdy zbiór kontrolny jest mierzony RAZ, potem staje się rozwojowym. Zbiór 1 (296 wierszy, SHA-256 `061bb2c9…`): błędne auto 4,9% [2,8–8,3%] (Wilson). Zbiór 2 (`control_set_2.tsv`, 310 wierszy z 22 przepisów, SHA-256 `79063e76…`):
    błędne auto 5,9% wśród pewnych, bootstrap po przepisach [3,2–8,9%]; nieznane 11,9%; do wyboru z trafieniem 6,5%. Cel < 1% NIE osiągnięty (14 z 15 błędów to wady etykiet — szczegóły i zasady budowy etykiet w `gold/CHANGES.md`).
    Słownik: walidator aliasów (kwalifikator stanu w aliasie musi mieć odpowiednik w opisie USDA; jeden alias = jedna pozycja; flagi kcal vs polska baza; raport `tools/lexicon/dict_validation_report.txt`), grupy „do wyboru” (wiersze `?` w propozycjach: budyń, kurczak, grzyby, pierś z kurczaka, boczek/bekon, żurawina, mascarpone).
    Przymiotniki rozmiaru/jakości/temperatury/przygotowania to KLASA reguł (`IngredientRecognizer.Adjectives`, test syntetyczny `AdjectiveClassTest`), sprawdzana po WSZYSTKICH lematach słowa. Indeks rozpoznawania: cache na dysku (`IngredientIndexService`, klucz = CRC leksykonu/słownika/assetu USDA + liczby produktów + `ALGORITHM_VERSION`),
    budowany raz po imporcie USDA w tle z niskim priorytetem. Przełącznik „Pokaż też fast food i dania restauracyjne” jest UKRYTY w UI do czasu podpięcia katalogu USDA pod wyniki (komponent `UsdaSettings` gotowy).

59. Zbiory kontrolne — zasady etykiet na przyszłość (po dwóch pomiarach, w których większość „błędów” była wadą etykiet): zamiast wzorców `forbid` każdy wiersz ma JAWNĄ LISTĘ DOPUSZCZONYCH PRODUKTÓW (identyfikatory: USDA fdc_id albo kod z polskiej bazy; „brak produktu” tylko po sprawdzeniu OBU baz),
    etykiety powstają PRZED pomiarem, spory rozstrzyga użytkownik arkuszem (TSV, bez wyrażeń regularnych). Zbiór 3: co najmniej 3 różne serwisy PL i 3 EN, żaden z poprzednich. Skorygowanego wskaźnika nie podajemy jako ustalonego, dopóki użytkownik nie oceni arkusza `arkusz_etykiet.tsv` (generator `LabelSheetTest`, seed 20261121).
60. Import przepisu = TRYB ŚCISŁY (`StrictIngredientMatcher`, część B): pamięć wyborów → rozpoznawacz (pewne / do wyboru z top 3 bez domyślnego / nieznane) → adopcja pozycji USDA do `products` (`ProductRepository.adoptCatalog`, bez dublowania po nazwie); alternatywy „A lub B” jako jedna pozycja z obowiązkowym wyborem;
    stan „z puszki” z ilości w tekście; wykluczenia z Profilu w kodzie; bez szacunku AI i bez internetu bez kliknięcia. Formularz przepisu: „DO WYBORU”/„NIEZNANE” wyróżnione, „Pomiń składnik”/„Przywróć”, zapis przepisu zablokowany do decyzji; wybór produktu zapisuje się w pamięci wyborów
    (`ChoiceMemory`, SharedPreferences, edycja/usuwanie w Ustawieniach). Indeks rozpoznawania nie jest FTS: cache na dysku, „indeks w budowie” widoczne tylko przy próbie importu. Natywna sterta: `String.toDoubleOrNull()` alokowało 180–280 MB natywnie na 7,8 tys. wierszy — w gorących pętlach używać `FastNumber.double`.

61. NOWE ŹRÓDŁA DANYCH — DECYZJA UŻYTKOWNIKA (2026-11-20, zastępuje zasadę „tylko domena publiczna”): PZH (tabele wartości odżywczej), CIQUAL (ANSES) i Matvaretabellen mają POTWIERDZONĄ możliwość użycia.
    Wymogi licencji i teksty atrybucji każdego pliku odczytujemy ze źródła przy pobraniu i zgłaszamy użytkownikowi (nie z pamięci; wstępnie: CIQUAL — licencja otwarta z atrybucją ANSES, Matvaretabellen — norweska licencja otwartych danych z atrybucją; DO POTWIERDZENIA). Plik PZH poda użytkownik (ścieżka na życzenie).
    Pliki źródłowe tylko POZA repozytorium (`C:\Gry\BioOS-eval\dane-zrodlowe\`); do repo trafiają skrypty `tools/` i skompresowane assety pochodne z atrybucją (plik `*_NOTICE.txt` na źródło + ekran „Źródła danych” w Ustawieniach). Priorytet dopasowania: PZH → Matvaretabellen/CIQUAL → USDA → OFF.
    Rekord: źródło, ID źródłowe, wersja, licencja/atrybucja, stan (surowy/gotowy), podstawa (100 g/100 ml). Walidacja przed dodaniem: kcal vs 4B+9T+4W(netto)+2 błonnik (±15–20%), suma makro ≤ 100 g/100 g, dozwolona kategoria; odrzucone listą; harmonizacja definicji (błonnik, węglowodany, kJ/kcal) per źródło.
    Budżet pomiaru na telefonie: APK +10 MB, start indeksu z cache < 1,5 s; przy przekroczeniu — kompaktowanie z raportem, bez cichego obcinania. AKTUALIZACJA 2026-11-20: PZH odłożone (użytkownik nie ma pliku; wyłączony wczytywacz `tools/build_pzh_asset.py`, ścieżka w `tools/sources_config.py`; dodanie PZH = osobny krok i osobny zbiór kontrolny 4, bez unieważniania zbioru 3). Priorytet: Matvaretabellen/CIQUAL → USDA → OFF.
    STAN: Matvaretabellen POBRANA i zwalidowana (`tools/build_matvare_asset.py` → `matvare_foods.tsv`, 2114 z 2121 rekordów, 328 KB; raport odrzuceń `tools/lexicon/matvare_validation_report.txt`; `MATVARE_NOTICE.txt`; licencja do potwierdzenia — źródło prosi o podanie jako źródła). Asset JESZCZE NIE używany przez rozpoznawacz.
    CIQUAL: lokalizacja i licencja potwierdzone (data.gouv.fr, `fr-lo` = Licence Ouverte, ANSES), ale serwer ANSES odpowiadał HTTP 503 „Maintenance en cours” w 4 próbach — plik NIE pobrany, wczytywacz wyłączony (`tools/build_ciqual_asset.py`).
    Pokrycie listy braków (sama Matvaretabellen): są mascarpone, ricotta, parmezan, feta (kozia), skrobia ziemniaczana, kasza gryczana i jaglana (ziarno), mąka żytnia/orkiszowa/kokosowa (uwaga: „Kokosmel” 648 kcal wygląda na suszony miąższ, nie mąkę odtłuszczoną), jogurt grecki 2%/10%, kefir, śmietana 10/18/35/37%; BRAK: maślanka (kjernemelk), twaróg chudy/półtłusty/tłusty (są cottage cheese i kvarg 1%/7%), śmietana 12% i 30%.
62. Stan/forma jako twardy warunek i własności (`IngredientRecognizer`, `StateAndPropertyTest`): kandydat USDA ze stanem/formą niewymienioną we frazie (puszka, gotowany, suszony, mrożony, wędzony, odsączony, słodzony, kiszony, solony, zielony/czarny, tłuszcz %) nie jest „pewny”, gdy w tej samej rodzinie pozycji jest wariant zgodny z frazą, a o innym stanie
    (odsączenie wynika z puszki). Homonimy „białko”, „śmietana” zawsze do wyboru. Negacja „nie-” zachowana w lemacie („niesolone” ≠ „solone”). Słowo bez ogonków, będące dosłowną formą jednego lematu i możliwą formą drugiego po złożeniu znaków („maki”), nigdy nie daje auto (`PolishMorphology.foldCollision`).
    Zdrobnienia kulinarne (pomidorki, ogóreczki, ziemniaczki…) = formy podstawowe (mapa w kodzie; „papryczka” celowo nie jest zdrobnieniem papryki). Literówki nigdy nie dają auto (test: 391 literówek, 0 auto). `ALGORITHM_VERSION` = 4 (unieważnia cache indeksu).
63. WAKE WORD: bez prac do decyzji użytkownika; nie obiecujemy nasłuchu przy wyłączonym ekranie; gotowe modele openWakeWord są na licencji niekomercyjnej CC BY-NC-SA 4.0 (nie używać bez zmiany licencji/własnego modelu).

64. Matvaretabellen i CIQUAL w rozpoznawaczu (decyzja użytkownika 2026-11-20: użycie potwierdzone). Matvaretabellen: licencja CC BY 4.0, WYMAGANE cytowanie dokładnie: „The Norwegian Food Composition Table 2026. The Norwegian Food Safety Authority. www.matvaretabellen.no (matvaretabellen.no)” (wersja 2026, opublikowana styczeń 2026; pobrane 2026-11-20; użytkownik pisał „listopad 2024” — strona wydawcy podaje 2026).
    CIQUAL 2020 (Zenodo 10.5281/zenodo.4770202, CC BY 4.0; serwer ANSES w konserwacji, wersja 2020 nie najnowsza; tekst cytowania do potwierdzenia). Assety `matvare_foods.tsv` (2114) i `ciqual_foods.tsv` (2294 z 3186; reszta bez makro/niespójna), `*_NOTICE.txt`, atrybucja w O aplikacji. Wszystkie pozycje mają nazwę angielską (0 bez).
    Dopasowanie po nazwach angielskich; norweskie tylko jako alias techniczny. „Pewna” pozycja z tych źródeł TYLKO przez alias słownika (`M:`/`C:` w `ingredient_proposals.tsv`) albo dokładną nazwę EN; inaczej najwyżej „do wyboru” i niżej w kolejności niż inne źródła. Priorytet kandydatów równych: słownik > własne > Matvaretabellen/CIQUAL (tylko zakwalifikowane) > USDA > OFF.
    Twardy warunek stanu/formy i reguła „głowy” opisu dotyczą nadal tylko USDA. `ALGORITHM_VERSION` = 5. Rejestr zmian słownika i znany nietrafiony kandydat „Kokosmel”: `gold/CHANGES.md`.

65. Indeks rozpoznawania — wydajność i status źródeł (2026-11-20). Pomiar na vivo X100 Ultra (debug, 35 508 pozycji = PL 24 319 + USDA 6 781 + Matvaretabellen 2114 + CIQUAL 2294): start z cache 921–960 ms (klucz wersji 14 ms, wczytanie baz ok. 0,55 s, odczyt cache 0,18–0,2 s, struktury 0,13–0,15 s), Java +17,5…30 MB, natywna 18 MB; budowa bez cache ok. 4,1 s (natywna do 130 MB, regexy/lematyzacja).
    Wcześniejszy pomiar 4335 ms to HIPOTEZA „pierwszy start po instalacji, równoległe zadania startowe” — NIE ustalona przyczyna; gdyby wolny start wrócił, zapisać czasy etapów (logi `indeks etap:` w `IngredientIndexService`). CIQUAL JEST w aplikacji: `ciqual_foods.tsv` (2294 z 3186 rekordów wydania 2020-07-07, Zenodo 10.5281/zenodo.4770202, CC BY 4.0; ANSES w konserwacji, cytowanie do potwierdzenia — `CIQUAL_NOTICE.txt`, „O aplikacji”); klucz cache zawiera CRC obu assetów (`mv…`, `cq…`).
    Priorytet kandydatów równych: słownik nadrzędny — pozycja referencyjna dopasowana TYLKO dokładną nazwą EN (bez aliasu słownika) ustępuje kandydatom z aliasem słownika, także USDA.
66. Partia słownika nr 1 (punkt 8): luki wyłącznie z przepisów ROZWOJOWYCH (zbiory 1 i 2, 12 przepisów z testu na telefonie; zbiór 3 jeszcze nie istnieje, `ingredient_lists_heldout` NIE użyte). Wpisy `U:<fdc>`/`M:`/`C:` wskazują pozycję wprost (skrypt `tools/build_ingredient_dict.py`; walidator aliasów: stan/forma/tłuszcz %, jeden alias = jedna pozycja).
    Klasy: dodano czasowniki „roztopić”, „wrzeć” i rozmiary „nieduży/niewielki”. Arkusz kontrolny 25 NOWYCH wierszy: `tools/make_dict_sheet.py`, seed 20261123, plik poza repo `C:\Gry\BioOS-eval\zbior-zloty\arkusz_slownik_25_b.tsv` (TAK/NIE; poza pierwszymi 60). Pomiar na zbiorach 1–2 po partii to wynik ROZWOJOWY (zanieczyszczony: luki wzięte z tych zbiorów).

67. Poprawki klasowe lematyzacji (2026-11-20, `ALGORITHM_VERSION` = 6): przy wielu lematach tej samej klasy wygrywa lemat ze słownictwa kulinarnego (`words_pl.txt`): „puszki” → puszka (nie puszek), „ryżu” → ryż (nie ryża) — wcześniej „pomidory z puszki” traciły stan „canned” i były tylko „do wyboru”; słowo SPOZA leksykonu w dopełniaczu przymiotnika „-ego” → „-y” („szklarniowego” → „szklarniowy”).
    „cukier wanilinowy” zostaje nieznany (brak pozycji). Zbiór 3 — PRZYGOTOWANIE (bez pomiaru i bez hasha, do czasu poprawek z arkusza `arkusz_slownik_25_b.tsv`): zebrano 18 przepisów / 244 linie z 6 serwisów (PL: poprostupycha.com.pl, mojegotowanie.pl, smakowitaekipa.pl; EN: budgetbytes.com, minimalistbaker.com, bbcgoodfood.com) w `C:\Gry\BioOS-eval\zbior3\recipes3_raw.json` (poza repo); wymagane min. 600 decyzji i ≥ 3 PL — PL jeszcze za mało. Etykiety: jawne listy dopuszczonych ID z katalogu WSZYSTKICH źródeł (USDA, Matvaretabellen, CIQUAL, PL/OFF), tworzone bez patrzenia na predykcje; drugi model tylko jako filtr sporów (maks. 25, TAK/NIE).
    Tabela błędów zbiorów 1–2 do oceny: `C:\Gry\BioOS-eval\zbior-zloty\bledy_zbiory_1_2.tsv` (23 wiersze: 21 wad etykiet, 2 sporne, 0 pewnych prawdziwych błędów wg wstępnej klasyfikacji — do potwierdzenia przez użytkownika).

68. Czat Kuchni — miary i „zignorowane” (zgłoszenie z telefonu 2026-11-20): `Quantity` ma `measure` (ilość tekstem: „1 szklanka”, „2 łyżki”, „250 ml”), `eggSize`, `unitOnly`; model podaje pole `miara`/`rozmiar`, gramy liczy KOD (`MeasureResolver`: dane produktu → znane gęstości płynów z założeniem „!” → pytanie „podaj gramy albo ml”).
    `LiquidDensity` (wartości od użytkownika): woda 1,0; mleko 1,03; napoje gazowane 1,04; sok 1,05; olej 0,92; miód 1,4 — tylko gdy produkt nie ma gęstości w danych. `ProductPhrase` wycina wszystkie formy jednostek i liczby z nazwy („łyżki pieprzu” → pieprz; liczba mnoga bez liczby = pytanie „Ile łyżki…?”, pojedyncza „szklanka” = 1).
    Rozmiar jaja (`EggSize`): S/M/L/XL (UE) → small/medium/large/extra large (USDA) po masie jaja w skorupce; wagi sztuki bez skorupki z USDA food_portion pozycja 171287 (small 38, medium 44, large 50, extra large 56, jumbo 63 g) — PRZYBLIŻENIE, zawsze „!”.
    `IgnoredGuard`: fragment „zignorowany” przez model, który jest składnikiem z ilością/miarą, wraca jako polecenie dodania; pozostałe są pokazane jako „Pominięte (to nie jest składnik z ilością — rozmowa/komentarz)”. Nic nie znika bez widocznego powodu. Poprawki słownika z arkusza 25_b: żeberka wołowe → „lean and fat”, drożdże i „boczek wieprzowy” → do wyboru, mąka migdałowa → Matvaretabellen „Almond flour”.

69. ZMIANA PLANU (decyzja użytkownika): program pomiarowy ograniczony, główna ścieżka = rozmowa live. Kolejność: A) poprawki (jeden rozstrzygacz, test wyścigu, test UI), B) zbiór kontrolny 3 w wersji ok. 300 decyzji z min. 6 serwisów (3 PL, 3 EN, PL ok. 60%), pomiar RAZ, potem ZAMROŻENIE rozpoznawacza (zmiany tylko za błędy z użycia, każda z testem regresji, bez nowych zbiorów; lokalny dziennik poprawek = główna miara jakości), C) spike rozmowy live (harness debug, bez integracji do czasu wyniku).
    A1 zrobione: JEDEN rozstrzygacz `SharedResolver` (implementacja `StrictIngredientMatcher.resolve`, wspólny rdzeń z importem: pamięć wyborów → rozpoznawacz → wykluczenia → zapis produktu). Czat (`DefaultKitchenToolExecutor.addOne`) pyta go PO produktach użytkownika (własne/z etykiety) i frazach z marką; „nieznane” wraca do dotychczasowej drabiny (internet, szacunek AI). Test parytetu `SharedResolverParityTest` (49 fraz PL+EN). „pieprz” = do wyboru czarny/biały/cayenne (reguła stanu traktuje „black” w nazwie jako stan; zostawione bez zmian), „pieprz czarny” = pewne.
    A2: wyścig zamykania bazy w testach UI — `TestGraph.close()` opróżnia kolejki Room; 10 kolejnych pełnych przebiegów pakietu `com.bioos.ui.*` zielone. A3: `ChatMessagesTests` (Compose) dla „Pominięte (…)” i „BEZ ILOŚCI … podaj gramy albo ml”. `ProductPhrase`: „z puszki”/„w puszce” zostaje w nazwie (stan), nie jest ilością.

70. Przyprawy — jawny wpis domyślny (decyzja użytkownika): kolumna „domyślny=tak” w propozycjach słownika, DOZWOLONA TYLKO dla USDA „Spices and Herbs” (skrypt odrzuca resztę: oleje, masło, sery, orzechy, mąki, cukier, miód — nigdy domyślnie). Wynik z `Decision.Sure.isDefault` jest oznaczany „!” w UI (czat: „Domyślny wybór przyprawy … !”, import: notatka linii).
    Dla pozycji z kategorii przypraw kolor w nazwie (black/green) nie jest stanem. Teraz „pieprz” = pieprz czarny (domyślny, „!”), „pieprz biały” = biały, „cayenne” osobno; „oliwki”, „kakao”, „masło” i „olej” (grupa: rzepakowy/słonecznikowy/oliwa) zostają „do wyboru” (test `RefSourcesTest`). `ALGORITHM_VERSION` = 7.

71. SPIKE ROZMOWY LIVE (Gemini Live, `gemini-3.8-live`; harness `app/src/test/java/com/bioos/spike/LiveSpikeTest.kt`, scenariusze `tools/live-spike/scenarios.tsv`, raporty i nagrania TTS poza repo w `C:\Gry\BioOS-eval\live-spike\`; klucz tylko w pliku/zmiennej poza repo). Wynik 2026-11-20 (21 wypowiedzi, głos TTS Paulina, bez szumu): z kontekstem (marki, moje słowa, ostatnie produkty) 19/21 wg oceny automatycznej, po poprawce dwóch błędów oceny 21/21;
    bez kontekstu 16/21, po poprawce jednego błędu oceny 17/21 (błędy: nierozpoznana marka „Deco Moreno” → „Collitali Moreno”, `popraw` zamiast `dodaj`, brak wywołania, zdublowane wywołanie z poprzedniej wypowiedzi). Liczby wymyślone przez model: 0 w obu. Czas do pierwszej odpowiedzi od końca mowy: mediana 0,72–0,75 s, P90 0,84–0,92 s. Narzut narzędzia: średnio ok. 150 ms.
    Koszt przebiegu 21 wypowiedzi (ok. 3,4–4,6 min sesji) wg cennika ze STRESZCZENIA (3,00/12,00 USD audio in/out, 0,75/4,50 tekst za 1 mln tokenów; dosłowna tabela nieodczytana): 0,30 USD bez kontekstu, 0,33 USD z kontekstem (liczone sumą zużycia po turach). WARUNEK: koniec wypowiedzi musi sygnalizować aplikacja (activityStart/activityEnd, VAD na telefonie) — VAD serwera nie zamykał wypowiedzi po ciszy z samych zer.
    Ograniczenia testu: jeden polski głos syntetyczny, czyste nagrania, brak szumu kuchni, 10 wypowiedzi na żywo użytkownika jeszcze nie wykonano.

72. SPIKE LIVE — WYNIKI PO ZAMROŻENIU OCENY (2026-11-21; kryteria `tools/live-spike/scoring_criteria.md`, SHA-256 `6fdfc351…`; metryka A = „co”, B = „co + argumenty, bez nadmiarowych wywołań”; n = 21 wypowiedzi na przebieg; przedziały Wilsona 95%). Cennik Live odczytany DOSŁOWNIE ze strony Google: audio 3,00 USD wejście / 12,00 USD wyjście, tekst 0,75 / 4,50 USD za 1 mln tokenów (brak wiersza context caching dla Live; dokumentacja nie mówi, czy kontekst poprzednich tur jest rozliczany ponownie).
    `gemini-3.8-flash` (wariant zapasowy): wejście 0,75 / wyjście z myśleniem 3,75 USD za 1 mln tokenów do 31.12.2026 (od 1.01.2027 1,50 / 7,50); osobnej ceny audio brak. Plan bezpłatny: dane „used to improve our products = Yes” (płatny: No).
    LIVE, koniec wypowiedzi znany (cały plik, 4 warianty audio: czyste, szum różowy 10 i 5 dB, biały 10 dB; n = 84 na kontekst): z kontekstem A 81% [71–88], B 65% [55–75]; bez kontekstu A 71% [61–80], B 58% [48–68]. LIVE z VAD klienta (`EndpointDetector`): czyste audio A 19/21 = 90% [71–97], B 86% (z i bez kontekstu), ale w szumie VAD gubi większość wypowiedzi (szum różowy 10 dB: 13 z 21 bez wykrytej mowy, 5 dB: 10 z 21; A 38–43%).
    WARIANT ZAPASOWY (transkrypcja Gemini + `gemini-3.8-flash` z wywoływaniem narzędzi + nasz rozstrzygacz; n = 84 na kontekst): z kontekstem A 90% [82–95], B 88% [79–93]; bez kontekstu A 82%, B 80%. Czas do pierwszego wywołania narzędzia mediana 5,0–6,4 s (kryterium < 2 s NIE spełnione). Koszt 21 wypowiedzi 0,15–0,22 USD (Live 0,29–0,40 USD).
    Liczby wymyślone: Live 3 przypadki w 8 przebiegach oracle (jeden z kontekstem, dwa bez), wariant zapasowy 0. Czas Live: mediana 0,58–0,69 s. NIEROZSTRZYGNIĘTE: Live z oracle (długi ogon ciszy w oknie aktywności) wypada gorzej niż z VAD klienta na czystym audio (14/21 vs 19/21) — wynik Live w szumie jest zmieszany z jakością końca wypowiedzi.
    Kryterium V2-4b (A i B ≥ 90% z kontekstem także w szumie i na nagraniach użytkownika, 0 wymyślonych, < 2 s): NIE spełnione przez żaden wariant (Live: trafność i odporność VAD w szumie; zapas: czas). Nagrania użytkownika (`tools/live-spike/NAGRANIA.md`) jeszcze nie wykonane.

73. WARIANT „JEDNO WYWOŁANIE” + VAD W SZUMIE (2026-11-21; kryteria zamrożone przed przebiegiem: `tools/live-spike/scoring_direct.md`, skrót SHA-256 `28d05ba1…`). Dźwięk (audio/wav) idzie bezpośrednio do modelu tekstowego z narzędziami w jednym `generateContent`, myślenie na najniższym obsługiwanym poziomie (`minimal`: gemini-3.5-flash-lite, gemini-3.1-flash-lite; `low`: gemini-3.8-flash — dla niego `minimal` zwraca błąd), nagranie nie zostaje w historii.
    Ceny dosłownie ze strony cennika: 3.5 Flash-Lite 0,30 USD wejście (tekst i audio) / 2,50 wyjście; 3.1 Flash-Lite 0,25 tekst / 0,50 audio / 1,50 wyjście; 3.8 Flash 0,75 / 3,75 do 31.12.2026, od 1.01.2027 1,50 / 7,50 (koszt 21 wypowiedzi ok. 0,31–0,44 USD, ponad limit 0,30). Audio: 32 tokeny/s wg /docs/audio; połączenie audio + narzędzia w jednym zapytaniu działa (potwierdzone przebiegami; dokumentacja tego wprost nie opisuje).
    WYNIKI (z kontekstem, n = 21, B czyste / różowy 10 dB / różowy 5 dB / biały 10 dB; mediana do pierwszego wywołania; koszt 21 wypowiedzi): gemini-3.8-flash 19 / 19 / 16 / 17 (90% [71–97] / 90% / 76% / 81%), 2,4–3,2 s, 0,16–0,22 USD — SPEŁNIA wszystkie kryteria (czas < 3,5 s, B ≥ 85% czyste i ≥ 80% szum 10 dB, 0 liczb wymyślonych, koszt ≤ 0,30 USD wg ceny z 2026).
    gemini-3.5-flash-lite 16 / 14 / 9 / 12, 1,0–1,2 s, 0,04 USD; gemini-3.1-flash-lite 15 / 13 / 12 / 11, 1,1–1,5 s, 0,04–0,05 USD — NIE spełniają trafności (błąd: `popraw` zamiast `dodaj`; w tym wariancie model nie widzi, co użytkownik mówił wcześniej, tylko wywołania i odpowiedzi narzędzi).
    Dla porównania: wariant z osobną transkrypcją + gemini-3.8-flash 88% B, 5–6 s; Live (cały plik) 65% B. UWAGA: wynik gemini-3.8-flash na nagraniach TTS (jeden głos, czysty i syntetyczny szum); nagrania użytkownika dopiero będą (L, C, W, N).
    VAD W SZUMIE (laboratorium `C:\Gry\BioOS-evaladlabadlab.py`; granice mowy z czystego TTS): obecny `EndpointDetector` poprawne granice 21/21 czyste, 1/21 różowy 10 dB, 2/21 różowy 5 dB, 1/21 biały 10 dB — PRZYCZYNA: próg 2,8× szumu przy SNR 10 dB (3,16×) przepuszcza tylko najgłośniejsze ramki, ciągłość mowy się rwie, licznik ciszy 700 ms ucina wypowiedź; szum oceniany tylko z pierwszych 200 ms, bez śledzenia i bez histerezy; sam filtr 300–3400 Hz nie pomaga (5/21, 0/21, 2/21).
    Energia w paśmie + śledzenie szumu (20. percentyl z 1,5 s) + histereza (włącz 2,0×, trwaj 1,4×, start 6 z 8 ramek) 20/21 w każdym szumie, 0 fałszywych aktywacji na 1 min szumu (różowy, biały, cisza). WebRTC VAD (agresywność 2 i 3): różowy 1/21 i 0/21 (nie kończy wypowiedzi), biały 20–21/21, 10 fałszywych aktywacji na 1 min szumu różowego. Silero VAD (ONNX): 21/21 we wszystkich wariantach, 0 fałszywych aktywacji.
    Licencje (ze źródeł): Silero VAD — MIT, model ONNX 2,3 MB (warianty 16 kHz ok. 1,25 MB), wymaga runtime ONNX (rozmiar/bateria niezmierzone); wrapper WebRTC VAD — MIT (licencja samego kodu WebRTC do potwierdzenia w źródle). Szum syntetyczny i stacjonarny — prawdziwy szum kuchni dopiero z nagrań N01–N05.

## ZNANE PROBLEMY NARZĘDZI
- Kotlin: `Backend Internal error: Exception during IR lowering` (compileReleaseKotlin) i `Back-end (JVM) Internal error: Couldn't transform method node` (compileDebugKotlin) w pełnym `assembleDebug assembleDebugAndroidTest test --rerun-tasks`.
  PRZYCZYNA USTALONA (log z `--stacktrace`, 2026-11-20): `java.lang.OutOfMemoryError: GC overhead limit exceeded` w demonie kompilatora Kotlina (domyślnie dziedziczył 2 GB z `org.gradle.jvmargs`); komunikaty „IR lowering”/„method node” to maskowany brak pamięci.
  NAPRAWA: `gradle.properties`: `org.gradle.jvmargs=-Xmx3072m`, `kotlin.daemon.jvmargs=-Xmx3072m` (bez zmiany wersji AGP/Gradle/Kotlina). Po zmianie: pełny przebieg bez błędu. Logi: `C:\Gry\BioOS-eval\compiler-bug\`. Gdyby wrócił — zwiększyć do 4 GB.

## ANDROID 16 (SDK 36) — przegląd zmian zachowania pod nasze funkcje
- Alarmy: bez zmian względem 14/15 (zgoda „Alarmy i przypomnienia” domyślnie cofnięta; flow z `canScheduleExactAlarms`). Receiver alarmu tylko pokazuje powiadomienie
  (nie startuje serwisu), więc ograniczenia startu FGS z tła nas nie dotyczą. NIEPEWNE: kwoty JobScheduler w 16 mogą opóźniać zapasowe zadanie WorkManager (stąd alarm jest ścieżką główną).
- Serwisy: typy connectedDevice/location/microphone startowane wyłącznie z UI po nadaniu uprawnień (wymóg od 14); dataSync usunięty; BOOT_COMPLETED tylko przelicza alarm.
- BLE: H9 bez parowania (bond), więc nowe zachowania „bond loss” z 16 nas nie dotyczą. NIEPEWNE: zachowanie `connectGatt(autoConnect=true)` + auto-reconnect na SDK 36 — do sprawdzenia na telefonie.
- Zdjęcia: aparat przez TakePicture do prywatnego FileProvider (bez uprawnień do mediów) — bez zmian.
- UI: edge-to-edge obowiązywało już od targetSdk 35 (Scaffold obsługuje insety); brak `onBackPressed`/`BackHandler` — predictive back działa domyślnie (wstecz zamyka aplikację z dowolnej zakładki).
- Biblioteki natywne (arm64): `libandroidx.graphics.path`, `libbarhopper_v3` (ML Kit), `libimage_processing_util_jni`, `libsurface_util_jni` (CameraX 1.4.2) — wszystkie wyrównane do 16 KB (sprawdzone na APK).
- Ograniczenia producenta (vivo/OriginOS: autostart, bateria) nie są objęte SDK — patrz instrukcja w Check-in.

## ZROBIONE KROKI (hashe commitów w `git log`)
| Krok | Commit | Co |
|---|---|---|
| 0 | `43fcc5f` | CLAUDE.md i `.env` w `.gitignore` |
| 1a | `666b808` | usunięto Tapo |
| 1b | `312612a` | usunięto SleepLab |
| 2 | `7bec09e` | baza v8: migracja 7→8, eksport schematu, backup JSON |
| 3 | `3b85b13` | profil i onboarding (Room v9, disclaimer, ekran Profil, cele z `DailyTargets`/`EnergyMath`) |
| Fix | `23b5e89` | zapis celu profilu (stara waga docelowa blokowała walidację) |
| Cele | `0870752` | cel żywieniowy + priorytety treningu, podział tygodnia, ostrzeżenia, Room v10 |
| Fix 2 | `62022b3` | zapis profilu w UI (globalny przycisk zapisu, nieanulowalny zapis, jawne wyniki) |
| Sprzątanie | `baf053b` | usunięto tymczasowe logi diagnostyczne (zostają tylko błędy `BioLog.e`) |
| Docs | `ec4a545` | decyzje i zrobione kroki |
| 4 | `c3c6fd9` | seria wagi (Room v11), adaptacyjny cel kcal z wyjaśnieniem na ekranie Dieta |
| 5a | `6e5fc46` | katalog ćwiczeń ze stałymi ID, migracja historii (Room v12), Atlas po ID + ViewModel + downsampling |
| 5b | `5767a61` | progresja (double progression), objętość, blok i deload, detektor przemęczenia |
| 5c | `eedbc32` | generator planu, plan w Room (v13), TrainingService |
| 5d | `ab054c4` | ekran Siła: trening dnia z planu, uzasadnienie ciężaru, „Czuję się słabiej”, timer przerw |
| 6a | `816ba6c` | pełne pomiary ciała (Room v14), zdjęcia prywatne, wykresy trendu, ekran Ciało |
| Fix 3 | `2e6622c` | wyścig przy starcie ProfileRepository (init przed polem) |
| 6b | `1e23310` | algorytm Tygodniowej Korekty (domain, reguły 1–9 + bezpieczeństwo, testy) |
| 6c | `4ccdd41` | ekran Check-in, raporty w Room (v15), wykonanie zmian istniejącymi mechanizmami |
| 6d | `ecc1683` | przypomnienia niedzielne (alarm + WorkManager), instrukcja vivo |
| 6e | `56efc3d` | reguły utrzymania M1–M5 (M4 przed M3) |
| 6f | `66e04e6` | testowy alarm za 2 minuty, zgoda na powiadomienia tylko w kontekście |
| 7a | `ca85747` | H9: HeartRateSource + Mock, filtr R-R, surowe R-R (Room v16), poranny protokół HRV, decyzja dnia |
| 7b | `35ea6d9` | ekran Dziś (pierwsza zakładka), spójność Check-in z porannymi zapisami |
| 7c | `d832791` | serwis rdzenia tylko connectedDevice, osobne serwisy GPS i mikrofonu, uprawnienia w kontekście |
| 8a | `e29f220` | AiBridge rozbity: providers, prompts, parsers, payload (+ testy parserów) |
| 8b | `0d4ae22` | lista modeli AI edytowalna w ustawieniach, brak nazw modeli w kodzie |
| 8c | `d9466cc` | wyniki AI (kcal/makro) jako szacunek do potwierdzenia (Room v17), potwierdzanie i poprawki |
| 8d | `804e3f2` | ekran „Jakie dane idą do AI” |
| 9a | `e17551e` | compileSdk/targetSdk 36, jawny zakaz ruchu niezaszyfrowanego |
| 9b | `51bec4f` | licznik kroków niezależny od życia procesu |

Poprzedzające (przed krokiem 0): `f6b3578` baseline, `dff8f36` infrastruktura testów + `domain/` (EnergyMath, HeartRateZones).
Zasady wyniesione z błędów kroku 3: logika kliknięcia i zapisu w testowalnych klasach (nie w Composable); jedno źródło prawdy
dla każdej danej; zapisy użytkownika nieanulowalne i z jawnym wynikiem w UI; po zmianie UI sprawdź WSZYSTKIE przyciski zapisu.

## V2 — KUCHNIA LIVE
Źródło: `BioOS-V2-PLAN.md` (sekcje 1–5 i 7). Nowy moduł powstaje RÓWNOLEGLE do starego `LiveAssistant` jako nowa zakładka „Kuchnia Live”.
Stary `LiveAssistant`, `SmartVoiceNote` i `BackgroundChatWake` zostają NIETKNIĘTE, dopóki użytkownik nie napisze „usuń”
(w V2-5 stary nasłuch tylko oznaczamy w ustawieniach jako „stary”).

### Wymagania
- Rozmowa głosowa z AI (głos w obie strony, odpowiedź głosem i tekstem); rozmowy zapisane w bazie, lista i wznowienie z pamięcią (transkrypty + streszczenia).
- Start hasłem „Hej Bajo”; dyktowanie składników z gramaturą; ignorowanie rozmów obok (po treści); z dyktowania powstaje danie
  (zapis jako danie do ponownego użycia ALBO posiłek w dzienniku); dzienne kcal/makro/mikro aktualizują się z jednego źródła prawdy.
- Pytania w trakcie przepisu („co gdybym dał majonez zamiast jajek”), „znajdź przepis”, „nie zjem tyle, przebuduj menu”.
- Bez pikania mikrofonu: własne przechwytywanie dźwięku (`AudioRecord`) + VAD, BEZ systemowego `SpeechRecognizer`, bez sygnałów dźwiękowych.

### Ograniczenia
- ZADZIAŁA: dyktowanie → szkic → potwierdzenie → danie/posiłek → sumy dnia; „co jeśli” (liczby liczy KOD, AI opisuje smak/strukturę);
  wznowienie rozmowy; brak pikania; przebudowa menu w rozmowie.
- Z OGRANICZENIAMI: „Hej Bajo” działa w „trybie kuchennym” (włączany raz, stałe powiadomienie, auto-wyłączenie po bezczynności) — to NIE jest nasłuch 24/7;
  po restarcie telefonu tryb trzeba włączyć ponownie. AI odfiltruje cudze rozmowy po treści, ale nie rozpozna CZYJ to głos → nic bez potwierdzenia.
  Polskich produktów może brakować w Open Food Facts → dane z etykiety (dyktowanie/zdjęcie) jako własny produkt. Sumy z wag surowych;
  porcja z wagi gotowego dania, inaczej przybliżenie. „Znajdź przepis” na start = propozycja AI (wykluczenia z profilu, składniki dopasowane do bazy).
- NIE ZADZIAŁA: nasłuch całą dobę odporny na restart i oszczędzanie baterii vivo; rozpoznanie mówiącego; makro z głowy AI (zawsze baza/etykieta, brak → pytaj);
  zerowy koszt (strumień audio do chmury kosztuje — hasło i VAD działają na telefonie, do chmury dźwięk idzie dopiero po „Hej Bajo” i tylko gdy mówisz).

### Architektura: głos → mózg z narzędziami → szkic → dane
1. Głos (telefon): przechwytywanie, VAD, hasło, odtwarzanie. Wymienialny `VoiceEngine` (jedna implementacja na start: Gemini Live albo OpenAI Realtime — wybór po teście;
   tryb zapasowy STT → LLM → TTS za tym samym interfejsem). Claude nie ma głosu realtime, może być „mózgiem” w łańcuchu.
2. Mózg (AI z function calling): `szukaj_produktu`, `dodaj_składnik`, `usuń_składnik`, `zmień_ilość`, `podmień_składnik` (symulacja różnicy), `zapisz_danie`,
   `zapisz_posiłek(typ)`, `pokaż_sumy_dnia`, `znajdź_przepis`, `przebuduj_menu`. Liczby kcal/makro/mikro wyłącznie z narzędzi (kod + baza), nigdy z pamięci modelu.
3. Szkic (draft): bieżące składniki rozmowy = szkic dania widoczny na ekranie; dopiero potwierdzenie zapisuje do bazy.
4. Dane (Room): produkty (na 100 g, mikro), dania (rozszerzenie istniejących `saved_dishes`, nie druga tabela), rozmowy/wiadomości/streszczenia, istniejący dziennik.
   Każda zmiana schematu = migracja + test + kopia JSON.
5. Prywatność: dźwięk NIE jest zapisywany (tylko transkrypt, usuwalny przez użytkownika); po „Hej Bajo” dźwięk idzie do dostawcy AI (także osoby w pobliżu);
   ekran „Jakie dane idą do AI” zostaje rozszerzony o głos.
- Menu („nie zjem tyle”): cel kcal nadal z `AdaptiveCalories`; AI NIE obniża celu po cichu — proponuje mniejszą objętość przy tych samych kcal;
  ręczna zmiana celu tylko z ostrzeżeniem i zapisem w historii.

### Zasady pracy V2
- Jedno źródło prawdy dla każdej liczby (dziennik, cele, produkty); przed zmianą sprawdź wszystkie miejsca UI, które to zapisują/odczytują.
- Żadnych cichych `return` przy błędach: zawsze komunikat.
- Każdy krok: testy JUnit, build, migracja z testem, logiczne commity, kopia JSON bazy, test na telefonie przed następnym.
- Raport max 40 linii: najpierw lista commitów, potem „co kliknąć na telefonie” i czego nie sprawdzono.
- Nazw modeli AI nie wpisujemy na sztywno (lista w ustawieniach, jak w decyzji 24).

### Decyzje V2 (ustalone)
1. Stary nasłuch w tle (nie włącza się, nie reaguje na hasło, słaby zasięg, nie rozumie mowy, piszczy): NIE naprawiamy, budujemy nowy od zera (V2-5); stary oznaczony „stary”.
2. Hasło: „Hej Bajo”. Silnik hasła wybierany po teście na telefonie (spike w V2-5: openWakeWord z własnym modelem vs Vosk; Porcupine tylko po sprawdzeniu licencji).
3. Silnik rozmowy: JESZCZE NIEWYBRANY (Gemini Live / OpenAI Realtime / STT→LLM→TTS). Klucz kupujemy dopiero po teście na własnym polskim głosie. Interfejs `VoiceEngine` + tryb zapasowy.
4. Tryb kuchenny: włączany raz, działa także przy wygaszonym ekranie i reaguje na „Hej Bajo” do auto-wyłączenia po bezczynności (domyślnie 2 h) albo przycisku Stop.
   Usługa foreground `microphone` startowana wyłącznie z widocznej akcji w aplikacji.
5. Zapis do dziennika: TYLKO po potwierdzeniu (głosem „zapisz” albo tapnięciem). Po testach wrócimy do rozmowy o auto-zapisie.
6. Przepisy: propozycje AI + import własnego przepisu (tekst, strona przez „Udostępnij”/link, zrzut ekranu). Strony: przetwarzanie na telefonie (Recipe/JSON-LD albo tekst).
   Linki do Instagrama/TikToka/Facebooka niezawodnie nie działają (logowanie) → prośba o wklejenie opisu lub zrzutu, bez obchodzenia logowania.
   Brakujące gramatury: pytaj, nie zgaduj.

### Kroki V2 — DO ZROBIENIA
- V2-0: audyt `LiveAssistant`/`SmartVoiceNote`/`BackgroundChatWake`/`PersistentBgChatTestCard`/`VoiceCueHelper`, struktura pakietów, ryzyka (bez zmian w kodzie).
- V2-1: ZROBIONE (kod w `domain/products`, `data/products`, `ui/products`; Room v18 `products`). Decyzje: produkty (własny/OFF/z etykiety) w jednej tabeli, wartości na 100 g,
  mikro opcjonalne (NULL ≠ 0); zapis TYLKO przez `ProductRepository` z wymuszonym potwierdzeniem liczb i walidacją; wynik OFF trafia do bufora jako niepotwierdzony;
  zmiana liczb produktu z OFF zmienia źródło na „własny”; zdjęcie etykiety = AI tylko przepisuje tabelę (nie zgaduje), zdjęcie nie zostaje na telefonie;
  „dyktowanie” = klawiatura głosowa + parser w kodzie (bez mikrofonu aplikacji). Wejście: ikona „Produkty” w górnym pasku. Skaner kodów (decyzja użytkownika): ML Kit `barcode-scanning` w wersji WBUDOWANEJ (offline) + CameraX 1.4.2 (1.3.x miało bibliotekę natywną niewyrównaną do 16 KB);
  uprawnienie CAMERA tylko dla skanera, proszone w kontekście przez `rememberPermissionGate`; kod przechodzi filtr `BarcodeStabilizer` (poprawna suma EAN, 2 odczyty) i idzie do `ProductRepository.lookupBarcode`.
  Zasada od tego kroku: NIE commitujemy przy czerwonych testach (`HeartRateHubTest` był czerwony od 7a — wyścig testu z korutynami huba, naprawiony w `66d633f`).
- V2-2: ZROBIONE (`domain/dishes`: `DishCalc`, `DishSimulator`, `PortionCalc`; `data/dishes/DishService`; Room v19: kolumny w `saved_dishes` i `nutrition_logs`). Decyzje: wartości zawsze z bazy produktów
  (`EstimateSource.DATABASE`); NULL ≠ 0 (`NutrientSum.complete`, flaga `microIncomplete` w daniu i wpisie dziennika); nieznany składnik = wynik `Unknown`, bez sum; waga gotowego dania opcjonalna
  (bez niej porcje z sumy surowych i znacznik „~”); porcje zawsze z ZAPISANYCH sum dania (zmiana/usunięcie produktu nie zmienia zapisanych dań); zapis posiłku tylko przez `DishService` do `nutrition_logs`
  z `mealType`. UI jeszcze nie podpięte (V2-3). Znany dług: stary przycisk „Zjedz Xg” w „Moje Dania” liczy przez `OfflineMeals.createPortionLogFromSavedDish` (dolicza zmyślone 300 mg sodu) —
  do przepięcia na `DishService` przy V2-3.
- V2-3: ZROBIONE (commity `7ca2553`, `af07b5f`, `34e059d`, `6ea3f0d`, `f864c2d`; Room v20). Decyzje:
  • Zakładka „Kuchnia” w dolnym pasku (7. zakładka; `BioBottomBar`: zwykły pasek, gdy zakładka ≥ 64 dp, inaczej przewijany). Stary asystent w Diecie nietknięty.
  • Warstwa narzędzi niezależna od dostawcy: model zwraca JSON z akcjami (`KitchenReplyParser`, schemat walidowany w kodzie), wykonanie w osobnym interfejsie
    `KitchenToolExecutor` (V2-4: silnik głosowy z natywnym wywoływaniem narzędzi użyje tego samego wykonawcy). Natywne function calling — później.
  • Zapis do dziennika/dań WYŁĄCZNIE przez `executor.confirm(pending)` (przycisk w UI; później to samo potwierdzenie głosowe). `execute()` zapisuje tylko prośbę.
    Po zapisie szkic zostaje (stan „zapisano ✓”, brak podwójnego zapisu po odcisku szkicu), jest „Cofnij ostatni zapis” (`DishService.undoLog`: tylko wpisy ze źródłem DATABASE).
  • `NumberGuard` usuwa tylko część zdania z liczbą odżywczą (kcal, białko, tłuszcz, węgle, błonnik, mikro); ilości składników, czasy i temperatury zostają.
    Znane ograniczenie: „30 g białka jajka” (białko jako składnik) też jest ukrywane.
  • Wykluczenia z Profilu egzekwowane w kodzie przy każdej zmianie szkicu i przy zapisie (`ExclusionFilter`), niezależnie od modelu.
  • Waga sztuki: kolumna `products.pieceWeightG`; asystent pyta raz i zapisuje; sztuki liczy kod (model nie przelicza).
  • Okno kontekstu: 12 ostatnich wiadomości + streszczenie kroczące starszych (streszczenie robi ten sam model; jego brak nie blokuje tury).
  • Błędy zawsze jawne w UI: brak klucza/modelu (CONFIG → przejście do Ustawień), brak sieci (Ponów), anulowanie, zły format odpowiedzi (reguły z kodu — z komunikatem).
  • Skaner w rozmowie: kod → `ProductRepository.lookupBarcode`; znaleziony produkt → pytanie o ilość, nieznany → „NIEZNANY” + skrót do etykiety.
  • Stan „zapisano”/„cofnij” żyje w pamięci rozmowy — po restarcie aplikacji nie da się cofnąć wcześniejszego zapisu (szkic, wiadomości i streszczenie wracają z bazy).
  • Poprawki po teście na telefonie (błędy HTTP): modele rozdzielone na listę TEKSTOWĄ (czat, plany, analiza) i GŁOSOWĄ (live/realtime/audio, `VoiceModels.looksVoice`); zapytanie tekstowe do modelu głosowego jest odrzucane w kodzie bez sieci;
    „Pobierz listę modeli z konta” (`ModelCatalog`, filtr do czatu tekstowego — nazw nie wpisujemy); błędy HTTP klasyfikuje `AiErrorClassifier` (400/401/403/404/429/5xx/sieć) na polskie komunikaty, surowa treść pod „Szczegóły”;
    klucze czyszczone ze spacji/nowych linii, ostrzeżenie o prefiksie innego dostawcy (`ApiKeyCheck`, bez blokady); „Testuj połączenie” = zapytanie tekstowe + raport działa/klucz/model/limit/sieć.
  • V2-3b (wyszukiwanie brakujących produktów): drabina `ProductLadder`: własne (OWN/LABEL) → baza startowa (USDA) → zapisane z internetu (OFF) → Open Food Facts po nazwie (tylko przy włączonym przełączniku,
    zapytanie = sama nazwa; `OffNameSource`: limiter 8/min, wyniki tylko z kompletnymi liczbami, Polska najpierw, bufor 24 h, atrybucja w UI, User-Agent z nazwą i wersją aplikacji) → ręcznie.
    Pierwszy poziom z trafieniem kończy szukanie. Produkt z internetu zapisuje WYŁĄCZNIE `ProductRepository.adoptOnline` (źródło OFF, `confirmed=false`; istniejącego produktu o tym kodzie nie ruszamy);
    w szkicu „do potwierdzenia”, sumy to zaznaczają, „Potwierdziłem z opakowaniem” = `confirmOff`. Przełącznik (Ustawienia, czat, ekran Produkty): null = pytamy przy pierwszym użyciu, nigdy domyślnie włączony.
    Karta „Brakujące produkty” w czacie zamiast osobnych komunikatów (Szukaj w internecie / Skanuj / Dodaj ręcznie / Pomiń); po wyniku szkic aktualizuje się bez kolejnego zapytania do AI.
    Baza startowa: import z publicznych plików USDA FoodData Central SR Legacy (CSV, bez klucza API) — `FdcImporter` + słownik nazw `UsdaNameMap` (tylko nazwy PL↔EN, liczby wyłącznie z pliku; reguła bez opisu w pliku jest zgłaszana).
    `ProductLookupSource` = interfejs pod przyszłe źródła (np. AI z internetem — nie zaimplementowane).
  • Przycisk „Zjedz Xg” w Moich Daniach liczy przez `DishService` (bez doklejonego sodu); `OfflineMeals.createPortionLogFromSavedDish` zostaje nieużywany do polecenia „usuń”.
- V2-4: ZROBIONE w części „tani silnik” (decyzja 48): `VoiceEngine` + push-to-talk (AudioRecord + VAD + Gemini / Whisper w Groq + TTS telefonu). Do zrobienia: V2-4b (Gemini Live / OpenAI Realtime) po teście na własnym głosie.
- V2-5: tryb kuchenny + „Hej Bajo” (spike silnika hasła, potem usługa microphone, powiadomienie ze Stop, auto-wyłączenie, instrukcja vivo).
- V2-6: przepisy i przebudowa menu (`znajdź_przepis`, „co jeśli”, `przebuduj_menu`, import przepisu z tekstu/strony/zrzutu).
- V2-7: szlify (licznik minut/kosztu, ekran prywatności o głosie, usuwanie rozmów, kolejka offline, README, porządek w ustawieniach).
