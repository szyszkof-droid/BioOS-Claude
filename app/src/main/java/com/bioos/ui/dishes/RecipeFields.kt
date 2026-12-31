package com.bioos.ui.dishes

import android.os.Bundle
import androidx.core.os.bundleOf
import com.bioos.domain.dishes.QuantityParser

/** Odtworzenie po śmierci procesu. Nie pakuj do Bundle całego katalogu kandydatów. */
internal fun recipeFields(st: RecipeFormState): Bundle = with(st) {
    bundleOf(
        "editId" to (editId ?: 0L), "name" to name, "portions" to portions, "minutes" to minutes,
        "tags" to tags, "notes" to notes, "steps" to steps, "origin" to origin, "editable" to ingredientsEditable,
        "needsLoad" to needsLoad, "weight" to (cookedWeightG ?: 0.0), "mode" to recipeMode,
        "banner" to banner, "source" to source, "original" to original, "warnings" to ArrayList(warnings),
        "rejected" to ArrayList(rejected), "recipe" to recipe, "draft" to draftSaved,
        "temp" to tempC, "pieces" to pieces, "size" to lines.size
    ).apply {
        lines.forEachIndexed { index, l ->
            putBundle("line$index", bundleOf(
                "product" to (l.productId ?: 0L), "label" to l.label, "grams" to l.grams, "note" to l.note,
                "warn" to l.warn, "optional" to l.optional, "included" to l.included,
                "source" to l.source, "measure" to l.measure, "estimated" to l.estimated, "role" to l.role,
                "phrase" to l.phrase, "kind" to l.kind, "remembered" to l.remembered, "skipped" to l.skipped,
                "approved" to l.approved, "altQty" to l.altQty, "qtyOk" to l.qtyOk,
                "unlinked" to ArrayList(l.unlinkedAlts), "choices" to ArrayList(l.choiceNames)
            ))
        }
    }
}

internal fun readRecipeFields(data: Bundle): RecipeFormState = with(data) {
    RecipeFormState(
        editId = getLong("editId").takeIf { it > 0 }, name = getString("name").orEmpty(),
        portions = getString("portions").orEmpty(), minutes = getString("minutes").orEmpty(),
        tags = getString("tags").orEmpty(), notes = getString("notes").orEmpty(), steps = getString("steps").orEmpty(),
        origin = getString("origin").orEmpty(), ingredientsEditable = getBoolean("editable"),
        needsLoad = getBoolean("needsLoad"), cookedWeightG = getDouble("weight").takeIf { it > 0 },
        recipeMode = getBoolean("mode"), banner = getString("banner"), source = getString("source").orEmpty(),
        original = getString("original").orEmpty(), warnings = getStringArrayList("warnings").orEmpty(),
        rejected = getStringArrayList("rejected").orEmpty(), recipe = getBoolean("recipe"),
        draftSaved = getBoolean("draft"), tempC = getString("temp").orEmpty(), pieces = getString("pieces").orEmpty(),
        lines = List(getInt("size")) { index ->
            with(requireNotNull(getBundle("line$index"))) {
                val measure = getString("measure")
                val source = getString("source")
                val label = getString("label").orEmpty()
                FormLine(getLong("product").takeIf { it > 0 }, label, getString("grams").orEmpty(),
                    note = getString("note"), warn = getBoolean("warn"), optional = getBoolean("optional"),
                    included = getBoolean("included"), source = source, measure = measure, estimated = getBoolean("estimated"),
                    role = getString("role"), phrase = getString("phrase"), kind = getString("kind"),
                    remembered = getBoolean("remembered"), skipped = getBoolean("skipped"), approved = getBoolean("approved"),
                    altQty = getBoolean("altQty"), qtyOk = getBoolean("qtyOk"),
                    unlinkedAlts = getStringArrayList("unlinked").orEmpty(), choiceNames = getStringArrayList("choices").orEmpty(),
                    qty = listOfNotNull(measure, source, label).map(QuantityParser::parse).firstOrNull { it.hasAmount })
            }
        }
    )
}
