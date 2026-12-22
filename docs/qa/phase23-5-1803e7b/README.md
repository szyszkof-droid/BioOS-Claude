# GPT BioOS · Ponowny audyt QA z 22 grudnia 2026

Badany kod to [szyszkof-droid/BioOS-Claude, etap 23.5](https://github.com/szyszkof-droid/BioOS-Claude/commit/1803e7b27c700e6a8d3389955bedb8441b160c0b). Punktem porównania jest [etap 22](https://github.com/szyszkof-droid/BioOS-Claude/commit/4686c1bafd295fc45028bb39585e6df2677dd223). Raport i próby nie modyfikują projektu.

## Zawartość

- `BioOS_QA_retest_1803e7b.html` jest kompletnym raportem offline z filtrami. Łącza do kodu korzystają z GitHuba i wymagają dostępu do repozytorium. `BioOS_QA_retest_1803e7b.md` jest odpowiednikiem do czytania w edytorze lub bez JavaScriptu.
- `scenariusze.csv` zawiera 264 wiersze z aktualnym i historycznym statusem. `bledy.csv` mapuje 65 scenariuszy BUG na 30 grup R01–R30, a `poprzedni_audyt.csv` opisuje stan B01–B22. Format to UTF-8 z BOM i separatorem średnikowym. Znak ’ chroni pola zaczynające się jak formuła.
- `logs/` zawiera logi powtórki z czystego katalogu. `prior/` przechowuje wybrane logi z poprzedniego audytu i wyniki ponownego uruchomienia części nowych prób na poprzednim kodzie. Porównania obu wersji w raporcie mają oparcie w tych plikach. Pozostałe nowe przypadki nie rozstrzygają, kiedy błąd powstał.
- `harness/` zawiera skrypty i kod testowy. Pliki źródłowe aplikacji i biblioteki JAR pobiera się niezależnie. W archiwum są również fragmenty przygotowania danych z testów projektu.
- `harness/sources.sha256` zawiera sumy wybranych 329 plików użytych przy analizie, z uwzględnieniem końców linii. Raport nie jest wynikiem zbudowania pełnego APK.

## Powtórzenie

Wymagane są Linux lub WSL, Bash, GNU sed, Python 3, JDK 21, dwie kopie projektu z wymienionych commitów oraz wymienione w `harness/jars.sha256` pliki JAR. Do podstawowego przebiegu wystarczy nowa kopia projektu. Pomocnik `collect_jars.py` szuka bibliotek w lokalnym katalogu Gradle i Maven. Nie ściąga zależności.

Poniższy przykład zakłada rozpakowanie archiwum, bieżący katalog obok README i wskazanie własnej lokalizacji repozytorium w zmiennej REPO. Dwie kopie robocze pozostają odseparowane od rozwijanego kodu.

```bash
REPO=/sciezka/do/BioOS-Claude
STAGE=$(mktemp -d)
git -C "$REPO" worktree add --detach "$STAGE/new" 1803e7b27c700e6a8d3389955bedb8441b160c0b
git -C "$REPO" worktree add --detach "$STAGE/old" 4686c1bafd295fc45028bb39585e6df2677dd223
python3 harness/collect_jars.py "$STAGE/jars"
bash harness/run.sh "$STAGE/new" "$STAGE/jars" "$STAGE/old"
```

Skrypt zakłada nowy katalog roboczy. Ostatni argument jest opcjonalny. Jego pominięcie wyłącza powtórkę 638 dawnych metod. Wersja kodu i struktura plików są istotne, ponieważ część źródeł z Androida jest wydzielana według numerów linii. Kotlin 2.0.21 kompiluje wybraną logikę do JVM 17. `prepare.py` pomija warstwy Androida, HTTP oraz Room i przygotowuje zastępcze konfiguracje. Testy usług wykorzystują kontrolowany zegar i dane w pamięci. Zestaw nie sprawdza działania na urządzeniu, rzeczywistej sieci, STT, TTS, generatywnego modelu ani alarmów systemowych.

Przy tej wersji kodu poprawnie zakończony przebieg zwraca kod 1 z powodu wykrytych niepowodzeń testów. Wypisana linia `Finished. Inspect failure counts and results in .../tmp` oraz `status.txt` odróżniają komplet wyników od przerwanej kompilacji. Pliki wynikowe w katalogu tmp nie mają końcówki .txt. W paczce dodano ją dla łatwiejszego otwierania.

## Interpretacja

| Grupa | Przeszło | Nie przeszło | Log |
|---|---:|---:|---|
| Aktualne metody, gpt | 690 | 42 | results1, gpt, additional |
| Aktualne metody, debug | 732 | 0 | baseD, debug, additionalD |
| Poprzednie metody na aktualnym kodzie, gpt | 612 | 26 | old638 |
| Poprzednie metody na aktualnym kodzie, debug | 636 | 2 | old638debug |
| Asercje z poprzedniego audytu | 26 | 1 | red |
| Nowe metody treningu i kalorii | 14 | 8 | trainer |
| Dodatkowe kontrole wyników Kotlin | 18 | 28 | check |

Te grupy zachodzą na siebie. Przejście metody oznacza spełnienie jej asercji. W `trainer` cztery metody klasyfikują się jako RYZYKO mimo udanych asercji technicznych. W `red` B18 wymaga odrzucenia czasu w parserze, a przy bieżącej wersji odrzuca go kontroler, co widać w NG34. Staremu pomocnikowi testowemu `SpeechEditsTest` dopisano na czas kompilacji gałąź nowego typu ScalePortions, która zgłosiłaby błąd przy użyciu. Nie zmieniano asercji.

Dodatkowe kontrole można wykonać bez kompilacji na dostarczonych logach, a po nowym przebiegu także na katalogu tmp wypisanym przez skrypt.

```bash
python3 harness/check_behavior.py logs
```

Ten skrypt porównuje 46 wybranych obserwacji z oczekiwanym zachowaniem i kończy kodem 1, jeśli choć jedna próba zawiedzie. Czyta tekst wygenerowany przez dołączone próby Kotlin. Zmiana formatu logowania lub inna poprawna ścieżka, np. doprecyzowanie zamiast uruchomienia timera, może wymagać aktualizacji oczekiwań. Źródłem prawdy o działaniu programu są wykonane funkcje Kotlin i ich wyniki.

## Mapa dowodów

- `qa1`, `food`, `assets` odpowiadają skryptom `Probes.kt`, `Food.kt`, `Assets.kt` w katalogu audit. Pierwsze 120 scenariuszy ma w raporcie odnośniki A, F, Z, S, R, J i UI. S to `intres` z prób usług, R to testy projektu, J to asercje audytu, UI to odczyt kodu ekranu.
- `plus` to X. Plik `ExtraBody.txt` jest fragmentem źródła Kotlin dołączanym do przygotowania danych propozycji podczas kompilacji. S oznacza wariant odpowiedzi modelu, P polecenie zmiany porcji, M wariant mówiony.
- `results` zawiera trzy ścieżki. K to podział Kuchni, D to dopasowanie Diety, route opisuje reguły wykrywania intencji. W D liczba ujemna oznacza brak pełnego dopasowania i liczbę kandydatów po znaku minus. Odczyt katalogu korzysta z zasobów projektu. `confirm` liczy makro za pomocą funkcji aplikacji. `edits` dotyczy zmian faktycznego szkicu przez KitchenBrain.dictate.
- NT i NC są w `trainer`. NI01–49 i NG w `cooking`, NI50–63 w `pipeline`. Oznaczenia z lukami są zamierzone. Tabela grupuje zbliżone próby, w logach zachowano też dodatkowe kontrole. NI64 to wniosek z kodu ekranu.
- Metody JUnit w `intres` oraz `plus` to próby diagnostyczne. Zielony wynik samej metody potwierdza jej wykonanie. Do oceny zachowania służą zwrócone wartości. `logs/check.txt` zawiera osobną weryfikację części tych obserwacji.

