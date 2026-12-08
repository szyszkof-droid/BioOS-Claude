package com.bioos.domain.sensors

import org.junit.Assert.assertTrue
import org.junit.Test

class H9DescriptionTest {
    @Test fun `opis zawiera stan i akcje`() {
        assertTrue(H9Description.of(true, "--").contains("rozłączony") && H9Description.of(true, "--").contains("połączyć"))
        assertTrue(H9Description.of(false, "72 BPM").contains("72 BPM") && H9Description.of(false, "72 BPM").contains("rozłączyć"))
    }
}
