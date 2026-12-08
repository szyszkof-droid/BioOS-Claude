package com.bioos.ui.newui

import com.bioos.data.kitchen.Question
import com.bioos.data.kitchen.targetNames
import com.bioos.domain.kitchen.DraftLine
import com.bioos.domain.kitchen.EggSize
import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingState
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.voice.Unsure

/** Liczba do wyświetlenia (całkowita bez ułamka, inaczej jedno miejsce po przecinku). */
internal fun fmt(v: Double): String = if (Math.abs(v - Math.round(v)) < 0.05) Math.round(v).toString() else String.format(java.util.Locale.forLanguageTag("pl-PL"), "%.1f", v)

/** Stały pasek „Usłyszano N · w szkicu M · do potwierdzenia K” — liczony ze stanu (nie z tekstu odpowiedzi). */
data class KitchenCounters(val heard: Int, val inDraft: Int, val toConfirm: Int) {
    val visible: Boolean get() = heard > 0 || inDraft > 0 || toConfirm > 0
    /** Bez wypowiedzi z sesji (wpis z klawiatury) pomijamy „Usłyszano”. */
    fun text(): String = (if (heard > 0) "Usłyszano $heard · " else "") + "w szkicu $inDraft · do potwierdzenia $toConfirm"

    companion object {
        /** [heard] = wypowiedzi z sesji; w szkicu = pozycje rozstrzygnięte (znany produkt i ilość); do potwierdzenia = otwarte i pominięte pozycje + pominięte wypowiedzi + pytania o wagę sztuki. */
        fun of(heard: Int, lines: List<DraftLine>, pending: List<PendingItem>, unsure: Int, pieceWeightQuestions: Int = 0): KitchenCounters =
            KitchenCounters(
                heard = heard,
                inDraft = lines.count { it.known && !it.needsAmount },
                toConfirm = pending.count { it.open || it.status == PendingStatus.SKIPPED } + unsure + pieceWeightQuestions
            )
    }
}

/** Co trafia do sekcji „Do potwierdzenia”: każda pozycja ma powód (status) i jedną akcję (karta w UI). */
sealed class ConfirmCard {
    data class Line(val item: PendingItem) : ConfirmCard()
    data class SkippedUtterance(val item: Unsure) : ConfirmCard()
    data class PieceWeight(val question: Question.PieceWeight) : ConfirmCard()
    /** Pytania, które nie mają własnej pozycji w kolejce (marka, alternatywa, nieznany produkt…): zwykła karta pytania. */
    data class Other(val question: Question) : ConfirmCard()
}

object ConfirmModel {
    /**
     * Zbiera karty „Do potwierdzenia”. Pytania wyboru (Choose / ChooseOnline), które dotyczą otwartej pozycji kolejki, są już pokryte kartą pozycji (te same opcje) — nie dublujemy ich.
     * Kolejność: pozycje kolejki (otwarte, potem pominięte), pominięte wypowiedzi, pytania o wagę sztuki, pozostałe pytania.
     */
    fun build(pending: List<PendingItem>, questions: List<Question>, unsure: List<Unsure>): List<ConfirmCard> {
        val active = pending.filter { it.open || it.status == PendingStatus.SKIPPED }
            .sortedWith(compareBy<PendingItem>({ if (it.open) 0 else 1 }, { -it.kcalShare }, { it.id }))
        val openKeys = pending.filter { it.open }.map { PendingState.key(it.name) }.toSet()
        val cards = ArrayList<ConfirmCard>()
        active.forEach { cards += ConfirmCard.Line(it) }
        unsure.forEach { cards += ConfirmCard.SkippedUtterance(it) }
        questions.filterIsInstance<Question.PieceWeight>().forEach { cards += ConfirmCard.PieceWeight(it) }
        questions.filter { q -> q !is Question.PieceWeight && !coveredByPending(q, openKeys) }.forEach { cards += ConfirmCard.Other(it) }
        return cards
    }

    private fun coveredByPending(q: Question, openKeys: Set<String>): Boolean = (q is Question.Choose || q is Question.ChooseOnline) && q.targetNames().any { PendingState.key(it) in openKeys }

    /** Wagi jajek w oznaczeniu UE wg danych USDA (pozycja 171287, bez skorupki): tylko dla produktu-jajka; inaczej null = pole liczbowe. */
    fun eggChips(productName: String): List<Pair<String, Double>>? {
        val n = com.bioos.domain.products.PolishText.fold(productName)
        if (!(n.contains("egg") || n.contains("jajk") || n.contains("jajo"))) return null
        return listOf(EggSize.US_MEDIUM, EggSize.US_LARGE, EggSize.US_XL, EggSize.US_JUMBO).map { "${it.eu} ${it.grams.toInt()} g" to it.grams }
    }

    /** Czy pozycja szkicu jest „z mowy” — kolejność i dopasowanie jak dotychczas robi `rememberSpeechLines` (tu tylko etykieta). */
    fun statusLabel(item: PendingItem): String = when (item.status) {
        PendingStatus.NEEDS_CHOICE -> "do wyboru"
        PendingStatus.NEEDS_AMOUNT -> "brak ilości"
        PendingStatus.UNKNOWN -> "nieznany produkt"
        PendingStatus.SKIPPED -> "pominięta"
        PendingStatus.RESOLVED -> "rozstrzygnięta"
    }

    /** Powód widoczny przy karcie (jedna linia). */
    fun reason(item: PendingItem): String? = when (item.status) {
        PendingStatus.NEEDS_CHOICE -> "Wybierz produkt. Nic nie jest zaznaczone."
        PendingStatus.NEEDS_AMOUNT -> "Podaj ilość (gramy)."
        PendingStatus.UNKNOWN -> "Nie znaleziono produktu — wpisz inny albo zeskanuj kod."
        PendingStatus.SKIPPED -> "Pominięta — przywróć albo usuń ze szkicu."
        PendingStatus.RESOLVED -> null
    }
}
