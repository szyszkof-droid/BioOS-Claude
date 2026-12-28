package com.bioos.domain.nutrition

import com.bioos.data.db.NutritionLogEntity
import kotlin.math.roundToInt

/**
 * Edycja wpisu dziennika BEZ AI: zmiana zjedzonej ilości (gramy albo porcje) przelicza kcal, makro i mikro PROPORCJONALNIE z wartości wpisu.
 * Ilość odczytujemy z opisu zapisanego przez silnik dań („Sernik (425 g z 425 g ~)” albo „Zupa (2 z 4 porcji)”); część „z ilu” nigdy nie jest edytowana.
 * Wpis bez takiego opisu (np. ręczny) nie ma ilości do przeliczenia — wtedy zostaje edycja nazwy i liczb kcal/makro.
 */
object LogEdit {
    enum class Unit { GRAMS, PORTIONS }
    enum class Style { PARENS, COLON }

    /** [name] = nazwa przed nawiasem/dwukropkiem, [amount] = zjedzone, [rest] = część „z ilu” (np. „z 425 g ~”) — pokazywana, nie edytowana. */
    data class Parsed(val name: String, val amount: Double, val unit: Unit, val rest: String, val style: Style = Style.PARENS)

    private val GRAMS = Regex("""^(.*) \((\d+(?:[.,]\d+)?) g( z .*| ~)?\)$""")
    private val PORTIONS = Regex("""^(.*) \((\d+(?:[.,]\d+)?)( z \d+(?:[.,]\d+)? porcji.*)\)$""")
    private val COLON_GRAMS = Regex("""^(.+?):\s*(\d+(?:[.,]\d+)?)\s*g$""")

    fun parse(description: String): Parsed? {
        val d = description.trim()
        PORTIONS.matchEntire(d)?.let { return Parsed(it.groupValues[1], it.groupValues[2].replace(',', '.').toDouble(), Unit.PORTIONS, it.groupValues[3].trim(), Style.PARENS) }
        GRAMS.matchEntire(d)?.let { return Parsed(it.groupValues[1], it.groupValues[2].replace(',', '.').toDouble(), Unit.GRAMS, it.groupValues[3].trim(), Style.PARENS) }
        COLON_GRAMS.matchEntire(d)?.let { return Parsed(it.groupValues[1].trim(), it.groupValues[2].replace(',', '.').toDouble(), Unit.GRAMS, "", Style.COLON) }
        return null
    }

    fun fmt(v: Double): String = if (v.isFinite())
        java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString().replace('.', ',')
    else v.toString()

    fun describe(p: Parsed, name: String = p.name, amount: Double = p.amount): String {
        if (p.style == Style.COLON && p.unit == Unit.GRAMS && p.rest.isEmpty()) {
            return "$name: ${fmt(amount)} g"
        }
        val unit = if (p.unit == Unit.GRAMS) " g" else ""
        val rest = if (p.rest.isEmpty()) "" else " ${p.rest}"
        return "$name (${fmt(amount)}$unit$rest)"
    }

    /** Wynik: nowy wpis albo komunikat błędu (bez zmian). Ilość musi być > 0 i nie większa niż 10 000. */
    sealed class Result { data class Ok(val log: NutritionLogEntity) : Result(); data class Error(val message: String) : Result() }

    fun rescale(log: NutritionLogEntity, newAmount: Double, newName: String? = null): Result {
        val p = parse(log.mealDescription) ?: return Result.Error("Ten wpis nie ma zapisanej ilości — popraw tylko nazwę albo liczby.")
        if (!newAmount.isFinite() || newAmount <= 0.0) return Result.Error("Podaj ilość większą od 0.")
        if (newAmount > 10_000.0) return Result.Error("Ilość jest zbyt duża (max 10 000).")
        if (!p.amount.isFinite() || p.amount <= 0.0) return Result.Error("Wpis ma ilość 0 — nie da się przeliczyć.")
        val r = newAmount / p.amount
        if (!r.isFinite()) return Result.Error("Podaj prawidłową ilość.")
        fun i(v: Int) = (v * r).roundToInt()
        val scaled = log.copy(
            mealDescription = describe(p, name = newName?.trim()?.ifEmpty { null } ?: p.name, amount = newAmount),
            calories = i(log.calories), proteinG = i(log.proteinG), fatG = i(log.fatG), carbsG = i(log.carbsG), fiberG = i(log.fiberG),
            potassiumMg = i(log.potassiumMg), magnesiumMg = i(log.magnesiumMg), sodiumMg = i(log.sodiumMg),
            zincMg = ((log.zincMg * r * 100).roundToInt() / 100.0).toFloat(), seleniumMcg = i(log.seleniumMcg),
            vitaminDIu = i(log.vitaminDIu), omega3Mg = i(log.omega3Mg),
            microExtra = scaleExtra(log.microExtra, r), needsAiSync = false,
            ingredientsJson = scaleIngredients(log.ingredientsJson, r)
        )
        val labelKcal = DiaryEnergy.original(log)
        return Result.Ok(if (labelKcal == null) scaled else DiaryEnergy.fromMacros(scaled.copy(calories = i(labelKcal))))
    }

    /** Sama zmiana nazwy (bez zmiany ilości i liczb). */
    fun rename(log: NutritionLogEntity, newName: String): NutritionLogEntity {
        val name = newName.trim().ifEmpty { return log }
        val p = parse(log.mealDescription)
        return log.copy(mealDescription = if (p != null) describe(p, name = name) else name)
    }

    /** Składniki wpisu (v35) skalują się razem z ilością, żeby późniejsza edycja składników nie wracała do starej gramatury; null/uszkodzone zostaje bez zmian. */
    fun scaleIngredients(json: String?, r: Double): String? {
        val refs = com.bioos.domain.dishes.IngredientsJson.decode(json) ?: return json
        return com.bioos.domain.dishes.IngredientsJson.encode(refs.map { it.copy(grams = it.grams * r) })
    }

    private fun scaleExtra(extra: String, r: Double): String =
        com.bioos.domain.micro.MicroCodec.encodeValues(com.bioos.domain.micro.MicroCodec.decodeValues(extra).mapValues { it.value * r })
}
