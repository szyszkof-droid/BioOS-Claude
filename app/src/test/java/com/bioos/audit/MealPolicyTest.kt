package com.bioos.audit

import com.bioos.core.ai.AiPrompts
import com.bioos.core.ai.MealPolicy
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import com.bioos.domain.profile.Diet
import com.bioos.domain.profile.validProfile
import org.junit.Assert.*
import org.junit.Test

class MealPolicyTest {
    private val profile = validProfile().copy(allergies = listOf("soja", "orzechy"), maxCookMinutes = 5)
    private val policy = MealPolicy.from(profile)

    @Test fun rejectsPistachiosInSecondOption() {
        assertFalse(policy.accepts("Opcja 1. Ryż\n- ryż 50 g\nOpcja 2. Sałatka\n- pistacje 10 g"))
    }

    @Test fun sauceInRecipe() = assertFalse(policy.accepts("Sos", "100 g fasoli i sos sojowy"))
    @Test fun doNotTreatUnknownCompositionAsSafety() {
        assertEquals(ExclusionFilter.Assessment.Unknown, ExclusionFilter.assess("Pieczywo", null, policy.restrictions))
        assertFalse(policy.accepts("Placek", " "))
    }
    @Test fun milkAllergyAndLactoseExclusionAreIndependent() {
        val label = "Mleko bez laktozy"
        val allergy = FoodExclusion("alergia", "mleko")
        val lactose = FoodExclusion("bez laktozy", "laktoza")
        assertNull(ExclusionFilter.matchName(label, listOf(lactose)))
        assertEquals(allergy, ExclusionFilter.matchName(label, listOf(lactose, allergy)))
        assertEquals(lactose, ExclusionFilter.matchName("Mleko", listOf(lactose)))
    }
    @Test fun noProfileDataInDefaultTimePrompt() {
        assertNull(policy.sharedMinutes)
        val prompt = AiPrompts.smartMealSystem(policy.sharedMinutes)
        assertFalse(prompt.contains("soja"))
        assertFalse(prompt.contains("5 minut"))
    }
    @Test fun optInAppliesToOneLimitAndNotToAllergies() {
        for (limit in listOf(5, 60)) {
            val opt = MealPolicy.from(profile.copy(maxCookMinutes = limit), true)
            val prompt = AiPrompts.smartMealSystem(opt.sharedMinutes)
            assertFalse(prompt.contains("orzechy"))
            assertTrue(prompt.contains("$limit minut"))
            assertTrue(AiPrompts.fullDayMenuSystem("test", opt.sharedMinutes).contains("$limit minut"))
            assertEquals(limit == 60, opt.accepts("Ryż", "Gotuj ryż 20 min"))
        }
        assertFalse(policy.accepts("Zupa", "Gotuj soczewicę 1 godzinę"))
    }
    @Test fun vegetarianOptionIsCheckedLocally() {
        val veggie = MealPolicy.from(profile.copy(diet = Diet.VEGETARIAN))
        assertFalse(veggie.accepts("Zupa", "filet z pstrąga"))
        assertFalse(veggie.accepts("Sos", "wołowina z pomidorami"))
        assertTrue(veggie.accepts("Zupa", "pomidory i fasola"))
    }
}
