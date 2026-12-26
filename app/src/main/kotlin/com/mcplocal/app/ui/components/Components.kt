package com.mcplocal.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import com.mcplocal.app.ui.theme.Springs
import com.mcplocal.app.ui.theme.extras
import com.mcplocal.app.ui.theme.pressScale

/*
 * The app's component kit. Screens compose these instead of hand-rolling
 * surfaces, so spacing, shape and colour stay consistent (docs/UX-REDESIGN.md).
 * Where Material 3 already has the right component (switch, dialogs, segmented
 * buttons, nav bar) we use it directly, themed — only wrappers live here.
 */

// ─── Structure ───────────────────────────────────────────────────────────────

/** One thin solid line under a page title and above the tab bar. */
@Composable
fun HeaderRule(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.outlineVariant)
}

/** A dotted hairline, the separator between entries in a list. */
@Composable
fun DottedRule(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.outlineVariant
    Spacer(modifier.fillMaxWidth().height(1.dp).dottedLine(color))
}

private fun Modifier.dottedLine(color: Color): Modifier = drawBehind {
    val w = 1.dp.toPx()
    drawLine(
        color,
        Offset(0f, size.height / 2),
        Offset(size.width, size.height / 2),
        strokeWidth = w,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())),
    )
}

/** Large italic screen title with optional one-line note and trailing actions, over a thin line. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth().padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm)) {
        Row(Modifier.fillMaxWidth().padding(top = AppSpacing.sm, bottom = AppSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = AppSpacing.xs),
                    )
                }
            }
            actions()
        }
        HeaderRule()
    }
}

/** Compact top bar for pushed pages (Settings sub-pages): back arrow + title. */
@Composable
fun PageTopBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = AppSpacing.xs).semantics { heading() })
        actions()
    }
}

/** Small grey label above a group. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = AppSpacing.md + AppSpacing.xs, end = AppSpacing.md, top = AppSpacing.lg, bottom = AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall.copy(fontStyle = FontStyle.Italic),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing()
    }
}

/**
 * One entry on the page. By default it is just content with a dotted rule underneath, no box, no fill.
 * Pass a [containerColor] to lift it as a note with a faint paper tint (used for the one thing that needs
 * attention). With [onClick] the whole entry is one 48dp+ target with press feedback.
 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) {
    val plain = containerColor == Color.Unspecified
    val shape = MaterialTheme.shapes.medium
    val fill = if (plain) Color.Transparent else containerColor
    val rule = MaterialTheme.colorScheme.outlineVariant
    val look = if (plain) Modifier.drawBehind { drawDottedBottom(rule) } else Modifier
    if (onClick == null) {
        Surface(modifier.then(look), shape = shape, color = fill) { Column(content = content) }
    } else {
        val source = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick,
            modifier = modifier.then(look).pressScale(source).semantics { role = Role.Button },
            shape = shape,
            color = fill,
            interactionSource = source,
        ) { Column(content = content) }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDottedBottom(color: Color) {
    val w = 1.dp.toPx()
    drawLine(
        color,
        Offset(0f, size.height - w / 2),
        Offset(size.width, size.height - w / 2),
        strokeWidth = w,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())),
    )
}

/** A run of [ListRow]s on the page itself (no box); separate rows with [GroupDivider]. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = AppSpacing.xs), content = content)
}

@Composable
fun GroupDivider(modifier: Modifier = Modifier, withIcon: Boolean = true) {
    // Rows have no icon tile any more, so the rule always starts at the text edge.
    DottedRule(modifier.padding(horizontal = AppSpacing.md))
}

@Composable
private fun HGap(width: Dp) = androidx.compose.foundation.layout.Spacer(Modifier.width(width))

/**
 * The standard row: optional leading tile, title + secondary line, optional
 * trailing slot. The whole row is the tap target (≥ 64dp tall).
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val clickable = if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier.fillMaxWidth().then(clickable).heightIn(min = 64.dp).padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            leading != null -> { leading(); HGap(AppSpacing.md) }
            // At large text sizes the tile shrinks (rather than disappearing) so the words keep the width.
            icon != null -> {
                IconTile(icon, size = if (LocalDensity.current.fontScale <= 1.3f) 32.dp else 28.dp)
                HGap(if (LocalDensity.current.fontScale <= 1.3f) AppSpacing.md else AppSpacing.sm)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) titleColor else titleColor.copy(alpha = 0.5f))
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) {
            HGap(AppSpacing.sm)
            trailing()
        }
    }
}

/** A row whose whole surface toggles its switch. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    ListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        trailing = { OnOffWord(checked, enabled) },
    )
}

// ─── Small pieces ────────────────────────────────────────────────────────────

/** The visual half of a toggle: the word "on" (orange, underlined) or "off" (grey). The row itself carries the switch semantics. */
@Composable
fun OnOffWord(checked: Boolean, enabled: Boolean = true) {
    val color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        if (checked) "on" else "off",
        style = MaterialTheme.typography.titleSmall.copy(
            fontStyle = FontStyle.Italic,
            textDecoration = if (checked) androidx.compose.ui.text.style.TextDecoration.Underline else null,
        ),
        color = if (enabled) color else color.copy(alpha = 0.5f),
        modifier = Modifier.padding(horizontal = AppSpacing.sm),
    )
}

/** A plain line icon, leading element of rows and entries. No chip behind it: the icon is just drawn on the page. */
@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 40.dp, accent: Boolean = false) {
    val tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier.size(size), contentAlignment = Alignment.CenterStart) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
}

enum class Tone { Neutral, Positive, Warning, Negative }

@Composable
private fun Tone.foreground(): Color = when (this) {
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.Positive -> MaterialTheme.extras.success
    Tone.Warning -> MaterialTheme.extras.warning
    Tone.Negative -> MaterialTheme.colorScheme.error
}

/** Foreground for *text* on a tinted fill: darker than [foreground] in light theme (4.5:1 contrast). */
@Composable
private fun Tone.text(): Color = when (this) {
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.Positive -> MaterialTheme.extras.successText
    Tone.Warning -> MaterialTheme.extras.warningText
    Tone.Negative -> MaterialTheme.extras.errorText.takeIf { it != Color.Unspecified } ?: MaterialTheme.colorScheme.error
}

/** Short status words ("In use", "Connected"): italic, tinted by tone. The words carry the meaning, never colour alone. */
@Composable
fun StatusPill(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Neutral, dot: Boolean = true) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.labelMedium, color = tone.text())
}

/** Plain dot; [pulsing] fades it in and out (only while something is genuinely in progress). */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, pulsing: Boolean = false, size: Dp = 8.dp) {
    val reduced = LocalReducedMotion.current
    val alpha = if (pulsing && !reduced) {
        val t = rememberInfiniteTransition(label = "dot")
        t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "dotAlpha").value
    } else {
        1f
    }
    Box(modifier.size(size).alpha(alpha).clip(CircleShape).background(color))
}

/** A note in the margin: a short vertical rule in the tone colour, italic text, optional action and dismiss. */
@Composable
fun InlineNotice(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val rule = if (tone == Tone.Neutral) MaterialTheme.colorScheme.outline else tone.foreground()
    Row(
        modifier.fillMaxWidth()
            .then(
                // A failure is announced the moment it appears; softer notices wait their turn.
                Modifier.semantics {
                    liveRegion = if (tone == Tone.Negative) LiveRegionMode.Assertive else LiveRegionMode.Polite
                },
            )
            .heightIn(min = 40.dp)
            .drawBehind { drawLine(rule, Offset(1.dp.toPx(), 4.dp.toPx()), Offset(1.dp.toPx(), size.height - 4.dp.toPx()), strokeWidth = 2.dp.toPx()) }
            .padding(start = AppSpacing.md, top = AppSpacing.xs, bottom = AppSpacing.xs, end = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
            color = if (tone == Tone.Neutral) MaterialTheme.colorScheme.onSurface else tone.text(),
            modifier = Modifier.weight(1f).padding(vertical = AppSpacing.sm),
        )
        if (actionLabel != null && onAction != null) TextButton(onClick = onAction) { Text(actionLabel) }
        if (onDismiss != null) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "Dismiss", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = AppSpacing.xl, vertical = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = AppSpacing.md))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = AppSpacing.sm),
        )
        if (action != null) Box(Modifier.padding(top = AppSpacing.lg)) { action() }
    }
}

/** Section content that slides open/closed. */
@Composable
fun Expandable(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduced) fadeIn() else expandVertically(Springs.spatial()) + fadeIn(Springs.effect()),
        exit = if (reduced) fadeOut() else shrinkVertically(Springs.spatial()) + fadeOut(Springs.exit()),
    ) { content() }
}

/** For containers whose height changes (expanding rows). */
fun Modifier.smoothSize(): Modifier = this.animateContentSize(Springs.spatial())

// ─── Buttons ─────────────────────────────────────────────────────────────────
// Material 3 buttons with one consistent height; full width by default because
// on a phone a primary action should be easy to hit.

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled && !loading,
        shape = MaterialTheme.shapes.medium,
        contentPadding = ButtonDefaults.ContentPadding,
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            HGap(AppSpacing.sm)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            HGap(AppSpacing.sm)
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            HGap(AppSpacing.sm)
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Lowest emphasis: text only. Also the home of "Cancel" and "Not now". */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** 2–4 mutually exclusive options in one row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegmentedChoice(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    disabledIndices: Set<Int> = emptySet(),
) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { index, label ->
            SegmentedButton(
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
                enabled = index !in disabledIndices,
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

// ─── Dialogs ─────────────────────────────────────────────────────────────────

/** Standard confirm/cancel. [destructive] colours the confirm label red; it is never a filled primary. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        shape = MaterialTheme.shapes.extraLarge,
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    confirmLabel,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancel") } },
    )
}

/** Three dots that pulse in sequence — "the model is thinking". Static when motion is reduced. */
@Composable
fun ThinkingDots(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val reduced = LocalReducedMotion.current
    val transition = rememberInfiniteTransition(label = "thinking")
    Row(
        modifier.semantics { contentDescription = "Thinking" },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            val a = if (reduced) {
                0.7f
            } else {
                transition.animateFloat(
                    initialValue = 0.25f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 600, delayMillis = index * 160),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "dot$index",
                ).value
            }
            Box(Modifier.size(7.dp).alpha(a).clip(CircleShape).background(color))
        }
    }
}

/** Shape shared by chat bubbles and the composer. */
val BubbleShape = RoundedCornerShape(4.dp)
