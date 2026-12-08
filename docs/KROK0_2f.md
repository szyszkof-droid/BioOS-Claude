# KROK 0 — etap 2f: Skaner (plansza „Dieta: skaner etykiet”)

Stan: tylko czytanie kodu, ZERO zmian w kodzie. Data: 2026-11-27. Czeka na akceptację użytkownika.

## 1. Mapa istniejących przepływów

| Przepływ | Wejście | Po skanie / zdjęciu | Dokąd trafia wynik | Akcje, które już istnieją |
|---|---|---|---|---|
| **Produkty → EAN** (`ProductsScreen`, `ProductsViewModel`) | pole „Kod kreskowy (EAN)” + „Szukaj kodu”, przycisk „Skanuj” (`vm.startScan`) | `BarcodeScanner` pełny ekran → `vm.onScanned` → `lookupBarcode` | **Do „Moich produktów”** (`ProductRepository.lookupBarcode` ZAPISUJE znaleziony produkt z OFF/polskiej bazy od razu jako `confirmed = false`); komunikat + lista przefiltrowana do produktu | karta produktu: Edytuj, Sprawdzone (`confirmOff`), Usuń, Dodaj porcję (tylko produkty porcjowe); nieznany kod → karta „Nie ma tego produktu w bazach”: **Zrób zdjęcia etykiety** (`LabelPhotosScreen(barcode)`) / **Wpisz ręcznie** (edytor z kodem) |
| **Kuchnia** (`KitchenChatScreen`, `KitchenChatController.onScanned`) | ikona skanera w pasku wpisywania (`cameraGate` → `BarcodeScanner`) | `barcodes.lookup(code)` (ten sam `lookupBarcode`) | **Karta `ScanPromptCard` w rozmowie**: znany → nota + pole „Ilość (g)” + **„Dodaj do szkicu”** (`confirmScan` → `ToolCall.AddIngredient` z `productId`); nieznany → „NIEZNANY” + „Dodaj do szkicu” jako nieznany (blokuje zapis dania) + **„Dodaj z etykiety”** (`products:new:<kod>`) + „Anuluj” | wariant `scanTarget` (brakujący składnik): znaleziony produkt przypisany od razu do tej linii (`AssignProduct`) |
| **Zdjęcia etykiety** (`LabelPhotosScreen`, `LabelSession`) | Produkty → „Dodaj ze zdjęć”, akcja przy nieznanym kodzie, „Ze zdjęć” z Kuchni, propozycja z paska wyboru | do 6 zdjęć (aparat przez `cameraGate` albo galeria), OCR lokalny ML Kit, kod ze zdjęcia (ta sama drabina `lookupBarcode`: „dodano jako do potwierdzenia”), AI ze zdjęcia TYLKO po kliknięciu, podgląd + edycja (`LabelEdit`) | po zaznaczeniu „Liczby sprawdzone z opakowaniem” → `ProductRepository.save` → **nowy produkt `LABEL_PHOTO` w „Moich produktach”**; `onSaved(id)` (formularz przepisu / pasek wyboru przypisuje go do składnika) i `onDone(komunikat)` | pola do poprawy, „Wyślij do AI”, „Wyślij wszystkie zdjęcia do AI”, pominięte pola |
| **Formularz przepisu / pasek wyboru** (`RecipeForm`, `ProductPickerBar`) | ikona aparatu w pasku | `BarcodeScanner` albo `LabelPhotosScreen(onSaved)` | produkt przypisany do EDYTOWANEGO składnika (ilość zostaje) | — |

**Zgoda na aparat:** `rememberPermissionGate(Perms.camera(), komunikat)` — prośba dopiero w kontekście kliknięcia (skan/zdjęcie), po zgodzie akcja startuje sama; odmowa = komunikat po polsku z drogą ręczną (EAN ręcznie / galeria) + wskazówka „Ustawienia → Aplikacje → BioOS”. Trzy niezależne bramki: `ProductsScreen:100`, `KitchenChatScreen:113`, `LabelPhotosScreen:183` (+ formularz przepisu). `BarcodeScanner` sam uprawnień nie prosi; kamera działa tylko przy widocznym ekranie, zdjęć nie zapisuje; kod przechodzi `BarcodeStabilizer` (suma EAN, 2 odczyty).

**Droga zapisu (NIE zmieniamy):** `lookupBarcode` (własne → baza PL → OFF) → `store.insert` (niepotwierdzony); „do potwierdzenia” zdejmują: `confirmOff` (Produkty „Sprawdzone”), `confirmProduct` (Kuchnia „Potwierdzone z opakowaniem”), `ProductRepository.save` z `checkedWithPackage` (etykieta). **Decyzja 108:** ostrzeżenie o odchyleniu od typowej wartości liczy dziś `DraftEvaluator` dla pozycji SZKICU (pozycja wypada z sum, blokuje zapis, wraca po „Potwierdzone z opakowaniem”); przy samym skanie go nie ma.

## 2. Projekt planszy „Dieta: skaner etykiet” (nowy układ, tylko z flagą)

- Zakładki: **Kod kreskowy | Etykieta** (bez „Danie”).
- *Kod kreskowy:* podgląd kamery (`BarcodeScanner`) + pole EAN ręcznie; pod spodem **karta wyniku**: nazwa i marka, **kcal / B / T / W na 100 g** (`ProductCardModel`, z przecinkiem), znaczniki źródła i **„OFF !”** / „do potwierdzenia !” / ostrzeżenie jakości, chip **„Potwierdzone z opakowaniem”**, pole **ilości** (jednostki, `AmountInput` z danymi produktu), przycisk główny **„Dodaj do szkicu”**.
- *Etykieta:* sesja zdjęć (`LabelPhotosScreen`) w ramce planszy, bez zmiany logiki OCR/AI/zapisu.
- Pasek akcji pod listą (jak w edycji wpisu), `imePadding`, FAB-y/pasek nie zasłaniają pól, przecinek dziesiętny.

## 3. Pytania do decyzji

1. **Dokąd trafia wynik, gdy użytkownik wchodzi z Diety/Produktów (bez szkicu)?** Dziś „Dodaj do szkicu” istnieje tylko w Kuchni. Faktem jest, że skan JUŻ zapisuje produkt do „Moich produktów” (niepotwierdzony). Warianty:
   - **A1 „Użyj w Kuchni”** — przycisk główny otwiera NOWĄ rozmowę (jak FAB, `kitchen:new`) i wkłada produkt z ilością do jej szkicu (`AddIngredient` z `productId`). Nowy przepływ (mały kod: `KitchenEntry` + wywołanie kontrolera), brak zapisu do dziennika bez przeglądu. *Rekomendacja.*
   - **A2 „Tylko Moje produkty”** — plansza kończy się na produkcie (już zapisanym) + akcje, które istnieją: „Potwierdzone z opakowaniem”, Edytuj, „Dodaj porcję” (produkty porcjowe); „Dodaj do szkicu” widoczne tylko w kontekście rozmowy Kuchni.
   - **A3 „Dodaj do dziennika”** — bezpośredni zapis posiłku (produkt + ilość). Dla zwykłych produktów NIE istnieje (jest tylko `logProductPortions` dla porcjowych; reszta idzie przez szkic → przegląd → „Zapisz”) — nowa akcja zapisu, wymagałaby osobnej decyzji; odradzam.
   - Wariant łączony (propozycja): z kontekstem rozmowy przycisk = „Dodaj do szkicu” (jak dziś), bez kontekstu = „Użyj w Kuchni” (A1) + stan „zapisano w Moich produktach”.
2. **Ostrzeżenie o odchyleniu (108) na karcie wyniku:** pokazać informacyjnie przy skanie (czysta funkcja `TypicalDeviation`, droga zapisu bez zmian), czy zostawić jak dziś (dopiero po dodaniu do szkicu)?
3. **Nieznany kod / bez kompletnych wartości:** po skanie przełączyć zakładkę na „Etykieta” z kodem (`LabelStart(barcode)`) zamiast dzisiejszej karty z dwoma przyciskami?
4. **Podgląd kamery:** dziś skaner jest pełnoekranowy; w planszy ma być oknem nad kartą wyniku (zmiana układu `BarcodeScanner`, logika bez zmian) — akceptujesz?
5. **Ilość:** pole z jednostkami (`AmountInput` z danymi produktu) zamiast „Ile gramów” oraz liczba porcji dla produktów porcjowych — akceptujesz?
6. **Zgoda na aparat:** zostaje jak jest (bramka w kontekście kliknięcia, komunikat po odmowie); plansza używa tej samej `rememberPermissionGate`.

Zasady 2f: tylko prezentacja (poza decyzjami powyżej), flaga, stary układ bez zmian, `lookupBarcode` i „do potwierdzenia” bez zmian, bez nowych akcji bez decyzji.
