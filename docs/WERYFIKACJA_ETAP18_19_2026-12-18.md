# Weryfikacja Etapów 18 i 19 z poprawką (`bfe26e9`) oraz diagnoza celu ok. 4870 kcal

**Data:** 18.12.2026
**Gałąź:** `work/phase19-picker-recent-products`, commit `bfe26e9`. Zawiera Etap 18 `c09b99f`, Etap 19 `d93fc10` i poprawkę 4 błędów z raportu Etapu 18.
**Werdykt:**
- Bramka w 100% zielona. Scalone do `main` jako `ef1a563` i wypchnięte. APK z `main` jest zbudowany.
- **Instalacja na vivo 19.12 o 21:09:33** (telefon odłączył się 18.12 ok. 19:51). Rewizja potwierdzona sumą SHA-256.
- Testy na telefonie są w sekcji „Uzupełnienie 19.12.2026”.
- Diagnoza celu kalorii: liczby odczytane z telefonu (build `93833ab`) przed rozłączeniem i z kodu.

## Co zmienia poprawka `bfe26e9` (względem `d93fc10`)

1. `splitInlineQuantities`: jednostka na końcu frazy nie jest już rozcinana („zupa babci krysi 300 g” to 1 pozycja, „banan 2 sztuki” to 1 pozycja, „banan 2 sztuki jabłka” to 2 pozycje).
2. Czasownik („dodaj”, „weź”, „wypiłem”…) jest usuwany przed podziałem przed ilością: „dodaj banan i weź dwa jajka i wypiłem 100 ml mleka” daje 3 pozycje.
3. Baza referencyjna ma pierwszeństwo przed polską bazą OFF bez marki; fraza z marką („serek wiejski piątnica”) nadal bierze produkt OFF z tą marką.
4. `VariantRank`: „suszon”, „kandyzowan”, „liofilizowan” to kwalifikatory wariantu. Sama fraza „banan” nie wybiera już wersji suszonej. **Uwaga:** to zmiana ogólna, dotyczy wyboru wariantu w całej aplikacji (`AutoPick`: Kuchnia, import przepisu, wyszukiwarka), nie tylko dyktowania.
5. Testy: tylko dopisane asercje w `Phase17PickerAndMultiVoiceTest`; istniejących nie zmieniano ani nie osłabiano.

## Bramka (czysta kopia `bfe26e9`, `--rerun-tasks`)

| Krok | Wynik |
|---|---|
| `testDebugUnitTest`, całość | **2811 uruchomionych / 2793 zaliczonych / 0 nieudanych / 18 pominiętych**, BUILD SUCCESSFUL |
| `Phase19PickerRecentProductsTest` / `ProductPickerControllerTest` | 3/3, 11/11 |
| `Phase17PickerAndMultiVoiceTest` / `Phase16DietaVoiceLocalMatchTest` | 8/8, 8/8 |
| `PolishDiacriticsTest` / `AndroidRegexSafetyTest` | 2/2, 4/4 |
| `PickerTests` / `RecipesFlowTests` / `SettingsNavigationTest` / `SquatHistoryTest` | 4/4, 8/8, 9/9, 2/2 |
| `testGptUnitTest`, celowane (`GptCatalogTest`, Phase19, ProductPickerControllerTest, Phase17, Phase16, PolishDiacritics, AndroidRegexSafety) | **37/37** (`GptCatalogTest` 1/1) |
| `assembleGpt` (gałąź, bez lintVital) | BUILD SUCCESSFUL |

## Scalenie i build

- Na świeżym `origin/main` (`93833ab`) wykonałem `git merge --no-ff bfe26e9`, co dało commit `ef1a563`. Drzewo jest identyczne z `bfe26e9` (`git diff --quiet`).
- Push: `93833ab..ef1a563  HEAD -> main`.
- `assembleGpt` z `main` `ef1a563`: BUILD SUCCESSFUL. APK ma 129 626 754 B, SHA-256 `b0768b371c0a88d3ccbb6b6de9911b2f7c5c4c4774216acda2c478d3ad0d691b`.
- **Instalacja na vivo: nie wykonana.** Ok. 19:51 adb przestał widzieć telefon („no devices/emulators found”). Czekałem 30 minut na ponowne podłączenie, bez skutku. Na telefonie jest nadal build `93833ab` (zainstalowany 17:31:26).

## Diagnoza: skąd dzisiejszy cel ok. 4870 kcal

Źródła liczb:
- ekrany aplikacji: Dieta → „Więcej” → „Cel kalorii — dlaczego” i „Cel na dziś”; Profil; „Tętno i kalorie”; Dziś;
- kod `DailyTargets`, `AdaptiveCalories`, `StepsTracker`, `StepCounterManager`;
- `adb shell uptime` i `dumpsys sensorservice`.

Build gpt nie jest `DEBUGGABLE`, więc bazy (Room, SharedPreferences) nie da się odczytać przez `run-as`. Proces nie zapisuje nic w logcacie.

### Dane odczytane z telefonu (18.12.2026, ok. 19:47–19:51)

| Wielkość | Wartość | Skąd |
|---|---|---|
| Tryb celu (`CalorieTargetService` / `AdaptiveCalories`) | **FORMULA**: „Za mało danych na adaptacyjny cel kalorii — cel z wzoru (Mifflin-St Jeor × 1,4 + kroki + korekta dla celu)” | Dieta → Więcej → „Cel kalorii — dlaczego” |
| Powód trybu wzoru | „Brakuje: waga: 1 z 14 wymaganych dni z pomiarem w ostatnich 21 dniach; do trendu trzeba min. 3 pomiarów wagi w…” | j.w. |
| Waga | **80,0 kg** (ostatni i jedyny wpis 29.11.2026; „średnia 7 dni: brak, wpisów: 1”) | Dieta → Więcej → „Waga dziś” |
| Waga docelowa | 82,0 kg | Profil |
| Wzrost | **198 cm** | Profil, „Cel na dziś” |
| Cel | **Masa** | Profil |
| BMR (Mifflin-St Jeor) | **1 853 kcal** | Profil („Podstawowa przemiana materii”) |
| Wiek i płeć | **38 lat, mężczyzna**: wyliczone z BMR 1853 (10·80 + 6,25·198 − 5·38 + 5 = 1852,5, po zaokrągleniu 1853) i z HRmax 181 bpm wg Tanaki (208 − 0,7·38 = 181,4) | Profil, „Tętno i kalorie”; samego pola wieku nie odczytano |
| `calorieAdjustmentKcal` | **null** (pole „Korekta względem TDEE” puste, czyli „wyliczenie korekty z celu”); dla celu Masa `interimAdjustmentKcal(MASS)` = **+300** | „Tętno i kalorie” → „Bilans energetyczny” |
| `stepsToday` | **51 739** (o 19:50; o 16:55 było 51 672) ze znacznikiem „!” (wartość przybliżona) | „Cel na dziś (Masa, 198 cm, 80,0 -> 82,0 kg, 51739 kr.)”, Dziś |
| Cel kcal pokazany w Diecie | **4 872 kcal** (spożyto 382, brakuje 4 490) | Dieta |

### Rachunek (`DailyTargets.targetKcal`, tryb wzoru)

```
round(BMR × ACTIVITY_FACTOR)   = round(1853 × 1,35)   = 2 502
round(kroki × 0,04)            = round(51 739 × 0,04) = 2 070
korekta dla celu Masa          =                      +  300
cel                            =                        4 872 kcal  (zgodne z ekranem)
```

**Wniosek:** 2 070 kcal, czyli 42% celu, pochodzi z kroków. Przy realnej liczbie kroków, np. 8 000, cel wyniósłby ok. 2 502 + 320 + 300 = 3 122 kcal.

### Skąd 51 739 kroków (wniosek z kodu i odczytów; do potwierdzenia na telefonie)

- Telefon działa **bez restartu od 7 dni i 17 godzin** (`uptime`: „up 7 days, 17:11”; `btime` 1796952939). Znacznik czasu krokomierza vivo (`pedometer`, `TYPE_STEP_COUNTER`) to ok. 643 000 s od startu telefonu.
- `TYPE_STEP_COUNTER` podaje kroki **od startu telefonu**. Wartości w `dumpsys sensorservice` są zamaskowane (`[value masked]`), więc surowego licznika nie odczytano.
- `StepsTracker.apply` traktuje odczyt jako „restart telefonu”, gdy `total < lastTotal` albo zapisany czas startu (`now − elapsedRealtime`) różni się o ponad 120 s. Wtedy, w tym samym dniu, ustawia `base = 0`, `carried = kroki przed`, a dziś = `carried + total`.
- Od tego momentu każdy kolejny odczyt dolicza **cały licznik od startu telefonu**. Po 7,7 doby bez restartu to kilkadziesiąt tysięcy kroków. Wynik 51 739 ze znacznikiem „!” pasuje do tej ścieżki.
- **Hipoteza wyzwalacza (NIE potwierdzona):**
  - chwilowo niższy odczyt czujnika vivo (`total < lastTotal`);
  - albo skok zegara ściennego o ponad 2 min (`auto_time = 1`). Dziś dwa razy włączano i wyłączano tryb samolotowy (testy Etapów 16 i 17), co może przestawiać czas z sieci. Nie zmierzono tego.

  Zawyżenie było widoczne już ok. 16:55 (51 672), przed testem Etapu 17 w trybie samolotowym, ale po teście Etapu 16 (ok. 15:35).
- **Jak potwierdzić:** Dziś → stuknięcie „Kroki dziś” pokazuje `steps.note`. Przy `carried > 0` jest tam „Wartość uwzględnia restart telefonu — może być lekko zaniżona.” albo „Telefon był restartowany — …”. Nie zdążyłem odczytać przed rozłączeniem.

### Dodatkowe ustalenia

1. **W trybie wzoru cel nie ma górnego limitu.** `DailyTargets.targetKcal` ma tylko dolną granicę (`floorKcal`). Limit 4 500 kcal (decyzja 13) działa wyłącznie w trybie adaptacyjnym. Zawyżone kroki dają więc dowolnie wysoki cel.
2. **Tekst „× 1,4” w wyjaśnieniu** wynika z formatowania `n1(ACTIVITY_FACTOR)` z jednym miejscem po przecinku; kod liczy dokładnie z 1,35. To tylko błąd wyświetlania.
3. Zawyżony cel trafia do `daily_goal_snapshot` i `goal_result`, a kroki do `step_history` (Room v34) dla dzisiejszego dnia. Historia celu i kroków z 18.12 będzie przekłamana. Nie sprawdzano tego, bo baza jest niedostępna.
4. „Ręczna korekta” w oknie kroków (`calibrateToday`) ustawia kroki dziś na wpisaną wartość. **Nie używałem jej:** to trwała zmiana danych użytkownika i decyzja należy do Ciebie.

## NIE sprawdzono na telefonie (stan po uzupełnieniu 19.12)

- **Notatka „restartu” w oknie „Kroki dziś” z 18.12:** dzień się zmienił i 19.12 kroki liczą się poprawnie, więc wyzwalacz zawyżenia z 18.12 nie jest potwierdzony.
- **Zapis do dziennika przyciskiem „Dodaj z bazy do dziennika”** w dyktowaniu: nie klikano.
- **Lista czystych wariantów mleka** przy braku historii: na telefonie z historią „mleko → Mleko 2%” (3×) wybór był automatyczny; zachowania dla nowego użytkownika nie da się tu sprawdzić.
- **Prawdziwy głos użytkownika:** tylko głos syntetyczny; offline rozpoznawanie dwa razy ucięło frazę.
- Wpływ zmiany `VariantRank` (suszone, kandyzowane i liofilizowane jako wariant) na Kuchnię i import przepisu.
- Wpływ `usage` na kolejność wyników w innych miejscach korzystających z `app.productCatalog`.

## Uzupełnienie 19.12.2026 (telefon ponownie podłączony)

### Instalacja

- `adb install -r` APK z `main` `ef1a563`, potwierdzone przez „Continue installing”: `Success`, `lastUpdateTime=2026-12-19 21:09:33`.
- **Rewizja potwierdzona sumą:** SHA-256 `base.apk` na telefonie = `b0768b371c0a88d3ccbb6b6de9911b2f7c5c4c4774216acda2c478d3ad0d691b`, czyli APK z `main`.
- Telefon nadal bez restartu (`uptime` 8 dni 18 h).

### Kroki i cel 19.12 (kontrola diagnozy)

- Dziś: **6 608 kroków**, bez „!”. Notatka w oknie kroków: „Odczyt ze sprzętowego licznika kroków telefonu…”, czyli zwykła ścieżka, bez „restartu”.
- Cel **3 066 kcal** = 2 502 + round(6 608 × 0,04) = 264 + 300. Zgadza się ze wzorem z diagnozy.
- Po zmianie dnia (`StepsTracker`, gałąź „nowy dzień”: dzielone są tylko kroki od ostatniego odczytu) wartość wróciła do normy. **Notatki z 18.12 nie da się już odczytać**, więc wyzwalacz ścieżki „restartu” z 18.12 pozostaje hipotezą.
- Historii kroków (`step_history`) nie ma w UI (decyzja 82), więc zapisu z 18.12 nie sprawdzono.
- Okno kroków zamknięto przyciskiem „Zamknij”; z ręcznej korekty nie korzystano.

### Dyktowanie „banan dwa jajka i 100 ml mleka” w Diecie (tryb samolotowy, 0 sieci)

Głos syntetyczny z komputera (Paulina) przez systemowe rozpoznawanie mowy Google offline.

| Próba | Wynik |
|---|---|
| 1 (fraza z polecenia) | Rozpoznawanie oddało tylko „mleka”: 1 pozycja „Mleko 2% — typowa wartość OFF !”, 100 g, 50 kcal. Błąd rozpoznawania mowy, nie aplikacji. |
| 2 (inna fraza: „banan, dwa jajka i sto mililitrów mleka”, wolniej) | Rozpoznawanie ucięło „banan”; 2 pozycje: jajka i mleko (195 kcal). Wynik pomocniczy. |
| **3 (fraza z polecenia, mowa 2 s po otwarciu okna)** | **3 pozycje:** (1) „Z BAZY · USDA FOODDATA CENTRAL” **Banan, surowy**, „Zamiast: banan”, 89 kcal; (2) „Z BAZY · USDA FOODDATA CENTRAL” **Jajko kurze, całe, surowe**, „Zamiast: 2 jajka”, 143 kcal; (3) „Z BAZY · TYPOWA WARTOŚĆ Z PRODUKTÓW OFF !” **Mleko 2% — typowa wartość OFF !**, „Zamiast: 100 ml mleka”, 52 kcal (100 ml = 103 g). Przycisk „Dodaj z bazy do dziennika (284 kcal)”. |

- **Mleko:** podstawione od razu jako jeden produkt („Mleko 2% — typowa wartość OFF !”), **bez listy czystych wariantów**.
  - Ustawienia → Produkty i preferencje pokazują „**Moje domyślne (0)**”, więc nie jest to zapisane „Twoje domyślne”.
  - Jest tam za to propozycja z dziennika poprawek „„mleko” → Mleko 2% — typowa wartość OFF ! (3×)” z przyciskiem „Zapamiętaj jako domyślne” (nie klikano).
  - Najpewniej dopasował go produkt z Twojej bazy (wcześniej przyjęty „Mleko 2% — typowa wartość OFF !”), z kolejnością po użyciu (Etap 19: `usage` w `app.productCatalog`). UI nie pokazuje, która ścieżka zadziałała.
  - Oczekiwanie z polecenia („czyste warianty albo Twoje domyślne mleko”) jest spełnione tylko częściowo: wynik to mleko używane wcześniej, ale bez wyboru wariantu.
- Wszystkie okna zamknięto przyciskiem „Zamknij” bez zapisu. Tryb samolotowy był włączony ok. 21:10–21:13, potem Wi-Fi i LTE wróciły.
- Logcat procesu BioOS (136 linii): tylko wpisy systemowe (ART, ImeTracker, grafika); 0 linii AI/HTTP/OFF; 0 awarii; 0× „AIza”.

### Dieta → Szukaj: „Ostatnio używane”

- **Przy pustym polu sekcja „Ostatnio używane” pojawia się od razu.** Kolejność: SEREK WIEJSKI (Piątnica), Banan, surowy, Grzyby suszone Shii-take, Boczek wędzony surowy, Pieprz czarny mielony, Masło klarowane, „grzyby suszone” (szacunek AI !), Boczek wędzony smażony, Twaróg półtłusty — typowa wartość OFF !, HIGH PROTEIN Serek wiejski (Lidl).
- **„+”** na „Banan, surowy” → „Wybrano (1)” i „Podaj ilości (1) →”; drugie stuknięcie cofa wybór.
- **Kliknięcie wiersza** („Pieprz czarny mielony”) otwiera kartę produktu („Wybrano z wyszukiwania.”, Ilość, Posiłek). Niczego nie dodawano.
- **Po dodaniu produktu do dziennika:**
  - testowo dodałem „Jabłko” 100 g (57 kcal) jako przekąskę przez kartę produktu → „Dodaj do dziennika”;
  - po wyczyszczeniu pola **„Jabłko” było pierwsze w „Ostatnio używane”**;
  - po usunięciu wpisu z dziennika („Usuń wpis” + potwierdzenie) Jabłko zniknęło z listy, a Spożyto wróciło do „—”.

### Pozostałość testu do Twojej decyzji

- Zapis do dziennika z wyszukiwarki Diety przyjmuje produkt referencyjny do bazy (`adoptOnPick=false`, adopcja odroczona do zapisu).
  - Przed testem „Jabłko” (57 kcal, USDA) było „baza referencyjna (USDA)”; jego karta nie miała „Edytuj produkt” ani „Usuń z bazy”.
  - Po teście jest **„baza startowa (USDA)”** w Twojej bazie produktów, a karta ma „Usuń z bazy”.
- **Wpis z dziennika usunąłem, produktu „Jabłko” NIE.** Próba „Usuń z bazy” została zablokowana przez zabezpieczenie trybu automatycznego Claude Code. Produkt zostaje w bazie do Twojej decyzji (usunąć: Szukaj → „jablko” → Jabłko → „Usuń z bazy”).

## Stan telefonu na koniec (19.12, ok. 21:20)

- Build `main` `ef1a563`, BioOS na ekranie Dieta.
- Dziennik 19.12 pusty („—”).
- Tryb samolotowy wyłączony; Wi-Fi i LTE połączone.
- Pozostałość: produkt „Jabłko” (USDA) w bazie produktów; opis wyżej.
