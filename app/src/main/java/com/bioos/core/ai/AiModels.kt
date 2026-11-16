package com.bioos.core.ai

/** Modele danych zwracane przez warstwę AI (bez logiki). */
data class GeneratedDayMeal(
    val slot: String,
    val title: String,
    val ingredients: String,
    val calories: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    val potassiumMg: Int,
    val magnesiumMg: Int,
    val zincMg: Float,
    val seleniumMcg: Int
)

data class GeneratedFullDayMenu(
    val isVegetarian: Boolean,
    val meals: List<GeneratedDayMeal>,
    val shoppingList: String
)

data class KitchenExtractionResult(
    val suggestedDishName: String,
    val cleanedIngredients: String,
    val totalWeightGrams: Int,
    val calories: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    val fiberG: Int,
    val potassiumMg: Int,
    val magnesiumMg: Int,
    val sodiumMg: Int,
    val zincMg: Float,
    val seleniumMcg: Int,
    val vitaminDIu: Int,
    val omega3Mg: Int
)

data class KitchenTurnOutcome(
    val spokenReply: String,
    val updatedPotIngredients: List<String>,
    val updatedRecipeSteps: List<String>,
    val updatedStepIndex: Int
)

/** Cel dnia przekazywany do promptu czatu — liczby wylicza kod (DailyTargets), nie model. */
data class ChatGoalContext(val goalLabel: String, val targetKcal: Int, val targetProteinG: Int)
