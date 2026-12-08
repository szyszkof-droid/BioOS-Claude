package com.bioos.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VadSettingsMigrationTest {
    @Test fun `stare ustawienia ze skrajnymi wartosciami wracaja do domyslnych z informacja`() {
        val r = VadSettingsMigration.apply(0, 4.0, 2500, CaptureSource.VOICE_COMMUNICATION)
        assertEquals(VadSettingsMigration.CURRENT_VERSION, r.version); assertEquals(1.0, r.sensitivity, 1e-9); assertEquals(VadParams.DEFAULT_SILENCE_MS, r.silenceMs)
        assertEquals(CaptureSource.MIC, r.audioSource); assertTrue(r.changed); assertTrue(r.message!!.contains("czułość")); assertTrue(r.message!!.contains("MIC"))
    }
    @Test fun `ustawienia domyslne i MIC - bez informacji`() {
        val r = VadSettingsMigration.apply(0, 1.0, VadParams.DEFAULT_SILENCE_MS, CaptureSource.MIC)
        assertFalse(r.changed); assertNull(r.message); assertEquals(VadSettingsMigration.CURRENT_VERSION, r.version)
    }
    @Test fun `telefon z wersja 2 dostaje tylko zmiane zrodla, czulosc zostaje`() {
        val r = VadSettingsMigration.apply(2, 1.5, 900, CaptureSource.VOICE_COMMUNICATION)
        assertEquals(1.5, r.sensitivity, 1e-9); assertEquals(900, r.silenceMs); assertEquals(CaptureSource.MIC, r.audioSource)
        assertNotNull(r.message); assertFalse(r.message!!.contains("czułość"))
    }
    @Test fun `po migracji wartosci uzytkownika nie sa ruszane`() {
        val r = VadSettingsMigration.apply(VadSettingsMigration.CURRENT_VERSION, 2.5, 1200, CaptureSource.UNPROCESSED)
        assertEquals(2.5, r.sensitivity, 1e-9); assertEquals(1200, r.silenceMs); assertEquals(CaptureSource.UNPROCESSED, r.audioSource); assertFalse(r.changed)
    }
}
