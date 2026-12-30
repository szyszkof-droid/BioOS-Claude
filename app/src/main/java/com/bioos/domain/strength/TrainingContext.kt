package com.bioos.domain.strength

enum class SetRole(val label: String) {
    UNKNOWN("Rola nieznana"), WORK("Robocza"), WARMUP("Rozgrzewka"), BACKOFF("Back-off"),
    LIGHT("Lekki dzień"), DELOAD("Odciążenie");

    val isBase get() = this == WORK || this == UNKNOWN
    val countsForVolume get() = this != WARMUP
}

enum class ReturnState(val label: String) {
    NORMAL("Bez deklaracji"), ILLNESS("Po chorobie"), CONFIRMED("Potwierdzam powrót"), STOP("STOP");

    val reason get() = when (this) {
        NORMAL -> null
        ILLNESS -> "Po chorobie brakuje potwierdzenia powrotu. Progresja wstrzymana."
        CONFIRMED -> "Powrót potwierdzony. Najpierw sprawdź wcześniejsze obciążenie. Bez podbicia."
        STOP -> "STOP. Przerwij ćwiczenie. Propozycje i automatyczne przejście są wstrzymane."
    }
}

data class TrainingContext(
    val equipment: LoadOptions? = null,
    val readiness: ReturnState = ReturnState.NORMAL,
    val revision: Long = 0L,
    val safetyRevision: Long = 0L
)

internal fun List<SetRecord>.comparableSets(): List<SetRecord> {
    val base = filter { it.role.isBase && !it.stopped && !it.techniqueIssue }
    val latest = base.groupBy { it.exerciseKey }.mapValues { (_, rows) -> rows.maxBy { it.timestampMs }.loadIdentity }
    return base.filter { it.loadIdentity == latest[it.exerciseKey] }
}
