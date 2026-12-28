package com.bioos.ui.nutrition

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Żądanie żyje tylko w obrębie tego samego dnia, zdjęcia i opisu. */
internal class MealReview(
    private val dao: BioDao,
    private val day: String,
    private val busy: MutableState<Boolean>,
    private val status: MutableState<String>,
    private val scope: CoroutineScope
) {
    private data class Preview(
        val entry: NutritionLogEntity,
        val restrictions: List<FoodExclusion>,
        val conflict: FoodExclusion?,
        val current: () -> Boolean,
        val onSaved: () -> Unit
    )
    private var preview by mutableStateOf<Preview?>(null)
    private var work: Job? = null
    private var live = true

    private fun runOnce(block: suspend () -> Unit) {
        if (!live || busy.value) return
        busy.value = true
        work = scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (live) status.value = "Nie udało się dokończyć operacji. Sprawdź dziennik przed ponowieniem."
            } finally {
                if (live) busy.value = false
            }
        }
    }

    fun request(
        description: String,
        current: () -> Boolean,
        onSaved: () -> Unit,
        policy: com.bioos.core.ai.MealPolicy? = null,
        estimate: suspend () -> NutritionLogEntity?
    ) {
        if (preview != null || !current()) return
        runOnce {
            val entry = estimate()
            if (!live || !current()) return@runOnce
            if (entry == null || entry.dayKey != day || entry.id != 0L) {
                status.value = "Brak wyniku dla tej porcji. Sprawdź opis i spróbuj ponownie."
                return@runOnce
            }
            val restrictions = dao.mealRestrictions()
            val conflict = ExclusionFilter.match(listOf(description, entry.mealDescription), restrictions)
            if (policy != null && (restrictions != policy.restrictions || conflict != null ||
                    !policy.accepts(description, entry.mealDescription))) {
                status.value = "Propozycja nie pasuje do aktualnego profilu. Sprawdź skład i przygotowanie."
                return@runOnce
            }
            if (live && current()) preview = Preview(entry, restrictions, conflict, current, onSaved)
        }
    }

    fun close() {
        live = false
        if (work?.isActive == true) {
            work?.cancel()
            busy.value = false
        }
        preview = null
    }

    @Composable fun Dialog() {
        val p = preview ?: return
        val e = p.entry
        AlertDialog(
            onDismissRequest = { if (!busy.value) preview = null },
            title = { Text("Sprawdź szacunek przed zapisem") },
            text = { Text(buildString {
                appendLine(e.mealDescription)
                appendLine("${e.calories} kcal · białko ${e.proteinG} g · tłuszcz ${e.fatG} g · węglowodany ${e.carbsG} g")
                if (p.conflict != null) appendLine(ExclusionFilter.warning(p.conflict))
                if (p.restrictions.isNotEmpty()) appendLine("Opis nie potwierdza pełnego składu. Zapis dotyczy tylko faktycznego spożycia.")
            }) },
            dismissButton = { TextButton(enabled = !busy.value, onClick = { preview = null }) { Text("Wróć") } },
            confirmButton = {
                TextButton(enabled = !busy.value, onClick = {
                    if (preview === p && p.current()) {
                        preview = null
                        runOnce {
                            val saved = dao.insertReviewedMeal(e, p.restrictions)
                            if (live && p.current()) {
                                if (saved) {
                                    status.value = "Dodano ${e.mealDescription} (${e.calories} kcal)."
                                    p.onSaved()
                                } else status.value = "Profil się zmienił. Sprawdź posiłek ponownie."
                            }
                        }
                    }
                }) { Text(if (p.conflict == null) "Zapisz w dzienniku" else "Zjadłem mimo ostrzeżenia") }
            }
        )
    }
}

@Composable
internal fun mealReview(
    dao: BioDao, day: String, busy: MutableState<Boolean>, status: MutableState<String>,
    vararg inputs: Any?
): MealReview {
    val scope = rememberCoroutineScope()
    val review = remember(dao, day, busy, *inputs) { MealReview(dao, day, busy, status, scope) }
    DisposableEffect(review) { onDispose { review.close() } }
    review.Dialog()
    return review
}
