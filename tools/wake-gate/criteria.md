# Kryteria pomiaru bramki „Hej Bajo” (VAD → rozpoznawanie mowy → dopasowanie), zamrożone przed pomiarem 2026-11-25

Nagrania użytkownika (źródło MIC): zestaw 3 `nagrania_uzytkownika_3` (W01–W20, WK01–WK05, N03, N04, N05, C01) + N01, N02 z zestawu 2 (`nagrania_uzytkownika_2`). Dane `_przetworzony.wav` (to dostaje rozpoznawanie); granice segmentów z `_surowy.wav`.
Segmentacja: `TrackedEndpointDetector`, domyślne `VadParams` (cisza kończąca 700 ms, czułość x1,00), tryb ciągły jak w nagrywaniu testowym (po końcu wypowiedzi detektor powstaje od nowa); segment = od początku do końca mowy ±300 ms.
Pozycje W i WK: cały klip jest jednym segmentem. Segmenty z N01–N05 i C01 są WSZYSTKIE „bez hasła” (C01 nie zawiera „Hej Bajo”; rozmowy „obok” i polecenia składników liczą się jako tło).

Dopasowanie: `WakeGateMatcher` (reguła R1 podstawowa, R2 luźniejsza tylko do porównania; progi 0,80 / 0,75, okno 3 słów, cel „hej bajo”). Progów po pomiarze się nie stroi; zmiana = nowy pomiar z nowym skrótem i oznaczenie „zanieczyszczony”.
Warianty: A = STT w chmurze (Gemini, najtańszy model z listy konta obsługujący audio; Groq NIE testowany bez klucza Groq); B = STT na telefonie — Vosk `vosk-model-small-pl` mierzony na komputerze (dokładność i czas), pamięć/bateria/czas na telefonie NIEMIERZONE (wymagają telefonu).

Metryki i kryteria (osobno dla A-R1, A-R2, B-R1, B-R2):
M1. Pominięte hasła: W01–W20 i WK01–WK05 razem (25 klipów), cel ≤ 20%. Raportowane też osobno: W (0,5–3 m), W18–W19 (okap), W20 (3 m cicho), WK.
M2. Fałszywe aktywacje na godzinę: aktywacje w segmentach bez hasła / łączny czas nagrań tła (N01–N05 i C01 w całości), cel ≤ 2/h. Raportowany także górny 95% (reguła trzech: 3/T przy 0 zdarzeń) — przy ok. 10 min tła nie da się wykazać ≤ 2/h, więc „spełnione” oznacza punkt ≤ 2/h, a górna granica jest podana jawnie obok.
M3. Opóźnienie: czas od końca segmentu (koniec mowy + 700 ms ciszy) do decyzji = czas wywołania STT (mediana, P90); dla B czas na komputerze. Cel informacyjny ≤ 2 s, nie warunek.
M4. Koszt A: koszt segmentu (ceny dosłownie ze strony cennika Google, model jak niżej) i na godzinę tła (segmentów/godz. z nagrań tła x średni koszt), limit łączny testów 1 USD.
M5. Prywatność A: do dostawcy idzie każdy segment, który VAD uzna za mowę (w tym rozmowy domowników i telewizor) — wynik zapisany jawnie; B: nic nie wychodzi z telefonu.
Decyzja: bramka zostaje WYŁĄCZONA, jeśli dla wariantu nie są spełnione jednocześnie M1 i M2 (R1). Wznowienie dotykiem jest zawsze dostępne.
