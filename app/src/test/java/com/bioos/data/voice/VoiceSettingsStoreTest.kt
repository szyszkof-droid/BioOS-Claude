package com.bioos.data.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Regresja: stary zapis `vad_notice` jako boolean wywalał aplikację przy otwarciu Ustawień (ClassCastException). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceSettingsStoreTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun `stary boolean w kluczu vad_notice nie psuje startu`() {
        ctx.getSharedPreferences("voice_settings", Context.MODE_PRIVATE).edit().clear().putBoolean("vad_notice", true).putInt("vad_version", 3).commit()
        val store = VoiceSettingsStore(ctx)
        assertNull(store.vadNotice.value)
    }

    @Test fun `komunikat migracji jest tekstem i da sie zamknac`() {
        ctx.getSharedPreferences("voice_settings", Context.MODE_PRIVATE).edit().clear().commit()
        val store = VoiceSettingsStore(ctx)
        store.dismissVadNotice()
        assertNull(store.vadNotice.value)
        assertEquals(3, ctx.getSharedPreferences("voice_settings", Context.MODE_PRIVATE).getInt("vad_version", 0))
    }
}
