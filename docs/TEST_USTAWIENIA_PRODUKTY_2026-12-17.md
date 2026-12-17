# Test użytkowy: Ustawienia oraz Produkty / Moje dania (`main` = `a0bcb71`)

**Kiedy:** 17.12.2026, 16:25–16:58.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`, „Rewizja kodu: a0bcb71”, schemat bazy v37, APK zbudowane z `main` (kompilacja 2026-12-17 15:28).

**Tryb:** test bezpieczny.
- Bez zapisu profilu, ustawień tętna, kluczy, modeli, przełączników i przypomnień.
- Eksporty tylko do systemowego okna zapisu, potem anulowane. Przywracania kopii i resetu trenera nie uruchamiano.
- Tymczasowy produkt i danie utworzone, sprawdzone i usunięte.
- Jedno wywołanie AI („Testuj połączenie”).

## Podsumowanie

| Kategoria | Liczba |
|---|---|
| Krytyczne | 0 |
| Ważne | 4 |
| Drobne | 22 |

## Krytyczne

Brak.

## Ważne

1. **„Jakie dane idą do AI” jest niepełne, a w jednym miejscu mylące** (decyzja 26).
   - **Kuchnia:** ekran mówi „w Kuchni nagrywanie odbywa się lokalnie w aplikacji”. Pozycja „Asystent kuchenny” wymienia tylko tekst wiadomości.
     - Nagranie jest jednak wysyłane do dostawcy rozpoznawania mowy: Gemini albo Whisper w Groq (`SpeechToText`, `AiSpeech`).
     - Ustawienia → Głos mówią to wprost: „Podczas rozmowy dźwięk trafia do dostawcy rozpoznawania mowy.”
   - **Brakujące pozycje** (ścieżki istnieją w kodzie `main`):
     - zdjęcia etykiety; formularz „Nowy produkt” sam informuje, że zdjęcie idzie do dostawcy AI (`labelMultiPhotoPrompt` i in.);
     - tekst strony przy imporcie przepisu z linku oraz tłumaczenie przepisu obcojęzycznego (`RecipeImportService`, `HttpPageFetcher`, `TranslationGuard`); pozycja „Przepis…” mówi tylko „Wklejony przepis”, „w Diecie”;
     - nazwa (i marka) produktu wysyłana do szacunku AI: wartości (`AiEstimatePrompts`), waga sztuki, mikroelementy („Uzupełnij mikro moich produktów”, `MicroFillService`);
     - propozycja przepisu w czacie Kuchni (`RecipeProposalPrompts`).
   - **Propozycja:**
     - poprawić zdanie o Kuchni: „nagranie trafia do dostawcy rozpoznawania mowy wybranego w Ustawieniach → Głos”;
     - dodać brakujące pozycje do `AiDataCatalog`;
     - rozszerzyć test porównujący katalog z faktycznymi wywołaniami poza Trenera.

2. **Na ekranie „Tętno i kalorie” są dwie różne „strefy 2”.**
   - W tabeli pięciu stref „Z2 · Baza tlenowa 60–70% HRR” to **134–145 bpm**, wyróżnione na niebiesko.
   - Kilka centymetrów niżej „Strefa 2 · Karvonen” to **123–137 bpm**, też niebieskie. Zapisany zakres i alert „Wyjście z Z2 podczas cardio” używają 123–137.
   - Tekst nad tabelą wyjaśnia różnicę („Twój cel cardio Strefy 2 używa Karvonena 50–62% HRR”), ale wizualnie są to dwie sprzeczne strefy 2. Ten sam układ ma ekran „Wybierz wzór HRmax”.
   - **Ryzyko:** trening cardio w złym zakresie.
   - **Propozycja:** nazwać cel inaczej (np. „Zakres treningowy · Karvonen 50–62%”) i wyróżniać w tabeli zakres celu zamiast wiersza Z2.

3. **Własny produkt z niespójnymi liczbami zapisuje się bez pytania.**
   - Wpisano 500 kcal przy B 10 g, T 5 g, W 20 g (z makro ok. 165 kcal) i zaznaczono „Liczby sprawdzone z opakowaniem”.
   - „Zapisz produkt” od razu zapisało produkt. Ostrzeżenie przyszło dopiero po zapisie: „Zapisano: testowy produkt bioos. ⚠ Liczby się nie zgadzają: 500 kcal, ale makro (B/W/T) dają ok. 165 kcal (różnica 67%) — sprawdź.”
   - Karta zapisanego produktu (500 kcal, „własny”) **nie ma żadnego znacznika** niezgodności.
   - **Skutek:** literówka w kcal (np. 500 zamiast 150) trafia do dań i sum dnia jako wartość potwierdzona. `ProductValidation` traktuje niezgodność tylko jako ostrzeżenie, a UI pokazuje je po fakcie.
   - **Propozycja:** ostrzeżenie przed zapisem z drugim przyciskiem „Zapisz mimo to” oraz „!” na karcie produktu przy `Estimates.macroMismatch`.

4. **„Resetuj historię trenera” jest nieodwracalny, bez migawki i z mylącym opisem.** Ustalone z kodu; na telefonie otwarto tylko okno i anulowano.
   - **Co usuwa** (`BioOsApp.resetTrainerHistory`, `resetTrainerHistory` w DAO): wszystkie sesje siłowe **i cardio (GPS)**, plan, blok, korekty objętości, raporty check-in i poranne HRV/gotowość.
   - **Ukryty skutek:** po cichu zeruje ręczną korektę kcal (`calorieAdjustmentKcal = null`); okno o tym nie wspomina.
   - **Opis:** karta nazywa to „historycznymi wskazówkami dla trenera”.
   - **Przyciski:** „Anuluj” i „Resetuj historię” mają identyczny zielony styl; karta resetu stoi na samej górze ekranu.
   - **Brak migawki:** przywracanie kopii SQLite ma migawkę i „Cofnij”, reset nie ma.
   - **Stan na tym telefonie:** kopie automatyczne są wyłączone („Folder · —”), a ostatni ręczny zapis bazy pochodzi z 08.12.2026 21:01. Jedno pomyłkowe potwierdzenie oznacza trwałą utratę historii treningów.
   - **Propozycja:** automatyczna kopia/migawka przed resetem (jak `DbBackup`), przycisk w kolorze ostrzegawczym oraz wymienienie w oknie cardio i korekty kcal.

## Drobne

1. **Dolny pasek w Ustawieniach** podświetla „DZIŚ”, także po wejściu z Diety.
2. **Komunikat błędu na ekranie „Tętno i kalorie”.** „! Górny próg strefy 2 musi być wyższy od dolnego.” pojawia się pod przyciskiem „Zapisz ustawienia”, częściowo pod dolnym paskiem; trzeba przewinąć. Błędne pole nie jest oznaczone.
3. **Etykieta „HRmax (BPM, opcjonalnie…)”** pisze BPM wielkimi literami; w reszcie aplikacji jest „bpm”.
4. **Ekran Głos** pokazuje techniczny identyfikator: „Wybrany głos: pl-pl-x-oda-local”.
5. **„Groq (Darmowy)”** to twierdzenie o cenniku dostawcy; decyzja 26 wyklucza twierdzenia o politykach dostawców.
6. **Edytor klucza API:** „Zmiany zapisują się od razu. Puste pole usuwa klucz.” Przypadkowe wyczyszczenie pola kasuje klucz bez potwierdzenia i bez cofnięcia.
7. **Podtytuł „Kopia zapasowa i eksport”** („Katalog produktów · eksport danych do CSV”) nie wspomina o kopii bazy, kopiach automatycznych ani przywracaniu.
8. **„Przywróć kopię SQLite”** stoi między kartami eksportu, w tym samym neutralnym stylu. Dalsze okno jest dobrze zabezpieczone, ale sam przycisk nie wyróżnia się jako operacja zastępująca dane.
9. **„Włącz kopie automatyczne”** jest nieaktywne bez wybranego folderu, a ekran nie wyjaśnia dlaczego.
10. **Nazwy plików eksportu są niespójne:**
    - „GPT-BioOS-20261217-163519.sqlite”;
    - „bioos_produkty_20261217.json”;
    - „dieta_dziennik.csv” (bez daty, więc kolejne eksporty dostaną „(1)”).
11. **Licencje w pliku „Baza produktów”** (`ProductsFile`) wymieniają tylko OFF i USDA. Produkty przejęte z Matvaretabellen lub CIQUAL (`ProductSource.MATVARE` i `CIQUAL`, CC BY 4.0) mogą trafić do pliku bez wymaganej atrybucji.
12. **Stare i niespójne nazwy:** wersja „5.0.0-BIOGem-PRO-GPT” (decyzja 84: w UI „BioOS”), nagłówek „POWIADOMIENIE GPT BIOOS” w przypomnieniach.
13. **Dokument CIQUAL** jest bez polskich znaków („Zrodlo”, „Wlasciciel”, „glownie”, „wybor pol”) i pokazuje wewnętrzną notatkę „CYTOWANIE (do potwierdzenia ze strony ANSES…)”.
14. **Daty ISO w UI:** „Uwzględniono zmiany OFF do 2026-12-14” (Produkty → Więcej) i „zrzut z 2026-11-22” (Źródła i licencje). Decyzja 51 wymaga dd.mm.rrrr.
15. **Dwie liczby dla polskiej bazy OFF:** Produkty → Więcej pokazuje „Produktów: 23601”, a „O aplikacji” „21967 produktów OK, 1015 z ostrzeżeniem” (razem 22 982). Brak wyjaśnienia (prawdopodobnie tygodniowe aktualizacje).
16. **Brak stanu baz referencyjnych.**
    - USDA SR (7793), Matvaretabellen (2114) i CIQUAL (2294) nie mają nigdzie liczby pozycji ani stanu; widać tylko licencje.
    - „Importuj bazę startową (USDA)” opisuje „~70 podstawowych produktów”, co myli obok pełnego katalogu.
    - Podtytuł „Produkty i preferencje: … źródła danych” obiecuje źródła, których ta strona nie pokazuje.
17. **Angielskie nazwy w UI:**
    - na liście Twoich produktów „Bread, protein (includes gluten)”;
    - w propozycjach z dziennika poprawek „„Banan” → Bananas, raw”.
18. **Pływające przyciski** „Skanuj kod” i „+ Dodaj własny” w Produktach zasłaniają „Usuń” na karcie produktu oraz „Sprawdź w Open Food Facts”.
19. **Przyciski akcji wyglądają jak stany.**
    - „✓ Zjedzone” na świeżo utworzonym daniu i „✓ Dodaj ze zdjęć” mają ikonę ✓ i zielony styl jak zaznaczony wybór.
    - „! Sprawdzone” na karcie produktu wygląda jak status, a to akcja potwierdzenia.
20. **Formularz produktu:** błąd „Kalorie na 100 g: od 0 do 905.” pojawia się pod polami, a pole kcal nie jest oznaczone na czerwono.
21. **Karta dania** podaje białko na porcję („B 10 g/porcję”), ale kcal tylko dla całości (330 kcal dla 2 porcji).
22. **Systemowe „Wstecz” zamyka formularz „Nowe danie” bez pytania.** Sprawdzone na pustym formularzu, bez straty danych. Zachowanie przy wpisanych danych NIE sprawdzone.

## Co działa dobrze

- **Ustawienia, ekran główny:**
  - czytelna hierarchia (Profil → Biometria i trening → Dieta i kuchnia → Urządzenia → System), spójny ciemny styl BioOS;
  - wiersze nawigacji o wysokości co najmniej 64 dp z opisem;
  - strzałka „Wstecz” i systemowe „Wstecz” wracają do listy;
  - w „Interfejs i aplikacja” widać wersję, datę kompilacji, „Rewizja kodu: a0bcb71” i „Schemat bazy: v37”.
- **Profil:**
  - zapis tylko przyciskiem; bez zmian jest „Brak zmian do zapisania.” i nieaktywne „Zapisz profil”;
  - walidacja na żywo: puste pole daje „! Podaj wiek (liczba całkowita).”, 5 i 500 dają „! Wiek: 18–80 lat.”; sekcja z błędem dostaje „!” i kolor ostrzegawczy, zapis jest zablokowany;
  - po przywróceniu wartości wszystko wraca do stanu wyjściowego.
- **Tętno:**
  - wzory HRmax policzone poprawnie dla 38 lat: Tanaka 181, Gellish 180, Fox i Haskell 182, Nes/HUNT 187 bpm; rezerwa tętna 117 bpm;
  - przy dolnym progu wyższym od górnego zapis jest odrzucany.
- **AI i prywatność:**
  - pełny klucz nie pojawia się nigdzie: status „Klucz API zapisany”, pole edycji z kropkami;
  - w logcat 0× „AIza” i 0 linii „key=” z procesu aplikacji (115 takich linii pochodzi z SQLite, klawiatury i usług Google);
  - „Testuj połączenie”: „Działa: Google Gemini / gemini-3.1-flash-lite odpowiedział w 815 ms”, 17/17 tokenów;
  - katalog danych obejmuje „Dodaj głosem” (z uwagą o rozpoznawaniu mowy Google) i „Wiele z foto”, ma sekcję „Czego NIE wysyłamy” i neutralny opis zasad dostawców.
- **Kopie i eksport:**
  - anulowanie systemowego okna zapisu niczego nie zapisuje (ani pliku, ani znacznika „Ostatni zapis”);
  - eksport produktów oferuje JSON lub plik szyfrowany AES-256;
  - przywracanie bazy (z kodu) ma podgląd zmian, potwierdzenie „Potwierdzam zastąpienie danych”, migawkę i „Cofnij ostatnie przywrócenie”.
- **Źródła i licencje:** pełne atrybucje:
  - OFF z datą zrzutu, commitem i liczbami;
  - USDA (CC0);
  - Matvaretabellen z wymaganym cytowaniem;
  - CIQUAL (DOI, CC BY 4.0);
  - PoliMorf/Morfologik;
  - dokumenty otwierają się w oknie z przewijaniem.
- **Przypomnienia:** stan uprawnień systemowych (powiadomienia dozwolone, praca w tle bez ograniczeń), instrukcja vivo i diagnostyka alarmów.
- **Produkty:**
  - twarda walidacja (kcal > 905), blokada zapisu bez „Liczby sprawdzone z opakowaniem”, ponowne potwierdzenie przy edycji;
  - wyszukiwanie po nazwie, edycja (500 → 165 kcal) i usuwanie z oknem „Usunąć produkt? … Wpisy w dzienniku żywienia zostają bez zmian.”;
  - „Pokaż wszystkie (91)” z „Wróć” i działającym systemowym „Wstecz”;
  - karty pokazują źródło, „do potwierdzenia !”, „mikro: X/15”, kod i pozycję źródłową USDA;
  - przyciski akcji mają ok. 55 dp; ikony mają opisy dostępności („Skanuj kod kreskowy produktu”, „Dodaj własny produkt”, „Zamknij wybór produktu”, „Aparat: skan kodu albo zdjęcia etykiety”);
  - ręczne dodanie produktu nie uruchamia uzupełniania mikro w tle; `requestMicroFill` wywołuje tylko Kuchnia.
- **Moje dania:**
  - walidacja: „Podaj nazwę (min. 2 znaki).”, „Uzupełnij produkt i gramy dla: testowy produkt bioos.”;
  - wspólny pasek wyboru produktu („Edytujesz: nowy składnik”);
  - sumy liczone poprawnie: 200 g × 165 kcal/100 g = 330 kcal, B 20 g; po edycji 300 g = 495 kcal, B 30 g;
  - usuwanie z oknem „Usunąć „testowe danie bioos”? Wpisy w dzienniku zostają bez zmian.”, a lista wraca do „Nie masz jeszcze dań…”.
- **Zakładki** Produkty | Moje dania | Moje przepisy przełączają się bez utraty stanu.

## Stan końcowy

| Obszar | Przed testem | Po teście |
|---|---|---|
| Profil | Masa, 80,0 → 82,0 kg, 198 cm, 38 lat, M, 4 dni, Siłownia | bez zmian (nic nie zapisano) |
| Tętno | HRmax 181 (Tanaka), strefa 2 123–137, spoczynkowe 64, przerwa 118, alert 155, korekta kcal pusta | bez zmian (przy błędnych wartościach zapis odrzucony, pola przywrócone) |
| AI | Google Gemini, gemini-3.1-flash-lite, klucz zapisany, bez klucza Groq | bez zmian |
| Kopia bazy | ostatni zapis 08.12.2026 21:01 · SQLITE · 2,40 MB · 7898 wpisów; kopie automatyczne wyłączone (folder —) | bez zmian |
| Pliki `/sdcard/Download`, `/sdcard/Documents` | 155 / 7 wpisów, skróty listingów `ca4caf3b044e` / `c9e71b1ca7b9` | identyczne (żaden eksport nie zapisał pliku) |
| Produkty | 90 | 90 (testowy produkt dodany, edytowany, usunięty) |
| Moje dania / przepisy | 0 / 1 („Ciapkapusta”) | 0 / 1 (testowe danie dodane, edytowane, usunięte) |
| Dziennik 17.12 | pusty | pusty |
| Alarmy / powiadomienia / usługi aplikacji | 0 / 0 / 0 | 0 / 0 / 0 |
| Logcat | — | 0× „AIza”, 0× „key=” z aplikacji, 0× FATAL, błędy E tylko `qdgralloc` (sterownik grafiki) |

- **Wywołania AI:** 1 („Testuj połączenie”, Gemini, kluczem użytkownika).
- **Nieruszane:** reset trenera, przywracanie kopii, „Uzupełnij mikro”, „Zapamiętaj jako domyślne”, przełączniki stref, przypomnienia, wyszukiwanie online, „Pokaż” klucza, wybór dostawcy i modeli.
- **Na vivo zostaje APK z `main` (`a0bcb71`).** Sekcje „Więcej” w Produktach i w Dzienniku są zwinięte.
- **Skrót listingu** to md5 wyjścia `ls -la`; nazw plików użytkownika nie zapisywano.

## Czego nie sprawdzono

- **Blokady PIN i przełącznika trybu interfejsu.** W aplikacji (`main` `a0bcb71`) ich nie ma:
  - „Interfejs i aplikacja” zawiera tylko reset trenera, wersję i licencje;
  - `InterfaceToggle` jest wyłącznie w starym widoku ustawień (`page == null`), niedostępnym w nowym interfejsie.
- **Faktycznego zapisu eksportów** (SQLite, JSON tabel, baza produktów zwykła i szyfrowana, 3 pliki CSV). Celowo doszedłem tylko do systemowego okna i anulowałem, żeby nie zmieniać „Ostatni zapis” i nie zostawiać plików. Nie sprawdzono więc zawartości plików, hasła, importu produktów, przywracania kopii ani kopii automatycznych (folder, harmonogram 04:00).
- **Resetu trenera** (tylko okno potwierdzenia).
- **Zapisu poprawnych wartości** w Profilu i „Tętno i kalorie”, testu wysiłkowego z H9, wyboru wzoru HRmax (tylko podgląd) i przełączników stref (zapisują się od razu).
- **Funkcji AI w ustawieniach:**
  - „Pobierz modele z konta”;
  - edycji list modeli, modelu przepisów i modeli głosowych;
  - zmiany dostawcy, klucza zapasowego Groq, przycisku „Pokaż” przy kluczu.
- **Lektora:** test i wybór polskiego głosu, podstrony „Głos w Kuchni”.
- **Produktów:**
  - dodawania ze zdjęć i etykiety (AI), skanu kodu, wyszukiwania w OFF online;
  - „Uzupełnij mikro moich produktów”, „Przegląd bazy produktów”;
  - aktualizacji polskiej bazy z pliku, importu bazy startowej USDA;
  - „Sprawdzone”, „Skanuj kod” na karcie.
- **Dań i przepisów:**
  - „Zjedzone” / porcja do dziennika, ulubione, duplikowanie, filtry i sortowanie dań;
  - „Moje przepisy” (dodawanie, import, „Zrobione”, „Gotuj”);
  - systemowego „Wstecz” w formularzu dania z wpisanymi danymi.
- **Ustawień diety:** „Dziennik poprawek” (statystyki, eksport, usuwanie) i „Mikroelementy w Diecie” (wybór wyróżnionych).
- **Ekranu blokady (PIN), TalkBacka, dużej czcionki i trybu jasnego.**
