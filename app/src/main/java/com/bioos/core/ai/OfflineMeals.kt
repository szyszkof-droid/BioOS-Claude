package com.bioos.core.ai

/**
 * Offline zostało tylko to, co NIE zawiera liczb odżywczych: podział tekstu przepisu na kroki.
 * Katalog produktów „z pamięci”, domyślne porcje, gotowe jadłospisy i teksty z kcal/makro zostały usunięte — kalorie i makro pochodzą wyłącznie z baz produktów
 * (własne, USDA, polska baza społeczności, Open Food Facts) albo z osobnego walidowanego szacunku AI oznaczonego „!”.
 */
object OfflineMeals {
    fun splitRecipeTextIntoStepsOffline(rawRecipe: String): List<String> {
        val lines = rawRecipe.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val bulletLines = lines.filter { it.startsWith("•") || it.startsWith("-") || it.startsWith("*") || Regex("^\\d+\\s*(g|gr|ml|szklank|łyż|szt|jaj)").containsMatchIn(it.lowercase()) }
        val numberedSteps = lines.filter { Regex("^\\d+\\.").containsMatchIn(it) || it.lowercase().startsWith("krok") }

        val result = mutableListOf<String>()
        if (bulletLines.isNotEmpty()) {
            val allIng = bulletLines.joinToString(", ") { it.trimStart('•', '-', '*', ' ') }
            result.add("Przygotuj wszystkie składniki: $allIng.")
        }
        if (numberedSteps.isNotEmpty()) {
            numberedSteps.forEach { st ->
                result.add(st.replace(Regex("^\\d+\\.\\s*"), ""))
            }
        } else {
            lines.filter { it !in bulletLines && !it.lowercase().startsWith("składniki") && !it.lowercase().startsWith("przygotowanie") && !it.lowercase().startsWith("oto ") }
                .forEach { result.add(it) }
        }
        return result.ifEmpty { listOf(rawRecipe.trim()) }
    }
}
