package com.bioos.sensors

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bioos.BioOsApp
import com.bioos.domain.voice.ResumeSource

/** Przyciski powiadomienia sesji kuchennej („Wznów”, „Stop”) — działają bez odblokowania telefonu i bez otwierania aplikacji. */
class KitchenSessionActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val host = (context.applicationContext as BioOsApp).kitchenSessionHost
        when (intent.action) {
            SessionNotification.ACTION_RESUME -> host.resume(ResumeSource.NOTIFICATION)
            SessionNotification.ACTION_STOP -> host.stop(send = true)
        }
    }
}
