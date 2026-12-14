# Weryfikacja Etapu 10: szlif modułu „Dziś” (`ca28321`)

**Gałąź:** `origin/work/phase10-today-polish` @ `ca28321`, rodzic `7291e01` (= `main`). 1 commit, 28 plików (+695/−108), bez zmian w Gradle/AGP. Nowy `Phase10TodayPolishTest`; w manifeście `android:enableOnBackInvokedCallback="true"`.

**Kiedy:** 14.12.2026.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**Scalone.** Bramka zielona, wszystkie punkty z listy potwierdzone na telefonie, bez regresji. `origin/main` przewinięty z `7291e01` na **`ca28321`**. Na vivo czysty APK z `main` („Rewizja kodu: ca28321”, „Data kompilacji: 2026-12-14 13:55”, zainstalowany 13:57:38).

Przegląd diffu przed bramką:
- **Nowe usuwanie obejmuje tylko jeden dzień:** `DELETE FROM weight_log WHERE dayKey = :dayKey`, `DELETE FROM morning_readiness WHERE dayKey = :dayKey`. Po usunięciu wagi profil wraca do najnowszego pozostałego wpisu, a pomiar HRV z tego dnia zostaje.
- **Flaga `enableOnBackInvokedCallback` jest bezpieczna:** cała obsługa „wstecz” idzie przez Compose `BackHandler`; w kodzie nie ma `onBackPressed` ani `KEYCODE_BACK`.

## Bramka (czysta kopia `ca28321`, po `./gradlew --stop`, `--rerun-tasks`)

| Komenda | Wynik |
|---|---|
| `testDebugUnitTest` (całość) | **2745 / 2727 / 0 / 18** (+7 nowych) |
| w tym | `Phase10TodayPolishTest` 7/7, `ReadinessRepositoryTest` 8/8, `SquatHistoryTest` 2/2, `SexTest` 14/14, `SettingsNavigationTest` 9/9 |
| `testGptUnitTest --tests "*GptCatalogTest" --tests "*Phase10*"` | **8 / 8 / 0** (`GptCatalogTest` 1/1, `Phase10TodayPolishTest` 7/7) |
| `SettingsNavigationTest` osobno, zaraz po `--stop` | 9 / 9 / 0 |
| `assembleGpt` | OK (APK 13:38) |

## Telefon (APK `ca28321` z kopii bramki, zainstalowany 13:38:54)

| Punkt | Wynik |
|---|---|
| Bilans Dziś a Dieta | ✓ skyr 140 g + śmietana 18% 30 g: komunikat „Dziś razem: 147 kcal”, Dieta SPOŻYTO **147**, Dziś Bilans dobowy **147**, makro 18 / 5 / 7 g wszędzie (wcześniej Dziś 148) |
| Trening dziś | ✓ „Full Body A (dzień 1 z 3) • 7 ćwiczeń, **23** serii”; Trening → Siła „Serie robocze: **23** · Szac. czas: ~74 min” (wcześniej 27 / 23) |
| „Zapisz i wróć” / okno niezapisanych zmian | ✓ bez zmian przypięty przycisk to „Gotowe”, po zmianie „Zapisz i wróć”. Sprzętowe „Wstecz” ze zmianą → „Niezapisane zmiany · Wprowadzone zmiany poranka nie zostały zapisane.” [Odrzuć / Zostać / Zapisz i wróć]. „Odrzuć” → Dziś, a po ponownym otwarciu pole ma zapisane 7,5 |
| Wyróżnienie i czyszczenie błędu | ✓ sen 25 → „Zapisz i wróć”: pole „Sen tej nocy” na czerwono, ekran zostaje, komunikat „Sen: podaj liczbę godzin od 0 do 16.”. Po dopisaniu znaku czerwień znika |
| 0 h snu | ✓ „0 h snu — na pewno zapisać? · Potwierdź, jeśli tej nocy w ogóle nie było snu.” [Popraw / Zapisz 0 h]; „Popraw” zostaje bez zapisu |
| „Usuń dzisiejszy wpis” | ✓ „Usunąć dzisiejszy wpis? · Usunięte zostaną dzisiejsze dane poranka (waga, sen i gotowość). Pomiar HRV pozostanie zapisany.” → Dziś „Brak odczytów”, „Ostatnia waga: 80,0 kg (29.11.2026)”, Ciało „Ostatni wpis: 80,0 kg · 29.11.2026”. `BioLog`: „Poranek: usunięto wpis wagi”, „Poranek: usunięto wpis subiektywny”. **Posprzątało to testowy poranek z 14.12** (80,0 kg / 7,5 h / 7) |
| Zwinięta karta po zapisie | ✓ zapis z karty (sen 7,5, gotowość 7) → „Poranek zapisany ✓ · sen, gotowość · Zmień”, „Zapisano: sen, gotowość.”, „Pełny plan” z powodami (sen, gotowość, brak HRV). Wpis potem usunięty tak samo |
| Kroki | ✓ chip klikalny z opisem „Kroki dziś: 0”; okno „Kroki dziś: 0” z [Odśwież / OK]; `BioLog`: „Kroki: zarejestrowano czujnik TYPE_STEP_COUNTER”; odczyt przy wznowieniu aplikacji. Telefon leżał, więc nowych kroków nie było i licznik został 0 |
| Pasek „BioOS / Poranek” i „BioOS / Pomiar HRV” | ✓ zamiast starego „BioOS • H9: … • 0 kr.” |
| „Połącz” bez „✓” | ✓ na karcie H9, ekranie HRV i pod „Więcej” |
| Ciemne karty H9 i Przypomnienia | ✓ „PAS POLAR H9”, „PRZYPOMNIENIA” w stylu BioOS |
| Teksty | ✓ „Brak daty wymiany baterii H9 (CR2025) — ustaw datę, aby otrzymywać przypomnienie co ~12 miesięcy.”, „Niedzielne pomiary: WYŁĄCZONE — można je włączyć w Postępy → Check-in.”, „Ustawienia przypomnień (Postępy → Check-in)” |
| Powiadomienie i koniec prób | ✓ „Połącz” bez paska → powiadomienie „Wyszukiwanie pasa H9… · Zwilż elektrody i załóż pas.”. Po ok. 98 s „Polar H9 · błąd połączenia · Nie znaleziono pasa H9 — sprawdź, czy jest założony i zwilżony.”, przycisk wraca do „Połącz”, powiadomienie znika |
| `BioLog` H9 | ✓ „Polar H9: start łączenia”, „ponowne łączenie (próba 1 za 1 s): nie udało się połączyć w 30 s”, „(próba 2 za 2 s) …”, „przerwano szukanie po 3 próbach (nie udało się połączyć w 30 s)” |
| Brak podwójnego „Dziś” | ✓ pod paskiem „BioOS / Dziś” tylko data „Poniedziałek, 14.12.2026” |
| Komunikat o wpadce | ✓ przy braku serii zostaje tylko „Dziś w toku — liczą się dni do wczoraj” |
| Format wagi w Ciało | ✓ „Ostatni wpis: 80,0 kg · 29.11.2026” |
| Tytuł Dieta → Szukaj | ✓ „Szukaj produktu” (było „Skaner etykiet”) |
| `OnBackInvokedCallback` | ✓ 0 ostrzeżeń w logcat. Regresja „wstecz” (sprzętowe) bez zmian: HRV → Dziś, Trening → Dziś, Ustawienia → Dziś, rozmowa Kuchni → lista → Dziś, edycja przepisu → lista, na Dziś aplikacja przechodzi w tło |

### Uwagi drobne (nowe, nie blokują, do kolejnego szlifu)

1. **Odmiana serii.** „7 ćwiczeń, 23 serii” powinno brzmieć „23 serie”. Szablon `… ${workoutSets} serii` nie odmienia liczby; przy dawnych 27 było poprawnie przypadkiem. Propozycja: `PolishNumbers.plural`.
2. **Żargon w oknie kroków.** „Odczyt ze sprzętowego licznika kroków telefonu (TYPE_STEP_COUNTER)…”: nazwa stałej Androida w tekście dla użytkownika.
3. **Ukryty tekst błędu.** Po stuknięciu przypiętego „Zapisz i wróć” z błędną wartością tekst błędu stoi pod „Usuń dzisiejszy wpis”, poza widokiem. Widać tylko czerwone pole.
4. **Sprzeczne komunikaty H9.** Po „Nie znaleziono pasa H9 …” pod spodem zostaje zielone „Łączenie z paskiem — zwilż elektrody i załóż pas.”.

### Sprzątanie

- **Wpisy testowe w dzienniku** (skyr, śmietana) usunięte (147 → 58 → 0); dziennik 14.12 pusty.
- **Poranek 14.12** (testowy 80,0 kg / 7,5 h / 7 z wcześniejszego testu „Dziś” oraz sen i gotowość z tej weryfikacji) usunięty przez „Usuń dzisiejszy wpis”. Ostatnia waga to znowu 80,0 kg z 29.11.
- **Bez zmian:** 2 rozmowy w Kuchni i przepis „Ciapkapusta” (otwarte tylko w teście „wstecz”).
- H9 rozłączony, brak powiadomień aplikacji.

### NIE sprawdzono na telefonie

- Liczenia kroków po flushu (telefon leżał, a odczyt sprzed reinstalacji z rana jest niedostępny).
- Prawdziwego połączenia i pomiaru z paskiem H9; stanu „Bluetooth wyłączony”.
- Odmowy zgody na Bluetooth i kroki (uprawnienia przyznane).
- Przypomnienia o baterii (bez „Ustaw: bateria wymieniona dziś”, żeby nie zmieniać ustawień).
- Gestu „wstecz” z podglądem (sprawdzone tylko sprzętowe i ekranowe „Wstecz”).
