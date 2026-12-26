package com.bioos.sensors

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import com.bioos.domain.dishes.IngredientNameRules
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34, 35])
class Stage10CompatibilityTest {
    @Test fun mediaCommandOnlyUsesKeyDown() {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
        assertFalse(isMediaKeyDown(intent))
        intent.putExtra(Intent.EXTRA_KEY_EVENT, "wrong type")
        assertFalse(isMediaKeyDown(intent))
        intent.putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
        assertFalse(isMediaKeyDown(intent))
        intent.putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        assertTrue(isMediaKeyDown(intent))
    }

    @Test fun trailingMeasureCanBeSeparateGluedRepeatedOrSized() {
        for (suffix in listOf("50 g", "50g", "duża łyżka", "20 g 2kg")) {
            val tokens = "sos pomidorowy $suffix".split(' ').toMutableList()
            IngredientNameRules.stripTrailingQuantity(tokens, setOf("g", "kg", "lyzka"))
            assertEquals(suffix, listOf("sos", "pomidorowy"), tokens)
        }
    }
}
