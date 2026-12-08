package com.bioos.domain.kitchen

/** Jednozdaniowe podsumowanie dodanych składników: „Dodano 4 składniki (2 z bazy, 1 z internetu, 1 szacunek AI !)”. Liczy kod z pochodzenia wyników narzędzi. */
object AddSummary {
    fun of(origins: List<AddOrigin>): String? {
        if (origins.isEmpty()) return null
        val n = origins.size
        val noun = when { n == 1 -> "składnik"; n % 10 in 2..4 && n % 100 !in 12..14 -> "składniki"; else -> "składników" }
        val parts = buildList {
            origins.count { it == AddOrigin.LOCAL }.takeIf { it > 0 }?.let { add("$it z bazy") }
            origins.count { it == AddOrigin.COMMUNITY }.takeIf { it > 0 }?.let { add("$it z bazy społeczności PL") }
            origins.count { it == AddOrigin.WEB }.takeIf { it > 0 }?.let { add("$it z internetu") }
            origins.count { it == AddOrigin.AI_ESTIMATE }.takeIf { it > 0 }?.let { add("$it szacunek AI !") }
        }
        return "Dodano $n $noun (${parts.joinToString(", ")})" + if (origins.any { it != AddOrigin.LOCAL }) " — do sprawdzenia." else "."
    }
}
