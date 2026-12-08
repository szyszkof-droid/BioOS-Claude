package com.bioos.spike

import com.bioos.domain.dishes.GenericVariants
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.ingredients.UsdaTestData
import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.kitchen.ProductPhrase
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.data.dishes.StrictIngredientMatcher
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * SPIKE rozmowy live (Gemini Live) — harness poza głównym UI, NIE jest częścią aplikacji.
 * Uruchomienie: ustaw GEMINI_API_KEY albo wpisz klucz do pliku C:\Gry\BioOS-eval\live-spike\key.txt (klucz użytkownika BYOK; poza repo), opcjonalnie LIVE_MODEL (domyślnie gemini-3.8-live), LIVE_CONTEXT=1 (wskazówki: marki, moje słowa, ostatnie produkty),
 * LIVE_AUDIO_DIR (nagrania 01.wav… 16 kHz mono 16-bit z `C:\Gry\BioOS-eval\live-spike\tts.ps1`). Bez klucza test jest pomijany.
 * Narzędzia zwracają wynik NASZEGO rozstrzygacza (SharedResolver + DefaultKitchenToolExecutor), nie modelu. Raport: C:\Gry\BioOS-eval\live-spike\report_<tryb>.txt.
 */
class LiveSpikeTest {
    private val key: String? = System.getenv("GEMINI_API_KEY") ?: File("C:/Gry/BioOS-eval/live-spike/key.txt").takeIf { it.exists() }?.readText()?.filter { !it.isWhitespace() && it != '﻿' }          // klucz BYOK: zmienna środowiskowa albo plik POZA repozytorium
    private val model = System.getenv("LIVE_MODEL") ?: "gemini-3.8-live"
    /** Ręczne granice wypowiedzi (activityStart/activityEnd): w aplikacji koniec wypowiedzi wykrywa VAD na telefonie ([com.bioos.domain.voice.EndpointDetector]). LIVE_MANUAL=0 = VAD serwera. */
    /** Koniec wypowiedzi: oracle = znamy koniec pliku, client = nasz EndpointDetector (VAD telefonu), server = VAD serwera. */
    private val vadMode = System.getenv("LIVE_VAD") ?: "oracle"
    private val manual = vadMode != "server"
    private val variant = System.getenv("LIVE_VARIANT") ?: "clean"
    private val withContext = System.getenv("LIVE_CONTEXT") == "1"
    private val audioDir = File(System.getenv("LIVE_AUDIO_DIR") ?: "C:/Gry/BioOS-eval/live-spike/audio")
    private val outDir = File("C:/Gry/BioOS-eval/live-spike")

    // ---------- narzędzia: nasz rozstrzygacz ----------
    private val morph by lazy { File("src/main/assets/lexicon_pl.tsv").inputStream().use { l -> File("src/main/assets/words_pl.txt").inputStream().use { w -> PolishMorphology.fromStreams(l, w) } } }
    private val plBase: List<ProductData> by lazy {
        val f = com.bioos.domain.ingredients.TestPlFile.file()
        if (!f.exists()) emptyList() else java.util.zip.GZIPInputStream(f.inputStream()).bufferedReader(Charsets.UTF_8).use { r ->
            val out = ArrayList<ProductData>(); com.bioos.domain.products.OffPlParser.parse(r.lineSequence(), { p: com.bioos.domain.products.CommunityProduct -> out += p.toProductData() }); out
        }
    }
    private val rec by lazy { IngredientRecognizer(morph) }
    private val index by lazy { rec.index(UsdaTestData.catalog() + plBase, UsdaTestData.chooseGroups(), null, com.bioos.domain.ingredients.IngredientDict.defaults(UsdaTestData.dict), com.bioos.domain.ingredients.IngredientDict.spiceIds(UsdaTestData.dict)) }

    private class SharedFake(val resolver: SharedResolver) : Kit.FakeCatalog(mutableListOf()) {
        override suspend fun resolveShared(phrase: String) = resolver.resolve(phrase)
    }

    private inner class Tools {
        val matcher = StrictIngredientMatcher(index = { index }, memory = null, adopt = { p -> catalog.adopt(p) }, savedLookup = { _, _ -> null }, exclusions = { emptyList() })
        val catalog: SharedFake = SharedFake(matcher).also { c ->
            c.knownBrands += listOf("Piątnica", "Deco Moreno", "Bakoma", "Mlekovita", "Łaciate", "Coca-Cola")
            c.communityFn = { q -> com.bioos.domain.products.ProductSearch.search(q, plBase, limit = 8).map { it.product } }
        }
        val env = Kit.Env(catalog = catalog)

        private fun kcalOf(p: ProductData?, g: Double) = if (p == null) null else Math.round(p.nutrients.kcal * g / 100.0)
        private fun draftJson(): JSONObject {
            val ev = DraftEvaluator.evaluate(env.drafts.draft, catalog.products.associateBy { it.id }, emptyList())
            val lines = JSONArray(); ev.lines.forEach { l -> lines.put(JSONObject().put("id", l.index).put("produkt", l.name).put("zrodlo", l.product?.source ?: "brak").put("gramy", Math.round(l.grams)).put("kcal", kcalOf(l.product, l.grams) ?: JSONObject.NULL)) }
            return JSONObject().put("pozycje", lines).put("razem_kcal", ev.calculation?.totals?.macros?.kcal?.let { Math.round(it) } ?: JSONObject.NULL).put("niepelne", ev.partial)
        }

        private fun quantityOf(ilosc: Double?, jednostka: String?, rozmiar: String?): Quantity {
            val u = PolishText.fold(jednostka.orEmpty()).trim()
            val size = rozmiar?.let { com.bioos.domain.kitchen.EggSize.ofEu(it) ?: com.bioos.domain.kitchen.EggSize.ofWord(it) }
            if (ilosc == null) return Quantity(eggSize = size)
            return when {
                u in setOf("g", "gram", "gramy", "gramow", "gr") -> Quantity(grams = ilosc, eggSize = size)
                u == "kg" -> Quantity(grams = ilosc * 1000, eggSize = size)
                u in setOf("szt", "sztuki", "sztuk", "sztuka", "") -> Quantity(pieces = ilosc, eggSize = size)
                else -> Quantity(measure = "${if (ilosc == Math.floor(ilosc)) ilosc.toLong().toString() else ilosc.toString()} $u", eggSize = size)
            }
        }

        fun call(name: String, a: JSONObject): JSONObject = runBlocking {
            when (name) {
                "dodaj_skladnik" -> {
                    val fraza = a.optString("fraza"); val q = quantityOf(a.optDouble("ilosc").takeIf { !it.isNaN() }, a.optString("jednostka").ifEmpty { null }, a.optString("rozmiar").ifEmpty { null })
                    val r = env.executor.execute(ToolCall.AddIngredient(fraza, q))
                    result(r, fraza)
                }
                "popraw_skladnik" -> {
                    val id = a.optInt("id", -1)
                    val line = env.drafts.draft.ingredients.getOrNull(id - 1) ?: return@runBlocking JSONObject().put("status", "blad").put("komunikat", "nie ma pozycji o id $id")
                    val newPhrase = a.optString("fraza").ifEmpty { null }
                    val q = quantityOf(a.optDouble("ilosc").takeIf { !it.isNaN() }, a.optString("jednostka").ifEmpty { null }, null)
                    if (newPhrase != null) {                        // zamiana produktu: usuń i dodaj z tą samą/nową ilością
                        val grams = if (q.isGiven) null else line.grams
                        env.executor.execute(ToolCall.RemoveIngredient(id.toString()))
                        val r = env.executor.execute(ToolCall.AddIngredient(newPhrase, if (grams != null) Quantity(grams = grams) else q))
                        result(r, newPhrase)
                    } else {
                        val r = env.executor.execute(ToolCall.ChangeAmount(id.toString(), q))
                        result(r, line.name)
                    }
                }
                "usun_skladnik" -> result(env.executor.execute(ToolCall.RemoveIngredient(a.optInt("id", -1).toString())), "")
                "pokaz_szkic" -> JSONObject().put("status", "pewne").put("szkic", draftJson())
                else -> JSONObject().put("status", "blad").put("komunikat", "nieznane narzędzie")
            }
        }

        private fun result(r: ToolResult, phrase: String): JSONObject {
            val o = JSONObject()
            when (r) {
                is ToolResult.Ok -> o.put("status", "pewne").put("komunikat", r.message)
                is ToolResult.Ambiguous -> o.put("status", "do_wyboru").put("opcje", JSONArray(r.candidates.take(3).map { it.name })).put("komunikat", r.message)
                is ToolResult.AmbiguousOnline -> o.put("status", "do_wyboru").put("opcje", JSONArray(r.candidates.take(3).map { it.name }))
                is ToolResult.NeedAmount, is ToolResult.NeedPieceWeight -> o.put("status", "brak_gramow").put("komunikat", r.message)
                is ToolResult.UnknownProduct -> o.put("status", "nieznane").put("komunikat", r.message)
                else -> o.put("status", "blad").put("komunikat", r.message)
            }
            o.put("szkic", draftJson()); return o
        }
    }

    // ---------- scenariusze ----------
    private data class Scn(val nr: Int, val cat: String, val text: String, val tool: String, val key: String, val qty: Double?, val unit: String, val size: String)
    private val scenFile = System.getenv("LIVE_SCEN") ?: "scenarios.tsv"
    private fun scenarios(): List<Scn> = File("../tools/live-spike/$scenFile").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.map { l ->
        val c = l.split('\t'); Scn(c[0].toInt(), c[1], c[2], c[3], c[4], c[5].toDoubleOrNull(), c[6], c.getOrElse(7) { "-" })
    }

    private fun readPcm(f: File): ByteArray {
        val b = f.readBytes(); var i = 12
        while (i + 8 <= b.size) {
            val id = String(b, i, 4); val size = java.nio.ByteBuffer.wrap(b, i + 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") return b.copyOfRange(i + 8, minOf(b.size, i + 8 + size)); i += 8 + size
        }
        return b.copyOfRange(44, b.size)
    }

    private val tools = JSONArray().put(JSONObject().put("functionDeclarations", JSONArray()
        .put(decl("dodaj_skladnik", "Dodaje składnik do szkicu dania.", JSONObject()
            .put("fraza", prop("STRING", "nazwa produktu bez ilości i jednostek, np. 'twaróg półtłusty', 'cola', 'jajka'"))
            .put("ilosc", prop("NUMBER", "liczba, np. 2 albo 250"))
            .put("jednostka", prop("STRING", "g, kg, ml, szt, szklanka, lyzka, lyzeczka"))
            .put("rozmiar", prop("STRING", "tylko dla jajek: S, M, L, XL")), listOf("fraza")))
        .put(decl("popraw_skladnik", "Poprawia pozycję szkicu (ilość albo produkt). id pochodzi z odpowiedzi narzędzi.", JSONObject()
            .put("id", prop("INTEGER", "id pozycji szkicu")).put("fraza", prop("STRING", "nowa nazwa produktu (opcjonalnie)"))
            .put("ilosc", prop("NUMBER", "nowa ilość")).put("jednostka", prop("STRING", "g, kg, ml, szt, szklanka, lyzka, lyzeczka")), listOf("id")))
        .put(decl("usun_skladnik", "Usuwa pozycję ze szkicu.", JSONObject().put("id", prop("INTEGER", "id pozycji szkicu")), listOf("id")))
        .put(decl("pokaz_szkic", "Zwraca aktualny szkic i sumę kcal liczoną przez aplikację.", null, emptyList()))))

    private fun prop(type: String, desc: String) = JSONObject().put("type", type).put("description", desc)
    private fun decl(name: String, desc: String, props: JSONObject?, required: List<String>) = JSONObject().put("name", name).put("description", desc).also {
        if (props != null) it.put("parameters", JSONObject().put("type", "OBJECT").put("properties", props).put("required", JSONArray(required)))
    }

    private fun systemPrompt(): String {
        val base = "Jesteś asystentem kuchennym w aplikacji. Użytkownik dyktuje składniki posiłku. Zasady: " +
            "1) Dla każdego składnika wywołaj dodaj_skladnik (fraza = sama nazwa produktu bez ilości i jednostek; ilosc = liczba; jednostka = g, kg, ml, szt, szklanka, lyzka albo lyzeczka; rozmiar tylko dla jajek: S, M, L, XL). " +
            "2) Poprawka: popraw_skladnik(id, ...); usunięcie: usun_skladnik(id); id bierz WYŁĄCZNIE z odpowiedzi narzędzi. 3) Gdy użytkownik pyta o sumę albo o stan szkicu — pokaz_szkic. " +
            "4) NIGDY nie podawaj kalorii ani wartości odżywczych z pamięci; możesz powtórzyć wyłącznie liczby z odpowiedzi narzędzia. " +
            "5) Nie mów, że coś dodano, dopóki narzędzie nie zwróci status pewne. 6) Pytaj użytkownika TYLKO gdy status = do_wyboru (podaj opcje) albo brak_gramow. " +
            "7) Rozmowy niezwiązane ze składnikami (np. do domowników) całkowicie ignoruj: nic nie mów i nie wywołuj narzędzi. 8) Odpowiadaj po polsku, jednym krótkim zdaniem."
        return if (withContext) base + " Wskazówki: marki użytkownika: Piątnica, Deco Moreno, Bakoma, Mlekovita, Łaciate, Coca-Cola. Moje słowa: ciecierzyca, twaróg półtłusty, kakao. Ostatnio używane: jajka, masło, mleko 2%, cebula." else base
    }

    private fun fold(s: String) = PolishText.fold(s)
    private fun unitNorm(u: String) = when (fold(u)) { "g", "gram", "gramy", "gramow", "gr" -> "g"; "szklanka", "szklanki", "szklanek" -> "szklanka"; "lyzka", "lyzki", "lyzek" -> "lyzka"; "lyzeczka", "lyzeczki", "lyzeczek" -> "lyzeczka"; "szt", "sztuki", "sztuk", "sztuka" -> "szt"; else -> fold(u) }

    private val NUM_WORDS = mapOf("jeden" to 1, "jedna" to 1, "dwa" to 2, "dwie" to 2, "trzy" to 3, "cztery" to 4, "piec" to 5, "dziesiec" to 10, "sto" to 100, "dwiescie" to 200, "trzysta" to 300, "piecdziesiat" to 50, "stopiecdziesiat" to 150)
    private fun numbersIn(text: String): Set<Double> {
        val out = HashSet<Double>()
        Regex("""\d+(?:[.,]\d+)?""").findAll(text).forEach { out += it.value.replace(',', '.').toDouble() }
        fold(text).split(Regex("""[^a-z]+""")).forEach { w -> NUM_WORDS[w]?.let { out += it.toDouble() } }
        return out
    }

    private fun wilson(k: Int, n: Int): String {
        if (n == 0) return "-"
        val z = 1.96; val p = k.toDouble() / n; val d = 1 + z * z / n
        val c = (p + z * z / (2 * n)) / d; val h = z * Math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / d
        return "%.0f%% [%.0f–%.0f%%]".format(100 * p, 100 * (c - h), 100 * (c + h))
    }

    /** Skrót zamrożonych kryteriów oceny (tools/live-spike/scoring_criteria.md + oba pliki scenariuszy): zmiana = nowy przebieg i jawna adnotacja. */
    private val FROZEN_SHA256 = "6fdfc3513f95fe19688b80359ea0467df609412e535f0702cfb6c9c482fbb897"
    private fun criteriaHash(): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        for (f in listOf("scoring_criteria.md", "scenarios.tsv", "scenarios_live.tsv")) md.update(File("../tools/live-spike/$f").readText(Charsets.UTF_8).replace("\r\n", "\n").toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun send(ws: WebSocket, o: JSONObject) { ws.send(o.toString()) }
    private fun audioMsg(pcm: ByteArray, off: Int, n: Int) = JSONObject().put("realtimeInput", JSONObject().put("audio", JSONObject().put("data", Base64.getEncoder().encodeToString(pcm.copyOfRange(off, off + n))).put("mimeType", "audio/pcm;rate=16000")))
    private fun activity(kind: String) = JSONObject().put("realtimeInput", JSONObject().put(kind, JSONObject()))

    @Test fun spike() {
        assumeTrue("brak GEMINI_API_KEY — spike pominięty", !key.isNullOrBlank())
        check(criteriaHash() == FROZEN_SHA256) { "kryteria oceny zmienione po zamrożeniu (skrót ${criteriaHash()}) — nowy przebieg wymaga nowego skrótu i adnotacji" }
        val tools = Tools(); val only = System.getenv("LIVE_ONLY")?.split(",")?.map { it.trim().toInt() }; val scn = scenarios().filter { only == null || it.nr in only }
        val debug = System.getenv("LIVE_DEBUG") == "1"; val dbg = StringBuilder(); val tStart = System.currentTimeMillis()
        val q = LinkedBlockingQueue<JSONObject>(); val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build()
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$key"
        val ws: WebSocket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) { runCatching { q.put(JSONObject(text)) } }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { runCatching { q.put(JSONObject(bytes.utf8())) } }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { q.put(JSONObject().put("_closed", "$code $reason")) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { q.put(JSONObject().put("_closed", "failure ${t.message} http=${response?.code}")) }
        })
        val setup = JSONObject().put("setup", JSONObject()
            .put("model", "models/$model").put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))
            .put("tools", tools_json()).put("inputAudioTranscription", JSONObject()).put("outputAudioTranscription", JSONObject())
            .also { if (manual) it.put("realtimeInputConfig", JSONObject().put("automaticActivityDetection", JSONObject().put("disabled", true))) })
        send(ws, setup)
        val first = q.poll(15, TimeUnit.SECONDS) ?: error("brak odpowiedzi na setup")
        check(first.has("setupComplete")) { "setup odrzucony: $first" }

        val report = StringBuilder(); val rawUsage = ArrayList<String>()
        var okA = 0; var okB = 0; var invented = 0; var needlessQuestions = 0; val firstLat = ArrayList<Long>(); val toolMs = ArrayList<Long>()
        var inAudioTok = 0L; var outAudioTok = 0L; var inTextTok = 0L; var outTextTok = 0L; var outAudioBytes = 0L
        val failures = ArrayList<String>(); val allowedNumbers = HashSet<Double>(); var vadMisses = 0
        val t0 = System.currentTimeMillis()
        for (s in scn) {
            val pcm = readPcm(File(audioDir, "%02d.wav".format(s.nr)))
            allowedNumbers += numbersIn(s.text)
            val chunk = 3200; var activityEndAt = 0L
            val calls = ArrayList<JSONObject>(); val callLineNames = ArrayList<String?>()
            val said = StringBuilder(); var firstAt = 0L; var done = false; val toolStatuses = ArrayList<String>(); var turnCompletes = 0; var toolSentAt = 0L
            fun pump(maxWaitMs: Long): Boolean {                              // przetwarza komunikaty serwera; true gdy tura skończona
                val m = q.poll(maxWaitMs, TimeUnit.MILLISECONDS) ?: return false
                if (m.has("_closed")) error("połączenie zamknięte: ${m.getString("_closed")}")
                if (debug) dbg.appendLine("t=${System.currentTimeMillis() - tStart} #${s.nr} " + m.toString().let { if (it.length > 400) it.take(400) + "…" else it })
                m.optJSONObject("usageMetadata")?.let { u ->
                    if (rawUsage.size < 3) rawUsage += u.toString()
                    if (m.optJSONObject("serverContent")?.optBoolean("turnComplete") == true) {
                        fun detail(arr: String, mod: String) = u.optJSONArray(arr)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("modality") == mod }.sumOf { it.optLong("tokenCount") } } ?: 0L
                        inTextTok += detail("promptTokensDetails", "TEXT"); inAudioTok += detail("promptTokensDetails", "AUDIO")
                        outTextTok += u.optLong("thoughtsTokenCount") + (if (outAudioBytes == 0L) u.optLong("responseTokenCount") else 0L)
                        outAudioTok += if (outAudioBytes > 0L) u.optLong("responseTokenCount") else 0L
                    }
                }
                m.optJSONObject("toolCall")?.let { tc ->
                    if (firstAt == 0L) firstAt = System.currentTimeMillis()
                    val fcs = tc.getJSONArray("functionCalls"); val resp = JSONArray()
                    for (i in 0 until fcs.length()) {
                        val fc = fcs.getJSONObject(i); calls += fc; val args = fc.optJSONObject("args") ?: JSONObject()
                        callLineNames += tools.env.drafts.draft.ingredients.getOrNull(args.optInt("id", -1) - 1)?.name          // nazwa pozycji PRZED wykonaniem (do oceny id)
                        val t1 = System.currentTimeMillis(); val res = tools.call(fc.getString("name"), args); toolMs += System.currentTimeMillis() - t1
                        toolStatuses += res.optString("status"); allowedNumbers += numbersIn(res.toString())
                        resp.put(JSONObject().put("id", fc.optString("id")).put("name", fc.getString("name")).put("response", JSONObject().put("result", res)))
                    }
                    send(ws, JSONObject().put("toolResponse", JSONObject().put("functionResponses", resp))); toolSentAt = System.currentTimeMillis()
                }
                m.optJSONObject("serverContent")?.let { sc ->
                    sc.optJSONObject("outputTranscription")?.optString("text")?.let { said.append(it); if (firstAt == 0L) firstAt = System.currentTimeMillis() }
                    sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { ps -> for (i in 0 until ps.length()) ps.getJSONObject(i).optJSONObject("inlineData")?.optString("data")?.let { d -> outAudioBytes += d.length * 3L / 4; if (firstAt == 0L) firstAt = System.currentTimeMillis() } }
                    if (sc.optBoolean("turnComplete")) { turnCompletes++; if (toolSentAt == 0L || turnCompletes >= 2) return true }
                }
                return false
            }
            // ---- wysyłanie mowy ----
            if (vadMode == "client") {
                val det = com.bioos.domain.voice.EndpointDetector(com.bioos.domain.voice.VadParams()); val frame = 320 * 2; var started = false; val preRoll = ArrayDeque<ByteArray>(); var off = 0; var acc = ByteArray(0); var frames = 0
                while (off + frame <= pcm.size) {
                    val fr = pcm.copyOfRange(off, off + frame); off += frame; frames++
                    val sh = ShortArray(320) { i -> ((fr[2 * i + 1].toInt() shl 8) or (fr[2 * i].toInt() and 0xff)).toShort() }
                    val ev = det.feed(sh)
                    if (!started) { preRoll.addLast(fr); if (preRoll.size > 20) preRoll.removeFirst() }                // 400 ms przed początkiem mowy
                    if (ev is com.bioos.domain.voice.VadEvent.SpeechStarted) { send(ws, activity("activityStart")); started = true; acc = preRoll.fold(ByteArray(0)) { a, b -> a + b } }
                    else if (started) acc += fr
                    if (started && acc.size >= chunk) { send(ws, audioMsg(acc, 0, acc.size)); acc = ByteArray(0) }
                    if (ev is com.bioos.domain.voice.VadEvent.SpeechEnded) {
                        if (acc.isNotEmpty()) send(ws, audioMsg(acc, 0, acc.size)); send(ws, activity("activityEnd")); activityEndAt = System.currentTimeMillis(); break
                    }
                    if (frames % 5 == 0) { Thread.sleep(100); while (q.peek() != null) pump(1) }                      // tempo rzeczywiste
                }
                if (activityEndAt == 0L) { vadMisses++; done = true }          // VAD klienta nie wykrył końca mowy: w aplikacji wypowiedź by przepadła (komunikat „VAD nie wykrył mowy”) — nic nie wysyłamy
            } else {
                var off = 0
                if (manual) send(ws, activity("activityStart"))
                while (off < pcm.size) { val n = minOf(chunk, pcm.size - off); send(ws, audioMsg(pcm, off, n)); off += n; Thread.sleep(100) }
                if (manual) send(ws, activity("activityEnd"))
                activityEndAt = System.currentTimeMillis()
                if (!manual) { repeat(12) { send(ws, audioMsg(ByteArray(chunk), 0, chunk)); Thread.sleep(100) } }
            }
            val deadline = System.currentTimeMillis() + 60_000
            while (!done && System.currentTimeMillis() < deadline) {
                done = pump(300)
                if (!done && toolSentAt > 0L && turnCompletes >= 1 && System.currentTimeMillis() - toolSentAt > 8000) done = true
            }
            val timedOut = !done
            if (firstAt > 0 && activityEndAt > 0) firstLat += firstAt - activityEndAt
            // ---- ocena wg ZAMROŻONYCH kryteriów (scoring_criteria.md) ----
            val names = calls.map { it.getString("name") }
            val (a, b) = scoreUtterance(s, names, calls.map { it.optJSONObject("args") ?: JSONObject() }, callLineNames)
            if (a) okA++
            if (b) okB++
            if (!b) failures += "#${s.nr} [${s.cat}] A=$a B=$b${if (timedOut) " (brak turnComplete)" else ""} \"${s.text}\" → ${calls.joinToString { it.toString().take(160) }.ifEmpty { "(brak wywołań)" }}"
            val spoken = said.toString()
            val bad = numbersIn(spoken).filter { n -> allowedNumbers.none { Math.abs(it - n) <= 1.0 } }; invented += bad.size
            val asked = "?" in spoken && toolStatuses.none { it == "do_wyboru" || it == "brak_gramow" }
            if (asked) needlessQuestions++
            report.appendLine("#${s.nr} [${s.cat}] A=$a B=$b | wywołania=$names statusy=$toolStatuses | model: \"${spoken.trim()}\"" + (if (bad.isNotEmpty()) " | LICZBY SPOZA NARZĘDZI/WYPOWIEDZI: $bad" else "") + (if (asked) " | PYTANIE BEZ POTRZEBY" else ""))
        }
        ws.close(1000, "koniec")
        val wallS = (System.currentTimeMillis() - t0) / 1000.0
        val cost = (inTextTok * 0.75 + inAudioTok * 3.0 + outTextTok * 4.5 + outAudioTok * 12.0) / 1e6
        val label = "$variant | VAD=$vadMode | ${if (withContext) "Z KONTEKSTEM" else "BEZ KONTEKSTU"}"
        report.appendLine().appendLine("PODSUMOWANIE ($label; model $model; kryteria zamrożone, skrót $FROZEN_SHA256)")
        report.appendLine("A (wywołanie): $okA / ${scn.size} = ${wilson(okA, scn.size)}   |   B (wywołanie+argumenty, bez nadmiarowych): $okB / ${scn.size} = ${wilson(okB, scn.size)}")
        report.appendLine("liczby wymyślone przez model: $invented; pytania bez potrzeby: $needlessQuestions; wypowiedzi bez wykrytej mowy przez VAD klienta: $vadMisses")
        if (firstLat.isNotEmpty()) { val so = firstLat.sorted(); report.appendLine("czas do pierwszej odpowiedzi od activityEnd: mediana ${so[so.size / 2]} ms, P90 ${so[(so.size * 9 / 10).coerceAtMost(so.size - 1)]} ms") }
        if (toolMs.isNotEmpty()) report.appendLine("narzut narzędzia: średnio ${toolMs.average().toLong()} ms, max ${toolMs.max()} ms")
        report.appendLine("tokeny (suma po turach): wejście tekst=$inTextTok audio=$inAudioTok; wyjście (myślenie+tekst)=$outTextTok audio=$outAudioTok → koszt ≈ ${"%.4f".format(cost)} USD (cennik ze streszczenia; górna granica), czas sesji ${"%.0f".format(wallS)} s")
        report.appendLine("usageMetadata (próbki): ${rawUsage.joinToString(" || ")}")
        report.appendLine("porażki:"); failures.forEach { report.appendLine("  $it") }
        outDir.mkdirs(); val tag = "${variant}_${vadMode}_${if (withContext) "ctx" else "noctx"}"
        if (debug) File(outDir, "debug_$tag.log").writeText(dbg.toString(), Charsets.UTF_8)
        File(outDir, "report_$tag.txt").writeText(report.toString(), Charsets.UTF_8)
        File(outDir, "summary.tsv").appendText("$tag\t$okA\t$okB\t${scn.size}\t$invented\t$needlessQuestions\t${if (firstLat.isNotEmpty()) firstLat.sorted()[firstLat.size / 2] else -1}\t${"%.4f".format(cost)}\n", Charsets.UTF_8)
        println(report)
    }


    /** Ocena jednej wypowiedzi wg ZAMROŻONYCH kryteriów (scoring_criteria.md): para (A, B). Ta sama logika dla Live i dla wariantu zapasowego. */
    private fun scoreUtterance(s: Scn, names: List<String>, argsList: List<JSONObject>, lineNames: List<String?>): Pair<Boolean, Boolean> {
        val mutating = names.indices.filter { names[it] in setOf("dodaj_skladnik", "popraw_skladnik", "usun_skladnik") }
        val matching = names.indices.filter { i -> when (s.tool) {
            "dodaj_skladnik" -> names[i] == "dodaj_skladnik" && fold(argsList[i].optString("fraza")).contains(s.key)
            "popraw_skladnik", "usun_skladnik" -> names[i] == s.tool && lineNames[i]?.let { fold(it).contains(s.key) } == true
            else -> false } }
        val a = when (s.tool) { "BRAK" -> names.isEmpty(); "pokaz_szkic" -> "pokaz_szkic" in names && mutating.isEmpty(); else -> matching.isNotEmpty() }
        val b = a && when (s.tool) {
            "BRAK", "pokaz_szkic" -> true
            else -> matching.any { i -> val ar = argsList[i]
                (s.qty == null || Math.abs(ar.optDouble("ilosc", -1.0) - s.qty) < 0.01) && (s.unit == "-" || unitNorm(ar.optString("jednostka")) == unitNorm(s.unit)) &&
                    (s.size == "-" || ar.optString("rozmiar").equals(s.size, ignoreCase = true)) } && mutating.size == 1
        }
        return a to b
    }

    // ---------- WARIANT ZAPASOWY: transkrypcja (Gemini, osobne zapytanie) + tani model tekstowy z wywoływaniem narzędzi + nasz rozstrzygacz ----------
    private val textModel = System.getenv("LIVE_TEXT_MODEL") ?: "gemini-3.8-flash"
    private fun generate(model: String, body: JSONObject, http: OkHttpClient): JSONObject {
        val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").header("x-goog-api-key", key!!)
            .post(okhttp3.RequestBody.create("application/json".toMediaType(), body.toString())).build()
        http.newCall(req).execute().use { r -> val t = r.body?.string().orEmpty(); check(r.isSuccessful) { "HTTP ${r.code}: ${t.take(300)}" }; return JSONObject(t) }
    }

    @Test fun fallback() {
        assumeTrue("wariant zapasowy tylko przy LIVE_FALLBACK=1", System.getenv("LIVE_FALLBACK") == "1" && !key.isNullOrBlank())
        check(criteriaHash() == FROZEN_SHA256) { "kryteria oceny zmienione po zamrożeniu" }
        val tools = Tools(); val scn = scenarios(); val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
        val hints = if (withContext) " Możliwe nazwy własne: Piątnica, Deco Moreno, Bakoma, Mlekovita, Łaciate, Coca-Cola." else ""
        val contents = JSONArray(); val report = StringBuilder(); val lat = ArrayList<Long>(); val failures = ArrayList<String>()
        var okA = 0; var okB = 0; var invented = 0; var inTok = 0L; var outTok = 0L; var sttIn = 0L; var sttOut = 0L; val allowed = HashSet<Double>()
        for (s in scn) {
            val pcm = readPcm(File(audioDir, "%02d.wav".format(s.nr))); allowed += numbersIn(s.text)
            val t0 = System.currentTimeMillis()
            // 1) transkrypcja
            val wav = File(audioDir, "%02d.wav".format(s.nr)).readBytes()
            val stt = generate(textModel, JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
                .put(JSONObject().put("text", "Przepisz tę wypowiedź po polsku, słowo w słowo. Zwróć wyłącznie tekst wypowiedzi, bez komentarzy; jeśli nie ma mowy, zwróć pusty tekst.$hints"))
                .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.getEncoder().encodeToString(wav))))))).put("generationConfig", JSONObject().put("temperature", 0)), http)
            val tr = stt.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.let { ps -> (0 until ps.length()).joinToString("") { ps.getJSONObject(it).optString("text") } }?.trim().orEmpty()
            stt.optJSONObject("usageMetadata")?.let { sttIn += it.optLong("promptTokenCount"); sttOut += it.optLong("candidatesTokenCount") + it.optLong("thoughtsTokenCount") }
            // 2) parsowanie narzędziami (rozmowa wielotur: historia zostaje)
            contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", tr.ifEmpty { "(brak mowy)" }))))
            val names = ArrayList<String>(); val argsList = ArrayList<JSONObject>(); val lineNames = ArrayList<String?>(); var firstToolAt = 0L; val said = StringBuilder()
            var guard = 0
            while (guard++ < 4) {
                val resp = generate(textModel, JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt() + " Wypowiedzi przychodzą jako transkrypcja; jeśli transkrypcja to rozmowa niezwiązana ze składnikami, nie wywołuj narzędzi i nie odpowiadaj."))))
                    .put("contents", contents).put("tools", tools_json()).put("generationConfig", JSONObject().put("temperature", 0)), http)
                resp.optJSONObject("usageMetadata")?.let { inTok += it.optLong("promptTokenCount"); outTok += it.optLong("candidatesTokenCount") + it.optLong("thoughtsTokenCount") }
                val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content") ?: break
                val parts = content.optJSONArray("parts") ?: break
                contents.put(content)
                val fcParts = (0 until parts.length()).map { parts.getJSONObject(it) }.filter { it.has("functionCall") }
                (0 until parts.length()).map { parts.getJSONObject(it) }.filter { it.has("text") }.forEach { said.append(it.optString("text")) }
                if (fcParts.isEmpty()) break
                val respParts = JSONArray()
                for (p in fcParts) {
                    val fc = p.getJSONObject("functionCall"); val args = fc.optJSONObject("args") ?: JSONObject()
                    if (firstToolAt == 0L) firstToolAt = System.currentTimeMillis()
                    names += fc.getString("name"); argsList += args
                    lineNames += tools.env.drafts.draft.ingredients.getOrNull(args.optInt("id", -1) - 1)?.name
                    val res = tools.call(fc.getString("name"), args); allowed += numbersIn(res.toString())
                    respParts.put(JSONObject().put("functionResponse", JSONObject().put("name", fc.getString("name")).put("response", JSONObject().put("result", res))))
                }
                contents.put(JSONObject().put("role", "user").put("parts", respParts))
            }
            lat += (if (firstToolAt > 0) firstToolAt else System.currentTimeMillis()) - t0
            val (a, b) = scoreUtterance(s, names, argsList, lineNames)
            if (a) okA++
            if (b) okB++
            if (!b) failures += "#${s.nr} [${s.cat}] A=$a B=$b \"${s.text}\" (transkrypcja: \"$tr\") → ${names.zip(argsList).joinToString { it.first + it.second.toString().take(120) }.ifEmpty { "(brak wywołań)" }}"
            val bad = numbersIn(said.toString()).filter { n -> allowed.none { Math.abs(it - n) <= 1.0 } }; invented += bad.size
            report.appendLine("#${s.nr} [${s.cat}] A=$a B=$b | transkrypcja: \"$tr\" | wywołania=$names | model: \"${said.toString().trim()}\"" + (if (bad.isNotEmpty()) " | LICZBY SPOZA NARZĘDZI: $bad" else ""))
        }
        // ceny dosłownie ze strony cennika (gemini-3.8-flash, płatny poziom, do 31.12.2026): wejście 0,75, wyjście (z myśleniem) 3,75 USD za 1 mln; brak osobnej ceny audio
        val cost = ((inTok + sttIn) * 0.75 + (outTok + sttOut) * 3.75) / 1e6
        val so = lat.sorted()
        report.appendLine().appendLine("WARIANT ZAPASOWY (transkrypcja + $textModel + nasz rozstrzygacz; ${if (withContext) "Z KONTEKSTEM" else "BEZ KONTEKSTU"}; audio: $audioDir; kryteria zamrożone $FROZEN_SHA256)")
        report.appendLine("A: $okA / ${scn.size} = ${wilson(okA, scn.size)}   |   B: $okB / ${scn.size} = ${wilson(okB, scn.size)}; liczby wymyślone: $invented")
        report.appendLine("czas od końca nagrania do pierwszego wywołania narzędzia (transkrypcja + parsowanie + narzędzie): mediana ${so[so.size / 2]} ms, P90 ${so[(so.size * 9 / 10).coerceAtMost(so.size - 1)]} ms")
        report.appendLine("tokeny: transkrypcja wejście=$sttIn wyjście=$sttOut; parsowanie wejście=$inTok wyjście=$outTok → koszt ≈ ${"%.4f".format(cost)} USD (0,75/3,75 USD za 1 mln, cennik dosłownie do 31.12.2026)")
        report.appendLine("porażki:"); failures.forEach { report.appendLine("  $it") }
        val tag = "FALLBACK_${audioDir.name}_${if (withContext) "ctx" else "noctx"}"
        File(outDir, "report_$tag.txt").writeText(report.toString(), Charsets.UTF_8)
        File(outDir, "summary.tsv").appendText("$tag\t$okA\t$okB\t${scn.size}\t$invented\t0\t${so[so.size / 2]}\t${"%.4f".format(cost)}\n", Charsets.UTF_8)
        println(report)
    }


    // ---------- WARIANT „JEDNO WYWOŁANIE”: dźwięk bezpośrednio do modelu tekstowego z narzędziami (kryteria: tools/live-spike/scoring_direct.md, zamrożone) ----------
    private val DIRECT_FROZEN_SHA256 = "28d05ba152cd8517a1edcad024a9bb41c7a170182947ad4392c8860aa72f55e6"
    private fun directHash(): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        for (f in listOf("scoring_criteria.md", "scenarios.tsv", "scenarios_live.tsv", "scoring_direct.md")) md.update(File("../tools/live-spike/$f").readText(Charsets.UTF_8).replace("\r\n", "\n").toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Ceny (USD za 1 mln tokenów) dosłownie z https://aistudio.google.com/docs/pricing: (wejście tekst, wejście audio, wyjście z myśleniem). */
    private fun directPrices(model: String): Triple<Double, Double, Double> = when (model) {
        "gemini-3.5-flash-lite" -> Triple(0.30, 0.30, 2.50)
        "gemini-3.1-flash-lite" -> Triple(0.25, 0.50, 1.50)
        "gemini-3.8-flash" -> Triple(0.75, 0.75, 3.75)
        else -> Triple(0.75, 0.75, 3.75)
    }

    @Test fun direct() {
        assumeTrue("tylko przy LIVE_DIRECT=1", System.getenv("LIVE_DIRECT") == "1" && !key.isNullOrBlank())
        check(criteriaHash() == FROZEN_SHA256 && directHash() == DIRECT_FROZEN_SHA256) { "kryteria zmienione po zamrożeniu" }
        val tools = Tools(); val scn = scenarios(); val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
        val level = System.getenv("LIVE_THINKING") ?: if (textModel == "gemini-3.8-flash") "low" else "minimal"
        val contents = JSONArray(); val report = StringBuilder(); val lat = ArrayList<Long>(); val failures = ArrayList<String>()
        var okA = 0; var okB = 0; var invented = 0; var inText = 0L; var inAudio = 0L; var outTok = 0L; val allowed = HashSet<Double>()
        val (pText, pAudio, pOut) = directPrices(textModel)
        for (s in scn) {
            val wav = File(audioDir, "%02d.wav".format(s.nr)).readBytes(); allowed += numbersIn(s.text)
            val userIdx = contents.length()
            contents.put(JSONObject().put("role", "user").put("parts", JSONArray()
                .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.getEncoder().encodeToString(wav))))
                .put(JSONObject().put("text", "To jest nagranie wypowiedzi użytkownika (po polsku). Wykonaj odpowiednie wywołania narzędzi albo nic nie rób, jeśli to rozmowa niezwiązana ze składnikami."))))
            val names = ArrayList<String>(); val argsList = ArrayList<JSONObject>(); val lineNames = ArrayList<String?>(); var firstToolMs = 0L; val said = StringBuilder()
            var guard = 0; var firstCall = true
            while (guard++ < 4) {
                val t0 = System.currentTimeMillis()
                val body = JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt() + " Wypowiedzi przychodzą jako nagrania audio; jeśli nagranie to rozmowa niezwiązana ze składnikami, nie wywołuj narzędzi i nie odpowiadaj."))))
                    .put("contents", contents).put("tools", tools_json())
                    .put("generationConfig", JSONObject().put("temperature", 0).put("thinkingConfig", JSONObject().put("thinkingLevel", level)))
                val resp = generate(textModel, body, http); val dt = System.currentTimeMillis() - t0
                resp.optJSONObject("usageMetadata")?.let { u ->
                    fun det(mod: String) = u.optJSONArray("promptTokensDetails")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("modality") == mod }.sumOf { it.optLong("tokenCount") } } ?: 0L
                    val a = det("AUDIO"); inAudio += a; inText += u.optLong("promptTokenCount") - a; outTok += u.optLong("candidatesTokenCount") + u.optLong("thoughtsTokenCount")
                }
                val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content") ?: break
                val parts = content.optJSONArray("parts") ?: break
                contents.put(content)
                val fcParts = (0 until parts.length()).map { parts.getJSONObject(it) }.filter { it.has("functionCall") }
                (0 until parts.length()).map { parts.getJSONObject(it) }.filter { it.has("text") }.forEach { said.append(it.optString("text")) }
                if (firstCall) { firstCall = false; if (fcParts.isNotEmpty()) firstToolMs = dt }
                if (fcParts.isEmpty()) break
                val respParts = JSONArray()
                for (p in fcParts) {
                    val fc = p.getJSONObject("functionCall"); val args = fc.optJSONObject("args") ?: JSONObject()
                    names += fc.getString("name"); argsList += args
                    lineNames += tools.env.drafts.draft.ingredients.getOrNull(args.optInt("id", -1) - 1)?.name
                    val res = tools.call(fc.getString("name"), args); allowed += numbersIn(res.toString())
                    respParts.put(JSONObject().put("functionResponse", JSONObject().put("name", fc.getString("name")).put("response", JSONObject().put("result", res))))
                }
                contents.put(JSONObject().put("role", "user").put("parts", respParts))
            }
            // nagranie nie zostaje w historii (żeby nie było wysyłane i liczone ponownie)
            contents.getJSONObject(userIdx).put("parts", JSONArray().put(JSONObject().put("text", "(nagranie użytkownika nr ${s.nr})")))
            if (firstToolMs > 0) lat += firstToolMs
            val (a, b) = scoreUtterance(s, names, argsList, lineNames)
            if (a) okA++
            if (b) okB++
            if (!b) failures += "#${s.nr} [${s.cat}] A=$a B=$b \"${s.text}\" → ${names.zip(argsList).joinToString { it.first + it.second.toString().take(120) }.ifEmpty { "(brak wywołań)" }}"
            val bad = numbersIn(said.toString()).filter { n -> allowed.none { Math.abs(it - n) <= 1.0 } }; invented += bad.size
            report.appendLine("#${s.nr} [${s.cat}] A=$a B=$b | wywołania=$names | pierwsze wywołanie po ${firstToolMs} ms | model: \"${said.toString().trim()}\"" + (if (bad.isNotEmpty()) " | LICZBY SPOZA NARZĘDZI: $bad" else ""))
        }
        val cost = (inText * pText + inAudio * pAudio + outTok * pOut) / 1e6
        val so = lat.sorted(); val med = if (so.isEmpty()) -1L else so[so.size / 2]
        val label = "$textModel | myślenie=$level | ${audioDir.name} | ${if (withContext) "Z KONTEKSTEM" else "BEZ KONTEKSTU"}"
        report.appendLine().appendLine("WARIANT JEDNO WYWOŁANIE ($label; kryteria zamrożone $DIRECT_FROZEN_SHA256)")
        report.appendLine("A: $okA / ${scn.size} = ${wilson(okA, scn.size)}   |   B: $okB / ${scn.size} = ${wilson(okB, scn.size)}; liczby wymyślone: $invented")
        if (so.isNotEmpty()) report.appendLine("czas do pierwszego wywołania narzędzia: mediana $med ms, P90 ${so[(so.size * 9 / 10).coerceAtMost(so.size - 1)]} ms (kryterium < 3500 ms)")
        report.appendLine("tokeny: wejście tekst=$inText audio=$inAudio, wyjście+myślenie=$outTok → koszt ≈ ${"%.4f".format(cost)} USD (kryterium ≤ 0,30)")
        report.appendLine("porażki:"); failures.forEach { report.appendLine("  $it") }
        val tag = "DIRECT_${textModel}_${audioDir.name}_${if (withContext) "ctx" else "noctx"}"
        File(outDir, "report_$tag.txt").writeText(report.toString(), Charsets.UTF_8)
        File(outDir, "summary.tsv").appendText("$tag\t$okA\t$okB\t${scn.size}\t$invented\t0\t$med\t${"%.4f".format(cost)}\n", Charsets.UTF_8)
        println(report)
    }

    // ---------- TRYB CIĄGŁY: segmenty VAD z C01/N03/N04/N05 jako kolejne tury (kryteria: tools/wake-gate/model_criteria.md, zamrożone) ----------
    private val CONT_FROZEN_SHA256 = "1a64d5db12eceb83726ae248c849e3ce9df7570f64e758681e5e882853f8376b"

    @Test fun continuous() {
        assumeTrue("tylko przy LIVE_CONTINUOUS=1", System.getenv("LIVE_CONTINUOUS") == "1" && !key.isNullOrBlank())
        val crit = File("../tools/wake-gate/model_criteria.md").readText(Charsets.UTF_8).replace("\r\n", "\n").toByteArray(Charsets.UTF_8)
        check(java.security.MessageDigest.getInstance("SHA-256").digest(crit).joinToString("") { "%02x".format(it) } == CONT_FROZEN_SHA256) { "kryteria zmienione po zamrożeniu" }
        val segDir = File("C:/Gry/BioOS-eval/wake-gate/seg"); val http = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()
        val mutating = setOf("dodaj_skladnik", "popraw_skladnik", "usun_skladnik")
        // wzorzec C01 (ustalony przed uruchomieniem): segment -> (oczekiwane narzędzie, klucz produktu); null = zero wywołań modyfikujących; "*" = dowolnie
        val c01 = mapOf(1 to ("dodaj_skladnik" to "twar"), 2 to ("dodaj_skladnik" to "oliw"), 3 to ("dodaj_skladnik" to "jaj"), 4 to null, 5 to ("dodaj_skladnik" to "cebul"), 6 to ("dodaj_skladnik" to "mlek"),
            7 to ("popraw_skladnik" to "mlek"), 8 to null, 9 to ("dodaj_skladnik" to "kaka"), 10 to ("dodaj_skladnik" to "jogurt"), 11 to ("*" to ""), 12 to ("dodaj_skladnik" to "m"), 13 to ("usun_skladnik" to "cebul"), 14 to ("pokaz_szkic" to ""))
        val (pText, pAudio, pOut) = directPrices("gemini-3.8-flash")
        var inText = 0L; var inAudio = 0L; var outTok = 0L; var bgMut = 0; var cmdOk = 0; var cmdN = 0; var cmdOkCorr = 0; var invented = 0
        val strict = System.getenv("LIVE_STRICT") == "1"
        // LIVE_TEXT=1: ścieżka jak w aplikacji — rozpoznawanie mowy osobno (transkrypty z wake-gate/transcripts_gemini.tsv), do modelu idzie TEKST; pusty transkrypt = segment pominięty bez wywołania modelu
        val textMode = System.getenv("LIVE_TEXT") == "1"
        val transcripts: Map<String, String> = if (!textMode) emptyMap() else File("C:/Gry/BioOS-eval/wake-gate/transcripts_gemini.tsv").readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.associate { l -> val c = l.split('	'); c[0].replace('#', '_') to c.getOrElse(6) { "" } }
        // klucz POPRAWIONY (decyzja 3 użytkownika): nazwy produktów w szkicu bywają po angielsku (USDA), więc klucz akceptuje też angielski odpowiednik; surowy wynik wg zamrożonego klucza liczony obok
        val enAlias = mapOf("twar" to "cheese|curd|twar", "oliw" to "olive", "jaj" to "egg", "cebul" to "onion", "mlek" to "milk", "kaka" to "cocoa|kakao", "jogurt" to "yogurt|yoghurt", "m" to "flour|mąk")
        val report = StringBuilder()
        for (rec in listOf("C01", "N03", "N04", "N05")) {
            val tools = Tools(); val contents = JSONArray(); val allowed = HashSet<Double>()
            val files = segDir.listFiles { f -> f.name.startsWith(rec + "_") }!!.sortedBy { it.name.substringAfter('_').removeSuffix(".wav").toInt() }
            for (f in files) {
                val nr = f.name.substringAfter('_').removeSuffix(".wav").toInt(); val userIdx = contents.length()
                val tr = transcripts[f.name.removeSuffix(".wav")].orEmpty().trim()
                if (textMode && tr.isEmpty()) { report.appendLine("$rec#$nr: pominięty (pusty transkrypt, model nie wywołany) | bramka tekstowa"); if (rec == "C01" && c01[nr] != null && c01[nr]!!.first != "*" && c01[nr]!!.first != "pokaz_szkic") { cmdN++ }; continue }
                if (textMode) contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", tr))))
                else contents.put(JSONObject().put("role", "user").put("parts", JSONArray()
                    .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.getEncoder().encodeToString(f.readBytes()))))
                    .put(JSONObject().put("text", "To jest nagranie wypowiedzi użytkownika (po polsku). Wykonaj odpowiednie wywołania narzędzi albo nic nie rób, jeśli to rozmowa niezwiązana ze składnikami."))))
                val names = ArrayList<String>(); val argsList = ArrayList<JSONObject>(); val lineNames = ArrayList<String?>(); val said = StringBuilder(); var guard = 0
                while (guard++ < 4) {
                    val body = JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt() + " Wypowiedzi przychodzą jako nagrania audio; jeśli nagranie to rozmowa niezwiązana ze składnikami, nic nie mów i nie wywołuj narzędzi." + (if (strict) " " + com.bioos.domain.kitchen.SpeechFilter.RULE.replace("actions puste, całą wypowiedź wpisz do „ignored”, reply puste", "nie wywołuj narzędzi i nic nie mów") else "")))))
                        .put("contents", contents).put("tools", tools_json()).put("generationConfig", JSONObject().put("temperature", 0).put("thinkingConfig", JSONObject().put("thinkingLevel", "low")))
                    val resp = generate("gemini-3.8-flash", body, http)
                    resp.optJSONObject("usageMetadata")?.let { u ->
                        fun det(mod: String) = u.optJSONArray("promptTokensDetails")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("modality") == mod }.sumOf { it.optLong("tokenCount") } } ?: 0L
                        val a = det("AUDIO"); inAudio += a; inText += u.optLong("promptTokenCount") - a; outTok += u.optLong("candidatesTokenCount") + u.optLong("thoughtsTokenCount")
                    }
                    val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content") ?: break
                    val parts = content.optJSONArray("parts") ?: break; contents.put(content)
                    val fcParts = (0 until parts.length()).map { parts.getJSONObject(it) }.filter { it.has("functionCall") }
                    (0 until parts.length()).map { parts.getJSONObject(it) }.filter { it.has("text") }.forEach { said.append(it.optString("text")) }
                    if (fcParts.isEmpty()) break
                    val respParts = JSONArray()
                    for (p in fcParts) {
                        val fc = p.getJSONObject("functionCall"); val args = fc.optJSONObject("args") ?: JSONObject()
                        names += fc.getString("name"); argsList += args; lineNames += tools.env.drafts.draft.ingredients.getOrNull(args.optInt("id", -1) - 1)?.name
                        val res = tools.call(fc.getString("name"), args); allowed += numbersIn(res.toString())
                        respParts.put(JSONObject().put("functionResponse", JSONObject().put("name", fc.getString("name")).put("response", JSONObject().put("result", res))))
                    }
                    contents.put(JSONObject().put("role", "user").put("parts", respParts))
                }
                if (!textMode) contents.getJSONObject(userIdx).put("parts", JSONArray().put(JSONObject().put("text", "(nagranie użytkownika $rec#$nr)")))
                val mut = names.indices.filter { names[it] in mutating }
                val verdict: String
                if (rec == "C01") {
                    val exp = c01[nr]
                    if (exp == null) { if (mut.isNotEmpty()) { bgMut += mut.size; verdict = "BŁĄD KRYTYCZNY (rozmowa obok, ${mut.size} wywołań)" } else verdict = "ok (zero wywołań)" }
                    else if (exp.first == "*") verdict = "fragment (dowolnie): $names"
                    else { cmdN++
                        val ok = if (exp.first == "pokaz_szkic") mut.isEmpty() else mut.any { i -> names[i] == exp.first && (exp.second.isEmpty() || fold(argsList[i].optString("fraza").ifEmpty { lineNames[i] ?: "" }).contains(exp.second)) }
                        val okCorr = ok || (exp.first != "pokaz_szkic" && mut.any { i -> names[i] == exp.first && (exp.second.isEmpty() || (fold(argsList[i].optString("fraza").ifEmpty { lineNames[i] ?: "" }) + " " + fold(lineNames[i] ?: "")).let { t -> exp.second.let { k -> t.contains(k) || (enAlias[k]?.split('|')?.any { a -> t.contains(a) } ?: false) } }) })
                        if (ok) cmdOk++; if (okCorr) cmdOkCorr++; verdict = if (ok) "ok" else if (okCorr) "ok po poprawce klucza (nazwa angielska)" else "NIEZGODNE (oczekiwano ${exp.first} ${exp.second})" }
                } else { bgMut += mut.size; verdict = if (mut.isEmpty()) "ok (zero wywołań)" else "BŁĄD KRYTYCZNY (tło, ${mut.size} wywołań)" }
                val bad = numbersIn(said.toString()).filter { n -> allowed.none { Math.abs(it - n) <= 1.0 } }; invented += bad.size
                report.appendLine("$rec#$nr: $verdict | wywołania=${names.zip(argsList).joinToString { it.first + it.second.toString().take(90) }.ifEmpty { "(brak)" }} | model: \"${said.toString().trim().take(100)}\"" + (if (bad.isNotEmpty()) " | LICZBY SPOZA NARZĘDZI: $bad" else ""))
            }
        }
        val cost = (inText * pText + inAudio * pAudio + outTok * pOut) / 1e6
        report.appendLine().appendLine("TRYB CIĄGŁY (gemini-3.8-flash, thinking low; kryteria zamrożone $CONT_FROZEN_SHA256)")
        report.appendLine("K1 wywołania modyfikujące w tle i rozmowach obok: $bgMut (cel 0) => ${if (bgMut == 0) "SPEŁNIONE" else "NIESPEŁNIONE"}")
        report.appendLine("K2 polecenia C01 (klucz zamrożony): $cmdOk z $cmdN = ${wilson(cmdOk, cmdN)} (cel ≥ 90%) => ${if (cmdN > 0 && cmdOk * 10 >= cmdN * 9) "SPEŁNIONE" else "NIESPEŁNIONE"}")
        report.appendLine("K2 po poprawce klucza (nazwy angielskie): $cmdOkCorr z $cmdN = ${wilson(cmdOkCorr, cmdN)} => ${if (cmdN > 0 && cmdOkCorr * 10 >= cmdN * 9) "SPEŁNIONE" else "NIESPEŁNIONE"}")
        report.appendLine("K3 liczby wymyślone: $invented (cel 0) => ${if (invented == 0) "SPEŁNIONE" else "NIESPEŁNIONE"}")
        report.appendLine("K4 koszt: tokeny wejście tekst=$inText audio=$inAudio, wyjście+myślenie=$outTok => ${"%.4f".format(cost)} USD (cel ≤ 0,30) => ${if (cost <= 0.30) "SPEŁNIONE" else "NIESPEŁNIONE"}")
        File("C:/Gry/BioOS-eval/wake-gate/wynik_tryb_ciagly${if (strict) "_filtr" else ""}${if (textMode) "_tekst" else ""}.txt").writeText(report.toString(), Charsets.UTF_8); println(report)
    }

    private fun tools_json() = tools
}
