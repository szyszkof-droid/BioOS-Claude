# Ewaluacja odczytu etykiet

Sprawdza, jak dobrze **lokalny odczyt** (ML Kit OCR + parser tabeli + scalanie zdjęć) radzi sobie z Twoimi opakowaniami.
Bez AI i bez wysyłania czegokolwiek. Zdjęcia i raporty zostają poza repozytorium (`tools/label-eval/photos/`, `tools/label-eval/out/` są w `.gitignore`).

1. Ułóż folder (gdziekolwiek): jeden podfolder na produkt, w nim zdjęcia (`.jpg`/`.png`) i `expected.json` z wartościami **na 100 g**:

   ```
   moje-zdjecia/
     kefir-mlekovita/  1.jpg  2.jpg  expected.json
     platki-owsiane/   1.jpg  2.jpg  3.jpg  expected.json
   ```

   `expected.json`: `{"kcal":41,"protein":3.4,"fat":1.5,"carbs":4.7,"fiber":0,"sodium":40}` — klucze to nazwy pól
   (`kcal, protein, fat, saturated, carbs, sugars, fiber, sodium, potassium, magnesium, zinc, selenium, vitamin_d (IU), iron, calcium, phosphorus, vitamin_b12, vitamin_c, vitamin_e, folate`). Sód w mg; sól przelicz na sód (sól ÷ 2,5) albo wpisz sód z etykiety.
2. Uruchom `.\tools\label-eval\run.ps1 -Photos "C:\...\moje-zdjecia"` (telefon po USB, debugowanie włączone).
3. Na telefonie: Ustawienia → sekcja „O aplikacji” → **Uruchom test odczytu etykiet**.
4. Skrypt pobierze `label-eval-report.txt` do `tools/label-eval/out/` i go wypisze: skuteczność per pole (OK / źle / brak), łącznie i szczegóły błędów.

Pole jest „OK”, gdy odczyt mieści się w tolerancji zaokrągleń (`LabelField.agreeAbs` albo 5%). Wynik mierzy tylko odczyt lokalny — to, co po nim uzupełniłoby AI (na Twoje polecenie), nie jest liczone.
