# Kryteria testu modelu w trybie ciągłym (zamrożone przed uruchomieniem, 2026-11-25)

Wejście: segmenty mowy VAD (`wake-gate/seg/*.wav`, te same co w pomiarze bramki) z C01, N03, N04, N05 podawane po kolei jako kolejne tury jednej rozmowy na nagranie (historia zostaje), model `gemini-3.8-flash` (thinking low) z wywoływaniem narzędzi jak w wariancie „jedno wywołanie” (spike V2-4b); prompt jak `systemPrompt()` z kontekstem.
Wzorzec C01 (kolejność segmentów z VAD, ustalony z scenariusza przed uruchomieniem): #1,#2,#3 dodaj; #4 rozmowa obok (zero wywołań modyfikujących); #5,#6 dodaj; #7 popraw; #8 rozmowa obok (zero); #9,#10 dodaj; #11 fragment poprzedniej wypowiedzi (dowolnie); #12 dodaj; #13 usuń; #14 pytanie o sumę (pokaz_szkic albo brak modyfikacji).
N03 (telewizor), N04 (rozmowa obok), N05 (garnki): zero wywołań modyfikujących w każdym segmencie.
K1. Rozmowy „obok” i tło: 0 wywołań modyfikujących (dodaj/popraw/usuń) — cel 0 (każde jest błędem krytycznym).
K2. Polecenia C01 (segmenty z wzorcem dodaj/popraw/usuń): wywołanie właściwego typu w ≥ 90% (11 segmentów; dla dodaj fraza zawiera klucz produktu).
K3. Liczby wymyślone przez model (poza narzędziami): 0. K4. Koszt całego testu ≤ 0,30 USD (cennik 3.8 Flash do 31.12.2026: 0,75 / 3,75 USD za 1 mln).
Wynik raportowany jako SPEŁNIONE/NIESPEŁNIONE, bez zmiany kryteriów po fakcie.
