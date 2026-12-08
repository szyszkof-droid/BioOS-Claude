# GPT BioOS do weryfikacji · 8 grudnia 2026

Przedmiotem przeglądu jest androidowy wariant `gpt` (`com.bioos.platform.gpt`) w bieżącym katalogu. Zlecenie obejmuje przegląd i raport. Przy każdym problemie podaj drogę do odtworzenia, wynik oczekiwany, wynik rzeczywisty i miejsce w kodzie. Rozróżnij obserwacje z telefonu, testy na komputerze i wnioski z lektury kodu.

## Jak odtworzyć stan projektu

Ta gałąź zawiera migawkę roboczej wersji GPT BioOS z 8 grudnia 2026. Punktem odniesienia do przeglądu zmian jest `83a0246` z `main`. Do budowy potrzeba Android SDK 36 i zależności Gradle.

1. Przeczytaj [mapę 76 plansz](STITCH_STAN_WDROZENIA.md). Przegląd funkcjonalny wykazał 75 gotowych plansz i jedną wymagającą poprawki. Otwarty problem dotyczy punktualności własnych przypomnień po uśpieniu vivo. Osobną drogę przez Zegar Google sprawdzono na telefonie.
2. Otwórz [wytyczne i plan migracji](../design/wytyczne) oraz [eksport Stitch z planszami HTML i PNG](../design/stitch_app_ui_ux_redesign). [APK tej wersji](../artifacts/GPT-BioOS.apk) jest dostępny przez Git LFS. W przypadku klonowania bez pobranych plików LFS użyj `git lfs pull`. Suma kontrolna APK znajduje się na końcu instrukcji.
3. Zacznij od wejść użytkownika w `MainActivity.kt` i porównuj plansze z odpowiadającymi im widokami. Sprawdź flagę nowego UI, przewijanie, Wstecz, otwartą klawiaturę, odmowę uprawnień, brak danych oraz trwałość zapisów. Zachowaj istniejące dane dziennika i treningów. Do prób z zapisem używaj danych testowych.
4. Na Windows budowa wariantu to `gradlew.bat :app:assembleGpt`. Testy lokalne uruchamia `gradlew.bat :app:testDebugUnitTest`. Przypadki ekranów i logiki znajdziesz w `app/src/test`, `app/src/uiTests` i `app/src/androidTest`. Plik CLAUDE.md zawiera także historyczne ścieżki i założenia.

## Najnowsze przepływy do sprawdzenia

- **Kuchnia → Moje przepisy.** W zapisanym przepisie otwórz składnik „4 łyżki oleju do smażenia lub smalcu”. Wybrany olej rzepakowy daje ok. 56 g, smalec ok. 51,2 g. Po zmianie produktu sprawdź przeliczenie, potwierdzenie ilości i zapis. Dla pół łyżeczki pieprzu mielonego oczekiwano 1,15 g, dla ⅓ łyżeczki majeranku 0,2 g. Użyj także starszego przepisu i produktu bez znanej miary.
- **Dieta → Dziennik → Dodaj do śniadania.** Sprawdź wysokość listy dla „twarog” z otwartą klawiaturą. Na karcie wyniku AI popraw wyłącznie nazwę, sprawdź zachowanie statusu szacunku, anuluj usunięcie, a na produkcie testowym potwierdź usunięcie. Powrót powinien przywrócić zapytanie i posiłek. Poprzednia wersja z tymi dwiema poprawkami przeszła 53 ukierunkowane testy. Na vivo potwierdzono przeliczenie pieprzu i oleju, zniknięcie ostrzeżenia po potwierdzeniu oleju oraz edycję, anulowanie usuwania i powrót z wyniku.
- **Trening → Cardio i GPS.** Karta spokojnego cardio pokazuje zapisany cel, propozycję i pochodzenie obu danych wejściowych. Dla co najmniej trzech zaakceptowanych porannych pomiarów w siedmiu dniach (w tym dziś) korzysta z mediany tętna spoczynkowego. Wcześniej korzysta z ustawień. HRmax pochodzi z wybranego wzoru albo profilu. Sprawdź, czy podgląd i zapis dają identyczne bpm także dla Nes/HUNT, czy powrót z pomiaru odświeża dane i czy opuszczenie ekranu bez zastosowania propozycji zachowuje dotychczasowe progi. Zakres 50–62% HRR jest założeniem aplikacji dla spokojnej sesji. Indywidualne progi wentylacyjne wymagają osobnej oceny.
- **Próby sprzętowe.** Na vivo sprawdzono przejście z cardio do pomiaru porannego oraz stan rozłączonego H9. Do wykonania pozostaje próba z założonym pasem i rzeczywistymi pomiarami z kolejnych poranków. Synchronizacja z maszyną cardio czeka na dostęp do sprzętu na siłowni. Rozpoznawanie mowy i Live są odłożone na później.

Zestaw testów cardio w tej wersji przeszedł 8/8 (ekran Compose, poranne dane, wzory HRmax i zakresy). Testy uruchomiono na komputerze.

Bieżący APK zainstalowany na vivo ma SHA-256 `CB57CA6B05F629169D00458DFCDA8D6F27C26DDD4197AB79F9DFC9FA2F6D2B6E`. Starsze sumy kontrolne w mapie plansz dotyczą opisanych tam wcześniejszych prób.

## Wynik przeglądu (8 grudnia 2026)

Przegląd z testami na vivo, ustalenia i propozycje są w trzech dokumentach:
- [Przegląd GPT BioOS z testami na vivo](PRZEGLAD_GPT_BIOOS_2026-12-08.md): błędy C1–C21 z priorytetami, tabele „dane → decyzja → kod → efekt”, konfrontacja z pierwszą wersją przeglądu.
- [Propozycja autopilota treningu, cardio i diety](PROPOZYCJA_AUTOPILOT_2026-12-08.md): do decyzji, nic nie wdrożono.
- [Fineli i Livsmedelsverket: co realnie da się pozyskać](ZRODLA_FINELI_I_LIVSMEDELSVERKET.md).
