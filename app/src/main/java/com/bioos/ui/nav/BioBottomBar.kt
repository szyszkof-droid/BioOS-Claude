package com.bioos.ui.nav

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class NavItem(val title: String, val icon: ImageVector)

/**
 * Dolny pasek zakładek. Gdy każda zakładka ma co najmniej [MIN_ITEM_WIDTH] szerokości — zwykły pasek Material (pole dotykowe ≥ 48 dp
 * zapewnia ta szerokość i wysokość paska 80 dp). Gdy się nie mieści (wąski ekran, więcej zakładek) — pasek przewijany poziomo ze stałą
 * szerokością zakładki. Wybór następuje przy renderowaniu, więc działa też po obrocie ekranu.
 */
@Composable
fun BioBottomBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (usesScrollableBar(maxWidth, items.size)) {
            ScrollableBar(items, selected, onSelect, itemWidth = scrollItemWidth(maxWidth))
        } else {
            NavigationBar {
                items.forEachIndexed { i, item ->
                    NavigationBarItem(
                        selected = selected == i, onClick = { onSelect(i) },
                        icon = { Icon(item.icon, contentDescription = item.title) },
                        label = { Text(item.title, maxLines = 1, overflow = TextOverflow.Clip) }
                    )
                }
            }
        }
    }
}

val MIN_ITEM_WIDTH: Dp = 64.dp
val SCROLL_ITEM_WIDTH: Dp = 76.dp
/** Widocznych zakładek ≈ 4,5: ostatnia jest widocznie ucięta w połowie, więc nie wygląda to na błąd, tylko na przewijany pasek. */
const val VISIBLE_SCROLL_ITEMS = 4.5f
fun scrollItemWidth(totalWidth: Dp): Dp = (totalWidth / VISIBLE_SCROLL_ITEMS).coerceAtLeast(MIN_ITEM_WIDTH)

/** Czy zwykły pasek by się nie zmieścił (czysta funkcja, żeby dało się ją sprawdzić testem). */
fun usesScrollableBar(totalWidth: Dp, itemCount: Int): Boolean = itemCount > 0 && totalWidth / itemCount < MIN_ITEM_WIDTH

@Composable
private fun ScrollableBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, itemWidth: Dp) {
    Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.windowInsetsPadding(WindowInsets.navigationBars).horizontalScroll(rememberScrollState())) {
            items.forEachIndexed { i, item ->
                val on = selected == i
                Column(
                    modifier = Modifier.width(itemWidth).heightIn(min = 64.dp)
                        .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) })
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(item.icon, contentDescription = item.title, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        item.title, maxLines = 1, overflow = TextOverflow.Clip, style = MaterialTheme.typography.labelMedium,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
