# Kryteria wariantu „jedno wywołanie” (dźwięk bezpośrednio do modelu tekstowego z narzędziami) — ZAMROŻONE przed przebiegiem

Ocena wypowiedzi: metryki A i B z `scoring_criteria.md` (bez zmian), te same scenariusze `scenarios.tsv`, te same warianty audio (czyste, szum różowy 10 dB, szum różowy 5 dB, szum biały 10 dB; nagrania TTS z dopełnieniem ciszy), kontekst: z wskazówkami (marki, moje słowa, ostatnie produkty).
Wariant: jedno zapytanie `generateContent` na wypowiedź, część audio (`audio/wav`, 16 kHz mono) + deklaracje narzędzi (te same cztery narzędzia i ten sam rozstrzygacz co w spike'u live), temperatura 0, myślenie na najniższym poziomie obsługiwanym przez model (`minimal` dla gemini-3.5-flash-lite i gemini-3.1-flash-lite, `low` dla gemini-3.8-flash — dla niego `minimal` zwraca błąd wg dokumentacji). Po wykonaniu narzędzi odpowiedź narzędzia wraca do modelu (kolejne zapytanie) do braku dalszych wywołań; w historii nagranie jest zastępowane znacznikiem tekstowym, żeby audio nie było wysyłane ponownie.
Modele (kody z dokumentacji Google): gemini-3.5-flash-lite (wejście 0,30 USD za 1 mln tokenów dla tekstu i audio, wyjście z myśleniem 2,50), gemini-3.1-flash-lite (wejście 0,25 tekst / 0,50 audio, wyjście 1,50), gemini-3.8-flash (wejście 0,75, wyjście 3,75 — cena obowiązuje do 31.12.2026). Ceny odczytane dosłownie ze strony cennika (aistudio.google.com/docs/pricing).

## Kryteria sukcesu wariantu (każdy model oceniany osobno)
1. Mediana czasu od wysłania zapytania z audio do odebrania pierwszego wywołania narzędzia < 3,5 s (łącznie z siecią; bez czasu VAD).
2. Trafność B ≥ 85% na nagraniach czystych oraz ≥ 80% na nagraniach z szumem różowym 10 dB (n = 21 na wariant; podajemy też przedział Wilsona 95%; szum różowy 5 dB i biały 10 dB raportowane dodatkowo, bez progu).
3. 0 wymyślonych liczb (definicja jak w `scoring_criteria.md`).
4. Koszt przebiegu 21 wypowiedzi ≤ 0,30 USD (suma po wszystkich zapytaniach przebiegu, tokeny z usageMetadata: wejście tekst/audio osobno, wyjście + myślenie).
Wariant „spełnia kryteria” tylko gdy wszystkie cztery warunki zachodzą jednocześnie dla danego modelu.
