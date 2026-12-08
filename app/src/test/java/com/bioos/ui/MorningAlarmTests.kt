package com.bioos.ui

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.reminder.MorningReminderPlanner
import com.bioos.reminder.MorningReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class MorningAlarmTests {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    // --- powiadomienie ---------------------------------------------------------------------------------------------------------------------------------

    @Test fun powiadomienieJestNeutralneSekretneBezWibracjiIOtwieraTraseCheckinu() {
        assertTrue(MorningReminder.post(ctx))
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val n = shadowOf(nm).allNotifications.single()
        assertEquals("Poranek — 1 minuta", n.extras.getString(Notification.EXTRA_TITLE)); assertNull("bez treści", n.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_SECRET, n.visibility)
        val ch = nm.getNotificationChannel(MorningReminder.CHANNEL_ID)!!
        assertEquals(Notification.VISIBILITY_SECRET, ch.lockscreenVisibility); assertTrue("kanał v2: lekka wibracja", ch.shouldVibrate()); assertNotNull("domyślny dźwięk powiadomień (nie wyciszony w kodzie)", ch.sound); assertEquals("morning_reminder_v2", MorningReminder.CHANNEL_ID); assertEquals(NotificationManager.IMPORTANCE_DEFAULT, ch.importance)
        val open = shadowOf(n.contentIntent).savedIntent
        assertEquals("today:checkin", open.getStringExtra(MorningReminder.EXTRA_ROUTE))
        assertTrue("NEW_TASK + CLEAR_TOP (singleTask: trasa dociera do onNewIntent albo onCreate)", open.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 && open.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    }

    @Test fun staryKanalJestUsuwanyPrzyPierwszymPowiadomieniu() {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel(MorningReminder.LEGACY_CHANNEL_ID, "stary", NotificationManager.IMPORTANCE_DEFAULT))
        assertNotNull(nm.getNotificationChannel(MorningReminder.LEGACY_CHANNEL_ID))
        assertTrue(MorningReminder.post(ctx))
        assertNull("stary kanał usunięty", nm.getNotificationChannel(MorningReminder.LEGACY_CHANNEL_ID)); assertNotNull(nm.getNotificationChannel(MorningReminder.CHANNEL_ID))
    }

    @Test fun trasaZIntentuJestOdczytywanaRazIPuste_BlankiNullNicNieOtwieraja() {
        val i = MorningReminder.openIntent(ctx)
        assertEquals("today:checkin", com.bioos.reminder.RouteIntent.consume(i)); assertNull("drugi odczyt (obrót, powrót) nic nie otwiera", com.bioos.reminder.RouteIntent.consume(i))
        assertNull(com.bioos.reminder.RouteIntent.consume(Intent().putExtra(MorningReminder.EXTRA_ROUTE, "  "))); assertNull(com.bioos.reminder.RouteIntent.consume(null)); assertNull(com.bioos.reminder.RouteIntent.consume(Intent()))
    }

    // --- alarm ---------------------------------------------------------------------------------------------------------------------------------------------

    @Test fun domyslnieWylaczone_wlaczenieSchedulujeAlarmOkienkowy_wylaczenieAnulujeIGoCzysci() {
        assertFalse("domyślnie wyłączone", MorningReminder.settings(ctx).enabled)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertNull("bez włączenia nie ma alarmu", shadowOf(am).peekNextScheduledAlarm())
        MorningReminder.setEnabled(ctx, true)
        val s = MorningReminder.settings(ctx)
        assertTrue(s.enabled); assertNotNull(s.nextAtMs); assertEquals(MorningReminderPlanner.DEFAULT_MINUTE_OF_DAY, s.minuteOfDay)
        val alarm = shadowOf(am).peekNextScheduledAlarm()!!
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertTrue("okno kończy się około godziny: start = termin − 15 min", alarm.triggerAtMs in (s.nextAtMs!! - 15 * 60_000L - 1_000L)..(s.nextAtMs!! - 15 * 60_000L + 1_000L))
        MorningReminder.setEnabled(ctx, false)
        assertNull("wyłączenie anuluje alarm", shadowOf(am).peekNextScheduledAlarm()); assertFalse(MorningReminder.settings(ctx).enabled); assertNull(MorningReminder.settings(ctx).nextAtMs)
    }

    @Test fun statusPoPonownymWlaczeniuPokazujeAktualnyStanZamiastWylaczone() {
        MorningReminder.setEnabled(ctx, true); MorningReminder.setEnabled(ctx, false)
        assertEquals("Wyłączone.", MorningReminder.settings(ctx).lastStatus)
        MorningReminder.setEnabled(ctx, true)
        val st = MorningReminder.settings(ctx).lastStatus!!
        assertTrue(st, st.startsWith("Włączone, następne około ") && st.endsWith("06:30."))
        MorningReminder.setMinuteOfDay(ctx, MorningReminderPlanner.minuteOf(8, 30))
        assertTrue(MorningReminder.settings(ctx).lastStatus!!.endsWith("08:30.")); MorningReminder.setEnabled(ctx, false)
    }

    @Test fun zmianaGodzinyPrzeplanowujeAlarm_aPrzywracaniePoRestarcieOdtwarzaGoTylkoGdyWlaczone() {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        MorningReminder.rescheduleIfEnabled(ctx); assertNull("wyłączone: restart niczego nie planuje", shadowOf(am).peekNextScheduledAlarm())
        MorningReminder.setEnabled(ctx, true); val first = MorningReminder.settings(ctx).nextAtMs!!
        MorningReminder.setMinuteOfDay(ctx, MorningReminderPlanner.minuteOf(5, 10))
        val second = MorningReminder.settings(ctx).nextAtMs!!
        assertEquals(5 * 60 + 10, MorningReminder.settings(ctx).minuteOfDay); assertTrue("termin się zmienił", second != first)
        shadowOf(am).scheduledAlarms.clear()
        MorningReminder.rescheduleIfEnabled(ctx); assertNotNull("po restarcie/zmianie czasu alarm wraca", shadowOf(am).peekNextScheduledAlarm())
        MorningReminder.setEnabled(ctx, false)
    }
}
