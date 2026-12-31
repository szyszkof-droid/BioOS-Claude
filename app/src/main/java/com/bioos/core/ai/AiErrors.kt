package com.bioos.core.ai

import com.bioos.core.config.AiProvider
import java.io.IOException

/** Odpowiedź HTTP z kodem błędu od dostawcy AI ([body] to surowa treść — pokazywana tylko pod „Szczegóły”). */
class AiHttpException(val code: Int, val body: String) : Exception("HTTP $code: $body")

/** Próba wysłania zapytania tekstowego do modelu głosowego (Live/Realtime) — blokowana w kodzie, bez wywołania sieci. */
class AiVoiceModelException(val model: String) : Exception(
    "Model „$model” wygląda na model głosowy (live/realtime/audio) i działa tylko w trybie głosowym — nie wysyłam do niego zapytań tekstowych."
)

/** Błąd już sklasyfikowany tam, gdzie znano dostawcę i model (żeby komunikat wymieniał właściwy model). */
class AiClassifiedException(val error: AiError) : Exception(error.message)

/** Model nie odpowiedział w limicie czasu (zawieszone połączenie / bardzo wolna odpowiedź): zamiast wiecznego oczekiwania użytkownik dostaje komunikat i przycisk „Ponów”. */
class AiTimeoutException(val limitMs: Long) : java.io.IOException("Model nie odpowiada (limit ${limitMs / 1000} s).")

enum class AiErrorKind{ MODEL_TYPE, BAD_REQUEST, KEY, FORBIDDEN, MODEL_UNAVAILABLE, LIMIT, SERVER, NETWORK, CONFIG, OTHER }

/**
 * Błąd w postaci zrozumiałej dla użytkownika. [message] jest po polsku i bez surowego JSON-a; [details] to surowy błąd (pod „Szczegóły”).
 * [needsSettings]: naprawa jest w Ustawieniach (klucz/model), więc ponawianie nic nie da.
 */
data class AiError(val kind: AiErrorKind, val message: String, val details: String) {
    val needsSettings: Boolean get() = kind in setOf(AiErrorKind.MODEL_TYPE, AiErrorKind.KEY, AiErrorKind.MODEL_UNAVAILABLE, AiErrorKind.CONFIG, AiErrorKind.FORBIDDEN)
    val retryable: Boolean get() = kind in setOf(AiErrorKind.LIMIT, AiErrorKind.SERVER, AiErrorKind.NETWORK, AiErrorKind.OTHER)
}

object AiErrorClassifier {
    private val voiceHints = listOf("websocket", "bidigeneratecontent", "bidi", "realtime", "live api", "only supported in the live", "audio")

    fun classify(t: Throwable, provider: AiProvider? = null, model: String = ""): AiError {
        val who = provider?.displayName ?: "Dostawca AI"
        val modelTxt = if (model.isBlank()) "wybrany model" else "model „$model”"
        return when (t) {
            is AiClassifiedException -> t.error
            is AiVoiceModelException -> AiError(AiErrorKind.MODEL_TYPE, t.message.orEmpty(), t.message.orEmpty())
            is com.bioos.domain.kitchen.AiConfigException -> AiError(AiErrorKind.CONFIG, t.message.orEmpty(), t.message.orEmpty())
            is AiHttpException -> fromHttp(t, who, modelTxt, model)
            is AiTimeoutException -> AiError(AiErrorKind.NETWORK, "Model nie odpowiada. Spróbuj ponownie.", "Limit czasu ${t.limitMs / 1000} s minął bez odpowiedzi")
            is IOException -> AiError(
                AiErrorKind.NETWORK,
                "Brak połączenia z ${if (provider == null) "usługą AI" else who} (sieć, timeout albo brak internetu). Sprawdź połączenie i spróbuj ponownie.",
                "${t::class.simpleName}: ${t.message.orEmpty()}"
            )
            else -> {
                val m = t.message.orEmpty()
                // błędy z naszej warstwy (np. „Nie wpisano nazwy modelu…”) są już po polsku
                AiError(AiErrorKind.OTHER, m.ifBlank { "Nieoczekiwany błąd (${t::class.simpleName})." }, "${t::class.simpleName}: $m")
            }
        }
    }

    private fun fromHttp(e: AiHttpException, who: String, modelTxt: String, model: String): AiError {
        val body = e.body
        val low = body.lowercase()
        val details = "HTTP ${e.code}: $body"
        return when {
            e.code == 400 && voiceHints.any { it in low } -> AiError(
                AiErrorKind.MODEL_TYPE,
                "Ten model ($modelTxt) nie obsługuje zwykłego czatu tekstowego — to model głosowy (Live/Realtime). " +
                    "Wybierz model tekstowy z listy „Modele tekstowe” w Ustawieniach (możesz pobrać listę z konta).",
                details
            )
            e.code == 400 && ("api key" in low || "api_key" in low) && ("invalid" in low || "not valid" in low) -> keyError(who, details)
            e.code == 400 -> AiError(
                AiErrorKind.BAD_REQUEST,
                "$who odrzucił zapytanie (400). Najczęściej to model nieprzeznaczony do czatu tekstowego albo nieobsługiwany parametr. " +
                    "Spróbuj innego modelu tekstowego (Ustawienia → Pobierz listę modeli z konta).",
                details
            )
            e.code == 401 -> keyError(who, details)
            e.code == 403 -> AiError(
                AiErrorKind.FORBIDDEN,
                "$who odmówił dostępu (403): klucz nie ma uprawnień do tego modelu/usługi albo funkcja jest niedostępna w Twoim regionie lub koncie.",
                details
            )
            e.code == 404 -> AiError(
                AiErrorKind.MODEL_UNAVAILABLE,
                "Nie znaleziono ${if (model.isBlank()) "modelu" else "modelu „$model”"} na koncie $who (404) — nazwa jest błędna, model wycofany albo niedostępny dla tego klucza. " +
                    "Pobierz listę modeli z konta i wybierz z niej.",
                details
            )
            e.code == 429 -> AiError(
                AiErrorKind.LIMIT,
                "$who: limit zapytań albo brak środków na koncie (429). Odczekaj chwilę lub sprawdź limity i saldo u dostawcy.",
                details
            )
            e.code in 500..599 -> AiError(
                AiErrorKind.SERVER, "Usługa $who ma chwilową awarię (${e.code}). To nie wina klucza ani modelu — spróbuj ponownie za chwilę.", details
            )
            else -> AiError(AiErrorKind.OTHER, "$who zwrócił nieoczekiwany błąd (HTTP ${e.code}). Szczegóły poniżej.", details)
        }
    }

    private fun keyError(who: String, details: String) = AiError(
        AiErrorKind.KEY,
        "Klucz API jest błędny albo należy do innego dostawcy niż $who (401). Wklej klucz jeszcze raz, bez spacji i znaków nowej linii.",
        details
    )
}

/** Rozpoznawanie modeli głosowych po nazwie (live / realtime / audio) — wzorce, nie lista modeli. */
object VoiceModels {
    private val voiceTokens = setOf("live", "realtime", "audio")

    fun looksVoice(name: String): Boolean =
        name.lowercase().split(Regex("[^a-z0-9]+")).any { it in voiceTokens }

    /** Dzieli listę na (tekstowe, głosowe) zachowując kolejność. */
    fun split(names: List<String>): Pair<List<String>, List<String>> = names.partition { !looksVoice(it) }
}

/** Czyszczenie klucza i wykrywanie, że klucz wygląda na innego dostawcę (tylko ostrzeżenie, nigdy blokada zapisu). */
object ApiKeyCheck {
    /** Usuwa spacje, tabulatory, znaki nowej linii i znaki zerowej szerokości (często wklejane razem z kluczem). */
    fun clean(raw: String): String = raw.filterNot { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' || it == '\u00A0' }

    fun guessProvider(key: String): AiProvider? {
        val k = clean(key)
        return when {
            k.startsWith("gsk_") -> AiProvider.GROQ
            k.startsWith("AIza") -> AiProvider.GEMINI
            k.startsWith("sk-") -> AiProvider.OPENAI
            else -> null
        }
    }

    /** Komunikat ostrzeżenia albo null. [raw] to wartość z pola (przed czyszczeniem). */
    fun warning(selected: AiProvider, raw: String): String? {
        if (raw.isBlank()) return null
        val warnings = mutableListOf<String>()
        if (clean(raw) != raw) warnings += "W kluczu były spacje lub znaki nowej linii — przy zapisie i teście zostaną usunięte."
        val guessed = guessProvider(raw)
        if (guessed != null && guessed != selected) warnings += "Ten klucz wygląda na klucz dostawcy ${guessed.displayName}, a wpisujesz go dla ${selected.displayName}."
        return warnings.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}

/** Wynik „Testuj połączenie” — jasno: działa / klucz / model / limit (+ sieć, inne). */
data class TestReport(val ok: Boolean, val label: String, val message: String, val details: String = "")

object ConnectionTest {
    fun ok(provider: AiProvider, model: String, ms: Long, reply: String) =
        TestReport(true, "Działa", "Działa: ${provider.displayName} / $model odpowiedział w $ms ms (${reply.trim().take(80)}).")

    fun fromError(e: AiError): TestReport {
        val label = when (e.kind) {
            AiErrorKind.KEY -> "Problem z kluczem"
            AiErrorKind.MODEL_TYPE, AiErrorKind.MODEL_UNAVAILABLE, AiErrorKind.BAD_REQUEST -> "Problem z modelem"
            AiErrorKind.LIMIT -> "Limit lub brak środków"
            AiErrorKind.FORBIDDEN -> "Brak uprawnień"
            AiErrorKind.NETWORK -> "Brak sieci"
            AiErrorKind.SERVER -> "Awaria dostawcy"
            AiErrorKind.CONFIG -> "Brak ustawień"
            AiErrorKind.OTHER -> "Błąd"
        }
        return TestReport(false, label, "$label: ${e.message}", e.details)
    }
}

/** Odpowiedź modelu ucięta przez limit długości ([reason] np. MAX_TOKENS / length) — [partial] to to, co zdążył zwrócić. Nie akceptujemy jej po cichu. */
class AiTruncatedException(val partial: String, val reason: String) : Exception("Odpowiedź ucięta ($reason) po ${partial.length} znakach")
