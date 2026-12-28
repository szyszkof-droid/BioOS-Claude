package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction as Action
import com.bioos.domain.cooking.CookingVoiceCommands
import org.junit.Assert.*
import org.junit.Test

class StepNavigationTest {
    private fun command(words: String, expected: Action?) {
        assertEquals(words, expected, CookingVoiceCommands.parse(words))
    }

    @Test fun previousIsNotTheCurrentStep() = command("Wróć do poprzedniego kroku", Action.Previous)
    @Test fun earlierInstructionWinsOverGenericReturn() = command("Wracaj do wcześniejszego kroku", Action.Previous)
    @Test fun nextIsNotTheCurrentOne() = command("Przejdź do następnego kroku", Action.Next)
    @Test fun explicitIndexBeforeStepNoun() = command("wróć do drugiego kroku", Action.GoToStep(2))
    @Test fun voiceCorrectionBeforeIndex() = command("poprawka, wróć do pierwszego kroku", Action.GoToStep(1))
    @Test fun explicitNumberAfterStep() = command("wróć do kroku 7", Action.GoToStep(7))
    @Test fun explicitWordAfterStep() = command("przejdź do kroku szóstego", Action.GoToStep(6))
    @Test fun returnToCurrentStep() = command("wróć do kroku", Action.BackToStep)
    @Test fun ingredientsAreNotAPreviousStep() = command("wróć do składników", Action.ShowIngredients)
    @Test fun doNotReturnToAnEarlierStep() = command("nie wracaj do poprzedniego kroku", null)
    @Test fun negativeNumberedRequest() = command("nie przechodź do kroku piątego", null)
    @Test fun spokenReminderAboutAnEarlierStep() = command("W poprzednim kroku dodałam jajko", null)
    @Test fun questionAboutNextStepDoesNotAdvance() = command("Czy następny krok jest konieczny?", null)
    @Test fun standaloneClockIsNotARequest() = command("siedemnasta trzydzieści", null)
    @Test fun correctToPositiveRequest() = command("nie, przejdź do kroku czwartego", Action.GoToStep(4))
}
