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

    fun of(profile: UserProfile?): List<FoodExclusion> =
        if (profile == null) emptyList() else ExclusionKind.entries.flatMap { k -> profile.exclusions(k).map { FoodExclusion(kindText(k), it) } }
}
