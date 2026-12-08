package com.bioos.domain.dishes

import org.json.JSONArray
import org.json.JSONObject

/** Składnik dania w eksporcie: produkt wskazany kodem kreskowym albo nazwą i marką (identyfikatory baz na różnych telefonach są różne). */
data class ExportIngredient(val name: String, val brand: String?, val barcode: String?, val grams: Double)

/** Danie albo przepis w pliku „Baza produktów”. Sum NIE zapisujemy — po imporcie liczy je [DishCalc] z produktów (jedna logika sum). */
data class DishExport(
    val name: String,
    val ingredients: List<ExportIngredient>,
    val cookedWeightG: Double?,
    val portions: Int?,
    val meta: RecipeMeta,
    val favorite: Boolean
)

object DishExportJson {
    fun encode(d: DishExport): JSONObject = JSONObject().apply {
        put("name", d.name)
        put("ingredients", JSONArray().apply {
            d.ingredients.forEach { i ->
                put(JSONObject().put("name", i.name).put("grams", i.grams).apply { i.brand?.let { put("brand", it) }; i.barcode?.let { put("barcode", it) } })
            }
        })
        d.cookedWeightG?.let { put("cookedWeightG", it) }
        d.portions?.let { put("portions", it) }
        put("steps", JSONArray(d.meta.steps)); d.meta.prepMinutes?.let { put("prepMinutes", it) }
        put("notes", d.meta.notes); put("tags", JSONArray(d.meta.tags)); put("origin", d.meta.origin); put("favorite", d.favorite)
    }

    /** null = niepoprawny wpis (brak nazwy, składników albo gramatur). */
    fun decode(o: JSONObject): DishExport? {
        val name = o.optString("name").trim().ifEmpty { return null }
        val arr = o.optJSONArray("ingredients") ?: return null
        val ings = (0 until arr.length()).mapNotNull { k ->
            val j = arr.optJSONObject(k) ?: return@mapNotNull null
            val g = j.optDouble("grams", Double.NaN).takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            val n = j.optString("name").trim().ifEmpty { return@mapNotNull null }
            ExportIngredient(n, j.optString("brand").takeIf { it.isNotBlank() }, j.optString("barcode").takeIf { it.isNotBlank() }, g)
        }
        if (ings.isEmpty() || ings.size != arr.length()) return null
        val steps = o.optJSONArray("steps")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        val tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).joinToString(",") { a.optString(it) } } ?: ""
        val origin = o.optString("origin").takeIf { it in setOf(DishOrigin.MANUAL, DishOrigin.CHAT, DishOrigin.PASTE) } ?: DishOrigin.MANUAL
        return DishExport(
            name = name, ingredients = ings,
            cookedWeightG = if (o.has("cookedWeightG")) o.optDouble("cookedWeightG").takeIf { it.isFinite() && it > 0.0 } else null,
            portions = if (o.has("portions")) o.optInt("portions").takeIf { it > 0 } else null,
            meta = RecipeMeta(RecipeMetaCodec.decodeSteps(steps.joinToString("\n")), if (o.has("prepMinutes")) o.optInt("prepMinutes").takeIf { it > 0 } else null, o.optString("notes"), RecipeMetaCodec.parseTags(tags), origin),
            favorite = o.optBoolean("favorite", false)
        )
    }
}
