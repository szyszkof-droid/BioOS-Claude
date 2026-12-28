package com.bioos.data.dishes

import com.bioos.domain.dishes.BoundedRead
import com.bioos.domain.dishes.FetchResult
import com.bioos.domain.dishes.JsonLdRecipe
import com.bioos.domain.dishes.LinkCheck
import com.bioos.domain.dishes.LinkPolicy
import com.bioos.domain.dishes.PageLimits
import com.bioos.domain.dishes.PageText
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.dishes.RecipeLang
import com.bioos.domain.dishes.RecipeLanguage
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.dishes.IngredientLine
import com.bioos.domain.dishes.StructuredRecipe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Pobieranie jednej strony na polecenie użytkownika. Atrapa w testach — bez sieci. */
fun interface PageFetcher { suspend fun fetch(url: String): FetchResult }

/**
 * Tylko https (także po przekierowaniach: https→http jest odrzucane), limity czasu i rozmiaru (~2 MB), identyfikujący User-Agent, jedna strona — bez crawlowania i bez logowania.
 */
class HttpPageFetcher(base: OkHttpClient = OkHttpClient()) : PageFetcher {
    companion object { const val USER_AGENT = "BioOS-Android/1.0 (personal recipe import on user request; com.bioos.platform)" }

    private val client = base.newBuilder()
        .connectTimeout(PageLimits.CONNECT_TIMEOUT_S, TimeUnit.SECONDS).readTimeout(PageLimits.READ_TIMEOUT_S, TimeUnit.SECONDS).callTimeout(PageLimits.CALL_TIMEOUT_S, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(false)   // https → http NIE jest podążane
        .build()

    override suspend fun fetch(url: String): FetchResult = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) return@withContext FetchResult.Failed("Pobieram tylko strony https://.")
        try {
            val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept", "text/html,application/xhtml+xml").build()
            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                if (resp.isRedirect) return@use FetchResult.Failed("Strona przekierowuje na adres bez szyfrowania (http://) — nie pobieram. Wklej tekst przepisu.")
                when (resp.code) {
                    in 200..299 -> Unit
                    401, 403 -> return@use FetchResult.Failed(LinkPolicy.LOGIN_MESSAGE)
                    404, 410 -> return@use FetchResult.Failed("Nie znaleziono strony (HTTP ${resp.code}). Sprawdź adres.")
                    429 -> return@use FetchResult.Failed("Serwis odmówił z powodu limitu zapytań (HTTP 429). Spróbuj za chwilę.")
                    else -> return@use FetchResult.Failed("Nie udało się pobrać strony (HTTP ${resp.code}).")
                }
                if (LinkPolicy.looksLikeLogin(finalUrl)) return@use FetchResult.Failed(LinkPolicy.LOGIN_MESSAGE)
                val body = resp.body ?: return@use FetchResult.Failed("Serwer zwrócił pustą odpowiedź.")
                val type = body.contentType()
                if (type != null && type.type != "text" && type.subtype != "xhtml+xml") return@use FetchResult.Failed("To nie jest strona internetowa (${type}). Wklej tekst przepisu.")
                if (body.contentLength() > PageLimits.MAX_BYTES) return@use FetchResult.Failed("Strona jest zbyt duża (limit ok. 2 MB).")
                val bytes = BoundedRead.read(body.byteStream()) ?: return@use FetchResult.Failed("Strona jest zbyt duża (limit ok. 2 MB).")
                FetchResult.Ok(BoundedRead.decode(bytes, type?.charset()?.name()), finalUrl)
            }
        } catch (e: java.net.UnknownHostException) {
            FetchResult.Failed("Brak połączenia z internetem albo nie znaleziono serwera. Sprawdź sieć i adres.")
        } catch (e: java.net.SocketTimeoutException) {
            FetchResult.Failed("Serwer nie odpowiedział na czas. Spróbuj ponownie.")
        } catch (e: javax.net.ssl.SSLException) {
            FetchResult.Failed("Nie udało się nawiązać bezpiecznego połączenia (https) z tą stroną.")
        } catch (e: IOException) {
            FetchResult.Failed("Nie udało się pobrać strony (${e.message ?: "błąd sieci"}).")
        } catch (e: IllegalArgumentException) {
            FetchResult.Failed("Nieprawidłowy adres strony.")
        }
    }
}

sealed class LinkImportResult {
    /** Podgląd do poprawy (nic nie zapisano). */
    data class Draft(val draft: RecipeDraft) : LinkImportResult()
    /** Potrzebne AI (brak znaczników przepisu albo tekst obcojęzyczny): [text] pójdzie do dostawcy AI dopiero po potwierdzeniu użytkownika. */
    data class NeedsAi(val text: String, val url: String, val reason: String, val original: RecipeDraft? = null) : LinkImportResult()
    data class Failed(val message: String) : LinkImportResult()
}

/**
 * Import przepisu z linku: pobranie (na polecenie) → znaczniki JSON-LD schema.org Recipe (kod, bez AI; linie składników przez ten sam parser ilości co wklejony tekst) →
 * awaryjnie tekst strony do uporządkowania przez AI (po potwierdzeniu). Wynik to tylko podgląd; zapis robi użytkownik w formularzu.
 */
class RecipeLinkService(private val fetcher: PageFetcher, private val importService: RecipeImportService) {
    companion object {
        const val VIA_JSONLD = "Dane ze znaczników przepisu na stronie (bez AI)."
        const val VIA_AI = "Tekst strony uporządkowany przez AI (strona nie ma danych przepisu)."
        const val NO_RECIPE = "Na tej stronie nie ma przepisu. Wklej tekst przepisu ręcznie."
        const val MIN_PAGE_TEXT = 300
    }

    suspend fun fetchAndParse(input: String): LinkImportResult {
        val url = when (val c = LinkPolicy.check(input)) { is LinkCheck.Ok -> c.url; is LinkCheck.Rejected -> return LinkImportResult.Failed(c.message) }
        val page = when (val f = fetcher.fetch(url)) { is FetchResult.Ok -> f; is FetchResult.Failed -> return LinkImportResult.Failed(f.message) }
        val sr = JsonLdRecipe.find(page.html)
        if (sr != null) return fromStructured(sr, url)
        val text = PageText.extract(page.html)
        if (text.length < MIN_PAGE_TEXT) return LinkImportResult.Failed(NO_RECIPE)
        return LinkImportResult.NeedsAi(text, url, "Strona nie ma danych przepisu (schema.org). Mogę wysłać jej tekst do dostawcy AI, żeby uporządkował składniki i kroki.")
    }

    private suspend fun fromStructured(sr: StructuredRecipe, url: String): LinkImportResult {
        val joined = sr.name + "\n" + sr.ingredients.joinToString("\n") + "\n" + sr.steps.joinToString("\n")
        val language = RecipeLanguage.detect(joined)
        if (language != RecipeLang.PL) {
            // przepis obcojęzyczny: tłumaczenie robi AI tym samym potokiem co wklejony tekst (z kontrolą liczb i przeliczaniem jednostek w kodzie) — po potwierdzeniu
            val text = buildString {
                appendLine(sr.name); appendLine("Ingredients:"); sr.ingredients.forEach { appendLine("- $it") }
                appendLine("Instructions:"); sr.steps.forEachIndexed { i, s -> appendLine("${i + 1}. $s") }
                sr.portions?.let { appendLine("Servings: $it") }; sr.minutes?.let { appendLine("Total time: $it minutes") }
            }
            // Nie tłumacz, nie wywołuj dopasowania sieciowego ani nie adoptuj kart bez decyzji użytkownika.
            val ingredients = com.bioos.domain.dishes.RecipeSections.structured(sr.ingredients)
            val original = ParsedRecipe(sr.name, sr.portions, sr.minutes, ingredients, sr.steps, emptyList(),
                source = url, language = language, originalText = text, originalSteps = sr.steps)
            val rows = ingredients.map { item ->
                MatchedLine(item.name, item.grams, null, LineStatus.UNCONFIRMED, "Wybierz produkt i sprawdź jednostkę.",
                    optional = item.optional, source = item.sourceFragment ?: item.text, role = item.role, measure = item.text,
                    phrase = item.name, qty = item.qty)
            }
            return LinkImportResult.NeedsAi(text, url,
                "Przepis jest w innym języku. Możesz zachować oryginał. Tłumaczenie wyśle tekst do dostawcy AI.",
                RecipeDraft(original, rows, "$VIA_JSONLD Język oryginalny. Sprawdź składniki i ilości."))
        }
        val ingredients = com.bioos.domain.dishes.RecipeSections.structured(sr.ingredients)
        val recipe = ParsedRecipe(sr.name, sr.portions, sr.minutes, ingredients, sr.steps, emptyList(), source = url)
        return LinkImportResult.Draft(importService.draftFrom(recipe, VIA_JSONLD))
    }

    /** Po potwierdzeniu użytkownika: tekst idzie do AI (porządkowanie i ewentualne tłumaczenie), źródło = adres strony. */
    suspend fun confirmAi(needs: LinkImportResult.NeedsAi): LinkImportResult =
        when (val r = importService.structure(needs.text, sourceUrl = needs.url, via = VIA_AI)) {
            is RecipeImportResult.Draft -> LinkImportResult.Draft(r.draft)
            is RecipeImportResult.Failed -> LinkImportResult.Failed(r.message)
        }
}
