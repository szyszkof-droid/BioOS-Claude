package com.bioos.data.db

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Eksport wątku starego czatu przed usunięciem modułu: dane nie giną, brak danych = brak pliku. */
class LegacyChatExportTest {
    @Test fun `wątek trafia do JSON z formatem i wiadomościami`() {
        val raw = """[{"role":"user","content":"jajko","ts":5},{"role":"assistant","content":"ok","ts":6}]"""
        val j = JSONObject(LegacyChatExport.toExportJson(raw, 123L)!!)
        assertEquals("bioos-stary-czat-v1", j.getString("format")); assertEquals(123L, j.getLong("exportedAtMs"))
        assertEquals(2, j.getJSONArray("messages").length()); assertEquals("jajko", j.getJSONArray("messages").getJSONObject(0).getString("content"))
    }
    @Test fun `pusty, brakujący i uszkodzony wątek nie tworzy eksportu`() {
        assertNull(LegacyChatExport.toExportJson(null, 1L)); assertNull(LegacyChatExport.toExportJson("[]", 1L)); assertNull(LegacyChatExport.toExportJson("nie json", 1L))
    }
    @Test fun `stare moduły głosowe zniknęły ze źródeł produkcyjnych`() {
        val root = File("src/main/java/com/bioos")
        val text = root.walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        for (gone in listOf("SmartVoiceNoteManager", "BackgroundChatWakeManager", "PersistentBgChatTestCard", "UPDATE_EXISTING", "handleKitchenAssistantTurn")) assertTrue(gone, !text.contains(gone))
        assertTrue("nazwa w UI", !text.contains("BIOGem PRO"))
    }
}
