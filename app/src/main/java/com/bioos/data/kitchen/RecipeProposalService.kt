package com.bioos.data.kitchen

import com.bioos.data.dishes.DishService
import com.bioos.data.dishes.LineStatus
import com.bioos.data.dishes.MatchedLine
import com.bioos.data.dishes.RecipeDraft
import com.bioos.data.dishes.RecipeImportService
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.kitchen.DiaryReader
import com.bioos.domain.kitchen.RecipeProposal
import com.bioos.domain.kitchen.RecipeProposalText
import com.bioos.domain.products.ProductSource

/** Wartości propozycji NA PORCJĘ policzone przez KOD z bazy produktów (DishCalc); [partial] = część składników bez danych, [aiEstimates] = liczba szacunków AI („!”). */
data class ProposalTotals(
    val servingKcal: Double, val servingProteinG: Double, val servingFatG: Double, val servingCarbsG: Double,
    val partial: Boolean, val aiEstimates: Int, val servingsAssumed: Boolean
) {
    fun text(): String = "Wartości na porcję liczy aplikacja z bazy produktów (nie AI): ok. ${servingKcal.toInt()} kcal • B ${servingProteinG.toInt()} g • T ${servingFatG.toInt()} g • W ${servingCarbsG.toInt()} g" +
        (if (servingsAssumed) " (liczba porcji nie była podana — policzono na całość)" else "") +
        (if (partial) " ! — część składników bez danych w bazie, wartości niepełne" else "") +
        (if (aiEstimates > 0) " ! — zawiera szacunki AI ($aiEstimates)" else "")
}

data class RemainingToday(val kcal: Int, val proteinG: Int)

/** Propozycja po dopasowaniu składników do bazy (drabina produktów z oznaczeniami „!”) i policzeniu wartości — to widzi UI. */
data class ProposalView(val proposal: RecipeProposal, val lines: List<MatchedLine>, val totals: ProposalTotals?, val numbersRemoved: Int = 0) {
    /** Składnik propozycji dla linii [i] (linie idą w kolejności składników; gdy liczby się różnią — po nazwie). */
    private fun ingredientFor(i: Int): com.bioos.domain.kitchen.ProposalIngredient? =
        if (lines.size == proposal.ingredients.size) proposal.ingredients.getOrNull(i)
        else lines.getOrNull(i)?.let { l -> proposal.ingredients.firstOrNull { com.bioos.domain.products.PolishText.fold(it.name) == com.bioos.domain.products.PolishText.fold(l.parsedName) } }

    /**
     * Przyprawa „do smaku” (model nie podał ilości ani jednostki, a nazwa to przyprawa / zioło z [com.bioos.domain.kitchen.Seasonings]), której nie
     * dopasowano do bazy albo bez gramów — nie blokuje zapisu przepisu ani dodania do szkicu; jest pomijana w składnikach i dopisywana do notatek
     * ([seasoningNote]). Główny składnik bez ilości („filet z dorsza”) NIE jest przyprawą: blokuje zapis i wymaga podania ilości.
     */
    fun isOptionalSeasoning(i: Int): Boolean {
        val l = lines.getOrNull(i) ?: return false
        if (l.ready) return false
        val ing = ingredientFor(i) ?: return false
        return ing.isSeasoningToTaste
    }

    /** Nazwy pominiętych przypraw „do smaku”. */
    val skippedSeasonings: List<String> get() = lines.indices.filter { isOptionalSeasoning(it) }.map { ingredientFor(it)?.name ?: lines[it].parsedName }

    /** Notatka o pominiętych przyprawach (do notatek przepisu) albo null. */
    fun seasoningNote(): String? = skippedSeasonings.takeIf { it.isNotEmpty() }?.let { "Do smaku (bez ilości, poza sumami): ${it.joinToString()}." }

    /** Wszystkie składniki mają produkt i gramy (można zapisać jako przepis); przyprawy „do smaku” bez dopasowania nie blokują. */
    val allReady: Boolean get() = lines.any { it.ready } && lines.indices.all { lines[it].ready || isOptionalSeasoning(it) }
    val unresolved: List<MatchedLine> get() = lines.filterIndexed { i, l -> !l.ready && !isOptionalSeasoning(i) }

    /** Przy każdym składniku: przeliczenie na gramy (gdy podano miarę), oznaczenia „!” (przybliżenie, szacunek AI, do potwierdzenia) i braki. */
    fun lineNotes(): List<String?> = lines.mapIndexed { i, l ->
        val unit = proposal.ingredients.getOrNull(i)?.unit?.lowercase()
        val g = if (l.grams != null && unit != null && unit !in setOf("g", "kg")) "≈ ${fmt(l.grams)} g" else null
        if (isOptionalSeasoning(i)) return@mapIndexed "(do smaku — poza sumami, w notatkach)"
        when (l.status) {
            LineStatus.MATCHED -> g?.let { "($it)" }
            LineStatus.APPROX -> "(${g ?: "przybliżone"} !)"
            LineStatus.AI_ESTIMATE -> "(${g?.plus(", ") ?: ""}szacunek AI !)"
            LineStatus.UNCONFIRMED -> "(${g?.plus(", ") ?: ""}do potwierdzenia !)"
            LineStatus.UNKNOWN -> "(brak w bazie)"
            LineStatus.NO_AMOUNT -> "(brak ilości — uzupełnij)"
            LineStatus.AMBIGUOUS -> "(kilka pasujących produktów)"
            LineStatus.EXCLUDED -> "(wykluczone w Profilu)"
        }
    }

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v).replace('.', ',')

    fun text(): String = RecipeProposalText.render(proposal, lineNotes(), totals?.text() ?: "Za mało danych z bazy, żeby policzyć wartości odżywcze tej propozycji.")
}

/** Narzędzia kodu potrzebne propozycji przepisu: dopasowanie składników, liczenie wartości, ile zostało na dziś. W testach — atrapa. */
interface ProposalTools {
    suspend fun draft(recipe: ParsedRecipe): RecipeDraft
    suspend fun totals(lines: List<MatchedLine>, servings: Int?): ProposalTotals?
    suspend fun remainingToday(): RemainingToday?
}

/** Implementacja produkcyjna: ta sama drabina produktów i te same przeliczniki miar co przy wklejonym przepisie; sumy liczy [DishCalc]. */
class DefaultProposalTools(
    private val importService: RecipeImportService,
    private val dishService: DishService,
    private val diary: DiaryReader,
    private val targets: () -> Pair<Int, Int>?       // cel dnia: kcal, białko (null = brak profilu)
) : ProposalTools {
    override suspend fun draft(recipe: ParsedRecipe): RecipeDraft = importService.draftFrom(recipe, "Propozycja AI — składniki dopasowane do Twojej bazy produktów.")

    override suspend fun totals(lines: List<MatchedLine>, servings: Int?): ProposalTotals? {
        val refs = lines.mapNotNull { it.ref() }
        if (refs.isEmpty()) return null
        val resolved = dishService.resolve(refs)
        return when (val c = DishCalc.compute(DishDraft("propozycja", resolved, null, portions = servings))) {
            is DishCalculation.Ok -> {
                val per = c.perPortion?.macros ?: c.totals.macros
                ProposalTotals(
                    per.kcal, per.proteinG, per.fatG, per.carbsG,
                    partial = lines.any { !it.ready }, aiEstimates = lines.count { it.product?.source == ProductSource.AI_ESTIMATE },
                    servingsAssumed = c.perPortion == null
                )
            }
            else -> null
        }
    }

    override suspend fun remainingToday(): RemainingToday? {
        val (kcal, protein) = targets() ?: return null
        val d = diary.today()
        return RemainingToday((kcal - d.kcal).coerceAtLeast(0), (protein - d.proteinG).coerceAtLeast(0))
    }
}
