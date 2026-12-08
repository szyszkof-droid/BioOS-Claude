package com.bioos.domain.products

/**
 * Nazwa produktu ze STANEM zachowanym w nazwie, w postaci „jajko, pieczone” (stan na końcu po przecinku): „pieczone jajko”, „jajko pieczone” → „jajko, pieczone”.
 * Używana dla szacunku AI (frazy ze stanem, których nie ma w żadnej bazie): stan nie ginie i produkt nie wygląda na surowy. Bez stanu we frazie nazwa zostaje bez zmian.
 */
object StatedName {
    fun of(phrase: String): String {
        val t = phrase.trim()
        if (t.isEmpty() || ',' in t) return t
        val words = t.split(Regex("\\s+"))
        val state = words.filter { Qualifiers.stateIn(it).let { s -> s != null && s != CookState.RAW } }
        if (state.isEmpty() || state.size == words.size) return t
        val base = words.filter { it !in state }
        return base.joinToString(" ") + ", " + state.joinToString(" ")
    }
}
