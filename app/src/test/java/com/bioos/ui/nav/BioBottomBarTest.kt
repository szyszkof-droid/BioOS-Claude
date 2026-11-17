package com.bioos.ui.nav

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BioBottomBarTest {
    @Test fun `7 zakladek na szerokim telefonie - zwykly pasek, na waskim - przewijany`() {
        assertFalse(usesScrollableBar(450.dp, 7)) // 64,3 dp na zakładkę
        assertFalse(usesScrollableBar(448.dp, 7)) // dokładnie 64 dp — granica włącznie
        assertTrue(usesScrollableBar(447.dp, 7))
        assertTrue(usesScrollableBar(360.dp, 7))  // 51 dp
        assertFalse(usesScrollableBar(360.dp, 5))  // 72 dp
    }

    @Test fun `pusta lista nie przelacza paska`() = assertFalse(usesScrollableBar(360.dp, 0))
}
