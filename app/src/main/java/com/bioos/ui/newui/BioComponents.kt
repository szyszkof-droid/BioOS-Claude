package com.bioos.ui.newui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ton elementu wskazuje potwierdzenie, ostrzeżenie, błąd lub stan neutralny. */
enum class BioTone { OK, WARN, DANGER, NEUTRAL }

internal fun BioTone.fg(): Color = when (this) { BioTone.OK -> BioTokens.Accent; BioTone.WARN -> BioTokens.Warn; BioTone.DANGER -> BioTokens.Danger; BioTone.NEUTRAL -> BioTokens.Text }
internal fun BioTone.line(): Color = when (this) { BioTone.OK -> BioTokens.AccentOutline; BioTone.WARN -> BioTokens.WarnOutline; BioTone.DANGER -> BioTokens.DangerOutline; BioTone.NEUTRAL -> BioTokens.Outline }

/** Karta: powierzchnia, obrys 1 dp, promień 16 dp; [tone] koloruje obrys (żółty = wymaga decyzji). */
@Composable
fun BioCard(modifier: Modifier = Modifier, tone: BioTone = BioTone.NEUTRAL, container: Color = BioTokens.Surface, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BioTokens.shapes.medium,
        color = container,
        contentColor = BioTokens.Text,
        border = BorderStroke(1.dp, tone.line())
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** Chip z etykietą, znacznikiem stanu i celem dotykowym co najmniej 48 × 48 dp. */
@Composable
fun BioChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: BioTone = BioTone.WARN, enabled: Boolean = true, showStatusMarker: Boolean = true) {
    val status = if (!showStatusMarker) null else when (tone) {
        BioTone.OK -> "OK"
        BioTone.WARN -> "Uwaga"
        BioTone.DANGER -> "Wymaga ostrożności"
        BioTone.NEUTRAL -> null
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.sizeIn(minWidth = BioTokens.MinTouch, minHeight = BioTokens.MinTouch)
            .semantics { if (status != null) stateDescription = status },
        shape = BioTokens.shapes.small,
        border = BorderStroke(1.dp, if (enabled) tone.line() else BioTokens.Outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = when (tone) {
                BioTone.OK -> BioTokens.AccentContainer
                BioTone.WARN -> BioTokens.WarnContainer
                BioTone.DANGER -> BioTokens.DangerContainer
                BioTone.NEUTRAL -> BioTokens.Surface
            }, contentColor = tone.fg(), disabledContentColor = BioTokens.TextSecondary
        ),
        contentPadding = PaddingValues(horizontal = 12.dp)
    ) {
        if (showStatusMarker) {
            val marker = Modifier.padding(end = 4.dp)
            when (tone) {
                BioTone.OK -> Icon(Icons.Outlined.Check, contentDescription = null, modifier = marker.size(16.dp))
                BioTone.WARN -> Text("!", marker.clearAndSetSemantics {}, fontWeight = FontWeight.Bold)
                BioTone.DANGER -> Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = marker.size(16.dp))
                BioTone.NEUTRAL -> Unit
            }
        }
        Text(text, fontSize = BioTokens.Small, fontWeight = FontWeight.SemiBold)
    }
}

enum class BioButtonKind { PRIMARY, OUTLINED, DANGER, GHOST }

/** Przycisk: min. 48 dp; [height] 56 dp = akcja w dolnym pasku, 64 dp = główna akcja kciuka. */
@Composable
fun BioButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    kind: BioButtonKind = BioButtonKind.PRIMARY, enabled: Boolean = true,
    height: Dp = if (kind == BioButtonKind.PRIMARY) BioTokens.PrimaryActionHeight else BioTokens.MinTouch,
    contentDescription: String? = null, icon: ImageVector? = null
) {
    val shape = if (height >= BioTokens.PrimaryActionHeight) BioTokens.shapes.large else BioTokens.shapes.medium
    val sem = if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier
    val buttonModifier = modifier.then(sem).heightIn(min = maxOf(height, BioTokens.MinTouch))
    val label: @Composable RowScope.() -> Unit = {
        icon?.let { Icon(it, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp)) }
        Text(text, fontSize = if (kind == BioButtonKind.PRIMARY) 15.sp else 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
    when (kind) {
        BioButtonKind.PRIMARY -> Button(
            onClick, buttonModifier, enabled, shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = BioTokens.Accent, contentColor = BioTokens.OnAccent,
                disabledContainerColor = BioTokens.Outline, disabledContentColor = BioTokens.TextSecondary
            ),
            content = label
        )
        BioButtonKind.OUTLINED -> OutlinedButton(
            onClick, buttonModifier, enabled, shape = shape,
            border = BorderStroke(1.dp, BioTokens.Outline),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = BioTokens.SurfaceRaised, contentColor = BioTokens.Text, disabledContentColor = BioTokens.TextSecondary),
            content = label
        )
        BioButtonKind.DANGER -> OutlinedButton(
            onClick, buttonModifier, enabled, shape = shape,
            border = BorderStroke(1.dp, if (enabled) BioTokens.DangerOutline else BioTokens.Outline),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = BioTokens.DangerContainer, contentColor = BioTokens.Danger,
                disabledContentColor = BioTokens.TextSecondary
            ),
            content = label
        )
        BioButtonKind.GHOST -> TextButton(
            onClick, buttonModifier, enabled, shape = shape,
            colors = ButtonDefaults.textButtonColors(contentColor = BioTokens.Accent, disabledContentColor = BioTokens.TextSecondary),
            content = label
        )
    }
}

/** Dolny pasek akcji: przypięty u dołu ekranu, gradient od przezroczystości do tła (jak na planszy Kuchnia) albo pełny (przegląd przed zapisem); pod kciukiem. */
@Composable
fun BioBottomActionBar(modifier: Modifier = Modifier, solid: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val bg = if (solid) Modifier.background(BioTokens.Surface).border(1.dp, BioTokens.Outline) else Modifier.background(Brush.verticalGradient(0f to Color.Transparent, 0.34f to BioTokens.Background))
    Column(modifier.fillMaxWidth().then(bg).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = if (solid) 10.dp else 24.dp, bottom = 12.dp), content = content)
}

/** Znacznik „z mowy” (pozycja dodana głosem — do sprawdzenia i cofnięcia). */
@Composable
fun SpeechMark(modifier: Modifier = Modifier) {
    Text("z mowy", modifier.border(1.dp, BioTokens.AccentOutline, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 1.dp), color = BioTokens.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

/** Znacznik „!” — wartość oszacowana/założona (możliwy błąd), żółty. */
@Composable
fun EstimateMark(modifier: Modifier = Modifier) {
    Text("!", modifier, color = BioTokens.Warn, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}

/** Nagłówek sekcji wersalikami (np. „DO POTWIERDZENIA (2)”). */
@Composable
fun BioSectionLabel(text: String, modifier: Modifier = Modifier, tone: BioTone = BioTone.NEUTRAL) {
    Text(text.uppercase(), modifier, color = if (tone == BioTone.NEUTRAL) BioTokens.TextSecondary else tone.fg(), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BioChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}
