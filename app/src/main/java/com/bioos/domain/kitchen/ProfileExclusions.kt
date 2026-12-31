package com.bioos.domain.kitchen

import com.bioos.domain.profile.ExclusionKind
import com.bioos.domain.profile.UserProfile

/** Wykluczenia z Profilu (alergie, „nie jem”, „nie lubię”) jako twarde filtry Kuchni Live. */
object ProfileExclusions {
    private fun kindText(k: ExclusionKind) = when (k) {
        ExclusionKind.ALLERGY -> "alergia"
        ExclusionKind.WONT_EAT -> "nie jem"
        ExclusionKind.DISLIKE -> "nie lubię"
    }

    fun of(profile: UserProfile?): List<FoodExclusion> = buildList {
        if (profile == null) return@buildList
        for (k in ExclusionKind.entries) profile.exclusions(k).forEach { add(FoodExclusion(kindText(k), it)) }
        if (profile.lactoseFree) add(FoodExclusion("bez laktozy", "laktoza"))
    }

    /** Preferencje menu ograniczają propozycje, nie historię faktycznego spożycia. */
    fun forSuggestions(profile: UserProfile?): List<FoodExclusion> = buildList {
        addAll(of(profile))
        if (profile?.diet == com.bioos.domain.profile.Diet.VEGETARIAN) {
            add(FoodExclusion("dieta wegetariańska", "mięso"))
            add(FoodExclusion("dieta wegetariańska", "ryby"))
        }
    }
}
