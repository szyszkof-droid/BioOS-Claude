# System projektowy BioOS (tokeny) — źródło: `BioTokens` w kodzie i projekt interfejsu

## Kolory (ciemny motyw, jedyny)
| token | hex | użycie |
|---|---|---|
| Background | #0D1117 | tło ekranu |
| Surface | #161B22 | karty, paski, panele |
| Surface raised | #1F2630 | przyciski wtórne, miniatury, FAB mały |
| Outline | #2B3440 | obrys kart 1 px, separatory |
| Text | #E6EAF0 | tekst główny |
| TextSecondary | #A3AEBB | opisy, podpisy, etykiety pól |
| Accent | #3FD2A9 | akcja główna, zaznaczenie, „dobrze” |
| OnAccent | #06241C | tekst/ikony na akcencie |
| AccentContainer | #10241F | tło „dobrych” kart/komunikatów |
| AccentOutline | #1F5A4A | obrys zielonych znaczników |
| Warn | #F5B94B | „do potwierdzenia / szacunek / do wyboru” (znak „!”) |
| WarnOutline | #5A4417 | obrys żółtych znaczników |
| Danger | #FF8A80 | błąd, brak danych krytyczny, „usuń”, odrzucone |
| DangerOutline | #5A2A28 | obrys czerwonych znaczników |
| Data blue | #7AB2FF | wyłącznie białko / strefa 2 / źródło OFF |
Zasady: żółty = „uwaga, to nie jest pewne”, zielony = „zrobione/dobrze/akcja”, czerwony = „problem”; kontrast tekstu ≥ 4,5:1; kolor nigdy jedynym nośnikiem znaczenia (dodaj ikonę lub etykietę).

## Typografia (Inter; cyfry tabelaryczne dla wszystkich liczb)
| rola | rozmiar / waga |
|---|---|
| Tytuł ekranu | 30 / 700, letter-spacing −0,5 |
| Tytuł podekranu / nagłówek planszy | 24–26 / 700 |
| Nagłówek karty | 16–18 / 700 |
| Wartość duża (kcal, ciężar) | 26–40 / 700 |
| Tekst podstawowy | 15 / 600 (tytuł wiersza), 14–15 / 400 |
| Tekst drugorzędny (Small) | 13 / 400–600 |
| Tekst pomocniczy (Helper) | 12 / 400 |
| Podpis ciasny (Caption) | 11 |
| Etykieta sekcji | 12 / 700, wielkie litery, letter-spacing +0,6, TextSecondary |

## Geometria i odstępy
- Margines ekranu 20 px; odstęp między kartami 10–12 px; padding karty 12–16 px.
- Promienie: karta 16–20, panel dolny 24 (góra), przycisk duży 16–20, chip 12 (pigułka 22 dla filtrów), znacznik 8–10, pole tekstowe 12–16, FAB 999.
- Obrys karty 1 px Outline; stan „aktywna/wybrana” = obrys Accent; „uwaga” = obrys WarnOutline.
- Cele dotykowe ≥ 48 px; przyciski: standard 48, akcja 56, akcja główna 64; FAB główny 64–68, mały 52.
- Dolny pasek nawigacji 84 px; ikony 24 px, etykieta 12/600; aktywna zakładka = kolor Accent.
- Cień tylko pod pływającymi akcjami: `0 8px 24px rgba(0,0,0,.5)`.

## Komponenty (istnieją w kodzie: `ui/newui`)
- **BioCard** (karta), **BioSectionLabel**, **BioChip** (≥ 44 px, tony: OK/WARN/DANGER/NEUTRAL), **BioButton** (PRIMARY zielony, OUTLINED, DANGER, GHOST), **BioFab** (z etykietą obok), **BioSegmentedTabs** i **SubTabs** (przełącznik podekranów), **CalorieRingCard** + **MacroBar**, **ReadinessSlider** (1–10, skok 1, „nie wybrano”), **DayNavigator** (‹ Dziś ›), **ProductCard** + **ProductTag** (znaczniki źródła), **MealTypeChips**, **SessionStatusCard** (Kuchnia), **NewSeriesCard**, **HrvEntryCard**, pierścień odliczania (HRV), dolny panel (Atlas), pasek akcji przypięty pod listą.
- Znaczniki tekstowe: „z mowy” (zielony obrys), „!” (żółty, przy szacunku/niepotwierdzonym), „dane niespójne w OFF” (czerwony), źródło („USDA”, „Open Food Facts”, „typowy z N produktów OFF”).
- Ikony: 24 px outline, stroke 2, zaokrąglone zakończenia.

## Układ i ergonomia
- Główna akcja w dolnej prawej strefie kciuka; paski akcji i klawiatura nie mogą zasłaniać pola w fokusie (pole nad paskiem, nie pod).
- Panele szczegółów jako dolny arkusz w ekranie (nie okno modalne); do 56% wysokości, przewijana treść, przyciski akcji przypięte na dole panelu.
- Przełączniki podekranów są segmentami (nie chipami poziomo przewijanymi); chipy filtrów zawijają się (nie przewijają poziomo) — wyjątek: dolny pasek.
- Stany: pusty („Brak …”, nie 0), ładowanie, błąd z przyczyną i następnym krokiem, trwa (pierścień/pasek postępu), „—” dla braku danych.
