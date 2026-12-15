# Test modułu „Postępy” na vivo (14–15.12.2026)

**Gdzie:** vivo V2366GA (Android, gęstość 480 dpi), `com.bioos.platform.gpt`, czysty APK z `main` @ `ac24055` („Rewizja kodu: ac24055”, zainstalowany 14.12 21:15:57). Kod bez zmian. Tekst i liczby wpisywane klawiaturą ekranową, jak użytkownik.

**Kiedy:** 14.12.2026 22:27–22:50 (Ciało) i 15.12.2026 13:47–14:20 (reszta). Przerwa przez zablokowany telefon i ponowną autoryzację ADB.

**Stan przed testem:**
- Ciało: 0 pomiarów obwodów, 0 zdjęć, ostatnia waga 80,0 kg (29.11.2026);
- Historia: 0 sesji;
- Check-in: brak raportu na ten tydzień, przypomnienie niedzielne wyłączone (0 alarmów aplikacji, 2 zadania WorkManagera);
- Cele: brak aktywnego makrocyklu, **istniejący szkic** „Wznów szkic · krok 1 z 3” (Budowa czystej masy, 80 → 82 kg, 12 tygodni, 0 ćwiczeń);
- Wi-Fi i dane komórkowe włączone.

**Ustalenia z użytkownikiem przed testem:**
- **Ciało:** pomiarów obwodów nie da się usunąć, więc tylko walidacja, bez zapisu.
- **Check-in:** raport tygodnia zostaje na stałe, więc bez generowania.
- **Trener AI:** jedno zapytanie do AI kluczem użytkownika oraz test bez sieci (chwilowo wyłączone Wi-Fi i dane).
- **Cele:** bez ostatecznego zapisu, czyli bez „Aktywuj makrocykl”.

## Podsumowanie

**Moduł działa stabilnie.** Nie było awarii ani błędów aplikacji w logcat. Klucz AI nie pojawia się w logach ani w podglądzie JSON (0 trafień „AIza” w całym logcat).

Działa poprawnie:
- walidacja pomiarów ciała (zakresy, przecinek i kropka, rozrzut odczytów, tekst);
- filtry i podsumowania Historii (z zachowaniem filtrów po „Wstecz”);
- włączanie i wyłączanie przypomnienia niedzielnego, z prawdziwym alarmem dokładnym w `dumpsys alarm`;
- obsługa braku sieci w Trenerze AI;
- walidacja kreatora celów;
- nawigacja „Wstecz” (podzakładki nie trafiają do historii wstecz).

**Krytycznych błędów nie ma.** Ważne problemy:
- Trener AI:
  - odpowiedź znika po zmianie zakładki (brak historii rozmów);
  - markdown jest pokazany surowo;
  - model sam proponuje liczby i zmiany kalorii oraz stawia tezy fizjologiczne;
- kreator celów przyjmuje nierealne tempo przyrostu wagi;
- pomiarów obwodów nie da się usunąć;
- karta przypomnienia nie pokazuje czytelnie, że jest wyłączone.

## 1. Ciało

| Element | Wynik |
|---|---|
| Ekran | ✓ protokół pomiaru (zwijany), „15.12.2026 · Dzisiejszy pomiar”, masa ciała z ostatnim wpisem, Talia/Klatka/Biceps z dwoma odczytami i średnią, „Pozostałe obwody” (Przedramię, Udo, Łydka, Biodra, Kark, Barki), trend, obwody z okresami, zdjęcia, „Historia pomiarów (0)”. Ciemny styl BioOS, bez uciętych tekstów |
| Pusty formularz | ✓ „Zapisz pomiary” wyłączony |
| Sama waga (81,5) | ✓/! przycisk wyłączony, nad nim „Do zapisu potrzebny jest przynajmniej jeden obwód.” Wagi nie da się zapisać z Ciała bez obwodu (Drobne 1) |
| Talia 300 | ✓ na żywo „! Talia (pępek): 40–200 cm.” i „wpisano jeden odczyt — protokół zakłada pomiar 2x i średnią.”. Zapis odrzucony |
| Talia „8,5,5” | ✓ „! Talia (pępek): to nie jest liczba.” |
| Talia 85 / 95 | ✓ „! Talia (pępek): odczyty różnią się o 10,0 cm (> 3,0) — sprawdź, czy to nie literówka.” |
| Kropka i przecinek | ✓ 85.5 / 86,0 → „Średnia: 85,8 cm” |
| Klatka 500 / 59,9 / 0 | ✓ „! Klatka: 60–200 cm.” |
| Waga 500 / −5 | ! nie widać błędu na żywo; po zapisie dopiero pod „! Pokaż uwagi (2)” → „! Waga: 40–250 kg.” (Drobne 2) |
| Zapis przy błędach | ✓ przy każdym błędnym zestawie nic nie zapisane („Historia pomiarów (0)”). Przycisk bywa aktywny mimo błędów na żywo (Drobne 3) |
| Trend przy 1 pomiarze | ✓ „Waga · średnia 7-dniowa — 80,0 kg”, „Jeden punkt to jeszcze nie trend — potrzebny kolejny pomiar.”, „29.11.2026 → 29.11.2026 (1 pomiar)” |
| Okresy i partie | ✓ 4 tyg. / 12 tyg. / 6 mies. / Wszystko, Talia / Biceps / Kark… → „Brak odczytów w wybranym okresie (Talia (pępek)).” |
| Wskaźniki | ✓/i Aplikacja pokazuje tylko „Talia / wzrost · cel < 0,5” (wykres, po pomiarze talii; przy braku pomiarów niewidoczny). **BMI i % tłuszczu (Navy) aplikacja nie liczy** (brak w kodzie) |
| Zdjęcia | ✓ „Przód” otwiera aparat; anulowanie nie zostawia pustego zdjęcia („Brak zdjęcia”) |

## 2. Historia

| Element | Wynik |
|---|---|
| 0 sesji | ✓ „Brak zakończonych sesji dla wybranych filtrów.” |
| Okresy | ✓ „Poprzedni miesiąc” → „listopad 2026”, „Następny” wraca do „grudzień 2026” i nie przechodzi za bieżący miesiąc; „Cały okres” |
| Filtr tętna | ✓ „Wszystkie / Z tętnem / Bez tętna”; sesja bez H9 widoczna w „Bez tętna”, w „Z tętnem” lista pusta |
| Z zapisaną sesją | ✓ testowa sesja (1 seria Butterfly 22,5 × 12): „Łączny tonaż 270 kg · Sesje siłowe · 1 · Serie · 1”, „Klatka piersiowa · 270 kg”, „15.12.2026 · 13:51 · <1 min · Serie: 1 · 270 kg” |
| Filtr ćwiczenia | ✓ „Wybierz ćwiczenie” → Ostatnie → Butterfly: „Seria 1 · 22,5 kg × 12 powt.”, „Wyczyść filtr ćwiczenia” |
| Podsumowanie i „Wstecz” | ✓ stuknięcie sesji → „Podsumowanie treningu”. „Wstecz” wraca do Historii **z zachowanymi filtrami** („Bez tętna” + Butterfly) |
| Serie tygodniowe | ✓ „Ostatnie 7 dni · 09.12–15.12”, „1 · Poprzednio 0 · zmiana +1”, rozbicie na partie; „Wstecz” wraca do Historii z filtrami |
| „Własne ćwiczenia” | ! otwiera tylko wybór ćwiczenia do filtra („Wyciskanie hantli na skosie 30°”), bez edycji i usuwania (Drobne 14) |

## 3. Check-in

| Element | Wynik |
|---|---|
| Ekran | ✓ „Check-in tygodniowy · Tydzień 51 · 15.12.2026 · Masa”, „Brak raportu na ten tydzień.” z wyjaśnieniem, „Wygeneruj raport tygodnia” (nie stukano), trend, „Regeneracja” (HRV z 21 dni: 0, „Wpisy snu: 1 z 3 potrzebnych do oceny.”), przypomnienia, instrukcja vivo, „Mikroelementy: nisko od 3 dni” |
| Przypomnienie: włączenie | ✓ przełącznik → „Następne: niedziela 20.12.2026 08:00 • tryb: alarm dokładny + zapas”; `dumpsys alarm`: `RTC_WAKEUP … CheckInReminderReceiver`, origWhen = 20.12.2026 08:00; WorkManager: 2 → 3 zadania (zapas) |
| Przypomnienie: wyłączenie | ✓ alarmy aplikacji 0, zadania z powrotem 2 |
| „Powiadomienie teraz” | ✓ „Wysłano testowe powiadomienie.”, powiadomienie „Czas na pomiary — 3 minuty · Zmierz obwody i zrób zdjęcia (Ciało…)”. Stuknięcie otwiera Postępy → **Check-in**, nie Ciało (Drobne 6). Powiadomienie znika |
| Wiersze stanu | ✓ „Powiadomienia: dozwolone”, „Alarmy dokładne: dozwolone”, „Bateria: bez ograniczeń” z „Zmień” (otwiera ustawienia systemowe) |
| Godzina przypomnienia | i stała 08:00 (decyzja 19), w UI nie da się jej zmienić |
| Karta trendu | ! zwinięta: „Średnia 7-dniowa · Brak danych — wpisz pomiary”; po „Historia wagi”: „Średnia 7-dniowa — 80,0 kg” z wpisu z 29.11 (Drobne 5) |
| Niezapisane zmiany | — ekran nie ma pól do edycji (poza przełącznikiem z natychmiastowym zapisem) |

## 4. Trener AI

| Element | Wynik |
|---|---|
| Ekran | ✓ „Trener AI · Podgląd powstaje na urządzeniu. Wysyłka następuje po zatwierdzeniu pytania i danych.”, pole pytania, podpowiedzi „Regeneracja HRV / Objętość treningu / Sen i gotowość”, „Jakie dane idą do AI?”. „Przygotuj podgląd danych” wyłączony przy pustym pytaniu |
| Szybka podpowiedź | ✓ „Sen i gotowość” → „Jak sen wiąże się z poranną gotowością?” |
| „Jakie dane idą do AI” | ✓ „Aktywny dostawca: Google Gemini • model: gemini-3.1-flash-lite • klucz: wpisany • zapasowy Groq: nie”, lista wysyłek. ! nieaktualny wpis „Asystent kuchenny i czat głosowy — gdy włączysz notatki głosowe lub „Cichy nasłuch”” (Drobne 10) |
| Podgląd przed wysyłką | ✓ odbiorca, „Rozmiar JSON: 645 B”, zestawienie („Profil i cel: 80 kg · Masa”, „Dieta dziś: —”, „Wpisy poranne: 1”, „Wpisy wagi: 1”…), „Pokaż i edytuj pełny JSON”. Pola JSON: `profile` (wzrost, wiek, waga, cel, tętno, strefa 2, kroki, cel kcal), `recentWeights`, `morningReadiness`, `nutritionToday`, `recentSessions`. **Bez klucza** |
| Walidacja JSON | ✓ dopisany znak → „! Do wysyłki potrzebny jest poprawny obiekt JSON.”, wysyłka wyłączona. ! po „Wróć do pytania” przycisk zmienia się na „Przejrzyj dane”, a podgląd zachowuje ręcznie zepsuty JSON (Drobne 11). Przywrócono ręcznie, 645 B |
| Brak sieci | ✓ Wi-Fi i dane wyłączone (`svc`): po 4 s „! Brak połączenia z usługą AI (sieć, timeout albo brak internetu). Sprawdź połączenie i spróbuj ponownie.”. Sieć przywrócona |
| Zapytanie (1) | ✓ odpowiedź po 9 s, 2598 znaków. `BioLog`: „AI/gemini cel=ogolne model=gemini-3.1-flash-lite finish=STOP tokeny … 684/831/null/1515”. **Problemy z treścią i formatem: Ważne 1–3** |
| Kopiowanie | ✓ długie przytrzymanie → „Copy / Select all” (brak przycisku „Kopiuj”, Drobne 12) |
| Historia rozmów | ✗ **brak.** Po przejściu na „Cele” i z powrotem pytanie i odpowiedź znikają; nie ma historii, „Nowej rozmowy” ani usuwania (Ważne 1) |
| Brak klucza | — nie sprawdzono (wymagałoby usunięcia klucza użytkownika). W kodzie jest komunikat „! Do wysyłki potrzebny jest klucz i model tekstowy w Ustawieniach.” |

## 5. Cele (makrocykl)

| Element | Wynik |
|---|---|
| Ekran | ✓ „Cel główny · Brak aktywnych celów sylwetkowych i siłowych”, 3 szablony, „Pobierz sugerowane z profilu”, „Wznów szkic · krok 1 z 3”, „Utwórz własny cel” |
| Krok 1: kierunek i waga | ✓ szkic: Budowa czystej masy, 80 → 82 kg, 12 tygodni, „Planowany koniec · 09.03.2027 · Średnie tempo · 0,17 kg/tydz.”; +/− zmienia wagę docelową o 0,5 kg (82,5 → 0,21 kg/tydz.) |
| Walidacja kroku 1 | ✓ 500, 30, „8,,2”, puste, 78 (masa niżej niż waga początkowa) → „! Sprawdź wagi (40–250 kg) i wybrany kierunek.”, „Dalej” wyłączone; 81.5 i 81,5 przyjęte (0,13 kg/tydz.). ! **95 kg (1,25 kg/tydz.) przyjęte bez ostrzeżenia** (Ważne 4) |
| Krok 2: kamienie siłowe | ✓ „Zadeklarowane ćwiczenia · 0/6 … od 1 do 6”, „Dalej” wyłączone bez ćwiczenia. Przysiad z Atlasu: „Podaj dodatni ciężar i od 1 do 200 powtórzeń.” dla −5 / 0 kg i 0 / 201 powt.; 120,5 kg przyjęte. ! 600 kg przyjęte; etykieta „Cel na jedno powtórzenie (1RM)” przy polu powtórzeń = 5 (Drobne 17) |
| Krok 3: limity i tempo | ✓ podsumowanie „80 → 82 kg · 0,17 kg/tydz. · 12 tyg. · Koniec 09.03.2027 · Ćwiczenia 1”, limity obwodów, „Uwzględniaj obwody w check-inie”, „Bilans kaloryczny · Dzisiejszy cel w Diecie · 2854 kcal · Białko 160 g · Tłuszcz 80 g · Węgle 373 g”. „Zastosuj cel w profilu i Diecie” → „Szacunek ze wzoru · 2854 kcal. Po zapisie Dieta uwzględni bieżącą adaptację.” (wyłączone z powrotem) |
| Walidacja kroku 3 | ✓/! talia 300 i „8,,5” wyłączają „Aktywuj makrocykl”, ale bez komunikatu (Drobne 18); 85,5 przyjęte |
| „Wstecz” | ✓ sprzętowe „Wstecz” cofa o krok (3 → 2 → 1), z kroku 1 zamyka kreator i zapisuje szkic. Okna „Niezapisane zmiany” nie ma, bo szkic zapisuje się sam |
| Aktywacja | — nie stukano „Aktywuj makrocykl” (decyzja użytkownika) |

## 6. Przekrojowo

- **Nawigacja:**
  - przełączanie podzakładek Postępów nie dokłada kroków „wstecz”;
  - z Dziś → Postępy (Ciało → Historia → Check-in) „Wstecz” wraca na Dziś, kolejne przenosi aplikację w tło;
  - z Postępów otwartych z Treningu „Wstecz” wraca do Treningu;
  - powrót z dolnego paska zawsze otwiera Ciało, a nie ostatnią podzakładkę (Drobne 16).
- **Język:**
  - daty w formacie dd.mm.rrrr (15.12.2026, 09.03.2027, 20.12.2026), polskie przecinki (85,8 cm; 0,17 kg/tydz.; 81,5);
  - teksty UI bez 1. osoby;
  - wyjątek: odpowiedź modelu („analizuję”, „zwiększymy”, „Jesteś w pełni gotowy”);
  - w kodzie „Tydzień od ${r.weekKey}” pokaże datę ISO w poprzednich raportach check-in (Drobne 8).
- **Wygląd:**
  - ciemny styl BioOS na Ciele, w Historii, Trenerze AI i Celach;
  - karta przypomnienia w Check-in w starym szarym stylu, ze słabo widocznym przełącznikiem (Ważne 6).
- **Logi:**
  - brak błędów aplikacji (jedynie systemowe `BLASTBufferQueue`);
  - `BioLog` ma wpis wywołania AI;
  - Trener AI (błąd sieci) i kreator celów nie logują nic (Drobne 13).

## 7. Sprzątanie i stan końcowy

- **Ciało:** nic nie zapisano (wszystkie testy z błędną wartością); pola wyczyszczone; „Historia pomiarów (0)”; zdjęcie anulowane („Brak zdjęcia”); ostatnia waga dalej 80,0 kg (29.11.2026).
- **Historia:** testowa sesja Butterfly (15.12 13:51) **usunięta** przez „Usuń sesję”; filtry wyczyszczone; „Brak zakończonych sesji…”.
- **Check-in:** raport nie generowany; przypomnienie **wyłączone** jak przed testem (0 alarmów, 2 zadania WorkManagera); testowe powiadomienie usunięte.
- **Trener AI:** rozmowa nie jest nigdzie zapisywana; Wi-Fi i dane komórkowe włączone jak przed testem.
- **Cele:** szkic **zachowany bez zmian** („Wznów szkic · krok 1 z 3”: Budowa czystej masy, 80 → 82 kg, 12 tygodni, 0 ćwiczeń); makrocykl nieaktywowany; profil bez zmian (cel 2854 kcal).
- **Telefon:** brak powiadomień, alarmów i usług aplikacji.
- **Uwaga o planie:** plan treningowy pokazuje „Akumulacja · tydzień 2 z 5 · −7 serii; bazowo ~95 min” (wczoraj tydzień 1). To naturalna zmiana tygodnia bloku, nie skutek testu.

## 8. Uwagi

### Krytyczne

Brak.

### Ważne

1. **Trener AI: odpowiedź przepada po zmianie zakładki; brak historii rozmów.**
   - **Reprodukcja:** Trener AI → pytanie → wysyłka → odpowiedź (9 s, płatne wywołanie) → zakładka „Cele” → z powrotem „Trener AI”.
   - **Wynik:** puste pole pytania, odpowiedź znika.
   - Nie ma historii rozmów, „Nowej rozmowy” ani usuwania. Stan żyje tylko w ekranie, bez `rememberSaveable` i bez zapisu.
   - **Propozycja:** zachować ostatnią odpowiedź przynajmniej do „Nowe pytanie”; docelowo krótka lokalna historia z usuwaniem.
2. **Trener AI: surowy markdown.** Odpowiedź ma „### Analiza…”, „**Readiness**”, „1.  **Regulacja RHR…**”, „*   **Monitoring:**” jako zwykły tekst (2 nagłówki, 9 pogrubień, listy). **Propozycja:** prosty renderer (nagłówki, pogrubienie, listy) albo prompt zakazujący markdownu.
3. **Trener AI: model podaje własne liczby i zalecenia kalorii oraz tezy fizjologiczne.**
   - Przykłady z odpowiedzi:
     - „Jeśli przy 2854 kcal waga nie rośnie (cel 82 kg)…, **zwiększymy kaloryką o 150-200 kcal** z węglowodanów złożonych.”;
     - „sugeruje, że Twoja **wrażliwość insulinowa jest optymalna**”;
     - „Jako główny trener i fizjolog BioOS…”.
   - CLAUDE.md, zasada nr 1: liczby liczy kod, LLM nie podaje kcal ani zmian (zmiany tylko przez Tygodniową Korektę); ZAKAZY: diagnozy medyczne.
   - `NumberGuard` działa tylko w Kuchni.
   - **Propozycja:** w prompcie trenera zakaz proponowania liczb i zmian kcal/makro (odesłanie do check-inu) i twierdzeń medycznych; kontrola liczb jak w Kuchni.
4. **Cele: nierealne tempo bez ostrzeżenia.**
   - **Reprodukcja:** Budowa czystej masy, 80 → 95 kg w 12 tygodni.
   - **Wynik:** „Średnie tempo · 1,25 kg/tydz.”, „Dalej” aktywne.
   - CLAUDE.md: masa +0,25–0,5 kg/tydz., redukcja −0,25–0,7 kg/tydz. (≤ ~1% masy ciała).
   - **Propozycja:** ostrzeżenie powyżej zakresu (blokada albo potwierdzenie).
5. **Ciało: pomiarów obwodów nie da się usunąć ani poprawić inaczej niż nadpisaniem w tym samym dniu.** `BioDao` ma tylko `upsertMeasurement` (brak `DELETE FROM body_measurements`). Pomyłkowy pomiar z wczoraj (np. literówka przepuszczona walidacją) zostaje w trendzie i check-inie na stałe. **Propozycja:** „Usuń pomiar” w „Historii pomiarów” z potwierdzeniem.
6. **Check-in: przypomnienie wygląda na włączone, choć jest wyłączone.**
   - Tytuł karty to zawsze „Przypomnienie: niedziela 08:00”.
   - Przełącznik w prawym górnym rogu szarej karty (stary styl Material) jest prawie niewidoczny w stanie wyłączonym.
   - Na Dziś ten sam stan opisano jasno („Niedzielne pomiary: WYŁĄCZONE”).
   - **Propozycja:** „Przypomnienie: wyłączone” / „Następne: …” w tytule, przełącznik i karta w stylu BioOS.

### Drobne

1. **Ciało: samej wagi nie da się zapisać.** Pole „Waga (opcjonalnie)”, ale bez obwodu przycisk jest wyłączony („Do zapisu potrzebny jest przynajmniej jeden obwód.”). Wagę zapisuje się tylko w Diecie albo Poranku; warto to napisać przy polu.
2. **Ciało: błąd wagi niewidoczny na żywo.** Błędna waga (500, −5) nie daje komunikatu na żywo. Po zapisie błąd jest zwinięty pod „! Pokaż uwagi (2)”.
3. **Ciało: przycisk aktywny mimo błędów.** „Zapisz pomiary” jest aktywny mimo widocznych błędów; zapis i tak je odrzuca.
4. **Ciało: brak wskaźników.** Nie ma BMI ani % tłuszczu (Navy). Jedyny wskaźnik to „Talia / wzrost” po pomiarze talii. Informacyjnie, do decyzji.
5. **Check-in: niespójna średnia 7-dniowa.** Zwinięta karta trendu mówi „Brak danych”, rozwinięta „Średnia 7-dniowa — 80,0 kg” z wpisu sprzed 16 dni.
6. **Check-in: powiadomienie otwiera zły ekran.** Powiadomienie „Zmierz obwody i zrób zdjęcia (Ciało…)” otwiera Check-in, a nie Ciało.
7. **Check-in: stała godzina.** Godziny przypomnienia (08:00) nie da się zmienić (zgodnie z decyzją 19). Do rozważenia.
8. **Check-in: data ISO w raportach.** „Tydzień od ${r.weekKey}” w „Poprzednich raportach” pokaże datę w formacie „2026-12-14” (z kodu, `CheckInModule.kt:247`; raportów brak, więc niewidoczne).
9. **Check-in: przycisk „Zmień”.** Pierwszy „Zmień” (przy „Powiadomienia: dozwolone”) prowadzi do ustawień systemowych; wraca się z nich dwoma „Wstecz”.
10. **Trener AI: nieaktualny opis danych.** „Jakie dane idą do AI”: opis „Asystent kuchenny i czat głosowy — gdy włączysz notatki głosowe lub „Cichy nasłuch”” dotyczy usuniętych modułów (decyzja 84; `AiDataCatalog.kt:53`).
11. **Trener AI: edytowany JSON zostaje.** Po „Wróć do pytania” przycisk to „Przejrzyj dane” i zachowuje ręcznie zmieniony (nawet błędny) JSON. Brakuje „Przywróć dane z aplikacji”.
12. **Trener AI: brak „Kopiuj”.** Nie ma przycisku „Kopiuj”/„Udostępnij” przy odpowiedzi; działa tylko zaznaczanie tekstu.
13. **Brak wpisów `BioLog`.** Nie logują nic: błędy Trenera AI w ekranie (np. brak sieci) ani zapis/aktywacja makrocyklu.
14. **Historia: „Własne ćwiczenia”.** Link otwiera tylko wybór do filtra; edycja i usuwanie są tylko w Treningu i Atlasie.
15. **Nawigacja: nieaktualny ekran Treningu.** Po usunięciu sesji z podsumowania „Wstecz” z Postępów potrafi wrócić do ekranu Treningu „Zakończona sesja jest niedostępna.”.
16. **Nawigacja: Postępy nie pamiętają podzakładki.** Powrót z dolnego paska zawsze otwiera Ciało.
17. **Cele: cel siłowy.**
    - 600 kg przyjęte bez ostrzeżenia (w seriach limit to 500 kg).
    - Etykieta „Cel na jedno powtórzenie (1RM)” stoi przy polu „Docelowa liczba powtórzeń” = 5.
18. **Cele: błąd talii bez komunikatu.** Na kroku 3 błędna talia (300, „8,,5”) wyłącza „Aktywuj makrocykl” bez żadnego komunikatu.
19. **Cele: szablon nadpisuje szkic (z kodu).**
    - Kreator zapisuje bieżący stan jako szkic przy każdym zamknięciu (`DisposableEffect … saveDraft`).
    - Otwarcie szablonu albo „Utwórz własny cel” przy istniejącym szkicu nadpisze go bez pytania.
    - Na telefonie celowo nie sprawdzano, żeby nie stracić szkicu użytkownika.

## Co działa dobrze

- **Walidacja pomiarów ciała:**
  - komunikaty przy polach na żywo (zakres, „to nie jest liczba”, rozrzut > 3 cm);
  - przecinek i kropka;
  - nic nie zapisuje się częściowo.
- **Historia:**
  - czytelny stan bez sesji;
  - tonaż według partii;
  - filtry tętna i ćwiczenia zachowane po powrocie z podsumowania i z serii tygodniowych.
- **Przypomnienie niedzielne:**
  - przełącznik daje prawdziwy alarm dokładny z zapasem WorkManager;
  - wyłączenie czyści alarm i zadanie;
  - test powiadomień działa.
- **Trener AI:**
  - podgląd i zakres danych przed wysyłką, z rozmiarem i odbiorcą;
  - walidacja JSON;
  - jasny komunikat bez sieci (4 s);
  - klucz nigdzie nie wycieka.
- **Kreator celów:**
  - walidacja wag i kierunku, przecinek i kropka;
  - +/− z krokiem 0,5 kg;
  - podgląd kalorii i makro;
  - „Wstecz” cofa o krok, a szkic się nie gubi.
- **Nawigacja:** przełączanie podzakładek nie dokłada kroków „wstecz”, powrót na Dziś.

## NIE sprawdzono na telefonie

- **Zapisu pomiaru obwodów** i wszystkiego, co od niego zależy (decyzja użytkownika): wskaźnika „Talia / wzrost”, wykresu obwodów z danymi, „Zastąp dzisiejszy pomiar”, ostrzeżeń „jeden odczyt” po zapisie.
- **Zdjęć sylwetki:** zrobienia, porównania i usunięcia (aparat otwarty i anulowany, żeby nie fotografować otoczenia).
- **Raportu tygodniowego:** generowania, decyzji „Przyjmij/Odrzuć”, dodatkowych serii i „Cofnij” (decyzja użytkownika).
- **Przypomnienia w praktyce:** faktycznego nadejścia w niedzielę 08:00 i „Testowego alarmu za 2 minuty”.
- **Reszty Trenera AI:** „Nowe pytanie” po odpowiedzi (zgoda na jedno zapytanie), stanu bez klucza i z kluczem zapasowym Groq.
- **Aktywacji makrocyklu** i „Zastosuj cel w profilu i Diecie” z zapisem (decyzja użytkownika), pulpitu aktywnego celu, „Zakończ makrocykl”.
- **Dostępności systemowej:** dużej czcionki, TalkBacka i gestu „wstecz” z podglądem.
