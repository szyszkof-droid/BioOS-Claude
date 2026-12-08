package com.bioos.domain.voice

/**
 * Jednorazowe migracje ustawień wykrywania mowy (wersje zapisane w `voice_settings`):
 *  2 (2026-11-24): detektor wersji 2 — czułość i cisza kończąca wracają do domyślnych (poprzednie wartości, np. ×4,00 i 2500 ms, kompensowały błędy starego detektora);
 *  3 (2026-11-24): domyślne źródło dźwięku = MIC (nagrania z telefonu: VOICE_COMMUNICATION zostawia cyfrowe zero poza mową i obcina cichą mowę z odległości).
 * [message] = tekst informacji w UI (null, gdy nic nie zmieniono).
 */
object VadSettingsMigration {
    const val CURRENT_VERSION = 3
    data class Result(val version: Int, val sensitivity: Double, val silenceMs: Int, val audioSource: CaptureSource, val message: String?) { val changed: Boolean get() = message != null }
    fun apply(storedVersion: Int, sensitivity: Double, silenceMs: Int, source: CaptureSource = CaptureSource.MIC): Result {
        var sens = sensitivity; var sil = silenceMs; var src = source; val notes = ArrayList<String>()
        if (storedVersion < 2) {
            if (Math.abs(sens - 1.0) > 1e-6 || sil != VadParams.DEFAULT_SILENCE_MS) notes += "czułość i cisza kończąca wróciły do domyślnych (×1,00, ${VadParams.DEFAULT_SILENCE_MS} ms), bo poprzednie wartości były dobrane pod stary detektor"
            sens = 1.0; sil = VadParams.DEFAULT_SILENCE_MS
        }
        if (storedVersion < 3) {
            if (src != CaptureSource.MIC) notes += "źródło dźwięku ustawiono na MIC (zwykły mikrofon: zachowuje szum tła i cichą mowę; ${src.name} zostaje do wyboru poniżej)"
            src = CaptureSource.MIC
        }
        val version = maxOf(storedVersion, CURRENT_VERSION)
        return Result(version, sens, sil, src, if (storedVersion >= CURRENT_VERSION || notes.isEmpty()) null else "Nowy detektor mowy: " + notes.joinToString("; ") + ". Możesz to zmienić poniżej.")
    }
}
