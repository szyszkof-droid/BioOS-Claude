package com.bioos.ui

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.MainActivity
import com.bioos.reminder.MorningReminder
import com.bioos.reminder.RouteIntent
import com.bioos.sensors.GpsForegroundService
import com.bioos.ui.nav.AppRoute
import com.bioos.ui.nav.NewTab
import com.bioos.ui.nav.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Etap 3.7: stuknięcie powiadomienia sesji GPS otwiera Trening → Cardio (także gdy aplikacja jest w tle albo zabita: trasa idzie przez intencję, jak przypomnienie poranne). */
@RunWith(AndroidJUnit4::class)
class GpsNotificationTests {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun powiadomienieMaContentIntentDoCardioITresciBezZmian() {
        val n = GpsForegroundService.notification(ctx)
        assertEquals("Sesja GPS trwa", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Trwa zapis trasy i tętna. Zakończ w zakładce Cardio.", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue("usługa pierwszoplanowa: powiadomienie trwałe", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertNotNull("stuknięcie coś otwiera", n.contentIntent)
        val open = shadowOf(n.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, open.component?.className)
        assertEquals("cardio_gps", open.getStringExtra(MorningReminder.EXTRA_ROUTE))
        assertTrue("NEW_TASK + CLEAR_TOP (singleTask: onNewIntent albo onCreate przy zabitej aplikacji)", open.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 && open.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    }

    @Test fun trasaZIntentuToCardioWZakladceTreningOdczytWJednymMiejscuIRazem() {
        val i = GpsForegroundService.openIntent(ctx)
        val id = RouteIntent.consume(i)
        assertEquals("cardio_gps", id); assertNull("drugi odczyt (obrót, powrót) nic nie otwiera", RouteIntent.consume(i))
        assertEquals(AppRoute.CARDIO, Routes.fromId(id!!)); assertEquals(NewTab.TRAINING, Routes.tabOf(AppRoute.CARDIO))
    }
}
