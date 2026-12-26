package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData

/** Tryb dopytywania w kuchni: [END] = tylko krótkie potwierdzenie, pytania na koniec (domyślny); [NOW] = jedno krótkie pytanie po wypowiedzi, które można pominąć. */
enum class AskMode { END, NOW }

/** Status pozycji szkicu liczony przez KOD (nie model). Otwarte (wymagają rozstrzygnięcia): [NEEDS_CHOICE], [NEEDS_AMOUNT], [UNKNOWN]. */
enum class PendingStatus(val label: String) {
    RESOLVED("rozstrzygnięta"), NEEDS_CHOICE("do wyboru"), NEEDS_AMOUNT("brak gramów"), UNKNOWN("nieznana"), SKIPPED("pominięta")
}

/** Pozycja kolejki: [id] = numer linii szkicu (od 1); [kcalShare] = udział pozycji w kcal szkicu (0 gdy nieznane) — do sortowania listy przeglądu. */
data class PendingItem(val id: Int, val name: String, val status: PendingStatus, val grams: Double, val kcal: Double?, val kcalShare: Double, val options: List<ProductData>) {
    val open: Boolean get() = status == PendingStatus.NEEDS_CHOICE || status == PendingStatus.NEEDS_AMOUNT || status == PendingStatus.UNKNOWN
}

/** Stan kolejki po stronie kodu (w pamięci rozmowy): pominięte pozycje i kandydaci do wyboru (id produktów zapisanych w bazie), klucz = nazwa linii. Po restarcie pominięte wracają do otwartych (nic po cichu). */
class PendingState {
    val skipped = LinkedHashSet<String>()
    val options = HashMap<String, List<Long>>()
    /** Klucz ostatnio otwartego pytania (najnowsza pozycja do uzupełnienia). */
    var current: String? = null

    companion object { fun key(name: String) = PolishText.fold(name).trim() }
}

object PendingQueue {
    /** Kolejka z oceny szkicu. [extraOptions] = kandydaci spoza stanu (np. z kart wyboru z internetu), klucz jak [PendingState.key]. */
    fun items(ev: DraftEvaluation, state: PendingState, catalog: Map<Long, ProductData>, extraOptions: (String) -> List<ProductData> = { emptyList() }): List<PendingItem> {
        val kcalTotal = ev.lines.filter { it.known && !it.needsAmount }.sumOf { l -> l.product!!.nutrients.kcal * l.grams / 100.0 }
        return ev.lines.map { l ->
            val key = PendingState.key(l.name)
            val opts = (state.options[key].orEmpty().mapNotNull { catalog[it] } + extraOptions(key)).distinctBy { it.id to it.name }.take(3)
            val kcal = if (l.known && !l.needsAmount) l.product!!.nutrients.kcal * l.grams / 100.0 else null
            val status = when {
                l.known && !l.needsAmount -> PendingStatus.RESOLVED
                key in state.skipped -> PendingStatus.SKIPPED
                l.known -> PendingStatus.NEEDS_AMOUNT
                opts.isNotEmpty() -> PendingStatus.NEEDS_CHOICE
                else -> PendingStatus.UNKNOWN
            }
            PendingItem(l.index, l.name, status, l.grams, kcal, if (kcal != null && kcalTotal > 0) kcal / kcalTotal else 0.0, opts)
        }
    }

    fun open(items: List<PendingItem>) = items.filter { it.open }
    fun skipped(items: List<PendingItem>) = items.filter { it.status == PendingStatus.SKIPPED }

    /** Licznik do paska szkicu; pusty tekst, gdy nic nie czeka. */
    fun counter(items: List<PendingItem>): String = open(items).size.let { if (it == 0) "" else "do uzupełnienia: $it" }

    /** Opis kolejki do odpowiedzi narzędzi i do modelu (model nie zgaduje stanu): każda otwarta pozycja z numerem, statusem i opcjami. */
    fun describe(items: List<PendingItem>): String {
        val open = open(items); val skipped = skipped(items)
        if (open.isEmpty() && skipped.isEmpty()) return "KOLEJKA: pusta (nic nie czeka na rozstrzygnięcie)."
        return buildString {
            append("KOLEJKA: do uzupełnienia ${open.size}")
            if (open.isNotEmpty()) append(" — " + open.joinToString("; ") { i ->
                "${i.id}. ${i.name} [${i.status.label}]" + if (i.options.isNotEmpty()) " opcje: " + i.options.withIndex().joinToString(", ") { (n, p) -> "${n + 1}) ${p.displayName}" } else ""
            })
            if (skipped.isNotEmpty()) append(". Pominięte: ${skipped.size} — " + skipped.joinToString("; ") { "${it.id}. ${it.name}" })
            append(".")
        }
    }
}

/**
 * Odpowiedź na OTWARTE pytanie (TO pytanie, nie dowolne): „tak”, „pierwszy/drugi/trzeci” (albo cyfra), „200 gramów”, „nie to”, „potem/pomiń/zostaw”.
 * Dopasowanie tylko przy JEDNOZNACZNYM wzorcu dla typu pytania; w przeciwnym razie null = to nowy składnik, a pytanie zostaje otwarte.
 */
sealed class PendingAnswer {
    data class Pick(val index: Int) : PendingAnswer()
    data class Grams(val grams: Double) : PendingAnswer()
    data class Pieces(val count: Double) : PendingAnswer()
    object Skip : PendingAnswer()
}

object AnswerMatcher {
    private val SKIP = setOf("potem", "pomin", "pomijam", "zostaw", "zostaw to", "pozniej", "nie teraz", "nie to", "na koniec", "dalej", "skip")
    private val ORD = mapOf("pierwszy" to 1, "pierwsza" to 1, "pierwsze" to 1, "jeden" to 1, "drugi" to 2, "druga" to 2, "drugie" to 2, "dwa" to 2, "trzeci" to 3, "trzecia" to 3, "trzecie" to 3, "trzy" to 3)
    private val NUM = Regex("""^(\d+(?:[.,]\d+)?(?:/\d+)?)\s*(g|gr|(?:kilo|deka)?gram(?:a|y|ow)?|dag|dkg|kg|szt|sztuk(?:a|i|e)?)$""")
    private val YES = setOf("tak", "ten", "ok", "okej", "dobrze", "zgoda", "ten pierwszy")

    fun match(text: String, item: PendingItem): PendingAnswer? {
        val t = PolishText.fold(text).trim().trimEnd('.', '!', '?', ',').replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return null
        if (t in SKIP) return PendingAnswer.Skip
        when (item.status) {
            PendingStatus.NEEDS_CHOICE -> {
                if (item.options.isEmpty()) return null
                if (t in YES && item.options.size == 1) return PendingAnswer.Pick(0)
                val words = t.split(' ').filter { it !in setOf("ten", "ta", "to", "numer", "nr", "opcja", "opcje", "wybieram", "poprosze") }
                if (words.size == 1) {
                    ORD[words[0]]?.takeIf { it <= item.options.size }?.let { return PendingAnswer.Pick(it - 1) }
                    words[0].toIntOrNull()?.takeIf { it in 1..item.options.size }?.let { return PendingAnswer.Pick(it - 1) }
                }
                return null
            }
            PendingStatus.NEEDS_AMOUNT, PendingStatus.UNKNOWN -> {
                val answer = PolishNumberWords.normalize(IngredientDictation.normalizeFractions(t))
                val m = NUM.matchEntire(answer) ?: return null
                val q = com.bioos.domain.ingredients.QuantityGrammar.parse(answer)
                if (m.groupValues[2].startsWith("szt")) {
                    val count = q.pieces ?: q.numbers.singleOrNull() ?: return null
                    return if (count > 0 && count <= 5000) PendingAnswer.Pieces(count) else null
                }
                val g = q.grams ?: return null
                return if (g > 0 && g <= 5000) PendingAnswer.Grams(g) else null
            }
            else -> return null
        }
    }
}
