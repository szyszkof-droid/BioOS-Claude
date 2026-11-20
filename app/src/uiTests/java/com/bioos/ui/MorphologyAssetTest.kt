package com.bioos.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bioos.data.ingredients.MorphologyLoader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Leksykon fleksji ładuje się z ZAPAKOWANYCH assetów (nazwy po obróbce AGP): na JVM (Robolectric) i na telefonie. Błąd z telefonu: assety .gz były rozpakowywane i traciły rozszerzenie. */
@RunWith(AndroidJUnit4::class)
class MorphologyAssetTest {
    @Test fun leksykonLadujeSieZAssetowIRozpoznajeOdmiany() {
        val m = MorphologyLoader.load(InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals("maslo", m.lemmaKey("masła")); assertEquals("maka", m.lemmaKey("mące")); assertEquals("puder", m.lemmaKey("pudru"))
        assertEquals("ogorek", m.lemmaKey("ogórków")); assertEquals("drozdze", m.lemmaKey("drożdży"))
    }
}
