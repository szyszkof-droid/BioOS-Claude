package com.bioos.domain.cooking

import com.bioos.domain.products.PolishText

/** Only a routing decision for an opted-in conversation, after the local command parser. */
internal object CookingQuestions {
    private val opener = Regex(
        """^(?:(?:a|i) )?(?:czy|ile|jak(?:i|a|ie|iego|iej)?|czym|czego|kiedy|co|(?:w|na|do|z) (?:jakiej|jakim|ilu|ile|czym)) """
    )
    private val unsafe = Regex(
        """\b(?:nie|jednak|moze|anuluj|wylacz|zamknij|ustaw|skasuj|zapisz|zapisac|dziennik\w*|diet[aye]|cytuje|powiedzial\w*)\b"""
    )
    private val topic = Regex(
        """\b(?:zastapic|zamienic|zamiast|uzyc|dodac|pominac|przygotowac|przyprawic|wymieszac|mieszac|""" +
            """zagescic|rozrzedzic|(?:u|pod|za)?gotowac|(?:u|pod)?smazyc|(?:u|za)?piec|dusic|""" +
            """odcedzic|kroic|pokroic|podgrzac|schlodzic|podawac|podac|skladnik\w*|przepis\w*|""" +
            """porcj\w*|temperatur\w*|piekarnik\w*|minut\w*|gram\w*|lyzk\w*|szklank\w*)\b"""
    )
    private val preparation = Regex("""^(?:co (?:mam )?(?:teraz )?zrobic|ile (?:potrzebuje|potrzeba) \w+|czy (?:musze|mam|trzeba) ustawic (?:timer|minutnik|stoper))\b""")
    private val followUp = Regex("""^(?:(?:a|i) )?(?:ile (?:tego|wtedy|teraz)|czym jeszcze|co dalej|jak dlugo|jak to zrobic)\b""")

    fun accepts(raw: String, hasPrevious: Boolean, controller: CookingController): Boolean {
        val text = PolishText.fold(raw).trim().trimEnd('.', '?').replace(Regex("""\s+"""), " ")
        if (!opener.containsMatchIn(text) || unsafe.containsMatchIn(text)) return false
        if (text.any { it in "\"'„”«»:;!?" }) return false
        if (topic.containsMatchIn(text) || preparation.containsMatchIn(text)) return true
        if (hasPrevious && followUp.containsMatchIn(text)) return true
        // Short quantity questions may name just an ingredient from this recipe.
        if (!text.startsWith("ile ")) return false
        val words = PolishText.tokens(text)
        return controller.ingredients().any { item ->
            PolishText.tokens(item.name).any { name ->
                val stem = name.trimEnd('a', 'o', 'y', 'e')
                stem.length >= 3 && words.any { it == name || it == stem + "a" || it == stem + "y" }
            }
        }
    }
}
