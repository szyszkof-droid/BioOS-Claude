package com.bioos.domain.strength

import java.text.Normalizer

/**
 * Lista ćwiczeń na planszy Atlasu (3.2; czysta logika): polski katalog ze stałymi ID na górze (filtr grupy mięśniowej i wyszukiwanie po nazwie lub aliasie, bez polskich znaków i wielkości liter),
 * zamienniki z katalogu. Pełna baza (870+, nazwy angielskie) jest drugą sekcją i jej wyszukiwanie zostaje w [com.bioos.data.atlas.AtlasLogic.search].
 */
object AtlasList {
    /** „Łydki” → „lydki”: małe litery, bez znaków diakrytycznych (także ł). */
    fun fold(s: String): String = Normalizer.normalize(s.lowercase().replace('ł', 'l'), Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }

    fun catalog(group: MuscleGroup?, query: String): List<Exercise> {
        val q = fold(query.trim())
        return ExerciseCatalog.all.filter { e ->
            (group == null || e.group == group) &&
                (q.isEmpty() || fold(e.namePl).contains(q) || e.aliases.any { fold(it).contains(q) })
        }
    }

    /** Zamienniki ćwiczenia z katalogu (identyfikatory z katalogu → ćwiczenia; nieznane ID są pomijane, bez duplikatów i bez samego ćwiczenia). */
    fun alternativesOf(e: Exercise): List<Exercise> = e.alternatives.mapNotNull { ExerciseCatalog.get(it) }.filter { it.id != e.id }.distinctBy { it.id }

    fun subtitle(e: Exercise): String = "${e.group.label} · ${e.tier.label}"
}
