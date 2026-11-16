package com.bioos.core.log

import android.util.Log

/**
 * TYMCZASOWE logowanie diagnostyczne ścieżki zapisu profilu (tag "BioOS"). Do usunięcia po potwierdzeniu poprawki.
 * Loguje tylko liczby i nazwy enumów — bez wolnego tekstu (kontuzje, alergie).
 * [sink] można podmienić w testach JVM (tam android.util.Log nie działa).
 */
object BioLog {
    const val TAG = "BioOS"

    @Volatile
    var sink: (String) -> Unit = { msg -> runCatching { Log.d(TAG, msg) } }

    fun d(message: String) = sink(message)
}
