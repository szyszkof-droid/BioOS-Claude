package com.bioos.domain.diag

/**
 * Diagnostyczny pomiar czasów etapów (WYŁĄCZNIE nazwa etapu i czas w ms — bez tekstu, bez audio). Wyłączony, dopóki nikt nie ustawi [sink]
 * (aplikacja ustawia go tylko w buildzie debug; w testach i wydaniu to no-op).
 */
object Timing {
    @Volatile var sink: ((String) -> Unit)? = null

    fun now(): Long = System.nanoTime()
    fun ms(startNs: Long): Long = (System.nanoTime() - startNs) / 1_000_000

    fun log(flow: String, stage: String, ms: Long) { sink?.invoke("czas $flow/$stage = $ms ms") }

    inline fun <T> stage(flow: String, stage: String, block: () -> T): T {
        if (sink == null) return block()
        val t = now()
        try { return block() } finally { log(flow, stage, ms(t)) }
    }
}
