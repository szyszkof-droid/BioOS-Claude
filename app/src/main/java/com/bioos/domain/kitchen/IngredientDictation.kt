package com.bioos.domain.kitchen

import com.bioos.domain.ingredients.QuantityGrammar
import com.bioos.domain.products.PolishText

/** Transkrypt jednego dyktowania. Poprawka na początku dotyczy poprzedniej wypowiedzi. */
data class DictatedList(
    val ingredients: List<ToolCall.AddIngredient>,
    val previousCorrection: Quantity?,
    val unrecognized: List<String>
)

object IngredientDictation {
    private const val number = """(?:\d+(?:[.,]\d+)?(?:/\d+)?|półtorej|poltorej|pół|pol|jedn[aoą]|jeden|dwie|dwa|trzy|cztery|pięć|piec|sześć|szesc|sto|dwieście|dwiescie|trzysta)"""
    private const val unit = """(?:kilogram\p{L}*|gram\p{L}*|mililitr\p{L}*|litr\p{L}*|[łl]y[żz]ecz\p{L}*|[łl]y[żz](?:k\p{L}*|ek)|szklank\p{L}*|sztuk\p{L}*|szt|kg|dag|ml|g|l)"""
    private const val singular = """(?:[łl]y[żz]eczk[ęeaą]|[łl]y[żz]k[ęeaą]|szklank[ęeaą])"""
    private const val amount = """(?:$number\s*$unit\b|$singular\b|$number\b)"""
    private val prefix = Regex("""(?i)^($amount)\s+(.+)$""")
    private val suffix = Regex("""(?i)^(.+?)\s+($amount)$""")
    private val onlyAmount = Regex("""(?i)^$amount$""")
    private val correction = Regex("""(?i)^(?:(?:a\s+)?nie\s+jednak|jednak|poprawka)\s+($amount)$""")
    private val split = Regex("""(?i)[;\n]+|(?<!\d)[.,]|[.,](?!\d)|\s+(?:i|oraz)\s+(?=$amount\s)|\s+(?=(?:a\s+nie\s+jednak|poprawka)\b)""")
    private val intro = Regex("""(?i)^(?:dodaj[ęe]?|zjad[łl](?:em|am)|dorzu[ćc]|wlej)\s+""")
    private val nextAmount = Regex("""(?i)\s+(?=$amount\s+(?!procent\b)\p{L})""")
    private val numbers = mapOf("sto" to "100", "dwiescie" to "200", "trzysta" to "300")

    /** Wyszukiwarka dostaje poprawną pisownię, a wiadomość zachowuje oryginalny transkrypt. */
    fun lookupName(spoken: String): String = spoken
        .replace(Regex("""(?i)\bkako\b"""), "kakao")
        .replace(Regex("""(?i)\bdeko\s?morr?eno\b"""), "DecoMorreno")

    fun parse(transcript: String, allowBareNames: Boolean = false): DictatedList {
        val additions = mutableListOf<ToolCall.AddIngredient>()
        val unresolved = mutableListOf<String>()
        var previous: Quantity? = null
        var lastIndex: Int? = null
        val text = transcript.replace(Regex("""(?i)\bnie,\s*jednak\b"""), "nie jednak")
        for (fragment in text.split(split).map { it.trim() }.filter { it.isNotEmpty() }.flatMap(::separateQuantities)) {
            val part = fragment.replaceFirst(intro, "")
            val fix = correction.matchEntire(part)
            if (fix != null) {
                val qty = quantity(fix.groupValues[1])
                val index = lastIndex
                when {
                    qty == null -> unresolved += fragment
                    index != null -> additions[index] = additions[index].copy(quantity = qty)
                    additions.isEmpty() && unresolved.isEmpty() -> previous = qty
                    else -> unresolved += fragment
                }
                continue
            }
            if (PolishText.fold(part) in setOf("sol pieprz", "sol i pieprz", "sol", "pieprz")) {
                if (PolishText.fold(part).contains("sol")) additions += ToolCall.AddIngredient("sól", Quantity())
                if (PolishText.fold(part).contains("pieprz")) additions += ToolCall.AddIngredient("pieprz", Quantity())
                lastIndex = additions.lastIndex
                continue
            }
            if (onlyAmount.matches(part)) {
                unresolved += fragment
                lastIndex = null
                continue
            }
            val leading = prefix.matchEntire(part)
            val trailing = if (leading == null) suffix.matchEntire(part) else null
            val name = leading?.groupValues?.get(2) ?: trailing?.groupValues?.get(1)
            val qty = (leading?.groupValues?.get(1) ?: trailing?.groupValues?.get(2))?.let(::quantity)
            if (allowBareNames && name == null && part.any(Char::isLetter) && '?' !in part) {
                additions += ToolCall.AddIngredient(part, Quantity())
                lastIndex = additions.lastIndex
            } else if (name == null || qty == null || name.none(Char::isLetter) || name.contains('?')) {
                unresolved += fragment
                lastIndex = null
            } else {
                additions += ToolCall.AddIngredient(name.trim(), qty)
                lastIndex = additions.lastIndex
            }
        }
        return DictatedList(additions, previous, unresolved)
    }

    /** Rozpoznawanie systemowe często oddaje kilka pozycji bez przecinków. */
    private fun separateQuantities(fragment: String): List<String> {
        val result = mutableListOf<String>()
        var start = 0
        for (boundary in nextAmount.findAll(fragment)) {
            val before = fragment.substring(start, boundary.range.first).replaceFirst(intro, "")
            if (prefix.matchEntire(before) != null) {
                result += fragment.substring(start, boundary.range.first)
                start = boundary.range.last + 1
            }
        }
        result += fragment.substring(start)
        return result
    }

    private fun quantity(raw: String): Quantity? {
        val folded = PolishText.fold(raw)
        val words = folded.split(' ')
        val normalized = if (Regex(singular, RegexOption.IGNORE_CASE).matches(raw)) "1 $raw"
            else words.joinToString(" ") { numbers[it] ?: it }
        val q = QuantityGrammar.parse(normalized)
        return when {
            q.grams != null -> Quantity(grams = q.grams)
            q.ml != null -> Quantity(measure = "${fmt(q.ml)} ml")
            q.house != null -> Quantity(measure = normalized)
            q.pieces != null || q.numbers.size == 1 -> Quantity(pieces = q.pieces ?: q.numbers.single())
            else -> null
        }
    }

    private fun fmt(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
}
