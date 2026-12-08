package com.bioos.data.products

import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ViewfinderFormTest {
    @Test fun keepsMissingEnergyAndBothProteinReadingsUntilUserChooses() = runBlocking {
        val session = LabelSession(LabelOcr { Result.success(OcrOutput("na 100 g\nBiałko 7 g\nTłuszcz 0,1 g")) }, LabelBarcodeReader { null }, null)
        val live = listOf(CaptureValue(LabelField.KCAL, 353.0, CaptureBasis.GRAMS),
            CaptureValue(LabelField.PROTEIN, 7.09, CaptureBasis.GRAMS), CaptureValue(LabelField.FAT, 0.1, CaptureBasis.GRAMS))
        session.add(1, live)
        val merged = session.state.value.merged
        val f = LabelField.PROTEIN
        val edit = LabelEdit().sync(merged)
        assertEquals("353", edit.texts[LabelField.KCAL])
        assertEquals("7,09", edit.texts[f])
        assertEquals(listOf(f), edit.pendingCaptures(merged))
        val options = merged.captureChoices.getValue(f)
        assertEquals(listOf(ReadOrigin.VIEWFINDER, ReadOrigin.LOCAL), options.map { it.origin })
        val chosen = edit.chooseCapture(options.last()).sync(merged)
        assertEquals("7", chosen.texts[f])
        assertTrue(chosen.pendingCaptures(merged).isEmpty())
        assertEquals("7,09", chosen.chooseCapture(options.first()).texts[f])
        session.remove(1)
        assertTrue(chosen.sync(session.state.value.merged).texts.isEmpty())
        assertEquals("8", chosen.set(f, "8").sync(session.state.value.merged).texts[f])
    }

    @Test fun retainsBasisAndDoesNotImportPortionAsGrams() = runBlocking {
        val session = LabelSession(LabelOcr { Result.success(OcrOutput("na 100 g\nTłuszcz 5 g")) }, LabelBarcodeReader { null }, null)
        session.add(1, listOf(CaptureValue(LabelField.FAT, 1.0, CaptureBasis.PORTION)))
        assertEquals(5.0, session.state.value.merged.values[LabelField.FAT]?.value)
        assertEquals(CaptureBasis.PORTION, session.state.value.merged.captureChoices.getValue(LabelField.FAT).first().reading.basis)
        val failed = LabelSession(LabelOcr { Result.failure(Exception()) }, LabelBarcodeReader { null }, null)
        failed.add(1, listOf(CaptureValue(LabelField.KCAL, 9.0, CaptureBasis.PORTION)))
        assertTrue(failed.state.value.merged.portionMode)
        assertEquals(9.0, failed.state.value.merged.values[LabelField.KCAL]?.value)
    }
}
