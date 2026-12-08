# KROK 0 — „Dodaj do dziennika” ze skanera / wyszukiwania (Dieta)

Stan: tylko czytanie kodu, ZERO zmian w kodzie. Data: 2026-11-27. Czeka na akceptację.

## Fakty o istniejących drogach zapisu
- Kuchnia zapisuje posiłek przez `DishService.logDraft(spec, mealType, eatenGrams)` (przegląd → „Zapisz” → `executor.confirm`): `DishCalc.compute` → `PortionCalc.storedFrom` → wpis `nutrition_logs` ze źródłem DATABASE i `ingredientsJson` (składniki zjedzonej porcji, więc wpis da się potem edytować w 2e1–2e3). Danie nie jest zapisywane.
- Produkty liczone w porcjach: `DishService.logProductPortions(productId, count, mealType)`.
- Cofnięcie: `DishService.undoLog(logId)` (tylko wpisy DATABASE) albo `DiaryUndo` (Dieta: usuń + „Cofnij” 8 s, `WINDOW_MS`).
- Typ posiłku: `MealTypeChips` (4 typy; dziś zawsze jest zaznaczony jakiś — tu NIE wolno).
- „Dzień niepełny” (< 1000 kcal) liczą `DayStatusRecorder`/`HistoryView` z dziennika — po zapisie przeliczą się same (nic nowego).
- Ostrzeżenie decyzji 108: `TypicalDeviation` (dziś na szkicu: pozycja wypada z sum i blokuje zapis, wraca po „Potwierdzone z opakowaniem”).

## Proponowana ścieżka (jedna, bez nowej logiki liczenia)
Karta wyniku skanera (2f1) dostaje blok „Dodaj do dziennika”:
1. **Zapis = ta sama droga co Kuchnia**: jednoskładnikowy `DishSpec` (produkt + gramy) → `DishService.logDraft(..., mealType)` (bez zapisywania dania). Produkt porcjowy → `logProductPortions` (pole „Liczba porcji” zamiast ilości).
2. **Typ posiłku**: `MealTypeChips` BEZ zaznaczenia; przycisk „Dodaj do dziennika” nieaktywny z powodem „Wybierz posiłek” (żadnego cichego domyślnego, także z pory dnia).
3. **Ilość**: `AmountInput` z jednostkami (g, ml, łyżka, szklanka, szt.) i chip „1 porcja (… g)”; puste pole = nieaktywny przycisk („Podaj ilość”). Brak gęstości/wagi sztuki = prośba o gramy.
4. **Podgląd** na żywo: kcal/B/T/W dla wpisanej ilości liczone `DishCalc` (ten sam kod co zapis), „!” przy szacunkach AI, „mikro: niekompletne” z flag.
5. **Ostrzeżenia**: OFF „do potwierdzenia !” zawsze widoczne; odchylenie 108 → wpis ZABLOKOWANY do „Potwierdzone z opakowaniem” (jak pozycja szkicu, spójnie z decyzją 108); zwykły niepotwierdzony OFF dozwolony ze znacznikiem w wpisie.
6. **Jedno stuknięcie** „Dodaj do dziennika” (po wyborze posiłku i ilości) → zapis → na planszy karta „Dodano: … (kcal) · Cofnij (8 s)”; plansza gotowa na następny skan. Cofnięcie: `undoLog`.
7. **Tylko dziś** (decyzja 113): wpis z teraźniejszym znacznikiem czasu; godzinę/typ można potem zmienić w edycji wpisu (2e2).
8. **Dzień niepełny**: po zapisie pokazujemy informacyjnie istniejący stan („Dziś: N kcal — do kompletnego dnia brakuje …”, próg 1000 kcal), bez nowych reguł.
9. „Użyj w Kuchni” zostaje jako druga opcja (drugi przycisk, mniejszy). Zapis do dziennika tylko z przycisku; skan sam niczego nie zapisuje (produkt w „Moich produktach” jak dotąd).

## Pytania do decyzji
1. **Szukaj produktu** (FAB): ta sama plansza z polem wyszukiwania nad kartą wyniku (wyniki z bazy własnej/startowej/PL/internetu jak w pasku wyboru) — rekomenduję — czy akcja „Dodaj do dziennika” na karcie w Produktach?
2. **Odchylenie 108**: blokada do „Potwierdzone z opakowaniem” (rekomendacja) czy tylko ostrzeżenie?
3. **Cofnięcie**: `undoLog` (rekomendacja, tylko wpisy z silnika dań) czy `DiaryUndo` jak w Diecie?
4. **Niepotwierdzony OFF bez odchylenia**: dozwolony z „!” w wpisie (rekomendacja) czy wymaga potwierdzenia?
5. **Podsumowanie dnia po zapisie** (pkt 8): pokazać, czy pominąć?
6. **Produkt porcjowy**: pole „Liczba porcji” (krok 0,5) zamiast ilości?
7. Test na telefonie: każdy zapis do dziennika dopiero po osobnej zgodzie z planem; do czasu zgody sprawdzam tylko układ i stany nieaktywne.
