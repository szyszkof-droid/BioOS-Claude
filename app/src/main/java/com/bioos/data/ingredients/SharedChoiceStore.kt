package com.bioos.data.ingredients

import android.content.Context
import com.bioos.domain.ingredients.ChoiceStore
import com.bioos.domain.ingredients.RememberedChoice
import org.json.JSONArray
import org.json.JSONObject

/** Pamięć wyborów składników w SharedPreferences (lokalnie, JSON); odporna na uszkodzony zapis (pusty wynik zamiast awarii). */
class SharedChoiceStore(context: Context) : ChoiceStore {
    private val prefs = context.applicationContext.getSharedPreferences("ingredient_choices", Context.MODE_PRIVATE)

    override fun all(): List<RememberedChoice> = runCatching {
        val arr = JSONArray(prefs.getString("items", "[]") ?: "[]")
        (0 until arr.length()).map { i -> arr.getJSONObject(i).let { RememberedChoice(it.getString("k"), it.getString("r"), it.getString("n"), it.getString("p")) } }
    }.getOrDefault(emptyList())

    private fun write(list: List<RememberedChoice>) {
        val arr = JSONArray(); list.forEach { arr.put(JSONObject().put("k", it.phraseKey).put("r", it.productRef).put("n", it.productName).put("p", it.phrase)) }
        runCatching { prefs.edit().putString("items", arr.toString()).apply() }
    }

    override fun put(choice: RememberedChoice) = synchronized(prefs) { write(all().filter { it.phraseKey != choice.phraseKey } + choice) }
    override fun remove(phraseKey: String) = synchronized(prefs) { write(all().filter { it.phraseKey != phraseKey }) }
    override fun clear() = synchronized(prefs) { write(emptyList()) }
    override fun removeUnchanged(snapshot: List<RememberedChoice>): Int = synchronized(prefs) {
        val before = all()
        val remaining = before - snapshot.toSet()
        if (remaining.size != before.size) write(remaining)
        before.size - remaining.size
    }
}
