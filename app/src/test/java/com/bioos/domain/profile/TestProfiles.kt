package com.bioos.domain.profile

/** Poprawny profil bazowy do testów (modyfikuj przez copy). */
fun validProfile() = UserProfile(
    ageYears = 30, heightCm = 180, weightKg = 80f, targetWeightKg = 88f,
    goal = Goal.MASS, paceKgPerWeek = 0.25f, experience = Experience.INTERMEDIATE,
    trainingDays = 4, priorities = TrainingPriorities(strength = 3, zone2 = 1, intervals = 0),
    equipment = Equipment.GYM, injuries = "", diet = Diet.MEAT,
    lactoseFree = false, maxCookMinutes = 30, hrMaxBpm = null,
    allergies = emptyList(), wontEat = emptyList(), dislikes = emptyList(),
    sex = Sex.MALE, safetyAcknowledged = true // zachowuje dotychczasowe liczby testów (wzór męski +5)
)
