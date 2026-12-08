package com.bioos.core.log

import android.util.Log

/**
 * Log błędów (tag "BioOS"). Zwykłe logi diagnostyczne ścieżki zapisu profilu zostały usunięte po potwierdzeniu poprawki;
 * zostają tylko błędy. Bezpieczne w testach JVM (android.util.Log tam rzuca — połykamy).
 */
object BioLog {
    const val TAG = "BioOS"

    /** Etapy diagnostyczne (logcat, tag BioOS) — bez danych osobowych i bez treści zdrowotnych. */
    fun i(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    fun e(message: String, error: Throwable? = null) {
        runCatching { if (error != null) Log.e(TAG, message, error) else Log.e(TAG, message) }
    }
}
