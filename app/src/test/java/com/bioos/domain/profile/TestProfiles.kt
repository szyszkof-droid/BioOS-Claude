package com.bioos.domain.profile

/** Poprawny profil bazowy do testów (modyfikuj przez copy). */
fun validProfile() = UserProfile(
    ageYears = 30, heightCm = 180, weightKg = 80f, targetWeightKg = 88f,
    goal = Goal.MASS, paceKgPerWeek = 0.25f, experience = Experience.INTERMEDIATE,
    trainingDays = 4, equipment = Equipment.GYM, injuries = "", diet = Diet.MEAT,
    lactoseFree = false, maxCookMinutes = 30, hrMaxBpm = null,
    allergies = emptyList(), wontEat = emptyList(), dislikes = emptyList()
)
