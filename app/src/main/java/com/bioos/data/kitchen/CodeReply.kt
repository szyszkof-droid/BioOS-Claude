package com.bioos.data.kitchen

import com.bioos.domain.kitchen.DraftLine
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import java.util.Locale

/**
 * Faza 2 z KODU (decyzja 101): gdy wynik narzędzi jest JEDNOZNACZNY (same dodania/usunięcia/zmiany ilości zakończone powodzeniem), odpowiedź końcową składa kod
 * (forma bezosobowa, wartości kcal/B/T/W liczone z bazy), bez drugiego wywołania modelu. Pytania, wątpliwości, błędy i wszystko inne nadal idzie do modelu.
 */
object CodeReply {
    private val PL = Locale.forLanguageTag("pl-PL")
    private fun n1(v: Double) = if (Math.abs(v - Math.round(v)) < 0.05) Math.round(v).toString() else String.format(PL, "%.1f", v)

    /** Dodanie znanego produktu BEZ ILOŚCI (pole ilości w aplikacji) — wynik jednoznaczny, odpowiedź z kodu. */
    private fun isNeedAmount(l: ActionLine, allowed: Boolean = true) = allowed && l.call is ToolCall.AddIngredient && l.result is ToolResult.NeedAmount && (l.result as ToolResult.NeedAmount).product != null

    private fun isPlainSuccess(l: ActionLine, codeResolved: Boolean = false): Boolean {
        if (isNeedAmount(l, codeResolved)) return true
        val r = l.result as? ToolResult.Ok ?: return false
        val c = l.call ?: return false
        if (c !is ToolCall.AddIngredient && c !is ToolCall.RemoveIngredient && c !is ToolCall.ChangeAmount) return false
        if (r.message.contains('?')) return false                      // pytanie w treści (np. waga sztuki, ilość) — model
        if (c is ToolCall.AddIngredient && r.origin == null) return false
        return true
    }

    /**
     * @param newLines linie szkicu DODANE przez te polecenia (ostatnie k pozycji po wykonaniu, k = liczba dodań), z produktem do policzenia wartości
     * @param openQueue liczba pozycji czekających na rozstrzygnięcie (po wykonaniu)
     * @param codeResolved polecenia dodania wymyślił KOD (model nic nie wywołał, a słowo jest znanym produktem): dodanie BEZ ILOŚCI to wtedy wynik jednoznaczny; gdy polecenie dał model, brak ilości nadal idzie do modelu
     * @return tekst odpowiedzi albo null, gdy wynik nie jest jednoznaczny (wtedy odpowiada model)
     */
    fun compose(lines: List<ActionLine>, newLines: List<DraftLine>, openQueue: Int, codeResolved: Boolean = false): String? {
        if (lines.isEmpty() || !lines.all { isPlainSuccess(it, codeResolved) }) return null
        val adds = lines.filter { it.call is ToolCall.AddIngredient }
        if (adds.isNotEmpty() && (newLines.size != adds.size || newLines.withIndex().any { (i, d) -> d.product == null || (d.needsAmount && !isNeedAmount(adds[i], codeResolved)) })) return null
        val parts = ArrayList<String>()
        var next = 0
        for (l in lines) when (l.call) {
            is ToolCall.AddIngredient -> if (isNeedAmount(l, codeResolved)) {
                val d = newLines[next++]
                parts += "Dodano do szkicu bez ilości: ${d.product!!.displayName}.\nPodaj ilość w polu przy składniku (gramy, ml, łyżka, szt.)."
            } else {
                val d = newLines[next++]; val p = d.product!!; val f = d.grams / 100.0; val nu = p.nutrients
                val ai = if (p.isUnconfirmedAiEstimate) " !" else ""
                // linia 1 bez liczb (tak czyta ją głos), linia 2 z ilością i wartościami z bazy
                parts += "Dodano do szkicu: ${p.displayName}.\n${n1(d.grams)} g — ${Math.round(nu.kcal * f)} kcal, B ${n1(nu.proteinG * f)} g, T ${n1(nu.fatG * f)} g, W ${n1(nu.carbsG * f)} g$ai"
            }
            else -> parts += l.message.trim()
        }
        if (openQueue > 0 && lines.none { isNeedAmount(it, codeResolved) }) parts += "Do uzupełnienia: $openQueue."
        return parts.joinToString("\n")
    }
}
