package com.bioos.domain.products

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ExclusionScopeTest {
    private fun card(name: String) = Kit.product(40, name, n = Kit.rice)

    @Test fun noAddedSugarDoesNotConfirmSugarFreeAfterManualChoice() {
        val skyr = card("Jogurt pitny skyr bez dodatku cukru, smak wanilia")
        assertTrue(DietaVoiceMatcher.needsLabelCheck("150 g jogurtu bez cukru", skyr))
    }

    @Test fun singleWeakerClaimNeverBecomesAnAutomaticMatch() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(card("Chleb bez dodatku soli")))
        val row = DietaVoiceMatcher.matchAll(
            DietaVoiceMatcher.parseSpeechResult("50 g chleba bez soli"), catalog
        ).single()
        assertFalse(row.isDbMatched)
        assertNotNull(row.conflict)
    }

    @Test fun identityCheckAlsoRequiresTheRightScope() {
        assertTrue(Qualifiers.conflictingVariant("Kefir bez cukru", "Kefir bez dodatku cukru"))
        assertTrue(Qualifiers.conflictingVariant("Bread without salt", "Bread without added salt"))
    }

    @Test fun addedModifierCoversTheListUntilAnotherMarker() {
        val product = card("Sok bez dodatku soli i cukru")
        assertTrue(DietaVoiceMatcher.needsLabelCheck("sok bez cukru", product))
        assertTrue(DietaVoiceMatcher.needsLabelCheck("sok bez soli", product))
        assertFalse(DietaVoiceMatcher.needsLabelCheck("sok bez dodatku soli i cukru", product))
    }

    @Test fun separateExclusionAfterAddedClaimCanStillBeVerified() {
        val product = card("Kefir bez dodatku cukru i bez laktozy")
        assertFalse(DietaVoiceMatcher.needsLabelCheck("kefir bez laktozy", product))
        assertTrue(DietaVoiceMatcher.needsLabelCheck("kefir bez laktozy i cukru", product))
        assertFalse(DietaVoiceMatcher.needsLabelCheck("kefir bez dodatku cukru i bez laktozy", product))
    }

    @Test fun exactLabelAndPositiveContradictionRemainDistinct() {
        assertFalse(DietaVoiceMatcher.needsLabelCheck("jogurt bez cukru", card("Jogurt bez cukru")))
        assertFalse(DietaVoiceMatcher.needsLabelCheck("jogurt bez dodatku cukru", card("Jogurt bez dodatku cukru")))
        assertEquals(Qualifiers.Evidence.CONTRADICTED,
            Qualifiers.exclusionEvidence("jogurt bez cukru", card("Jogurt z dodatkiem cukru")))
    }
}
