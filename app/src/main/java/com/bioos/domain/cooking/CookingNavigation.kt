package com.bioos.domain.cooking

internal class CookingNavigation(
    val ingredients: Boolean,
    val enteredStep: Boolean,
    val readNow: String?
)

internal fun CookingController.stepSpeech(): String? =
    currentStep?.let { "Krok ${stepIndex + 1} z $stepCount. $it" }

/** Step entry is read separately, by the screen's existing effect. */
internal fun CookingController.navigate(
    action: CookingVoiceAction,
    showingIngredients: Boolean,
    readAloud: Boolean,
    perform: (CookingCommand) -> CookingEvent = ::handle
): CookingNavigation? {
    val before = stepIndex
    var show = showingIngredients
    var read: String? = null
    when (action) {
        CookingVoiceAction.Next -> if (show) show = false else perform(CookingCommand.Next)
        CookingVoiceAction.Previous -> if (!show) {
            if (isFirst && ingredients().isNotEmpty()) show = true else perform(CookingCommand.Previous)
        }
        CookingVoiceAction.Repeat -> read = if (show) ingredientsSpeech() else stepSpeech()
        CookingVoiceAction.RepeatTemperature -> read = CookingVoiceCommands.temperatureReply(currentStep)
        CookingVoiceAction.ShowIngredients -> {
            show = true
            if (readAloud) read = ingredientsSpeech()
        }
        CookingVoiceAction.BackToStep -> show = false
        is CookingVoiceAction.GoToStep -> if (perform(CookingCommand.GoTo(action.step)).ok) show = false
        CookingVoiceAction.PauseSpeech, CookingVoiceAction.Close, CookingVoiceAction.CancelTimer,
        CookingVoiceAction.ChooseTimer, is CookingVoiceAction.StartTimer -> return null
    }
    return CookingNavigation(show, !show && (before != stepIndex || showingIngredients), read)
}
