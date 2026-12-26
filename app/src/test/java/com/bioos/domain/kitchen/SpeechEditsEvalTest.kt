package com.bioos.domain.kitchen

import com.bioos.writeNew
import com.bioos.TestLab
import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * POMIAR ROZWOJOWY (zanieczyszczony: reguły i fraza powstały razem) poprawek/usunięć z mowy: 10 nowych fraz TTS (Windows SAPI, Paulina; `tools/edits-eval`) przepuszczonych przez rozpoznawanie (Gemini) i kod
 * (`SpeechEdits` + `SpeechEditRunner` na szkicu) oraz dwa segmenty z nagrania C01 (#7, #13; transkrypty z `wake-gate`). Cel ≥ 90%. Wynik do `build/reports/speech-edits/wynik.txt`.
 */
class SpeechEditsEvalTest {
    private val dir by lazy { TestLab.current.input("edits-eval") }

    private fun env(): Kit.Env {
        val e = Kit.Env()
        fun n(k: Double) = Nutrients100(k, 5.0, 5.0, 5.0)
        e.catalog.products += listOf(
            Kit.product(21, "Onions, raw", n = n(40.0), aliases = listOf("cebula", "cebule")),
            Kit.product(22, "Eggs, whole, raw", n = Kit.egg, piece = 50.0, aliases = listOf("jajka", "jajko")),
            Kit.product(23, "Cheese, cottage", n = n(98.0), aliases = listOf("twaróg", "twarog", "ser biały")),
            Kit.product(24, "Yogurt, plain", n = n(60.0), aliases = listOf("jogurt naturalny", "jogurt")),
            Kit.product(25, "Cheese, gouda", n = n(350.0), aliases = listOf("ser żółty", "gouda")),
            Kit.product(26, "Wheat flour", n = n(360.0), aliases = listOf("mąka", "mąka pszenna")),
            Kit.product(27, "Butter, salted", n = n(720.0), aliases = listOf("masło"))
        )
        return e
    }

    private suspend fun setup(e: Kit.Env, vararg ids: Pair<Long, Double>) { for ((id, g) in ids) { val p = e.catalog.products.first { it.id == id }; e.executor.execute(ToolCall.AddIngredient(p.name, Quantity(grams = g), productId = id)) } }

    private data class Case(val id: String, val text: String, val check: suspend (Kit.Env, SpeechEdit?, SpeechEditRunner.Outcome?) -> String?)

    @Test fun `pomiar poprawek i usuniec z mowy`() = runBlocking {
        val tf = File(dir, "transcripts.tsv"); assumeTrue("brak transkryptów", tf.exists())
        val t = tf.readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }.associate { l -> l.substringBefore('\t') to l.substringAfter('\t') }
        val c01 = TestLab.current.input("wake-gate/transcripts_gemini.tsv").readLines(Charsets.UTF_8).drop(1).associate { l -> val c = l.split('\t'); c[0] to c.getOrElse(6) { "" } }
        fun names(e: Kit.Env) = e.drafts.draft.ingredients.map { it.name }
        data class Run(val id: String, val text: String, val setup: suspend (Kit.Env) -> Unit, val verdict: suspend (Kit.Env, SpeechEdit?, SpeechEditRunner.Outcome?) -> String?)
        val runs = listOf(
            Run("E01", t["E01"]!!, { setup(it, 22L to 100.0, 9L to 250.0) }) { e, _, _ -> if (names(e).size == 2 && names(e).last().contains("2%") && e.drafts.draft.ingredients.last().grams == 250.0) null else "szkic: ${names(e)}" },
            Run("E02", t["E02"]!!, { setup(it, 21L to 150.0, 22L to 100.0) }) { e, _, _ -> if (names(e) == listOf("Onions, raw")) null else "szkic: ${names(e)}" },
            Run("E03", t["E03"]!!, { setup(it, 22L to 100.0) }) { e, edit, o -> if (edit == SpeechEdit.ReplaceLast("trzy jajka", true) && o is SpeechEditRunner.Outcome.Done && e.drafts.draft.ingredients.singleOrNull()?.let { it.productId == 1L && it.grams == 165.0 } == true) null else "edit=$edit, wynik=$o, szkic=${names(e)}" },
            Run("E04", t["E04"]!!, { setup(it, 27L to 20.0, 22L to 100.0) }) { e, _, _ -> if (names(e) == listOf("Eggs, whole, raw")) null else "szkic: ${names(e)}" },
            Run("E05", t["E05"]!!, { setup(it, 21L to 150.0, 27L to 10.0) }) { e, _, _ -> if (names(e) == listOf("Butter, salted")) null else "szkic: ${names(e)}" },
            Run("E06", t["E06"]!!, { setup(it, 22L to 100.0, 23L to 200.0) }) { e, _, _ -> if (names(e).size == 2 && names(e).last().startsWith("Yogurt") && e.drafts.draft.ingredients.last().grams == 200.0) null else "szkic: ${names(e)}" },
            Run("E07", t["E07"]!!, { setup(it, 22L to 100.0, 23L to 200.0) }) { e, _, _ -> if (names(e).size == 2 && names(e).last().contains("gouda") && e.drafts.draft.ingredients.last().grams == 200.0) null else "szkic: ${names(e)}" },
            Run("E08", t["E08"]!!, { setup(it, 23L to 200.0, 21L to 50.0) }) { e, _, _ -> if (names(e) == listOf("Onions, raw")) null else "szkic: ${names(e)}" },
            Run("E09", t["E09"]!!, { setup(it, 22L to 100.0, 8L to 250.0) }) { e, _, _ -> if (names(e).size == 2 && names(e).last().contains("3,2") && e.drafts.draft.ingredients.last().grams == 250.0) null else "szkic: ${names(e)}" },
            Run("E10", t["E10"]!!, { setup(it, 26L to 100.0, 22L to 100.0) }) { e, _, _ -> if (names(e) == listOf("Eggs, whole, raw")) null else "szkic: ${names(e)}" },
            // dwa segmenty z nagrania C01 (rozwojowo: te same, które zawiodły w pomiarze trybu ciągłego)
            Run("C01#7", c01["C01#7"]!!, { setup(it, 22L to 100.0, 8L to 250.0) }) { e, _, _ -> if (names(e).size == 2 && names(e).last().contains("2%")) null else "szkic: ${names(e)}" },
            Run("C01#13", c01["C01#13"]!!, { setup(it, 21L to 150.0, 22L to 100.0) }) { e, _, _ -> if (names(e) == listOf("Eggs, whole, raw")) null else "szkic: ${names(e)}" }
        )
        val sb = StringBuilder("POPRAWKI I USUNIĘCIA Z MOWY — POMIAR ROZWOJOWY (zanieczyszczony: reguły napisane po zobaczeniu C01#7 i #13; frazy E01–E10 nowe, TTS Paulina, STT Gemini; cel ≥ 90%)\n")
        var ok = 0; var okTts = 0
        for (r in runs) {
            val e = env(); r.setup(e)
            val edit = SpeechEdits.parse(r.text)
            val out = edit?.let { SpeechEditRunner.run(it, e.executor, com.bioos.domain.kitchen.DraftEvaluator.evaluate(e.drafts.load(), e.catalog.all().associateBy { p -> p.id }, emptyList()).lines) }
            val problem = r.verdict(e, edit, out) ?: if (edit == null) "nie rozpoznano jako poprawki" else null
            val pass = problem == null; if (pass) { ok++; if (r.id.startsWith("E")) okTts++ }
            sb.append("${r.id}: ${if (pass) "OK" else "BŁĄD"} | rozpoznano: „${r.text}” | ${edit ?: "nie jest poprawką"}" + (problem?.let { " | $it" } ?: "") + "\n")
        }
        sb.append("WYNIK: $ok z ${runs.size} (frazy TTS $okTts z 10; C01: ${ok - okTts} z 2)\n")
        val report = File(TestLab.current.reports("edits"), "wynik.txt")
        report.parentFile.mkdirs()
        report.writeNew(sb.toString(), Charsets.UTF_8)
        println(sb)
    }
}
