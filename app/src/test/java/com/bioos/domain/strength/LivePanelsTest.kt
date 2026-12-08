package com.bioos.domain.strength

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePanelsTest {
    @Test fun `panele tetna tylko przy sesji albo swiezym H9`() {
        assertFalse(LivePanels.liveVisible(sessionActive = false, h9Fresh = false))
        assertTrue(LivePanels.liveVisible(sessionActive = true, h9Fresh = false))
        assertTrue(LivePanels.liveVisible(sessionActive = false, h9Fresh = true))
        assertTrue(LivePanels.liveVisible(sessionActive = true, h9Fresh = true))
    }
    @Test fun `karta bloku tylko gdy jest plan - brak sprzecznosci tydzien 2 z 5 bez planu`() {
        assertFalse(LivePanels.blockCardVisible(planReady = false, hasBlockWeek = true))
        assertFalse(LivePanels.blockCardVisible(planReady = true, hasBlockWeek = false))
        assertTrue(LivePanels.blockCardVisible(planReady = true, hasBlockWeek = true))
    }
}
