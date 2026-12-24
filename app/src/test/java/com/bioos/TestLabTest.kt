package com.bioos

import org.junit.Assert.*
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.FileAlreadyExistsException

class TestLabTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun disabledCannotReadAnyConfiguration() {
        val lab = TestLab { check(it == "BIOOS_LAB"); null }
        assertNull(lab.providerKey("LIVE_SPIKE"))
        assertNull(lab.option("FDC_DIR"))
        assertThrows(AssumptionViolatedException::class.java) { lab.input("voices") }
    }

    @Test fun localLabCannotReadProviderOrAudioOverridesBeforeOptIn() {
        val lab = TestLab { when (it) {
            "BIOOS_LAB" -> "1"
            "BIOOS_LAB_NETWORK", "BIOOS_LAB_INPUT" -> null
            else -> error("Premature access to $it")
        } }
        assertNull(lab.providerKey("BIOOS_EN_TRANSLATE"))
        assertNull(lab.networkOption("LIVE_AUDIO_DIR"))
        assertThrows(AssumptionViolatedException::class.java) { lab.input("a", "BIOOS_VAD_DIR") }
    }

    @Test fun providerRequiresIndividualOptInAndExplicitKeySource() {
        val flags = mutableMapOf("BIOOS_LAB" to "1", "BIOOS_LAB_NETWORK" to "1")
        val key = File(folder.root, "fake").apply { writeNew("fixture") }
        val lab = TestLab { name ->
            if (name.contains("KEY")) check(flags["LIVE_SPIKE"] == "1")
            flags[name]
        }
        assertNull(lab.providerKey("LIVE_SPIKE"))
        flags["LIVE_SPIKE"] = "1"
        assertNull(lab.providerKey("LIVE_SPIKE"))
        flags["BIOOS_LAB_KEY_FILE"] = key.path
        assertEquals("fixture", lab.providerKey("LIVE_SPIKE"))
        assertNull(lab.providerKey("LIVE_DIRECT"))
    }

    @Test fun twoRunsNeverTouchInputsOrOverwriteAReport() {
        val source = folder.newFolder("input")
        val dest = folder.newFolder("output")
        val sentinel = File(source, "segments.tsv").apply { writeNew("input") }
        val other = File(dest, "segments.tsv").apply { writeNew("other") }
        val lab = TestLab(mapOf("BIOOS_LAB" to "1", "BIOOS_LAB_INPUT" to source.path,
            "BIOOS_LAB_OUTPUT" to dest.path)::get)
        assertEquals(sentinel, lab.input("segments.tsv"))
        val reports = List(2) { i -> File(lab.reports("wake"), "segments.tsv").apply { writeNew("run$i") } }
        assertNotEquals(reports[0].parent, reports[1].parent)
        reports.forEachIndexed { i, file ->
            assertThrows(FileAlreadyExistsException::class.java) { file.writeNew("bad") }
            assertEquals("run$i", file.readText())
        }
        assertEquals("input", sentinel.readText())
        assertEquals("other", other.readText())
    }
}
