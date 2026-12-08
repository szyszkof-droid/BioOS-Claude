package com.bioos.domain.products

import kotlin.math.abs

/** Łączy początek tabeli rozdzielony na dwa zdjęcia tego samego opakowania. */
internal object SplitLabelRows {
    private val amountHeader = Regex("""amount per (?:dose|serving)|per serving|na porcje|(?:na|w|per) 100\s*(?:g|ml)""")
    private val referenceHeader = Regex("""%?\s*(?:nrv|rws|dv)\s*%?""")
    private val amount = Regex("""(\d+(?:[.,]\d+)?)\s*(kcal|kj|g)?""")
    private val calorieName = Regex("""calories|kalorie""")

    private fun normalized(text: String) = PolishText.fold(text.trim()).trimEnd(':')
    private fun caption(line: PosLine) = normalized(line.text).filter { it.isLetterOrDigit() }

    fun match(names: List<PosLine>, amounts: List<PosLine>): LabelReading? {
        val head = names.singleOrNull { amountHeader.matches(normalized(it.text)) } ?: return null
        val otherHead = amounts.singleOrNull {
            val text = normalized(it.text)
            referenceHeader.matches(text) || text == normalized(head.text)
        } ?: return null

        val below = names.filter { it.cy > head.cy }.sortedBy { it.cy }
        val fields = below.takeWhile {
            val text = normalized(it.text)
            text.none(Char::isDigit) && LabelTable.fieldFor(text)?.let { f -> f.required } == true
        }
        if (fields.size < 2 || fields.distinctBy { LabelTable.fieldFor(normalized(it.text)) }.size != fields.size) return null
        val otherLines = amounts.filter { it.cy > otherHead.cy }.sortedBy { it.cy }

        // Dolna kotwica musi mieć rozpoznawalny, niepowtarzalny napis w obu kadrach.
        // Na walcowatym opakowaniu drugi kadr często zachowuje tylko koniec napisu.
        val tail = below.drop(fields.size)
        val anchors = otherLines.firstNotNullOfOrNull { line ->
            val suffix = caption(line)
            if (suffix.length < 8 || suffix.count(Char::isLetter) < 5) return@firstNotNullOfOrNull null
            val partner = tail.singleOrNull { caption(it).endsWith(suffix) } ?: return@firstNotNullOfOrNull null
            if (otherLines.count { caption(it) == suffix } == 1) partner to line else null
        } ?: return null
        val scale = (anchors.second.cy - otherHead.cy) / (anchors.first.cy - head.cy)
        val spacing = fields.zipWithNext { a, b -> b.cy - a.cy }.min() * scale
        val values = otherLines.takeWhile { it.cy < anchors.second.cy }
            .filter { amount.matches(normalized(it.text)) }
        val pairs = fields.map { line ->
            val y = otherHead.cy + (line.cy - head.cy) * scale
            // Mniej niż pół odstępu między wierszami. Dwie pasujące kolumny wykluczają odczyt.
            val found = values.singleOrNull { abs(it.cy - y) < spacing * 0.45f } ?: return null
            val name = normalized(line.text)
            val field = LabelTable.fieldFor(name) ?: return null
            val number = amount.matchEntire(normalized(found.text)) ?: return null
            val unit = number.groupValues[2]
            val value = when {
                unit.isEmpty() && calorieName.matches(name) -> "${number.groupValues[1]} kcal"
                field == LabelField.KCAL && unit in setOf("kj", "kcal") -> found.text
                field != LabelField.KCAL && unit == "g" -> found.text
                else -> return null
            }
            PairedRow(null, line.text, value, field, byOrder = true)
        }
        val text = pairs.joinToString("\n", prefix = head.text + "\n") { "${it.name} ${it.value}" }
        return LabelTable.parse(text).copy(pairs = pairs)
    }
}
