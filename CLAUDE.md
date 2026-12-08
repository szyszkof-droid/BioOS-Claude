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

74. OPEN FOOD FACTS JAKO GŁÓWNA BAZA DLA PRODUKTÓW POLSKICH (decyzja użytkownika 2026-11-23; kolejność: po porcie VAD i ocenie „Hej Bajo”, przed zbiorem 3 i FNDDS). Etap 1 — plik danych (bez zmian w aplikacji):
    Źródło: oficjalny zrzut Parquet z Hugging Face (`openfoodfacts/product-database`, `food.parquet` 7 711 235 436 B, commit `32c2d405…`, lastModified 2026-11-22, SHA-256 `2fa6d58c…7866e` = X-Linked-ETag), pobrany ręcznie do `C:\Gry\BioOS-eval\dane-zrodlowe\off\` (poza repo; API NIE do masowego pobierania).
    Skrypty: `tools/build_off_pl_v3.py` (Parquet → `off_pl_v3.tsv.gz` OK, `off_pl_v3_inconsistent.tsv.gz`, `off_pl_v3_rejected.tsv`, `off_pl_v3.meta.json`, raport; kolumny stare + nowe: kJ, nasycone, alkohol, gramatura, porcja, kategorie, skany, kompletność, last_modified, flagi, 11 mikro w g/100 g — aplikacja nowych jeszcze nie czyta)
    i `tools/build_off_typical.py` + `tools/lexicon/typical_products.tsv` (rekordy „typowy produkt”). Wyniki w `tools/out/` (ignorowane przez git).
    Liczby: 4 805 221 wierszy, 38 272 produktów PL; po walidacji 22 143 OK (po usunięciu 730 duplikatów marka+nazwa+gramatura), 839 niespójnych, 14 560 odrzuconych (10 802 brak makro, 3 026 brak nazwy, 457 zły EAN, 243 tylko wartości „po przygotowaniu”, 32 nierealne). Poprzedni skrypt CSV: 24 145 (bez kontroli kJ, kategorii i duplikatów marka+nazwa).
    Walidacja: kcal vs 4B+9T+4W+2·błonnik(+7·alkohol), tolerancja 20% lub 25 kcal (`sources_config`); kJ vs kcal (10%/20 kJ); cukry ≤ węglowodany; nasycone ≤ tłuszcz; zakresy kategorii (napoje gazowane ≤ 70 kcal/100 ml, woda ≤ 25, oleje 700–905 i in.).
    ODSTĘPSTWO OD `sources_config` (do potwierdzenia przez użytkownika): dla OFF suma makro ≤ 102 g i kcal ≤ 905 (zaokrąglenia etykiet: olej = 100 g tłuszczu + 0,5 + 0,5 g; olej słonecznikowy 901 kcal; limit 100,5 g odrzucał 10 olejów — margines jak w poprzednim skrypcie OFF); zgodność energii pilnuje osobna kontrola 4B+9T+4W.
    Kategoria `en:teas` pominięta w zakresach (herbata sucha na 100 g, np. matcha 383 kcal). Wartości „prepared” bez „as sold” są odrzucane (nie mieszamy). Flagi OFF `data_quality_errors` (wartości odżywcze: 175 rekordów w pliku OK) są tylko flagą w kolumnie `flags`, nie powodem odrzucenia — decyzja po przeglądzie.
    „Cola (Zozole) 365 kcal”: to `Hello zelo cola` (5900353700082), ŻELKI z poprawną energią (365 vs 364 z makro) — rekord jest spójny; problem to dopasowanie frazy „cola” (napój) do żelków (`en:gummi-candies`), nie błąd danych. Do rozwiązania w dopasowaniu (zgodność kategorii z frazą), nie w walidacji rekordu.
    „Typowy produkt” (mediana z ≥ 15 zwalidowanych produktów, rozrzut p25–p75 w `provenance`, > 25% kcal = tylko „do wyboru”): ESTIMATE — twaróg półtłusty (N 19, 117 kcal), serek wiejski (29, 97), śmietana 12% (15, 135), 18% (19, 189), kefir (60, 50), jogurt naturalny (58, 64), mleko 2% (25, 50), 3,2% (23, 60), masło (68, 745), ser żółty gouda/edam (86, 343), chleb pszenny (18, 262), żytni (38, 227);
    CHOOSE (rozrzut) — maślanka (N 18, rozrzut 61%), kiełbasa (86, 26%), parówki (63, 25%); BRAK (N < 15, rekord nie powstaje) — twaróg chudy (10) i tłusty (5), śmietana 30% (12) i 36% (3), mleko 0,5% (9) i 1,5% (14). Lista jest propozycją z przykładów użytkownika; luki z przepisów rozwojowych jeszcze nie przejrzane.
    NIE ZROBIONE (kolejne kroki): import nowych kolumn i „dane niespójne” w aplikacji, rekordy typowe w rozpoznawaczu (mapowania twaróg → cottage cheese do zastąpienia), skan kodu z limitem, ekran „O aplikacji” z datą i atrybucją, pomiary na telefonie, rerun zbiorów rozwojowych 1–2 przed/po.
    Zasady API OFF (oficjalna dokumentacja, 2026-11-23): limit odczytu produktu to 15 zapytań/min/IP (NIE 100), wyszukiwanie 10/min; User-Agent w formie `AppName/Version (ContactEmail)`. Obecny `OffClient.USER_AGENT` jest bez e-maila — czy dodać kontakt: DECYZJA UŻYTKOWNIKA (nie wpisujemy adresu bez zgody).
    OTWARTA DECYZJA (nie rozstrzygać samodzielnie): użycie osobiste teraz; przy ewentualnej DYSTRYBUCJI aplikacji dane OFF (ODbL, share-alike dla udostępnianej bazy pochodnej) wymagają osobnej decyzji (atrybucja, licencja bazy pochodnej, w tym rekordów „typowy produkt”). Atrybucja do pokazania w „O aplikacji”: „Contains information from Open Food Facts, made available under the Open Database License (ODbL); contents under the Database Contents License (DbCL).”

75. OFF v3 W APLIKACJI (decyzje użytkownika 2026-11-23): (1) User-Agent bez e-maila, tylko `BioOS/<wersja>` (kontakt: osobny adres projektu, nie prywatny — dopiero przy blokadzie albo dystrybucji). (2) Odstępstwo 102 g / 905 kcal dla OFF zaakceptowane.
    (3) Rekordy z flagą błędu jakości OFF (`quality=dq`, 176) i niespójne wg naszej walidacji (`inconsistent`, 839) zostają w pliku i w wyszukiwarce z ostrzeżeniem „dane niespójne w OFF” (`DataQuality.NOTE_OFF_FLAGGED`, idą na koniec wyników), ale NIGDY nie są „pewne”
    i nie wchodzą do median „typowych produktów”. (4) Plik v3 = JEDEN plik `off_pl_v3.tsv.gz` (kolumna `quality`, wiersz `#bioos-off-pl` z datą zrzutu i commitem; `OffPlParser` czyta metadane, `pl_meta` trzyma `off.<klucz>`, „O aplikacji” pokazuje pełną atrybucję ODbL/DbCL,
    datę zrzutu 2026-11-22, commit zrzutu `32c2d405…` i liczby); `off_pl.db` migruje się `ALTER TABLE` (kolumny `categories`, `quality`, `scans`). Stary plik bez `quality`: jak dotąd (energia niezgodna z makro = odrzucenie).
    LIMIT ZAPYTAŃ: oficjalna dokumentacja OFF (https://openfoodfacts.github.io/openfoodfacts-server/api/ i kopia na openfoodfacts.github.io/documentation/docs/Product-Opener/api/, sprawdzone 2026-11-23) podaje 15 zapytań/min/IP dla odczytu produktu i 10/min dla wyszukiwania; limity dotyczą użytkownika aplikacji
    mobilnej osobno; wartości 100/min NIE znaleziono w żadnym czytanym źródle (wiki.openfoodfacts.org blokuje boty — nie sprawdzone). Po stronie klienta: odczyt po kodzie 10/min (`OffClient.BARCODE_LIMITER`, wspólny; po przekroczeniu zapytanie NIE jest wysyłane, komunikat „Limit zapytań…”), wyszukiwanie po nazwie 8/min (bez zmian).
    Skan: lokalna baza → lokalny OFF PL → API → zapis do bufora (już tak było). Do OFF idzie wyłącznie kod EAN.
    (5) KATEGORIA PO TAGACH, NIE PO NAZWIE (`ProductCategories`, `ProductData.categories`): fraza napojowa (cola, pepsi, sprite, fanta, oranżada, lemoniada, napój, tonic) wyklucza kandydatów ze słodyczy (`en:candies`, `en:gummi-candies`, `en:confectioneries`…) i wymaga tagów napojów;
    fraza słodyczowa (żelki, cukierki, draże…) wymaga słodyczy; kandydat bez tagów nie jest wykluczany. Test regresji `OffCategoryAndQualityTest` (cola, Sprite, żelki cola, Zozole „Hello zelo cola”). Nowe słowa napojowe/słodyczowe tylko z błędów z użycia.
    (6) ROLA OFF W ROZPOZNAWACZU (`IngredientRecognizer`, `ALGORITHM_VERSION` = 8): produkt OFF jest „pewny” tylko gdy (a) fraza zawiera wszystkie słowa jego marki albo (b) żaden kandydat referencyjny (USDA/Matvaretabellen/CIQUAL) nie pasuje do frazy (specjalność); fraza ogólna + kandydat referencyjny → „do wyboru”.
    Produkty OFF z marką mają dodatkowy wariant indeksu „nazwa + marka” (fraza „mleko łaciate” pokrywa produkt „Mleko”, marka Łaciate); kandydat pokrywający frazę samą nazwą wygrywa z pokrywającym ją dopiero przez markę (bez tego ta sama pozycja zapisana dwa razy dawała 65 zamiast 4 błędnych w teście spójności).
    (7) „TYPOWY PRODUKT”, klasyfikacja po ZMIERZONYM tłuszczu w obrębie kategorii OFF (`tools/lexicon/typical_products.tsv`, kolumny tłuszcz min/max): nowe rekordy — śmietana 30% (N 16, 292 kcal), mleko 1,5% (N 18, 44 kcal); N wzrosło: twaróg półtłusty 28, śmietana 12% 18, 18% 27, mleko 2% 31, 3,2% 33.
    Nadal poniżej progu 15 (rekordu NIE ma): twaróg chudy 11, twaróg tłusty 9, śmietana 36% 4, mleko 0,5% 11. Rekordy typowe NIE są jeszcze podpięte do rozpoznawacza (osobny krok).
    (8) POMIAR NA ZBIORACH ROZWOJOWYCH 1–2 (osobno od zbioru 3; zbiory 1–2 są rozwojowe, wynik zanieczyszczony strojeniem; plik `C:\Gry\BioOS-eval\off-v3\before_v2.txt`; przełącznik testów: zmienna środowiskowa `BIOOS_PL_FILE`, `TestPlFile`):
    ZBIÓR 1 (N=296) PRZED (v2, stara logika): pewne 227, błędne 9 (4,0%), poprawne 218, do wyboru z trafieniem 47, nieznane 16 (5,4%); dane v3 + stara logika: 227 / 9 / 218 / 46 / 17; PO (v3 + nowa logika): 224 / 9 (4,0%) / 215 / 49 / 17 (5,7%).
    ZBIÓR 2 (N=310) PRZED: pewne 246, błędne 14 (5,7%), poprawne 232, do wyboru z trafieniem 49, nieznane 14 (4,5%); dane v3 + stara logika: 243 / 13 / 230 / 50 / 16; PO: 237 / 12 (5,1%) / 225 / 55 / 16 (5,2%).
    Spójność bazy (część strojeniowa, błędne auto): PRZED 4 z 14 002 (0,029%); PO 4 z 12 755 (0,031%). Wniosek: więcej „do wyboru” kosztem „pewnych” (−3 i −9 pewnych poprawnych), błędnych auto bez wzrostu, „nieznane” +1…+2 (mniej produktów w pliku: 22 806 vs 24 145 po ostrzejszej walidacji).
    NIE ZROBIONE: pomiar na vivo (adb widzi telefon `10AE5G3M8N000QE` jako „unauthorized” — wymaga zatwierdzenia „Zezwolić na debugowanie USB” na telefonie): rozmiar bazy, czas importu, indeks z cache (cel < 1,5 s), pamięć Java i natywna; rekordy typowe w rozpoznawaczu; „dane niespójne” pokazane w UI wyszukiwarki wyłącznie przez istniejące `qualityNote` (bez osobnego filtra).
    TESTY (świeży przebieg `./gradlew assembleDebug test --rerun-tasks`, 13 min): uruchomione 1635 / zaliczone 1631 / nieudane 0 / pominięte 4 (`assumeTrue`).
    STATUS PORTU VAD I „HEJ BAJO” (stan repo 2026-11-23): V2-4 (push-to-talk, `EndpointDetector` na RMS z progiem adaptacyjnym) zrobione; port lepszego VAD z laboratorium (energia w paśmie + śledzenie szumu + histereza 20/21 w szumie; Silero 21/21) NIE zrobiony — `EndpointDetector` bez zmian od diagnostyki mikrofonu (`8251612`),
    brak zależności ONNX/Silero w `build.gradle.kts`; „Hej Bajo” (V2-5: spike silnika hasła, tryb kuchenny) NIE zaczęte (decyzja 63: wake word wstrzymany do decyzji użytkownika). Decyzja 74 mówiła „OFF po porcie VAD i ocenie Hej Bajo”; port nie jest zrobiony, a użytkownik 2026-11-23 polecił kontynuować OFF — czy VAD/Hej Bajo mają teraz iść zaraz po tym kroku, zostaje do potwierdzenia przez użytkownika.

76. REKORDY „TYPOWY PRODUKT Z OFF” W ROZPOZNAWACZU, PORT VAD, OCENA „HEJ BAJO” (decyzje użytkownika 2026-11-23, kroki przed zbiorem 3; zbiór 3 NIE zamrożony).
    (A) TYPOWE REKORDY: asset `typical_off.tsv` (generuje `tools/build_off_typical.py` ze spec `tools/lexicon/typical_products.tsv`; kolumny `frazy`, `grupa`; tryby `estimate` / `choose` / `missing`; zrzut 2026-11-22, mediana z ≥ 15 produktów OFF o `quality=ok`, tłuszcz zmierzony w widełkach, nie z nazwy).
    Warstwa w `IngredientRecognizer.Index.decide` PRZED resztą: (1) fraza w pełni określona (twaróg półtłusty, śmietana 12/18/30%, mleko 1,5/2/3,2%, kefir, masło, ser żółty/gouda/edam, jogurt naturalny, serek wiejski, chleb pszenny/żytni) = „pewne” z produktem źródła `OFF_TYPICAL`
    (nazwa kończy się „typowa wartość OFF !”, `confirmed=false`, `qualityNote` = „typowa wartość z N produktów OFF, rozrzut X–Y kcal/100 g (zrzut z …) !”, aliasy = frazy); (2) fraza ogólna (twaróg, śmietana, mleko) = „do wyboru” tylko z wariantami, które MAJĄ rekord, z notą o brakujących; (3) maślanka, kiełbasa, parówki (rozrzut > 25% kcal) = tylko „do wyboru”, bez rekordu;
    (4) kategorie bez rekordu (twaróg chudy i tłusty, śmietana 36%, mleko 0,5%; N < 15) = NIGDY „pewne”, komunikat „Brak danych: …” (`Decision.Choose.note`), kandydaci wyłącznie z normalnego rozpoznawania, bez podstawiania obcego produktu.
    Zapis do bazy: `ProductRepository.adoptTypical` (źródło OFF_TYPICAL, zawsze „do potwierdzenia”, bez dublowania po nazwie); proweniencja pokazywana przy składniku w imporcie (`StrictIngredientMatcher`: notatka linii) i w czacie (`SharedResolution.Sure.note`).
    SŁOWNIK: usunięte aliasy podstawiające obcy produkt — twaróg/półtłusty/chudy/ser biały → cottage cheese i kvarg 1%/7% (Matvaretabellen), `śmietana 18%` → lettrømme, `śmietana 36%|śmietanka 36%` → kremfløte 37%, `śmietana 12%` → USDA sour cream, `śmietanka 30%` → USDA heavy cream,
    `mleko`, `mleko 2%`, `mleko 3,2%`, `mleko 0,5%` → USDA (typowe rekordy albo brak danych); zostają m.in. „mleko chude” (skim), „mleko półtłuste”, „śmietana kwaśna”, „śmietana kremówka”, „śmietana 37%”, masło/ser/chleb/kefir/jogurt jako aliasy USDA/Matvare (warstwa typowa ma pierwszeństwo dla swoich fraz). Walidator aliasów bez zmian (bez nowych odrzuceń).
    Testy: `TypicalOffTest` (twaróg, śmietana, mleko: pewne/wybór/brak danych/brak obcego produktu, reguły assetu N≥15, rozrzut, spójność energii). `ALGORITHM_VERSION` bez zmian (8); cache indeksu ma klucz z CRC `typical_off.tsv`.
    POMIAR (zbiory rozwojowe 1–2, baza PL v3; plik `C:\Gry\BioOS-eval\off-v3efore_v2.txt`; przełącznik `BIOOS_NO_TYPICAL=1`): ZBIÓR 1 (N=296) — przed tym krokiem 224 pewne / 9 błędnych (4,0%) / 215 poprawnych / 49 do wyboru z trafieniem / 17 nieznanych; sam nowy słownik 225/9/216/48/17; słownik + typowe 233 / 9 (3,9%) / 224 / 40 / 17.
    ZBIÓR 2 (N=310) — przed 237 / 12 (5,1%) / 225 / 55 / 16; sam słownik bez zmian; słownik + typowe 242 / 12 (5,0%) / 230 / 50 / 16. Złoty 60: pewne 50 → 51, błędne 0. Spójność bazy (część strojeniowa): 4 błędne (0,031%) przed i po. Wniosek: więcej „pewnych” kosztem „do wyboru”, błędnych bez wzrostu, nieznane bez zmian (zbiory są rozwojowe — wynik zanieczyszczony strojeniem).
    INTEGRACJA CZATU: wybór z notą (`SharedResolution.Choose.note`) jest pokazywany ZAWSZE, także przy jednej opcji — sama fraza „twaróg” nie dodaje po cichu wariantu półtłustego (wykryte testem parytetu czat/import). Testy kodujące stare mapowania (kefir, śmietana 18%, twaróg, masło jako „do wyboru”, „mleko” → USDA) zaktualizowane do decyzji 76 z komentarzem.
    TESTY: świeży przebieg `./gradlew assembleDebug test --rerun-tasks`: uruchomione 1653 / zaliczone 1649 / nieudane 0 / pominięte 4 (`assumeTrue`).
    (B) PORT VAD: `SpeechDetector` (interfejs) + `TrackedEndpointDetector` (port „detektora C” z laboratorium: pasmo 300–3400 Hz, szum = 20. percentyl RMS z 1,5 s, histereza włącz 2,0× / podtrzymaj 1,4×, start 6 z 8 ramek; parametry w `VadParams`, czułość skaluje progi) jako DOMYŚLNY (`VadParams.engine = TRACKED`); poprzedni `EndpointDetector` zostaje (`VadEngine.RMS`).
    `AudioRecordCapture` używa `SpeechDetectors.create`, miernik poziomu w diagnostyce pokazuje poziom w tej samej skali co próg i szum (w paśmie). Zgodność z laboratorium na tych samych 21 nagraniach TTS (test `TrackedEndpointDetectorTest`): czyste 21/21, szum różowy 10 dB 20/21, różowy 5 dB 20/21, biały 10 dB 20/21; poprzedni RMS 21/21 czyste i 1/21, 2/21, 1/21 w szumie.
    Syntetyczne: 0 fałszywych aktywacji na minucie szumu białego, brązowego i ciszy; wynik niezależny od rozmiaru paczek AudioRecord. NIE sprawdzone na telefonie (mikrofon vivo, AGC/NS producenta, prawdziwy szum kuchni): do sprawdzenia w Ustawienia → Głos → tryb diagnostyczny. Pokrętła w UI dla wyboru silnika nie ma (zmiana w kodzie).
    SILERO: nie portowane. Koszt ONNX Runtime (Maven Central `onnxruntime-android` 1.32.0, AAR 59,3 MB): arm64-v8a `libonnxruntime.so` 36,3 MB po rozpakowaniu, ok. 13,7 MB skompresowane w APK (+ model Silero ok. 1,3 MB wariant 16 kHz); przekracza budżet +10 MB (decyzja 61), zysk 21/21 zamiast 20/21; bateria NIEZMIERZONA (wymaga telefonu). Rekomendacja: nie dodawać, chyba że testy na telefonie pokażą, że detektor śledzący zawodzi w prawdziwej kuchni.
    NAGRANIA UŻYTKOWNIKA (L/C/W/N): folder `C:\Gry\BioOS-eval\live-spike
agrania_uzytkownika` jest PUSTY — nic nie przepuszczono przez detektor ani przez spike.
    (C) OCENA „HEJ BAJO” (fakty ze stron oficjalnych, 2026-11-23; nic nie uruchamiano ani nie testowano): ograniczenie platformy — usługa pierwszoplanowa `microphone` nie może być uruchomiona z tła (Android 12+; od 14 `SecurityException`; wyjątki: widoczna aktywność, akcja na powiadomieniu, `VoiceInteractionService`); start po restarcie telefonu (BOOT_COMPLETED) ograniczony — zgodne z decyzją V2 nr 4
    (tryb kuchenny włączany ręcznie, nie 24/7). Reguł dla Androida 16 nie znaleziono (niezweryfikowane). SILNIKI: (1) openWakeWord — kod Apache-2.0, gotowe modele CC BY-NC-SA 4.0 (tylko użytek osobisty), oficjalnie TYLKO angielski; własny model dla „Hej Bajo” wymaga własnych danych TTS po polsku (README: „co najmniej kilka tysięcy” próbek syntetycznych, notebook Colab), brak oficjalnej ścieżki Androida (społecznościowy port C++/ONNX), licencja własnych modeli niewskazana;
    (2) Vosk — Apache-2.0, polski model `vosk-model-small-pl-0.22` 50 MB (ok. 300 MB RAM), tryb ograniczonego słownika (małe modele) = pseudo-wykrywanie słowa; to pełne ASR (większe zużycie CPU/baterii niż dedykowany detektor); „Bajo” może nie występować w słowniku modelu, a dodać nowych słów nie można (niezweryfikowane), brak danych o fałszywych aktywacjach; Android oficjalnie wspierany;
    (3) Porcupine (Picovoice) — polski NIE jest na liście obsługiwanych języków, czy Console trenuje polskie frazy niezweryfikowane, strona cennika była pusta (warunki darmowego planu nieznane), Warunki: dostęp próbny może być cofnięty w każdej chwili, AccessKey sprawdza limity (czy wymaga internetu — niezweryfikowane). Rekomendowana kolejność SPIKE (po Twojej decyzji, decyzja 63 nadal obowiązuje): najpierw Vosk (sprawdzić obecność „bajo” w słowniku i zużycie baterii na vivo), potem własny model openWakeWord; Porcupine tylko po sprawdzeniu polskiego w Console i cennika.

77. USDA FNDDS I FOUNDATION FOODS — OCENA PRZED DOŁĄCZENIEM (2026-11-23; NIC nie dołączono do aplikacji, decyzja po przeglądzie użytkownika). Zbiór 3 NIE zamrożony. Definicja kroku przyjęta samodzielnie (dodatek z opisem nie był dostępny w sesji): (1) pokrycie listy braków (lista z decyzji 61 + wiersze „brak produktu” zbiorów 1–2), (2) wagi miar dla 30 najczęstszych fraz zbiorów 1–2,
    (3) rozmiar po kompaktowaniu i szacunek wpływu na APK/indeks, (4) pomiar wpływu na zbiory rozwojowe 1–2 i złoty 60.
    Źródła (oficjalna strona https://fdc.nal.usda.gov/download-datasets/, linki z tabel „Releases”; pobrane do `C:\Gry\BioOS-eval\dane-zrodlowedc-new\`): FNDDS 2021–2023 `FoodData_Central_survey_food_csv_2024-10-31.zip` (pobrane 3,3 MB; strona podaje „200M | 1.6G”, rozbieżność niewyjaśniona), Foundation Foods `FoodData_Central_foundation_food_csv_2026-10-29.zip` (4,2 MB; strona: korekta pliku z 19.11.2026).
    LICENCJA: żadna z czterech przeczytanych stron USDA FDC (pobieranie, dokumentacja, Foundation, FAQ) NIE zawiera stwierdzenia CC0 / domeny publicznej — wcześniejsze założenie projektu („domena publiczna / CC0 1.0” w nagłówku `usda_sr_legacy.tsv`) NIE jest potwierdzone tymi stronami; do sprawdzenia (np. strona „About/Terms”) przed dołączeniem czegokolwiek i dla istniejącego SR Legacy.
    Narzędzia: `tools/build_fdc_extra_assets.py` (zwarte zasoby w formacie SR Legacy; FNDDS: `nutrient_id` w food_nutrient to NUMERY składników `nutrient_nbr`; Foundation: tylko `data_type=foundation_food`; energia 1008 → 2048/2047 → kJ/4,184) i `tools/fdc_extra_eval.py` (pokrycie, miary); wyniki poza repo w `C:\Gry\BioOS-evaldc-new-out\` (`ocena.txt`, `luki_pokrycie.tsv`).
    ROZMIAR: FNDDS 5431 pozycji (z 5432), 799 KB, 214 KB po gzip; Foundation 374 pozycje (z 424; 50 bez kcal/makro), 44 KB, 19 KB po gzip → APK ok. +0,23 MB (budżet +10 MB). INDEKS: +5805 pozycji (+17% do 34,2 tys. w korpusie), SZACUNEK liniowy z pomiaru z telefonu (decyzja 65): budowa bez cache +0,7 s, start z cache +0,15 s (do ok. 1,1 s) — NIEZMIERZONE na telefonie.
    POKRYCIE: 0 z 595 wierszy zbiorów 1–2 z niepustym `must` to luka katalogowa (etykiety powstały z istniejącego katalogu — metryka nie dyskryminuje); 11 wierszy „brak produktu” (nasiona babki jajowatej, pietruszka, owoce, gałązka choinki, pasta/oliwa truflowa, pasta harissa, przyprawa do piernika, musztarda miodowa, polewa czekoladowa, olive oil spray) — żadne nie jest pokryte przez nowe źródła.
    Lista braków z decyzji 61: prawie wszystko jest już w SR/Matvaretabellen/CIQUAL (ricotta, feta, parmezan, kasza gryczana, proso, mąka żytnia, jogurt grecki, kefir, śmietana, proszek do pieczenia); brak w SR i tylko w nowych: mąka kokosowa (Foundation „Flour, coconut”), mąka orkiszowa pełnoziarnista (Foundation „Flour, spelt, whole grain”), „Cream, heavy” (Foundation), „Buttermilk, low fat” (Foundation; FNDDS „Buttermilk”); mascarpone i syrop klonowy: nie ma w żadnym z nowych (mascarpone jest w Matvaretabellen);
    twaróg/quark: FNDDS tylko „Cottage cheese, farmer's” (amerykański serek, NIE twaróg — nie podstawiać, decyzja 76).
    WAGI MIAR (30 najczęstszych fraz): SR ma miary domowe (kubek/łyżka/łyżeczka) dla 22 z 30, nowe źródła dokładają miary dla kolejnych 3 (pomidorki koktajlowe, oliwa, olej — łyżka); waga sztuki: SR 27 z 30, nowe dokładają 0. Zysk marginalny.
    POMIAR NA ZBIORACH ROZWOJOWYCH (baza PL v3, typowe rekordy; pewne / błędne / poprawne; `BIOOS_EXTRA_USDA`): Z1 bazowo 233/9/224; + Foundation 233/10/223; + FNDDS 234/10/224; + oba 234/11/223. Z2 bazowo 242/12/230; + Foundation 242/12/230; + FNDDS 243/14/229; + oba 243/14/229. Złoty 60 bazowo błędne 0; + Foundation 2; + FNDDS 1; + oba 2
    (frazy „heavy cream” → „Cream, heavy” zamiast „Cream, fluid, heavy whipping” i „red bell pepper” → „Peppers, bell, red, raw” zamiast „Peppers, sweet, red, raw” — równie poprawne pozycje, ale sztywne etykiety złotego zbioru; zmiana etykiet wymagałaby wpisu w `gold/CHANGES.md`). Spójność bazy (błędne auto): 0,031% → 0,042–0,047%.
    REKOMENDACJA (do decyzji użytkownika): NIE dołączać FNDDS (5431 pozycji, w tym dania mieszane i „NFS/NS as to”; zwiększa wieloznaczność bez zysku na zbiorach); Foundation (374 pozycje analityczne) opcjonalnie później, dopiero gdy dziennik poprawek z użycia wskaże konkretne braki (mąki, śmietana „heavy”) — bez zysku na zbiorach rozwojowych dziś; wcześniej rozstrzygnąć licencję.

78. DECYZJE UŻYTKOWNIKA 2026-11-23 (po ocenie FNDDS) I SPIKE A.
    (1) FNDDS NIE jest dołączany; Foundation Foods odłożone do czasu konkretnych braków z użycia (decyzja 77 zatwierdzona). (2) LICENCJA USDA ROZSTRZYGNIĘTA (użytkownik): oficjalna strona FoodData Central (fdc.nal.usda.gov) deklaruje DOMENĘ PUBLICZNĄ i CC0 1.0; atrybucja jest PROŚBĄ, nie wymogiem; sugerowany zapis:
    „U.S. Department of Agriculture, Agricultural Research Service, Beltsville Human Nutrition Research Center, FoodData Central” (stała `UsdaAsset.ATTRIBUTION`). Zweryfikowane testem `UsdaAttributionTest`: nagłówek assetu `usda_sr_legacy.tsv` (i `tools/build_usda_asset.py`), ekran „O aplikacji” i kopia „Baza produktów” (`ProductsLicenses`) zawierają to źródło.
    Uwaga: 2026-11-23 agent czytający strony pobierania/dokumentacji nie znalazł tam stwierdzenia CC0 (decyzja 77) — rozstrzygnięcie pochodzi od użytkownika. (3) ZBIÓR 3: wolno przygotować i etykietować (katalog BEZ FNDDS/Foundation), zamrożenie hashem dopiero po ukończeniu etykiet, jeden pomiar z kompletnością ekstrakcji; PL ok. 60%, ≥ 6 serwisów,
    jawne listy ID ze wszystkich źródeł (USDA SR, Matvaretabellen, CIQUAL, OFF PL v3 wraz z rekordami „typowy produkt”). (4) SPIKE A „Hej Bajo” (zgoda; na TTS WYŁĄCZNIE jako próba harnessu, wniosków o jakości z TTS nie wyciągamy; wynik na prawdziwych danych dopiero po nagraniach użytkownika; pomiar na vivo nadal czeka na autoryzację USB).
    SPIKE A — HARNESS (kod tylko w testach: `app/src/test/java/com/bioos/spike/wake/`: `WakeDsp.kt` — MFCC c1..c12 25/10 ms, 26 filtrów mel 100–4000 Hz, przycinanie ciszy, odjęcie średniej, DTW „podciągowe” (początek wolny, koniec w bieżącej ramce, kara 0,35 za ruch niediagonalny), `WakeMatcher` strumieniowy (ocena co 100 ms, okno 1,5× szablon, pamięć stała);
    `WakeSpikeTest.kt` — szablony z nagrań, pozytywy z augmentacją tempa/wysokości ×0,92/1,0/1,08, negatywy, szum biały 10 dB, krzywa próg → pominięcia / fałszywe aktywacje na godzinę, RTF). Dane TTS: `tools/wake-spike/make_tts.ps1` + `phrases.tsv` (SAPI: dostępny TYLKO głos „Microsoft Paulina Desktop” — Adam i druga Paulina to głosy OneCore niedostępne przez System.Speech), 144 pliki poza repo `C:\Gry\BioOS-eval\wake-spike\wav\`.
    Wynik próby harnessu (NIE wniosek o jakości): 3 szablony „Hej Bajo” (tempo −2/0/+2; 93/75/62 ramek), 51 pozytywów, 124 negatywy = 8,3 min (zmyłki fonetyczne: „Hej Bajka”, „Hej bajer”, „Bajo”… i zdania jak z TV/kuchni); czyste: próg 14,9 → pominięcia 70,6% / fałszywe 7,2 na godz.; próg 20,9 → 15,7% / 36,1 na godz.; kryteria wstępne (≤ 20% i ≤ 2/godz.) NIE spełnione na tych danych;
    biały szum 10 dB SNR: wyniki pozytywów i negatywów się nakładają (mediana 25,3 vs 24,9) — brak rozróżnienia bez odszumiania; RTF 0,003 na JVM (telefon niezmierzony), RAM pomijalny; rozdzielczość FA przy 8,3 min audio ≈ 7 na godz. na jedno trafienie, więc „≤ 2/godz.” nie da się tym zbiorem w ogóle zweryfikować. Fałszywa aktywacja kosztuje tylko jedno wywołanie modelu, nie zapis.
    Prawdziwy pomiar wymaga nagrań użytkownika (szablony „Hej Bajo” w jego głosie, W01–W20 z 1–2 m, N01–N05 okap/TV, godziny nagrania tła dla ≤ 2 fałszywych/godz.); bez nich spike A, test VAD end-to-end i test modelu (wariant z jednym wywołaniem) STOJĄ. Metoda w obecnej postaci jest najprostsza (bez odszumiania, delt, bramki energii) — rozwój dopiero na prawdziwych nagraniach.

79. ZBIÓR KONTROLNY 3 — PIERWSZY I JEDYNY POMIAR (2026-11-24). Zbiór: `app/src/test/resources/gold/control_set_3.tsv`, SHA-256 `34f60e30425c292a0295f1edd922271ef67e4d51d607b2c350945e9df2a6c90c` (test `ControlSet3Test`, zamrożony; opis i zasady w `gold/CHANGES.md`). 316 pozycji / 25 przepisów / 6 serwisów (3 PL, 3 EN), PL 57% (179/137); etykiety = jawne listy ID ze wszystkich źródeł, wygenerowane z klas zamierzonego składnika linii przed pomiarem.
    Katalog w pomiarze: SR + Matvaretabellen + CIQUAL + OFF PL v3 (ze znacznikami jakości) + rekordy typowe, wiring jak w aplikacji; BEZ FNDDS/Foundation. Frazy: deterministyczny parser importu z linku (`RecipeParser.ingredientsOf`, bez AI) — pomiar obejmuje cały tor linia → fraza → rozpoznawacz.
    WYNIK SUROWY (przed oceną sporów): RAZEM pewne 171 (poprawne 150, błędne 21 = 12,3% [8,2–18,0%] wśród pewnych; bootstrap po przepisach 12,2% [8,0–16,5%]); pewne poprawne 47,5% [42,0–53,0%]; do wyboru z trafieniem 33 (10,4%); nieznane 104 (32,9%). PL: pewne 105, błędne 7 = 6,7% [3,3–13,1%], nieznane 28,5%. EN: pewne 66, błędne 14 = 21,2% [13,1–32,5%], nieznane 38,7%.
    Wynik całego toru (pewne poprawne + do wyboru z trafieniem + poprawny brak) = 187/316 = 59,2% [53,7–64,5%]. Serwisy (błędne wśród pewnych): poprostupycha 4/52, mojegotowanie 1/11, smakowitaekipa 2/42, budgetbytes 8/36, bbcgoodfood 2/11, minimalistbaker 4/19.
    ZASTRZEŻENIA (ważne przy czytaniu wyniku): (1) ŚCIEŻKA EN w pomiarze NIE jest ścieżką produkcyjną — w aplikacji angielski przepis przechodzi przez tłumaczenie AI (nazwy składników), a tu angielskie linie przeszły przez polski parser deterministyczny; wynik EN (21,2% błędnych, 38,7% nieznanych) odzwierciedla głównie śmieci w frazach, nie jakość rozpoznawania.
    (2) WADY ETYKIET znalezione przy przeglądzie 21 pewnych rozbieżności: ok. 16 z 21 wygląda na błędne etykiety (woda ×6, oliwa ×5, olej roślinny ×2, twaróg sernikowy, pasta penne, powidła), tylko ok. 4–5 na prawdziwe błędy (apple cider vinegar → distilled, crushed tomatoes ), crushed red pepper, „olive”); lista i poprawki w `gold/CHANGES.md`;
    skorygowanego wskaźnika NIE podajemy jako ustalonego do czasu oceny arkusza `C:\Gry\BioOS-eval\zbior3\spory_zbior3.tsv` przez użytkownika (zasada decyzji 59). (3) Zbiór 3 jest odtąd ROZWOJOWY.
    KOMPLETNOŚĆ EKSTRAKCJI: 314 linii → 316 pozycji; 2 linie z więcej niż jednym składnikiem dały mniej pozycji (wiersze 64 „lukier: cukier puder, sok z cytryny”, 286 „each salt and pepper”); 45 fraz z artefaktami (EN 41: ceny „$1.41)”, nawiasy, „of”, liczba na początku; PL 4); ilość odczytana kodem dla 90% pozycji.
    Z 101 „nieznanych” (UNK_MISS) 50 wynika z niedoczyszczonej frazy (PL 18: „płaska łyżeczka proszku do pieczenia”, „3–4 łyżki sosu sojowego”, „sól do smaku”, „kilka kropli soku z cytryny”, „1–2 łyżki oleju do smażenia”; EN 32: „slices bacon $1.41)”, „125-150ml extra virgin olive oil”, „50g walnuts roughly chopped”), 50 z innych przyczyn (brak pozycji, brak aliasu).
    Czyste frazy: pewne błędne 20/163, nieznane 69/271; frazy z artefaktami: pewne błędne 1/8, nieznane 35/45. WNIOSEK: główny kandydat do poprawy to EKSTRAKTOR NAZWY (`IngredientLine.nameOf`: jednostki miary, „do smaku”, ceny/nawiasy, „roughly chopped”), nie rozpoznawacz; zgodnie z decyzją 69 rozpoznawacz jest od teraz ZAMROŻONY (zmiany tylko za błędy z użycia, każda z testem regresji) — czy poprawiać ekstraktor, do decyzji użytkownika.
    TESTY (świeży przebieg `./gradlew assembleDebug test --rerun-tasks`): uruchomione 1661 / zaliczone 1657 / nieudane 0 / pominięte 4 (`assumeTrue`).
    Pliki poza repo: `C:\Gry\BioOS-eval\zbior3\` (`wynik_zbior3.txt`, `spory_zbior3.tsv` — 21 pewnych rozbieżności do oceny TAK/NIE, `wszystkie_decyzje_zbior3.tsv`, `set3_lines.tsv`, `set3_phrases.tsv`, specyfikacje `labels_*.py`, `control_set_3.sha256`).

80. ZBIÓR 3 PO OCENIE SPORÓW (2026-11-23, użytkownik): oficjalny wynik surowy 12,3% błędnych wśród pewnych ZOSTAJE; poprawiony (20 z 21 sporów = wady etykiet, 1 realny błąd ekstraktora, wiersz 260): razem 0,6% [Wilson 0,1–3,2%; bootstrap po przepisach 0,0–1,8%], PL 0/105, EN 1/66 = 1,5% [0,3–8,1%].
    Wada metody: etykiety zbioru 3 używały wykluczeń słów (powtórka błędu zbiorów 1–2); od teraz ZAKAZ wykluczeń słów w specyfikacjach etykiet, kontrola `tools/lint_label_specs.py` (wykrywa 158 takich specyfikacji w zbiorze 3), szczegóły w `gold/CHANGES.md`.
    Zlecone dalej: poprawki ekstraktora nazwy jako KLASY reguł (jednostki miary, „do smaku/podania/smażenia”, ceny i waluty, nawiasy i uwagi, przypisy, dwa składniki w linii) z testami syntetycznymi; rozpoznawacz zamrożony; zbiór 3 po poprawce = rozwojowy (tylko regresja, wynik zanieczyszczony); zbiór 4 (ok. 150 decyzji, ≥ 3 nowe serwisy) PO poprawce; osobny pomiar EN przez tłumaczenie AI — po zgodzie na klucz i koszt.

81. GŁOS: „STOP” NIE GUBI NAGRANIA (błąd utraty danych, priorytet 1; 2026-11-23). `VoiceMachine`: „Stop” (dotknięcie) w LISTENING/CAPTURING = zakończ i WYŚLIJ dotychczasowe nagranie (`StopAndTranscribe`, `MicCapture.stopAndTake`); osobne „Anuluj” (`Discard`) = jawne odrzucenie (UI pyta o potwierdzenie, gdy nagranie > 3 s; „Usuń nagranie” zawsze z potwierdzeniem).
    Bufor: `ClipStash`/`PendingClipStore` (plik WAV w cache, zapis atomowy) zapisany PRZED rozpoznawaniem, kasowany po SUKCESIE rozpoznawania (także pusty wynik) albo jawnym odrzuceniu; błąd sieci/API/konfiguracji → faza FAILED_AUDIO („Nagranie zachowane”, „Ponów”/„Usuń nagranie”), mikrofon nie nagrywa nowego dźwięku, dopóki nagranie nie zostanie ponowione lub usunięte.
    Utrata dźwięku w trakcie nagrywania (ekran w tle, połączenie, słuchawki, błąd odczytu) = flush, nie odrzucenie; w TRANSCRIBING/THINKING utrata dźwięku NIE przerywa pracy. Zamknięcie ekranu w trakcie nagrywania zapisuje bufor synchronicznie; po ponownym otwarciu silnik odzyskuje nagranie (FAILED_AUDIO). `ClipCheck`: < 500 ms albo najgłośniejsza ramka < −66 dBFS = komunikat, nic nie idzie do dostawcy.
    ZMIANA PRYWATNOŚCI: dźwięk do czasu udanego rozpoznawania leży w pamięci podręcznej aplikacji (decyzja 48 mówiła „tylko w pamięci”); tekst zgody zaktualizowany. Komendy głosowej „stop/koniec” jeszcze nie ma (tryb kuchenny V2-5 nie istnieje) — zmapuje się na to samo zdarzenie `Tap`. Testy: `VoiceCoreTest`, `VoiceEngineTest`. Testy świeże: 1690 / 1686 / 0 / 4 pominięte.

82. HISTORIA — ZBIERANIE DANYCH (Room v34, 2026-11-24; BEZ UI i BEZ odznak; wstecz tych danych nie odtworzymy): `daily_goal_snapshot` (dzień, kcal, makro, tryb ADAPTIVE/FORMULA, cel MASS/CUT/MAINTAIN, źródło AUTO/USER_OVERRIDE; zapis na starcie, po zmianie profilu/decyzji/ustawień i przy zmianie dnia, w obrębie dnia zostaje ostatnia wartość),
    `step_history` (dzień, kroki, cel [dziś brak celu = NULL], flaga „~”; zapis na starcie, co 60 s przy zmianie i przy zmianie dnia, także gdy aplikacja nie działała o północy — `ClosedDay` z `StepsTracker`; w obrębie dnia kroki tylko rosną, `mergeStepDay`; zero kroków nie tworzy wiersza), `goal_result` (dzień × KCAL/PROTEIN/FAT/CARBS/STEPS: cel, wartość, procent, status MET / MET_WITH_NOTE / MISSED / NO_DATA, notatka).
    Brak wiersza lub NO_DATA = „brak danych”, NIGDY 0. `GoalEvaluator` (`domain/history`, parametry `GoalParams`): tolerancja ±15% (kcal, tłuszcz, węglowodany), białko od −15% w górę (powyżej +15% „w celu z uwagą”), dzień niepełny = zalogowane < 1000 kcal (`minLoggedDayKcal`, jak w `AdaptiveCalories`) → NO_DATA; „z uwagą” = niepotwierdzone szacunki AI albo kroki „~”; wyniki liczone dla zakończonych dni z migawką celu (start i zmiana dnia, 60 dni wstecz, idempotentnie). Trening i cardio: jeszcze bez wyników (brak zdefiniowanego celu dziennego).
    Kopia JSON przed migracją: automatyczna (`DbBackup`); test `Migration33To34Test`. Edycja składników dania / ponowny wybór produktu (dawne „F”) NIE weszły do v34 (osobny krok, wymaga zapisu składników w dzienniku).
    Naprawy: kroki po starcie nie pokazują już 0 (`StepsTracker.restore`: zapisany stan publikowany od razu, „~” gdy odczyt starszy niż 5 min); puste rozmowy Kuchni („Nowa rozmowa” bez wiadomości, bez treści szkicu i bez przepisu) znikają przy wyjściu do listy i po 24 h (`KitchenRepository.purgeEmpty`), otwartej rozmowy nie ruszamy przy zniszczeniu ekranu; wybór gotowości 1–10 = dwa rzędy po pięć dużych pól (`ReadinessPicker`, poprzednie `FilterChip` miały puste etykiety); teksty UI z polskimi znakami (`PolishDiacriticsTest` skanuje `modules/` i `ui/`).
    Dolny pasek (obserwacja, bez zmian): 7 zakładek w pasku przewijanym (ok. 4,5 widocznej naraz), pozycja przewijania zapamiętana i NIE przesuwa się do wybranej zakładki — „Dziś” bywa poza ekranem także na ekranie Dziś; przebudowa po zatwierdzeniu projektu interfejsu.

83. MIKROFON — KROK B I NAGRYWANIE TESTOWE (2026-11-24). (B) Nowe źródło dźwięku `VOICE_COMMUNICATION` (`CaptureSource`, wybór w Ustawieniach → Głos obok VOICE_RECOGNITION / MIC / UNPROCESSED): tryb jak w aplikacjach do rozmów (AGC, tłumienie szumu i echa systemu) — NIE jest domyślny i nie zakładamy poprawy: wpływ na VAD i rozpoznawanie ma zmierzyć użytkownik (A/B na telefonie, nagrania z karty „Nagrywanie testowe”).
    Programowe wyrównanie głośności (`ClipNormalizer`, przełącznik `VoiceSettings.normalizeLevel`, domyślnie włączony): stałe wzmocnienie całego nagrania do szczytu −3 dBFS (99,9. percentyl |próbki|), max +30 dB, poniżej 1 dB pomijane, nigdy nie ściszamy, obcinanie do 16-bit; nie odszumia (SNR bez zmian). Stosowane PO detekcji mowy, przed kolejką/buforem/rozpoznawaniem (jedno nagranie dla wszystkich); poziom przed → po w trybie diagnostycznym (`VoiceUiState.lastLevels`).
    Miernik dBFS na żywo (poziom, próg VAD, szum) istniał (decyzja 50); dodany szczyt ostatniego nagrania przed/po wyrównaniu. Pomiaru A/B na telefonie NIE wykonano (brak telefonu w sesji); wzmocnienie ograniczone do 30 dB może nie wystarczyć dla bardzo cichych nagrań (−58 dBFS → ok. −28 dBFS) — wtedy czułość VAD (×0,25…×4) jest osobnym pokrętłem.
    (C) „Nagrywanie testowe” w trybie diagnostycznym (`DiagRecorderCard`, `DiagRecorder`, `DiagPlan`): 36 nagrań w kolejności z listy do nagrania (L01–L10, C01, W01–W20, N01–N05; limity czasu 15 s / 5 min / 8 s / 90 s), przez TĘ SAMĄ ścieżkę audio co rozmowa (`AudioRecordCapture`, to samo źródło, `VadParams.forSettings`, ten sam detektor; w trybie ciągłym `continuous = true` detektor tylko zapisuje znaczniki początku/końca mowy). Dla każdego nagrania: `<nazwa>_surowy.wav` (wejście VAD), `<nazwa>_przetworzony.wav` (po wyrównaniu głośności — to, co idzie do rozpoznawania), `<nazwa>_opis.txt` (źródło, czułość, silnik VAD, poziomy, znaczniki VAD).
    Katalog: `Android/data/com.bioos.platform/files/diag_nagrania` (pamięć aplikacji; eksport `adb pull`, bez wysyłania gdziekolwiek, poza kopią zapasową); „Usuń” (pojedyncze) i „Usuń wszystkie nagrania testowe” (z potwierdzeniem). Po nagraniu użytkownika: przepuścić VAD end-to-end, test modelu (wariant z jednym wywołaniem) i spike „Hej Bajo”.

84. USUNIĘCIE STARYCH MODUŁÓW GŁOSOWYCH I NAZWA (decyzja użytkownika 2026-11-24; reguła „stare moduły zostają do polecenia »usuń«” SPEŁNIONA). Usunięto z Diety UI i kod: „Asystent Kuchenny LIVE” (`SmartVoiceNoteManager`, `handleKitchenAssistantTurn`, `extractCookingSessionWithAi`, `prepareRecipeStepsWithAi`, prompt `kitchenAssistantSystem` wraz z intencją `UPDATE_EXISTING`
    — punkt F2 zamknięty) oraz „MODUŁ TESTOWY: Cichy Czat w Tle” (`BackgroundChatWakeManager`, `PersistentBgChatTestCard`, `continuePersistentVoiceChat`, `extractAllDayMealsFromChatHistory`). Zachowano: `MicForegroundService` (nieużywany, pod przyszły tryb kuchenny V2-5; zapowiedź w jego komentarzu), `VoiceCueHelper` (TTS), parsery `AiParsers` i ich testy, tabele Room (bez migracji).
    Wątek starego czatu leżał w SharedPreferences `biogem_persistent_chat_v1` (nie w Room): `LegacyChatExport.runOnce` przy pierwszym starcie zapisuje go do JSON `backup/bioos_stary_czat_<czas>.json` (preferencje NIE są kasowane), ścieżka i liczba wiadomości widoczne w „O aplikacji”; brak danych = brak pliku. Wpisy w dzienniku z tych modułów zostają.
    NAZWA: w całym UI „BioOS” (pasek, Ustawienia, „Główny Trener BioOS AI” bez nazwy modelu, prompty, TTS-test); nazwy wewnętrzne (pakiet, `biogem_pro.db`, tabele, prefs) bez zmian. KOLOR AKCENTU nowego interfejsu: zielony #3FD2A9 w ciemnym motywie (zastąpi lawendę przy wdrożeniu projektu; osobna instrukcja — dziś tylko decyzja).
    SERIE I ODZNAKI (decyzja, wdrożenie dopiero w kroku UI, teraz tylko zbieranie danych): pierwsza seria dotyczy ZAPISÓW — „waga rano” (min. 5 dni w tygodniu) i „dzień z kompletnymi wpisami” (≥ 1000 kcal, reguła `AdaptiveCalories`); potem trafienie w kcal (±10% celu, ponad ±5% „z uwagą”), trening/cardio/kroki (≥ 90% planu, dzień odpoczynku nie przerywa serii).
    Tarcza: pierwsza wpadka nie zmienia rangi, druga w 7 dni obniża serię o połowę (nigdy do zera); dni bez wpisów zawieszają serię; rangi co 3 dni: Brąz 3, Srebro 9, Złoto 21, Platyna 42, Diament 90. Testy: `LegacyChatExportTest`.

85. VAD WERSJA 2 — POPRAWKA PO NAGRANIACH Z TELEFONU (2026-11-24). Nagrania użytkownika (43: zestaw 1 ze źródłem VOICE_COMMUNICATION, zestaw 2 ze źródłem MIC) pokazały błąd detektora wersji 1: okap i woda nagrane od pierwszej ramki były „mową” przez 13–23 s (szum liczył się z cyfrowych zer rozruchu mikrofonu, stały dolny próg −55 dBFS),
    cicha mowa z 3 m nie miała końca. VOICE_COMMUNICATION nie nadaje się do pomiarów szumu: system zostawia cyfrowe zero poza mową (50–99% nagrania), N01/N02/N05 były puste. `TrackedEndpointDetector` v2: (1) ramki „cyfrowego zera” (pełne pasmo RMS < 3) pomijane; (2) szum = 20. percentyl z ramek niezerowych, kalibracja z minimum pierwszych 5 ramek, bez stałego progu −55 dBFS (próg bezwzględny tylko 10 RMS);
    (3) start = 5 z 8 ramek głośnych (≥ 1,7 × szum) ORAZ ≥ 4 ramki dźwięczne (autokorelacja surowego sygnału, okno 40 ms, lag 80–400 Hz, ≥ 0,7; okap/woda ≈ 0, mowa realna ≈ 0,7–0,9; pre-emfaza 0,95 psuła dźwięczność w szumie białym — usunięta); (4) podtrzymanie po średniej z 5 ramek (szum stacjonarny wahał się wokół progu), 1,4 × szum;
    (5) brak ramki dźwięcznej przez 1500 ms kończy wypowiedź mimo głośnego tła; (6) `AudioRecordCapture` zostawia 700 ms przed początkiem wykrytym przez detektor (detektor zgłasza start z opóźnieniem 150–400 ms). Pomiar: tabela per nagranie w `C:\Gry\BioOS-eval
aport_vad_nagrania.md`, test `VadReplayTest` (kryteria zamrożone w `tools/vad-replay/criteria.md`, hash `criteria.sha256`).
    Migracja ustawień (Room bez zmian; `voice_settings` `vad_version` = 2): jednorazowo czułość ×1,00 i cisza kończąca 700 ms (domyślne), z informacją w Ustawienia → Głos (`VadSettingsMigration`). Kryteria niespełnione na tych nagraniach: N05 (stuknięcia garnków i szuflad) 1 fałszywy start w 63 s; start trafiony w 32 z 34 nagrań L/W (94%, W17 zestaw 1 na −56 dBFS i W19 z niepewnym wzorcem); W20 (3 m z okapem, SNR ok. 1 dB) bez wykrycia = granica fizyczna.

86. ŹRÓDŁO DŹWIĘKU I GRANICA FIZYCZNA „HEJ BAJO” (decyzja użytkownika 2026-11-24, po decyzji 85). Domyślne źródło = MIC (dla nowych instalacji i, jednorazową migracją `voice_settings` `vad_version` = 3 z informacją w UI, dla obecnych); VOICE_COMMUNICATION, VOICE_RECOGNITION i UNPROCESSED zostają do wyboru w diagnostyce.
    L01 z VOICE_COMMUNICATION i z MIC daje ten sam wynik i czas, a MIC nagrywa prawdziwy szum i nie obcina cichej mowy. GRANICA FIZYCZNA słowa wywołującego (pomiary z telefonu, zestaw MIC): w ciszy SNR 14–17 dB z 1–3 m (wykrycie do ok. 1 m pewne; 3 m cicho = tuż nad progiem);
    przy włączonym okapie z 3 m SNR ok. 0–3 dB — mowa niewidoczna ponad tłem (W20). Wtedy potrzebny mikrofon BT/kablowy albo bliższy telefon; tryb kuchenny (V2-5) ma pokazać komunikat „głośne tło: zbliż telefon albo użyj słuchawek” zamiast cichego niedziałania.
    Nagrania z telefonu (zestawy 1 i 2) zostają na telefonie i komputerze do spike'a „Hej Bajo” i testu trybu ciągłego; kasowanie TYLKO po zgodzie użytkownika. Do nagrania ponownie (MIC): W01–W20, C01 (3 min), N03, N04, N05 (tylko garnki).

87. SZYBKIE POPRAWKI UI a–g (2026-11-24; krok 2 po usunięciu starych modułów). (a) Polskie znaki: `PolishDiacriticsTest` skanuje też `MainActivity.kt` i `sensors/` (komunikaty głosowe), „węglowodanów”, „deload za N tygodnie/tygodni” (było „tyg..”), odmiana posiłek/posiłki/posiłków (`HistoryView.plural`), daty w historii dd.mm.rrrr (`PolishDates`).
    (b) Dieta → Historia (`domain/nutrition/HistoryView`): dzień < 1000 kcal = „dzień niepełny” (ta sama reguła co `AdaptiveCalories`/`GoalEvaluator`), wyłączony z bilansu tygodniowego i z kolorowania; bilans „mało danych”, gdy pełnych dni < 3. (c) Siła (`domain/strength/LivePanels`): panel tętna/HRV/przerwy i „TRENER LIVE” tylko przy trwającej sesji albo świeżym odczycie z H9;
    karta „Blok treningowy: tydzień N z M” tylko gdy plan jest gotowy (blok liczy się niezależnie od planu — stąd „tydzień 2 z 5” bez planu); „Podział tygodnia” zostaje tylko w Sile (usunięty z GPS; propozycja alternatywna: Profil). (d) Moje dania: sekcje „Ostatnio otwierane/użyte/Pozostałe” bez powtórzeń (`DishLibrary.sections`); usunięcie dania w Dieta → Moje Dania z potwierdzeniem.
    (e) Historia sesji bez numerów #id; sesje puste i bardzo krótkie (< 2 min, ≤ 1 seria, bez tętna) oznaczone (`SessionHistory.note`); nic nie jest kasowane automatycznie. Sesje #38 i #39 (2026-11-16, „przysiady” i „pompki” 18 kg × 10, 2 s każda, 3 min odstępu, bez tętna) to sesje testowe z kroku 5d — usunięcie tylko na polecenie użytkownika.
    (f) Ustawienia głosu: wartości wróciły do domyślnych nowego detektora (czułość ×1,00, cisza 700 ms; decyzje 85–86). (g) Opisy dostępności ikon paska górnego (stan i akcja Polar H9, „Produkty i dania…”, „Trener AI…”, „Ustawienia aplikacji”); dolny pasek: 7 zakładek, przewijany, bez zmian do czasu projektu UI.

88. EKSTRAKTOR NAZWY SKŁADNIKA — KLASY REGUŁ (2026-11-24, krok E1 po wniosku z zbioru 3; rozpoznawacz nadal ZAMROŻONY). `IngredientNameRules` (używany przez `IngredientLine.nameOf`): (1) przypisy [1], *, †; (2) ceny i waluty („$1.41)”, „5,99 zł”); (3) nawiasy zagnieżdżone i niedomknięte; (4) uwagi po przecinku (poza przecinkiem dziesiętnym „1,5 kg”), średniku, „np.”, „e.g.”, „plus”, „+”;
    (5) przeznaczenie „do smaku/podania/smażenia/posypania/…” i „to taste/to serve/for frying/…” (NIE „do pieczenia” — część nazwy „proszek do pieczenia”); (6) opisy przygotowania na końcu („roughly chopped”, „drobno posiekana”, „roztopione”; przymiotnik przed nazwą zostaje: „chopped tomatoes”); (7) na początku: liczby, zakresy („3–4”, „2 to 3”, „125-150ml”), zlepione „50g”, jednostki i miary opisowe („płaska łyżeczka”, „kilka kropli”, „slices”, „cloves”), „opcjonalnie”;
    (8) opakowanie „puszka/can” zostaje jako STAN („pomidorów z puszki”, „canned chopped tomatoes”), nie jest wycinane jak zwykła jednostka; (9) linia z dwoma składnikami bez ilości: „etykieta: A, B” i „each A and B” (`listParts`). Testy syntetyczne po jednej klasie: `IngredientNameRulesTest`. Nowe słowa tylko z błędów z użycia.
    Regresja deweloperska na zbiorze 3 (`BIOOS_LIVE_PHRASES=1`; wynik ROZWOJOWY, nie oficjalny — frazy liczone na żywo, wynik do `C:\Gry\BioOS-eval\zbior3\live\`): frazy z artefaktami 45 → 2; „nieznane” 104 (32,9%) → 63 (19,9%); pewne poprawne 150 → 177; pewne błędne 21 → 24 (3 nowe: oliwa extra virgin = wada etykiety, „canned tomatoes” 2× = rozbieżność klas etykiet). Oficjalny wynik zbioru 3 (decyzja 80) bez zmian.

89. ZBIÓR KONTROLNY 4 (2026-11-24, pierwszy i jedyny pomiar po ekstraktorze z decyzji 88): `gold/control_set_4.tsv`, SHA-256 `27a6bd16fe58a1c60cf5bc3c2af5142da5b67fa8514ac93375b57fa5176de6df`, 175 pozycji / 14 przepisów / 4 nowe serwisy (aniagotuje.pl, kuchnia-domowa.pl, pinchofyum.com, simplyrecipes.com), PL 61%, etykiety = jawne listy ID bez wykluczeń słów (lint rozszerzony na `labels*_spec*.py`), hash zapisany przed pomiarem.
    WYNIK SUROWY: pewne 104, błędne 2 = 1,9% [0,5–6,7%] wśród pewnych (wiersz 38 prawdopodobnie wada etykiety, wiersz 117 „dry white wine” → czerwone wino = prawdziwy błąd rozpoznawacza do oceny), nieznane 31,4%, wynik całego toru 67,4% [60,2–73,9%]. Wyniku nie sumujemy z oficjalnym zbiorem 3. Zbiór 4 jest odtąd ROZWOJOWY; klasy przyczyn „nieznanych” (po myślniku, ilość po nazwie, cel „do …”, nietypowe spacje) w `gold/CHANGES.md` — poprawka ekstraktora tylko za zgodą/poleceniem, z testami syntetycznymi.

90. E3, KOLOR WINA I PARTIA SŁOWNIKA 9 (2026-11-24; polecenia użytkownika po zbiorze 4). (A) Ekstraktor nazwy, dalsze klasy reguł (`IngredientNameRules`, testy syntetyczne po jednej klasie, bez strojenia pod wiersze zbioru 4): spacjowany myślnik/półpauza jako separator („tort - opis”, „mąka - 200 g”, „1 - 3 łyżki cukru”); ilość PO nazwie („oliwa 4 łyżki”, „sól 1/2 łyżeczki”; „typ 500” i „30%” zostają — wymagana jednostka);
    cel w nazwie („do risotto/moczenia/gotowania…”, „for serving/topping/…”, „z 1 sztuki”, „po obraniu”, „około …”); twarde spacje; liczebniki słowne i „6-oz.”; kwalifikatory miary „packed/heaping/firmly”; części listy („A, B”, „A i B”) przechodzą przez te same reguły nazwy, a same modyfikatory („sliced”, „optional”) odpadają. (B) KOLOR WINA to cecha (jak zielone/czarne): kandydat z kolorem niewymienionym we frazie (red/white/rosé) albo bez koloru frazy
    nie jest „pewny”, gdy istnieje wariant tej samej pozycji o innym kolorze (kolor liczy się tylko dla pozycji z „wine/wino”; czerwona cebula, białe fasole, czerwone pomidory bez zmian); w winie „dry” = wytrawne, nie „suszone”; słownik rozdzielony na białe / czerwone / „do wyboru” (samo „wino”); `ALGORITHM_VERSION` = 9. Test regresji `WineColorTest` (wine, white wine, red wine, dry white wine, rosé, kolor w innych produktach).
    (C) Partia słownika 9 z braków zbioru 4 (walidator aliasów bez zmian: 43 aliasy odrzucone przed i po, żaden z nowych): sok z cytryny/pomarańczy w formach „świeżo wyciśnięty…”, mleko kokosowe z puszki, fasola „Piękny Jaś”, tarty parmezan, zmielony imbir, udek bez kości i skóry, kosher/flaky sea salt, toasted sesame oil, canned pumpkin puree, gałka muszkatołowa, kiełbasa włoska (USDA Italian pork mild raw), przyprawa taco, Monterey Jack, spód do ciasta (USDA pie crust deep dish unbaked), bita śmietana (spray), tortellini (z serem = Matvaretabellen ravioli z serem; samo „tortellini” = wybór 3 pozycji).
    BEZ sensownego odpowiednika, zostają NIEZNANE: Italian seasoning, rice vinegar, whole buttermilk (USDA ma tylko „reduced fat”). Higiena repo: jednorazowe skrypty (`tools/_*.py`, `fix_*.py` itp.) nie trafiają do commitów (usuwane po użyciu); pliki `*.pyc` nie są śledzone.

91. ROOM v35: SKŁADNIKI WPISU DZIENNIKA I DZIENNY STATUS ZAPISÓW (2026-11-24). (A) `nutrition_logs.ingredientsJson` (NULL = wpis bez składników: ręczny, szacunek AI, sprzed v35): wpisy z silnika dań (`DishService.logPortion`, `logDraft` — czyli z Kuchni i z dań) zapisują składniki ZJEDZONEJ porcji (`IngredientsJson`: productId, nazwa, gramy; skalowane do zjedzonej części).
    `LogEditService` (jedno źródło prawdy: `DishCalc` + `PortionCalc`): zmiana gramatury, ponowny wybór produktu (gramatura zostaje), usunięcie składnika (ostatniego nie wolno); wpis zachowuje id, dzień, czas, opis i typ posiłku; produkt usunięty z bazy = komunikat z nazwą, nie zgadywanie; wartości graniczne odrzucane (≤ 0, NaN, > 5000 g).
    Spójność: proporcjonalna zmiana ilości (`LogEdit.rescale`) skaluje też składniki, a ręczne „Popraw liczby” zeruje `ingredientsJson` (liczby wpisane ręcznie nie wynikają już ze składników). UI: przycisk „Składniki” przy wpisie z zapisanymi składnikami (`LogIngredientsDialog`: gramy, „Zmień produkt” przez wspólny pasek wyboru, „Usuń składnik”, „Zapisz”).
    (B) Tabela `day_status` (dayKey, weightLogged, entriesComplete, loggedKcal, updatedAtMs): „waga zapisana” = jest wpis wagi z dnia; „zapisy kompletne” = zalogowane ≥ 1000 kcal (reguła `AdaptiveParams.minLoggedDayKcal`, jak w `AdaptiveCalories` i `GoalEvaluator`); brak wiersza = brak jakichkolwiek wpisów tego dnia (NIE 0). `DayStatusService` zapisuje tylko zmiany i usuwa wiersz dnia, który stracił wszystkie wpisy; `DayStatusRecorder`: przy starcie (60 dni wstecz, z istniejących danych), po zmianie dziennika i co minutę. Bez UI; odznaki i serie dopiero po zatwierdzeniu projektu interfejsu.
    Migracja 34→35 (`MigrationSql.V34_TO_V35`: ALTER ADD COLUMN nullable + CREATE TABLE), schemat `35.json`, test `Migration34To35Test` (schemat identyczny, dane zostają, nowa kolumna NULL, kopia JSON generyczna po tabelach: `DbBackup` zapisuje kopię przed migracją automatycznie).

92. SESJA NAGRAŃ W APLIKACJI (2026-11-25; polecenie użytkownika przed krokiem D). Ustawienia → Głos → tryb diagnostyczny → „Sesja nagrań (29 pozycji)”: pełnoekranowy przewodnik, użytkownik tylko klika „Nagraj”. Plan (`DiagPlan`, kolejność nagrywania): W01–W20 („Hej Bajo”: 5× ok. 0,5 m, 5× ok. 1 m, 4× ok. 1,5 m, 3× ok. 2 m przy wyłączonym okapie,
    2× ok. 1 m przy WŁĄCZONYM okapie, 1× ok. 3 m CICHO w cichym pokoju), WK01–WK05 („Hej Bajo” + krótka komenda, cisza kończąca 1000 ms, żeby nie uciąć po haśle), N03 (telewizor), N04 (rozmowa obok), N05 (garnki i szuflady, bez słów) po 60 s i C01 (ok. 3 min). Stary plan L01–L10, C01, W01–W20, N01–N05 zastąpiony.
    Każda pozycja na ekranie dużym drukiem: „N z 29”, dokładny tekst do powiedzenia, odległość z podpowiedzią (długość ramienia ≈ 0,5 m, dwie wyciągnięte ręce ≈ 1 m), warunek, odliczanie przed startem (2–9 s: czas na odejście na odległość) i licznik; po zapisie automatyczne przejście do następnej z „Pomiń” i „Powtórz poprzednie”;
    W i WK kończą się po końcu mowy albo „Stop i wyślij”, N po 60 s, C po 3 min (`DiagSession.shouldAutoStop`); pozycja z tekstem bez wykrytej mowy zostaje do powtórzenia z komunikatem. Scenariusz C01 (`C01Scenario`, wskazówki czasowe wizualnie): 8 składników z przerwami 5–10 s, dwie rozmowy „obok”, jedna poprawka („Nie, to było mleko dwa procent.”), „Usuń cebulę.”, „Ile to razem?”.
    Postęp: nagrane pozycje wynikają z plików na telefonie, „Pomiń” w `diag_session` (wznowienie po przerwie; podsumowanie „Gotowe: N z 29”). Bez sygnałów dźwiękowych: tylko wibracja przy starcie odliczania i po zapisie (nigdy w trakcie nagrywania). Ekran nie gaśnie (`keepScreenOn` w oknie sesji); telefon w kablu (`stay_on_while_plugged_in` = 2), „Nie przeszkadzać” włącza użytkownik.
    Kontrola przed sesją (`DiagPrecheck`): źródło MIC, czułość ×1,00, cisza kończąca domyślna (przycisk „Ustaw MIC, ×1,00 i domyślną ciszę”). Pliki: `<nazwa>_surowy.wav`, `_przetworzony.wav`, `_opis.txt` w `Android/data/com.bioos.platform/files/diag_nagrania`; poprzednie 108 + 21 plików zweryfikowane (SHA-256) jako zgodne z kopiami na komputerze i usunięte z telefonu.
    `DayStatusRecorder` jest tani: JEDNO przeliczenie 60 dni wstecz przy starcie, potem tylko po zmianie dziennika albo wagi (strumienie Room), bez cyklicznego odpytywania.

93. TRYB KUCHENNY v1 (2026-11-25; decyzje użytkownika po pomiarze bramki; kryteria bramki i trybu ciągłego zamrożone hashem przed pomiarem: `tools/wake-gate/criteria.md`, `model_criteria.md`). `domain/voice/KitchenSession` (czysta logika, testy `KitchenSessionTest`): DOMYŚLNIE okno nasłuchu z limitem ciszy (suwak 5/10/15/20/30/60 s, domyślnie 15 s; każdy segment mowy zeruje licznik;
    po limicie mikrofon zwolniony, wibracja, stan „Wstrzymany”); wznowienie dotykiem dużego przycisku „WZNÓW”, przyciskiem powiadomienia (odbiornik, bez odblokowania — do sprawdzenia na vivo) albo przyciskiem BT (`MediaSession` w usłudze). „Ciągły” (bez limitu) = opcja z ostrzeżeniem o prywatności i ryzyku fałszywych dodań.
    Auto-stop sesji po 30 min bez mowy (także we wstrzymaniu). „Stop i wyślij” oddaje wypowiedź w toku; zatrzymanie w trakcie przetwarzania nie gubi kolejki (sesja jest „skończona” dopiero po jej opróżnieniu). Kolejka wypowiedzi FIFO (rozpoznawanie → asystent), pytania asystenta zbierane na koniec, „Pominięte” z powodem.
    Wszystko z mowy to „z mowy” (szkic do potwierdzenia, do dziennika nic bez zatwierdzenia), „Cofnij ostatnie dodania z mowy” (ostatnie 3 wypowiedzi, pozycje po nazwie i gramaturze; ręcznie zmienione są pomijane). Licznik kosztu = SZACUNEK tylko dźwięku (32 tokeny/s x cena audio; bez modelu asystenta).
    Przechwytywanie: `AudioRecordCapture.startSegments` (mikrofon zostaje włączony, każdy segment jako `CaptureEvent.Segment` z zapasem 700 ms; bufor trzyma tylko bieżącą wypowiedź). Usługa `MicForegroundService` (typ microphone, start z widocznej akcji po zgodzie na mikrofon; powiadomienie neutralne `SessionNotification` z „Wznów”/„Stop”).
    UWAGA: sesja jest związana z ekranem rozmowy w Kuchni (asystent pracuje na tej rozmowie): wyjście z ekranu kończy sesję (nieprzetworzone segmenty wtedy przepadają — do poprawy przy restylingu); „z mowy” widać w panelu sesji, nie przy pozycjach szkicu.
    BRAMKA „Hej Bajo” w chmurze: EKSPERYMENTALNA, domyślnie WYŁĄCZONA, z ostrzeżeniem („cała mowa słyszana w kuchni idzie do dostawcy AI”); po wstrzymaniu mikrofon zostaje włączony, segmenty idą do rozpoznawania i `WakeGateMatcher` (R1: fonetyka, próg 0,80); liczniki lokalne w panelu (sprawdzone, aktywacje, zamknięte jako fałszywe = okno otwarte hasłem i zamknięte bez mowy, sekundy dźwięku), bez zapisu audio.
    Awans bramki dopiero po >= 1,5 h nagrań tła z użycia. Wynik pomiaru (7,6 min tła): chmura 16% pominięć i 0 fałszywych (górna 95% 24/h), Vosk odrzucony (brak słowa „bajo” w słowniku, 100% pominięć).
    Filtr mowy nie do asystenta: `SpeechFilter.RULE` dopisywana do promptu Kuchni przy turach z mowy (`KitchenPrompts.system(..., fromSpeech)`). Pomiar na tych samych nagraniach: ścieżka jak w aplikacji (rozpoznawanie osobno + tekst + reguła): 0 niechcianych wywołań w N03/N04/N05 (K1 SPEŁNIONE), polecenia C01 82% [52–95%] (K2 NIESPEŁNIONE: poprawka „nie, to było mleko 2%” potraktowana jako dodanie, „usuń cebulę” zrozumiane jako dodaj);
    wariant dźwięk-prosto-do-modelu z regułą nadal halucynuje polecenia z szumu garnków (8 niechcianych wywołań) i dlatego NIE jest ścieżką sesji (rozpoznawanie osobno + pusty transkrypt = brak wywołania). Po poprawce klucza (nazwy angielskie) wariant dźwiękowy 11/11 = 100%.

94. TRYB KUCHENNY — POPRAWKI Z MOWY, ODŁĄCZENIE OD EKRANU, SERIE (2026-11-25). (1) Diagnoza C01#7/#13: #7 „Nie, to było mleko 2%.” rozpoznane POPRAWNIE, zawiódł MODEL (dodanie zamiast zamiany); #13 „Usuń cebulę” rozpoznane jako „posyp cebulę.” — zawiodło ROZPOZNAWANIE (kodem nie do naprawienia).
    Poprawki/usunięcia z mowy rozwiązuje KOD przed modelem: `SpeechEdits` (parser: „usuń/skasuj/wyrzuć X”, „nie, to było/miało być/chodziło o X”, „poprawka: X”; procent tłuszczu w „mleko 2%/dwa procent” nie jest ilością) + `SpeechEditRunner` (usunięcie po nazwie; zamiana OSTATNIEJ pozycji z zachowaniem ilości; z nową ilością — stara pozycja znika, nowa idzie zwykłym dodawaniem);
    wyszukiwanie pozycji szkicu uwzględnia teraz polskie aliasy produktu (pozycja „Onions, raw” znajduje się po „cebula”). Reguła także w prompcie (`SpeechFilter.RULE`). POMIAR ROZWOJOWY (zanieczyszczony: reguły napisane po zobaczeniu #7/#13): 10 nowych fraz TTS (SAPI Paulina) + 2 segmenty C01 = 11 z 12 (92%); jedyny błąd to błąd rozpoznawania #13. Frazy TTS są czyste (jeden głos) — to NIE jest miara na mowie z kuchni.
    (2) Sesja żyje w zakresie APLIKACJI (`KitchenSessionHost`): przejście do Gotuj/Diety/Produktów jej nie kończy (powiadomienie „Wznów/Stop” działa wszędzie; panel jest tylko w ekranie rozmowy; w innej rozmowie panel ostrzega, że sesja dodaje do tamtej). Szkic jest w bazie, a niedokończone segmenty w pamięci podręcznej (`session_segments`, zapis przed wysłaniem, kasowanie po sukcesie, usuwanie po 24 h z komunikatem,
    przywracanie przy następnej sesji; błąd rozpoznawania/asystenta zostawia segment). Nie obejmuje: zabicia procesu przez system w trakcie sesji (usługa nie wstaje sama). (3) „z mowy” przy pozycjach szkicu (dopasowanie nazwy i gramatury do dodań sesji) oraz „Usłyszano:” w panelu (rozpoznany tekst każdej wypowiedzi z wynikiem, skrót 60 znaków, „Rozwiń”).
    (4) SILNIK SERII (`domain/history/Streaks`, tylko logika, BEZ UI): serie WAGA (≥ 5 dni z wagą w ostatnich 7), KOMPLETNE WPISY (≥ 1000 kcal), KALORIE (±10% celu, powyżej ±5% „z uwagą”), TRENING/CARDIO/KROKI (≥ 90% planu; odpoczynek nie przerywa); dzień bez wpisów zawiesza; tarcza: pierwsza wpadka w 7 dniach nie zmienia serii, następna w ciągu 7 dni od poprzedniej obniża o połowę (nigdy do zera, jeśli seria > 0);
    rangi 3/9/21/42/90 (Brąz…Diament); wynik: seria, ranga, dni do następnej, tarcza, ostatnia wpadka z powodem, komunikat z `StreakTexts` (teksty zatwierdzone przez użytkownika). Konwersje z `day_status`/`goal_result`: `weightDays`, `entriesDays`, `kcalDays`, `planDays`. Trening, cardio i kroki nie mają jeszcze dziennych wyników w bazie (decyzja 82) — wejścia gotowe, danych brak.

95. TRYB KUCHENNY — TEST NA TELEFONIE I BRAMKA DODAŃ Z MOWY (2026-11-25). Test na vivo (adb, głos z głośników PC + dźwięki otoczenia): start, limit ciszy 15 s, wstrzymanie, „Wznów” z powiadomienia, usługa microphone, przywracanie segmentów i dodanie „2 jajka” z mowy DZIAŁAJĄ. Znaleziono: (a) otoczenie (angielska rozmowa z wideo, „Mhm”, „Nie.”) wpadało do kolejki, a „A też te” dodało pozycję „Test”; (b) przycisk BT/słuchawek NIE trafia do aplikacji.
    PRZYCISK BT: wznowienie przyciskiem BT/słuchawek działa tylko bez innych aktywnych aplikacji multimedialnych (system kieruje przyciski do ostatniej sesji multimedialnej, np. odtwarzacza wideo); NIE jest obiecywane w UI. Wznowienie dotykiem i z powiadomienia działa zawsze. Eksperymenty z odświeżaniem sesji multimediów cofnięte. Zasada pracy: NIE wysyłamy zdarzeń multimedialnych (KEYCODE_HEADSETHOOK, MEDIA_*) przez adb do innych aplikacji.
    BRAMKA DODAŃ Z MOWY (`SpeechGate`): rozpoznany tekst idzie do asystenta tylko z czasownikiem polecenia (dodaj, wpisz, zjadłem/zjadłam, mam, usuń, popraw, ile…; „dodajemy/weźcie” NIE), poprawką/usunięciem albo „ilość + znany produkt” (znany = nazwa, alias lub marka w bazie użytkownika); sam produkt i sama ilość przechodzą jako „do uzupełnienia”; reszta to „Pominięte (niepewne)” z przyciskiem „Dodaj jednak” (nie ciche ignorowanie).
    OGRANICZENIE: rozkaz do widzów z ilością i produktem („weźcie dwa jajka”) przechodzi, a znane = tylko produkty z bazy użytkownika (nieprzyjęty jeszcze produkt trafi do „niepewnych”). Panel „Dodano z mowy” pokazuje tylko faktyczne dodania, „Usłyszano” pełną listę z wynikiem; komunikat „Przywrócono…” gaśnie po przetworzeniu; tytuł rozmowy nie powstaje z mowy.
    PODPOWIEDŹ ROZPOZNAWANIA: do promptu Gemini dopisano czasowniki poleceń („dodaj, usuń, popraw, wpisz, nie, to było…, ile to razem”). Pomiar rozwojowy na 14 segmentach C01 + 10 frazach TTS (ten sam model): #13 „Usuń cebulę” z „posiekaj cebulę” (stary prompt) na „usuń cebulę” (nowy), reszta bez zmian; skutek uboczny: krótki fragment #11 (halucynacja z listy nazw) zmienił treść, ale nadal jest halucynacją — ryzyko wpływu podpowiedzi na ciszę/fragmenty.

96. LOKALNY DZIENNIK POPRAWEK I „MOJE DOMYŚLNE” (Room v36, 2026-11-25; główna miara jakości rozpoznawania po wydaniu). Tabele `correction_event` (czas, kontekst IMPORT/CHAT/SPEECH/JOURNAL, znormalizowana fraza, produkt pierwotny [id, źródło, stan pewne/do wyboru/nieznane], wynik PRODUCT/REMOVED/SKIPPED/ADDED_ANYWAY z wybranym produktem [id, źródło, odwołanie, nazwa], kategoria ryzyka FAT/DAIRY/STATE/MEASURE/OTHER)
    i `correction_counter` (dzień → liczba „Zatwierdź pewne” bez zmian). BEZ dźwięku, danych zdrowotnych i danych cyklu (test migracji sprawdza brak takich kolumn); retencja 12 miesięcy (przy starcie); kasowanie i eksport JSON w Ustawieniach → „Jakość rozpoznawania” (zdarzenia, odsetek pewnych zmienionych przez użytkownika w 30 dniach [brak danych ≠ 0%], najczęstsze frazy, rozbicie na kategorie; oznaczone jako dane z Twojego użycia); dane nie opuszczają telefonu.
    Zapis (`CorrectionRecorder`, asynchroniczny, błąd dziennika nie psuje działania): wybór/zamiana produktu w imporcie, czacie i dzienniku, usunięcie/pominięcie składnika, „Dodaj jednak” z mowy; „Zatwierdź pewne” bez zmian = tylko licznik, bez zdarzeń. Migracja 35→36 z kopią JSON (`DbBackup`, generyczna) i testem (`Migration35To36Test`).
    „MOJE DOMYŚLNE”: wybór produktu w imporcie NIE zapisuje się już po cichu jako domyślny (zmiana względem decyzji 60); gdy ta sama znormalizowana fraza została poprawiona ≥ 2 razy na ten sam produkt, Ustawienia → „Propozycje domyślnych” proponują „Zapamiętaj jako domyślne” (decyduje użytkownik). Składniki o dużym wpływie (olej, oliwa, masło, ser, mąka, cukier — `CorrectionRisk.highImpact`):
    domyślny tylko po jawnej decyzji z dodatkowym potwierdzeniem (`ChoiceMemory.remember(..., explicit = true)`; bez tego wpis jest ignorowany — test). Ręczna lista (edycja/usuwanie) = istniejąca pamięć wyborów, w UI „Moje domyślne”. Domyślny wybór jest zawsze widoczny: „twoje domyślne” (import i czat), nigdy cichy.
    OGRANICZENIA: propozycje pokazują się tylko w Ustawieniach (nie w trakcie importu); fraza z „Dodaj jednak” to początek wypowiedzi (do 60 znaków, lokalnie); pierwotny produkt w czacie/imporcie bywa nieznany (zapisywany bez źródła). Przebudowa interfejsu (5 zakładek) NIE zaczyna się przed zatwierdzeniem projektu i wyniku testu trybu kuchennego.

97. TWARÓG ≠ SEREK ŚMIETANKOWY, UKŁAD EKRANU ROZMOWY (2026-11-25; błąd z telefonu: „2 jajka i 100 g twarogu” → USDA „Cheese, cream”, 1193 kcal w dzienniku). PRZYCZYNA: czat szukał produktów po ALIASACH także w bazie startowej (produkt USDA „Cheese, cream” miał alias „serek twarogowy” ze słownika) i pomijał rozstrzygacz, gdy „twaróg” był „marką” w bazie PL.
    NAPRAWA: (1) usunięte aliasy „serek twarogowy” i „serek kremowy” z „Cheese, cream” (propozycje słownika i `UsdaNameMap`); (2) czat: produkty REFERENCYJNE (USDA, Matvaretabellen, CIQUAL) nie są szukane po własnych aliasach — baza startowa wyłącznie przez rozstrzygacz (`SharedResolver`, jak import); wyjątek: zapytanie z MARKĄ (kotwica dla wariantu markowego z bazy PL);
    produkt użytkownika wygrywa z rozstrzygaczem tylko przy DOKŁADNEJ nazwie/aliasie wpisanym przez użytkownika albo marce (rozmyte dopasowanie własnego produktu jest zapasem); „twaróg”/„mleko” (zwykłe słowa produktu) nie są traktowane jako marka (`isCommonProductWord`). (3) WALIDATOR RODZIN ALIASÓW (`tools/lexicon/alias_families.tsv`, wspólny dla `tools/build_ingredient_dict.py` i testu `AliasFamilyTest`):
    alias z rodziny (twaróg, jogurt, kefir, maślanka, masło, margaryna, mleko, napój roślinny, śmietana, serek śmietankowy) musi trafiać w opis pozycji tej rodziny i nie w opis rodziny przeciwnej, inaczej jest odrzucany (słownik) albo test jest czerwony (`UsdaNameMap`). Audyt całej bazy startowej (słownik 453 pozycje + `UsdaNameMap`): jedyne naruszenie to „serek twarogowy” (naprawione);
    raport kolizji aliasów (ten sam alias → różne pozycje USDA, 85) w `C:\Gry\BioOS-eval\audyt_aliasow_kolizje.txt`: to grupy „do wyboru” (stany tego samego produktu: surowe/puszka/ugotowane, warianty tłuszczu, kolory), nie mieszanie rodzin; do przeglądu: „boczek wieprzowy / pork belly / pork bacon” (świeży boczek vs wędzony bekon), „kasza gryczana” (prażona vs ziarno), „wino” (białe/czerwone).
    Test parytetu czat/import rozszerzony (57 fraz m.in. „twarogu”, „serek wiejski”, „ser żółty”, „śmietana”, „mleko”) + test regresji z produktem USDA o błędnym aliasie w bazie. UKŁAD EKRANU ROZMOWY: panel „Tryb kuchenny” = jedna linia statusu i przycisków (Start / WZNÓW / Stop i wyślij / Stop / Cofnij z mowy / Szczegóły), szczegóły w rozwijanym bloku z własnym przewijaniem (max. ok. 40% ekranu); „Nowy szkic” na pasku podsumowania;
    chipy w całej aplikacji jako `FlowRow` (zawijanie zamiast przewijania poziomego; wyjątek: dolny pasek nawigacji do czasu projektu interfejsu). Szkic jest per rozmowa (powtórzone wypowiedzi sumują się tylko w obrębie jednej rozmowy).

98. POPRAWKI PO TEŚCIE NA ŻYWO (2026-11-25, decyzje użytkownika): (1) NOWA wypowiedź z tym samym produktem to NOWA pozycja szkicu (`addResolved` nie scala po produkcie; wcześniej „2 jajka” + „2 jajka XL” dawało jedną linię 126 g i komunikat „dodano jeszcze…”); rozmiar jaj w nazwie pozycji (oznaczenie UE: „Jajka (XL)”);
    zmiana istniejącej pozycji TYLKO jawną korektą (zmień/popraw/usuń, `SpeechEdits`, narzędzie ChangeAmount). (2) „Nowy szkic”: szkic z pozycjami wymaga potwierdzenia (okno z liczbą pozycji), po wyczyszczeniu przez 10 s przycisk „Cofnij” (kopia w pamięci, `DRAFT_UNDO_MS`).
    (3) WYCOFANIE zmiany bramki mowy z 2026-11-25: sam ZNANY produkt bez ilości („jogurt”, „twaróg Piątnica”) trafia do szkicu jako „BEZ ILOŚCI” (żółte „brak ilości”), z oznaczeniem „z mowy” i do cofnięcia („Cofnij z mowy”); „Pominięte (niepewne)” + „Dodaj jednak” tylko dla wypowiedzi bez rozpoznanego produktu lub bez treści.
    (4) Szkic pokazuje przy każdej pozycji kcal/B/T/W liczone KODEM z bazy dla podanej ilości (pozycja bez ilości: „brak ilości — bez wartości”; szacunek AI z „!”), razem z sumą szkicu.

99. POPRAWKI PO TEŚCIE PISEMNYM (2026-11-25, 43 przypadki na telefonie, transkrypt w `BioOS-eval	ranskrypt_testu_czatu.md`): (1) powtórzony niejednoznaczny składnik („mleko”, „olej”) z ILOŚCIĄ zawsze tworzy nową pozycję „do wyboru” (`parkUnresolved`); ilość z wypowiedzi (gramy, miary → gramy z gęstości z danych) nie ginie;
    powtórka BEZ ilości nie dubluje pustej pozycji. (2) STAN Z FRAZY = TWARDY WARUNEK W ROZSTRZYGACZU: fraza z jawnym stanem przetworzonym (ugotowane, smażone, usmażone, pieczone, na twardo…) nie daje produktu surowego/bez stanu jako „pewnego” (`StrictIngredientMatcher.cookedStateConflict` → „nieznane” → drabina z wymaganiem stanu → pytanie o wersję zbliżoną;
    dotyczy czatu i importu). Jajka: „na twardo / na miękko / w koszulce” (klasa opisów krojenia gubiła „twardo/miękko”) przepisywane na angielski stan (`IngredientRecognizer.Doneness`; białko i żółtko wyłączone), „surowe jajka” = zwykłe jajko; „usmażone” rozpoznawane jako stan smażony (`Qualifiers`). Test `EggStateTest` (20 fraz PL/EN) + `PolishCharsTest` (pełny zestaw polskich liter: ą ć ę ł ń ó ś ź ż i wielkie).
    (3) Pytanie „który z nich?” pokazuje numer pozycji i ilość („1. Egg… — 100 g; 3. Egg… — 126 g”). (4) Bez zdublowanego nagłówka „Z aplikacji”. (5) Układ rozmowy: czat min. 50% okna przewijania (zamiast 75%, które wypychało szkic poza ekran — zmiana względem decyzji 32), panel „Tryb kuchenny” bezczynny = jeden wiersz.
    (6) Prompt systemowy i końcowy Kuchni niosą regułę bezosobową (`KitchenPrompts.NEUTRAL_VOICE`: „Dodano do szkicu”, „Zapisano w szkicu”; bez form -łem/-łam). Obliczeń nie ruszano. Znane ograniczenie: ilość w SZTUKACH niejednoznacznego składnika („2 jajka” przy niejednoznacznej nazwie) nie jest przechowywana w pozycji „do wyboru” (brak pola; po wyborze produktu aplikacja zapyta o ilość).

100. ZŁOŻONE DANIE ≠ SKŁADNIK I POMIAR CZASÓW (2026-11-25). (1) `CompositeGuard` (`domain/products`): produkt z internetu/bazy PL (źródło OFF) o nazwie złożonej z ≥ 3 części (przecinki, spójniki z/i/w/with/and) i ≥ 2 dodatkowych słowach treści względem krótkiej frazy (≤ 3 słowa)
    nie jest dopasowaniem frazy z jednym składnikiem („2 jajka pieczone” ≠ „Pieczony bekon, sałata, jajko” 430 g; „kurczak pieczony” ≠ „… z ziemniakami i surówką”): odpada w `AutoPick.best` (czat: drabina idzie dalej — internet, szacunek AI z „!”) i w `StrictIngredientMatcher.core`
    (import: „nieznane” albo „do wyboru” bez tych dań). Własne produkty, produkty z etykiety i dłuższe frazy nie podlegają regule; wariant z jednym spójnikiem („chleb pszenny z ziarnami”) przechodzi. Test `CompositeGuardTest`.
    (2) `domain/diag/Timing`: pomiar czasów etapów (TYLKO nazwa etapu i ms, bez tekstu i audio), wyłączony bez ujścia; ujście ustawia `BioOsApp` wyłącznie w buildzie debug (logcat, tag `BioTime`). Etapy: `tekst/faza1_parsowanie_llm`, `wykonanie_narzedzi`, `faza2_odpowiedz_koncowa_llm`, `tura_razem`; `mowa/vad_ogon_ciszy_do_wykrycia_konca`, `kolejka_oczekiwanie`, `rozpoznawanie_stt`, `bramka_i_asystent_do_szkicu`, `segment_razem_od_wykrycia_konca`; `stop` i `stop_i_wyslij`: `od_wykrycia_konca_do_zatrzymania`. Logika bez zmian.

101. SZYBSZE ODPOWIEDZI I SPOKOJNIEJSZY EKRAN (2026-11-25, decyzje użytkownika po pomiarach czasów; NIE wdrożono: szybszy model, Groq/inny STT, ogon VAD 500 ms).
    (1) STRESZCZENIE KROCZĄCE POZA ŚCIEŻKĄ KRYTYCZNĄ: odpowiedź nie czeka na streszczenie (wcześniej ok. 9 s przy każdej turze długiej rozmowy). Streszczenie powstaje w tle po odpowiedzi (`KitchenBrain.summarizeLater`), gdy przybyło `SUMMARY_BATCH` = 6 wiadomości poza oknem (ok. 3 tury);
    do czasu streszczenia wiadomości poza oknem idą do modelu WPROST (do `MAX_EXTRA` = 12 ponad okno 12), więc nic nie ginie, a kontekst bywa starszy najwyżej o kilka tur. Jedno streszczenie naraz na rozmowę, zapis monotoniczny (nie cofa pokrycia), streszczenie nie dotyka szkicu (osobna tabela).
    (2) MOWA: `VoiceBrainPort.prefetch()` wywoływane przy wykryciu końca wypowiedzi, RÓWNOLEGLE ze STT, uruchamia to samo streszczenie w tle (bezpieczne: jedno naraz, osobna tabela; test współbieżności w `KitchenBrainTest`).
    (3) FAZA 2 Z KODU (`CodeReply`): gdy wynik narzędzi jest jednoznaczny (same udane dodania/usunięcia/zmiany ilości, bez pytań w treści), odpowiedź końcową składa kod: „Dodano do szkicu: Nazwa.” + linia „100 g — 360 kcal, B 7 g, T 1 g, W 80 g” (wartości z bazy, forma bezosobowa; pierwsza linia bez liczb, bo tylko ją czyta głos);
    wątpliwości, pytania, błędy, nowe pozycje bez linii w szkicu (przypisanie do czekającej) i tryb awaryjny dalej idą do modelu (faza 2). Tekst z kodu jest poza `NumberGuard` (zawiera policzone wartości).
    (4) SKOKI EKRANU (`ChatScrollPolicy`): auto-przewijanie TYLKO po nowej wiadomości i tylko gdy użytkownik właśnie wysłał wiadomość albo widok jest w okolicy pozycji „ogon czatu + początek szkicu” (60% okna na czat); NIGDY przy zmianie busy, wyborze produktu, usunięciu, „Cofnij”, komunikatach. Po otwarciu rozmowy widok ustawia się raz na tę pozycję (szkic widoczny bez stuknięcia).
    Przy wyborze produktu panel trybu kuchennego i główne pole wpisywania są ukryte (pasek wyboru ma własne pole), okno przewijania ma min. 120 dp, a edytowany wiersz jest przewijany do widoku (`BringIntoViewRequester`).
    POMIAR NA TELEFONIE (vivo, 2026-11-25): okno przy wyborze produktu z klawiaturą i wynikami — pasek wyboru ma teraz max. 26% ekranu (było 35%), pasek podsumowania szkicu jest wtedy ukryty, edytowany wiersz widoczny; po otwarciu rozmowy (także 34-pozycyjnej) nagłówek szkicu i pierwsza pozycja widoczne bez stuknięcia (pozycja liczona dopiero po wczytaniu wiadomości).
    Czasy przed → po (tekst w długiej rozmowie, średnia/najgorszy, ms): 17463/19761 → 4635/7091; mowa-dodanie od końca wypowiedzi do szkicu (bez kolejki): ok. 21500 → 11041/12324; stop 4091/4867 → 3456/3953 (STT bez zmian); stop i wyślij 3458/3852 → 3511/4297 (STT, ta sama ścieżka).
    (5) ZAWĘŻENIE `CompositeGuard`: do „dodatkowych składników” nie liczą się kwalifikatory (forma: liście, porcjowany; proces: tłoczenia, wędzony; chów/pochodzenie: zagrodowy, chowu; ośrodek zalewy: w sosie, w oleju; tłuszcz: chudy), przymiotniki (końcówki -ego/-owy/-ny…),
    nazwy własne po „z/w/i” pisane wielką literą po małej („z Kujaw”, „z Podlasia”) i słowa po „bez”. Wynik na tej samej próbce 30: odrzucanych 30 → 21; 5 zwykłych produktów jednoskładnikowych (olej z awokado, szpinak w liściach, twaróg chudy z Kujaw, kurczak zagrodowy, sardynki w sosie) przyjętych; 3 dania wcześniej odrzucane są teraz przyjęte
    (lody z sosem, kurczak z ryżem, fussili z pesto — dwa składniki albo słowo z listy kwalifikatorów). Dania „jajka pieczone/smażone”, „ziemniaki pieczone”, „kurczak pieczony”, pierogi, zupy, pizza nadal odpadają (`CompositeGuardNarrowingTest`).
    (6) PRYWATNOŚĆ PRZY TESTACH NA TELEFONIE: po instalacji natychmiast `am start` BioOS; ekran czytamy i fotografujemy tylko, gdy pierwszoplanową aplikacją jest `com.bioos.platform` (`dumpsys window`); inna aplikacja na pierwszym planie = bez zrzutu i bez odczytu, prośba do użytkownika o jej zamknięcie.

102. COFNIĘCIE ZBYT SZEROKIEGO PRZEPUSZCZANIA W `CompositeGuard` (2026-11-25, decyzja użytkownika; zastępuje punkt (5) decyzji 101). Słowa żywnościowe po „z/i” (ryż, sos, pesto, ser, szynka, czosnek, miód…) NIE są kwalifikatorami: „lody z sosem”, „kurczak z ryżem”, „fussili z pesto” są znów odrzucane dla krótkiej frazy jednoskładnikowej.
    Reguła: liczą się WYŁĄCZNIE dodatkowe słowa ze słownika żywności (klasa przedrostków, nie wzorce pod produkty); przymiotniki, forma, proces, chów, pochodzenie, miejsca i nazwy własne nie są w nim, więc nie liczą się same z siebie; dodatkowo pomijane są słowa po „w/we” (ośrodek: „w sosie własnym”, „w liściach”, „w galarecie”), po „bez” i po „dodatkiem” („z dodatkiem oleju”).
    Próg: jeden dodatkowy składnik żywnościowy przy nazwie ≥ 3 części odrzuca produkt; dla produktów POCHODNYCH (olej, ocet, syrop, szynka, kiełbasa, mleko, ser, masło, jogurt…) „z X” wskazuje źródło, więc próg to dwa („olej z awokado”, „szynka z indyka” przechodzą). Smak („o smaku jabłka”) nie jest kwalifikatorem.
    Pięć zwykłych produktów (olej z awokado, szpinak w liściach, twaróg chudy z Kujaw, kurczak zagrodowy, sardynki w sosie) nadal przechodzi; „jajka/ziemniaki/kurczak pieczone/smażone” i dania odrzucane (`CompositeGuardNarrowingTest`, `CompositeGuardTest`). Próbka 30: odrzucanych 24, przyjętych 6 (5 z listy + angielski „Base pizza with rosemary and salt flakes” — brak polskich słów żywności).

103. POPRAWKI Z TELEFONU 2026-11-25 (plik `wiadomosc_dla_claude_code.md`): (A1) `ustaw_szkic` z NAZWĄ tylko przy jawnym poleceniu nazwania (`DraftNameGate`: „nazwij szkic”, „nazwa dania”, „szkic: …”); inaczej nazwa jest odrzucana w kodzie, a fraza dodawana jako składnik „BEZ ILOŚCI” (porcje/waga z tego samego wywołania zostają); komunikat narzędzia mówi, co ustawiono („Ustawiono nazwę szkicu: …”) albo „Bez zmian w szkicu”.
    (A2) Stan z frazy (pieczone/smażone/gotowane/na twardo) nie daje produktu bez stanu po cichu — to już była reguła (decyzja 99); dodane testy regresji „pieczone jajko”, „jajko pieczone”, „2 jajka pieczone”.
    (A3) NIEZMIENNIK LISTY SKŁADNIKÓW (`InputCoverage`): pozycje wejścia (linie, punktory, lista po przecinkach tylko gdy każda część zaczyna się od ilości) są porównywane z poleceniami modelu i „zignorowanymi”; pozycja bez pokrycia jest dodawana KODEM (nazwa z `IngredientLine.nameOf`, ilość z `QuantityParser`: gramy / sztuki / miara „jak podano”; brak ilości = „BEZ ILOŚCI”); tekst w nawiasie „(np. …)” nie zmienia produktu, „szczypta” = miara z założeniem „!”.
    Odpowiedź dopisuje licznik z kodu: „Usłyszano N, w szkicu M, do potwierdzenia K[, pominięto P]” (pytanie o wagę sztuki liczy się do „do potwierdzenia”). „X lub Y” = pytanie który (oba warianty do wyboru, nic nie dodane po cichu); gdy tylko jedna alternatywa jest w bazach, jest dodana jak dotąd.
    (B4–5) „Stop i wyślij” → „Wyślij” (przycisk i polecenie głosowe; „stop i wyślij” zostaje synonimem). „Stop” i „Wyślij” NIGDY nie odrzucają nagrań: zatrzymują mikrofon OD RAZU (przy poleceniu głosowym przed przetwarzaniem reszty tekstu), wypowiedź w toku i kolejka są dokończone. Odrzucenie = osobne „Odrzuć” z potwierdzeniem (`KitchenSession.discard`).
    Status: „Słucham” / „Przetwarzam N wypowiedzi” / „Wstrzymany” (wskaźnik także po zatrzymaniu mikrofonu). (C6) „Dodaj jednak” → „Potwierdź i dodaj” (miejsce wg projektu UI). (C7) Karty wyboru produktu (Choose/ChooseOnline) mają pole „Wpisz inny produkt / szukaj” — fraza idzie tym samym rozstrzygaczem co każde dodanie (`searchAnother`), czekająca pozycja „do wyboru” znika dopiero po udanym dodaniu.
    (C8) Kolejność opcji w wyborze wg użycia (`CandidateOrder`, `UsageReader`): „Moje domyślne” (pamięć wyborów) → ostatnio użyte → najczęstsze z dziennika (wpisy ze składnikami) i poprawek (12 mies.); wyłącznie kolejność, nic nie jest zaznaczone ani dodane samo.
    (CompositeGuard) Struktura angielska: nazwa z ≥ 3 częściami i „with/and” jest daniem niezależnie od słownika żywności („Base pizza with rosemary and salt flakes”); słownik żywności ma też angielskie słowa (dodatkowy sygnał); dla PL zostaje reguła słownikowa (pięć produktów jednoskładnikowych nadal przechodzi). Danie złożone nie jest dopasowaniem AUTOMATYCZNYM, ale w imporcie/czacie może być opcją „do wyboru” na końcu listy z oznaczeniem „Uwaga ! — to gotowe danie…” (`StrictIngredientMatcher.COMPOSITE_NOTE`).

104. DOPRECYZOWANIE DECYZJI 103 (2026-11-25, użytkownik): (1) „lub” ZAWSZE pyta który, bez wyjątków: także gdy w bazach jest tylko jedna alternatywa albo żadna (pozycja czeka „do wyboru”, komunikat „Nie znaleziono w bazach: …”, alternatywa spoza baz przez pole „Wpisz inny produkt / szukaj”); test „olej lub masło” w 3 wariantach.
    (2) Dyktowanie bez przecinków: `InputCoverage.splitAtQuantities` dzieli tekst przy KAŻDYM początku ilości (liczba + jednostka/miara albo liczba całkowita + rzeczownik, albo „szczypta/kilka/garść”), gdy takich początków jest ≥ 2; dzieli tylko tam, gdzie poprzedni kawałek sam zaczął się od ilości albo poprzedza spójnik („… i 100 g twarogu”); nie dzieli przy liczbie w nazwie („cola 0,5 l”), czasie, temperaturze, „typ 500”, %; początkowy czasownik (dodaj, wpisz…) jest ucinany.
    (3) Audyt `CompositeGuard` (bez zmiany reguł): `tools/composite_audit.py` + test-narzędzie `CompositeAuditTest` (próbka `tools/lexicon/composite_sample30.tsv`, cała baza PL v3). Wynik 2026-11-25: próbka 30 → odrzucanych 25, przyjętych 5 (pięć produktów jednoskładnikowych; „Base pizza…” odrzucona po strukturze EN); baza PL v3: 22 978 produktów, 1248 (5,4%) odrzucanych dla którejś jednowyrazowej frazy z nazwy.
    Szczypta: komunikat „przybliżone: umowna mała ilość 0,5 g !”. Pole „Wpisz inny produkt / szukaj” usuwa czekającą pozycję po NUMERZE (nazwa bywała niejednoznaczna). Przyciski sesji kuchennej zawijają się (`FlowRow`). Kod nie zawiera form rodzajowych 1 os. (test `SexTest` pilnuje także list czasowników w kodzie).

105. PO COMMICIE cdfb3f4 (2026-11-25): (1) Złożone danie (np. „Pieczony bekon, sałata, jajko”) NIGDY nie jest jedyną opcją: pokazywane tylko jako dodatkowa opcja (z oznaczeniem) obok co najmniej jednego zwykłego kandydata; gdy zostają same złożone → „nieznane” → drabina (internet, szacunek AI z „!”) z zachowaniem stanu w nazwie (`StatedName`: „pieczone jajko”/„jajko pieczone” → „jajko, pieczone”); testy `BakedEggTest`.
    (2) Limit czasu wywołania modelu (`KitchenBrain.LLM_TIMEOUT_MS` = 60 s, przepisy ×2): po nim „Model nie odpowiada. Spróbuj ponownie.” (`AiTimeoutException`, kind NETWORK = przycisk „Ponów”, bez cichych reguł offline); wiadomość zostaje zapisana. Test na symulowane zawieszenie (`LlmTimeoutTest`), w tym zawieszone streszczenie w tle nie blokuje głównego wywołania. Diagnoza opóźnienia „pieczone jajko” (log BioTime): tura, która dochodzi do modelu, trwa normalnie (17 s);
    w kodzie NIE ma wspólnej blokady (Mutex/wątek) między streszczeniem w tle, kolejką segmentów i głównym wywołaniem (jedyna synchronizacja to zbiór `summarizing`, niezajmowany na czas wywołania); przyczyna pierwszej, „zgubionej” tury NIEUSTALONA (brak wywołania modelu w logu; możliwe zawieszone połączenie albo błąd widoczny tylko na ekranie), teraz każdy taki przypadek kończy się komunikatem i logiem `BioLog.e`.
    (3) Start nagrywania: mowa od pierwszej ramki jest mową (`VadParams.speechAbsRms` ≈ −33 dBFS: ramka dźwięczna powyżej progu liczy się bez kalibracji, wszystkie ramki dźwięczne są wyłączone z szacunku szumu, pierwsza głośna ramka też; próg startu ograniczony z góry), sygnał gotowości `CaptureEvent.Ready` (po `seedFrames` ramkach niezerowych albo `readyMs` = 400 ms): krótka wibracja i napis „Mów — słucham” (przed tym „Przygotowuję mikrofon…”).
    Pomiar na vivo: otwarcie mikrofonu → gotowość 518 ms; mowa zaraz po tapnięciu „Start” nadal gubi pierwsze słowa, bo mikrofon jeszcze się otwiera (ok. 0,9 s od tapnięcia) — po sygnale „Mów” transkrypt jest kompletny. (4) Pominięte w pełnym przebiegu: 8 = 7 testów warunkowych (EnTranslationEval, LabelSheet, UsdaImport pełny plik, 4× LiveSpike) + `CompositeAuditTest` (narzędzie audytu, `assumeTrue` na zmienną `BIOOS_COMPOSITE_AUDIT`, uruchamiane przez `tools/composite_audit.py`).

106. BŁĄD „MLEKOVITA” (2026-11-25): stary zapisany fragment z mowy (kolejka segmentów z poprzedniej sesji) mógł zamknąć otwarte pytanie o produkt („Odrzucono zmianę składnika”), bo `tryAnswerOpenQuestion` brał każdą wypowiedź za odpowiedź. NAPRAWA: odpowiedź na otwarte pytanie wyłącznie z wypowiedzi/wpisu PO jego zadaniu. Segmenty niosą czas wypowiedzi (zegar ścienny: żywy = chwila nagrania, przywrócony z poprzedniej sesji = czas zapisu pliku, 0 = nieznany = stary; `StoredClip.savedAtMs`, `VoiceBrainPort.handleSpoken`),
    kontroler zapamiętuje, kiedy po raz pierwszy zobaczył otwarte pytanie (`questionSince`), a wypowiedź z mowy sprzed tej chwili NIE jest odpowiedzią (idzie do asystenta jak nowa wypowiedź, pytanie zostaje otwarte). Wpis z klawiatury odpowiada zawsze. Wypowiedź nagrana tuż przed zadaniem pytania też nie odpowiada (ostrożnie). Testy: `StaleAnswerTest`, `KitchenSessionTest` (czas wypowiedzi).

107. MIGRACJA INTERFEJSU, TRANSZA 1 (start 2026-11-25; projekt = artefakt „BioOS projekt interfejsu”; punkt powrotu: tag `punkt-powrotu-przed-nowym-ui` = commit 4e5f6d1 + kopia w `C:\Gry\BioOS-kopie\punkt-powrotu-2026-11-25`). ZASADY: tylko prezentacja (logika dopasowania, bramka mowy, kolejka segmentów, obliczenia i teksty błędów bez zmian), wyjątek: jedno potwierdzenie zapisu (etap c);
    przy wyłączonej fladze aplikacja wygląda i działa jak dotychczas; dotychczasowe testy bez zmiany asercji. Kolejność etapów (osobny commit i testy każdego): (a) flaga + tokeny + Inter + komponenty, (b) ekrany Kuchni, (c) jedno potwierdzenie zapisu, (d) pasek 5 zakładek przez warstwę mapowania tras.
    (a) FLAGA „Nowy interfejs” (`NewUiFlag`, SharedPreferences `ui_flags`/`new_ui`, DOMYŚLNIE WYŁĄCZONA; Ustawienia → Eksperymentalne; zmiana działa od razu). `BioThemeSwitch` (jedna instancja MaterialTheme: flaga wyłączona = dotychczasowy `darkColorScheme()`). Tokeny `BioTokens` (tło #0D1117, powierzchnia #161B22, obrys #2B3440, tekst #E6EAF0, pomocniczy #A3AEBB, akcent #3FD2A9, żółty #F5B94B, czerwony #FF8A80), komponenty `ui/newui` (BioCard, BioChip ≥ 44 dp, BioButton ≥ 48 dp [56/64 dp akcje], BioBottomActionBar, SpeechMark „z mowy”, EstimateMark „!”).
    CZCIONKA (zmienia decyzję 33, na polecenie użytkownika): Inter (SIL OFL 1.1) jako PODZBIÓR z polskimi znakami (ASCII, Latin-1, Latin Extended-A, interpunkcja, strzałki; zmienna oś wagi 400–700, opsz = 14, cechy kern/tnum), ok. 77 KB w `res/font/inter_var.ttf`, licencja w `assets/INTER_OFL.txt`; generator `tools/build_inter_subset.py` (źródło poza repo: `C:\Gry\BioOS-eval\dane-zrodlowe\inter`, SHA-256 29160a80…c559031). Tylko z włączoną flagą; wyłączona = czcionka systemowa jak dotąd.
    (b) EKRANY KUCHNI (tylko z flagą; `ui/newui`): `NewKitchenBody` czyta ten sam `ChatUiState`/`SessionState` i woła te same metody kontrolera; `KitchenChatScreen` rozgałęzia się na początku (flaga wyłączona = dotychczasowy ekran bez zmian). Układ: karta sesji (`SessionStatusCard`: Słucham/Przygotowuję/Wstrzymany/Przetwarzam N, czas sesji, okno słuchania jako SAMA WARTOŚĆ — zmiana w oknie po stuknięciu, cytat ostatniej wypowiedzi),
    stały pasek `Usłyszano N · w szkicu M · do potwierdzenia K` (`KitchenCounters`, liczony ze stanu: w szkicu = pozycje z produktem i ilością; do potwierdzenia = otwarte i pominięte pozycje kolejki + pominięte wypowiedzi + pytania o wagę sztuki), jedna linia ostatniej odpowiedzi asystenta (błąd np. „Model nie odpowiada…” z „Ponów”), rozmowa za „Pokaż rozmowę”,
    „Do potwierdzenia” u góry szkicu (`ConfirmModel.build`: pozycje kolejki — każda z powodem i jedną akcją, chipy opcji z ★ przy „Moich domyślnych” bez zaznaczenia, „Wpisz inny…” = ten sam `searchAnother`; pominięte wypowiedzi z „Potwierdź i dodaj”/„Usuń” [`KitchenSession.dismissUnsure`]; brak wagi sztuki: chipy S/M/L/XL z wagami USDA [EggSize, pozycja 171287, bez skorupki, „!”] TYLKO dla jajek, inaczej pole liczbowe; pozostałe pytania jako zwykłe karty; pytania wyboru pokryte pozycją kolejki nie są dublowane),
    szkic z kcal/B/T/W i znacznikami „z mowy” i „!”, dolny pasek akcji (w sesji i w trakcie przetwarzania: Odrzuć/Stop/Wyślij; poza sesją: pole tekstu, mikrofon, skaner), ekran „Przegląd przed zapisem” (`NewReviewScreen`: Wymaga decyzji, Dodane, sumy; typ posiłku zostaje chipami; „Zapisz” nieaktywny z powodem „Rozstrzygnij N pozycji, aby zapisać”).
    W etapie (b) „Zapisz” woła jeszcze dotychczasowe `requestSaveMeal` + baner „Potwierdź zapis” (jedno potwierdzenie to etap c). `SessionState.startedAtMs` (czas sesji) i `KitchenSession.dismissUnsure` to jedyne dodatki w logice.
    (c) JEDNO POTWIERDZENIE ZAPISU (decyzja użytkownika, tylko z flagą; zastępuje „Zapisz do dziennika” + „Potwierdź zapis” dla POSIŁKU): przycisk „Zapisz” w przeglądzie jest nieaktywny, dopóki każda pozycja nie jest rozstrzygnięta (`canSaveMeal` i brak otwartych/pominiętych pozycji, etykieta z powodem „Rozstrzygnij N pozycji, aby zapisać”); jego stuknięcie to prośba + potwierdzenie (`KitchenChatController.saveMealOneTap`: kod sprawdza rozstrzygnięcie jeszcze raz, potem dotychczasowa droga `executor.confirm` — nic do dziennika wcześniej i bez stuknięcia).
    MODEL TYLKO PODPOWIADA: jego prośba o zapis posiłku (`zapisz_posilek`) nie pokazuje baneru i niczego nie zapisuje — `redirectModelSaveToReview` anuluje prośbę i przenosi widok do przeglądu (zapis wyłącznie przyciskiem „Zapisz”). Zapis DANIA zostaje dwukrokowy (przycisk + karta potwierdzenia w przeglądzie). Testy: `OneTapSaveTest`, `NewKitchenViewsTests` (przycisk nieaktywny/aktywny).
    (d) NAWIGACJA PRZEZ TRASY (`ui/nav/AppRoute.kt`: `AppRoute`, `NewTab`, `Routes`, `RouteState`): zamiast indeksów zakładek w `MainActivity` jest bieżąca trasa; wszystkie dotychczasowe identyfikatory (`navigateTo("checkin")`, „products:edit:…”, Udostępnij → Produkty, „kitchen” po otwarciu przepisu, „settings”) idą przez `Routes.fromId`. Flaga wyłączona: stary pasek 7 zakładek + ikony Produkty/Trener AI/Ustawienia (`Routes.legacyIndex` zwraca te same indeksy co dotąd).
    Flaga włączona: pasek 5 zakładek (Dziś, Dieta, Kuchnia, Trening, Postępy; `NewNavBar`), przełączniki podekranów (`SubTabs`): Dieta = Dziennik | Produkty i dania, Trening = Siła | Cardio i GPS, Postępy = Ciało | Check-in | Trener AI; zakładka pamięta ostatni podekran (`RouteState.selectTab`), Ustawienia = ikona na Dziś (należą do zakładki Dziś, stuknięcie Dziś je zamyka); górny pasek z H9 i krokami tylko na Dziś (kontrolki H9 wewnątrz ekranów bez zmian).
    Powiadomienia (Check-in, GPS, minutnik, sesja kuchenna) otwierają `MainActivity` bez trasy — jak dotąd; w nowym interfejsie aplikacja startuje na Dziś albo zostaje na bieżącej trasie. Testy: `RoutesTest` (każdy identyfikator z kodu ma trasę — test skanuje źródła; ścieżki: Udostępnij, Check-in, przepis w Kuchni, Produkty, GPS), `NewNavTests`.

108. KONTROLA ODCHYLENIA OD TYPOWEJ WARTOŚCI (2026-11-26; zgłoszenie z telefonu: „Łaciate mleko” 499 kcal/100 g = 998 kcal w szkicu). Rekord OFF 5900820000554 „Łaciate mleko” (marka Łaciate): 499 kcal, B 26, T 27, W 38 na 100 g, opakowanie „500 g”, kategorie OFF `en:milk-powders`, `en:dried-products` = MLEKO W PROSZKU z poprawnymi wartościami (nie błąd danych, nie wartości na porcję);
    problem to dopasowanie ogólnej nazwy „mleko” (nazwa produktu nie mówi „w proszku”). Reguła (`domain/ingredients/TypicalDeviation`, `TypicalReference` ładowany przy starcie z `typical_off.tsv`): produkt ze źródłem OFF, niepotwierdzony, nieporcjowy; nazwa (po usunięciu ogonków) pasuje do `name_re` i nie do `name_not` rekordów typowych z N ≥ 15
    (kolumny dodane do assetu przez `tools/build_off_typical.py` ze specyfikacji `typical_products.tsv`; kategorie OFF nie są zapisywane w bazie telefonu, więc dopasowanie jest po nazwie); mediana kcal pasujących rekordów; odchylenie > 3× w górę albo < 1/3 w dół (`TypicalDeviation.FACTOR`) = ostrzeżenie „odbiega od typowej: 499 vs ok. 50 kcal/100 g”.
    Pozycja z ostrzeżeniem NIE wchodzi do sum (`DraftLine.counted`), blokuje zapis (`DraftEvaluation.partial`) i jest wymieniona pod sumą („bez N niepotwierdzonej pozycji”); wraca do sum po „Potwierdzone z opakowaniem” (istniejące `confirmProduct`, produkt `confirmed = true`). Brak pasującego rekordu = brak kontroli (nic nie zgadujemy); rekordy bez wartości (missing) nie dają progu.
    Ograniczenie: rekord „twaróg” nie rozróżnia wariantów tłuszczu (nazwy), więc próg liczony jest z mediany rekordów z wartościami. Dwie pozycje „mleka” w szkicu z jednego zrzutu: patrz decyzja 98 — każda wypowiedź z ilością tworzy nową pozycję (prawdopodobnie dwa osobne dodania); nie zweryfikowane na rozmowie.

109. NAZWA SZKICU / ROZMOWY (2026-11-26): dotąd tytuł rozmowy (nagłówek szkicu) powstawał automatycznie z pierwszej wiadomości pisanej (`ConversationTitle.from`; z mowy nie) — „Łyżka cukru” zostawało przy 7 pozycjach. Teraz tytuł NIE powstaje z pierwszego składnika ani wypowiedzi;
    pokazywany jest „Nowy szkic” (`ConversationTitle.display`; w bazie zostaje `DEFAULT`), a tytuł zmienia się wyłącznie przez JAWNE nazwanie szkicu (polecenie nazwania — `DraftNameGate`/`ustaw_szkic`; `KitchenChatController.nameFromDraft`). Rozmowy powiązane z przepisem zachowują „Przepis: …”. Test `ConversationNamingTest`.

110. POLE ILOŚCI Z JEDNOSTKAMI (2026-11-26): jedno pole `AmountField` + `AmountInput` (`domain/kitchen`) dla karty „brak ilości”/„Do potwierdzenia”, „Więcej” przy pozycji szkicu (zmiana ilości), przeglądu pozycji i edycji składników wpisu dziennika („Przelicz z jednostek”). Przyjmuje: sama liczba i „g” = gramy; „ml”, „łyżka”, „łyżeczka”, „szklanka”, „szt.”;
    przelicza `MeasureResolver` (to samo co czat: porcje i gęstość z danych produktu → znane gęstości płynów z listy `LiquidDensity` z „!” → pytanie) i wagę sztuki z produktu (szacunek AI z „!”). Pod polem wynik na żywo („200 ml = 206 g !”). Brak gęstości albo wagi sztuki = „podaj gramy” (żadnych domyślnych 1 g/ml). Placeholder „np. 200 ml, 1 łyżka, 150 g”. Limit 10 000 g. Opcje wyboru produktu: chipy „Mleko 2% · 50 kcal/100 g” (żółty obrys, jeden znacznik „· typowa OFF !”, ★ przy „Moich domyślnych”), lista max ok. 40% wysokości ekranu z przewijaniem wewnątrz.

111. UWAGI PO TEŚCIE NOWEGO INTERFEJSU (2026-11-27): (1) Przycisk „Otwórz Siłę” na ekranie Dziś → „Otwórz trening” (jedyne miejsce, także w starym układzie). (2) „Wpisz inny…” przy pozycji „do wyboru” (nowy interfejs) NIE dodaje już nowego wpisu: otwiera wspólny pasek wyboru produktu (decyzja 55) dla TEJ pozycji;
    wynik rozstrzyga pozycję (`replaceProduct` → `AssignProduct`, liczba pozycji szkicu bez zmian — test z „mleko 200 g”), podpowiedzi na żywo z własnych/startowych/polskiej bazy/internetu (po zgodzie), kolejność wg użycia (`orderByUsage`: Moje domyślne → ostatnio użyte → najczęstsze), ★ przy „Moim domyślnym” (`ProductCatalog.defaultRefFor`, tylko oznaczenie), nic nie jest wybrane po cichu.
    ODSTĘPSTWO od zlecenia: wyniki w pasku są wierszami listy (nazwa, kcal/100 g, źródło, ostrzeżenia), nie chipami. (3) Przegląd przed zapisem: dotknięcie pozycji w „Dodane” rozwija edycję (`ReviewLine`): „Zmień produkt” (ten sam pasek) i pole ilości z jednostkami (`AmountField`, decyzja 110); kcal pozycji i suma przeliczają się od razu; pozycja z niepotwierdzonym odchyleniem (decyzja 108) pokazuje ostrzeżenie zamiast kcal.
    PLAN TRANSZY 2 (nie teraz): suwak gotowości 1–10 ze skokiem 1 zamiast pól liczbowych (plansze Dziś i Check-in). Dyktowanie (pole ilości/wyszukiwanie głosem) — osobna runda.

112. MIGRACJA INTERFEJSU, TRANSZA 2 (start 2026-11-27; KROK 0 w `docs/KROK0_transza2.md`, zaakceptowany z decyzjami): Dziś, Dieta, Produkty, Przepisy, Edycja wpisu, Skaner, Check-in. ZASADY jak w 107 (tylko prezentacja, flaga domyślnie wyłączona, stary układ bez zmian, osobny commit + pełny przebieg testów + telefon po etapie). KOLEJNOŚĆ: 2a → 2c0 (wydzielenie widoku z `NutritionModule` bez zmiany zachowania) → 2c → 2d → 2e1/2e2/2e3 → 2b → 2f → 2g → 2h; stop po 2c0 i po 2c do oceny użytkownika.
    DECYZJE: (1) Check-in: najpierw karta „Poranek” na Dziś; osobny ekran z powiadomienia dopiero w 2g jako TEN SAM komponent; waga w obu miejscach, jedno źródło `weight_log` (decyzja 12). (2) „Zapisz poranek” = jeden przycisk wywołuje istniejące zapisy po kolei (waga, sen, gotowość), bez nowego serwisu i modelu danych; przy niepowodzeniu pokazuje, który zapis się nie udał; HRV osobno.
    (3) Zakładki „Danie” w skanerze NIE ma (pominięta). (4) Edycja wpisu w trzech commitach: 2e1 układ + „Usuń wpis” z cofnięciem 10 s (`DiaryUndo`) + „Razem po zmianach”; 2e2 typ posiłku i godzina; 2e3 „+ Dodaj składnik” przez ten sam pasek wyboru co w Kuchni. (5) Stare moduły Diety (jadłospis AI, „Zdjęcie + opis”) w nowym układzie pod „Więcej”; „Dyktuj” ukryty w nowym układzie (zastępuje go FAB „Dodaj głosem” → Kuchnia); nic nie jest usuwane z kodu.
    (6) Seria na Dziś: tylko seria, którą silnik liczy z istniejących danych, z uczciwą etykietą, bez liczb zastępczych dla treningu/cardio/kroków; przed 2h zgłosić, którą da się pokazać. (7) „Zacznij” trening = przejście do zakładki Trening; FAB kuchenny = otwarcie Kuchni z widocznym „Start” (start sesji i zgoda na mikrofon po stronie użytkownika, decyzja 93).
    (8) Nawigacja po dniach w Diecie (2c): tylko PODGLĄD poprzednich dni; edycja wpisów z przeszłości nie wchodzi bez decyzji użytkownika. (10) Nazwy: „Poranek” (dzienny) i „Tydzień” (Tygodniowa Korekta). Skaner: bez zmiany drogi zapisu (`lookupBarcode`, produkt z OFF = „do potwierdzenia”, decyzja 108). Edycja/Przepisy nie obchodzą jednego potwierdzenia zapisu (107c).
    2a (komponenty wspólne, `ui/newui/Transza2Components.kt`): `ReadinessSlider` (1–10, skok 1, cel 48 dp, „nie wybrano” zamiast domyślnej wartości), `CalorieRingCard` + `MacroBar` (liczby z kodu, brak danych = „—”, nie 0; `ringFraction`, `groupDigits`), `DayNavigator`, `BioFab` (64 dp główny / 52 dp), `ProductCard` + `ProductTag`, `MealTypeChips`. Testy: `Transza2LogicTest`, `Transza2ComponentsTests`.

113. EDYCJA PRZESZŁYCH DNI W DIECIE NIE WCHODZI (decyzja użytkownika 2026-11-27, doprecyzowanie decyzji 112 pkt 8). Nawigacja po dniach (2c) = tylko PODGLĄD poprzednich dni. Uzasadnienie (stan kodu): edycja jest dziś możliwa wyłącznie dla wpisów z bieżącego dnia (Historia jest tylko do odczytu), a z wpisów dziennika liczą się dalej:
    (1) wyniki celów dnia (`goal_result`, `GoalEvaluator`, tolerancje ±15% i „dzień niepełny” < 1000 kcal) i dzienne statusy (`day_status`, `DayStatusRecorder` przelicza ostatnie 60 dni), (2) serie i odznaki (`Streaks`: dzień w celu, kompletne wpisy; zmiana starego dnia mogłaby cofnąć albo przyznać serię wstecz, a tarcza i obniżka o połowę zależą od kolejności wpadek),
    (3) adaptacyjne kalorie (`AdaptiveCalories`: średnie spożycie z ostatnich 14 dni i bilans wagi 7 dni vs poprzednie 7) — zmiana przeszłych wpisów zmieniłaby TDEE i cel kcal, który może się zmieniać najwyżej raz na 7 dni. Zmiana tej decyzji wymaga osobnej zgody i przeglądu tych trzech miejsc.

114. TRANSZA 2, ETAP 2c0+2c (2026-11-27): 2c0 = wydzielenie widoku z `NutritionModule` bez zmiany zachowania (commity `e0737c8`…`bab0417`: `DietaInputs`, `TodayCards`, `TodayLogCard`, `MyDishesCards`, `HistoryCards`, `TodayMeals`; testy charakteryzujące `DietaInputsTest`, `DietaSectionsTests`; zrzut tekstów starego układu na telefonie przed i po identyczny). Uwaga: „Dodaj wpisany posiłek” ZAWSZE wywołuje AI (`analyzeMealTextWithAiOrFallback`), nie ma ścieżki ręcznej.
    2c (nowy interfejs, `ui/newui/NewDietaScreen`, `domain/nutrition/MealGroups`): plansza „Dieta: dziennik” — nagłówek z nawigacją ‹ Dziś › (poprzednie dni WYŁĄCZNIE podgląd, do 60 dni wstecz, `DIETA_PREVIEW_DAYS`; decyzja 113; przeszły dzień z notatką „Podgląd … bez edycji”, poniżej 1000 kcal „dzień niepełny”, bez celu), karta podsumowania, wpisy pogrupowane po posiłkach
    (śniadanie/obiad/kolacja zawsze, „jeszcze pusto”; przekąska i „Bez typu posiłku” tylko gdy są wpisy; sumy kcal wpisów, bez nowych obliczeń). Dzisiejsze wpisy to ta sama karta co w starym układzie (`TodayLogCard`: potwierdzenie, edycja, usunięcie z cofnięciem). FAB-y: „Dodaj głosem” → Kuchnia, „Skan kodu” i „Szukaj produktu” → Produkty (niczego nie zapisują; skaner uruchamia się dopiero w Produktach).
    Pod „Więcej”: waga dziś, cel „dlaczego”, cel na dziś + mikro, jadłospis AI, zdjęcie + opis, wpisywanie posiłku (bez przycisku „Dyktuj” — `MealInputBlock(showDictation = false)`), Historia (podsumowanie tygodnia i karty dni, tylko podgląd). „Moje Dania” są w Produkty i dania. Nic nie usunięto z kodu; stary układ (flaga wyłączona) bez zmian.

115. POPRAWKA 2c PO TEŚCIE NA TELEFONIE (2026-11-27): nowy ekran Dieta ma `imePadding`, FAB-y ukryte przy otwartej klawiaturze (`DietaFabs.visible`), odstęp na dole listy 260 dp (`DIETA_BOTTOM_SPACE`; wcześniej FAB zasłaniał „Usuń wpis”). „Skan kodu” → trasa `products:scan` (Produkty z uruchomionym skanerem przez tę samą bramkę zgody na aparat), „Szukaj produktu” → `products:search` (aktywne pole wyszukiwania); kanał `ProductsRequests` konsumuje `ProductsScreen`. Droga zapisu i logika skanera bez zmian.

116. TRANSZA 2, ETAP 2d (2026-11-27): Produkty i dania + Moje przepisy w nowym interfejsie (tylko z flagą; stary układ bez zmian). 2d0 (`bbf535e`): widok listy ekranu Produkty wydzielony do `ProductsListView` (stan i zdarzenia z `ProductsScreen`, testy `ProductsListViewTests`; zrzut tekstów starego układu na telefonie przed i po).
    Nowe widoki (`ui/newui/NewProductsViews.kt`, `NewDishViews.kt`): `NewProductsListView` (szukajka, EAN, własne produkty z podglądem 5 + „Pokaż wszystkie”, wyniki bazy PL i internetu, narzędzia pod „Więcej”), `NewProductsAll`, `NewDishesList`/`NewDishCardView`, `NewRecipesList`/`NewRecipeCardView`, `BioSegmentedTabs` (Produkty | Moje dania | Moje przepisy).
    Karty: znacznik źródła i „na 100 g” z danych (`domain/products/ProductCardModel`: źródło, „do potwierdzenia !”, ostrzeżenie jakości OFF [czerwone: niespójne/Atwater], mikro z szacunku AI, waga sztuki z szacunku AI; bez nowych obliczeń). Stan listy przepisów: „N składników do sprawdzenia / Przejrzyj składniki” (`domain/dishes/RecipeReview`: aktywny składnik bez produktu albo z gramaturą z szacunku „!”; przycisk otwiera ten sam formularz co „Edytuj”).
    FAB-y w prawej dolnej strefie (`FabColumn`; ukryte przy otwartej klawiaturze, `imePadding`, odstęp 200/260 dp pod listą): Produkty — „Skanuj kod”, „Dodaj własny”; Moje dania — „Nowe danie”; Moje przepisy — „Importuj przepis” (z linku), „Z tekstu”, „Nowy przepis”. Droga zapisu i logika skanera/importu bez zmian (te same metody `ProductsViewModel`, te same dialogi).
    ZOSTAJE NA PÓŹNIEJ: „Przepis: przegląd składników” (`RecipeFormScreen`, tryb ścisły `StrictIngredientMatcher`) i dialogi (`MadeDialog`, `AddPortionDialog`, wklejanie/link) — nowy układ planszy wymagałby przebudowy formularza; bez zmian w tym etapie.

117. TRANSZA 2, ETAP 2d (poprawka) I 2e1 (2026-11-27): (1) Szacunek AI mikro na karcie produktu tylko raz — jako znacznik („mikro: N z szacunku AI !”); notka mikro nie powtarza go (`ProductCardModel.microNote`). Test.
    „Przepis: przegląd składników” (`RecipeFormScreen`, tryb ścisły) zostaje w starym układzie poza transzą 2; później wyłącznie prezentacja, z testami charakteryzującymi.
    (2) 2e1 — Edycja wpisu, TYLKO układ planszy „Dziennik: edycja wpisu” na dzisiejszych funkcjach (tylko z flagą; stary układ `LogIngredientsDialog` bez zmian): `NewLogEditScreen` (ui/newui) w `LogIngredientsDialog`: nagłówek (nazwa, „typ posiłku · godzina · dziś” — tylko odczyt, `LogEditHeader`),
    karta na składnik z polem ilości z jednostkami (`AmountInput` przez `LogEditInputs`: g, ml, łyżka, szklanka, szt.; wynik w gramach z „!” przy założeniu; brak gęstości/wagi sztuki = prośba o gramy), „Zmień produkt” (ten sam `ProductPickerBar` co w Kuchni), „Usuń składnik” (ostatniego nie wolno),
    „Razem po zmianach” (`LogEditService.preview` = TEN SAM silnik dań co zapis, bez zapisu; `build` wspólne dla `save` i `preview`), przyciski „Zapisz” (nieaktywny przy niepoprawnym polu), „Anuluj” i „Usuń wpis” z potwierdzeniem (`DiaryUndo.delete`, potem „Cofnij” przez 8 s na ekranie Dieta).
    Edycja tylko wpisów z dzisiaj (decyzja 113). Pasek akcji: przy klawiaturze zwinięty do jednej linii („Razem” + „Zapisz”), podczas wyboru produktu schowany; `imePadding` na całym ekranie. NIE wchodzi: typ posiłku i godzina (2e2), „+ Dodaj składnik” (2e3).
    Uwaga na 2e2: godzina tylko w obrębie tego samego dnia (`dayKey` bez zmian).
    Poprawka po teście na vivo: okno `Dialog` ma na tym telefonie przesunięte marginesy (dół okna poza ekranem, pasek akcji ucięty, przy klawiaturze „Zapisz” zasłonięty) — `decorFitsSystemWindows = false` nie pomogło. Dlatego NOWY układ edycji wpisu jest renderowany WPROST w ekranie Dieta (zamiast listy, w marginesach Scaffolda; `LogIngredientsDialog(newUi = true)` bez `Dialog`, `BackHandler` zamiast zamknięcia okna), a stary układ nadal używa `Dialog` (`body` wspólne).
    ZASADA PROCESOWA (użytkownik, 2026-11-27): zgodę na KAŻDY zapis do dziennika (także wpis testowy) proszę OSOBNĄ wiadomością z konkretnym planem i czekam na wyraźne „zgoda”; potwierdzenie instalacji („zainstalowane”) nie jest zgodą.

118. TRANSZA 2, ETAP 2e2 (2026-11-27): zmiana TYPU POSIŁKU i GODZINY wpisu w nowym układzie edycji (tylko z flagą; stary układ bez zmian). Logika w `domain/nutrition/LogMeta` (czysta, java.time) + `LogEditService.saveEdit` (jeden zapis: składniki [opcjonalnie] + typ/godzina; błąd części = nic nie zapisane).
    Reguły: edytowalne tylko wpisy z DZISIAJ (decyzja 113; po północy wpis z poprzedniego dnia = odrzucony, także sama zmiana typu); godzina w obrębie TEGO SAMEGO dnia (`dayKey` bez zmian), nie późniejsza niż teraz (ta sama minuta dozwolona), sekundy nowej godziny = 0, niezmieniona godzina zachowuje dokładny znacznik czasu;
    godzina z luki zmiany czasu (np. 02:30 przy przejściu na czas letni) odrzucana, nie przesuwana; typ: 4 typy albo „bez typu” (null; ustawienie i czyszczenie dozwolone), nieznany typ odrzucony. Zmieniają się WYŁĄCZNIE pola `mealType` i `timestampMs` — kcal/makro/mikro, opis, składniki, sumy dnia, status „dzień niepełny” i serie bez zmian (test: wpis po zmianie = kopia sprzed zmiany z podmienionymi polami).
    Skutek widoczny: wpis przechodzi do innej grupy posiłku w Diecie (`MealGroups`), kolejność w grupie wg godziny. UI: karta „Posiłek” (chipy typu + „Bez typu”, pole „Godzina (gg:mm)” z komunikatem błędu na żywo, „Zapisz” nieaktywny przy błędzie); „Zapisz” bez zmian = „Bez zmian.”; sama zmiana typu/godziny nie przelicza składników.
    Poprawka układu po teście na vivo (klawiatura przy polu godziny): pasek akcji w `NewLogEditScreen` leży POD listą (Column, nie nakładka), żeby pole w fokusie było zawsze nad paskiem; Scaffold w nowym układzie `consumeWindowInsets(innerPadding)` — IME nie dolicza drugi raz wysokości dolnej nawigacji (wcześniej przerwa nad klawiaturą).
    ZNANE OGRANICZENIE (zapisane na polecenie użytkownika): wpisy BEZ składników (ręczne, szacunki AI, sprzed v35) nie mają edycji typu posiłku i godziny w nowym układzie — ekran edycji otwiera się tylko dla wpisów ze składnikami (przycisk „Składniki”).

119. TRANSZA 2, ETAP 2e3 (2026-11-27): „+ Dodaj składnik” w edycji istniejącego wpisu (nowy układ; stary bez zmian). Logika w `domain/nutrition/LogAdd` (czysta) + `LogEditService.saveEdit` (ten sam atomowy zapis co zmiana gramatury, typu i godziny): nowy składnik to JEDNA pozycja listy składników wpisu; kcal/makro/mikro liczy WYŁĄCZNIE silnik dań (`DishCalc` + `PortionCalc`, podgląd „Razem po zmianach” z `preview`),
    „dzień niepełny” wynika z nowych sum dnia istniejącym mechanizmem (`DayStatusRecorder`/`HistoryView.isComplete`, nic nowego). Przepływ: „+ Dodaj składnik” → wspólny pasek wyboru produktu (`ProductPickerBar`, jak w Kuchni; wybór wyłącznie przez dotknięcie wyniku — nic nie jest wybierane po cichu; „do wyboru” = brak rozstrzygnięcia, więc brak szkicu) →
    szkic „Nowy składnik” (produkt + pole ilości z jednostkami `AmountInput` z danymi WYBRANEGO produktu: gęstość, waga sztuki; brak danych = prośba o gramy, nigdy 1 g/ml) → „Dodaj do wpisu” aktywne dopiero przy poprawnej ilości; „Zapisz” wpisu zablokowany do dodania albo anulowania szkicu.
    Składniki o dużym wpływie na kalorie (olej, oliwa, masło, ser, mąka, cukier — ta sama reguła co „Moje domyślne”, `CorrectionRisk.highImpact`, sprawdzana po nazwie i marce produktu) wymagają osobnego potwierdzenia przed utworzeniem szkicu („Dodać …? To składnik o dużym wpływie na kalorie”). INTERPRETACJA: „dodatkowe potwierdzenie jak dotąd” = ta sama klasa składników co przy „Moich domyślnych”; w edycji wpisu nic nie zapisuje się jako domyślne.
    `saveEdit` ze zmianą składników: tylko wpisy z DZISIAJ (`LogMeta.isToday`: wpis z przeszłego albo przyszłego dnia = odrzucony z komunikatem, bez zapisu), najwyżej `LogAdd.MAX_INGREDIENTS` = 30 składników, gramatura (0, ujemna, NaN, > 5000 g) i nieznany produkt odrzucane (jak dotąd). Dodanie składnika NIE zapisuje zdarzenia w dzienniku poprawek (to nie jest poprawa rozpoznania).

120. TRANSZA 2, ETAP 2b (2026-11-27): „Dziś” w nowym interfejsie (tylko z flagą; stary układ bez zmian — zrzut tekstów przed i po). `NewTodayScreen` (ui/newui), wpięty w `TodayModule` gałęzią przed starą listą: pierścień kcal + paski makro (`CalorieRingCard`; cel z `DailyTargets`, spożycie z dziennika `observeNutritionForDay`; BRAK WPISÓW = „—”, nie 0 — `MacroBar.value` jest `Int?`),
    karta „Poranek” (waga, sen, `ReadinessSlider` 1–10 z „nie wybrano” zamiast domyślnej, decyzja dnia z istniejącego `DayDecider`), istniejąca karta HRV (`MorningHrvCard`), karta treningu („Zacznij” = PRZEJŚCIE do zakładki Trening przez `navigateTo("strength")`, nie start sesji; bez planu „Otwórz trening”), FAB „Dodaj głosem” → Kuchnia (start sesji i zgoda na mikrofon po stronie użytkownika, decyzja 93). H9Card i przypomnienia pod „Więcej”;
    chipy kroków/H9 i ikona ustawień są w górnym pasku nowego układu (107d). Bez serii i odznak (2h). „ZAPISZ PORANEK” (`domain/readiness/MorningSaver`): jeden przycisk wywołuje ISTNIEJĄCE zapisy po kolei — waga (`ProfileRepository.recordWeight` → `weight_log`, decyzja 12), sen i gotowość (dwa osobne wywołania `ReadinessRepository.recordSubjective`; pominięte pole zachowuje wartość) — bez nowego serwisu i modelu danych.
    Najpierw walidacja WSZYSTKICH wypełnionych pól (jedno niepoprawne = nic nie jest zapisywane, komunikat z nazwą pola); puste pole = krok pominięty (nic nie zgadujemy); wszystkie puste = „Wpisz wagę albo sen, albo wybierz gotowość”. Zapisy w kolejności waga → sen → gotowość; porażka kroku nie przerywa następnych (niezależne zapisy), wynik pokazuje „Zapisano: … NIE zapisano: waga (powód)”; wyjątek kroku = ten krok niezapisany z powodem. Testy: `MorningSaverTest` (kolejność, pominięcia, walidacja bez zapisów, granice 40–250 kg / 0–16 h / 1–10, częściowe niepowodzenie, wyjątek), `NewTodayTests`.
    OGRANICZENIE TESTOWE (użytkownik): wagi NIE zapisujemy na telefonie w testach (wpisu wagi nie da się usunąć z aplikacji, wpływa na kalorie adaptacyjne) — zapis wagi testowany tylko jednostkowo; użytkownik sprawdzi go sam.

121. POPRAWKI PO 2b (2026-11-27): (1) FAB „Dodaj głosem” na Dziś i w Diecie (nowy układ) otwiera NOWĄ rozmowę w Kuchni z widocznym panelem trybu kuchennego i „Start”: trasa `kitchen:new` (`Routes.KITCHEN_NEW`, mapowana na Kuchnię), `KitchenEntry.openNew` zakłada pustą rozmowę i zgłasza jej otwarcie przez `kitchenOpenRequest` (ten sam mechanizm co „Otwórz w Kuchni”); pusta znika po wyjściu (`purgeEmptyKitchenConversations`). Start sesji i zgoda na mikrofon po stronie użytkownika (decyzja 93). Testy: `KitchenEntryTest`, `RoutesTest`.
    (2) Liczby dziesiętne w nowym interfejsie z PRZECINKIEM: `domain/format/PolishNumbers` (`dec1` „78,0”, `trimmed`, `kg` „78,0 kg”, `commaDecimals` — zamienia „0.6” na „0,6”, daty „14.11.2026” i numery „1.2.3” zostają); `LogEditInputs.fmt` (pole ilości w edycji wpisu) i waga na Dziś używają przecinka; karty współdzielone ze starym układem (`WeightTodayCard`, `TargetsTodayCard`, `TodayLogCard`: waga, cel, „Zn:0,6mg”) przepuszczają gotowe teksty przez `dec()` TYLKO z flagą (`LocalDecimalComma` w `BioThemeSwitch`) — stary układ bez zmian (kropka). Test źródeł `PolishNumbersTest` pilnuje, że `ui/newui`, `domain/format`, `ProductCardModel` i `LogEditInputs` nie używają `Locale.US` ani `%.Nf` bez polskiej lokalizacji. UWAGA: asercja `LogEditInputsTest` dla 12,5 zmieniona z „12.5” na „12,5” na polecenie użytkownika.

122. TRANSZA 2, ETAP 2f1–2f3: SKANER I „DODAJ DO DZIENNIKA” (2026-11-27). ZMIANA wcześniejszej zasady „bez zapisu ze skanera” (KROK 0 2f): ze skanera i wyszukiwania WOLNO zapisać wpis do dziennika, ale tylko przyciskiem „Dodaj do dziennika”; skan sam niczego w dzienniku nie zapisuje (produkt z OFF/bazy PL trafia do „Moich produktów” jako „do potwierdzenia”, jak dotąd, `lookupBarcode` bez zmian).
    2f1: plansza „Skaner etykiet” (nowy interfejs, `NewScannerScreen`; wejście z FAB „Skan kodu” w Diecie i „Skanuj” w Produktach): zakładki Kod kreskowy | Etykieta, okno kamery nad kartą wyniku, jedna bramka zgody na aparat (prosi po kliknięciu; odmowa = komunikat + EAN ręcznie), karta wyniku (kcal/B/T/W, „OFF !”, ostrzeżenie decyzji 108 tą samą funkcją `TypicalDeviation`, „Potwierdzone z opakowaniem”, `AmountInput`, chip „1 porcja (… g)”), „Użyj w Kuchni” (poza rozmową: nowa rozmowa z produktem w szkicu, `KitchenEntry.openNewWithProduct`; w rozmowie Kuchni „Dodaj do szkicu” jak dotąd), nieznany/niekompletny kod → zakładka „Etykieta” z kodem; górne zakładki Diety i Produktów ukryte przy otwartej planszy (`ScannerChrome`).
    2f3 (ścieżka zapisu, decyzje użytkownika 1–7): „Szukaj produktu” (FAB) = ta sama plansza z polem wyszukiwania nad kartą (wspólny pasek wyboru produktu, bez kamery i bez prośby o zgodę). „Dodaj do dziennika” = JEDNA droga zapisu silnika dań: jednoskładnikowe danie bez zapisywania dania (`DishService.logProductGrams` → `logDraft`; produkt porcjowy → `logProductPortions`), czas wpisu = teraz (tylko dziś, decyzja 113), wpis z `ingredientsJson` (edycja 2e).
    Typ posiłku: `MealType` BEZ zaznaczenia, przycisk nieaktywny z powodem (kolejność: „Najpierw potwierdź z opakowaniem” → „Podaj ilość”/„Popraw ilość” → „Wybierz posiłek”; `ScannerDiary.decide`). Odchylenie 108 = BLOKADA do „Potwierdzone z opakowaniem” (także w serwisie: `logProductGrams` odrzuca); niepotwierdzony OFF bez odchylenia dozwolony, wpis ma „!” (`estimateConfirmed=false`).
    Podgląd kcal/B/T/W z `DishService.previewProduct` (ten sam `DishCalc` co zapis), „!” przy produkcie do potwierdzenia. Produkt porcjowy: „Liczba porcji” z krokiem 0,5 (max 20), przełączenie na gramy tylko z wagą porcji. Po zapisie karta „Dodano do dziennika: … (N kcal)” + neutralne „Dziś razem: N kcal” (BEZ zdań o brakującym/nadmiarowym jedzeniu) i „Cofnij” przez 8 s (`DiaryUndo.WINDOW_MS`, `DishService.undoLog`, wygląd jak „Cofnij” w Diecie).
    Pola ilości i wpisy z przecinkiem. Zakładka „Etykieta” w nowym układzie (2f2) — po ocenie użytkownika. Testy: `ScannerDiaryTest` (JVM: decyzja, zapis, blokada 108, porcje, cofnięcie, granice), `NewScannerTests` (Compose). Zapis do dziennika na telefonie w testach tylko po osobnej zgodzie z planem (zasada procesowa z 117).

123. TRANSZA 2, ETAP 2f2: ZAKŁADKA „ETYKIETA” W PLANSZY SKANERA (2026-11-27; tylko prezentacja). 2f2-0: widok sesji zdjęć wydzielony z `LabelPhotosScreen` do `LabelPhotosView` + `LabelViewActions` (stary układ bez zmian, testy charakteryzujące `LabelPhotosViewTests`, zrzut tekstów ekranu „Dodaj ze zdjęć” na telefonie przed i po identyczny). 2f2: `NewLabelPhotosView` (nowy układ, ta sama logika i te same teksty): lista przewijana, pasek z „Liczby sprawdzone z opakowaniem” + „Zapisz produkt” + „Anuluj” PRZYPIĘTY pod listą (nie zasłania pól), komunikat „Zdjęcia nie są zapisywane” zostaje.
    OCR (ML Kit lokalnie), AI tylko po kliknięciu, zapis `ProductRepository.save` jako `LABEL_PHOTO` i warunek potwierdzenia z opakowaniem bez zmian; zgoda na aparat przez tę samą bramkę `rememberPermissionGate(Perms.camera())`; kod z nieznanego EAN przenosi się do pola „Kod kreskowy” (2f1). Po zapisie produktu z etykiety plansza pokazuje go na karcie wyniku (produkt jest w „Moich produktach”), a do dziennika trafia WYŁĄCZNIE przyciskiem „Dodaj do dziennika” z 2f3. Komunikat po cofnięciu: „Cofnięto: <opis wpisu>” (bez zagnieżdżenia tekstu karty).

124. ETYKIETA — WIARYGODNOŚĆ ODCZYTU, PROMPT, JEDEN PRZYCISK AI; FAB NA DZIŚ (2026-11-27; po teście użytkownika: „w tym nasycone” 530 przy tłuszczu 76,3 g = zgubiony przecinek). (1) `LabelPlausibility` (`domain/products`, czysta funkcja): wartości NA 100 g — nasycone ≤ tłuszcz, cukry ≤ węglowodany, każda wartość w gramach ≤ 100 g, białko + tłuszcz + węglowodany (+ błonnik, jeśli podany) ≤ 100 g (luz 2 g na zaokrąglenia etykiet), sól z sodu (× 2,5) ≤ 100 g; dla produktu liczonego w porcjach tylko relacje (nasycone ≤ tłuszcz, cukry ≤ węglowodany).
    Naruszenie: czerwony komunikat przy polu („niemożliwa wartość: nasycone 530 g > tłuszcz 76,3 g — sprawdź przecinek”), „Zapisz produkt” zablokowany (nowy układ: przycisk nieaktywny + linia powodu; `LabelEdit.build` odrzuca także w starym układzie), PODPOWIEDŹ jako przycisk „Czy chodziło o 53,0?” (÷10, potem ÷100, tylko gdy spełnia ograniczenia) — stuknięcie wpisuje wartość i cofa „sprawdzone z opakowaniem”; NIGDY poprawka automatyczna. OCR i AI bez zmian.
    (2) Prompty odczytu etykiety (`labelPhotoPrompt`, `labelMultiPhotoPrompt`): separatory dziesiętne dokładnie jak na zdjęciu, bez pomijania przecinków i kropek, liczby zwracane jako TEKST z separatorem; parser (`AiNumber`) rozumie tekst z przecinkiem/kropką/tysiącami i zwykłe liczby JSON. (3) Jeden przycisk „Wyślij do AI” (oba układy) z linią „Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)” (`AiSendPlan`): gdy lokalnie nie złożono wierszy tabeli (`aiAllSuggested`) — WSZYSTKIE zdjęcia w jednym zapytaniu (`runAiAll`, prompt wieloobrazowy, sekcje nazw i wartości, parowanie po kolejności w kodzie); w przeciwnym razie tylko zdjęcia niekompletne (`runAi`: osobne zapytanie na zdjęcie, prompt pojedynczy, wynik per zdjęcie). Zgoda w oknie i informacja, że dostawca widzi całe zdjęcie, zostają.
    (4) Ekran Dziś w nowym układzie: BEZ FAB „Dodaj głosem” (Kuchnia jest w dolnym pasku, FAB zasłaniał suwak gotowości); FAB „Dodaj głosem” zostaje w Diecie. Poprzednie zachowanie (decyzja 121): FAB otwierał NOWĄ rozmowę w Kuchni (`kitchen:new`) z widocznym panelem trybu kuchennego i „Start”; nie startował sesji ani mikrofonu.

125. ETYKIETA — KOLUMNY, ML, KONTROLA KRZYŻOWA (2026-11-27; test użytkownika: majonez Winiary, tabela „W 100 ml” + „W 1 porcji (15 ml)”, nasycone odczytane jako 53 zamiast 5,3, „zgodne zdjęcia: 3”, nierozpoznane nagłówki). (1) `LabelTable`: nagłówki z jednostką („W 100 ml/g”, „na 100 ml”, „W 1 porcji (15 ml)”, „1 porcja (15 ml)”, „porcja 15 ml”, „per serving”), typowe pomyłki OCR w nagłówkach (l00, 1OO, mi), `LabelReading.per100Unit` (g/ml), `portionSize` + `portionSizeUnit`; gdy brak nagłówków (albo jest tylko „porcja”), a wiersz energii ma DWIE wartości w kcal (większa, mniejsza) — przyjęte dwie kolumny [na 100, na porcję], oznaczone jako przyjęte (pewność niska, ostrzeżenie).
    Wcześniej „100 ml” było po cichu traktowane jak „100 g”. (2) Etykieta na 100 ml: wymagane pole „Gęstość (g/ml)” wpisane przez użytkownika (zakres 0,2–3; BEZ wartości domyślnej i bez 1 g/ml); podpowiedź z `LiquidDensity` tylko jako chip do zatwierdzenia stuknięciem; przeliczenie na żywo („704 kcal/100 ml = 765 kcal/100 g przy gęstości 0,92 g/ml”); „Zapisz produkt” zablokowany do podania gęstości (także `LabelEdit.build`); produkt zapisuje się na 100 g (wartość ÷ gęstość) z `densityGPerMl`. Stary układ ma tylko pole gęstości.
    (3) `LabelCrossCheck`: wartość „na 100” vs wartość w porcji × (100 / wielkość porcji); tolerancja z PRECYZJI obu wartości (miejsca po przecinku) + luz względny 5% (np. 704 kcal vs 105 kcal/15 ml = 700); rozbieżność = czerwone ostrzeżenie przy polu („niezgodne z kolumną porcji: nasycone 53 vs 0,8 g w porcji 15 ml = ok. 5,3 na 100 ml — sprawdź przecinek”), chip „Czy chodziło o 5,3?” (÷10/÷100/×10 tylko gdy mieści się w tolerancji; nigdy automatycznie), blokada zapisu; jednostka porcji różna od podstawy (g vs ml) wymaga gęstości, inaczej pole jest niezweryfikowane.
    (4) Przy polu: „zgodne z kolumną porcji (sprawdzone)” albo „niezweryfikowane (brak kolumny porcji) — zgodność zdjęć nie dowodzi poprawności”; niezgodne = czerwony komunikat. (5) Odczyt z innego źródła (AI) różniący się od lokalnego tylko przesunięciem przecinka NIE zastępuje lokalnego, ale daje podpowiedź „Czy chodziło o 5,3? (inny odczyt)” (`MergedLabel.altReadings`). (7) Stuknięcie „Dieta” w dolnym pasku ZAWSZE otwiera Dziennik (`RouteState.selectTab`); pamięć podekranów w innych zakładkach bez zmian (do decyzji użytkownika).
    DO DECYZJI (nie wdrożone): (a) przyczyna gubienia przecinka w OCR — wnioski z kodu (bez zdjęcia): dekodowanie pełnej rozdzielczości do ok. 2048–4080 px, ML Kit bez przetwarzania wstępnego; przecinek w drobnym druku ma kilka pikseli — propozycja: drugie przejście OCR po kafelkach tabeli w powiększeniu 2× i porównanie liczb (rozbieżność = tylko podpowiedź), wskazówka „zrób zdjęcie samej tabeli z bliska”; (b) tymczasowy podgląd fragmentu zdjęcia obok pola (tylko w pamięci, bez zapisu).

126. ETYKIETA — DRUGIE PRZEJŚCIE OCR PO KAFELKACH 2× (2026-11-27, decyzja użytkownika; punkt 6 „podgląd fragmentu zdjęcia” NIE wdrożony, czeka na decyzję). `TileOcr` (`domain/products`): region tabeli = linie z cyframi z pierwszego przejścia (+3% marginesu), dzielony na kafelki ≤ 1800 px z zakładką 15% (max 6), każdy kafelek powiększany 2× i czytany osobno (`LabelOcrEngine.recognizeTiles`, ML Kit lokalnie, bitmapy tylko w pamięci i zwalniane od razu), współrzędne wracają do zdjęcia, duplikaty z zakładek usuwane (`dedupe`).
    Wynik NIGDY nie zastępuje pierwszego odczytu: `TileOcr.compare` zwraca podpowiedź tylko gdy kafelek daje MNIEJSZĄ wartość będącą pierwszym odczytem ÷10 albo ÷100 (zgubiony przecinek) → `PhotoState.tileAlts` → `MergedLabel.altReadings` → chip „Czy chodziło o 5,3? (inny odczyt)”. Drugie przejście startuje po pierwszym odczycie (nie wstrzymuje ekranu); błąd, brak czytnika albo brak pozycji linii = bez podpowiedzi. Czasy (`firstPassMs`, `tileMs`) w stanie sesji i w logcat (`BioTime`, debug); pomiar w buildzie debug: `LabelOcrBenchReceiver` (`adb shell am broadcast -a com.bioos.debug.LABEL_OCR_BENCH … --es file bench.jpg`).

127. ODŁOŻONE (zapis decyzji użytkownika 2026-11-27, NIE robić bez polecenia). (A) STABILIZACJA ODCZYTU ETYKIET: diagnoza OCR i przypisania kolumn; zestaw kontrolny etykiet POZA repo (`C:\Gry\BioOS-eval\etykiety\`) z macierzą scenariuszy: na 100 g; na 100 ml; obie kolumny; tylko porcja; kJ + kcal; „<0,1” / „0” / „ślad”; sód zamiast soli; angielski; pod kątem/zakrzywione; odblask; dwa zdjęcia; kropka zamiast przecinka; cienka czcionka; brak nagłówków. Dalej: ręczne wpisywanie jako pełnoprawna ścieżka, odczyt przez AI jako pierwszy wybór (opcja), ZASADA: zmiana w tym przepływie tylko z przypadkiem regresji z prawdziwego zdjęcia.
    Ustalenia z testu (majonez): OCR odczytał tylko „nasycone” = 53, kolumny przypisane jako „na porcję” (→ `portionMode`, brak kandydatów), brak wysyłki do AI (przycisk znikał; naprawione w decyzji 128). (B) PODPIS RELEASE: keystore `C:\Gry\BioOS-klucze\bioos-release.jks` (alias `bioos`), hasła w `local.properties` poza repo, OBOWIĄZKOWA kopia klucza, migracja debug → release przez eksport/import kopii (instalacja release nad debug wymaga odinstalowania = utrata danych), `applicationIdSuffix` dla debug, R8 osobno. Dziś wariant release jest niepodpisany (brak konfiguracji podpisu).

128. „WYŚLIJ DO AI” W ZAKŁADCE ETYKIETA — NAPRAWA (2026-11-27). Przyczyna zniknięcia przycisku (zrekonstruowana testem `AiSendRegressionTest`): przy jednym zdjęciu, gdy OCR odczytał tylko część pól w kolumnie „na porcję”, `SessionState` miał `merged.portionMode = true` (brak kolumny „na 100” i wagi porcji), `aiCandidates` puste (kandydaci tylko gdy `!portionMode` i brakuje pola wymaganego) i `aiAllSuggested = false` (wymaga ≥ 2 zdjęć) → `AiSendPlan.of` = None → karta z przyciskiem nie była pokazywana.
    Reguła po naprawie: przycisk „Wyślij do AI” jest dostępny ZAWSZE, gdy jest ≥ 1 zdjęcie (i nie trwa odczyt); zakres: `AllInOne` (lokalnie nie złożono wierszy), `Incomplete` (są niekompletne zdjęcia, osobne zapytanie na zdjęcie), w pozostałych przypadkach `All` (wszystkie w jednym zapytaniu); przy niekompletnym odczycie (brak pola wymaganego) przycisk wyróżniony. `AiGate`: nieaktywny z powodem w jednej linii — „Dodaj klucz w Ustawieniach”, „Dodaj model AI w Ustawieniach”, „Brak internetu”; zgoda jest w oknie po kliknięciu („dostawca zobaczy całe zdjęcie”), błąd dostawcy = komunikat i ponowienie. Linia „Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)” zostaje.

129. TRANSZA 2, ETAP 2g1: „DZIŚ: CHECK-IN PORANNY” (2026-11-27; KROK 0 w `docs/KROK0_2g.md`, zaakceptowany; tylko ekran + trasa + wejścia, BEZ powiadomienia — to 2g2 po ocenie 2g1: opcjonalne, domyślnie WYŁĄCZONE, godzina w Ustawieniach [podpowiedź 06:30], AlarmManager + WorkManager, dedup po dniu, treść neutralna „Poranek — 1 minuta”, `VISIBILITY_SECRET`, zgoda na powiadomienia w kontekście). Trasa `today:checkin` (`AppRoute.MORNING`, zakładka Dziś, poza przełącznikiem podekranów jak Ustawienia; wstecz = Dziś; przy wyłączonej fladze pokazuje zwykłe Dziś).
    `NewMorningScreen`: TEN SAM komponent `NewMorningCard` pełnoekranowo (waga, sen, suwak 1–10 bez wartości domyślnej, decyzja dnia), poranny HRV jako „opcjonalne, wymaga paska H9” (istniejąca karta HRV + karta H9 poniżej; rozłączony pas = „Start pomiaru” nieaktywny z powodem; `HrvProtocolParams` bez zmian), pasek akcji przypięty pod listą: „Pomiń dziś” (TYLKO zamyka, bez zapisu stanu) albo „Gotowe” po zapisie. „Zapisz poranek” = ISTNIEJĄCE zapisy po kolei (`MorningSaver`: waga → `weight_log`, sen, gotowość → `morning_readiness`), bez nowego serwisu i modelu danych; po pełnym sukcesie ekran ZOSTAJE z „Zapisano: …” i decyzją dnia; zapis częściowy: „Zapisano: … NIE zapisano: … (powód)”, pola zostają.
    Drugi check-in tego samego dnia dozwolony: wartości z dziś w polach (waga z dzisiejszego wpisu), przycisk „Zaktualizuj poranek”, waga NADPISUJE dzisiejszy wpis. Karta „Poranek” na Dziś zostaje inline; gdy dziś coś zapisano (`MorningStatus`: waga, sen albo gotowość z dzisiejszego dnia), zwija się do „Poranek zapisany ✓ · waga, sen” + „Zmień” (otwiera pełny ekran; bez osobnego przycisku „Otwórz check-in”). Wspólny szkic pól (`MorningDraft` w `BioOsApp`) — wpisane, a niezapisane wartości nie giną przy przejściu między kartą a ekranem.
    DZIEŃ ZAPISU wyznacza MOMENT ZAPISU (repozytoria: `clock()` przy zapisie), nie otwarty ekran: zapis tuż przed północą trafia na stary dzień, tuż po — na nowy (test `MorningStatusTest` z zegarem); `rememberDayKey` odświeża „dziś” o północy (karta wraca do formy rozwiniętej, pola od nowa). Test trasy `RoutesTest`: wyjątek „poza przełącznikiem” dotyczy teraz Ustawień i `MORNING` (jedyna zmiana istniejącej asercji — niezmiennik „trasa jest na liście zakładki”).

130. TRANSZA 2, ETAP 2g2: PRZYPOMNIENIE PORANNE (2026-11-27; po 2g1; decyzje użytkownika z KROK 0 2g). Ustawienia → „Przypomnienie poranne” (tylko nowy interfejs; `MorningReminderSection`): przełącznik DOMYŚLNIE WYŁĄCZONY, godzina (podpowiedź 06:30, `TimePickerDialog`), „około” godziny — alarm okienkowy `AlarmManager.setWindow` (±15 min), BEZ alarmów dokładnych i bez nowych uprawnień — plus zapas WorkManager do tego samego terminu, dedup po dniu (`MorningReminderPlanner.decide`, `lastNotifiedDay`).
    Włączenie prosi o zgodę na powiadomienia w kontekście (`rememberPermissionGate`, Android 13+): odmowa = komunikat i przełącznik zostaje wyłączony (droga ręczna: karta Poranek na Dziś). Treść NEUTRALNA „Poranek — 1 minuta” (tytuł bez treści), `VISIBILITY_SECRET`, kanał `morning_reminder` IMPORTANCE_DEFAULT bez wibracji i dźwięku. Przy odpaleniu: dzisiejszy poranek zapisany (waga LUB sen LUB gotowość, `MorningStatus` z bazy czytanej wprost — proces może być uruchomiony w zimno) = BEZ przypomnienia.
    Stuknięcie otwiera trasę `today:checkin` także gdy poranek NIE jest zapisany (pełny ekran bez zwiniętej karty): intent `MainActivity` z dodatkiem `EXTRA_ROUTE`, NEW_TASK + CLEAR_TOP (singleTask) → `onNewIntent` (aplikacja w tle) i `onCreate` (aplikacja zabita) → `RouteIntent.consume` (odczyt jednorazowy) → `BioOsApp.pendingRoute` → nawigacja po wczytaniu profilu; przy wyłączonej fladze trasa pokazuje zwykłe Dziś.
    Odtwarzanie alarmu po restarcie, aktualizacji aplikacji, zmianie czasu i strefy (`ReminderBootReceiver` → `MorningReminder.rescheduleIfEnabled`); wyłączenie przełącznika anuluje alarm i zadanie zapasowe. Przy przełączniku krótka podpowiedź o optymalizacji baterii (vivo) z przyciskiem „Otwórz ustawienia baterii” (`ReminderIntents.openBatterySettings`, bez wymuszania); ostrzeżenie, gdy powiadomienia są wyłączone w systemie. Testy: `MorningReminderPlannerTest` (JVM: terminy, okno, DST, strefa, zmiana godziny, dedup), `MorningReminderTests` (Robolectric: neutralna treść/widoczność/kanał/trasa, alarm okienkowy i anulowanie, odtwarzanie, sekcja Ustawień).

131. KANAŁ PRZYPOMNIENIA PORANNEGO v2 (2026-11-28, decyzja użytkownika; zmienia „bez wibracji i dźwięku” z 130): identyfikator `morning_reminder_v2`, domyślny dźwięk powiadomień systemu i lekka wibracja (150/100/150 ms), treść nadal neutralna i `VISIBILITY_SECRET`. Android nie pozwala zmienić dźwięku istniejącego kanału, więc stary `morning_reminder` jest usuwany przy pierwszym powiadomieniu. Użytkownik może wyciszyć kanał w ustawieniach systemu. Powód: przy cichym kanale powiadomienie 08:18 (alarm AlarmManager o 08:18:18) nie było słyszalne.

132. TRANSZA 2, ETAP 2h: KARTA „SERIE” NA DZIŚ (2026-11-28; KROK 0 w `docs/KROK0_2h.md`, zaakceptowany; tylko z flagą „Nowy interfejs”, stary układ bez zmian). Jedna karta, dwa wiersze: „Waga rano” i „Kompletne wpisy” (z `day_status`, strumień Room `observeDayStatusSince`); kalorie, trening, cardio i kroki NIE są pokazywane (brak danych dziennych / niespójne progi; bez „wkrótce”).
    `domain/history/SeriesCard` (czysta logika) + `Streaks.weightDays/entriesDays(…, activation)`: seria liczy się od DNIA AKTYWACJI (pierwsze pokazanie karty, `SeriesActivation`, SharedPreferences `series_card`; brak oceny wstecznej); seria wagi przez pierwsze 7 dni od aktywacji tylko zbiera dane („Zbieram dane: waga w N z 7 dni”, bez wpadek; zero zapisów = „Seria zacznie się po pierwszych wpisach”), potem reguła ≥ 5 z 7;
    seria wpisów od dnia aktywacji, bez tygodnia zbierania. Bieżący dzień NIE jest oceniany („dziś w toku”, liczą się dni do wczoraj; odświeżanie o północy przez `rememberDayKey`). Dzień niepełny (< 1000 kcal) w serii wpisów = wpadka z neutralnym powodem „zapisano mniej niż 1000 kcal, sprawdź, czy wszystko jest wpisane” (bez zachęty do jedzenia więcej/mniej; test sprawdza teksty serii pod tym kątem).
    Odznaka rangi dopiero od Brązu (3 dni), poniżej „zaczynasz serię”; „do następnej (ranga): N dni”; tarcza gotowa/zużyta (data wpadki); „Szczegóły” rozwija w miejscu ostatnią wpadkę z powodem (bez nowych tras). Tarcza a zawieszenie bez zmian (zawieszenie nie leczy tarczy). Plansze Historia i Odznaki poza zakresem. `StreakTexts` bez zmian (audyt: żaden tekst nie sugeruje ilości jedzenia; „Wróć do planu jutro” dla serii wpisów jest ogólne).

133. SZLIF TRANSZY 2, COMMIT 1 (2026-11-28; lista w `docs/SZLIF_transza2.md`, decyzje użytkownika): (1) opisy dostępności FAB w Diecie skrócone („Skanuj kod kreskowy”, „Szukaj produktu i dodaj do dziennika”); (2) „Do AI trafią: zdjęcie N” w NOWYM układzie numeruje zdjęcia wg POZYCJI na ekranie, nie wg stałych id (`AiSendPlan.describe(screenOrder)`, `positions`), miniatury mają widoczny podpis „Zdjęcie N”, opis dostępności i „wysłano zdjęcia” też wg pozycji (stary układ bez zmian); test usunięcia środkowego zdjęcia;
    (3) etykieta „Stan:” zamiast „Ostatnie zdarzenie:” przy przypomnieniu porannym; (4) karta Serie: linia „Dziś w toku — liczą się dni do wczoraj”; (5) jedna skala tokenów tekstów pomocniczych w nowym interfejsie: `BioTokens.Caption` 11 sp (ciasne podpisy w komponentach), `Helper` 12 sp (teksty pomocnicze), `Small` 13 sp (daty, komunikaty, podpowiedzi). Poz. 6 (`TodayLogCard`) i 9 (edycja wpisów bez składników) później.

134. PAMIĘĆ PODEKRANÓW W NOWYM PASKU (2026-11-28, decyzja użytkownika; zastępuje pamięć ostatniego podekranu dla Treningu i Postępów): Dieta zawsze otwiera Dziennik (bez zmian); Trening przy wejściu z innej zakładki: trwa sesja GPS (`app.eventBus.gps.value.active`) => Cardio, inaczej Siła; Postępy przy wejściu z innej zakładki: pierwszy podekran (Ciało); w tej samej zakładce stuknięcie nic nie zmienia. `RouteState(gpsActive)`.
    Zmienione dwie istniejące asercje `RoutesTest` (dawne „wraca do Cardio” / „Trening pamięta Cardio” → Siła bez sesji GPS), bo decyzja wprost zmienia to zachowanie; dodany test GPS/Postępy.

135. TRANSZA 3 (Trening) — DECYZJE I STAN (2026-11-28; KROK 0 w `docs/KROK0_transza3.md`): (1) panel „i” = dolny panel w ekranie (nie `Dialog`), tap w wiersz planu tylko wybiera ćwiczenie; (2) Atlas zachowuje pełne wyszukiwanie 870+, animację i wideo, dochodzą zamienniki i gwiazdka; katalog polski na górze, pełna baza jako druga sekcja; (3) „Użyj w treningu” dla ćwiczenia spoza katalogu = tylko ustawienie jako bieżące;
    (4) zmiana ćwiczenia nadpisuje rekomendację ciężaru/powtórzeń (OK), ale zmiana planu i „Czuję się słabiej” NIE może nadpisywać wartości wpisanych ręcznie dla tego samego ćwiczenia — ZNANA WADA udokumentowana testami charakteryzującymi (`StrengthViewsTests`), poprawka osobnym commitem; (5) bez karty celu kroków („Kroki dziś: N” bez celu); (6) bez karty „Strefa 2 (tydzień)”; (7) przełącznik Trening: dwa segmenty; (8) `contentIntent` powiadomienia GPS → Cardio = etap 3.7 (osobny commit); (9) zapis serii na końcu (3.5), ze zgodą na zapisy testowe i planem; (10) czerwone tło alertu tętna i „TRENER LIVE” zostają (w tokenach).
    ETAP 3.0 (bez zmiany zachowania, stary układ): `domain/strength/SetEntry` (walidacja serii z tymi samymi komunikatami, `nextAfterSet`, `LiveCoach`, `PlanRowText`, `StrengthFormat.kg`), `data/strength/SetWriter` (zapis serii; callback po utworzeniu sesji PRZED zapisem serii — tu startuje H9), `ui/strength/PlanDayCardView` (karta „Dzisiejszy trening”) i `RecommendationSync` (efekt podpowiedzi z TYMI SAMYMI kluczami, wywołany w miejscu dawnego `LaunchedEffect`, więc kolejność efektów jest ta sama).
    Testy: `SetEntryTest` (JVM), `StrengthSetWriterTests` (baza Room w pamięci — bez DAO-atrapy, bo `BioDao` ma kilkaset metod), `StrengthViewsTests` (Compose). Zrzut tekstów ekranu Siła z telefonu przed i po refaktorze porównany ręcznie.

136. ETAP 3.7 — POWIADOMIENIE GPS OTWIERA CARDIO (2026-11-28): powiadomienie usługi `GpsForegroundService` miało brak `contentIntent` (stuknięcie niczego nie otwierało, mimo że tekst mówił „Zakończ w zakładce Cardio”); teraz stuknięcie otwiera `MainActivity` z trasą `cardio_gps` (ten sam mechanizm `EXTRA_ROUTE`/`RouteIntent`/`pendingRoute` co przypomnienie poranne; NEW_TASK + CLEAR_TOP, działa przy aplikacji w tle i zabitej). Treść i trwałość powiadomienia bez zmian; usługa, uprawnienia i telemetria nietknięte.
    Przy włączonej fladze trasa prowadzi do Trening → Cardio (zakładka Trening wg decyzji 134 przy trwającej sesji GPS też otwiera Cardio), przy wyłączonej — do modułu Cardio starego paska. Testy: `GpsNotificationTests` (Robolectric). Test na telefonie wymaga startu sesji GPS (zapisze sesję cardio w historii) — tylko po osobnej zgodzie z planem.

137. PRYWATNOŚĆ SESJI CARDIO I USUWANIE SESJI (2026-11-28, decyzja użytkownika; warunek testu 3.7 na telefonie). AUDYT: współrzędne GPS są WYŁĄCZNIE w `telemetry_points` (`latitude`, `longitude`; test sprawdza schemat wszystkich tabel); do dostawcy AI z sesji cardio idzie tylko `sessionId`, typ, data i godzina startu, `distanceKm` i `avgBpm` (test `AiPayloadCardioPrivacyTest` z prawdziwymi współrzędnymi: brak współrzędnych, prędkości i notatek); `BioLog` w serwisie GPS i module Cardio nie loguje współrzędnych (tylko komunikaty błędów).
    Lokalnie współrzędne są także w kopii JSON bazy (`DbBackup` zapisuje wszystkie tabele użytkownika) — plik na telefonie, nigdzie niewysyłany. Kafelki mapy (osmdroid/OpenStreetMap) ujawniają serwerowi kafelków przybliżony obszar mapy (współrzędne kafelków), nie dokładną pozycję ani nic dla AI. Telemetria ma `ON DELETE CASCADE` do `workout_sessions` (schemat v37).
    FUNKCJA: Cardio → „Ostatnie sesje (N)” (przycisk pod sterowaniem; lista zastępuje mapę, mapa zostaje w pamięci): data, czas, dystans; „Usuń” przy sesji ZAKOŃCZONEJ z oknem „Usunąć sesję i jej ślad GPS? Tej operacji nie można cofnąć.”; sesja trwająca nie ma „Usuń”. `BioDao.deleteFinishedCardioSession` usuwa tylko sesję typu CARDIO_GPS z `endedAtMs IS NOT NULL` (ochrona w zapytaniu, nie w ekranie; sesje siłowe nietknięte). Jedna lista dla obu układów (nowy układ Cardio: etap 3.6). Testy: `CardioSessionServiceTests` (Room w pamięci), `CardioSessionTextTest`, `CardioSessionsViewTests`.

138. TRANSZA 3, ETAP 3.1 — PLANSZA „POMIAR HRV” (2026-11-28; tylko z flagą „Nowy interfejs”, stary układ bez zmian): trasa `today:hrv` (`AppRoute.HRV`, zakładka Dziś, poza przełącznikiem podekranów; `RouteState.back()` wraca na POPRZEDNI ekran, bez historii na Dziś). Ten sam `MorningHrvService` (czytany, nie tworzony), `HrvProtocolParams` i zapis surowych R-R bez zmian; start jak dotąd (`reset()` + `start()`, odmowa = stan Failed z komunikatem serwisu).
    Model `domain/hrv/HrvScreenModel` (czysty, testy): karta pasa H9 TYLKO z danych aplikacji — „Polar H9 · połączony/łączenie…/niepołączony/błąd”, sygnał (BPM albo notatka stanu) i przypomnienie o baterii z `BatteryReminder` (aplikacja NIE zna poziomu baterii %, więc go nie ma); przycisk „Połącz/Rozłącz” (zgoda Bluetooth proszona dopiero tu, jak w `H9Card`; „Zmień” z projektu nie istnieje — aplikacja obsługuje jeden pas); „Rozłącz” nieaktywny w trakcie pomiaru.
    Pierścień odliczania (przygotowanie: sekundy do startu; nagrywanie: m:ss z 3:00) + tętno z pasa, liczba uderzeń i artefakty z protokołu; RMSSD „na żywo” NIE jest pokazywany (stan protokołu go nie dostarcza; wynik liczy się po nagraniu); „Przerwij” = dotychczasowe „Anuluj” (nic nie zapisuje); zamiast „Zapisz po zakończeniu”: „Zapisze się automatycznie po 3 minutach” (decyzja 21). Ostatni pomiar + trend 7 dni z `morning_readiness` (≥ 2 punkty, inaczej „za mało pomiarów”; brak pomiarów = brak karty), norma jak dotąd.
    Karta „Poranny pomiar HRV” w nowym „Dziś” i w check-inie porannym to teraz karta wejścia (`HrvEntryCard`: stan jedną linią + „Pomiar HRV”/„Pokaż pomiar”); pełny protokół jest na planszy. `H9Card` (bateria wymieniona dzisiaj, rozłącz/połącz) zostaje pod „Więcej” i w check-inie. Ekran nie gaśnie w trakcie pomiaru. Zmieniona jedna istniejąca asercja `RoutesTest` (HRV dopisane do wyjątku „trasa poza przełącznikiem podekranów”).

139. TRANSZA 3, ETAP 3.2 — PLANSZA „ATLAS ĆWICZEŃ” (2026-11-28; tylko z flagą „Nowy interfejs”, stary układ i dotychczasowy inline `ExerciseAtlasCard` bez zmian). Trasa `trening:atlas` (`AppRoute.ATLAS`, zakładka Trening, poza przełącznikiem Siła | Cardio i GPS, który zostaje dwuelementowy; `RouteState.back()` = poprzedni ekran, stuknięcie zakładki Trening na Atlasie wraca do Siły; podekrany ukryte na Atlasie).
    Ten sam `ExerciseAtlasViewModel` i repozytorium (baza 870+, dopasowanie po nazwach z katalogu, zdjęcia z downsamplingiem i cache). Układ: wyszukiwarka (polski katalog po nazwie i aliasie bez znaków diakrytycznych — `domain/strength/AtlasList`; pełna baza po angielsku), chipy grup, KATALOG POLSKI na górze, PEŁNA BAZA jako druga sekcja, DOLNY PANEL szczegółów w ekranie (nie `Dialog`; chowa się przy klawiaturze, `imePadding`): zdjęcia z animacją/obok siebie, mięśnie i parametry, 3 wskazówki, kroki, ZAMIENNIKI z katalogu (tap = przełącza panel na zamiennik), GWIAZDKA ulubionych (dla każdego ćwiczenia, także własnego), „Wideo (YT)”, czytanie na głos, „Użyj w treningu” = TYLKO ustawia ćwiczenie jako bieżące w Sile (także spoza katalogu), „Zamknij”.
    Miniatury listy (`thumbnailIfCached`): WYŁĄCZNIE z cache dyskowego, bez pobierania z sieci (lista nie odpala kilkudziesięciu pobrań), z downsamplingiem (~120 px) i małym cache w pamięci; zdjęcia szczegółów jak dotąd pobierane raz. Brak internetu: komunikat (baza niedostępna) przy zachowaniu opisów, wskazówek i zamienników z katalogu (offline).
    Wejście z Siły (flaga włączona): przycisk „Atlas ćwiczeń” i ikona „i” przy wierszu planu otwierają planszę z bieżącym ćwiczeniem (`BioOsApp.atlasOpenRequest`, odczyt jednorazowy); „Użyj w treningu” i powrót przekazują ćwiczenie z powrotem (`BioOsApp.pendingExercise`, Siła ustawia je jako bieżące). OGRANICZENIE: ekran Siła jest zamykany przy przejściu do Atlasu, więc ciężar/powtórzenia wpisane ręcznie przed wejściem do Atlasu nie są zachowane (podpowiedź wypełni się od nowa); znika w 3.3, gdy panel „i” będzie w ekranie planu.

    POPRAWKA UKŁADU ATLASU PO TEŚCIE NA VIVO (2026-11-29): dolny panel jest NAKŁADKĄ na listę (lista ma dolny odstęp równy wysokości panelu, panel max 56% wysokości), przycisk zamknięcia „×” w nagłówku panelu, „Wideo (YT)” w treści panelu, na dole tylko gwiazdka i „Użyj w treningu” (wcześniej przycisk był ucięty, a zdjęcia i lista niewidoczne). Znane: pięć rzędów chipów grup zajmuje dużo miejsca nad listą — do przeglądu w 3.3.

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
