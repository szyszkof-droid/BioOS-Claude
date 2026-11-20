package com.bioos.data.ingredients

import android.content.Context
import com.bioos.core.log.BioLog
import com.bioos.domain.ingredients.PolishMorphology

/** Wczytanie leksykonu fleksji z assetów (lexicon_pl.tsv + words_pl.txt; pliki .gz byłyby rozpakowane i przemianowane przez AGP). Ładowanie robi aplikacja w tle (BioOsApp.morphology), nie wątek UI. */
object MorphologyLoader {
    fun load(context: Context): PolishMorphology {
        val t0 = System.nanoTime()
        val morph = context.assets.open("lexicon_pl.tsv").use { lex -> context.assets.open("words_pl.txt").use { words -> PolishMorphology.fromStreams(lex, words) } }
        BioLog.i("Leksykon PL wczytany w ${(System.nanoTime() - t0) / 1_000_000} ms")
        return morph
    }
}
