package com.bioos.domain.strength

/**
 * Odwołanie do ćwiczenia w UI i historii: [id] z katalogu albo null dla ćwiczenia własnego (wtedy liczy się [name]).
 * Klucz [key] jest stały i służy do ulubionych, historii progresji i porównań.
 */
data class ExerciseRef(val id: String?, val name: String) {
    val exercise: Exercise? get() = id?.let { ExerciseCatalog.get(it) }
    val key: String get() = id ?: "custom:" + NameNorm.of(name)
    val isCustom: Boolean get() = id == null

    companion object {
        fun of(exercise: Exercise) = ExerciseRef(exercise.id, exercise.namePl)

        /** Nazwa wpisana lub zapisana dawniej: dokładne dopasowanie do katalogu albo ćwiczenie własne. */
        fun fromName(name: String): ExerciseRef {
            val clean = name.trim()
            val match = ExerciseCatalog.resolve(clean)
            return if (match != null) of(match) else ExerciseRef(null, clean)
        }

        /** Ref z wiersza serii: ID ma pierwszeństwo, nazwa to tylko etykieta ćwiczeń własnych. */
        fun fromStored(id: String?, name: String): ExerciseRef {
            val ex = id?.let { ExerciseCatalog.get(it) }
            return if (ex != null) of(ex) else ExerciseRef(null, name.trim())
        }

        /** Klucz (id albo "custom:...") → ref; używane dla ulubionych zapisanych jako klucze. */
        fun fromKey(key: String): ExerciseRef =
            if (key.startsWith("custom:")) ExerciseRef(null, key.removePrefix("custom:"))
            else ExerciseCatalog.get(key)?.let { of(it) } ?: fromName(key)
    }
}
