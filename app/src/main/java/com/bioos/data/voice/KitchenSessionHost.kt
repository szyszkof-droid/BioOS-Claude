package com.bioos.data.voice

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.bioos.BioOsApp
import com.bioos.core.log.BioLog
import com.bioos.domain.voice.KitchenSession
import com.bioos.domain.voice.ResumeSource
import com.bioos.domain.voice.SessionPhase
import com.bioos.sensors.MicForegroundService
import com.bioos.sensors.SessionNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Jedna sesja kuchenna naraz: tworzy [KitchenSession], uruchamia usługę pierwszoplanową `microphone` (z widocznej akcji w aplikacji, po zgodzie na mikrofon), co 250 ms wywołuje tick
 * (limit ciszy, auto-stop), odświeża powiadomienie i zamyka usługę, gdy sesja się skończy (wyłączona i kolejka pusta). Przyciski powiadomienia i BT trafiają tu przez [resume] / [stop].
 */
class KitchenSessionHost(private val app: BioOsApp) {
    private val _session = MutableStateFlow<KitchenSession?>(null)
    val session: StateFlow<KitchenSession?> = _session.asStateFlow()
    private var jobs = emptyList<Job>()
    /** Zakres życia sesji = aplikacja (nie ekran rozmowy): przejście do Gotuj, Diety czy Produktów nie kończy sesji; szkic jest w bazie, segmenty w pamięci podręcznej. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Rozmowa, do której sesja dodaje składniki (panel w innej rozmowie to pokazuje). */
    @Volatile var controller: com.bioos.data.kitchen.KitchenChatController? = null; private set

    /** Start sesji dla rozmowy [controller]; false = brak zgody na mikrofon (usługa nie ruszyła). */
    fun begin(controller: com.bioos.data.kitchen.KitchenChatController): Boolean {
        if (!hasPermission()) return false
        val scope = appScope
        val cur = _session.value
        if (cur != null && !cur.state.value.finished) {
            if (!cur.belongsTo(controller.state.value.conversationId)) return false
            cur.resume(ResumeSource.TAP)
            return true
        }
        if (!MicForegroundService.start(app)) return false
        val s = app.createKitchenSession(scope, controller)
        this.controller = controller
        _session.value = s
        s.start()
        if (s.state.value.phase == SessionPhase.OFF) {
            MicForegroundService.stop(app)
            cancelNotification()
            return true
        }   // mikrofon odmówił — komunikat jest w stanie sesji
        jobs.forEach { it.cancel() }
        jobs = listOf(
            scope.launch { while (isActive) { s.tick(); delay(250) } },
            scope.launch {
                var lastText: Pair<String, String>? = null
                s.state.collect { st ->
                    if (st.finished) {
                        MicForegroundService.stop(app)
                        cancelNotification()
                        jobs.forEach { it.cancel() }
                    } else {
                        val text = SessionNotification.text(st)
                        if (text != lastText) { lastText = text; notify(st) }
                    }
                }
            }
        )
        return true
    }

    private fun notify(st: com.bioos.domain.voice.SessionState) {
        runCatching { NotificationManagerCompat.from(app).notify(SessionNotification.NOTIF_ID, SessionNotification.build(app, st)) }.onFailure { BioLog.e("powiadomienie sesji", it) }
    }

    private fun cancelNotification() {
        runCatching { NotificationManagerCompat.from(app).cancel(SessionNotification.NOTIF_ID) }.onFailure { BioLog.e("usunięcie powiadomienia sesji", it) }
    }

    private fun hasPermission() = app.voiceSettings.run { permits(state.value.sttSource, epoch) }
    fun resume(src: ResumeSource) { if (hasPermission()) _session.value?.resume(src) }
    fun stop(send: Boolean = true) { _session.value?.stop(send = send) }
    /** „Odrzuć” (z potwierdzeniem w UI): usuwa nieprzetworzone nagrania; „Stop”/„Wyślij” niczego nie odrzucają. */
    fun discard() { _session.value?.discard() }
    /** Przycisk BT / media: wznowienie sesji. */
    fun onMediaButton() = resume(ResumeSource.BLUETOOTH)
}
