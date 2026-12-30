# Kontrakty zapisu po audycie 13

Punkt odniesienia to `34066363c253212d0f64f9b61f985cbf18b38817` i [raport etapu 13](https://github.com/szyszkof-droid/BioOS-Claude/issues/3#issuecomment-8219158610). Przypadki zastępcze wprowadzono w `0b67e16` przed zmianą oczekiwań i kodu produkcyjnego.

## Pierwsza seria i pas H9

Starszy test `StrengthSetWriterTests` sprawdzał, czy w chwili wywołania funkcji zwrotnej sesja ma **zero** serii. To odpowiadało dwóm oddzielnym zapisom. Awaria drugiego zapisu mogła wtedy pozostawić pustą sesję oraz rozpoczęte łączenie z pasem.

Wymaganie SON-011 wiąże utworzenie sesji i dodanie pierwszej serii w jednej transakcji Room. Zewnętrzny obserwator ma zobaczyć **jedną** serię o identyfikatorze zwróconym przez zapis, dokładnie raz i po zatwierdzeniu transakcji. Wycofanie obu wpisów oznacza zero wywołań. Niedostępny pas wymaga osobnego komunikatu, potwierdzenie serii i czas przerwy pozostają ważne.

`StrengthCommit131Test` sprawdza granicę transakcji, identyfikator, wymuszony błąd SQLite podczas INSERT, odmowę połączenia, wyjątek usługi i ponowne wysłanie pierwszej serii. Starszy test zachowuje kontrole danych sesji, czasu, ciężaru, RIR, tętna i pierwszej przerwy. Zmienia się moment wywołania i odpowiadająca mu liczność.

## Zdjęcie wielu produktów

Starszy `MultiProductPhotoTest` łączył dwa wykrycia po nazwie i marce różniących się wielkością liter. Tracił w ten sposób opakowanie 300 g obok 250 g. SON-041 wymaga zachowania obu opakowań, także przy identycznej gramaturze. Parser zwraca trzy poprawnie nazwane wykrycia w kolejności wejściowej. Pusta nazwa nadal odpada, 99999 g nadal daje brak propozycji.

Użytkownik weryfikuje pozycje przed zapisem. Tożsamość operacji wyznacza szkic zdjęcia i identyfikator wiersza. Kolejny skan ma własny identyfikator. Dwa identyczne produkty na jednym zdjęciu mają dwa wiersze. Powtórzenie przycisku dla tego samego zestawu lub przywrócenie ekranu po zapisie nie może dopisać tych wierszy ponownie. Cofnięcie lub późniejsze usunięcie wpisu nie może go wskrzesić przy ponowieniu.

`PhotoBatch131Test` sprawdza osobne opakowania, odrzucenie karty, błąd drugiego INSERT, ponowną próbę, dwa równoczesne żądania, odtworzenie usług po otwarciu pliku Room i niezależne nowe zdjęcie. W przebiegu bazowym adapter testowy odwzorowuje pętlę `MultiProductPhotoView` przez rzeczywisty `ScannerLogger`. Po wydzieleniu wspólnej operacji ten sam zestaw asercji ma używać jej bezpośrednio.
