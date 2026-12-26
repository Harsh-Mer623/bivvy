package com.mcplocal.app.ui.chat

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.theme.AppSpacing
import kotlinx.coroutines.delay

/**
 * Renders model replies: paragraphs, headings, nested lists (incl. task lists), blockquotes,
 * tables, horizontal rules, fenced code (scrolls sideways, one-tap copy), and inline
 * **bold**, *italic*, ~~strike~~, `code` and links. Links only open after a confirmation that
 * shows the real address, and only for http(s)/mailto/tel. Each block is its own composable
 * keyed by value, so while a reply streams only the block that changed recomposes.
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    val blocks = remember(text) { parseBlocks(text) }
    var pendingLink by remember { mutableStateOf<String?>(null) }
    val onLink = remember { { url: String -> pendingLink = url } }
    val style = rememberInlineStyle()

    Column(modifier) {
        var previous: MdBlock? = null
        blocks.forEach { block ->
            Box(Modifier.padding(top = gapBetween(previous, block))) {
                MdBlockView(block, color, style, onLink)
            }
            previous = block
        }
    }

    pendingLink?.let { url ->
        val context = LocalContext.current
        ConfirmDialog(
            title = "Open this link?",
            text = url,
            confirmLabel = "Open",
            onConfirm = {
                pendingLink = null
                openLinkSafely(context, url)
            },
            onDismiss = { pendingLink = null },
        )
    }
}

private fun gapBetween(previous: MdBlock?, current: MdBlock) = when {
    previous == null -> 0.dp
    previous is MdBlock.ListItem && current is MdBlock.ListItem -> AppSpacing.xs
    current is MdBlock.Heading -> AppSpacing.md
    else -> AppSpacing.sm + AppSpacing.xs
}

private fun openLinkSafely(context: android.content.Context, url: String) {
    if (!isSafeLinkUrl(url)) return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No app handles it: nothing to do, and nothing to crash.
    }
}

private class InlineColors(val codeBackground: Color, val link: Color)

@Composable
private fun rememberInlineStyle(): InlineColors {
    val code = MaterialTheme.colorScheme.surfaceContainerHighest
    val link = MaterialTheme.colorScheme.primary
    return remember(code, link) { InlineColors(code, link) }
}

@Composable
private fun MdBlockView(block: MdBlock, color: Color, colors: InlineColors, onLink: (String) -> Unit) {
    when (block) {
        is MdBlock.Paragraph -> Text(rememberInline(block.text, colors, onLink), style = MaterialTheme.typography.bodyLarge, color = color)

        is MdBlock.Heading -> Text(
            rememberInline(block.text, colors, onLink),
            style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            },
            color = color,
            modifier = Modifier.semantics { heading() },
        )

        is MdBlock.ListItem -> Row(Modifier.padding(start = 16.dp * block.depth)) {
            Text(
                block.marker,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(min = 24.dp).padding(end = AppSpacing.sm),
            )
            Text(rememberInline(block.text, colors, onLink), style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.weight(1f))
        }

        is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.outline),
            )
            Text(
                rememberInline(block.text, colors, onLink),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AppSpacing.md),
            )
        }

        MdBlock.Rule -> HorizontalDivider(Modifier.padding(vertical = AppSpacing.xs), color = MaterialTheme.colorScheme.outlineVariant)

        is MdBlock.Code -> CodeBlock(block, color)

        is MdBlock.Table -> TableBlock(block, color, colors, onLink)
    }
}

@Composable
private fun rememberInline(text: String, colors: InlineColors, onLink: (String) -> Unit): AnnotatedString =
    remember(text, colors, onLink) { buildInline(parseInline(text), colors, onLink) }

private fun buildInline(runs: List<InlineRun>, colors: InlineColors, onLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    for (run in runs) {
        val span = SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null,
            fontStyle = if (run.italic) FontStyle.Italic else null,
            textDecoration = if (run.strike) TextDecoration.LineThrough else null,
            fontFamily = if (run.code) FontFamily.Monospace else null,
            background = if (run.code) colors.codeBackground else Color.Unspecified,
        )
        val url = run.link
        if (url != null) {
            val link = LinkAnnotation.Url(
                url = url,
                styles = TextLinkStyles(SpanStyle(color = colors.link, textDecoration = TextDecoration.Underline)),
                linkInteractionListener = { onLink(url) },
            )
            withStyle(span) { withLink(link) { append(run.text) } }
        } else {
            withStyle(span) { append(run.text) }
        }
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code, color: Color) {
    val copy = rememberCopyAction(block.code)
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = AppSpacing.md), verticalAlignment = Alignment.CenterVertically) {
            Text(
                block.language ?: "code",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { copy(); copied = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(if (copied) "Copied" else "Copy", modifier = Modifier.padding(start = AppSpacing.xs), style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(
            block.code,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            color = color,
            softWrap = false,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = AppSpacing.md, end = AppSpacing.md, bottom = AppSpacing.md),
        )
    }
}

@Composable
private fun TableBlock(table: MdBlock.Table, color: Color, colors: InlineColors, onLink: (String) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    // Column widths from content length so rows line up without measuring every cell.
    val widths = remember(table, fontScale) {
        table.header.indices.map { col ->
            val longest = maxOf(table.header[col].length, table.rows.maxOfOrNull { it.getOrElse(col) { "" }.length } ?: 0)
            ((longest * 8 + 28) * fontScale).toInt().coerceIn(72, 240).dp
        }
    }
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, line, MaterialTheme.shapes.small)
            .horizontalScroll(rememberScrollState()),
    ) {
        TableRow(table.header, widths, table.aligns, header = true, color, colors, onLink)
        table.rows.forEach { row ->
            HorizontalDivider(color = line)
            TableRow(row, widths, table.aligns, header = false, color, colors, onLink)
        }
    }
}

@Composable
private fun TableRow(
    cells: List<String>,
    widths: List<androidx.compose.ui.unit.Dp>,
    aligns: List<ColAlign>,
    header: Boolean,
    color: Color,
    colors: InlineColors,
    onLink: (String) -> Unit,
) {
    Row(
        Modifier
            .height(IntrinsicSize.Min)
            .then(if (header) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier),
    ) {
        cells.forEachIndexed { col, cell ->
            Text(
                rememberInline(cell, colors, onLink),
                style = MaterialTheme.typography.bodyMedium.merge(
                    TextStyle(fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal),
                ),
                textAlign = when (aligns.getOrElse(col) { ColAlign.START }) {
                    ColAlign.START -> TextAlign.Start
                    ColAlign.CENTER -> TextAlign.Center
                    ColAlign.END -> TextAlign.End
                },
                color = color,
                modifier = Modifier.width(widths[col]).padding(horizontal = AppSpacing.sm, vertical = AppSpacing.sm),
            )
        }
    }
}
