package com.bioos.data.products

import com.bioos.domain.products.LabelField
import com.bioos.domain.products.OcrRows
import com.bioos.domain.products.PosLine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SplitPhotoRowsTest {
    private fun line(text: String, y: Int) = PosLine(text, 0f, y - 7f, 100f, y + 7f)
    private val names = listOf(line("Serving Size 1 packet (8 pills)", 827), line("Amount Per Dose", 869),
        line("Calories", 902), line("Total Fat", 924), line("AF Tablet Complex (4 tablets)", 947),
        line("AF Round Tablet Complex (1 tablet)", 1063))
    private val amounts = listOf(line("NRV", 609), line("9", 633), line("1g", 660),
        line("754mg", 708), line("lex (1 tablet)", 798))

    private suspend fun scan(vararg photos: List<PosLine>): LabelSession {
        val session = LabelSession(LabelOcr { i ->
            val rows = photos[i]
            Result.success(OcrOutput(OcrRows.build(rows), boxes = rows))
        }, LabelBarcodeReader { null }, null)
        photos.indices.forEach { session.add(it) }
        return session
    }

    @Test fun `oba porzadki zdjec zachowuja porcje i dowolne liczby z OCR`() = runBlocking {
        val changed = amounts.map { when (it.text) { "9" -> it.copy(text = "27"); "1g" -> it.copy(text = "3,2g"); else -> it } }
        for (photos in listOf(listOf(names, changed), listOf(changed, names))) {
            val session = scan(*photos.toTypedArray())
            val result = session.state.value.merged
            assertTrue(result.portionMode)
            assertEquals("1 packet (8 pills)", result.portionLabel)
            assertEquals(27.0, result.values[LabelField.KCAL]?.value)
            assertEquals(3.2, result.values[LabelField.FAT]?.value)
            assertTrue(result.values.getValue(LabelField.KCAL).byOrder)
            session.remove(photos.indexOf(changed))
            assertTrue(session.state.value.merged.values.isEmpty())
        }
    }

    @Test fun `bez kotwicy lub przy niejednoznacznej kolumnie nie dopasowuje liczb`() = runBlocking {
        for (bad in listOf(amounts.dropLast(1), amounts + line("18", 633), amounts.filterNot { it.text == "9" })) {
            assertNull(scan(names, bad).state.value.merged.values[LabelField.KCAL])
        }
        val ambiguousUnit = names.map { if (it.text == "Calories") it.copy(text = "Energy") else it }
        assertNull(scan(ambiguousUnit, amounts).state.value.merged.values[LabelField.KCAL])
    }
}
