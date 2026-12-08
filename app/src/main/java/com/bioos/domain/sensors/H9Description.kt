package com.bioos.domain.sensors

/** Opis dostępności ikony Polar H9 na pasku górnym: stan i akcja po stuknięciu (czytnik ekranu), bez samego „Polar H9”. */
object H9Description {
    fun of(disconnected: Boolean, hrLabel: String): String =
        if (disconnected) "Polar H9: rozłączony. Stuknij, aby połączyć z paskiem." else "Polar H9: połączony, tętno $hrLabel. Stuknij, aby rozłączyć."
}
