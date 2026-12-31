# Izolacja testów laboratoryjnych

Zwykły przebieg Gradle używa danych projektu. Testy zewnętrzne zgłaszają pominięcie przez JUnit. Publiczne zbiory kontrolne, gdy są dostępne, działają także bez laboratorium. Nowe katalogi raportów powstają osobno dla każdego pomiaru w katalogu build/reports/lab modułu. Pliki są tworzone w trybie wyłącznym.

## Lokalny pomiar bez sieci

Ustaw w procesie BIOOS_LAB=1 oraz BIOOS_LAB_INPUT na katalog przygotowanych danych. Podkatalogi wejścia zachowują poprzedni układ, np. live-spike, wake-gate, wake-spike/wav, edits-eval i zbior3. Opcjonalne BIOOS_LAB_OUTPUT wskazuje katalog nadrzędny nowych raportów. Do niezależnych powtórek Gradle użyj --rerun-tasks --no-build-cache i --tests z nazwą klasy. Nigdy nie publikuj wyników zawierających treść nagrań.

Ścieżki BIOOS_VAD_DIR i LIVE_AUDIO_DIR są opcjonalnymi zamiennikami po włączeniu wejścia. FDC_DIR, BIOOS_PL_FILE, BIOOS_EXTRA_USDA, tryby renderowania UI i pozostałe zmienne pomiarowe są uwzględniane tylko przy BIOOS_LAB=1. Narzędzie tools/composite_audit.py uruchamia lokalny audyt z wyłączoną siecią i wydziela nowy katalog obok podanej ścieżki. Każdy etap czyta tylko przygotowane wejście. Do dalszej analizy podaj kopię wymaganych wyników w nowym zestawie wejściowym, np. segments.tsv i background_seconds.txt w wake-gate.

## Usługi zewnętrzne

Usługi mogą przesyłać nagrania i tekst oraz generować koszty. Poza BIOOS_LAB=1 wymagają oddzielnego BIOOS_LAB_NETWORK=1. W JUnit trzeba dodatkowo wskazać konkretny test przez ustawienie jednej zmiennej na 1 spośród LIVE_SPIKE, LIVE_FALLBACK, LIVE_DIRECT, LIVE_CONTINUOUS i BIOOS_EN_TRANSLATE. Dopiero wtedy odczytywany jest GEMINI_API_KEY lub plik jawnie wskazany w BIOOS_LAB_KEY_FILE. Brak domyślnej ścieżki klucza.

W skryptach Pythona wyborem operacji sieciowej jest jawne uruchomienie edits-eval/stt.py albo wake-gate/transcribe.py gemini. Tryby cut i vosk działają lokalnie. Bez wskazania miejsca wyjścia skrypty tworzą unikalny katalog tymczasowy. Po zakończeniu zamknij proces laboratoryjny, aby kolejny przebieg miał domyślne ustawienia.
