# Fineli i Livsmedelsverket — co realnie da się pozyskać (ocena 8 grudnia 2026)

Kontekst: polska nazwa i jedno sprawdzone źródło dla bazy podstawowej produktów (propozycja w `PROPOZYCJA_AUTOPILOT_2026-12-08.md`, sekcja 6). Niczego nie dołączono do aplikacji. Pliki źródłowe, zgodnie z decyzją 61, leżą poza repozytorium.

## Fineli (Finlandia, THL)

**Status:** nie pobrano automatycznie.

- Strona `fineli.fi` (w tym `…/en/avoin-data` i bezpośrednie adresy plików) odpowiada **HTTP 403 z wyzwaniem Cloudflare** („Enable JavaScript and cookies”) na każde zapytanie bez przeglądarki. Ochrony nie obchodzimy.
- Licencja: katalog otwartych danych Finlandii (`avoindata.suomi.fi`, pakiet `thl-n-avoin-data`) podaje dla otwartych danych THL **CC BY 4.0**. Strona Uniwersytetu Helsińskiego opisuje Fineli jako dostępną na CC BY 4.0. Tekst licencji i atrybucji z samego pliku Fineli trzeba odczytać po pobraniu.
- Kopie w sieci: `mafredri/fineli-sql` (GitHub, licencja MIT, ostatnia zmiana 2017) to konwerter starych wydań 16 i 18, a nie aktualne dane. Nie używać jako źródła liczb.
- **Wiedza ogólna (NIESPRAWDZONA w tej sesji):** pakiet CSV z kilkoma tysiącami produktów, nazwy fińskie, szwedzkie i angielskie, ok. 55–75 składników na 100 g części jadalnej. Ma też **jednostki porcji** (sztuka S/M/L, dl, łyżka, łyżeczka z masą w gramach), czyli dokładnie to, czego potrzebują polskie miary. Fińska kuchnia (żytnie pieczywo, kwark, sfermentowane mleko, kasze, jagody) jest bliższa polskiej niż amerykańska.

**Jak pozyskać:**
1. Użytkownik pobiera w przeglądarce paczkę „Avoin data” z fineli.fi.
2. Paczka trafia do `C:\Gry\BioOS-eval\dane-zrodlowe\fineli\` (poza repo).
3. Skrypt `tools/build_fineli_asset.py`, wzorowany na `build_matvare_asset.py`, robi walidację kcal i raport odrzuceń.
4. Potem ocena pokrycia listy braków i dopiero decyzja o użyciu.

## Livsmedelsverket (Szwecja) — dostępne teraz

**Status:** dostępne i sprawdzone.

- Strona Livsmedelsverket: „The data is published under the Creative Commons Attribution 4.0 license… The Swedish Food Agency must be stated as the source.”
- API bez klucza: `https://dataportal.livsmedelsverket.se/livsmedel/api/v1/livsmedel?offset=…&limit=500&sprak=2` (`sprak=2` = angielski).
- Wartości: `/api/v1/livsmedel/{nummer}/naringsvarden?sprak=2`, kody EuroFIR (`ENERC`, `PROT`, `FAT`, `CHO`, `FIBT`, `SUGAR`…), 59 składników na 100 g. To ten sam standard kodów co w CIQUAL i Matvaretabellen, z którymi aplikacja już pracuje.
- **Pobrana lista: 2606 pozycji** (1717 „Analysed”, 889 „Calculated”), wersja wpisów z 2026-06-29, część analiz z 2025. Kopia w `C:\Gry\BioOS-eval\dane-zrodlowe\livsmedelsverket\` (`lista_*.json`, `nazwy_en.json`). Wartości odżywczych masowo NIE pobierano: to 2606 zapytań, więc tylko po decyzji, z ograniczeniem tempa.
- Brak pliku zbiorczego na stronie. Nie znaleziono też miar domowych (porcji) w odpowiedziach API.

**Próbne wartości (pobrane):**

| Pozycja | kcal | B | T | W | Błonnik |
|---|---:|---:|---:|---:|---:|
| Pork leaf lard 100% fat (smalec) | 884 | 0 | 100 | 0 | 0 |
| Quark 1% fat | 75 | 12,7 | 1,0 | 3,6 | 0 |
| Buckwheat whole or coarsely-ground grains | 353 | 9,6 | 2,5 | 70,0 | 3,7 |
| Rapeseed oil | 884 | 0 | 100 | 0 | 0 |

Smalec ze szwedzkiej bazy (884 kcal) **przeszedłby** obecną walidację (limit 900). USDA „Lard” (902 kcal) jest odrzucany, co opisuje błąd C7 w raporcie z przeglądu.

**Pokrycie polskich braków (dopasowanie nazw angielskich, przegląd ręczny):**

| Polski produkt | Livsmedelsverket |
|---|---|
| smalec | jest (Pork lard 85%, Pork leaf lard 100%) |
| kasza gryczana | jest (ziarno, mąka) |
| kasza jaglana | jest (ziarno, gotowana) |
| mąka żytnia, orkiszowa | jest |
| kwark / serek | Quark 1% i 10%, Cottage cheese. **Nie jest to polski twaróg.** Nie podstawiać automatycznie (decyzja 76) |
| zsiadłe mleko / kefir-podobne | jest (fermented milk 0,5% / 3%, filmjölk, långfil) |
| kapusta kiszona | jest |
| buraki, barszcz | jest |
| olej rzepakowy | jest (także tłoczony na zimno) |
| kiełbasy | kilkadziesiąt pozycji (szwedzkie typy) |
| maślanka | **brak** |
| mąka kokosowa | **brak** |
| mascarpone | **brak** (jest w Matvaretabellen) |
| skyr | **brak** |

## Wniosek

1. **Livsmedelsverket da się dołączyć od razu**, technicznie i licencyjnie. Jest aktualne (2025–2026), z kodami EuroFIR i nazwami angielskimi, a uzupełnia kilka polskich braków (smalec, zsiadłe mleko, kasze, mąki).
2. **Fineli jest prawdopodobnie najcenniejsze dla polskich miar** (jednostki porcji), ale wymaga ręcznego pobrania przez użytkownika.
3. Żadne z tych źródeł nie ma polskich nazw. Polskie nazwy i tak muszą powstać w bazie podstawowej (ok. 400–600 pozycji, każda z jednym źródłem). Źródło zagraniczne daje tylko liczby i nazwę „źródło: …” małym drukiem.
4. Przed użyciem obowiązuje ta sama procedura co dla Matvaretabellen i CIQUAL:
   - skrypt w `tools/`;
   - walidacja kcal ≈ 4B + 9T + 4W (+ 2 × błonnik);
   - raport odrzuceń;
   - plik `*_NOTICE.txt`;
   - atrybucja w „O aplikacji”;
   - pomiar na zbiorach rozwojowych.

Źródła:
- https://www.livsmedelsverket.se/en/about-us/open-data/food-composition-data/
- https://dataportal.livsmedelsverket.se/livsmedel/api/v1/livsmedel
- https://avoindata.suomi.fi (pakiet `thl-n-avoin-data`, CC BY 4.0)
- https://www.helsinki.fi/en/infrastructures/climate-smart-food-and-nutrition/services/food-consumption-and-nutrient-intake
- https://github.com/mafredri/fineli-sql
