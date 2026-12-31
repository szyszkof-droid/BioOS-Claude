package com.bioos.domain.ingredients

import com.bioos.TestLab
import java.io.File

/**
 * Plik bazy PL używany przez testy oceny (zbiory kontrolne, rozpoznawacz, spike): domyślnie `tools/out/off_pl_v2.tsv.gz`; zmienna środowiskowa `BIOOS_PL_FILE`
 * (ścieżka względem `app/`) przełącza na inny plik (np. `../tools/out/off_pl_v3.tsv.gz`) do pomiaru „przed/po” zmiany danych.
 */
object TestPlFile {
    fun file(): File = File(TestLab.current.option("BIOOS_PL_FILE")?.takeIf { it.isNotBlank() } ?: "../tools/out/off_pl_v2.tsv.gz")
}
