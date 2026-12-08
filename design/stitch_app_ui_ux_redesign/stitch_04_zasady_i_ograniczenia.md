# Zasady treści i ograniczenia projektowe (dla Stitch i każdego projektanta)

## Treść (UI po polsku)
- Teksty **bezosobowe**: „Zapisano”, „Dodano do szkicu”, „Zrobione”, „Zjedzone” — NIE „Zapisałem”, „Zjadłem”, „Zrobiłem” (żadnych form rodzajowych 1. osoby; użytkownik jest mężczyzną, ale aplikacja jest neutralna).
- Pełne polskie znaki (ą ć ę ł ń ó ś ź ż); daty **dd.mm.rrrr**, godziny gg:mm; liczby z **przecinkiem** dziesiętnym i spacją tysięcy (2 870 kcal, 81,0 kg).
- Brak danych = „—” albo „brak danych” — **nigdy 0**. Szacunek / niepotwierdzone = żółty „!”. Źródło danych odżywczych zawsze widoczne (USDA, Open Food Facts, własny, etykieta, szacunek AI).
- **Żadnych wymyślonych liczb**: w makietach używaj wyraźnie przykładowych danych; nie sugeruj norm, celów ani porad żywieniowych/treningowych „z głowy”. Teksty o jedzeniu bez zachęty do jedzenia więcej/mniej (np. „zapisano mniej niż 1000 kcal, sprawdź, czy wszystko jest wpisane”).
- Zdrowie: bez diagnoz i obietnic zdrowotnych; ból/choroba → „skonsultuj się z lekarzem lub fizjoterapeutą”. Alerty tętna to informacja („strefa 4”), nie rada medyczna. Aplikacja nie jest wyrobem medycznym.
- Motywacja oparta na danych, bez „cringe” (krótko: „Dobry początek. Trzy dni z rzędu to już nawyk w zalążku.”).

## Zachowanie, które projekt musi respektować
- Zapisy tylko po jawnym potwierdzeniu; przyciski zapisu nieaktywne z **powodem w jednej linii** („Rozstrzygnij 2 pozycje, aby zapisać”). Operacje nieodwracalne (usuń sesję GPS, usuń wpis) — okno potwierdzenia z konsekwencją; tam, gdzie się da, „Cofnij” przez 8–10 s.
- Nic nie jest wybierane po cichu (kolejność opcji może faworyzować „moje domyślne” ★, ale bez zaznaczenia).
- Przeszłe dni w Diecie: tylko podgląd (bez edycji); bieżący dzień w seriach „w toku”, nieoceniany.
- Ekran nie gaśnie podczas pomiaru HRV i nagrywania; wskaźnik mikrofonu zawsze widoczny; mikrofon tylko po dotknięciu i przy widocznej aplikacji.
- Klawiatura i dolne paski **nie mogą zasłaniać pola w fokusie**; okna `Dialog` na tym telefonie (vivo) bywają przesunięte — preferuj panele w ekranie.

## Dostępność
- Kontrast tekstu ≥ 4,5:1 (także 11–12 px etykiety), cele dotykowe ≥ 48 px, opis dostępności dla ikon bez tekstu (po polsku, krótki), kolor + ikona/etykieta dla stanów.
- Rozmiar czcionki systemowej do 130% bez ucinania kluczowych liczb.

## Implementowalność (Jetpack Compose Material 3)
- Używaj komponentów, które istnieją natywnie: Card, FilterChip/AssistChip, SegmentedButton, Slider, ModalBottomSheet (lub panel w ekranie), FloatingActionButton, TopAppBar, NavigationBar, LazyColumn, Canvas (pierścienie, wykresy liniowe), AndroidView (mapa).
- Bez: efektów szkła/rozmycia tła, skomplikowanych animacji parallax, niestandardowych kształtów, których nie da się narysować prosto, tekstur, ilustracji rastrowych.
- Mapa (OpenStreetMap, osmdroid) to widok systemowy — projektuj nakładki (przyciski zoom, chip zasięgu) wokół niej.
- Jedna kolumna na telefonie 360–412 dp szerokości; nie projektuj tabletów ani orientacji poziomej.

## Czego nie zmieniać bez decyzji użytkownika
Pięć zakładek (Dziś, Dieta, Kuchnia, Trening, Postępy), ikonę Ustawień na Dziś, kolor akcentu #3FD2A9, czcionkę Inter, tryb ciemny jako jedyny, treść i kolejność pól w formularzach zapisu (waga, sen, gotowość 1–10), nazwy: „Poranek”, „Tydzień”, „Serie”, „Do potwierdzenia”, „Przegląd przed zapisem”.
