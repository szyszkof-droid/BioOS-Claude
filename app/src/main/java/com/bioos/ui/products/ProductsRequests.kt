package com.bioos.ui.products

import kotlinx.coroutines.flow.MutableStateFlow
import com.bioos.domain.dishes.MealType

/** Akcja do wykonania po wejściu na ekran Produkty (np. z FAB-ów Diety): SCAN = uruchom skaner (przez tę samą bramkę zgody na aparat), SEARCH = aktywne pole wyszukiwania. Konsumuje ją [ProductsScreen]. */
sealed interface ProductsAction {
    data object Scan : ProductsAction
    data class Search(val meal: MealType? = null) : ProductsAction
}

object ProductsRequests { val action = MutableStateFlow<ProductsAction?>(null) }
