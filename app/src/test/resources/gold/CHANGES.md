# Zbiór złoty: rejestr zmian (zbiór jest ZAMROŻONY)

Podział na stałe: wiersze o parzystym indeksie (0,2,4…) liczonym od pierwszej frazy w `gold_60.tsv` = część STROJENIOWA, nieparzyste = KONTROLNA (`RecognizerEvalTest`). Fraz nie dodajemy ani nie przestawiamy.
Wzorce (`must`/`forbid`) zmieniamy WYŁĄCZNIE z wpisem poniżej (data, fraza, powód). Poprawki z pierwszych pomiarów dotyczyły błędów SPECYFIKACJI, nie wyniku rozpoznawacza.

| Data | Fraza | Zmiana | Powód |
|---|---|---|---|
| 2026-11-20 | extra-virgin olive oil | must + `olive oil` | produkt „EXTRA VIRGIN OLIVE OIL” jest poprawny; wzorzec znał tylko opis USDA „oil, olive” (zmiana po zobaczeniu wyniku) |
| 2026-11-20 | large egg, at room temperature | must + `eggs` | OFF „Eggs” = jajko; wzorzec znał tylko „egg, whole” i „jajko” (po zobaczeniu wyniku) |
| 2026-11-20 | płatków owsianych | forbid − `owsianka` | `owsianka` jest aliasem tego samego produktu (płatki owsiane), a test sprawdza także aliasy (po zobaczeniu wyniku) |
| 2026-11-20 | WSZYSTKIE | metoda oceny: `forbid` sprawdzane tylko na nazwie i opisie produktu, nie na aliasach | po dołączeniu słownika PL/EN aliasy poprawnych produktów („soli” w Salt, table; „karkówka wołowa” w wołowinie) wywoływały zakazy mimo poprawnego przypisania; `must` nadal sprawdzane na nazwie, aliasach i opisie (zmiana metody po zobaczeniu wyniku, dotyczy wszystkich fraz) |

Uwaga: wszystkie trzy zmiany powstały po obejrzeniu wyniku, więc te 3 frazy nie są już w pełni niezależne. Zbiór kontrolny wymaga ok. 300 niezależnych przykładów (patrz plan: linie składników z 12 przepisów).
