# BioOS V2 — Kuchnia Live (rozmowa głosowa, przepisy, dziennik)

Stan wyjściowy: rdzeń V1 gotowy (profil, kalorie adaptacyjne, trening, pomiary, check-in, H9, ekran Dziś).
Nowy moduł powstaje RÓWNOLEGLE do starego LiveAssistant (stary zostaje, dopóki nie powiesz "usuń").

---

## 1. Co chcesz osiągnąć (Twoimi słowami → wymagania)

| # | Wymaganie | Jak to rozumiem |
|---|---|---|
| 1 | Rozmowa live z AI | głos w obie strony, odpowiedzi głosem i tekstem |
| 2 | Powrót do tego samego czatu | rozmowy zapisane w bazie, lista, wznowienie z pamięcią kontekstu |
| 3 | Start głosem "Hej ..." | wake word |
| 4 | Dyktowanie składników z gramaturą | "200 g serka wiejskiego Piątnica, 10 g kakao Deco Moreno, 100 g masła, 2 jajka" |
| 5 | Ignorowanie rozmów obok | "umyłeś już łazienkę?" nie trafia do dania |
| 6 | Z dyktowania powstaje danie | zapis jako danie do ponownego użycia ("zjadłem 150 g") ALBO "dodaj jako moje śniadanie" |
| 7 | Dzienne kcal / makro / mikro aktualizują się | jedno źródło prawdy z istniejącego dziennika |
| 8 | Pytania w trakcie przepisu | "co gdybym dał majonez zamiast jajek?" |
| 9 | "Znajdź mi przepis na ..." i rozmowa o nim | |
| 10 | Bez ciągłego pikania mikrofonu | własne przechwytywanie dźwięku, brak sygnałów start/stop |
| 11 | "Nie zjem tyle, przebuduj menu" | przebudowa jadłospisu w rozmowie |
| 12 | Naprawić nasłuchiwanie w tle | patrz sekcja 3 i pytanie nr 1 w sekcji 7 |

## 2. Co zadziała, a co nie (szczerze)

ZADZIAŁA:
- Dyktowanie składników → szkic dania → potwierdzenie → danie / posiłek → dzienne sumy. (Z potwierdzeniem, patrz niżej.)
- "Co jeśli majonez zamiast jajek": liczby policzy KOD (podmiana składnika w szkicu, różnica kcal/makro), AI opisze smak i strukturę.
- Wznowienie rozmowy z pamięcią: zapisujemy transkrypty i krótkie streszczenia (nie sam dźwięk).
- Brak pikania: nie używamy systemowego SpeechRecognizer (to on piszczy przy każdym starcie/stopie). Własne przechwytywanie dźwięku (AudioRecord) + wykrywanie mowy, bez żadnych sygnałów dźwiękowych.
- Przebudowa menu w rozmowie (z zastrzeżeniem w sekcji 4).

ZADZIAŁA Z OGRANICZENIAMI:
- "Hej ..." działa w "trybie kuchennym": włączasz go raz (przycisk / widget / powiadomienie), mikrofon czeka na hasło, w pasku jest stałe powiadomienie, tryb sam się wyłącza po ustalonym czasie bez mowy. To NIE jest nasłuch 24/7 jak "Hej Google". Powód: Android pozwala uruchomić usługę z mikrofonem tylko gdy użytkownik jest w aplikacji, a nakładka vivo ubija procesy w tle. Po restarcie telefonu trzeba włączyć tryb ponownie.
- Samo "Hej" to zbyt krótkie hasło: padnie w zwykłej rozmowie i będzie włączać się samo. Potrzebne hasło 2-3 sylabowe, np. "Hej Bio" albo "Hej Trener" (do wyboru w sekcji 7).
- Ignorowanie rozmów domowników: AI odfiltruje to PO TREŚCI (łazienka nie jest jedzeniem), ale nie rozpozna CZYJ to głos. Jeśli domownik powie "dodaj dwa jajka", może to wejść do szkicu. Dlatego nic nie trafia do dziennika bez potwierdzenia (głosem "zapisz" albo tapnięciem).
- Polskie produkty: kakao Deco Moreno, serek Piątnica mogą nie być w bazie (Open Food Facts ma braki). Wtedy aplikacja poprosi o dane z etykiety (podyktuj albo zrób zdjęcie etykiety) i zapisze jako własny produkt. Po jednym razie produkt jest w bazie na stałe.
- Waga surowa vs po ugotowaniu: sumy liczymy z surowych składników. Do porcji ("zjadłem 150 g") podajesz wagę gotowego dania, jeśli ją zważysz; inaczej liczymy z sumy surowej i oznaczamy jako przybliżenie.
- "Znajdź przepis": na początku przepis generuje AI (oznaczony jako propozycja, z uwzględnieniem wykluczeń), a składniki są dopasowywane do bazy. Wyszukiwanie w internecie można dodać później.

NIE ZADZIAŁA (nie obiecuję):
- Nasłuch przez całą dobę, odporny na restart i agresywne oszczędzanie baterii vivo.
- Rozpoznanie, kto mówi (Ty czy domownik).
- Makro z głowy AI: zawsze z bazy produktów albo z etykiety. Jeśli produktu nie ma, AI pyta, nie zgaduje.
- Zerowy koszt: strumień audio do chmury kosztuje. Dlatego wykrywanie hasła i mowy działa na telefonie, a do chmury leci dźwięk dopiero po "Hej ..." i tylko gdy mówisz.

## 3. Architektura (krótko)

Warstwy:
1. Głos (telefon): przechwytywanie dźwięku, wykrywanie mowy (VAD), hasło "Hej ...", odtwarzanie odpowiedzi. Wymienialny silnik głosowy za interfejsem (VoiceEngine): jedna implementacja na start (Gemini Live albo OpenAI Realtime, wybierasz po teście na własnym głosie), druga możliwa później. Claude nie ma głosu w czasie rzeczywistym; może być "mózgiem" w łańcuchu rozpoznawanie → tekst → odpowiedź → synteza, jeśli kiedyś zechcesz.
2. Mózg (AI z narzędziami): model wywołuje narzędzia (function calling), a KOD liczy. Narzędzia: szukaj_produktu, dodaj_składnik, usuń_składnik, zmień_ilość, podmień_składnik (symulacja różnicy), zapisz_danie, zapisz_posiłek(typ), pokaż_sumy_dnia, znajdź_przepis, przebuduj_menu. Zasada: liczby kcal/makro/mikro wychodzą wyłącznie z narzędzi (kod + baza), model ich nie podaje z pamięci.
3. Szkic (draft): bieżące składniki rozmowy żyją jako szkic dania widoczny na ekranie. Dopiero potwierdzenie zapisuje do bazy.
4. Dane (Room): produkty (na 100 g, mikro), dania (składniki, waga gotowego, porcje), rozmowy (konwersacje, wiadomości, streszczenia), istniejący dziennik. Każda zmiana schematu = migracja + test + kopia JSON (jak dotąd).
5. Prywatność: dźwięk nie jest zapisywany (tylko transkrypt, do usunięcia przez Ciebie). Po "Hej ..." dźwięk idzie do dostawcy AI, więc w pobliżu usłyszane osoby też. Ekran "Jakie dane idą do AI" zostaje rozszerzony.

Rozmowa o menu ("nie zjem tyle"):
- Kalorie docelowe nadal pochodzą z silnika adaptacyjnego (limity zmian jak dotąd). AI NIE obniża celu po cichu.
- Zamiast tego proponuje: mniej objętości przy tych samych kcal (tłuszcze, orzechy, płynne kalorie, więcej mniejszych posiłków). Jeśli naprawdę nie dasz rady, zapisuje to jako "apetyt: za duża objętość" i pyta, czy zmienić cel ręcznie (z ostrzeżeniem i zapisem w historii).

## 4. Plan krok po kroku (kolejność ma znaczenie)

Najpierw wartość (dziennik + danie + sumy), na końcu najbardziej ryzykowna część (hasło i tryb w tle).

V2-0  Przegląd i decyzje. Audyt starego LiveAssistant / SmartVoiceNote / BackgroundChatWake: co działa, co piszczy, co się wyłącza. Stare zostaje nietknięte. Ustalenie, co dokładnie ma być "poprawione w tle" (patrz sekcja 7, pytanie 1).
V2-1  Baza produktów. Własne produkty (na 100 g, mikro opcjonalne), wyszukiwanie z aliasami ("serek wiejski piątnica"), kod kreskowy + Open Food Facts z buforem offline, dodanie produktu z etykiety (dyktowanie lub zdjęcie) z potwierdzeniem liczb. Testy dopasowania nazw.
V2-2  Silnik dań (domain/, czysty Kotlin). Składniki w gramach → sumy kcal/makro/mikro, na 100 g, waga gotowego dania, porcje, symulacja podmiany/zmiany ilości z różnicą, zapis posiłku (typ: śniadanie/obiad/...) do dziennika. Rozszerzenie istniejących saved_dishes (migracja). Testy.
V2-3  Czat z pamięcią (tekst, bez głosu). Nowa zakładka "Kuchnia Live": rozmowy w Room, lista i wznowienie, streszczenia, szkic dania, narzędzia AI z potwierdzeniem. Cała logika da się tu przetestować bez mikrofonu.
V2-4  Głos na przycisk (push-to-talk). Własne przechwytywanie dźwięku, wykrywanie mowy, strumień do silnika głosowego, odpowiedź głosem, możliwość przerwania odpowiedzi. Zero sygnałów dźwiękowych. Test na vivo.
V2-5  Tryb kuchenny + hasło "Hej ...". Usługa z mikrofonem uruchamiana z widocznej akcji, stałe powiadomienie z przyciskiem Stop, auto-wyłączenie po bezczynności, wykrywanie hasła na telefonie, instrukcja baterii dla vivo. Zastępuje funkcję starego nasłuchu w tle (stary tylko oznaczony jako "stary" w ustawieniach).
V2-6  Przepisy i przebudowa. Narzędzia znajdź_przepis (propozycja AI z wykluczeniami i dopasowaniem do bazy), "co jeśli" w trakcie przepisu, przebuduj_menu (przez istniejący generator i silnik kalorii, z regułami z sekcji 3).
V2-7  Szlify. Licznik kosztu/minut, rozszerzony ekran prywatności, kolejka offline, usuwanie rozmów, porządek w ustawieniach. Stary LiveAssistant usuwamy dopiero na Twoje polecenie.

## 5. Zasady pracy (z lekcji V1)

- Jedno źródło prawdy dla każdej liczby (dziennik, cele, produkty). Przed zmianą sprawdź wszystkie miejsca w UI, które to zapisują/odczytują.
- Żadnych cichych "return" przy błędach: zawsze komunikat.
- Każdy krok: testy JUnit, build, migracja z testem, commity logiczne, kopia JSON bazy, test na telefonie przed następnym.
- Raport Claude Code max 40 linii, najpierw lista commitów, potem "co kliknąć na telefonie" i czego nie sprawdzono.
- Nic nie usuwamy ze starego kodu (LiveAssistant, SmartVoiceNote, BackgroundChatWake) bez Twojej komendy.

## 6. Wiadomości do Claude Code

Najpierw dopisz do CLAUDE.md (jedna wiadomość):

```
Dopisz do CLAUDE.md sekcję "V2 — KUCHNIA LIVE" z treścią z pliku BioOS-V2-PLAN.md (sekcje 1-5 i decyzje z sekcji 7, które podam). Stary LiveAssistant, SmartVoiceNote i BackgroundChatWake zostają nietknięte do mojej komendy. Nowy moduł powstaje równolegle jako nowa zakładka "Kuchnia Live". Zasady: liczby tylko z narzędzi (kod + baza produktów), AI nie podaje kcal/makro z pamięci; nic nie trafia do dziennika bez potwierdzenia; brak systemowego SpeechRecognizer (powoduje piknięcia), własny AudioRecord; dźwięk nie jest zapisywany, tylko transkrypty; nazw modeli AI nie wpisujemy na sztywno. Commit "Docs: plan V2".
```

V2-0:
```
Krok V2-0: audyt, bez zmian w kodzie. Przeczytaj CLAUDE.md (sekcja V2). Zbadaj istniejące: LiveAssistant, SmartVoiceNote, BackgroundChatWake, PersistentBgChatTestCard, VoiceCueHelper i usługi z mikrofonem. Opisz: jak działają, co jest wysyłane do AI, skąd piknięcia, jak to się zachowuje po wygaszeniu ekranu i na vivo/Androidzie 16, co z tego nadaje się do ponownego użycia w nowym module, a czego nie ruszać. Zaproponuj strukturę pakietów nowego modułu i listę ryzyk. Maks. 40 linii.
```

V2-1:
```
Krok V2-1: baza produktów. Przeczytaj w CLAUDE.md sekcję V2 i zasady pracy. Zrób: tabela produktów w Room (migracja + test + kopia JSON) z wartościami na 100 g (kcal, białko, tłuszcz, węglowodany, błonnik, mikro opcjonalnie), aliasami i źródłem danych (własny / Open Food Facts / etykieta); wyszukiwanie z aliasami i odmianami po polsku ("serek wiejski piątnica", "kakao deco morena" z literówkami) w domain/ z testami; kod kreskowy + Open Food Facts z buforem offline; dodawanie produktu z etykiety (dyktowanie albo zdjęcie etykiety) z obowiązkowym potwierdzeniem liczb; ekran zarządzania własnymi produktami. Nie ruszaj dotychczasowego dziennika żywienia. Raport maks. 40 linii.
```

V2-2:
```
Krok V2-2: silnik dań w domain/ (czysty Kotlin, bez Androida). Składniki w gramach → sumy kcal/makro/mikro, na 100 g, waga gotowego dania (opcjonalna), porcje; symulacja podmiany i zmiany ilości z różnicą względem oryginału; zapis posiłku z typem (śniadanie/obiad/kolacja/przekąska) do istniejącego dziennika tak, aby dzienne sumy w Dieta i Dziś zmieniły się z jednego źródła prawdy. Rozszerz istniejące saved_dishes (migracja + test + kopia JSON), nie twórz drugiej tabeli dań. Obsłuż brak produktu w bazie (zwróć "nieznany", nie zgaduj). Testy JUnit na sumy, podmianę, porcje i brak danych. Raport maks. 40 linii.
```

V2-3:
```
Krok V2-3: czat z pamięcią (tekst). Nowa zakładka "Kuchnia Live" równolegle do starego LiveAssistant. Room: konwersacje, wiadomości (transkrypty), streszczenia (kontrolowane okno kontekstu), migracja + test. UI: lista rozmów, wznowienie, nowa rozmowa, usuwanie. Szkic dania widoczny na ekranie. AI z narzędziami (function calling): szukaj_produktu, dodaj_składnik, usuń_składnik, zmień_ilość, podmień_składnik, zapisz_danie, zapisz_posiłek(typ), pokaż_sumy_dnia. Prompt systemowy: wyciągaj TYLKO jedzenie, ilości i polecenia, ignoruj wszystko inne; liczby wyłącznie z narzędzi; nieznany produkt = zapytaj o etykietę; zapis do dziennika dopiero po potwierdzeniu. Wybór dostawcy i modelu z istniejących ustawień (bez nazw na sztywno). Testy JUnit na parsowanie wywołań narzędzi i na to, że odpowiedź bez narzędzia nie zmienia dziennika. Raport maks. 40 linii.
```

V2-4:
```
Krok V2-4: głos na przycisk. Interfejs VoiceEngine; implementacja pierwszego silnika dopiero po moim teście na głosie (podam: Gemini Live albo OpenAI Realtime albo łańcuch STT→LLM→TTS). Zrób też tani tryb zapasowy bez realtime: strumieniowe rozpoznawanie mowy po polsku + tekstowy LLM z narzędziami + synteza mowy, za tym samym interfejsem. Własne przechwytywanie dźwięku (AudioRecord), wykrywanie mowy (VAD), odpowiedź głosem, możliwość przerwania odpowiedzi, transkrypty trafiają do czatu z kroku V2-3. BEZ systemowego SpeechRecognizer i bez sygnałów dźwiękowych. Mikrofon tylko po tapnięciu, wyraźny wskaźnik na ekranie. Obsłuż utratę sieci i przerwanie rozmowy (połączenie telefoniczne, słuchawki). Testy na maszynę stanów rozmowy w JUnit. Raport maks. 40 linii, z listą rzeczy do sprawdzenia na vivo.
```

V2-5:
```
Krok V2-5: tryb kuchenny i hasło "Hej Bajo". NAJPIERW krótki spike (bez zmian w produkcyjnym kodzie): porównaj na moim telefonie dwa silniki hasła na urządzeniu: (a) openWakeWord z własnym modelem "Hej Bajo" (trening na syntetycznej mowie, polskie głosy, np. Piper), (b) Vosk z małym polskim modelem i gramatyką ograniczoną do "hej bajo" jako zapasowa opcja. Nie używaj Picovoice Porcupine bez sprawdzenia licencji (darmowy plan miał się skończyć w czerwcu 2026, tylko do użytku niekomercyjnego). Zbuduj małe narzędzie testowe w apce: nagrywam 20 wypowiedzi hasła i 20 zwykłych zdań z kuchni (szum okapu, odległość 1, 2, 3 m), a Ty raportujesz trafienia, pudła i fałszywe wyzwolenia oraz zużycie baterii na godzinę. Wybierz silnik po wynikach i pokaż mi je. DOPIERO POTEM: usługa foreground typu microphone uruchamiana wyłącznie z widocznej akcji w aplikacji (Android wymaga), stałe powiadomienie z przyciskiem Stop, działa przy wygaszonym ekranie, auto-wyłączenie po ustalonym czasie bez mowy (domyślnie 2 godziny), po haśle strumień do VoiceEngine z kroku V2-4, krótki sygnał potwierdzenia tylko wibracją (bez dźwięku). Instrukcja baterii/autostartu dla vivo, test na Androidzie 16 przy wygaszonym ekranie. Stary BackgroundChatWake nie ruszać, oznacz go w ustawieniach jako stary. Raport maks. 40 linii, z jasną listą ograniczeń i zasięgiem mikrofonu zmierzonym w praktyce.
```

V2-6:
```
Krok V2-6: przepisy i przebudowa. Narzędzia: znajdź_przepis (propozycja AI zgodna z wykluczeniami z Profilu, składniki dopasowane do bazy produktów, wynik oznaczony jako propozycja), "co jeśli" w trakcie przepisu przez symulację z kroku V2-2, przebuduj_menu przez istniejący generator i AdaptiveCalories: nie obniżaj celu kcal po cichu; przy "nie zjem tyle" proponuj mniej objętości przy tych samych kcal, a ręczną zmianę celu zapisz z ostrzeżeniem i w historii.
IMPORT PRZEPISU: użytkownik może wkleić własny przepis (tekst), udostępnić stronę przez systemowe "Udostępnij" albo wkleić link, albo wysłać zrzut ekranu. Strony internetowe z przepisem (znaczniki Recipe/JSON-LD albo sam tekst) przetwarzaj po stronie telefonu. Linki do Instagrama/TikToka/Facebooka NIE są niezawodnie pobieralne (wymagają logowania): wykryj taki link i poproś o wklejenie opisu posta albo zrzutu ekranu, nie próbuj obchodzić logowania. AI najpierw ustrukturyzuje przepis (składniki z gramaturami, kroki, czas), dopasuje składniki do bazy produktów, pokaże szkic do poprawki i dopiero wtedy zapisze jako danie; potem można o nim rozmawiać. Brakujące gramatury: zapytaj, nie zgaduj. Testy JUnit. Raport maks. 40 linii.
```

V2-7:
```
Krok V2-7: szlify. Licznik minut/kosztu rozmów, rozszerzony ekran "Jakie dane idą do AI" o głos, usuwanie rozmów i transkryptów, kolejka offline dla zapisów, porządek w ustawieniach, README dla użytkownika (po polsku, instrukcja trybu kuchennego i baterii vivo). Starego LiveAssistant nie usuwaj. Raport maks. 40 linii.
```

## 7. Decyzje (ustalone)

1. Stary nasłuch w tle: nie włącza się, nie reaguje na hasło, bardzo słaby zasięg, nie rozumie mowy, piszczy. Decyzja: nie naprawiamy, budujemy nowy od zera (V2-5). Stary zostaje oznaczony jako "stary".
2. Hasło: "Hej Bajo". Silnik hasła wybieramy po teście na telefonie (spike w V2-5).
3. Silnik rozmowy: jeszcze nie wybrany. Kupno klucza dopiero po krótkim teście obu na własnym polskim głosie. Interfejs VoiceEngine + tryb zapasowy (rozpoznawanie → LLM → synteza).
4. Tryb kuchenny: włączasz raz, potem działa także przy wygaszonym ekranie i reaguje na "Hej Bajo", do auto-wyłączenia po bezczynności albo do przycisku Stop.
5. Zapis do dziennika: z potwierdzeniem. Po testach wrócimy do auto-zapisu.
6. Przepisy: propozycje AI + import własnego przepisu (tekst, strona, udostępnienie, zrzut ekranu). Linki do Instagrama nie są niezawodne (patrz V2-6).
