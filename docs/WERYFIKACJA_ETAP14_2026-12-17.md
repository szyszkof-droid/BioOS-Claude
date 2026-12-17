# Weryfikacja Etapu 14: kroki, „Popraw liczby”, mowa w Kuchni, „Gotuj” (`1e9184a`)

**Gałąź:** `origin/work/phase14-steps-edit-kitchen-cooking`, rodzic `b692896` (= `main`).
- Commit Leada `1e9184a` zmienia 17 plików (+1241/−119), bez zmian w Gradle i bez migracji Room.
- Nowe pliki: `StepAnchorScheduler`, `CookingVoiceCommands`, `Phase14StepsKitchenCookingTest`.

**Kiedy:** 17.12.2026, 21:40–23:00.

**Gdzie:** vivo V2366GA, `com.bioos.platform.gpt`.

## Werdykt

**NIE scalone. `main` zostaje na `b692896`.**

1. **Commit się nie kompiluje.**
   - `compileDebugKotlin` i `compileGptKotlin` kończą się FAILED, 97 błędów.
   - Nie da się więc uruchomić żadnego testu ani zbudować APK.
2. **Po minimalnej poprawce kompilacji 2 testy UI nadal nie przechodzą.** Commit zmienił UI, a testy zostały w starej wersji.
3. **Test na vivo** robiłem na buildzie `1e9184a` z moją poprawką kompilacji (bez zmian logiki). Wynik:
   - „Gotuj” ze Składnikami działa;
   - siatka 2×2 jest poprawna wizualnie;
   - są jednak 4 ważne problemy: korekta kroków w dół nie trafia do `step_history`, przecinek w „Popraw liczby” daje wartość ×10, błędna konfiguracja STT wygląda w Ustawieniach na „Gotowe”, a „Głos” w „Gotuj” nie pyta o zgodę i utyka.

Poprawka kompilacji i obu testów jest gotowa jako diff, sprawdzony pełną bramką (zielona).

## Błąd kompilacji (dokładnie)

Czysta kopia `1e9184a`, `./gradlew :app:assembleGpt` (tak samo `:app:testDebugUnitTest`):

```
e: .../domain/cooking/CookingVoiceCommands.kt:31:27 Const 'val' initializer should be a constant value.
e: .../domain/cooking/CookingVoiceCommands.kt:31:33 Unsupported escape sequence.
e: .../domain/cooking/CookingVoiceCommands.kt:32:27 Const 'val' initializer should be a constant value.
e: .../domain/cooking/CookingVoiceCommands.kt:32:32 Unsupported escape sequence.
e: .../domain/cooking/CookingVoiceCommands.kt:34:92 Unsupported escape sequence.
… (razem 92 × „Unsupported escape sequence” w liniach 31–43, 61–76, 86)
e: .../ui/cooking/CookingModeScreen.kt:65:27 Unresolved reference 'ScannerChrome'.
e: .../ui/cooking/CookingModeScreen.kt:130:9 Unresolved reference 'ScannerChrome'.
e: .../ui/cooking/CookingModeScreen.kt:133:13 Unresolved reference 'ScannerChrome'.
> Task :app:compileGptKotlin FAILED
```

Przyczyny:
- **`CookingVoiceCommands.kt`:** wyrażenia regularne są w zwykłych łańcuchach (`"(?<![\p{L}])"`, `"…\s+…\w*…\d…"`), a Kotlin nie zna escape'ów `\p`, `\s`, `\w`, `\d`. Przez to też `const val L/R` nie są stałymi. Poprawka: surowe łańcuchy `"""…"""` (29 literałów; szablony `$L`/`$R` działają dalej).
- **`CookingModeScreen.kt`:** import zmieniony na nieistniejący `com.bioos.ui.newui.ScannerChrome`. Obiekt jest w `com.bioos.ui.products` (jak na `main`).

Uwaga do polecenia: `--tests "com.bioos.data.gpt.GptCatalogTest"` wskazuje zły pakiet, bo klasa to `com.bioos.data.products.GptCatalogTest`.

## Bramka

Po `./gradlew --stop`, z `--rerun-tasks`.

| Wariant | Wynik (uruchomione / zaliczone / nieudane / pominięte) |
|---|---|
| `1e9184a` czysty | ✗ wszystkie kroki BUILD FAILED na kompilacji (`testDebugUnitTest`, `testGptUnitTest` w obu wersjach filtra, `SettingsNavigationTest`, `assembleGpt`) |
| `1e9184a` + poprawka kompilacji | `testDebugUnitTest` ✗ **2780 / 2760 / 2 / 18** |
| nieudany test 1 | `RecipesFlowTests.zakladkiPrzepisyIGotujZListy`: „Condition still not satisfied after 5000 ms”. Test czeka na „Krok 1 z 2” zaraz po „Gotuj”, a teraz najpierw jest ekran „Lista składników · przed krokiem 1” |
| nieudany test 2 | `NewKitchenViewsTests.kartaSesjiPokazujeSluchamCzasOknoICytatPrzetwarzanej`: brak węzła „„pół szklanki mleka””. Teraz jest „Usłyszano: „pół szklanki mleka” → dodano” |
| w tym zielone | `testGptUnitTest --tests "*Phase14StepsKitchenCookingTest" --tests "com.bioos.data.products.GptCatalogTest"` ✓ 8/8; `SettingsNavigationTest` na zimno ✓ 9/9; `assembleGpt` ✓ (APK 22:28:23) |
| **+ poprawka kompilacji + 2 testy** (`phase14_compile_test_fix.diff`) | ✓ `testDebugUnitTest` **2780 / 2762 / 0 / 18** (`Phase14StepsKitchenCookingTest` 7/7, `CookingTests` 2/2, `SettingsNavigationTest` 9/9, `SquatHistoryTest` 2/2); `testGptUnitTest` 8/8; `SettingsNavigationTest` na zimno 9/9; `assembleGpt` ✓ |

## Telefon

APK `1e9184a` z poprawką kompilacji, zainstalowany 22:29:57. Logika jest bez zmian względem commitu Leada.

### a) Kroki: ręczna korekta

| Sprawdzenie | Wynik |
|---|---|
| Okno kroków | ✓ Stuknięcie kroków na Dziś otwiera „Kroki dziś: 7 405” z polem „Ręczna korekta (np. z aplikacji zdrowia)” (7405) i przyciskami „Odśwież / Zamknij / Zapisz” |
| Korekta na 2850 | ✓ Na ekranie „Kroki dziś: 2 850”, bez „~”. Logcat: `I BioOS : Kroki: ręczna korekta na 2026-12-17 = 2850` |
| **`step_history`** | ✗ W kopii SQLite zaraz po korekcie: `('2026-12-17', 7405, None, approximate=1, updatedAt 22:31:58)`. **Korekta w dół nie trafia do historii**, a znacznik „~” zostaje. Przyczyna: `BioDao.upsertStepDay` → `mergeStepDay` bierze `maxOf(stary, nowy)` (decyzja 82: w obrębie dnia kroki tylko rosną), a korekta idzie tą samą drogą |
| `StepAnchorScheduler` | ✓ bez wyjątków. Alarm `RTC_WAKEUP` na 23:57 (`StepAnchorReceiver`) jest zaplanowany, proces działał bez przerwy (PID 21270 przez cały test). ! Alarm ma `windowLength 3600000` (`setAndAllowWhileIdle`), więc system może go wywołać nawet o 00:57, czyli po północy |
| Przywrócenie | Ręczna korekta z powrotem na 7405 (wartość licznika sprzed testu) |

### b) „Popraw liczby” (siatka 2×2)

| Sprawdzenie | Wynik |
|---|---|
| Gdzie jest przycisk | Tylko przy wpisie **bez składników** (ręczny, szacunek AI). Wpis z dania (tymczasowe „ZZ Danie P14”) otwiera „Edycję wpisu” bez „Popraw liczby” („Liczby przeliczy aplikacja z bazy produktów — nie wpisujesz ich ręcznie”). Do testu: wpis „jabłko 150 g” (1 wywołanie AI) → „78 kcal · [szacunek AI — do potwierdzenia]” |
| Siatka | ✓ Dwa wiersze: kcal / Białko (g) i Tłuszcze (g) / Węgle (g); pola się nie rozjeżdżają. ! Siatka zajmuje ok. 60% szerokości karty (prawą część zajmuje kolumna ikon edycji i usuwania), „Tłuszcze (g)” jest ucięte do „Tłuszcze”, ramek pól prawie nie widać, a „Anuluj poprawkę” łamie się na dwie linie |
| Zapis | ✓ 80 / 1 / 0 / 21 → wpis „80 kcal \| B:1g W:21g T:0g”, etykieta „szacunek AI” znika, suma grupy 80 kcal |
| **Liczba dziesiętna** | ✗ Wpisanie „12,5” w Białko daje **„125”**. Pole po cichu usuwa przecinek (`filter { isDigit() }`), a walidacja przyjęłaby 125 g. `Estimates.validateCorrection` obsługuje przecinek, ale pole go nie przepuszcza |

### c) Kuchnia: mowa

| Sprawdzenie | Wynik |
|---|---|
| „Dyktuj składniki” | Otwiera **systemowe** okno rozpoznawania Google („polski (Polska)”), a nie STT aplikacji. Na mowę z głośnika komputera (syntezator, „Dwa jajka.”): „Nie rozumiem. Możesz powtórzyć?” |
| „Tryb kuchenny” → Start | Od razu (bez mowy) komunikat w karcie sesji: **„Model „gemini-3.8-live” to model głosowy (Live/Realtime) — do rozpoznawania podaj zwykły model tekstowy z dźwiękiem na wejściu.”** Komunikat zostaje też po „Zakończ nasłuch”. Konkretny komunikat błędu, nowy w Etapie 14, jest więc widoczny ✓ |
| Przyczyna (ustawienie na telefonie) | Ustawienia → Głos → Rozpoznawanie mowy: pole „Model Gemini do rozpoznawania (pusty = model tekstowy z listy Gemini)” = **`gemini-3.8-live`**. Pod nim aplikacja pisze „Gotowe: Gemini (model tekstowy z dźwiękiem na wejściu).”, czyli kontrola gotowości nie wykrywa modelu Live. **Naprawa po Twojej stronie:** wyczyścić to pole (STT użyje wtedy `gemini-3.1-flash-lite` z czatu) albo wpisać tekstowy model z wejściem audio. Ustawienia nie zmieniałem |
| logcat `STT/` | **0 linii `STT/`** i 0 linii `voice_settings`. `GeminiStt` zwraca błąd konfiguracji (model Live, brak klucza) przed nowym `BioLog.i("STT/gemini …")`, więc właśnie ten przypadek nie zostawia śladu. Jedyne linie dźwięku: `AudioRecord: start … source:1 (MIC) … sampleRate 16000` |
| Sprzątanie | ✓ Pusta rozmowa znika po wyjściu („Nie masz jeszcze rozmów.”) |

### d) Przepisy → „Gotuj”

| Sprawdzenie | Wynik |
|---|---|
| Ekran startowy | ✓ „Ciapkapusta · Lista składników · przed krokiem 1”, porcje 4, 7 składników, „Czytaj” i „Zacznij gotować · Krok 1” |
| Składniki 1 klikiem i powrót | ✓ W kroku 3 czip „Składniki (7)” → „Składniki · krok 3 z 6”. Czip „Krok 3” (albo „Wróć do kroku 3”) → „Krok 3 z 6” |
| Lektor | ✓ „Lektor: wł.”: zmiana kroku i „Powtórz” czytane (odtwarzanie `CONTENT_TYPE_SPEECH` z Google TTS). „Lektor: wył.”: „Dalej” bez mowy. ! „Powtórz” czyta także przy wyłączonym lektorze; w kodzie to zamierzone, jako jawna prośba |
| Głos | ✗ „Głos: wł.” włącza mikrofon (MIC 16 kHz, `RECORD_AUDIO` aktywne) **bez pytania o zgodę na wysyłanie dźwięku do dostawcy**; Kuchnia sprawdza `consentGiven`, „Gotuj” nie. Status od razu „Słyszę polecenie…” i przez ponad 90 s nie ma segmentu, wywołania STT ani komunikatu. Polecenie „Dalej.” z głośnika komputera nie zadziałało. Po „Głos: wył.” mikrofon zwolniony ✓. Przyczyny nie ustaliłem: segment odrzucony przez `ClipCheck` znika bez śladu (`processVoiceClip`: `if (ClipCheck.problem(clip) != null) return`), a status „Słyszę polecenie…” nie jest czyszczony po `SpeechEnded`. Przy obecnym ustawieniu STT skończyłoby się i tak błędem modelu Live (ten sam `sttRouter`) |

Pozostałe obserwacje:
- **Nazwy składników po angielsku** w trybie gotowania („Potatoes, flesh and skin, raw”), znane z poprzednich raportów.
- **Logcat:** 0 × „AIza”, 0 × `FATAL EXCEPTION`, 0 × ANR, 0 wyjątków `StepAnchor`.
- **Wywołania AI:** jedno (`AI/gemini … model=gemini-3.1-flash-lite finish=STOP tokeny 343/137`, tekst „jabłko 150 g”), 0 wywołań STT aplikacji.

## Nowe uwagi

### Krytyczne

1. **Commit się nie kompiluje** (opis wyżej). Poprawka: `phase14_compile_test_fix.diff`.
2. **2 testy UI nieaktualne po zmianie UI** (`RecipesFlowTests`, `NewKitchenViewsTests`). Poprawka w tym samym diffie: test stuka „Zacznij gotować · Krok 1”, jeśli ekran składników jest, i sprawdza pełny tekst „Usłyszano: „…” → dodano”.

### Ważne

3. **Korekta kroków w dół nie trafia do `step_history`, a „~” zostaje.**
   - Korekta to jawna, dokładna wartość, więc nie powinna przechodzić przez `mergeStepDay` (max).
   - Propozycja: osobna metoda DAO, np. `setStepDayExact(dayKey, steps, now)` = `putStepDay(StepDayEntity(dayKey, steps, old?.goal, approximate = false, now))`, wołana w `onTodayCalibrated` i `BioOsApp.calibrateTodaySteps`. Do tego test „7405~ → korekta 2850 → historia 2850 bez ~”.
   - Kolejne zapisy rejestratora (co 60 s) mogą zostać przy max, bo od korekty kroki tylko rosną.
4. **„Popraw liczby”: przecinek daje wartość ×10.** Propozycja: przepuścić jeden separator (`filter { it.isDigit() || it == ',' || it == '.' }`), bo walidacja już zaokrągla, albo pokazać błąd. Test: „12,5” → 13 g, a nie 125 g.
5. **STT: błędna konfiguracja jest niewidoczna.**
   - (a) `VoiceSettingsStore.availability` uznaje model za gotowy, gdy pole nie jest puste. Powinno też sprawdzać `!VoiceModels.looksVoice(model)` i w Ustawieniach pisać „model Live — wpisz model tekstowy albo zostaw puste”. Alternatywnie STT może pominąć model Live i użyć modelu czatu.
   - (b) Log `STT/…` powinien obejmować też błędy przed zapytaniem (model Live, brak klucza). Dziś w logcat nie ma po nich śladu.
6. **„Gotuj” → „Głos”: brak zgody na wysyłanie dźwięku i ciche utknięcie.**
   - Potrzebna ta sama bramka zgody co w Kuchni (`if (!settings.consentGiven) askConsent`).
   - Do tego widoczny powód, gdy segment jest odrzucony, STT zwraca pusty wynik albo błąd, oraz reset statusu po `SpeechEnded`.
   - Na liście „Jakie dane idą do AI?” brak pozycji o poleceniach głosowych w trybie gotowania.

### Drobne

7. **Kotwica 23:57 może zadziałać po północy** (`setAndAllowWhileIdle`, okno 1 h). Propozycja: `setWindow(RTC_WAKEUP, 23:50, 5 min, …)` albo dokładny alarm, gdy jest zgoda.
8. **Siatka „Popraw liczby”:** około 60% szerokości karty, „Tłuszcze (g)” ucięte, słabe ramki pól, „Anuluj poprawkę” w dwóch liniach.
9. **„Powtórz” czyta przy wyłączonym lektorze.** Jest to zamierzone; do decyzji, czy przełącznik ma wyciszać wszystko.
10. **Teksty w formie osobowej (decyzja 29):** „Bez zgody na mikrofon nie uruchomię obsługi głosowej.” (nowe w Etapie 14) i „Poprawiasz kcal i makro…” (wcześniejsze).
11. **Osierocone powiadomienie trybu kuchennego** (wcześniejsze, nie z Etapu 14).
    - `id=1003`, kanał `bioos_session_v1`, flagi `ONGOING_EVENT|NO_CLEAR|FOREGROUND_SERVICE`, przy 0 działających usługach.
    - Było już przed testem, na `main` `b692896`. Przetrwało aktualizację aplikacji i moje „Zakończ nasłuch”, a zsunąć się go nie da.
12. **Polecenie testowe:** pakiet `GptCatalogTest` to `com.bioos.data.products`.

## Poprawka

Plik `phase14_compile_test_fix.diff` w folderze roboczym, 4 pliki (+66/−60), bez zmian logiki, niezacommitowany na gałęzi Leada:
- **`CookingVoiceCommands.kt`:** 29 literałów jako surowe łańcuchy;
- **`CookingModeScreen.kt`:** `import com.bioos.ui.products.ScannerChrome`;
- **`RecipesFlowTests.kt`:** przejście przez ekran składników;
- **`NewKitchenViewsTests.kt`:** nowy tekst „Usłyszano: …”.

Z tym diffem bramka jest zielona (tabela wyżej). Ważne 3–6 wymagają osobnych zmian Leada.

## Stan końcowy telefonu

- **Zainstalowana wersja:** APK `1e9184a` + moja poprawka kompilacji (rewizja „1e9184a+zmiany”), nie `main`. Ten build zaplanował alarm kotwicy 23:57 i zadanie WorkManagera co 2 h. Na życzenie wgram z powrotem APK z `main` `b692896`.
- **Kroki dziś:** 7 405 (przywrócone ręczną korektą). `step_history` dla 17.12: 7405 „~”.
- **Dane:**
  - dziennik dziś pusty: testowe „ZZ Danie P14” i „jabłko 150g” usunięte;
  - dania 0: „ZZ Danie P14” usunięte z potwierdzeniem;
  - produkty 90, przepisy 1.
- **Pliki:** listing `Download` i `Documents` identyczny jak przed testem. Kopia SQLite z testu kroków usunięta z telefonu; zostaje na komputerze w `kopie_vivo_2026-12-17\etap14_po_korekcie_krokow.sqlite`.
- **Kopia SQLite:** „Ostatni zapis” w „Kopia zapasowa i eksport”: 17.12.2026 22:31.
- **Alarmy i usługi:** alarmy BioOS to przypomnienie check-in i nowa kotwica kroków (zamierzona). Usługi 0.
- **Powiadomienie:** jedno osierocone, sprzed testu (Drobne 11).
- **Ustawienia głosu:** bez zmian, model STT `gemini-3.8-live` zostawiony do Twojej decyzji. Klucze bez zmian.

## NIE sprawdzono na telefonie

- **Udane rozpoznanie mowy STT aplikacji i komendy głosowe w „Gotuj”** (dalej, składniki, minutnik). Blokuje to ustawienie modelu Live, a mowa z głośnika komputera nie była rozpoznawana; potrzebny jest Twój głos po poprawieniu pola modelu.
- **Kotwica kroków w tle** (alarm 23:57, WorkManager co 2 h) i zmiana dnia przez północ. Sprawdzone tylko zaplanowanie alarmu, bez wymuszania.
- **Korekta kroków w górę** (nowa wartość większa od zapisanej w historii). Z kodu: zapis z `approximate=false`.
- **Start po restarcie telefonu** (`ReminderBootReceiver` → `StepAnchorScheduler.ensureScheduled`).
- **„Popraw liczby” przy daniach** (`MyDishesCards`), TalkBack, duża czcionka.
