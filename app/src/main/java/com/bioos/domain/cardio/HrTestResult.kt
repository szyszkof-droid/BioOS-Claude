package com.bioos.domain.cardio

import java.time.LocalDate

enum class HrTestProtocol(val label: String) {
    RAMP("Test schodkowy"), CPET("Badanie CPET"), INTERVAL("Finisz interwałowy")
}

data class HrTestResult(val peak: Int, val protocol: HrTestProtocol, val date: LocalDate, val fromStrap: Boolean)
