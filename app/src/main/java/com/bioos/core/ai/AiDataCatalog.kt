package com.bioos.core.ai

/** Jedna funkcja aplikacji, która wysyła dane do dostawcy AI: co, kiedy i czego NIE zawiera. */
data class AiDataFeature(val title: String, val trigger: String, val sent: List<String>)

/**
 * Opis danych wysyłanych do dostawców AI — jedno źródło dla ekranu „Jakie dane idą do AI”.
 * Lista pól trenera ([TRAINER_PAYLOAD_FIELDS]) jest sprawdzana testem względem prawdziwego JSON-u z [AiPayloadBuilder],
 * więc ekran nie może rozjechać się z kodem.
 */
object AiDataCatalog {

    /** Pola JSON wysyłanego do trenera AI (grupa → pola). Podgląd i zatwierdzenie przez użytkownika poprzedza każde wysłanie. */
    val TRAINER_PAYLOAD_FIELDS: Map<String, List<String>> = linkedMapOf(
        "profile" to listOf(
            "heightCm", "ageYears", "currentWeightKg", "targetWeightKg", "goal", "restingBpm", "baselineRmssdMs",
            "zone2TargetBpm", "stepsToday", "rhythmJumpsDetectedToday", "dailyTargetKcal"
        ),
        "bodyMeasurements" to listOf("date", "obwody w cm (średnie z 2 odczytów) dla zmierzonych miejsc — ostatnie 5 pomiarów"),
        "recentWeights" to listOf("date", "weightKg — ostatnie 7 wpisów"),
        "morningReadiness" to listOf("date", "rmssdMs", "restingBpm", "sleepHours", "readiness1to10 — ostatnie 7 dni"),
        "nutritionToday" to listOf("sumy dzisiaj: kcal, białko, węglowodany, tłuszcze (mikroelementy nie są wysyłane)"),
        "recentSessions" to listOf(
            "sessionId", "type", "startedAt",
            "trening siłowy: exercise, weightKg, reps, rir, restSec, peakBpm, hrr60DropBpm",
            "cardio: distanceKm, avgBpm", "pomiar spoczynkowy: lowestBpm, hrSignalGaps — ostatnie 5 sesji"
        )
    )

    val FEATURES: List<AiDataFeature> = listOf(
        AiDataFeature(
            "Trener AI (zatwierdzony podgląd danych)",
            "Dopiero po kliknięciu „Zatwierdź i wyślij”. Wcześniej widzisz i możesz edytować pełny JSON.",
            listOf("Pola z podglądu JSON (lista poniżej) oraz Twoje pytanie.")
        ),
        AiDataFeature(
            "Opis posiłku (tekst i „Dodaj głosem” w Diecie)",
            "Po dodaniu posiłku, przeliczeniu wpisu, dyktowaniu w Diecie albo synchronizacji wpisów dodanych offline (gdy jest klucz i internet).",
            listOf(
                "Tekst posiłku (wpisany lub podyktowany). Bez profilu, wagi i pomiarów.",
                "Uwaga: „Dodaj głosem” w Diecie korzysta z systemowego rozpoznawania mowy Androida (Google). W Kuchni nagranie audio jest rejestrowane lokalnie i wysyłane do transkrypcji (STT) do wybranego dostawcy (Gemini lub Groq Whisper)."
            )
        ),
        AiDataFeature(
            "Zdjęcie posiłku",
            "Po kliknięciu „Oblicz dla tej porcji”.",
            listOf("Zdjęcie zmniejszone do 1024 px (JPEG) i Twój opis porcji.")
        ),
        AiDataFeature(
            "Zdjęcie wielu produktów („Wiele z foto”)",
            "Po zrobieniu zdjęcia lub wyborze obrazu z galerii w zakładce „Wiele z foto”.",
            listOf("Zdjęcie zmniejszone do 1600 px (JPEG 88%) oraz opcjonalna wskazówka tekstowa. Bez Twojego profilu, wagi i dziennika.")
        ),
        AiDataFeature(
            "Zdjęcia etykiety produktu („Dodaj ze zdjęć”)",
            "Po wybraniu zdjęć etykiety (przód, skład, tabela wartości) i uruchomieniu analizy w Katalogu produktów.",
            listOf("Pomniejszone zdjęcia etykiety (JPEG) do odczytu nazwy, makroskładników i składu. Bez profilu, wagi i dziennika.")
        ),
        AiDataFeature(
            "Szacowanie produktu, wagi sztuki i mikroelementów",
            "Po użyciu funkcji „Oszacuj AI” dla produktu, przelicznika sztuki lub mikroelementów w Katalogu produktów.",
            listOf("Nazwa produktu, marka, wartości makro na 100 g lub skład. Bez profilu, wagi i dziennika.")
        ),
        AiDataFeature(
            "Asystent kuchenny i dyktowanie w Kuchni",
            "Gdy wyślesz wiadomość, nagrasz polecenie głosowe albo poprosisz o propozycję przepisu w Kuchni.",
            listOf(
                "Przy dyktowaniu w Kuchni: nagranie audio wysyłane do transkrypcji (STT) do wybranego dostawcy (Gemini lub Groq Whisper).",
                "Treść Twojej wiadomości (do 16 ostatnich wiadomości z bieżącej rozmowy).",
                "Przy propozycjach przepisów i pytaniach o posiłki: nazwy i kcal dzisiejszych posiłków, zapisane dania (nazwa, gramy, kcal) oraz cel dnia (kcal i białko)."
            )
        ),
        AiDataFeature(
            "Przepis (tekst, link URL, tłumaczenie), jadłospis i propozycja posiłku",
            "Po kliknięciu odpowiedniego przycisku w Diecie lub przy imporcie/tłumaczeniu przepisu.",
            listOf(
                "Wklejony przepis, pobrana treść strony przepisu z linku URL lub treść przepisu do przetłumaczenia. Bez danych osobowych.",
                "Jadłospis: cel kcal i makro, tryb wegetariański/mięsny.",
                "Propozycja posiłku: lista tego, co dziś zjedzono (opisy), oraz braki do celu (kcal, makro; bez mikroelementów)."
            )
        ),
        AiDataFeature(
            "Sterowanie głosem w trybie „Gotuj”",
            "Gdy włączysz „Głos” w trybie gotowania przepisu (po jednorazowej zgodzie) i wypowiesz polecenie.",
            listOf("Krótkie nagranie audio polecenia (np. dalej, wstecz, składniki, minutnik) wysyłane do transkrypcji (STT) do wybranego dostawcy (Gemini lub Groq Whisper). Bez przepisu, profilu, wagi i dziennika.")
        ),
        AiDataFeature(
            "Test połączenia",
            "Po kliknięciu „Testuj połączenie” w Ustawieniach.",
            listOf("Stałe zdanie testowe. Bez danych osobowych.")
        )
    )

    val NEVER_SENT: List<String> = listOf(
        "klucze API do innego dostawcy niż ten, którego dotyczą (klucz trafia tylko do własnego dostawcy, w nagłówku zapytania)",
        "lokalizacja GPS i trasy",
        "zdjęcia sylwetki",
        "surowe odstępy R-R i sesje HRV (do trenera trafiają tylko dzienne wartości z listy)",
        "imię, e-mail i inne dane konta (aplikacja nie ma konta ani własnego serwera)"
    )

    const val KEYS_LOCAL = "Klucze API są przechowywane lokalnie na tym telefonie w zaszyfrowanym magazynie (EncryptedSharedPreferences, klucz główny w Android Keystore). " +
        "Aplikacja nie wysyła ich nigdzie poza zapytania do wybranego dostawcy."

    const val PROVIDER_TERMS = "Co dostawca robi z przesłanymi danymi (przechowywanie, czas retencji, używanie do ulepszania modeli) zależy od dostawcy i planu " +
        "(np. darmowego lub płatnego) i może się zmieniać. Aplikacja tego nie sprawdza i niczego w imieniu dostawców nie obiecuje — " +
        "przeczytaj warunki i politykę prywatności wybranego dostawcy, zanim wpiszesz klucz i wyślesz dane o zdrowiu."

    const val BACKUP_NOTE = "Zapasowy klucz Groq: gdy główny dostawca zawiedzie (błąd, limit), TO SAMO zapytanie z tymi samymi danymi zostanie wysłane do Groq."

    const val OFFLINE_NOTE = "Bez klucza lub bez internetu nic nie jest wysyłane — aplikacja używa wtedy szacunków offline (oznaczonych jako do potwierdzenia)."
}
