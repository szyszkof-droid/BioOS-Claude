# BioOS na vivo — przegląd interfejsów Stitch

[Bieżący stan do weryfikacji, ostatnie poprawki diety i cardio oraz wersja APK na vivo](WERYFIKACJA_GPT_BIOOS.md)

**8 grudnia 2026 · GPT BioOS · nowy interfejs.** Eksport zawiera 76 plansz HTML, w tym warianty z różnymi danymi, błędy, potwierdzenia i stany po wykonaniu akcji. Każda plansza ma poniżej jeden wpis.

| Gotowa | Wymaga poprawki | Brakuje ekranu lub stanu |
|---:|---:|---:|
| 75 | 1 | 0 |

„Gotowa” oznacza, że główna czynność z planszy ma odpowiednik dostępny w aplikacji. Ocenę oparto na treści eksportu, wejściach z menu, kodzie widoków, istniejących testach i podglądach Compose. „Wymaga poprawki” wskazuje konkretną różnicę w istniejącym przepływie. „Brakuje ekranu” obejmuje także brak akcji prowadzącej do zaprojektowanego stanu. Liczby opisują pokrycie funkcji. Porównanie widoków z vivo z 76 planszami obejmuje także wybrane stany z przykładowymi danymi i formularze przy otwartej klawiaturze.

Na vivo V2366GA do testów służy ikona **GPT BioOS** (`com.bioos.platform.gpt`). Po przeglądzie pól i list zainstalowana wersja ma SHA-256 `05A7FE744A097C9C0A670F6AE9965A9637545FE668F86AD8D714B5421056A071`. Suma pochodzi z porównania APK na komputerze z pakietem na vivo. Na vivo potwierdzono, że dotknięcie przycisku w pustym szkicu aktywuje pole składnika i otwiera klawiaturę. Na vivo sprawdzono przejście Dieta → Skan kodu → Etykieta i powrót z wizjera do formularza ręcznego. Po wybraniu dwóch zdjęć Animal Flex z galerii na vivo formularz automatycznie pokazał 9 kcal i 1 g tłuszczu na saszetkę (8 tabletek). Obie liczby odczytano lokalnie. Osobny test na telefonie sprawdził źródło wartości przed wyświetleniem formularza. W poprzedniej wersji po zrobieniu zdjęcia brakowało 353 kcal, a białko zmieniło się z 7,09 na 2 g / 100 g. W aktualizacji formularz zachowuje odczyt z chwili wykonania zdjęcia i pokazuje źródła przy rozbieżnościach. Na telefonie jest też starsza, osobna aplikacja BioOS (`com.bioos.platform`). [Mapa nawigacji](../app/src/main/java/com/bioos/ui/nav/AppRoute.kt)

**Ręczne wpisywanie i wybór z list, 8 grudnia.** Na vivo w Kuchni zmieniono 150 g na 125,5 g przy otwartej klawiaturze. Po zatwierdzeniu baza szkicu i ponownie otwarty przegląd pokazały nową ilość. W „Moich przepisach” wyszukano i wybrano inny produkt, wpisano 137,55 g i dotknięto „Zapisz” przy widocznej klawiaturze. Po ponownym wejściu składnik i gramatura zgadzały się z wyborem. Pole ilości zajmuje pełną szerokość, a zapis jest dostępny u dołu formularza. Wpis z dwoma przecinkami wymaga poprawienia przed zapisem. Formularze korzystają ze wspólnej obsługi miejsca nad klawiaturą. Dłuższe okna ze składnikami, porcjami i opcjami można przewijać. Próby zapisu wykonano na oddzielnych danych testowych. Na vivo przeszło także 226 testów kontrolek i ekranów. Sprawdzono dotykiem pole kroków nowego przepisu oraz wybór i otwarcie licencji Inter. W pełnym zestawie na komputerze przeszło 358 z 359 testów; test otwarcia tej licencji przekroczył limit czasu w grupie, przeszedł uruchomiony pojedynczo. Po zakończeniu usunięto oba pakiety testowe i uruchomiono główne GPT BioOS.

Na vivo przetestowano pełną ścieżkę od pustej zakładki Cele przez trzy kroki kreatora do ponownego otwarcia zapisanego makrocyklu. W kopii testowej pulpit pokazał przysiad 90 kg × 5 i limit talii 85 cm. Kopię usunięto po próbie.

Do prób z przykładowymi danymi na vivo służy osobna kopia GPT BioOS. Po próbie usuń kopię, jej pakiet testowy i utworzone przez test pliki w pamięci współdzielonej. W głównym GPT BioOS własne ćwiczenie „Wyciskanie hantli na skosie 30°” należy do użytkownika.

8 grudnia na vivo V2366GA przeszło 249 testów ekranów i 14 scenariuszy w osobnej kopii aplikacji. Sprawdzono m.in. powrót do filtra historii po zmianie nazwy ćwiczenia, zapis wzoru HRmax po restarcie, kreator celu, zgodność serii przeliczeniowych w Atlasie i Postępach oraz zawartość eksportu SQLite i JSON. W wyborze produktu przycisk Open Food Facts przeniesiono do nagłówka. Przy otwartej klawiaturze potwierdzono co najmniej 48 dp miejsca na wyniki i wybór drugiego produktu z listy. Po próbie usunięto kopię testową z danymi i zainstalowano poprawkę w głównym GPT BioOS.

Podczas porównania z planszami Stitch 8 grudnia na vivo o rozmiarze ekranu 1080 × 2400 px wykryto ucięcie dolnych przycisków kreatora celu. Po osadzeniu kreatora w oknie aplikacji i zmianie sposobu dopasowania do klawiatury nagłówek zostaje na ekranie. Po wpisaniu wagi, ciężaru i limitu talii stuknięto kolejno oba przyciski Dalej oraz Aktywuj makrocykl. Każdy przycisk kończył się 36 px ponad klawiaturą. Na ekranie edycji posiłku przycisk Zapisz miał ten sam odstęp. Po zmianie 100 g skyru na 150 g zapisano 90 kcal i 15 g białka. Pasek wyboru posiłku pokazuje nazwę drugiego śniadania, a obraz z aparatu w trybie tabeli kończy się pod zakładkami skanera. Zrzuty z testów są zestawione z oryginałami w raporcie [Porównanie Stitch i vivo](../../Porównanie%20Stitch%20i%20vivo.html). Testy wykonano na oddzielnych danych. Część stanów, m.in. aktywna sesja cardio i odczyty pasa, korzystała z symulowanych pomiarów.

## Kolejność prac

Plansze 50–54 są dostępne w Postępy → Cele. Karta własnego ćwiczenia (41) jest dostępna w Atlasie. Na planszy 5 dostępne są ręczna i automatyczna kopia SQLite, eksport JSON i trzy zbiory CSV. Plansze 16, 45 i 46 obsługują podgląd, przywrócenie i cofnięcie. W ustawieniach tętna są cztery wzory HRmax (18, 26) i podgląd pięciu stref (31). Plansza 31 ma również ustawienia sygnalizacji podczas wysiłku. Plansza 11 ma tygodniowy harmonogram powiadomień na 45 minut przed treningiem. Na vivo pozostaje ograniczenie dostarczania po zamrożeniu aplikacji. Plansza 38 obsługuje pomiar szczytu z pasa i wpis wyniku wykonanej próby. Na vivo sprawdzono odczyt kodu z opakowania (59). Do odbioru pozostaje punktualność przypomnień (11). Szersze testy przypadków brzegowych wracają po przeniesieniu interfejsów.

1. **Trening → Siła → Dodaj ćwiczenie spoza planu** (25). Wdrożono wyszukiwanie, filtry i przejście do aktywnej serii. Test nawigacji obejmuje fragment polskiej nazwy, angielską nazwę katalogową, ulubione, pusty wynik oraz powrót do planu bez zapisu sesji. Trwałe wstawianie ćwiczenia do planu pozostaje osobną decyzją.
2. **Trening i historia** (58, 43, 44, 1). Dostępne są filtry Atlasu, wybór zamiennika i podsumowanie zakończonej sesji. Historię w Postępach można filtrować według okresu, obecności pomiaru tętna i wybranego ćwiczenia. Rozkład tonażu i lista sesji dotyczą tego samego wyboru.
3. **Dieta i Skaner.** Usuwanie wpisu pokazuje wpływ na bilans i daje 10 sekund na cofnięcie (69–70). Skaner obsługuje niepełny odczyt, ręczne uzupełnienie i potwierdzenie rozbieżnych kcal (61–64). Wizjery kodu i tabeli (59–60) działają w aplikacji. Kolejny odbiór obejmuje odczyt z opakowania oraz ocenę czytelności podglądu. Wpis z rozbieżnością pozwala przeliczyć kcal i przywrócić wartość z etykiety (65–67). Wklejanie i cofnięcie zestawu działa w grupach posiłków (71–72). Drugie śniadanie ma osobną grupę i przycisk dodawania produktu (73–74).
4. **Postępy i Ustawienia.** Historia obwodów ma wybór okresu (34). Karta serii ma wspólny widok zasad (56). Kolekcja odznak pokazuje postęp obu serii (55). Wiersz serii ze zużytą tarczą otwiera szczegóły ochrony i odnowienia (57). Kreator zapisuje makrocykl, a zastosowanie celu żywieniowego wymaga zaznaczenia opcji w kroku 3. Na vivo sprawdzono zapis wyboru Nes/HUNT i przełączenie sposobu wyliczania pięciu stref.
5. Po interfejsach pozostają odbiór i poprawki codziennych ścieżek oraz uzgodnione funkcje żywieniowe, w tym jadłospis tygodniowy z zakupami i wyszukanie brakującego produktu w Open Food Facts. Rozpoznawanie mowy i Live wracają na końcu.

**Do przypomnienia przy rozpoczęciu prac nad cardio na maszynach.** Sprawdzić model urządzenia na siłowni i obsługiwany protokół (ANT+ lub Bluetooth FTMS). Rozważyć wspólny zapis danych bieżni, roweru, schodów, steppera lub wioślarza i tętna z pasa. Dla bieżni uwzględnić tempo, zmiany tempa i nachylenie. Celem są wskazówki dotyczące kondycji i wytrzymałości.

## Mapa plansz

Numer odpowiada kolejności pliku `code.html` w ZIP-ie. Kolumna „Gdzie szukać” podaje obecną ścieżkę albo najbliższe lub docelowe miejsce, jeśli widoku brakuje. Link prowadzi do kodu lub testu, na którym opiera się wpis.

### Dziś

| Plansza | Gdzie szukać | Status | Co pokrywa obecna aplikacja |
|---|---|---|---|
| 33. Dziś | Dziś · ekran główny | Gotowa | Bilans, poranek, plan treningowy i serie mają wspólny ekran z podglądem Compose. [NewTodayScreen](../app/src/main/java/com/bioos/ui/newui/NewTodayScreen.kt) |
| 47. Poranny check-in | Dziś → Poranek → pełny check-in | Gotowa | Formularz poranny ma zapis częściowy, pominięcie i powrót. [NewMorningScreenTests](../app/src/uiTests/java/com/bioos/ui/NewMorningScreenTests.kt) |
| 17. Pomiar HRV przed startem | Dziś → Pomiar HRV | Gotowa | Stan pasa, warunek startu, przygotowanie i ostatni wynik. [NewHrvScreen](../app/src/main/java/com/bioos/ui/newui/NewHrvScreen.kt) |
| 76. Trwający pomiar HRV | Dziś → Pomiar HRV → rozpoczęty protokół | Gotowa | Odliczanie i dane nagrania sprawdzone w Compose. Pomiar z rzeczywistym H9 pozostaje do odbioru. [HrvScreenTransitionTest](../app/src/test/java/com/bioos/ui/HrvScreenTransitionTest.kt) |
| 55. Odznaki i serie nawyków | Dziś → Serie nawyków → Kolekcja odznak | Gotowa | Pięć progów dla każdej serii, aktualna ranga i liczba brakujących dni. Na vivo obie serie pokazały 3 dni do Brązu, a próbna seria pięciu kompletnych dni pokazała Brąz i 4 dni do Srebra. [SeriesBadgeCollection](../app/src/main/java/com/bioos/ui/newui/SeriesBadgeCollection.kt) |
| 56. Regulamin serii i tarczy | Dziś → Serie nawyków → Zasady serii i tarczy | Gotowa | Widok opisuje kwalifikację dnia dla obu serii, siedmiodniowe okno ochrony i progi rang. Na vivo sprawdzono wejście z karty, przewijanie oraz powrót przyciskiem i systemowym Wstecz. [NewSeriesCard](../app/src/main/java/com/bioos/ui/newui/NewSeriesCard.kt) |
| 57. Zużyta tarcza | Dziś → Serie nawyków → Szczegóły tarczy | Gotowa | Przy zużytej tarczy widać datę i powód jej użycia oraz termin powrotu z liczbą pozostałych dni. Na vivo sprawdzono obie serie na danych testowych, również przesunięcie terminu po kolejnej wpadce. [NewSeriesCard](../app/src/main/java/com/bioos/ui/newui/NewSeriesCard.kt) |

### Dieta i Kuchnia

| Plansza | Gdzie szukać | Status | Co pokrywa obecna aplikacja |
|---|---|---|---|
| 19. Dziennik | Dieta → Dziennik | Gotowa | Nawigacja po dniach, grupy posiłków i podsumowanie są połączone z wpisami. [NewDietaScreen](../app/src/main/java/com/bioos/ui/newui/NewDietaScreen.kt) |
| 20. Edycja wpisu | Dieta → dzisiejszy wpis → Edytuj | Gotowa | Na vivo sprawdzono zmianę porcji 50 g na 100 g. Tytuł wpisu pokazał 100 g, a białko wzrosło z 1 g do 2 g. Edycja obejmuje także zmianę produktu, składników i podgląd sum przed zapisem. [NewLogEditScreen](../app/src/main/java/com/bioos/ui/newui/NewLogEditScreen.kt) |
| 69. Potwierdzenie usunięcia wpisu | Dieta → edycja wpisu → Usuń wpis | Gotowa | Wspólne potwierdzenie dla wpisu ręcznego i edytora składników pokazuje zmianę kcal i makro, sumę dnia po usunięciu oraz pozostałe wpisy w posiłku. [DiaryDeleteDialog](../app/src/main/java/com/bioos/ui/newui/DiaryDeleteDialog.kt) |
| 70. Usunięty wpis i Cofnij | Dieta → wpis → usuń | Gotowa | Każdy usunięty wpis ma własne 10 sekund na cofnięcie. Przywrócenie zachowuje identyfikator, czas, składniki i wartości wpisu. [DiaryDeletions](../app/src/main/java/com/bioos/modules/nutrition/DiaryDeletions.kt) |
| 65. Niespójny produkt w dzienniku | Dieta → Dziennik → podsumowanie dnia i wpis | Gotowa | Wpis pojedynczego produktu z etykiety pokazuje ostrzeżenie i porównanie kcal dla zapisanej porcji. Na vivo wiersz testowy pokazał 465 kcal i ok. 245 kcal z makro. W dzienniku zapisany wpis 100 g miał 353 kcal i 2 g białka bez ostrzeżenia. Podsumowanie wskazuje, że bilans obejmuje kcal z etykiety. Na vivo w teście dwóch dni ostrzeżenie było widoczne przy 465 kcal, zniknęło po przejściu na dzień z 353 kcal i wróciło po powrocie. Wybór źródła energii opisują plansze 66–67. [DiaryEntryRow](../app/src/main/java/com/bioos/ui/newui/DiaryEntryRow.kt) |
| 66. Bilans po przeliczeniu z makro | Dieta → wpis z rozbieżnością | Gotowa | Na vivo przycisk przeliczył testowy wpis z 465 na 245 kcal. Suma testowego dnia zmieniła się z 565 na 345 kcal, a zapis porcji zachował pierwotne 465 kcal. [DiaryEntryRow](../app/src/main/java/com/bioos/ui/newui/DiaryEntryRow.kt) |
| 67. Cofnięcie przeliczenia kcal | Dieta → wpis z rozbieżnością | Gotowa | Na vivo sprawdzono szybkie „Cofnij” i osobno przywrócenie po ponownym otwarciu ekranu. Obie akcje przywróciły 465 kcal wpisu, 565 kcal dnia i ostrzeżenie. [DiaryEnergyChange](../app/src/main/java/com/bioos/modules/nutrition/DiaryEnergyChange.kt) |
| 71. Wklejenie posiłku z wczoraj | Dieta → grupa posiłku | Gotowa | Na vivo wklejenie trzech pozycji wczorajszej przekąski (318 kcal) zmieniło sumę testowego dnia z 353 na 671 kcal. Przycisk jest dostępny w grupach z wpisami tego samego typu z poprzedniego dnia. [NewDietaScreen](../app/src/main/java/com/bioos/ui/newui/NewDietaScreen.kt) |
| 72. Cofnięcie wklejenia | Dieta → grupa po wklejeniu | Gotowa | Na vivo wybrano „Cofnij” w ciągu 10 sekund. Wszystkie trzy kopie usunięto, suma dnia wróciła do 353 kcal. Sprawdzono także zachowanie wczorajszych wpisów. [DiaryMealCopies](../app/src/main/java/com/bioos/modules/nutrition/DiaryMealCopies.kt) |
| 73. Dodaj produkt do drugiego śniadania | Dieta → grupa posiłku → Dodaj | Gotowa | Drugie śniadanie jest widoczne także bez wpisów. Na vivo przycisk tej grupy otworzył wybór produktu, a zapis przypisał wybrany skyr do drugiego śniadania. [NewDietaScreen](../app/src/main/java/com/bioos/ui/newui/NewDietaScreen.kt) |
| 74. Drugie śniadanie po dodaniu skyru | Dieta → Dziennik | Gotowa | Na vivo porcja 200 g skyru dodała 130 kcal i 24 g białka do drugiego śniadania. Suma osobnego dziennika testowego wzrosła z 1239 do 1369 kcal. Sprawdzono ekran i zapisany wpis. [NewDietaScreen](../app/src/main/java/com/bioos/ui/newui/NewDietaScreen.kt) |
| 21. Produkty, dania i przepisy | Dieta → Produkty i dania | Gotowa | Wszystkie trzy sekcje mają wejścia z tej samej strony. [ProductsHub](../app/src/main/java/com/bioos/ui/products/ProductsHub.kt) |
| 8. Tworzenie i edycja przepisu | Dieta → Produkty i dania → Moje przepisy → formularz | Gotowa | Formularz jest połączony z biblioteką przepisów. Do odbioru wizualnego na vivo. [RecipeForm](../app/src/main/java/com/bioos/ui/dishes/RecipeForm.kt) |
| 68. Porcja twarogu i wybór źródła kcal | Dieta → Dziennik → edycja wpisu z produktem | Gotowa | Po zmianie porcji z 250 g na 500 g na vivo sprawdzono oba źródła energii. Etykieta: 930 kcal, suma dnia 1030 kcal. Makro: 490 kcal, suma dnia 590 kcal. Po ponownym otwarciu zaznaczony był zapisany wariant. Anulowanie zachowało poprzednią wartość. Test używał osobnego dziennika. [NewLogEditScreen](../app/src/main/java/com/bioos/ui/newui/NewLogEditScreen.kt) |
| 49. Suplementy i mikroskładniki | Dieta → Suplementy i mikro | Gotowa | Własny harmonogram z porcją i porą, odhaczanie dawek na dziś oraz sód, potas, wapń i błonnik z dziennika. Na vivo sprawdzono dodanie, odhaczenie, powrót do zakładki, usunięcie pozycji, odczyt sodu i oznaczenie niepełnych danych. [SupplementsScreen](../app/src/main/java/com/bioos/ui/newui/SupplementsScreen.kt) |
| 12. Asystent i szkic posiłku | Kuchnia → rozmowa | Gotowa | Lista składników, ilości i pozycji do wyjaśnienia jest podłączona do szkicu. [NewKitchenBody](../app/src/main/java/com/bioos/ui/newui/NewKitchenBody.kt) |
| 22. Przegląd gotowego szkicu | Kuchnia → szkic → przegląd przed zapisem | Gotowa | Porcja, typ posiłku i potwierdzenie zapisu mają działającą ścieżkę. [KitchenDraftNavigationTest](../app/src/test/java/com/bioos/ui/KitchenDraftNavigationTest.kt) |
| 42. Przegląd z nierozstrzygniętym składnikiem | Kuchnia → szkic z brakującym produktem → przegląd | Gotowa | Nierozstrzygnięty składnik widać przed zapisem. Działa powrót do korekty. [KitchenDraftNavigationTest](../app/src/test/java/com/bioos/ui/KitchenDraftNavigationTest.kt) |

### Skaner i etykiety

| Plansza | Gdzie szukać | Status | Co pokrywa obecna aplikacja |
|---|---|---|---|
| 7. Kod kreskowy i karta wyniku | Dieta → Skan kodu | Gotowa | Wyszukanie produktu, ilość i akcje dla dziennika oraz Kuchni są podłączone. [NewScannerTests](../app/src/uiTests/java/com/bioos/ui/NewScannerTests.kt) |
| 29. Etykieta i OCR | Dieta → skaner → Etykieta | Gotowa | Odczyt ze zdjęć, pola, korekta oraz zapis produktu mają osobny widok. [NewLabelPhotosView](../app/src/main/java/com/bioos/ui/newui/NewLabelPhotosView.kt) |
| 59. Aktywny wizjer kodu i OCR | Dieta → skaner → otwórz aparat | Gotowa | W skanerze można przełączyć aktywny aparat między kodem EAN a tabelą. Tryb kodu ma ramkę i przekazuje stabilny EAN do istniejącego wyszukiwania. Na vivo sprawdzono przejście do wizjera tabeli. Sprawdzono też zbliżenia 1×, 2× i 5× oraz przełączenie lampy. Na vivo aparat odczytał EAN 5906827008104. Wyszukiwanie otworzyło kartę „Ryż Parboiled (Melvit)” ze źródłem OFF i oznaczeniem „do potwierdzenia”. [BarcodeScanner](../app/src/main/java/com/bioos/ui/products/BarcodeScanner.kt) |
| 60. Aktywny wizjer tabeli wartości | Dieta → Skan kodu → Etykieta | Gotowa | Ramka i licznik rozpoznanych pól działają na żywym obrazie. Na vivo potwierdzono zmianę zbliżenia 5× → 2× → 1× oraz włączenie i wyłączenie lampy także w tym trybie. „Odczytaj tabelę” przekazuje zdjęcie do istniejącej sesji OCR i korekty. Podpisy przy wierszach pokazują zgodne odczyty z dwóch kolejnych klatek. Na vivo przy zbliżeniu 2× wizjer pokazał 353 kcal, 0,1 g tłuszczu, 80 g węglowodanów i 7 g białka na 100 g. [LabelCameraView](../app/src/main/java/com/bioos/ui/newui/LabelCameraView.kt) |
| 61. Błąd OCR przy złym oświetleniu | Dieta → skaner → Etykieta | Gotowa | Wizjer mierzy jasność środka kadru i podpowiada doświetlenie po dwóch ciemnych klatkach. Na vivo odczytano ostrzeżenie i powrót do zwykłego komunikatu. Formularz wskazuje brakujące pola i pozwala dodać zdjęcie lub przejść do korekty. [NewLabelPhotosView](../app/src/main/java/com/bioos/ui/newui/NewLabelPhotosView.kt) |
| 62. Ręczny wpis wartości odżywczych | Dieta → skaner → Etykieta → Wpisz wartości ręcznie | Gotowa | Można zapisać dane z opakowania na 100 g bez zdjęcia. Po zapisie karta produktu umożliwia wybór posiłku i ilości. [LabelManualNavigationTest](../app/src/test/java/com/bioos/ui/LabelManualNavigationTest.kt) |
| 63. Błąd walidacji kalorii i makro | Dieta → skaner → Etykieta → edycja wartości | Gotowa | Ostrzeżenie porównuje kcal etykiety z energią wyliczoną z makro. Test obejmuje 186 kcal wobec ok. 98 kcal. Wartości można poprawić ręcznie. [NewLabelPhotosViewTests](../app/src/uiTests/java/com/bioos/ui/NewLabelPhotosViewTests.kt) |
| 64. Zapis niespójnego produktu | Dieta → skaner → Etykieta → Zapisz produkt | Gotowa | Osobne potwierdzenie zachowuje kcal etykiety. Karta produktu w skanerze wyświetla ostrzeżenie również po zapisie. Dziennik przyjmuje porcję po osobnym zatwierdzeniu. Wyświetlanie rozbieżności w dzienniku opisuje plansza 65. [NewScannerScreen](../app/src/main/java/com/bioos/ui/newui/NewScannerScreen.kt) |

### Trening i Atlas

| Plansza | Gdzie szukać | Status | Co pokrywa obecna aplikacja |
|---|---|---|---|
| 35. Dzisiejszy plan | Trening → Siła | Gotowa | Plan, wykonane serie, obciążenia, informacja o ćwiczeniu i start są dostępne. [TrainingPlanNavigationTest](../app/src/test/java/com/bioos/ui/TrainingPlanNavigationTest.kt) |
| 48. Panel informacyjny ćwiczenia | Trening → Siła → ikona informacji przy ćwiczeniu | Gotowa | Panel pokazuje uzasadnienie ciężaru, dostępne wskazówki i przejście do Atlasu. [NewTrainingPlan](../app/src/main/java/com/bioos/ui/newui/NewTrainingPlan.kt) |
| 25. Dodaj ćwiczenie spoza planu | Trening → Siła → Dodaj ćwiczenie spoza planu | Gotowa | Wyszukiwanie po nazwie i aliasie działa z filtrami ulubionych, ostatnich i grup mięśniowych. Wynik otwiera aktywną serię. [ExtraExercisePicker](../app/src/main/java/com/bioos/ui/newui/ExtraExercisePicker.kt) |
| 4. Utwórz własne ćwiczenie | Trening → Dodaj ćwiczenie spoza planu → Własne ćwiczenie | Gotowa | Formularz zapisuje nazwę, sprzęt, wzorzec ruchu, ciężar początkowy i powtórzenia. Na vivo zapisano wyciskanie hantli na skosie 30°. W osobnej kopii testowej historia pokazała obie serie po 22,5 kg × 10 i objętość 450 kg. [CustomExerciseForm](../app/src/main/java/com/bioos/ui/newui/CustomExerciseForm.kt) |
| 6. Edytuj definicję ćwiczenia | Atlas → szczegóły własnego ćwiczenia → Edytuj ćwiczenie | Gotowa | Edycja jest też dostępna w Treningu i historii ćwiczenia. Sprawdzono na vivo w osobnych danych. Po zmianie nazwy i ponownym wyborze ćwiczenia Postępy pokazały wcześniejsze dwie serie po 22,5 kg × 10 i 450 kg tonażu. Po dodaniu tego samego ćwiczenia pod nową nazwą do drugiego treningu (25 kg × 8) historia pokazała obie sesje, wszystkie trzy serie i 650 kg łącznego tonażu. W osobnej próbie po zmianie nazwy ekran podał cel 25 kg × 6 na podstawie dwóch serii po 22,5 kg × 12 przy RIR 2 (start 15 kg × 8). Po poprawce pola ciężaru i powtórzeń w nowym treningu pokazały od razu 25 kg × 6. Na vivo zapisano taką serię bez naciskania „Użyj zalecenia”. W kolejnym teście po ręcznej zmianie 25 kg × 6 na 27,5 kg × 8 pola drugiej serii zachowały wpisane wartości. Podsumowanie tego treningu pokazało dwie serie po 27,5 kg × 8. Obie serie miały RIR 2. Na vivo w kolejnym treningu cel i pola pierwszej serii od razu pokazały 27,5 kg × 9. Zapis bez edycji potwierdzono w podsumowaniu. W osobnej próbie po dwóch seriach po 27,5 kg × 12 przy RIR 2 cel i oba pola w kolejnym treningu pokazały 30 kg × 6. Taką serię zapisano bez edycji. Przy RIR 1 potwierdzonym w podsumowaniu obu serii po 27,5 kg × 12 cel i oba pola pierwszej serii następnego treningu pokazały na vivo 27,5 kg × 12. Ten sam wynik 27,5 kg × 12 potwierdzono w celu i obu polach w dwóch osobnych próbach na vivo: RIR 2 w pierwszej serii i RIR 1 w drugiej oraz RIR 1 w pierwszej i RIR 2 w drugiej. W obu próbach sprawdzono kolejność w podsumowaniu zakończonego treningu. Przy 27,5 kg i RIR 2 w obu seriach sprawdzono osobno kolejności 11 → 12 i 12 → 11. W obu próbach cel i pola kolejnego treningu pokazały 27,5 kg × 12, a podsumowanie potwierdziło zapis bez edycji. Po seriach po 12 i 10 powtórzeń przy 27,5 kg i RIR 2 sprawdzono na vivo cel i pola 27,5 kg × 11 oraz zapis takiej serii bez edycji. [NewAtlasRoute](../app/src/main/java/com/bioos/ui/newui/NewAtlasRoute.kt) |
| 13. Atlas, technika i parametry | Trening → Siła → informacja o ćwiczeniu → Otwórz w Atlasie | Gotowa | Katalog, panel ruchu, technika i przejście do treningu mają obsługę. [NewAtlasViewTests](../app/src/uiTests/java/com/bioos/ui/NewAtlasViewTests.kt) |
| 58. Filtry grup i sprzętu | Trening → Atlas → Filtry Atlasu | Gotowa | Arkusz łączy grupy i sprzęt z zapytaniem, pokazuje liczbę wyników i obsługuje zatwierdzenie, anulowanie oraz reset. Na vivo sprawdzono własne ćwiczenie z przypisaną partią główną i sprzętem oraz wykluczenie przy wyborze partii pomocniczej. [AtlasFilters](../app/src/main/java/com/bioos/ui/newui/AtlasFilters.kt) |
| 41. Atlas własnego wyciskania na skosie 30° | Trening → Atlas → panel ćwiczenia | Gotowa | Karta pokazuje sprzęt, wzorzec ruchu, wartości początkowe, ostatnią zapisaną serię i własne wskazówki. Na vivo sprawdzono edycję wskazówek i nazwy angielskiej, wyszukanie po tej nazwie, ponowne otwarcie karty i użycie w treningu. Przycisk „Dodaj zdjęcie” otwiera wybór obrazu, a „Zmień zdjęcie” pozwala go zastąpić. Na vivo sprawdzono wyświetlenie obrazu po usunięciu testowego pliku źródłowego, ponownym otwarciu karty i restarcie aplikacji. Osobno sprawdzono podmianę przez „Zmień zdjęcie”. Po ponownym otwarciu karty porównanie kolorów na ekranie potwierdziło drugi obraz. Na vivo sprawdzono także „Usuń zdjęcie”. Po anulowaniu zdjęcie było nadal widoczne po otwarciu karty. Po potwierdzeniu karta była pusta, oryginał pozostał w galerii i można było dodać kolejne zdjęcie. Dla własnych ćwiczeń karta pokazuje początek ruchu po lewej, a koniec po prawej. Dotychczasowe zdjęcie zajmuje miejsce początku ruchu. Na vivo dodano zdjęcia w odwrotnej kolejności i po ponownym otwarciu sprawdzono podpisy, położenie i kolory obu obrazów. Na vivo przetestowano podmianę każdej fazy z osobna. Po ponownym otwarciu karty porównanie pikseli potwierdziło, że zmienił się tylko wybrany obraz. Dla obu faz sprawdzono też anulowanie usuwania, usunięcie i ponowne dodanie zdjęcia. Zdjęcia drugiego ćwiczenia pozostały niezależne i były widoczne po restarcie aplikacji oraz zmianie nazwy ćwiczenia. Atlas przelicza serie danego ćwiczenia z zakończonych treningów rozpoczętych w ostatnich 7 dniach kalendarzowych. Własne ćwiczenia mają edytowalne role partii. Na vivo 3 serie dały klatce 3, barkom i tricepsowi po 1,5, a stabilizującemu brzuchowi 0. Po zakończeniu kolejnej sesji wartości zmieniły się na 4/2/2/0. Sprawdzono też zmianę nazwy, restart aplikacji, anulowanie edycji i historię katalogową ze starszym wpisem bez ID. Tempo jest rozpisane na cztery fazy z oznaczeniem ruchu dynamicznego. Przy dwóch zdjęciach przycisk „Podgląd ruchu” pokazuje fazy ręcznie lub odtwarza je naprzemiennie. Na vivo sprawdzono zmianę fazy, odtwarzanie i pauzę. Parametry autora obejmują serie robocze, czas stopera, sposób zapisu ciężaru i rodzaj ćwiczenia. Karta udostępnia czytanie wskazówek, punkty kontroli oraz wybór i otwieranie zamienników. Na vivo sprawdzono przejście do zamiennika i powrót, 2 × 22,5 kg oraz serię 1/3 i 105 s przerwy w treningu. [NewAtlasRoute](../app/src/main/java/com/bioos/ui/newui/NewAtlasRoute.kt) |
| 15. Aktywna seria | Trening → Siła → Zacznij trening lub wybierz ćwiczenie | Gotowa | Ciężar, powtórzenia, zapis i przerwa są podłączone do sesji. [ActiveSetScreen](../app/src/main/java/com/bioos/ui/newui/ActiveSetScreen.kt) |
| 9. Aktywna seria RDL | Trening → Siła → wybierz RDL, jeśli występuje w planie | Gotowa | Aktywny ekran korzysta z aktualnie wybranego ćwiczenia. [ActiveSetScreen](../app/src/main/java/com/bioos/ui/newui/ActiveSetScreen.kt) |
| 14. Aktywna seria wyciskania na skosie | Trening → Siła → aktywna seria wybranego ćwiczenia | Gotowa | Ekran przyjmuje nazwę ćwiczenia i dane bieżącej serii. Edycja definicji jest opisana osobno. [ActiveSetScreen](../app/src/main/java/com/bioos/ui/newui/ActiveSetScreen.kt) |
| 36. Alert tętna w aktywnej serii | Trening → Siła → aktywna seria z alertem | Gotowa | Istnieje stan alarmowy i podgląd Compose. Odbiór na żywo wymaga rzeczywistego sygnału pasa. [ActiveSetScreen](../app/src/main/java/com/bioos/ui/newui/ActiveSetScreen.kt) |
| 43. Wybór zamiennika w trakcie sesji | Trening → Siła → Zamień ćwiczenie | Gotowa | Porównanie grupy, poziomu sprzętu, typu ćwiczenia, powtórzeń i przerwy. Po zatwierdzeniu zamiennik trafia do stałego planu. Wariant tylko na jedną sesję z makiety pozostaje poza wdrożonym zakresem. [ExerciseSwapScreen](../app/src/main/java/com/bioos/ui/newui/ExerciseSwapScreen.kt) |
| 2. Seria po zamianie na hantle | Trening → Siła → zamień → otwórz serię | Gotowa | Aktywna seria korzysta ze zmienionego planu. Konkretne hantle zależą od wyniku doboru. [StrengthModule](../app/src/main/java/com/bioos/modules/strength/StrengthModule.kt) |
| 44. Podsumowanie zakończonego treningu | Trening → Siła → aktywna seria → Zakończ trening | Gotowa | Zakończenie i historia otwierają tę samą sesję. Widok pokazuje tonaż, serie, powtórzenia, średnie RPE oraz zarejestrowany szczyt tętna. Ocena energii i notatka są opcjonalne. [StrengthSessionSummary](../app/src/main/java/com/bioos/ui/newui/StrengthSessionSummary.kt) |
| 24. Cardio i GPS przed startem | Trening → Cardio i GPS | Gotowa | Istnieją widok początkowy, strefa 2, mapa i historia sesji. [NewCardioScreen](../app/src/main/java/com/bioos/ui/newui/NewCardioScreen.kt) |
| 75. Cardio i GPS w trakcie sesji | Trening → Cardio i GPS → aktywna sesja | Gotowa | Czas, dystans, sygnał i zakończenie mają test Compose. Przejście trasy w terenie nadal do odbioru. [CardioScreenTest](../app/src/test/java/com/bioos/ui/CardioScreenTest.kt) |

### Postępy

| Plansza | Gdzie szukać | Status | Co pokrywa obecna aplikacja |
|---|---|---|---|
| 27. Ciało i wpis obwodów | Postępy → Ciało | Gotowa | Formularz obsługuje dwa odczyty obwodu i średnią. [BodyProgressNavigationTest](../app/src/test/java/com/bioos/ui/BodyProgressNavigationTest.kt) |
| 32. Ciało, przegląd | Postępy → Ciało | Gotowa | Widok zawiera pomiary, historię i zdjęcia zależne od danych. [NewBodyScreen](../app/src/main/java/com/bioos/ui/newui/NewBodyScreen.kt) |
| 34. Historia i wykresy obwodów | Postępy → Ciało → trend i Historia pomiarów | Gotowa | Wykresy obwodów i historia pomiarów korzystają ze wspólnego okresu. Na vivo siedem testowych pomiarów talii dało kolejno 2, 4, 6 i 7 odczytów dla zakresów 4 tyg., 12 tyg., 6 mies. i Wszystko. Sprawdzono również najstarszy wpis po rozwinięciu pełnej historii. [NewBodyScreen](../app/src/main/java/com/bioos/ui/newui/NewBodyScreen.kt) |
| 3. Check-in tygodniowy | Postępy → Check-in | Gotowa | Podsumowanie tygodnia, korekty oraz ich akceptacja mają własny ekran. [WeeklyCheckInNavigationTest](../app/src/test/java/com/bioos/ui/WeeklyCheckInNavigationTest.kt) |
| 37. Trener AI | Postępy → Trener AI | Gotowa | Dostępny podgląd pytania i danych przed wysłaniem. [CoachNavigationTest](../app/src/test/java/com/bioos/ui/CoachNavigationTest.kt) |
| 1. Historia treningów | Postępy → Historia | Gotowa | Zakończone sesje siłowe z wybranego miesiąca lub całego okresu, filtr tętna, rozkład tonażu według głównej grupy i wejście do podsumowania. Ekran „Serie tygodniowe według partii” sumuje serie ze wszystkich ćwiczeń z ostatnich 7 dni kalendarzowych i pozwala rozwinąć składniki wyniku. Na vivo suma kart Atlasu i Postępy dały dla klatki 4 + 2 = 6, dla barków i tricepsa po 2 + 1 = 3. Sprawdzono też bieżącą aktualizację po zakończeniu sesji, serie bez partii, pusty tydzień, granicę dnia i ćwiczenie z pełnej bazy. Widok porównuje też ostatnie i poprzednie 7 dni kalendarzowych. Rozwinięcie partii pokazuje ćwiczenia i serie przeliczeniowe osobno dla obu okresów. Na vivo potwierdzono m.in. klatkę 4 → 5 (+1), triceps 2 → 2,5 (+0,5), barki 1 → 0,5 (−0,5) i biceps 1 → 1 (0). Sprawdzono obie granice okresów, puste tygodnie, serie bez partii i odświeżenie po zakończeniu treningu. Po rozwinięciu partii wykres pokazuje cztery kolejne okresy po 7 dni, od najstarszego, z datami zakończenia. Na vivo sprawdzono położenie i podpisy wszystkich punktów: dla tricepsa 1 → 0 → 2 → 2,5. Po zakończeniu sesji ostatni punkt zmienił się na 3, zgodnie z porównaniem tygodni. Sprawdzono również wykres bez serii i partię z seriami jedynie w starszych tygodniach. Stuknięcie punktu lub jego daty pokazuje zakres wybranego tygodnia, ćwiczenia, ich serie, przeliczniki i sumę dla partii. Na vivo sprawdzono wszystkie cztery punkty tricepsa (1; 0; 2; 2,5). W ostatnim tygodniu własny skos i wyciskanie sztangi dały 2 + 0,5 = 2,5. Po zakończeniu kolejnego treningu suma otwartego tygodnia wzrosła do 3. Sprawdzono też wybór daty, zmianę partii i powrót do porównania. Stuknięcie ćwiczenia w wybranym tygodniu otwiera listę serii z ciężarem i powtórzeniami, pogrupowaną według zakończonych sesji. Na vivo sprawdzono trzy serie własnego ćwiczenia po zmianie nazwy, dwie serie katalogowe (w tym starszy wpis bez ID) oraz powrót strzałką i systemowym Wstecz do tego samego punktu tricepsa i pozycji listy. Z nagłówka daty można otworzyć pełne podsumowanie treningu. Na vivo sesja z 24 listopada miała 3 ćwiczenia, 5 serii i 39 powtórzeń. Dwa kolejne powroty odtworzyły listę serii ćwiczenia i zaznaczony punkt tricepsa (2,5) w tej samej pozycji. Na vivo po próbie wyjścia z niezapisaną notatką powrót do edycji zachował szkic. Odrzucenie zmian przywróciło listę serii, a kolejne Wstecz ten sam punkt tricepsa. Po ponownym otwarciu sesji widoczna była zapisana wcześniej treść. Na vivo, na 24 sesjach testowych, powrót z podsumowania zachował filtr przysiadu, zakres, filtr tętna i położenie wszystkich pięciu widocznych dat. Sprawdzono systemowe Wstecz, przycisk „Historia sesji”, odtworzenie ekranu przez Androida, czyszczenie filtra ćwiczenia oraz wyniki dla czterech miesięcy, w tym pustego. Nazwa dnia planu i rekordy z makiety nie są zapisanymi atrybutami sesji. [StrengthHistoryScreen](../app/src/main/java/com/bioos/ui/newui/StrengthHistoryScreen.kt) |
| 40. Historia przysiadu ze sztangą | Postępy → Historia → Wybierz ćwiczenie → Przysiad ze sztangą | Gotowa | Każdy trening pokazuje serie w kolejności wykonania, ciężary i powtórzenia. Na vivo odczytano cztery serie z dwóch treningów testowych. Wykres progresji i estymacja 1RM z planszy pozostają poza tym etapem. [StrengthHistoryScreen](../app/src/main/java/com/bioos/ui/newui/StrengthHistoryScreen.kt) |
| 28. Historia prywatnego ćwiczenia | Postępy → Historia → Własne ćwiczenia | Gotowa | Historia grupuje zapisane serie własnego ruchu według treningu. Na vivo potwierdzono cztery serie skosu 30° z dwóch sesji i tonaż 797 kg po odfiltrowaniu wariantu 45°. [StrengthHistoryScreen](../app/src/main/java/com/bioos/ui/newui/StrengthHistoryScreen.kt) |
| 30. Wybór ćwiczenia do filtra historii | Postępy → Historia → Wybierz ćwiczenie | Gotowa | Wybór filtruje tonaż, liczbę serii i listę sesji. Na vivo wyszukano wiosłowanie, wybrano je i wyczyszczono filtr. [StrengthHistoryScreen](../app/src/main/java/com/bioos/ui/newui/StrengthHistoryScreen.kt) |
| 50. Cele sylwetkowe i siłowe | Postępy → Cele | Gotowa | Pulpit pokazuje kierunek, termin, masę i tempo, wyniki ćwiczeń oraz cele pomiarowe. Cel można edytować i zakończyć. [MacrocycleScreen](../app/src/main/java/com/bioos/ui/newui/MacrocycleScreen.kt) |
| 51. Cele, stan pusty | Postępy → Cele | Gotowa | Pusty widok oferuje trzy szablony, własny cel i pobranie kierunku oraz wagi docelowej z profilu. [MacrocycleScreen](../app/src/main/java/com/bioos/ui/newui/MacrocycleScreen.kt) |
| 52. Nowy makrocykl, krok 1 | Postępy → Cele → Kreator | Gotowa | Kierunek, waga bazowa i docelowa, czas 8–16 tygodni, tempo, data końca oraz zapis szkicu. [MacrocycleSteps](../app/src/main/java/com/bioos/ui/newui/MacrocycleSteps.kt) |
| 53. Nowy makrocykl, krok 2 | Postępy → Cele → Kreator | Gotowa | Wybór 1–6 ćwiczeń katalogowych lub własnych z Atlasu. Każde ma cel serii roboczej albo 1RM. [MacrocycleSteps](../app/src/main/java/com/bioos/ui/newui/MacrocycleSteps.kt) |
| 54. Nowy makrocykl, krok 3 | Postępy → Cele → Kreator | Gotowa | Opcjonalny limit talii oraz trzy obwody, widoczność w check-inie, bieżący bilans Diety i zatwierdzenie makrocyklu. Osobny wybór stosuje kierunek i tempo w profilu. [MacrocycleScreen](../app/src/main/java/com/bioos/ui/newui/MacrocycleScreen.kt) |

### Ustawienia

| Plansza | Gdzie szukać | Status | Co pokrywa obecna aplikacja |
|---|---|---|---|
| 10. Ustawienia główne | Dziś → ikona profilu → Ustawienia | Gotowa | Jest menu grupujące ustawienia aplikacji. [SettingsHome](../app/src/main/java/com/bioos/ui/newui/SettingsHome.kt) |
| 23. Profil i sprzęt | Ustawienia → Profil i sprzęt | Gotowa | Edycja profilu, wyposażenia i zapis są podłączone. [NewProfileSettings](../app/src/main/java/com/bioos/ui/newui/NewProfileSettings.kt) |
| 11. Powiadomienia i budzik | Ustawienia → Powiadomienia i przypomnienia | Wymaga poprawki | Działają przypomnienia poranne i niedzielne. Dla treningu można wybrać dni tygodnia i wspólną godzinę. Powiadomienie prowadzi do zakładki Trening, a po dostarczeniu planowany jest następny termin. Na vivo sprawdzono zapis, odczyt po restarcie i wyłączenie harmonogramu w kopii testowej. System vivo zamrażał aplikację przed alarmem, również z systemowym wyjątkiem baterii oraz po przejściu w tło 15 sekund przed terminem. Zaległe powiadomienie pojawiło się po wznowieniu aplikacji przed treningiem. W ostatniej próbie po wznowieniu o 02:41:28 powiadomienie o treningu o 03:26 otworzyło zakładkę Trening. W powtórce 8 grudnia na vivo dokładny alarm dla treningu o 11:27 miał termin 10:42:00. Telefon był uśpiony, powiadomienia i alarmy dokładne były dozwolone. O 10:43:00 nadal nie było aktywnego powiadomienia. Samo wybudzenie ekranu nie wystarczyło. O 10:43:21, po wznowieniu kopii testowej, Android pokazał powiadomienie. Punktualność własnych powiadomień w tle na vivo pozostaje otwarta. Osobny przycisk przekazuje tygodniowy budzik do aplikacji Zegar, z pierwszeństwem dla Zegara Google. W próbie na vivo dla poniedziałkowego treningu o 00:20 przycisk przygotował żądanie do Zegara Google na niedzielę o 23:35. Ten test przechwycił żądanie przed zapisem. W osobnej próbie 8 grudnia z głównego GPT BioOS dodano w Zegarze Google budzik na wtorek 11:06 przed treningiem o 11:51. O 11:05:59 vivo był uśpiony. O 11:06:00 Android zarejestrował wybudzenie, ekran dzwoniącego budzika i odtwarzanie dźwięku USAGE_ALARM przez Zegar Google. Budzik testowy usunięto. W aktualizacji opcja budzika jest wyróżniona na vivo. Przycisk „Otwórz listę budzików” otworzył Zegar Google bez dodawania wpisu. Pięć widocznych kart pozostało bez zmian, a Wstecz przywróciło ekran przypomnień. [ReminderScheduleCards](../app/src/main/java/com/bioos/ui/newui/ReminderScheduleCards.kt) |
| 31. Strefy tętna | Ustawienia → Tętno i kalorie | Gotowa | Działa edycja treningowych progów strefy 2 oraz widok pięciu stref z wyborem % rezerwy lub % HRmax. Na vivo zmiana metody przeliczyła zakresy i zachowała się po restarcie. Oddzielne przełączniki włączają sygnalizację Z5 na treningu siłowym i wyjścia z zapisanego zakresu Z2 w sesji GPS. Do wyboru zwłoka 5, 10 lub 15 s. W osobnej instalacji na vivo sprawdzono zapis ustawień po restarcie i podano próbne odczyty tętna. W pierwszej serii ekran pokazał próg 174 bpm i odczyt 178 bpm. Utrata sygnału zakończyła alert, a opuszczenie Z2 uruchomiło jeden impuls telefonu. Próbę terenową z fizycznym H9 pozostawiono do odbioru końcowego. [HeartZoneSettings](../app/src/main/java/com/bioos/ui/newui/HeartZoneSettings.kt) |
| 38. Edycja HRmax i test wysiłkowy | Ustawienia → Tętno i kalorie → Test wysiłkowy | Gotowa | Wybór protokołu, rejestracja szczytu z pasa H9 lub wpis wyniku z datą, porównanie czterech wzorów i podgląd pięciu stref. Na vivo w osobnej instalacji podano próbki do modułu odbierającego tętno. Sekwencja 160, 189, 175 dała 189 bpm. Sprawdzono pominięcie próbki sprzed startu i po zatrzymaniu, odczyt po restarcie, anulowanie zmiany i zapis ręczny 192 bpm. Próba nie obejmowała transmisji z fizycznego pasa. [HrTestScreen](../app/src/main/java/com/bioos/ui/newui/HrTestScreen.kt) |
| 26. Edycja HRmax, wybór formuły | Ustawienia → Tętno i kalorie | Gotowa | Wybór Tanaki, Gellisha, Foxa i Haskella lub Nes/HUNT. Podgląd liczy wynik z wieku profilu i pokazuje rezerwę, pięć stref oraz różnicę względem własnego wpisu, jeśli jest dostępny. Anulowanie zachowuje aktywne ustawienie. [HeartZoneSettings](../app/src/main/java/com/bioos/ui/newui/HeartZoneSettings.kt) |
| 18. HRmax z formułą Nes/HUNT | Ustawienia → Tętno i kalorie | Gotowa | Dla profilu próbnego w wieku 38 lat Nes/HUNT dał 187 bpm. Na vivo po restarcie pozostały nazwa wzoru i wynik. Po powrocie do wartości z profilu znów było widać ręczny wpis 189 bpm. [HeartZoneSettings](../app/src/main/java/com/bioos/ui/newui/HeartZoneSettings.kt) |
| 39. Modele AI i prywatność | Ustawienia → Modele AI i prywatność | Gotowa | Model, dostawca i informacja o udostępnianych danych mają ekran ustawień. [AiSettingsScreen](../app/src/main/java/com/bioos/ui/newui/AiSettingsScreen.kt) |
| 5. Kopia zapasowa i eksport | Ustawienia → Kopia zapasowa i eksport | Gotowa | Działa eksport i scalający import katalogu. Trzy osobne pliki CSV obejmują treningi z seriami, wagę z obwodami i dziennik posiłków z makro. Na vivo sprawdzono treść zbiorów i otwarcie systemowego wyboru miejsca zapisu. Można zapisać samodzielną kopię bazy SQLite albo wyeksportować jej tabele do JSON. Karta pokazuje ostatni udany zapis, rozmiar pliku i liczbę wpisów. Zdjęcia i ustawienia przechowywane poza bazą mają osobny zakres. Na vivo otwarto wybór pliku i odczytano oba formaty z danych próbnych. Sprawdzono integralność SQLite oraz wyłączenie i włączenie danych cyklu. Po wybraniu folderu można włączyć kopię codzienną od 04:00 podczas ładowania i bezczynności. Na vivo po restarcie kopii testowej sprawdzono 16 symulowanych terminów. Zostało 14 kopii automatycznych, osobny eksport ręczny i plik zmieniony po zapisie. Ponowienie tego samego terminu nie dodało duplikatu. Sprawdzono integralność najnowszej bazy. [ProductBackupCards](../app/src/main/java/com/bioos/ui/newui/ProductBackupCards.kt) |
| 16. Potwierdzenie odtworzenia z migawką | Ustawienia → Kopia zapasowa i eksport | Gotowa | Wybór pełnej kopii SQLite, sprawdzenie schematu, porównanie pięciu liczników i potwierdzenie. Na vivo sprawdzono anulowanie oraz ponowny wybór z dwoma wpisami bieżącymi i jednym w kopii. [Przywracanie bazy](../app/src/main/java/com/bioos/ui/newui/DatabaseRestoreCard.kt) |
| 45. Odtworzenie zakończone, możliwość cofnięcia | Ustawienia → Kopia zapasowa i eksport | Gotowa | Po ponownym uruchomieniu kopii testowej na vivo został jeden wpis i pojawiła się akcja cofnięcia. Migawka jest dostępna również w ustawieniach. [Przywracanie bazy](../app/src/main/java/com/bioos/ui/newui/DatabaseRestoreCard.kt) |
| 46. Stan po cofnięciu odtworzenia | Ustawienia → Kopia zapasowa i eksport | Gotowa | Na vivo wybrano powrót do migawki. Aplikacja sama otworzyła się ponownie, wyświetliła potwierdzenie, a baza zawierała oba pierwotne wpisy. [Przywracanie bazy](../app/src/main/java/com/bioos/ui/newui/DatabaseRestoreCard.kt) |

<details>
<summary>Indeks katalogów w eksporcie Stitch</summary>

Plik każdej planszy to `stitch_app_ui_ux_redesign/<katalog>/code.html`.

| Nr | Katalog |
|---:|---|
| 1 | `post_py_historia_trening_w_bioos` |
| 2 | `trening_aktywna_seria_wyciskanie_hantli_po_zamianie_bioos` |
| 3 | `post_py_check_in_tygodniowy_bioos` |
| 4 | `stw_rz_w_asne_wiczenie_bioos` |
| 5 | `ustawienia_kopia_zapasowa_i_eksport_danych_bioos` |
| 6 | `atlas_edycja_definicji_wiczenia_bioos` |
| 7 | `skaner_etykiet_i_kod_w_kreskowych_bioos` |
| 8 | `moje_przepisy_tworzenie_i_edycja_bioos` |
| 9 | `trening_aktywna_seria_martwy_ci_g_rumu_ski_rdl_bioos` |
| 10 | `ustawienia_g_wne_bioos` |
| 11 | `ustawienia_powiadomienia_i_budzik_pomiarowy_bioos` |
| 12 | `kuchnia_asystent_i_szkic_bioos` |
| 13 | `atlas_wicze_technika_i_parametry_bioos` |
| 14 | `trening_aktywna_seria_wyciskanie_hantli_30_bioos` |
| 15 | `trening_aktywna_seria_bioos` |
| 16 | `potwierdzenie_przywr_cenia_bazy_pre_restore_snapshot_bioos` |
| 17 | `pomiar_hrv_bioos` |
| 18 | `ustawienia_edycja_hrmax_formu_a_nes_hunt_187_bpm_bioos` |
| 19 | `dieta_dziennik_bioos` |
| 20 | `edycja_wpisu_w_diecie_bioos` |
| 21 | `produkty_i_dania_moje_przepisy_bioos` |
| 22 | `kuchnia_przegl_d_przed_zapisem_bioos` |
| 23 | `ustawienia_profilu_i_sprz_tu_bioos` |
| 24 | `cardio_i_gps_bioos` |
| 25 | `trening_dodaj_wiczenie_spoza_planu_bioos` |
| 26 | `ustawienia_edycja_hrmax_formu_a_bioos` |
| 27 | `post_py_cia_o_i_obwody_bioos` |
| 28 | `post_py_historia_wiczenia_wyciskanie_hantli_30_baza_prywatna_bioos` |
| 29 | `skaner_etykieta_i_ocr_bioos` |
| 30 | `atlas_wyb_r_wiczenia_do_filtra_historii_bioos` |
| 31 | `ustawienia_strefy_t_tna_bioos` |
| 32 | `post_py_cia_o_bioos` |
| 33 | `dzi_bioos_baseline` |
| 34 | `post_py_historia_i_wykresy_obwod_w_bioos` |
| 35 | `trening_dzisiejszy_plan_bioos` |
| 36 | `trening_aktywna_seria_alert_t_tna_bioos` |
| 37 | `post_py_trener_ai_bioos` |
| 38 | `ustawienia_edycja_hrmax_i_test_wysi_kowy_bioos` |
| 39 | `ustawienia_modele_ai_i_prywatno_danych_bioos` |
| 40 | `post_py_historia_wiczenia_przysiad_ze_sztang_bioos` |
| 41 | `atlas_wyciskanie_hantli_na_skosie_30_bioos` |
| 42 | `kuchnia_przegl_d_nierozstrzygni_ty_sk_adnik` |
| 43 | `trening_zamie_wiczenie_w_trakcie_sesji_bioos` |
| 44 | `podsumowanie_treningu_full_body_a_bioos` |
| 45 | `sukces_przywr_cenia_bazy_i_opcja_cofnij_bioos` |
| 46 | `cofni_to_przywr_cenie_bazy_migawka_pre_restore_bioos` |
| 47 | `check_in_poranny_bioos` |
| 48 | `trening_panel_informacyjny_wiczenia_bioos` |
| 49 | `dieta_suplementy_i_mikrosk_adniki_bioos` |
| 50 | `post_py_cele_sylwetkowe_i_si_owe_bioos` |
| 51 | `post_py_cele_stan_pusty_bioos` |
| 52 | `nowy_cel_makrocyklu_krok_1_z_3_bioos` |
| 53 | `nowy_cel_makrocyklu_krok_2_z_3_kamienie_si_owe_bioos` |
| 54 | `nowy_cel_makrocyklu_krok_3_z_3_limity_i_tempo_bioos` |
| 55 | `odznaki_i_serie_nawyk_w_bioos` |
| 56 | `regulamin_serii_i_tarczy_ochronnej_bioos` |
| 57 | `odznaki_i_serie_tarcza_zu_yta_bioos` |
| 58 | `atlas_filtry_grup_i_sprz_tu_bioos` |
| 59 | `skaner_aktywny_wizjer_kamery_kod_i_ocr_bioos` |
| 60 | `skaner_aktywny_wizjer_ocr_tabela_warto_ci_bioos` |
| 61 | `skaner_b_d_odczytu_ocr_z_e_o_wietlenie_bioos` |
| 62 | `skaner_r_czny_wpis_warto_ci_od_ywczych_bioos` |
| 63 | `skaner_niesp_jno_kalorii_i_makro_b_d_walidacji_bioos` |
| 64 | `skaner_potwierdzenie_zapisu_niesp_jnego_produktu_bioos` |
| 65 | `dieta_dziennik_z_niesp_jnym_produktem_bioos` |
| 66 | `dieta_dziennik_po_przeliczeniu_z_makro_244_kcal_bioos` |
| 67 | `dieta_dziennik_po_cofni_ciu_przeliczenia_465_kcal_bioos` |
| 68 | `edycja_produktu_twar_g_chudy_bioos` |
| 69 | `potwierdzenie_usuni_cia_wpisu_z_posi_ku_bioos` |
| 70 | `dieta_dziennik_po_usuni_ciu_wpisu_cofnij_10s_bioos` |
| 71 | `dieta_dziennik_po_wklejeniu_z_wczoraj_318_kcal_bioos` |
| 72 | `dieta_dziennik_po_cofni_ciu_wklejenia_posi_ek_pusty_bioos` |
| 73 | `dieta_dodaj_produkt_do_drugiego_niadania_bioos` |
| 74 | `dieta_dziennik_po_dodaniu_skyru_1_369_kcal_bioos` |
| 75 | `cardio_i_gps_aktywna_sesja_w_toku_bioos` |
| 76 | `pomiar_hrv_aktywne_nagrywanie_2_14_bioos` |

</details>
