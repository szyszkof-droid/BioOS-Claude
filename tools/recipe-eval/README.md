# Ewaluacja importu przepisów

Sprawdza, jak wybrane modele AI radzą sobie z porządkowaniem przepisów **na Twoich fiksturach**, a jak kontrola w kodzie (pokrycie składników w tekście,
przeliczenia ilości, alternatywy, opcjonalne). Fikstury i klucze są **poza repozytorium** (klucze zostają w telefonie, w Ustawieniach).

## Fikstury
Folder (gdziekolwiek, np. `C:\Gry\BioOS-eval\recipe-eval`): dla każdego przepisu dwa pliki o tej samej nazwie:

```
bulki-twarogowe.txt              tekst strony/przepisu (to, co normalnie trafia do AI)
bulki-twarogowe.expected.json    oczekiwany wynik
```

`expected.json`:

```json
{
  "min_steps": 3,
  "ingredients": [
    {"match": "twar", "grams": 250},
    {"match": "jajk", "pieces": 2},
    {"match": "mleka", "ml": 250},
    {"match": "posypka", "optional": true}
  ],
  "forbidden": ["ciecier"],
  "alternatives": [["płatki owsiane", "kasza gryczana"]]
}
```

* `match` — początek słowa z nazwy składnika (z odmianą: „twar” = twaróg/twarogu); `grams` / `ml` / `pieces` — oczekiwana ilość ODCZYTANA przez kod z linii (g, ml i sztuki wprost; miary domowe typu łyżka liczone są z danych produktu poza tym testem);
* `forbidden` — słowa, których w tekście NIE ma (składnik z takim słowem w wyniku = składnik spoza tekstu);
* `alternatives` — pary „X lub Y” (Y ma być rozpoznane jako alternatywa X); `optional` — czy składnik ma być oznaczony jako opcjonalny.

## Uruchomienie
1. `.\tools\recipe-eval\run.ps1 -Fixtures "C:\Gry\BioOS-eval\recipe-eval"` (telefon po USB) — wgrywa fikstury do `recipe-eval` w pamięci aplikacji.
2. Na telefonie: Ustawienia → „O aplikacji” → **Test importu przepisów**: zaznacz modele (lista modeli dostawcy z Ustawień), uruchom. To płatne wywołania z Twojego klucza (po jednym na fiksturę i model).
3. Skrypt pobiera `recipe-eval-report.txt` do `tools/recipe-eval/out/` (w `.gitignore`) i go wypisuje.

Raport na model: trafność i kompletność składników, składniki spoza oczekiwanych, składniki spoza tekstu (odrzucone przez kontrolę w kodzie / bez fragmentu), zakazane trafienia,
poprawność ilości, rozpoznanie alternatyw i opcjonalnych, liczba kroków, koszt (szacunek tokenów = znaki/4; dostawcy nie zawsze zwracają zużycie).

## Dodanie nowego dostawcy (np. Anthropic Messages API) — NIE jest zrobione, wymaga Twojej zgody
Zmiany: `AiProvider` + `AiProviders` (żądanie `POST /v1/messages` z `x-api-key` i `anthropic-version`, `system`, `messages`, `max_tokens`, `temperature`; odpowiedź z `content[].text`),
`AiParsers` (wyciąganie tekstu), `ConfigRepository` (klucz i lista modeli), lista modeli w Ustawieniach (pobieranie `GET /v1/models`), klasyfikacja błędów, ekran „Jakie dane idą do AI”, testy.
Tryb strukturalny: narzędzie z `input_schema` (wymuszone `tool_choice`) zamiast `response_format`.
