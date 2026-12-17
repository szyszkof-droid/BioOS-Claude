package com.bioos.ui.newui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bioos.ui.nav.AppRoute
import com.bioos.ui.nav.NewTab
import com.bioos.ui.nav.Routes

private fun icon(tab: NewTab): ImageVector = when (tab) {
    NewTab.TODAY -> Icons.Outlined.CalendarToday
    NewTab.DIET -> Icons.Outlined.Restaurant
    NewTab.KITCHEN -> Icons.Outlined.Kitchen
    NewTab.TRAINING -> Icons.Outlined.FitnessCenter
    NewTab.PROGRESS -> Icons.AutoMirrored.Outlined.TrendingUp
}

/** Pasek ma 84 dp nad obszarem nawigacji systemowej. Wybrana trasa pochodzi z nawigacji aplikacji. */
@Composable
fun BioNavigationBar(selected: NewTab?, onSelect: (NewTab) -> Unit, modifier: Modifier = Modifier) {
    // Równe pola bez odstępów między zakładkami mieszczą polskie etykiety także przy czcionce 130%.
    Row(
        modifier.fillMaxWidth().background(BioTokens.Surface).drawBehind {
            drawRect(BioTokens.Outline, size = Size(size.width, 1.dp.toPx()))
        }.navigationBarsPadding()
            .height(BioTokens.NavigationBarHeight).selectableGroup().testTag("new_nav")
    ) {
        NewTab.entries.forEach { tab ->
            val active = tab == selected
            val tint = if (active) BioTokens.Accent else BioTokens.TextSecondary
            Column(
                Modifier.weight(1f).fillMaxHeight().selectable(active, role = Role.Tab, onClick = { onSelect(tab) }).testTag("tab_${tab.name}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
            ) {
                Icon(icon(tab), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                Text(tab.title.uppercase(), style = MaterialTheme.typography.labelSmall, color = tint,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Przełącznik podekranów zakładki (np. Trening: Siła | Cardio i GPS; Postępy: Ciało | Check-in | Trener AI; Dieta: Dziennik | Produkty i dania). Jedna trasa = brak przełącznika. */
@Composable
fun SubTabs(routes: List<AppRoute>, selected: AppRoute, onSelect: (AppRoute) -> Unit, modifier: Modifier = Modifier) {
    if (routes.size < 2) return
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("sub_tabs"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        routes.forEach { r ->
            val on = r == selected
            Text(
                Routes.subLabel(r),
                Modifier.weight(1f).heightIn(min = 48.dp).background(if (on) BioTokens.AccentContainer else BioTokens.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, if (on) BioTokens.AccentOutline else BioTokens.Outline, RoundedCornerShape(14.dp))
                    .selectable(selected = on, onClick = { onSelect(r) }, role = Role.Tab).padding(vertical = 13.dp).testTag("sub_${r.name}"),
                color = if (on) BioTokens.Accent else BioTokens.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = if (AppRoute.SUPPLEMENTS in routes || AppRoute.GOALS in routes) 2 else 1
            )
        }
    }
}
