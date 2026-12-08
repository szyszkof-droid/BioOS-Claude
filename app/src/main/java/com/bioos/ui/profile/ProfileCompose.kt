package com.bioos.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.listSaver
import com.bioos.data.profile.ProfileRepository
import com.bioos.data.profile.ProfileState
import com.bioos.domain.profile.Diet
import com.bioos.domain.profile.Equipment
import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.ProfileDraft
import com.bioos.domain.profile.UserProfile

/** Profil dla ekranów dostępnych dopiero po onboardingu; null tylko na ułamek sekundy przy starcie. */
@Composable
fun ProfileRepository.collectProfile(): UserProfile? {
    val s by state.collectAsState()
    return (s as? ProfileState.Ready)?.profile
}

/** Zachowuje wpisany szkic formularza przy obrocie ekranu / odtworzeniu aktywności. */
val ProfileDraftSaver = listSaver<ProfileDraft, Any>(
    save = { d ->
        listOf(
            d.age, d.height, d.weight, d.targetWeight, d.goal?.name ?: "", d.pace,
            d.experience?.name ?: "", d.trainingDays ?: 0, d.equipment?.name ?: "", d.injuries,
            d.diet?.name ?: "", d.lactoseFree, d.maxCookMinutes, d.hrMax,
            d.allergies, d.wontEat, d.dislikes,
            d.priorityStrength ?: -1, d.priorityZone2 ?: -1, d.priorityIntervals ?: -1,
            d.sex?.name ?: "", d.smallSteps.name, d.safetyAck
        )
    },
    restore = { l ->
        ProfileDraft(
            age = l[0] as String,
            height = l[1] as String,
            weight = l[2] as String,
            targetWeight = l[3] as String,
            goal = Goal.entries.firstOrNull { it.name == l[4] },
            pace = l[5] as String,
            experience = Experience.entries.firstOrNull { it.name == l[6] },
            trainingDays = (l[7] as Int).takeIf { it != 0 },
            equipment = Equipment.entries.firstOrNull { it.name == l[8] },
            injuries = l[9] as String,
            diet = Diet.entries.firstOrNull { it.name == l[10] },
            lactoseFree = l[11] as Boolean,
            maxCookMinutes = l[12] as String,
            hrMax = l[13] as String,
            allergies = l[14] as String,
            wontEat = l[15] as String,
            dislikes = l[16] as String,
            priorityStrength = (l[17] as Int).takeIf { it >= 0 },
            priorityZone2 = (l[18] as Int).takeIf { it >= 0 },
            priorityIntervals = (l[19] as Int).takeIf { it >= 0 },
            sex = com.bioos.domain.profile.Sex.entries.firstOrNull { it.name == l[20] },
            smallSteps = com.bioos.domain.profile.SmallStepsChoice.entries.firstOrNull { it.name == l[21] } ?: com.bioos.domain.profile.SmallStepsChoice.AUTO,
            safetyAck = l[22] as Boolean
        )
    }
)
