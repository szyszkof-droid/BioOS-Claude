package com.bioos.ui.products

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.os.bundleOf
import com.bioos.data.products.ProductEditor
import com.bioos.data.products.ProductsViewModel
import com.bioos.domain.products.ProductForm
import com.bioos.domain.products.ProductSource

// Istniejące karty wymagają bieżącego oryginału do wykrycia obcej zmiany.
// Po śmierci procesu przywróć tylko ręcznie zakładany, jeszcze niezapisany produkt.
internal fun newProductFields(editor: ProductEditor?): Bundle? {
    if (editor == null || editor.original != null || editor.preview != null) return null
    return with(editor.form) {
        if (id != 0L || source != ProductSource.OWN || extraMicro != null) return null
        val fields = listOf(name, brand, barcode, aliases, kcal, protein, fat, carbs, fiber, sodiumMg,
            pieceWeight, portionLabel, portionWeight, editor.labelText)
        if (fields.sumOf { it.length.toLong() } > 24_000L) return null
        bundleOf("fields" to ArrayList(fields), "portion" to portionBased)
    }
}

internal fun readProductFields(fields: Bundle): ProductEditor? {
    val f = fields.getStringArrayList("fields")?.takeIf { it.size == 14 } ?: return null
    return ProductEditor(ProductForm(
        name = f[0], brand = f[1], barcode = f[2], aliases = f[3], kcal = f[4],
        protein = f[5], fat = f[6], carbs = f[7], fiber = f[8], sodiumMg = f[9], pieceWeight = f[10],
        portionBased = fields.getBoolean("portion"), portionLabel = f[11], portionWeight = f[12]
    ), labelText = f[13])
}

@Composable
internal fun RestoreNewProductDraft(vm: ProductsViewModel) {
    val draft = rememberSaveable(vm, saver = Saver<Bundle, Bundle>(
        save = { newProductFields(vm.state.value.editor) }, restore = { it }
    )) { Bundle() }
    LaunchedEffect(vm) { readProductFields(draft)?.let { vm.restoreNewProduct(it) } }
}
