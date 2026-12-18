# Przykład do Etapu 15: przepis „Zrazy” (sklejona linia przypraw)

**Źródło danych:** kopia SQLite z vivo V2366GA (`main` `650641a`), 18.12.2026 09:22. Kopię zrobiono przez „Zapisz kopię SQLite”, plik zgrano na komputer i usunięto z telefonu; danych w aplikacji nie zmieniano. Strona źródłowa pobrana raz (HTML) 18.12.2026.

## Rekord `recipes` (id 10)

| Pole | Wartość |
|---|---|
| `name` | `Zrazy` |
| `sourceUrl` | `https://aniagotuje.pl/przepis/zrazy` |
| `origin` | `PASTE` |
| `status` | `READY` |
| `portions` / `pieces` | `8` / `NULL` |
| `prepMinutes` | `180` |
| `tags` | `obiad,mięsne,zrazy` |
| `createdAtMs` / `updatedAtMs` | 18.12.2026 00:26:33 / 00:29:26 |

**Ścieżka importu.**
- Strona **nie ma JSON-LD typu `Recipe`**: są tylko dwa bloki, `WebSite` i `WebPage`. Ścieżka JSON-LD (`JsonLdRecipe`) więc nie zadziałała. Import szedł tekstem strony albo wklejonym tekstem przez AI (`NeedsAi` / `PASTE`).
- Na to wskazuje też `src` pierwszego składnika z doklejonym nagłówkiem strony („Składniki około 700 g …”).
- Logów importu brak: logcat wyczyszczono przy instalacji 18.12 o 08:36.

## `ingredientsJson` (11 pozycji, dokładnie jak w bazie)

| # | productId | name | grams | measure | src |
|---|---|---|---|---|---|
| 1 | 120 | Udziec wołowy | 700 | około 700 g chudszej wołowiny - na osiem zrazów | **Składniki** około 700 g chudszej wołowiny - na osiem zrazów |
| 2 | 126 | Boczek wędzony, surowy | 200 | około 200 g boczku wędzonego lub słoniny | (jak measure) |
| 3 | 121 | Woda | 250 | 1 szklanka wody - 250 ml | (jak measure) |
| 4 | 21 | Cebula, surowa | 300 | 2 średnie cebule - do 300 g | (jak measure) |
| 5 | 122 | Czosnek, surowy | 15 | 3 ząbki czosnku - 15 g | (jak measure) |
| 6 | 127 | Masło klarowane | 25.6 | 2 łyżki masła klarowanego lub smalcu | (jak measure) |
| 7 | 123 | Ogórek kiszony | 70 | 2 mniejsze ogórki kiszone - do 70 g | (jak measure) |
| 8 | 124 | Musztarda | 21.05 | około 4 łyżeczki ulubionej musztardy | (jak measure) |
| 9 | 130 | Grzyby suszone Shii-take (Asia Style) | 15 | kilka suszonych grzybów - mała garść | (jak measure) |
| 10 | 82 | Mąka pszenna | 7.93 | płaska łyżka mąki - na koniec do zagęszczenia sosu | (jak measure) |
| **11** | **23** | **Pieprz czarny mielony** | **1.15** | **przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki** | **przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki** |

Surowy JSON pozycji 11:

```json
{"productId": 23, "name": "Pieprz czarny mielony", "grams": 1.15,
 "measure": "przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki",
 "src": "przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki"}
```

## Strona źródłowa (lista „Składniki” w HTML, 11 linii)

```
około 700 g chudszej wołowiny - na osiem zrazów
około 200 g boczku wędzonego lub słoniny
1 szklanka wody - 250 ml
2 średnie cebule - do 300 g
3 ząbki czosnku - 15 g
2 łyżki masła klarowanego lub smalcu
2 mniejsze ogórki kiszone - do 70 g
około 4 łyżeczki ulubionej musztardy
kilka suszonych grzybów - mała garść
płaska łyżka mąki - na koniec do zagęszczenia sosu
przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki
```

Na liście nie ma listka laurowego; pojawia się tylko w krokach („Dodaj listek laurowy…”).

## Co jest nie tak (do Etapu 15)

1. **Jedna linia, dwa składniki.**
   - Linia „przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki” to etykieta grupy („przyprawy:”) i **dwie pozycje rozdzielone średnikiem**, każda z własną miarą.
   - Zapisała się jako **jeden** składnik: pieprz 1,15 g (≈ pół łyżeczki). **Słodka papryka zniknęła**, choć krok 9 („Po godzinie duszenia dodaj słodką paprykę.”) jej używa.
   - Oczekiwane: dwie pozycje, pieprz czarny mielony (pół łyżeczki) i papryka słodka mielona (płaska łyżeczka), każda z tym samym `src`.
2. **Doklejony nagłówek.** `src` pozycji 1 ma nagłówek sekcji strony („Składniki około 700 g …”). Nie psuje dopasowania, ale fragment źródłowy powinien zaczynać się od linii składnika.
3. **Pokrewne:** reguła dwóch składników w linii (`IngredientNameRules.listParts`, decyzja 88) obsługuje „etykieta: A, B” i „each A and B”. Nie obejmuje separatora „;” po etykiecie ani pozycji, z których **każda ma własną ilość**.
