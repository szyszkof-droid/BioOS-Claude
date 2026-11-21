package com.bioos.data.kitchen

import com.bioos.domain.kitchen.AskMode

/** Ustawienie trybu dopytywania w kuchni: „na koniec” (domyślny) albo „na bieżąco”. */
interface AskModeSetting {
    fun get(): AskMode
    fun set(mode: AskMode)
}

/** Atrapa w pamięci (testy, brak ustawień). */
class MemoryAskModeSetting(private var mode: AskMode = AskMode.END) : AskModeSetting {
    override fun get() = mode
    override fun set(mode: AskMode) { this.mode = mode }
}
