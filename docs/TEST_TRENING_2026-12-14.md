# Test modułu „Trening” na vivo (14.12.2026)

**Gdzie:** vivo V2366GA (Android, gęstość 480 dpi), `com.bioos.platform.gpt`, czysty APK z `main` @ `ca28321` (zainstalowany 13:57:38). Kod bez zmian. Tekst i liczby wpisywane klawiaturą ekranową, jak użytkownik.

**Kiedy:** 14.12.2026, 14:25–15:58.

**Stan przed testem:**
- plan „Full Body A (dzień 1 z 3)”: 7 ćwiczeń, 23 serie, limit 75 min;
- „Słabszy dzień” wyłączony;
- historia: 0 sesji siłowych, 0 sesji GPS, 0 wpisów bieżni;
- własne ćwiczenia: „Wyciskanie hantli na skosie 30°” i „Testowe wyciskanieR” (było na liście przed testem; wygląda na wpis testowy z wcześniejszych prac);
- H9 rozłączony, brak powiadomień aplikacji.

**Ustalenia z użytkownikiem przed testem.** Aplikacja nie ma usuwania sesji siłowej, serii ani własnego ćwiczenia. Dlatego:
- **zapis serii, przerwa, wyjście/powrót i zakończenie** — sprawdzone na ćwiczeniu **spoza planu**, którego nie ma w żadnym dniu planu („Rozpiętki na maszynie (Butterfly)”). Taka sesja nie przesuwa rotacji planu i nie wpływa na progresję ćwiczeń z planu. Zostaje na stałe w historii;
- **własne ćwiczenie** — tylko walidacja formularza, bez zapisu.

## Podsumowanie

**Moduł działa stabilnie.** Nie było awarii ani wyjątków aplikacji.

Działa poprawnie:
- plan dnia z limitem czasu jest spójny z kartą na Dziś;
- „Słabszy dzień” i zamiana ćwiczenia działają i dają się cofnąć;
- ekran serii ma dobrą walidację, przecinek i kropkę oraz przyciski +/− z granicami;
- sesja przetrwała wyjście z ekranu i ubicie procesu;
- podsumowanie liczy tonaż, serie i RPE poprawnie;
- sesję GPS da się uruchomić, zakończyć i usunąć bez zalegających powiadomień.

**Krytycznych błędów nie ma.** Ważne problemy:
- koniec przerwy sygnalizuje tylko krótka wibracja dotykowa na widocznym ekranie: bez powiadomienia i dźwięku;
- brak górnej granicy ciężaru (99999 kg przechodzi);
- nie da się poprawić ani usunąć serii lub sesji siłowej;
- błędne nachylenie bieżni zapisuje się po cichu jako 0% i trafia do autopilota;
- własnego ćwiczenia nie da się usunąć;
- „Wstecz” w formularzu własnego ćwiczenia porzuca wpisane dane bez pytania.

## 1. Trening → Siła: plan dnia

| Element | Wynik |
|---|---|
| Plan dnia | ✓ „Dzień 1 z 3 · Full Body A · Ćwiczenia: 7 · Serie robocze: 23 · Szac. czas: ~74 min · Dopasowano do limitu 75 min (−4 serii; bazowo ~86 min)”, blok „Akumulacja · tydzień 1 z 5”. Każde ćwiczenie ma serie, ciężar × powtórzenia, zakres i przerwę |
| Limit czasu | ✓ „Bez limitu”: 27 serii, ~86 min; 75 min: 23 serie, ~74 min. Przy 45 min: 14 serii, **~48 min** (patrz Drobne 4). Na koniec przywrócono 75 min |
| Zgodność z Dziś | ✓ Dziś: „Full Body A (dzień 1 z 3) • 7 ćwiczeń, 23 serii” = Siła „Serie robocze: 23” (odmiana: Drobne 1) |
| „Słabszy dzień −10%” | ✓ przysiad 47,5 → 43 kg × 9; po wyłączeniu znowu 47,5 kg |
| Wybór dnia | ✓ Plan tygodnia → „2. Full Body B”: podgląd „Dzień 2 z 3”, 7 ćwiczeń, 24 serie, ~74 min. Dziś dalej „dzień 1 z 3” (podgląd nie zmienia rotacji). Wybór przywrócony na dzień 1 |
| Zamiana | ✓ OHP: ekran „W planie / Zamiennik” (partia, sprzęt, typ, zakres, przerwa), „Dostępne zamienniki · 4”, informacja „Zamiana dotyczy także kolejnych treningów tego dnia planu. Wykonane serie pozostają przy pierwotnym ćwiczeniu.” → „Zamieniono Wyciskanie żołnierskie (OHP) na Wyciskanie hantli siedząc.” Zamiana z powrotem → „5. Wyciskanie żołnierskie (OHP) · 25 kg × 9”. Sprzętowe „Wstecz” z wybranym innym zamiennikiem wraca bez zmiany |
| Karta „i” | ✓ „Dlaczego ten ciężar”, 3 punkty techniki, „Otwórz w Atlasie”, „Zamień ćwiczenie”; „Wstecz” zamyka arkusz (tekst: Drobne 2) |
| Dodaj ćwiczenie spoza planu | ✓ wyszukiwarka, zakładki Wszystkie / Ulubione / Ostatnie / Własne, „Własne ćwiczenie”, „Atlas ćwiczeń” |

## 2. Aktywna sesja (ćwiczenie spoza planu)

| Element | Wynik |
|---|---|
| Ekran serii | ✓ „Ćwiczenie spoza planu · Rozpiętki na maszynie (Butterfly) · Seria 1 · Cel: 25 kg × 11 · zakres 8–15”. „Zapisz serię 1” wyłączony, dopóki nie wybrano RIR („Wybierz RIR (zapas powtórzeń), aby zapisać serię.”); po RIR 2 „RPE 8” |
| Klawiatura | ✓ ciężar: numeryczna z przecinkiem i kropką (`inputType` 0x2002), powtórzenia: numeryczna (0x2) |
| Walidacja ciężaru | ✓ −5, puste, „1,2,3” → „Podaj ciężar w kg (0 dla ruchu z masą ciała).”, zapis wyłączony. 22,5 / 22.5 / 0 przyjęte. **99999 przyjęte** (Ważne 2) |
| Walidacja powtórzeń | ✓ 0, −1, 201, 500, puste → „Podaj liczbę powtórzeń (1–200).”, zapis wyłączony; 200 przyjęte |
| Przyciski +/− | ✓ 25 → +2,5 → 27,5 → −2,5 ×2 → 22,5; „22.5” + 2,5 → „25”; 1 − 2,5 → 0 (nie schodzi poniżej 0); puste + 2,5 → 2,5; powtórzenia 1 − 1 = 1, 200 + 1 = 200 |
| „Użyj zalecenia” | ✓ 12,5 × 5 → 7,5 × 11 (cel ćwiczenia z planu; sprawdzone bez zapisu) |
| Zapis serii 1 (przecinek) | ✓ 22,5 kg × 12, RIR 2 → „✓ Seria 1 · 22,5 kg × 12 · zapisano”, „Zapisano: Rozpiętki na maszynie (Butterfly) 22,5 kg × 12 (RIR 2).” Start sesji uruchomił szukanie H9 (powiadomienie „Wyszukiwanie pasa H9…”, po 3 próbach koniec i powiadomienie znika) |
| Przerwa | ✓ odliczanie 00:58 → 00:00 („Cel: 01:00”), potem „Przerwa zakończona”. **Jedyny sygnał:** wibracja dotykowa 29 ms o 15:06:31 (`dumpsys vibrator_manager`: `performHapticFeedback`, HEAVY_CLICK). Bez powiadomienia i dźwięku (Ważne 1) |
| „+30 s” / „Pomiń” | ✓ cel 01:00 → 01:30 (pozostało 01:18); „Pomiń” → 00:00 „Pominięto przerwę” |
| Wyjście i powrót | ✓ „Wstecz” → plan z „Kontynuuj trening”; Dziś → Trening wraca do ekranu serii, licznik przerwy liczył dalej |
| Ubicie aplikacji | ✓ `am force-stop` + ponowne uruchomienie: „Kontynuuj trening”, „Czas sesji · 04:03”, „Serie w tej sesji · 1”. Przycisk otwiera jednak przysiad z planu, nie ostatnie ćwiczenie (Drobne 6) |
| Zapis serii 2 (kropka) | ✓ „25.0” × 10, RIR 1 → „✓ Seria 2 · 25 kg × 10 · zapisano” |
| Zakończenie | ✓ „Zakończ trening” → „Podsumowanie treningu · 14.12.2026 · 15:05 · 8 min 1 s · Łączny tonaż 520 kg · Ukończone serie 2 · Powtórzenia 22 · Średnie RPE 8,5”. Liczby się zgadzają: 22,5×12 + 25×10 = 520; RIR 2/1 → RPE 8/9 |
| Rotacja planu | ✓ po zakończeniu dalej „Dzień 1 z 3 · Full Body A”, na Dziś bez zmian (`StrengthModule.kt:457` — rotacja tylko przy seriach z planu) |
| Usuwanie / anulowanie sesji | ✗ **nie da się.** Nie ma „Anuluj trening”, „Usuń sesję” ani usuwania serii. Długie przytrzymanie w historii otwiera podsumowanie, a „Edytuj ocenę i notatkę” to tylko energia 1–5 i notatka (Ważne 3) |

## 3. Historia

| Element | Wynik |
|---|---|
| Trening → Plan tygodnia i historia | ✓ „Historia sesji (1)” → „Sesja • 14.12.2026 15:05 (Zakończona) · Otwórz podsumowanie” (wiersz bez treści: Drobne 12) |
| Postępy → Historia | ✓ „Łączny tonaż 520 kg · Sesje siłowe · 1 · Serie · 2”, „Klatka piersiowa · 520 kg”, „8 min · Serie: 2 · 520 kg”; stuknięcie otwiera to samo podsumowanie |
| Serie tygodniowe | ✓ „Ostatnie 7 dni · 08.12–14.12”, „2 · Poprzednio 0 · zmiana +2”, rozbicie na partie |
| Filtr ćwiczenia | ✓ „Rozpiętki na maszynie (Butterfly)” → „Seria 1 · 22,5 kg × 12 powt.”, „Seria 2 · 25 kg × 10 powt.”; „Wyczyść filtr ćwiczenia” działa. Wykresu trendu przy 1 sesji nie ma |
| Edycja / usuwanie | ✗ brak (jak wyżej) |

## 4. Atlas i własne ćwiczenia

| Element | Wynik |
|---|---|
| Wyszukiwanie | ✓ „wiosło” → „Katalog (po polsku) · 3” (sztangą w opadzie, hantlem jednorącz, z plecakiem); „Pełna baza (870+, nazwy angielskie)”: „Brak wyników w pełnej bazie.”, zgodnie z podpowiedzią „po angielsku w pełnej bazie” |
| Filtry | ✓ partie i sprzęt, licznik „Zastosuj · wyniki: 44” → po „Barki” + „Hantle” 38 → katalog 2 (Wyciskanie hantli siedząc, Wznosy hantli bokiem) + angielskie z pełnej bazy; „Wyczyść filtry” → 44 |
| Karta ćwiczenia | ✓ partia, typ, zakres, przerwa, sprzęt, mięśnie, „Podział objętości”, animacja, „Wideo (YT)”, 3 wskazówki, „Jak wykonać”, zastrzeżenie o bólu i lekarzu, zamienniki, „Użyj w treningu”, ulubione |
| Własne w Atlasie | ✓ „Własne ćwiczenia”: oba własne, zgodnie z wyborem ćwiczenia |
| Formularz „Nowe ćwiczenie”: walidacja | ✓ pusta nazwa → oba przyciski zapisu wyłączone; „Pompki” → „! Ćwiczenie o tej nazwie jest już na liście.”; ciężar −5 → „! Ciężar musi być liczbą równą lub większą od zera.”; powtórzenia 0 / 300 → „! Liczba powtórzeń musi być w zakresie 1–200.”; serie 0 / 100, przerwa 0 / 4000 → „! Liczba serii: 1–99. Przerwa: 1–3600 s.” (przy polu); tempo „abc” → czerwone pole i podpowiedź; zapis wyłączony w każdym błędnym przypadku; 12,5 i 12.5 przyjęte |
| Edycja „Testowe wyciskanieR” | ✓ duplikat „Pompki” → ostrzeżenie, „Zapisz zmiany” wyłączony; pusta nazwa → wyłączony. „Anuluj” bez zapisu, nazwa bez zmian |
| Usuwanie własnego ćwiczenia | ✗ **nie ma** (Ważne 5) |
| „Wstecz” w wypełnionym formularzu | ✗ porzuca dane bez pytania (Ważne 6) |

## 5. Cardio i GPS

| Element | Wynik |
|---|---|
| Bez H9 | ✓ „! Brak aktualnego sygnału z pasa H9”, tętno „—” |
| Strefy | ✓ „Cel strefy 2: 123–137 bpm”; wyjaśnienie: „Tętno spoczynkowe 64 bpm z ustawień… 0 z 3 potrzebnych do wyliczenia mediany”, „HRmax 181 bpm · wzór Tanaka · oszacowanie celu metodą Karvonena (50–62% rezerwy)” |
| Bieżnia: walidacja | ✓ prędkość −1 / 0 / 50, nachylenie −5 / 40, tętno 0 / 49 / 300, puste tętno → „Podaj prędkość (0,5–25 km/h), nachylenie (0–30%) oraz śr. tętno (50–220 bpm).”, nic nie zapisane. **Nachylenie „6,,0” zapisane jako 0,0%** (Ważne 4) |
| Bieżnia: zapis i usunięcie | ✓ „Zapisano sesję (5,5 km/h, 0,0%, 130 bpm) ✓”, wiersz „2026-12-14 · 5,5 km/h · 0,0% · 130 bpm”, „Usuń” usuwa wpis; po ponownym otwarciu lista pusta (Drobne 11) |
| GPS: start | ✓ „Sesja w toku”, „Dokładność: ±13,1 m · Prędkość: 0,0 km/h”, czas 00:00:29, powiadomienie „Sesja GPS trwa” (tekst: Drobne 3) + szukanie H9; ikona lokalizacji w pasku |
| GPS: „Wstecz” i powrót | ✓ „Wstecz” → Siła (sesja trwa); powrót do Cardio → „Sesja w toku · 00:01:10” |
| GPS: zakończenie | ✓ „Zakończ GPS” → powiadomienie GPS znika, usługa zatrzymana (`dumpsys activity services` pusto). Szukanie H9 trwa dalej ok. 1,5 min i samo wygasa (Drobne 14) |
| GPS: usunięcie | ✓ „Ostatnie sesje (1)” → „14.12.2026 15:48 • 1 min • 0,00 km” → „Usuń” → „Usunąć sesję i jej ślad GPS? Tej operacji nie można cofnąć.” → „Brak zapisanych sesji.” |
| Powiadomienia na koniec | ✓ brak powiadomień aplikacji |

## 6. Logi, wygląd, dostępność, „Wstecz”

- **Logcat** (filtr bez kluczy, po PID aplikacji):
  - brak wyjątków, `FATAL` i `E/BioOS`; tylko systemowe `W/HWUI Image decoding logging dropped!` (kafelki mapy) i komunikaty sterownika grafiki;
  - `BioLog`: tylko H9 („start łączenia”, „próba 1/2… nie udało się połączyć w 30 s”, „przerwano szukanie po 3 próbach”), dwa razy;
  - zapis serii, koniec sesji i start/stop/usunięcie GPS nie zostawiają wpisu (Drobne 15).
- **Wygląd:**
  - ciemny styl BioOS, zielony akcent i czytelne karty na Sile, w serii, podsumowaniu, Atlasie i historii;
  - karta Cardio odstaje (Drobne 13);
  - nie widać obciętych tekstów (dłuższe nazwy zawijają się do 2 linii).
- **Dostępność:**
  - na Sile i Cardio brak klikalnych elementów bez etykiety;
  - ikony mają opisy („Informacje: …”, „Zamień: …”, „Zmniejsz/Zwiększ: Obciążenie (kg)”, „Edytuj nazwę ćwiczenia”, „Dodaj do ulubionych”, „Wróć do planu dnia”).
- **Sprzętowe „Wstecz”:**
  - działa przewidywalnie na: arkusz „i” → plan, ekran zamiany → plan (bez zmiany), seria → plan, podsumowanie → historia, Cardio → Siła → Dziś;
  - wyjątki: Drobne 9 i 10.

## 7. Sprzątanie i stan końcowy

- **Usunięte:**
  - testowa sesja GPS (14.12.2026 15:48, 1 min, 0,00 km) — „Brak zapisanych sesji.”;
  - testowy wpis bieżni (5,5 km/h, 0,0%, 130 bpm) — lista pusta, wrócił tekst „… albo zapisz 1 sesję poniżej”.
- **Przywrócone:**
  - zamiana OHP ↔ hantle siedząc;
  - „Słabszy dzień” wyłączony (przysiad 47,5 kg);
  - wybrany dzień 1;
  - limit 75 min (23 serie, ~74 min);
  - filtry Atlasu i filtr ćwiczenia w Postępach wyczyszczone.
- **Niczego nie zapisano w:** formularzach własnych ćwiczeń (żadne nowe nie powstało, „Testowe wyciskanieR” bez zmian), ocenie i notatce sesji, ulubionych.
- **ZOSTAJE NA STAŁE (nie da się usunąć):** sesja siłowa **14.12.2026 15:05, 8 min 1 s**: Rozpiętki na maszynie (Butterfly), 22,5 kg × 12 (RIR 2) i 25 kg × 10 (RIR 1).
  - Gdzie ją widać:
    - Trening → „Historia sesji (1)”;
    - Postępy → Historia (1 sesja, 520 kg, klatka 2 serie w „Serie tygodniowe”);
    - Butterfly w „Ostatnie”;
    - przyszłe zalecenie ciężaru dla Butterfly liczone z tej sesji.
  - Rotacja planu (dalej „Dzień 1 z 3”) i progresja ćwiczeń z planu są nietknięte.
  - Jedyna droga usunięcia to „Resetuj historię trenera”. Kasuje on też plan, blok, korekty objętości, raporty check-in oraz poranne pomiary HRV i gotowości (`BioDao.resetTrainerHistory`), więc **nie został użyty**.
- **Stan telefonu:** H9 rozłączony, brak powiadomień aplikacji, brak działających usług aplikacji.

## 8. Uwagi

### Krytyczne

Brak.

### Ważne

1. **Koniec przerwy widać tylko na włączonym ekranie aplikacji.**
   - **Reprodukcja:** zapis serii → odliczanie 60 s.
   - **Wynik:** o 15:06:31 jedyny sygnał to wibracja dotykowa 29 ms (`dumpsys vibrator_manager`: `performHapticFeedback`, HEAVY_CLICK). Nie ma powiadomienia ani dźwięku.
   - **Przyczyna:** sygnał to `LaunchedEffect` + `view.performHapticFeedback(LONG_PRESS)` w kompozycji (`StrengthModule.kt:303–309`). Przy aplikacji w tle albo zgaszonym ekranie (telefon w kieszeni, na ławce) sygnału nie będzie wcale. To wniosek z kodu; na telefonie tego przypadku nie sprawdzano, bo wymagałby trzeciej serii.
   - CLAUDE.md: „Trening live: timer przerw (powiadomienie, wibracja)”.
   - **Propozycja:** alarm przerwy przez `AlarmManager` z neutralnym powiadomieniem i wyraźną wibracją, jak minutniki w trybie gotowania (decyzja 40).
2. **Brak górnej granicy ciężaru serii.**
   - **Reprodukcja:** ciężar 99999, powtórzenia 11, RIR 2.
   - **Wynik:** „Zapisz serię 1” aktywny, brak ostrzeżenia.
   - **Przyczyna:** `SetEntry.validate` sprawdza tylko `kg < 0` (`SetEntry.kt:27`).
   - Literówka (np. 225 zamiast 22,5) trafi na stałe do tonażu, historii i progresji, a poprawić jej nie można (pkt 3).
   - **Propozycja:** rozsądny limit (np. ≤ 500 kg) i ostrzeżenie „to ponad 2× zalecenia — zapisać?”.
3. **Nie da się poprawić ani usunąć serii lub sesji siłowej.**
   - **Stan:**
     - w bazie jest tylko `DELETE … WHERE type = 'CARDIO_GPS'` dla jednej sesji (`BioDao.kt:54`) i globalny reset;
     - podsumowanie pozwala edytować tylko energię i notatkę;
     - „Zakończ trening” działa od razu, bez potwierdzenia i bez „Anuluj trening”.
   - Pomyłkowa seria, sesja założona przez przypadek albo test zostają na zawsze. Jedyne wyjście to „Resetuj historię trenera”, który kasuje też plan, blok i poranne pomiary.
   - **Propozycja:**
     - „Cofnij ostatnią serię” w trakcie sesji;
     - edycja ciężaru, powtórzeń i RIR serii;
     - „Usuń sesję” z potwierdzeniem, jak w GPS.
4. **Bieżnia: nieczytelne nachylenie zapisuje się po cichu jako 0%.**
   - **Reprodukcja:** prędkość 5,5, nachylenie „6,,0”, tętno 130 → „Zapisz sesję bieżni do autopilota”.
   - **Wynik:** „Zapisano sesję (5,5 km/h, 0,0%, 130 bpm) ✓”. Autopilot od razu proponuje „Następna sesja: 5,5 km/h · nachylenie 0,0%”.
   - **Przyczyna:** `inclineText…toDoubleOrNull() ?: 0.0` (`TreadmillSectionCard.kt:203`).
   - **Propozycja:** puste pole = 0%, ale tekst nie do odczytania = błąd walidacji, jak dla prędkości.
   - Wpis testowy usunięty.
5. **Własnego ćwiczenia nie da się usunąć.**
   - `CustomExerciseLibrary` ma tylko `add`/`save`; formularz edycji ma „Zapisz zmiany” i „Anuluj”.
   - Ćwiczenie utworzone przez pomyłkę zostaje na zawsze w „Własne” i w Atlasie. Przykład: „Testowe wyciskanieR”, które było na liście już przed tym testem.
   - **Propozycja:** „Usuń ćwiczenie” z potwierdzeniem. Serie w historii zostają pod nazwą.
6. **„Wstecz” w formularzu własnego ćwiczenia porzuca dane bez pytania.**
   - **Reprodukcja:** „Nowe ćwiczenie” → nazwa „Wiosłowanie testowe”, ciężar 12,5, powtórzenia 10, serie 3, przerwa 90 → sprzętowe „Wstecz”.
   - **Wynik:** powrót do wyboru ćwiczenia, wszystko stracone (`BackHandler(onBack = onBack)`, `CustomExerciseForm.kt`).
   - Etap 10 dodał okno „Niezapisane zmiany” dla poranka; tu go brakuje.
   - **Propozycja:** to samo okno [Odrzuć / Zostań / Zapisz].

### Drobne

1. **Odmiana „serii”.**
   - „Dopasowano do limitu 75 min (−4 serii; …)” → „−4 serie” (`NewTrainingPlan.kt:82`).
   - Na Dziś nadal „7 ćwiczeń, 23 serii” (zgłoszone w Etapie 10, uwaga 1).
2. **Karta „Dlaczego ten ciężar”.**
   - „(47.5 kg)” z kropką: `Progression.kt:160`, `Locale.US`.
   - „Po sesji dobierzemy ciężar z Twojego wyniku” w pierwszej osobie (`Progression.kt:85`, decyzja 29).
3. **Powiadomienie GPS w pierwszej osobie:** „Zapisuję trasę i tętno. Zakończ w zakładce Cardio.” (`GpsForegroundService.kt:66`, decyzja 29).
4. **Limit 45 min przekroczony.** „Dopasowano do limitu 45 min (−13 serii…)”, a „Szac. czas: ~48 min” (14 serii = 2 na ćwiczenie). Lepiej: „Nie mieści się w 45 min (minimum 2 serie na ćwiczenie) — ok. 48 min”.
5. **Dziś w trakcie sesji pokazuje „Zacznij trening”.** Trening pokazuje „Kontynuuj trening”. Prowadzi do planu i nie zakłada nowej sesji, różni się tylko etykieta (`NewTodayScreen.kt:163`).
6. **„Kontynuuj trening” otwiera pierwsze niedokończone ćwiczenie planu.**
   - Po serii spoza planu otwiera przysiad 47,5 kg × 9 z wypełnionymi polami, a nie ostatnio wykonywane ćwiczenie (`StrengthModule.kt:529–533`).
   - Łatwo zapisać serię na złym ćwiczeniu.
7. **Plan dnia w trakcie sesji nie pokazuje ćwiczenia spoza planu ani czasu sesji.** Widać je dopiero na ekranie serii.
8. **Kropka zostaje w polu.** Ciężar wpisany z kropką zostaje w polu następnej serii jako „25.0”; zapis jest poprawny: „25 kg”.
9. **Atlas: „Wstecz” przy otwartej karcie ćwiczenia zamyka cały Atlas.** Na planie „Wstecz” zamyka tylko arkusz „i”.
10. **„Wstecz” przechodzi przez podzakładki.** Po przejściu Cardio → Siła „Wstecz” wraca najpierw do Cardio, dopiero potem do Dziś.
11. **Bieżnia: wpisy.**
    - Data wpisu „2026-12-14” zamiast dd.mm.rrrr (decyzja 51).
    - „Usuń” bez potwierdzenia (GPS je ma).
    - Po usunięciu zostaje nieaktualne „Zapisano sesję (…) ✓”.
12. **Historia sesji w Treningu bez treści.** Wiersz to tylko „Sesja • 14.12.2026 15:05 (Zakończona)”, bez ćwiczeń, czasu i tonażu. Postępy → Historia pokazuje „8 min · Serie: 2 · 520 kg”.
13. **Karta Cardio w innym stylu niż reszta.** Niebieskie teksty (`DataBlue`) w nagłówku i strefie, różne rozmiary (duże, pogrubione „Proponowany zakres: …” obok drobnego tekstu).
14. **Mapa przejmuje przewijanie.** Na dole Cardio przesunięcie palcem po mapie przesuwa mapę, a nie stronę. Do „Śledzenie pozycji” i „Ostatnie sesje (N)” trzeba przewijać przy krawędzi ekranu.
15. **Szukanie H9 po zakończeniu GPS.** Szukanie uruchomione razem z sesją GPS (i z pierwszą serią siłową) trwa po jej zakończeniu ok. 1,5 min z powiadomieniem. Samo wygasa po 3 próbach.
16. **Brak wpisów `BioLog`** dla zapisu serii, końca sesji, startu, stopu i usunięcia GPS oraz zapisu i usunięcia wpisu bieżni.
17. **Tempo bez komunikatu.** Przy błędnym tempie w formularzu własnego ćwiczenia jest tylko czerwone pole i podpowiedź; inne pola mają komunikat „! …”.
18. **„Przerwa przed serią: 0 s”** przy pierwszej serii sesji (powinno być „—”, `ActiveSetScreen.kt:99`).
19. **0 kg przechodzi przy ćwiczeniu na maszynie** (podpowiedź „0 dla ruchu z masą ciała”). Do rozważenia ostrzeżenie dla ćwiczeń z obciążeniem.

## Co działa dobrze

- **Plan dnia:** czytelna kolejność, serie, ciężary, zakresy i przerwy; limit czasu przelicza serie; liczby zgodne z Dziś; podgląd innych dni nie rusza rotacji.
- **„Słabszy dzień” i zamiana:**
  - −10% od razu;
  - przy zamianie porównanie „W planie / Zamiennik”, jasna informacja o skutkach, powrót jednym ruchem.
- **Ekran serii:**
  - właściwe klawiatury, przecinek i kropka;
  - +/− z granicami;
  - pełna walidacja z komunikatem przy polu, RIR wymagany, RPE widoczne;
  - „Użyj zalecenia”.
- **Odporność sesji:** przetrwała wyjście na Dziś i ubicie procesu; licznik przerwy liczy w tle; seria spoza planu nie przesuwa rotacji.
- **Podsumowanie i historia:** poprawny tonaż, powtórzenia i RPE; Postępy z podziałem na partie, seriami tygodniowymi i filtrem ćwiczenia.
- **Atlas:**
  - wyszukiwanie po polsku;
  - filtry z licznikiem wyników;
  - bogata karta ćwiczenia z zastrzeżeniem medycznym;
  - formularz własnego ćwiczenia z kompletną walidacją, także duplikatu nazwy w edycji.
- **Cardio:**
  - jasny stan bez H9 i wyjaśnione strefy (Tanaka, Karvonen, tętno spoczynkowe);
  - walidacja bieżni z zakresami;
  - sesja GPS: start, zakończenie i usuwanie z potwierdzeniem, bez zalegających powiadomień i usług.
- **Stabilność i dostępność:** brak wyjątków; opisane ikony; H9 kończy szukanie po 3 próbach z czytelnym logiem.

## NIE sprawdzono na telefonie

- **Sygnału końca przerwy przy aplikacji w tle i zgaszonym ekranie.** Wniosek z kodu (Ważne 1); trzecia seria wykraczała poza uzgodniony zakres.
- **Serii na ćwiczeniu z planu.** Nie sprawdzono rotacji dnia po zakończeniu ani progresji ciężaru po sesji — świadomie, żeby nie zmieniać planu i progresji użytkownika.
- **Zapisu i edycji własnego ćwiczenia** (tylko walidacja: brak usuwania).
- **Danych, których nie ma na telefonie:**
  - wykresu trendu ćwiczenia (wymaga ≥ 2 sesji);
  - prawdziwego tętna z H9 (pas niedostępny): czasu w strefach, HRR60, alarmu wysokiego tętna, „Trener live” z danymi;
  - bieżni FTMS (brak urządzenia).
- **GPS:**
  - trasy i dystansu na zewnątrz (test w pomieszczeniu: ±13,1 m, 0,00 km);
  - zachowania przy wyłączonej lokalizacji i bez zgody na lokalizację: zgoda przyznana, a ustawień telefonu nie zmieniano.
- **Ustawień planu:** dziennego korektora objętości (HRV / sen; wyłączony, brak danych HRV) i „Wygeneruj plan od nowa”.
- **Zmiany nazwy ćwiczenia ołówkiem na ekranie serii** (otwarte i zamknięte bez zmiany).
- **Dostępności systemowej:** dużej czcionki, TalkBacka i gestu „wstecz” z podglądem (sprawdzane tylko sprzętowe i ekranowe „Wstecz”).
