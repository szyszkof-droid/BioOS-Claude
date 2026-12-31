package com.bioos.ui.cooking

import android.os.Bundle
import androidx.compose.runtime.saveable.Saver
import com.bioos.domain.cooking.CookingController
import com.bioos.domain.cooking.CookingTimer
import com.bioos.domain.dishes.RecipeSnapshot

/** Przechowujemy pierwotny czas uruchomienia. Alarm już istnieje w systemie. */
internal fun controllerSaver(recipe: RecipeSnapshot) = Saver<CookingController, Bundle>(
    save = { controller ->
        Bundle().apply {
            putInt("recipe", recipe.hashCode())
            putInt("step", controller.stepIndex)
            putBoolean("ingredients", controller.showingIngredients)
            putBoolean("started", controller.startedCooking)
            putInt("portions", controller.portions ?: 0)
            putLongArray("clocks", controller.timers.flatMap {
                listOf(it.id.toLong(), it.stepNumber?.toLong() ?: 0L, it.startedAtMs, it.durationMs)
            }.toLongArray())
        }
    },
    restore = { data ->
        if (data.getInt("recipe") != recipe.hashCode()) null
        else CookingController(recipe).apply {
            val timers = data.getLongArray("clocks")?.toList().orEmpty().chunked(4).mapNotNull { values ->
                if (values.size != 4) return@mapNotNull null
                val step = values[1].toInt().takeIf { it > 0 }
                CookingTimer(values[0].toInt(), step?.let { "Krok $it" } ?: "Minutnik", step, values[2], values[3])
            }
            restore(data.getInt("step"), data.getInt("portions"), timers,
                data.getBoolean("ingredients", showingIngredients),
                data.getBoolean("started", startedCooking))
        }
    }
)
