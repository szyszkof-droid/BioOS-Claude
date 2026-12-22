# GPT BioOS · materiały do odtworzenia audytu

**120 scenariuszy · 22 odrębne błędy · 7 priorytetu P0**

- [Raport QA do czytania na GitHubie](BioOS_QA_4686c1b.md)
- [Raport HTML z filtrami](BioOS_QA_4686c1b.html) — pobierz plik i otwórz go w przeglądarce.
- [Tabela 120 scenariuszy](scenariusze.csv) i [lista 22 błędów](bledy.csv)
- [Testy i symulacje](harness/audit/) oraz [logi obu przebiegów](logs/)
- [Paczka ZIP z raportem Markdown, testami i logami](BioOS_QA_testy_4686c1b.zip)

Testy audytowe działają oddzielnie od modułu aplikacji. Wykrywają zachowania z badanej wersji. Wyniki są przypisane do commitu poniżej i nie zmieniają się wraz z rozwojem gałęzi main.

Badana wersja to [main po etapie 22, 4686c1b](https://github.com/szyszkof-droid/BioOS-Claude/commit/4686c1bafd295fc45028bb39585e6df2677dd223). Raport powstał 21 grudnia 2026 r. Pakiet nie modyfikuje źródeł w repozytorium i nie zawiera danych użytkownika ani klucza API.

## Zawartość

- `BioOS_QA_4686c1b.md` zawiera kompletny raport z odsyłaczami do kodu.
- `scenariusze.csv` i `bledy.csv` można otworzyć w arkuszu. Format UTF-8 z BOM i separatorem średnikowym. Znak ’ chroni pola zaczynające się od znaku formuły.
- `logs/red.txt` oraz `logs/red_rebuild.txt` zawierają wyniki 27 dodatkowych testów. Dwie kontrole pozytywne przechodzą. Pozostałe 25 asercji wykrywa zachowania opisane w B01–B22. Każdy identyfikator występuje w nazwie co najmniej jednego testu.
- `harness/audit/BioOsRegressionTest.kt` i `ExtraRegressionTest.kt` zawierają 23 testy. Cztery testy usług powstają w `create_acceptance.py` na podstawie przygotowania danych z testów aplikacji.
- `harness/audit/*.inc` to osiem dodatkowych prób diagnostycznych drukujących wyniki usług. Ich powodzenie oznacza wykonanie próby. Oczekiwane zachowanie jest ocenione osobno w raporcie i pakiecie asercji.
- `harness/audit/Probes.kt`, `Food.kt` i `Assets.kt` obejmują odpowiednio algorytmy treningowe i dietetyczne, polskie frazy wraz z gotowaniem oraz indeks danych projektu. Logi zachowują własne krótkie identyfikatory. Przykładowo scenariusz C13 wskazuje frazę „QA goal” w `intres.txt`, a D08 pozycje F12 i F33 w `food.txt`.

## Odtworzenie na JVM

Potrzebne są Linux albo WSL, Bash, GNU sed, sha256sum, Python 3, JDK 21, lokalna kopia projektu w podanej wersji i osobny katalog z plikami JAR z listy `harness/jars.sha256`. Skrypt korzysta z kompilatora Kotlin 2.0.21 z docelową JVM 17. Nie pobiera zależności z sieci. W katalogu JAR powinny znaleźć się wyłącznie wymienione pliki.

1. Wskaż lokalną kopię źródeł z commitu 4686c1bafd295fc45028bb39585e6df2677dd223. Nie trzeba zmieniać bieżącej gałęzi rozwijanego projektu. Do osobnej kopii można użyć `git worktree add --detach /tmp/bioos-4686c1b 4686c1bafd295fc45028bb39585e6df2677dd223`.
2. Gdy pliki JAR są już w lokalnej pamięci Gradle lub Maven, pomocniczy skrypt kopiuje pasujące pliki do nowego folderu. Przykładowe polecenia należy uruchomić z rozpakowanego katalogu paczki.

```bash
python3 harness/collect_jars.py ./jars
bash harness/run.sh /tmp/bioos-4686c1b ./jars
```

3. Skrypt wypisze ścieżkę nowego katalogu roboczego. Wyniki znajdują się w podkatalogu `tmp`. Nazwy własnych plików wynikowych z paczki mają dodatkowe rozszerzenie .txt. Kod wyjścia 1 jest oczekiwany, jeśli JUnit wykrywa błędy. Zawsze należy sprawdzić, czy wykonanie doszło do końcowego zestawienia statusów.
4. Dla tej wersji oczekuję 379/379 w pierwszej grupie, 24–25 niepowodzeń na 259 w drugiej dla gpt i 0/259 niepowodzeń w kontroli debug. Zestaw red ma 25 niepowodzeń na 27. Po poprawkach testy z odpowiednimi numerami B powinny przechodzić. Jeśli zmieni się format edytora lub struktura źródeł, trzeba dostosować asercje tekstowe i ekstrakcję testów.

Plik `sources.sha256` umożliwia porównanie kopii źródeł i plików wejściowych z użytymi podczas audytu. Różne ustawienia końców linii w Git mogą wpływać na sumy. W szczególności nie należy włączać konwersji LF do CRLF podczas odtwarzania na WSL.

## Co program wykonuje

Pierwsza kompilacja obejmuje listę z `dom.lst`. Druga obejmuje usługi na podstawie `prepare.py`. Skrypt wydziela potrzebne części źródeł i zastępuje otoczenie Androida. Oryginalne testy są wybrane przez `test1.lst` i `test2.lst`. Logi `results1`, `gpt` oraz `debug` dotyczą dwóch grup i kontroli na drugiej grupie. Sufiks `_rebuild` oznacza powtórzenie po świeżej kompilacji. Dla niestabilnego przypadku z VoiceKitchenTest dodano trzy przebiegi samej klasy. Testy polegające na pracy modelu w trybie gpt mogą zamiast tego trafić na lokalną ścieżkę produktu. Szczegóły metody są w raporcie.

Wyniki należy interpretować jako próby funkcji i usług. Kontroler gotowania używa wstrzykniętego zegara. Część czynności ekranu odtworzono w kodzie pomocniczym. Interfejs telefonu, synteza mowy, prawdziwa baza Room i rozpoznawanie dźwięku pozostają do weryfikacji. W plikach nie ma poprawek produkcyjnych.

## Zależności

Dokładne nazwy i sumy są w `jars.sha256`. W przypadku braku w pamięci lokalnej można je pozyskać ze zwykłego źródła zależności projektu według poniższych współrzędnych Maven.

```text
org.jetbrains:annotations:13.0
org.hamcrest:hamcrest-core:1.3
org.json:json:20240303
junit:junit:4.13.2
org.jetbrains.kotlin:kotlin-compiler-embeddable:2.0.21
org.jetbrains.kotlin:kotlin-daemon-embeddable:2.0.21
org.jetbrains.kotlin:kotlin-reflect:1.6.10
org.jetbrains.kotlin:kotlin-script-runtime:2.0.21
org.jetbrains.kotlin:kotlin-stdlib:2.0.21
org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-test-jvm:1.9.0
org.jetbrains.intellij.deps:trove4j:1.0.20200330
```
