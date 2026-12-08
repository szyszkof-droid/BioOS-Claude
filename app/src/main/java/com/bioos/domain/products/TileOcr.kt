package com.bioos.domain.products

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Prostokąt kafelka w pikselach zdjęcia (lewy górny róg + rozmiar). */
data class TileRect(val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * Drugie przejście OCR po kafelkach w powiększeniu 2× (czysta logika, bez Androida): przecinek w drobnym druku ma kilka pikseli i pierwsze przejście po całym zdjęciu bywa go gubi (53 zamiast 5,3).
 * Region tabeli wyznaczają linie z cyframi z pierwszego przejścia; region dzielimy na kafelki z zakładką, każdy kafelek jest powiększany 2× i czytany osobno ([plan]), a wyniki
 * wracają do współrzędnych zdjęcia i są oczyszczone z duplikatów z zakładek ([dedupe]). Rozbieżność z pierwszym odczytem to WYŁĄCZNIE podpowiedź ([compare]) — drugie przejście niczego nie zastępuje.
 */
object TileOcr {
    /** Maksymalny bok kafelka w pikselach ZDJĘCIA (po powiększeniu 2× ≤ 4096 px — limit rozsądnej bitmapy dla ML Kit). */
    const val MAX_TILE_PX = 1800
    /** Zakładka między kafelkami (część boku), żeby wiersz przecięty brzegiem był w całości w sąsiednim kafelku. */
    const val OVERLAP = 0.15
    /** Margines wokół obszaru tabeli (część szerokości zdjęcia). */
    const val MARGIN = 0.03
    const val MAX_TILES = 6

    private fun hasDigit(s: String) = s.any { it.isDigit() }

    /** Podział odcinka [0, len] na kafelki o boku ≤ [MAX_TILE_PX] z zakładką: pary (start, długość). */
    private fun split(start: Int, len: Int): List<Pair<Int, Int>> {
        if (len <= MAX_TILE_PX) return listOf(start to len)
        val tile = MAX_TILE_PX; val step = (tile * (1.0 - OVERLAP)).toInt().coerceAtLeast(1)
        val n = ceil((len - tile).toDouble() / step).toInt() + 1
        return (0 until n).map { i -> val s = min(start + i * step, start + len - tile); s to tile }.distinctBy { it.first }
    }

    /** Kafelki do drugiego przejścia; pusta lista = nie ma linii z cyframi (nic do sprawdzenia). Nie więcej niż [MAX_TILES] (koszt czasu). */
    fun plan(boxes: List<PosLine>, imgW: Int, imgH: Int): List<TileRect> {
        val digitLines = boxes.filter { hasDigit(it.text) }
        if (digitLines.isEmpty() || imgW <= 0 || imgH <= 0) return emptyList()
        val m = (imgW * MARGIN).toInt()
        // pionowo: zakres linii z cyframi; poziomo: WSZYSTKIE linie z tego zakresu (także nazwy wierszy bez cyfr po lewej, bez nich tabela po powiększeniu nie ma słów kluczowych)
        val vTop = digitLines.minOf { it.top }; val vBottom = digitLines.maxOf { it.bottom }
        val rowLines = boxes.filter { it.cy in vTop..vBottom }.ifEmpty { digitLines }
        val l = max(0, rowLines.minOf { it.left }.toInt() - m); val t = max(0, vTop.toInt() - m)
        val r = min(imgW, rowLines.maxOf { it.right }.toInt() + m); val b = min(imgH, vBottom.toInt() + m)
        if (r - l < 20 || b - t < 20) return emptyList()
        val tiles = split(t, b - t).flatMap { (ty, th) -> split(l, r - l).map { (tx, tw) -> TileRect(tx, ty, min(tw, r - tx).coerceAtLeast(1), min(th, b - ty).coerceAtLeast(1)) } }
        return tiles.take(MAX_TILES)
    }

    /** Usuwa duplikaty z zakładek kafelków: ta sama treść w prawie tym samym miejscu (środek w pionie bliżej niż 0,6 wysokości i nakładanie poziome > 50%). Zostaje pierwsza. */
    fun dedupe(lines: List<PosLine>): List<PosLine> {
        val kept = ArrayList<PosLine>()
        for (l in lines) {
            val key = l.text.filter { !it.isWhitespace() }.lowercase()
            val dup = kept.any { k ->
                k.text.filter { !it.isWhitespace() }.lowercase() == key && abs(k.cy - l.cy) < 0.6f * max(k.height, l.height).coerceAtLeast(1f) &&
                    (min(k.right, l.right) - max(k.left, l.left)) > 0.5f * min(k.right - k.left, l.right - l.left).coerceAtLeast(1f)
            }
            if (!dup) kept += l
        }
        return kept
    }

    /**
     * Podpowiedzi z drugiego przejścia: pole, w którym odczyt kafelkowy jest tym samym liczbą z przesuniętym przecinkiem (pierwszy odczyt ÷10 albo ÷100 — przecinek zgubiony),
     * czyli kafelek podaje MNIEJSZĄ wartość. Inne rozbieżności są ignorowane (nie mamy podstaw, by sugerować).
     */
    fun compare(primary: LabelReading, tile: LabelReading): Map<LabelField, Double> {
        val out = LinkedHashMap<LabelField, Double>()
        for ((f, v) in primary.per100) {
            val t = tile.per100[f] ?: continue
            if (t > 0.0 && t < v && listOf(10.0, 100.0).any { k -> abs(v / t - k) < k * 0.02 }) out[f] = t
        }
        return out
    }
}
