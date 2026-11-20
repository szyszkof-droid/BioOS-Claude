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

### Zbiór kontrolny 1 — adnotacja po przeglądzie użytkownika (2026-11-20)
Wiersz „mascarpone” (PL `mascarpone`, p10, p09, p16): zamrożona etykieta uznaje „Cheese, cream” za trafienie. Po przeglądzie użytkownika to BŁĄD (mascarpone ma ok. +20% kcal względem cream cheese; w USDA SR Legacy nie ma mascarpone).
Wiersze w pliku zostają bez zmian; oficjalny wynik pierwszego pomiaru (błędne auto 4,9% [2,8–8,3%]) zostaje liczbą oficjalną. Po poprawce słownika mascarpone daje „do wyboru”, więc dalsze pomiary na zbiorze 1 są ROZWOJOWE.

## Zbiór kontrolny 2 `control_set_2.tsv` (ZAMROŻONY 2026-11-20 PRZED pomiarem, SHA-256 `79063e764e00af40463002738250968223724b0c0a479cbab8e5e5c6085bb011`)
310 wierszy (217 różnych fraz; 207 PL, 103 EN) z 22 przepisów, żaden z 21 przepisów zbioru 1: 16 PL (kwestiasmaku.com — JEDEN serwis, mniejsza różnorodność niż zbiór 1) i 6 EN (recipetineats.com — jeden serwis).
Zmiana metody względem zbioru 1 (ustalona PRZED pomiarem): `forbid` dopasowywane po CAŁYCH SŁOWACH (nie podciągach). Pomiar wykonany RAZ po poprawkach słownika (walidator aliasów, grupy „do wyboru”) i klas przymiotników; potem zbiór jest ROZWOJOWY.
**Wynik oficjalny (jednorazowy):** pewne 253 z 310; błędne auto 15 = **5,9%** wśród pewnych; bootstrap po przepisach (10 000 prób) 95%: **[3,2%–8,9%]**. PL 6,9% (12/174), EN 3,8% (3/79). Do wyboru z trafieniem 20 (6,5%); nieznane 37 (11,9%). Pewne poprawne 76,8% wszystkich wierszy.
**Cel „poniżej 1%” NIE został osiągnięty w wyniku oficjalnym.**
Analiza po-fakcie (NIE zmienia wyniku oficjalnego, zapis przed jakąkolwiek zmianą pliku): z 15 błędów 14 wynika z WAD ETYKIET, nie z rozpoznawania:
 • 4 × etykieta „brak produktu” (`-`), a polska baza MA taki produkt: „Pasta Truflowa”, „Harissa Paste”, „Przyprawa do piernika (cynamon itp.)”, „Musztarda miodowa” — przy etykietach „-” trzeba najpierw sprawdzić polską bazę;
 • 2 × „filetów z piersi kurczaka” → „Filet z piersi kurczaka” (produkt polskiej bazy; etykieta nie znała tej nazwy);
 • 2 × „majonez” → „Salad dressing, mayonnaise” oraz 3 × ziemniak → „flesh and skin” oraz 3 × pomidory z puszki → „packed in tomato juice”: wzorce `forbid` ('salad', 'skin', 'juice') trafiają w SŁOWA poprawnych opisów USDA (to samo, co w zbiorze 1, tym razem jako całe słowa).
 • 1 × „ciecierzycy” → ciecierzyca surowa sucha, gdy przepis mówi „ugotowanej lub z puszki” (fraza bez kwalifikatora — przypadek niejednoznaczny, liczony jako prawdziwy błąd).
Szacunek po-fakcie (NIE jest wynikiem pomiaru): ≈1 błąd na 253 pewne (0,4%). Wniosek: etykiety zbioru kontrolnego trzeba budować ostrożniej (forbid tylko na słowach, które NIGDY nie występują w poprawnej nazwie; „-” po sprawdzeniu polskiej bazy).
Nieznane (11,9%) to głównie: brak aliasu „olej roślinny”, „puree z dyni”, „roztopione masło” (brak lematu czasownika „roztopić” w klasie przygotowania), „mielone goździki”, „ugotowane buraki”, „mrożone brokuły”, „ser żółty cheddar”, „cebula cukrowa”, „papryki kolorowe” i angielskie „cayenne powder”, „lemon zest”, „chilli flakes”, „green capsicum”, „celery ribs”.

Uwaga: wszystkie trzy zmiany powstały po obejrzeniu wyniku, więc te 3 frazy nie są już w pełni niezależne. Zbiór kontrolny wymaga ok. 300 niezależnych przykładów (patrz plan: linie składników z 12 przepisów).

## 2026-11-20 — słownik: pozycje Matvaretabellen/CIQUAL (zbiory kontrolne nietknięte)
Dodane wpisy `M:` (mascarpone 01.263, ricotta 01.266, skrobia ziemniaczana 05.020, mąka żytnia 05.027, mąka orkiszowa 05.495 [zastępuje „Spelt, uncooked” = ziarno], kefir 01.084, kasza gryczana niepalona 05.231, śmietana 18% 01.087, śmietana 36/37% 01.015; grupy „do wyboru”: jogurt grecki 01.334/01.335, twaróg → kvarg 01.036/01.226 i cottage 01.028 z podpisem „inny produkt: …”).
Zmiana zachowania: „twaróg” bywał pewny (USDA cottage cheese), teraz zawsze „do wyboru”. Pomiaru na zbiorach 1–2 po tej zmianie NIE robiono (są rozwojowe od poprzednich pomiarów).
Znany NIETRAFIONY kandydat: „Kokosmel” (Matvaretabellen 05.445, 648 kcal) — wygląda na suszony miąższ kokosa, nie mąkę kokosową; NIE mapowany. Nie mapowane: śmietana 12% i 30%, maślanka (brak w źródle), feta kozia (01.188; USDA feta zostaje), kasza jaglana (USDA „millet raw” równie dobre), parmezan (USDA ma lepszy opis).
Zasada: pozycja Matvaretabellen/CIQUAL jest „pewna” tylko przez alias słownika albo dokładną nazwę angielską; test `RefSourcesTest`. Znalezione przy integracji: bez tej zasady 3 frazy złotego zbioru („egg whites”, „egg yolks”, „large egg…”) dawały „błędne” pewne z Matvaretabellen.

## 2026-11-20 — partia słownika nr 1 (punkt 8; luki z przepisów rozwojowych, zbiór 3 nietknięty)
Dodane aliasy/wpisy: olej roślinny, goździki mielone, masło roztopione, puree z dyni, dynia pieczona, ogórek szklarniowy, brokuły mrożone, skórka z cytryny, buraki ugotowane, cheddar, papryka kolorowa (do wyboru: czerwona/żółta/zielona), pieprz zmielony/ziarenka, bulion jarzynowy (poprawka: „bulion warzywny” wskazywał minestrone z puszki), listek laurowy, pomidory krojone z puszki, suchy ryż, kardamon (ziarna), kozieradka, schab bez kości, seler łodygowy (EN), musztarda w proszku, cornflour, cayenne, kolby kukurydzy, jarmuż (EN), tymianek świeży, jalapeño (EN), sos sojowy jasny (EN), zielona soczewica (Matvaretabellen), rozmaryn świeży, liście bazylii, ekstrakt z wanilii.
Bez wpisu (brak sensownej pozycji lub niejednoznaczne): likier amaretto, skyr naturalny (Matvaretabellen ma tylko smakowy), cebula cukrowa, cukier wanilinowy, śmietana 12%, bulion mięsny, Chinese cooking wine, choy sum, andouille, lemon wedges, crusty bread, chilli flakes, fire-roasted tomatoes, ribeye/scotch fillet, cane sugar, adobo, corn kernels, pickled onions.
Klasy w kodzie: roztopić, wrzeć (temperatura), nieduży/niewielki (rozmiar). Pomiar rozwojowy (NIE niezależny): zbiór 2 — błędne auto 5,7% [3,4–8,3%] wśród pewnych (14/245), nieznane 4,8%; zbiór 1 — 3,1% [1,5–6,2%] (7/229), nieznane 5,4%. 9 z 20 „błędów” zbioru 2 sprzed partii to pozycje Matvaretabellen/CIQUAL trafione dokładną nazwą EN, których etykiety (must z nazw USDA) nie znają — wada etykiet (reguła 59), nie strojona.
