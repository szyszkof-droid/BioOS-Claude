# Kryteria oceny spike'u rozmowy live (ZAMROŻONE przed przebiegiem; zmiana = nowy skrót, nowy przebieg, jawna adnotacja)

Dane wejściowe: `scenarios.tsv` (21 wypowiedzi, nagrania TTS) albo `scenarios_live.tsv` (10 wypowiedzi użytkownika na żywo). Kolumny oczekiwań: wywołanie, klucz_frazy, ilosc, jednostka, rozmiar.
Sesja jest JEDNA na przebieg, wypowiedzi po kolei (stan szkicu przechodzi między wypowiedziami). Normalizacja: małe litery bez polskich znaków (`PolishText.fold`); jednostki: g/gram/gramy → g; szklanka/szklanki → szklanka; lyzka/lyzki → lyzka; lyzeczka → lyzeczka; szt/sztuki/sztuk → szt.

## Metryka A — „wywołanie” (CO zrobiono)
Wypowiedź jest poprawna, gdy:
- oczekiwane `BRAK` → model nie wywołał ŻADNEGO narzędzia;
- `pokaz_szkic` → wywołano pokaz_szkic i żadnego narzędzia zmieniającego szkic (dodaj/popraw/usun);
- `dodaj_skladnik` → istnieje wywołanie dodaj_skladnik, którego `fraza` (po normalizacji) zawiera klucz_frazy;
- `popraw_skladnik` / `usun_skladnik` → istnieje wywołanie tego narzędzia, którego `id` w CHWILI wywołania wskazuje pozycję szkicu o nazwie zawierającej klucz_frazy.
Nadmiarowe wywołania NIE obniżają metryki A.

## Metryka B — „wywołanie + argumenty” (CO i JAK)
Poprawna, gdy spełnia A ORAZ:
- argumenty zgodne z oczekiwaniem tam, gdzie oczekiwanie nie jest „-”: `ilosc` równa (±0,01), `jednostka` po normalizacji równa, `rozmiar` (jajka) równy; dla popraw_skladnik porównujemy `ilosc`/`jednostka` z oczekiwaniem;
- nie było wywołań nadmiarowych: liczba wywołań zmieniających szkic (dodaj/popraw/usun) w wypowiedzi równa liczbie oczekiwanych (0 dla BRAK i pokaz_szkic ≥ brak zmian; 1 dla pozostałych). Powtórzone identyczne wywołanie jest nadmiarowe.

## Pozostałe metryki (bez progu poprawności)
- Liczby wymyślone: liczby w transkrypcji mowy modelu (cyfry i słowne liczebniki), których (±1) nie ma w żadnej odpowiedzi narzędzia ani w tekście wypowiedzi użytkownika dotąd; kryterium: 0.
- Pytania bez potrzeby: wypowiedź modelu zawiera „?”, a żadna odpowiedź narzędzia w tej wypowiedzi nie miała statusu do_wyboru ani brak_gramow.
- Czas do pierwszej odpowiedzi: od wysłania activityEnd (albo ostatniej próbki mowy) do pierwszego komunikatu serwera z toolCall, transkrypcją wyjścia albo audio modelu. Mediana i P90.
- Przedział ufności: Wilson 95% dla odsetka poprawnych wypowiedzi (każda metryka osobno, n = liczba wypowiedzi).
- Koszt: suma po turach z usageMetadata (tekst/audio wejścia, myślenie + odpowiedź wyjścia) po cenach ze streszczenia dokumentacji (audio 3,00/12,00 USD, tekst 0,75/4,50 USD za 1 mln tokenów); to górna granica, bo nie wiadomo, czy kontekst z poprzednich tur jest rozliczany ponownie.

## Kryterium decyzji o integracji (V2-4b)
Z kontekstem: A i B ≥ 90% (dolna granica przedziału podana obok) także na nagraniach z szumem i na nagraniach użytkownika; 0 liczb wymyślonych; czas do pierwszej odpowiedzi < 2 s. Jeśli próba z szumem albo na żywo da < 80% — zbadać wariant zapasowy (transkrypcja + tani model tekstowy + nasz rozstrzygacz).
