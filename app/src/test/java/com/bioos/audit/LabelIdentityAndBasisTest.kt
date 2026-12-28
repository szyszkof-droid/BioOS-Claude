package com.bioos.audit

import com.bioos.domain.products.*
import org.junit.Assert.*
import org.junit.Test

class LabelIdentityAndBasisTest {
    private val a = "2011000000011"
    private val b = "2011000000028"
    private val row = LabelReading(
        name = "Płatki zbożowe",
        per100 = mapOf(
            LabelField.KCAL to 200.0, LabelField.PROTEIN to 6.0,
            LabelField.FAT to 4.0, LabelField.CARBS to 35.0
        )
    )
    private fun merge(vararg codes: String?) = LabelMerge.merge(codes.mapIndexed { i, code ->
        PhotoReading(i + 1, ReadOrigin.LOCAL, row, code)
    })

    private fun unresolved(vararg codes: String) {
        val label = merge(*codes)
        assertEquals(setOf(a, b), label.barcodeConflict.toSet())
        val edit = LabelEdit().sync(label).withChecked(true)
        assertTrue("Samo sprawdzenie liczb nie wybiera kodu", edit.build(label) is LabelBuild.Errors)
    }

    @Test fun twoValidCodesNeedExplicitChoice() = unresolved(a, b)
    @Test fun reversedCodesNeedExplicitChoice() = unresolved(b, a)
    @Test fun repeatedCodeMustNotOutvoteConflict() = unresolved(a, b, a)
    @Test fun laterConflictInvalidatesEarlierReview() {
        val approved = LabelEdit().sync(merge(a)).withChecked(true)
        val conflict = merge(a, b)
        assertFalse(approved.sync(conflict).checkedWithPackage)
    }

    @Test fun cameraCodeAndSourceCodeDisagree() {
        val label = merge(a)
        val edit = LabelEdit().sync(label, startBarcode = b).withChecked(true)
        assertTrue(edit.build(label) is LabelBuild.Errors)
    }

    @Test fun changingBasisInvalidatesApprovalEvenWithSameNumbers() {
        val base = merge(a)
        val review = LabelEdit().sync(base).withChecked(true)
        assertTrue(review.build(base) is LabelBuild.Ok)
        val units = base.copy(basisMl = true)
        assertFalse(review.sync(units).checkedWithPackage)
    }

    @Test fun changingPortionSizeInvalidatesApproval() {
        val base = merge(a).copy(portionSize = 25.0, portionSizeUnit = "g")
        val review = LabelEdit().sync(base).withChecked(true)
        val changed = base.copy(portionSize = 40.0)
        assertFalse(review.sync(changed).checkedWithPackage)
    }

    @Test fun singleCodeWithSupportingPhotosIsAllowed() {
        val same = merge(a, null, a)
        val ready = LabelEdit().sync(same).withChecked(true)
        val product = (ready.build(same) as LabelBuild.Ok).product
        assertEquals(a, product.barcode)
        assertEquals(200.0, product.nutrients.kcal, 0.0)
    }

    @Test fun removingOtherPhotoRestoresSingleIdentity() {
        val conflict = merge(a, b)
        val single = merge(b)
        val ready = LabelEdit().sync(conflict).sync(single).withChecked(true)
        assertEquals(b, (ready.build(single) as LabelBuild.Ok).product.barcode)
    }

    @Test fun sameEvidenceKeepsReview() {
        val label = merge(b)
        val review = LabelEdit().sync(label).withChecked(true)
        assertTrue(review.sync(merge(b)).checkedWithPackage)
    }

    @Test fun singleLabelStillRequiresReview() {
        val label = merge(a)
        assertTrue(LabelEdit().sync(label).build(label) is LabelBuild.Errors)
    }
}
