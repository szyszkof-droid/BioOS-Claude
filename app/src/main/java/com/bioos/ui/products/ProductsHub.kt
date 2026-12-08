package com.bioos.ui.products

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.bioos.ui.dishes.DishLibraryScreen
import com.bioos.ui.dishes.DishUiDeps
import com.bioos.ui.dishes.LibraryMode

/** Produkty | Moje dania | Moje przepisy. Przepis (tabela `recipes`: miary, kroki, źródło) jest osobnym obiektem od dania (gramy, ml, porcje). */
/** Plansza skanera (nowy układ) otwarta: górne zakładki Diety i Produktów są ukryte, żeby nie dublować nagłówka planszy. */
object ScannerChrome {
    val open = kotlinx.coroutines.flow.MutableStateFlow(false)
}

@Composable
fun ProductsHubScreen(products: @Composable () -> Unit, deps: DishUiDeps, newUi: Boolean = com.bioos.ui.newui.defaultNewUi()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // prośba o sesję zdjęć etykiety (np. z czatu Kuchni) → zakładka „Produkty”
    val photoReq by LabelPhotosRequests.request.collectAsState()
    androidx.compose.runtime.LaunchedEffect(photoReq) { if (photoReq != null) tab = 0 }
    // akcja z FAB-ów Diety (skan / szukanie) → zakładka „Produkty”
    val productsReq by ProductsRequests.action.collectAsState()
    androidx.compose.runtime.LaunchedEffect(productsReq) { if (productsReq != null) tab = 0 }
    // udostępniony link z innej aplikacji → zakładka „Moje przepisy”
    val shared by deps.shared.collectAsState()
    androidx.compose.runtime.LaunchedEffect(shared) { if (shared != null) tab = 2 }
    Column(Modifier.fillMaxSize()) {
        val scannerOpen by ScannerChrome.open.collectAsState()
        if (newUi && scannerOpen) Unit
        else if (newUi) com.bioos.ui.newui.BioSegmentedTabs(listOf("Produkty", LibraryMode.DISHES.title, "Moje przepisy"), tab, { tab = it })
        else TabRow(selectedTabIndex = tab) {
            listOf("Produkty", LibraryMode.DISHES.title, "Moje przepisy").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        when (tab) {
            0 -> products()
            1 -> DishLibraryScreen(LibraryMode.DISHES, deps, newUi)
            else -> com.bioos.ui.dishes.RecipesScreen(deps, newUi)
        }
    }
}
