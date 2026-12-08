# Kryteria odtwarzania nagrań z telefonu przez detektor mowy (zamrożone przed pomiarem w Kotlinie, 2026-11-24)

Nagrania: 36 (zestaw 1, źródło VOICE_COMMUNICATION) + 7 (zestaw 2, źródło MIC) = 43, `C:\Gry\BioOS-eval\live-spike\nagrania_uzytkownika{,_2}\*_surowy.wav`.
Tryb jak w nagrywaniu testowym: po zdarzeniu (koniec / brak mowy) detektor jest tworzony od nowa. Cisza kończąca 1000 ms, czułość ×1,00.

Wzorce (bez słuchania nagrań — z sygnału):
- zestaw 1: poza mową system zostawia cyfrowe zero; wzorzec = ramki 20 ms o głośności pełnego pasma > 4 (RMS), luki < 600 ms scalone, odcinki < 200 ms odrzucone;
- zestaw 2: ręcznie z obwiedni 100 ms: L01 0,2–2,4 s; W17 0,2–0,8 s; W18 0,1–0,7 s; W20: brak wzorca (mowa niewidoczna ponad okapem: „granica fizyczna”); N01, N02, N05: brak mowy.

Kryteria:
K1. Fałszywe starty w N01, N02 i N05 (obie zestawy, cała długość): 0.
K2. Start wykryty (odcinek detektora nakłada się na pierwszy odcinek wzorca ±500 ms) w ≥ 95% nagrań L i W oraz C01 z wzorcem.
K3. Koniec ostatniego odcinka wzorca w granicach ±500 ms od końca mowy wykrytego przez detektor; poza granicą — jawnie „wzorzec niepewny” lub „granica fizyczna”.
K4. N03 i N04 (telewizor, rozmowa obok): co najmniej jeden start (wykrycie jako mowa jest OK).
K5. Nowy detektor nie ma więcej fałszywych startów ani mniej trafionych startów niż poprzedni (wersja 1) na tych samych nagraniach.
Wynik każdego kryterium jest raportowany jako SPEŁNIONE / NIESPEŁNIONE; niespełnienie jest zapisane w raporcie, nie jest ukrywane zmianą kryteriów.
