package com.bioos.domain.ingredients

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import java.io.BufferedReader
import java.io.Writer

/** Wstępnie policzone postaci nazw produktu (po lematyzacji i normalizacji): to jest najdroższa część budowy indeksu rozpoznawania (ok. 6 s na vivo X100 Ultra dla 31 tys. produktów). */
data class CachedNorms(val norms: List<List<String>>, val heads: List<Set<String>?>)

/**
 * Format pliku cache indeksu (tekst UTF-8): pierwsza linia `V<TAB><klucz wersji>`, potem po linii na produkt: `klucz<TAB>nazwy<TAB>głowy`.
 * Nazwy: wiersze normalizacji rozdzielone `|`, tokeny spacją. Głowy: dla każdej nazwy tokeny spacją albo `-` (brak reguły), rozdzielone `|`.
 * Tokeny to wyłącznie litery, cyfry, `%` i `.`, więc separatory nie kolidują. Klucz wersji obejmuje leksykon, słownik, bazy i liczby produktów — niezgodność = cache odrzucony i przebudowany.
 */
object IndexCacheFormat {
    fun key(p: ProductData): String = if (ProductSource.isReference(p.source)) "${p.source.first()}${p.id}" else "P${p.barcode ?: p.name}"

    fun write(w: Writer, version: String, data: Map<String, CachedNorms>) {
        w.write("V\t$version\n")
        for ((k, v) in data) {
            w.write(k.replace('\t', ' ').replace('\n', ' ')); w.write("\t")
            w.write(v.norms.joinToString("|") { it.joinToString(" ") }); w.write("\t")
            w.write(v.heads.joinToString("|") { h -> h?.joinToString(" ") ?: "-" }); w.write("\n")
        }
    }

    /** Zwraca dane albo null, gdy nagłówek/wersja nie pasuje albo plik jest uszkodzony (wtedy indeks jest budowany od nowa). */
    fun read(r: BufferedReader, version: String): Map<String, CachedNorms>? {
        val head = r.readLine() ?: return null
        val h = head.split('\t')
        if (h.size != 2 || h[0] != "V" || h[1] != version) return null
        val out = HashMap<String, CachedNorms>(40_000)
        while (true) {
            val line = r.readLine() ?: break
            val c = line.split('\t')
            if (c.size != 3) return null
            val norms = c[1].split('|').map { n -> n.split(' ').filter { it.isNotEmpty() } }
            val heads = c[2].split('|').map { s -> if (s == "-") null else s.split(' ').filter { it.isNotEmpty() }.toSet() }
            if (norms.size != heads.size) return null
            out[c[0]] = CachedNorms(norms, heads)
        }
        return out
    }
}
