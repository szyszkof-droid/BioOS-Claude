package com.bioos.audit

import com.bioos.core.ai.GeneratedDayMeal
import com.bioos.core.ai.GeneratedFullDayMenu
import com.bioos.core.ai.MealPolicy
import com.bioos.core.ai.MealProposal
import com.bioos.domain.profile.validProfile
import org.junit.Assert.*
import org.junit.Test

class MealProposalTest {
    private val policy = MealPolicy.from(validProfile().copy(allergies = listOf("soja", "orzechy"), maxCookMinutes = 10))
    private val dish = GeneratedDayMeal("Obiad", "Zupa", "pomidory i fasola", 240, 10, 4, 41, 500, 60, 2f, 4)
    private val menu = GeneratedFullDayMenu(false, listOf(dish), "pomidory, fasola")

    @Test fun noProviderResponse() {
        assertSame(MealProposal.Unavailable, policy.reviewSuggestion(null))
        assertSame(MealProposal.Unavailable, policy.reviewSuggestion("  "))
        assertSame(MealProposal.Unavailable, policy.reviewMenu(null))
        assertSame(MealProposal.Unavailable, policy.reviewMenu(menu.copy(meals = emptyList())))
    }
    @Test fun excludedSuggestionIsNotAConnectionFailure() {
        val result = policy.reviewSuggestion("Opcja 1. Sałatka\n- pistacje 10 g")
        assertSame(MealProposal.Filtered, result)
        assertNull(result.accepted)
    }
    @Test fun shoppingListConflictBlocksWholeProposal() {
        val result = policy.reviewMenu(menu.copy(shoppingList = "pomidory i sos sojowy"))
        assertSame(MealProposal.Filtered, result)
        assertNull(result.accepted)
    }
    @Test fun timeLimitBlocksEvenWhenNotShared() {
        assertNull(policy.sharedMinutes)
        assertSame(MealProposal.Filtered, policy.reviewMenu(menu.copy(
            meals = listOf(dish.copy(ingredients = "Gotuj ryż 15 minut")))))
    }
    @Test fun acceptableProposalSurvives() {
        assertSame(menu, policy.reviewMenu(menu).accepted)
        val message = "Ryż z pomidorami"
        assertEquals(message, MealPolicy.from(null).reviewSuggestion(message).accepted)
    }
}
