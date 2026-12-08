package com.bioos.reminder

import android.content.Intent

/** Trasa przekazana w intencie powiadomienia (np. `today:checkin`): odczyt JEDNORAZOWY — dodatek jest usuwany, żeby obrót ekranu ani powrót do aktywności nie otwierały trasy ponownie. */
object RouteIntent {
    fun consume(intent: Intent?): String? {
        val id = intent?.getStringExtra(MorningReminder.EXTRA_ROUTE)?.takeIf { it.isNotBlank() } ?: return null
        intent.removeExtra(MorningReminder.EXTRA_ROUTE)
        return id
    }
}
