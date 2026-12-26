package com.mcplocal.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.mcplocal.app.R

/**
 * Literata (SIL Open Font License), bundled as two variable files: upright and italic
 * (res/font/literata*.ttf). A book serif drawn for long reading on screens. Titles and
 * secondary lines use the italic, body text the upright. Weights are real variable-font
 * instances, not synthesised bold.
 */
@OptIn(ExperimentalTextApi::class, ExperimentalComposeUiApi::class)
private fun literata(weight: FontWeight, italic: Boolean) = Font(
    resId = if (italic) R.font.literata_italic else R.font.literata,
    weight = weight,
    style = if (italic) FontStyle.Italic else FontStyle.Normal,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val AppFontFamily = FontFamily(
    literata(FontWeight.Normal, italic = false),
    literata(FontWeight.Medium, italic = false),
    literata(FontWeight.SemiBold, italic = false),
    literata(FontWeight.Bold, italic = false),
    literata(FontWeight.Normal, italic = true),
    literata(FontWeight.Medium, italic = true),
    literata(FontWeight.SemiBold, italic = true),
)

private fun style(
    size: Int,
    line: Int,
    weight: FontWeight,
    tracking: Double = 0.0,
    italic: Boolean = false,
) = TextStyle(
    fontFamily = AppFontFamily,
    fontWeight = weight,
    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.sp,
)

/**
 * Scale: 28 / 22 / 20 / 16 / 14 / 12.5. Screen titles are light italics, body is upright 16sp,
 * captions and status lines are italic. Hierarchy comes from style and colour, not heavy weight.
 */
val AppTypography = Typography(
    displaySmall = style(28, 36, FontWeight.Normal, italic = true),
    headlineMedium = style(28, 34, FontWeight.Normal, italic = true), // screen titles
    headlineSmall = style(22, 28, FontWeight.Normal, italic = true),
    titleLarge = style(20, 26, FontWeight.Normal),
    titleMedium = style(16, 22, FontWeight.Medium),
    titleSmall = style(14, 20, FontWeight.Medium),
    bodyLarge = style(16, 24, FontWeight.Normal), // chat text
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 17, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Normal, italic = true),
    labelSmall = style(11, 15, FontWeight.Normal, italic = true),
)
