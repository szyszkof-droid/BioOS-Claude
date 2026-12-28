package com.bioos.audit

import android.app.Application
import android.os.Bundle
import android.os.Parcel
import com.bioos.data.products.ProductEditor
import com.bioos.domain.products.*
import com.bioos.ui.dishes.*
import com.bioos.ui.newui.*
import com.bioos.ui.products.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EditorFieldsRegressionTest {
    private fun roundTrip(data: Bundle): Bundle {
        val p = Parcel.obtain()
        return try {
            p.writeBundle(data)
            p.setDataPosition(0)
            requireNotNull(p.readBundle(javaClass.classLoader))
        } finally { p.recycle() }
    }

    @Test fun restoreNewProductWithoutAuthorizingSave() {
        val form = ProductForm(name = "Płatki", protein = "12,7", portionBased = true, portionLabel = "miska")
        val edited = ProductEditor(form, labelText = "masa 20 g", confirmed = true)
        val restored = readProductFields(roundTrip(requireNotNull(newProductFields(edited))))
        assertEquals(form, restored?.form)
        assertEquals(edited.labelText, restored?.labelText)
        assertEquals(false, restored?.confirmed)
    }

    @Test fun refuseToRecreateExistingProductWithoutItsOriginal() {
        assertNull(newProductFields(ProductEditor(ProductForm(id = 9, name = "Płatki"))))
    }

    @Test fun preserveLabelsStepsAndUnfinishedAmounts() {
        val recipe = RecipeFormState.emptyRecipe().copy(name = "Do dokończenia", tempC = "170", pieces = "12",
            steps = "Ubij\nPiecz", lines = listOf(FormLine(null, "migdały", "16,", included = false,
            optional = true, approved = false, qtyOk = false, choiceNames = listOf("migdały", "orzechy"))))
        assertEquals(recipe, readRecipeFields(roundTrip(recipeFields(recipe))))
    }

    @Test fun restoreRowsSeparatelyEvenForIdenticalText() {
        val row = MultiPhotoDraftItem(3, DetectedPhotoItem("Kasza", partialRead = true), "Kasza", "33,5",
            MultiPhotoMatchStatus.UNKNOWN)
        val other = row.copy(id = 7, gramsText = "37", included = false)
        val rows = readPhotoFields(roundTrip(photoFields(listOf(row, other))))
        assertEquals(listOf(3,7), rows.map { it.id })
        assertEquals(listOf("33,5","37"), rows.map { it.gramsText })
        assertFalse(rows.last().included)
        assertTrue(rows.none { it.isReadyToAdd })
    }
}
