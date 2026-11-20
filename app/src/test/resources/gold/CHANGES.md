# Zbiór złoty: rejestr zmian (zbiór jest ZAMROŻONY)

Podział na stałe: wiersze o parzystym indeksie (0,2,4…) liczonym od pierwszej frazy w `gold_60.tsv` = część STROJENIOWA, nieparzyste = KONTROLNA (`RecognizerEvalTest`). Fraz nie dodajemy ani nie przestawiamy.
Wzorce (`must`/`forbid`) zmieniamy WYŁĄCZNIE z wpisem poniżej (data, fraza, powód). Poprawki z pierwszych pomiarów dotyczyły błędów SPECYFIKACJI, nie wyniku rozpoznawacza.

| Data | Fraza | Zmiana | Powód |
|---|---|---|---|
| 2026-11-20 | extra-virgin olive oil | must + `olive oil` | produkt „EXTRA VIRGIN OLIVE OIL” jest poprawny; wzorzec znał tylko opis USDA „oil, olive” (zmiana po zobaczeniu wyniku) |
| 2026-11-20 | large egg, at room temperature | must + `eggs` | OFF „Eggs” = jajko; wzorzec znał tylko „egg, whole” i „jajko” (po zobaczeniu wyniku) |
| 2026-11-20 | płatków owsianych | forbid − `owsianka` | `owsianka` jest aliasem tego samego produktu (płatki owsiane), a test sprawdza także aliasy (po zobaczeniu wyniku) |
| 2026-11-20 | WSZYSTKIE | metoda oceny: `forbid` sprawdzane tylko na nazwie i opisie produktu, nie na aliasach | po dołączeniu słownika PL/EN aliasy poprawnych produktów („soli” w Salt, table; „karkówka wołowa” w wołowinie) wywoływały zakazy mimo poprawnego przypisania; `must` nadal sprawdzane na nazwie, aliasach i opisie (zmiana metody po zobaczeniu wyniku, dotyczy wszystkich fraz) |

## Zbiór kontrolny `control_set.tsv` (ZAMROŻONY 2026-11-20)

296 wierszy (233 różne frazy; 211 PL, 85 EN) z 21 przepisów: 10 polskich „heldout” i 6 polskich z drugiego zestawu (słownik ich nie widział; leksykon widział z drugiego zestawu 7 słów) oraz 5 angielskich pobranych specjalnie
(loveandlemons: lentil soup, banana bread, vegetarian chili; recipetineats: beef stroganoff, chicken fried rice). Poprawny produkt ustalony ręcznie przed pomiarem (kryteria kulinarne i opisy USDA, nie słownik).
SHA-256 (po normalizacji końców linii do LF): `061bb2c924080652fa344dab104767e6d5041b7e2dd4d5ea92957878fddc2a52`. Zmiany pliku TYLKO przez wpis w tej tabeli (data, wiersz, powód) i aktualizację skrótu w `ControlSetTest` oraz CLAUDE.md.
Metoda oceny identyczna jak w zbiorze złotym: `must` na nazwie, aliasach i opisie; `forbid` TYLKO na nazwie i opisie; `must` = „-” (brak sensownego produktu w USDA/PL) → każde „pewne” jest błędem.

Znana wada etykiet (zapisana PRZED jakąkolwiek poprawką; plik niezmieniony): kilka wzorców `forbid` to podciągi trafiające w poprawne nazwy USDA („ice” w „Spices”, „skin” w „skinless”, „water” w opisie mleka kokosowego,
„salad”/„dressing” w „Salad dressing, mayonnaise”, „skin” w „flesh and skin”). Liczymy je w wyniku zamrożonym jako błędy; osobno podajemy oszacowanie po-fakcie bez nich. Ewentualne poprawki etykiet — tylko nowym wpisem poniżej.

| Data | Wiersz | Zmiana | Powód |
|---|---|---|---|
| (brak zmian) | | | |

Uwaga: wszystkie trzy zmiany powstały po obejrzeniu wyniku, więc te 3 frazy nie są już w pełni niezależne. Zbiór kontrolny wymaga ok. 300 niezależnych przykładów (patrz plan: linie składników z 12 przepisów).
