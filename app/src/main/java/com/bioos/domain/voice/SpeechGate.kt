package com.bioos.domain.voice

import com.bioos.domain.kitchen.SpeechEdits

/**
 * Bramka dodań z mowy (decyzja użytkownika 2026-11-25, po teście na telefonie: cudza mowa dodawała pozycje, np. „A też te” → „Test”). Rozpoznany tekst idzie do asystenta tylko, gdy:
 *  - ma czasownik polecenia (dodaj, wpisz, zjadłem/zjadłam, mam, usuń, popraw…) albo to poprawka/usunięcie ([SpeechEdits]) albo pytanie „ile to razem”, albo
 *  - zawiera ILOŚĆ i ZNANY PRODUKT („2 jajka”, „sto gramów twarogu”);
 *  - sam ZNANY produkt („jajka”, „Jogurt Bieluch”) albo sama ilość („dwa”, „200 g”) przechodzą — do szkicu jako „BEZ ILOŚCI” / „do uzupełnienia”, z oznaczeniem „z mowy” i do cofnięcia („Cofnij z mowy”) — decyzja 98 (wycofanie zmiany z 2026-11-25).
 *  - NIEPEWNE tylko: brak rozpoznanego produktu albo brak treści.
 * Reszta to NIEPEWNE: nie trafia do szkicu, tylko do „Pominięte (niepewne)” z przyciskiem „Dodaj jednak” (nie ciche ignorowanie).
 * Formy 1. osoby liczby mnogiej („dodajemy”, „weźcie”) NIE są poleceniem (programy kulinarne).
 */
object SpeechGate {
    enum class Verdict { COMMAND, QUANTITY_AND_PRODUCT, INCOMPLETE, UNSURE }

    private const val L = "(?<![\\p{L}])"
    private const val R = "(?![\\p{L}])"
    private val VERB = Regex("(?i)$L(dodaj|dodaję|dodaje|dodam|dodał(?:em|am)|dorzuć|dorzuc|dorzucam|dołóż|dolóż|wpisz|wpisuję|zapisz|wrzuć|wrzuc|wlej|zjadł(?:em|am)|zjadl(?:em|am)|zjem|zjadł(?:bym|abym)|mam|miał(?:em|am)|usuń|usun|skasuj|wyrzuć|wyrzuc|popraw|zamień|zamien|podmień|podmien|zmień|zmien|zamiast|pokaż|pokaz|podaj|ile)$R")
    private val QUANTITY = Regex("(?i)(\\d|$L(pół|polowa|połowa|jeden|jedna|jedno|dwa|dwie|trzy|cztery|pięć|sześć|siedem|osiem|dziewięć|dziesięć|sto|dwieście|trzysta|czterysta|pięćset|kilka|szklanka|szklanki|szklankę|łyżka|łyżki|łyżkę|łyżeczka|łyżeczki|łyżeczkę|gram|gramy|gramów|g|dag|dkg|kg|ml|litr|sztuka|sztuki|sztuk|plasterek|plasterki|plasterków|kromka|kromki|kromek|garść|szczypta)$R)")
    private val ONLY_QUANTITY = Regex("(?i)^[\\s\\d.,%]*(?:(?:pół|polowa|połowa|jeden|jedna|jedno|dwa|dwie|trzy|cztery|pięć|sześć|siedem|osiem|dziewięć|dziesięć|sto|dwieście|trzysta|czterysta|pięćset|kilka|szklanka|szklanki|szklankę|łyżka|łyżki|łyżkę|łyżeczka|łyżeczki|łyżeczkę|gram|gramy|gramów|g|dag|dkg|kg|ml|litr|sztuka|sztuki|sztuk|plasterek|plasterki|kromka|kromki|i)[\\s.,]*)*$")

    /** [isKnownProduct] = czy słowo (np. „jajka”, „twarogu”) pasuje do nazwy, aliasu albo marki produktu w bazie użytkownika. */
    fun classify(text: String, isKnownProduct: (String) -> Boolean): Verdict {
        val t = text.trim()
        if (t.isEmpty()) return Verdict.UNSURE
        if (SpeechEdits.parse(t) != null || VERB.containsMatchIn(t)) return Verdict.COMMAND
        val words = Regex("\\p{L}+").findAll(t).map { it.value }.toList()
        val known = words.filter { it.length >= 3 && isKnownProduct(it) }
        val hasQuantity = QUANTITY.containsMatchIn(t)
        if (hasQuantity && known.isNotEmpty()) return Verdict.QUANTITY_AND_PRODUCT
        if (ONLY_QUANTITY.matches(t) && t.any { it.isLetterOrDigit() }) return Verdict.INCOMPLETE                 // sama ilość: „dwa”, „200 g”
        if (words.isNotEmpty() && words.size <= 3 && words.all { it.length >= 3 && isKnownProduct(it) }) return Verdict.INCOMPLETE   // sam znany produkt: „jajka”, „Jogurt Bieluch”
        return Verdict.UNSURE
    }
}
