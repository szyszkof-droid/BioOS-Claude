package com.bioos.domain.dishes

import org.json.JSONArray
import org.json.JSONObject

/** Składniki dania zapisane w `saved_dishes.ingredientsJson`: odwołania do produktów (id) + nazwa i gramatura. Wartości odżywcze NIE są kopiowane. */
object IngredientsJson {
    fun encode(refs: List<IngredientRef>): String = JSONArray().also { arr ->
        refs.forEach { r ->
            arr.put(JSONObject().put("productId", r.productId ?: JSONObject.NULL).put("name", r.name).put("grams", r.grams))
        }
    }.toString()

    /** null = brak lub uszkodzony zapis (stare dania nie mają składników strukturalnych). */
    fun decode(json: String?): List<IngredientRef>? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                IngredientRef(
                    productId = if (o.isNull("productId")) null else o.getLong("productId"),
                    name = o.getString("name"),
                    grams = o.getDouble("grams")
                )
            }
        }.getOrNull()
    }
}
