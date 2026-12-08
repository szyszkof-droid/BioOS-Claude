package com.bioos.ui.kitchen

/**
 * Zasady przewijania okna rozmowy (decyzja 101), czysta logika bez Compose: widok pokazuje „ogon czatu + początek szkicu” i NIE skacze przy zmianie busy, wyborze produktu, usunięciu ani „Cofnij”.
 * Auto-przewijanie tylko po nowej wiadomości i tylko gdy (a) użytkownik właśnie wysłał wiadomość albo (b) widok już jest w okolicy tej pozycji.
 */
object ChatScrollPolicy {
    /** Udział wysokości okna na czat (reszta: początek szkicu). */
    const val CHAT_SHARE = 0.6f

    /** Pozycja przewinięcia (px): początek szkicu leży na 60% wysokości okna, nad nim ogon czatu. */
    fun target(draftTopPx: Int, viewportPx: Int): Int = (draftTopPx - viewportPx * CHAT_SHARE).toInt().coerceAtLeast(0)

    /** Widok „podąża za czatem”: jest w okolicy pozycji docelowej (nie czyta historii na górze i nie ogląda szkicu głębiej). */
    fun following(scrollPx: Int, targetPx: Int, viewportPx: Int): Boolean =
        scrollPx in (targetPx - (viewportPx * 0.4f).toInt())..(targetPx + (viewportPx * 0.1f).toInt())

    /** Czy po nowej wiadomości przewinąć do pozycji docelowej. */
    fun shouldScrollOnNewMessage(justSent: Boolean, scrollPx: Int, draftTopPx: Int, viewportPx: Int): Boolean {
        if (draftTopPx <= 0 || viewportPx <= 0) return false
        return justSent || following(scrollPx, target(draftTopPx, viewportPx), viewportPx)
    }
}
