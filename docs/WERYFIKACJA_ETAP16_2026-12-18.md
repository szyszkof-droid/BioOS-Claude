# Weryfikacja Etapu 16 (`a8917d9`): dyktowanie w Diecie dopasowane lokalnie

**Data:** 18.12.2026
**Gałąź:** `work/phase16-dieta-voice-local-match`, commit `a8917d9` (oparty na `main` `c38de35`)
**Werdykt:** bramka zielona w 100%. Scalone do `main` jako `3ed81c0` i wypchnięte. Build z `main` jest zainstalowany na vivo V2366GA, a test dyktowania przeszedł także bez sieci.

## Bramka (czysta kopia `a8917d9`, `--rerun-tasks`)

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | 2800 uruchomionych / 2782 zaliczone / **0 nieudanych** / 18 pominiętych, BUILD SUCCESSFUL |
| `Phase16DietaVoiceLocalMatchTest` (debug) | 8/8 |
| `PolishDiacriticsTest` (debug) | 2/2 |
| `AndroidRegexSafetyTest` (debug) | 4/4 |
| `Phase15KitchenReplaceSpicesMlTest`, `AmountInputTest` (debug) | 9/9, 13/13 |
| `SquatHistoryTest` (debug, w pełnym przebiegu) | 2/2 |
| `testGptUnitTest`, testy celowane: `GptCatalogTest`, Phase16, PolishDiacritics, AndroidRegexSafety | 15/15 (`GptCatalogTest` 1/1) |
| `SettingsNavigationTest`, debug od zimnego startu | 9/9 |
| `assembleGpt` (gałąź i `main`, bez lintVital) | BUILD SUCCESSFUL |

`GptCatalogTest` leży w `app/src/testGpt/`, więc w ogóle nie wchodzi do `testDebugUnitTest`. Uruchomiłem go w `testGptUnitTest`.

## Scalenie i instalacja

- `git merge --no-ff a8917d9` na świeżym `origin/main` (`c38de35`) dał commit `3ed81c0`. Drzewo jest identyczne z `a8917d9`.
- Push: `c38de35..3ed81c0  HEAD -> main`.
- `assembleGpt` z `main` `3ed81c0`: APK 129 561 218 B.
- `adb install -r`, potwierdzone przez „Continue installing”: `Success`, `lastUpdateTime=2026-12-18 15:35:27`.
- **Rewizja potwierdzona sumą:** SHA-256 `base.apk` na telefonie i APK z `main` zaczynają się od `d1ea1f7b46eafe78`.

## Test na vivo: dyktowanie „serek wiejski piątnica”

Ścieżka: Dieta → „Dodaj głosem (dyktuj posiłek)” → systemowe rozpoznawanie mowy Google. Fraza była odtworzona głosem syntetycznym z komputera (Microsoft Paulina).

| Próba | Wynik |
|---|---|
| Sieć włączona (Wi-Fi i LTE) | Okno „Posiłek podyktowany głosem” otwiera się po rozpoznaniu mowy. W odczycie ekranu ok. 4 s po wypowiedzi produkt był już dopasowany, bez komunikatu „Sprawdzam…”; dokładnego czasu dopasowania nie mierzyłem. Karta „Z BAZY · POLSKA BAZA OFF”, produkt „Serek wiejski (Piątnica)”, „Zamiast: serek wiejski piątnica”, ilość 100 g, „97 kcal · B 11 g · W 2 g · T 5 g”. Przycisk **„Dodaj z bazy do dziennika (97 kcal)”**. |
| **Tryb samolotowy** (Wi-Fi 0, komórkowa 0; sprawdzone w `dumpsys connectivity`) | Wynik identyczny: ta sama karta, produkt, 97 kcal i przycisk. Rozpoznawanie mowy też zadziałało offline (`EXTRA_PREFER_OFFLINE`). |

- **Logcat procesu BioOS w obu próbach:**
  - 0 linii AI/Gemini/Groq/OpenAI/HTTP/OkHttp/OFF/estimate;
  - 0 awarii i ANR;
  - 0× „AIza”.
- **Dane:** w obu próbach okno zamknąłem przyciskiem „Zamknij”, bez zapisu. Dziennik bez zmian („jeszcze pusto”, spożyto: brak danych). Produkt z polskiej bazy ma id 0, więc nie został zapisany do `products`.
- **Tryb samolotowy:** był włączony tylko na czas drugiej próby, poniżej minuty. Po wyłączeniu wróciło Wi-Fi i LTE.
- **Stan telefonu na koniec:** BioOS na ekranie Dziś, build `main` `3ed81c0`.

Zrzuty ekranu (poza repo): `p16_dyktowanie.png` i `p16_dyktowanie_samolot.png` w katalogu roboczym sesji.

## NIE sprawdzono na telefonie

- **Zapis do dziennika** przez „Dodaj z bazy do dziennika”: nie klikałem, żeby nie dodawać wpisu użytkownikowi.
- **Fraza z ilością** („200 g serka wiejskiego Piątnica”, „pół szklanki mleka”). Przeliczanie miar jest sprawdzone tylko testami JVM.
- **Kilka składników w jednej wypowiedzi** i ścieżka „Dopasowania z lokalnej bazy:” (wybór z kilku kandydatów jednym stuknięciem).
- **Prawdziwy głos użytkownika.** Test był tylko na głosie syntetycznym z głośnika komputera.
- **Wykluczenia z Profilu** w dopasowaniu głosowym: sprawdzone tylko testami.
