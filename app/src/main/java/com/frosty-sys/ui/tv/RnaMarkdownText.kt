package com.frostysys.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.frostysys.ui.theme.BodyFontFamily
import com.frostysys.ui.theme.CyanPrimary
import com.frostysys.ui.theme.DisplayFontFamily
import com.frostysys.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch
import java.util.Locale

private sealed interface RnaMdBlock {
    data class Heading(val level: Int, val text: String) : RnaMdBlock
    data class Bullet(val marker: String, val text: String, val indentLevel: Int = 0) : RnaMdBlock
    data class Quote(val text: String) : RnaMdBlock
    data class CodeBlock(val language: String, val code: String) : RnaMdBlock
    data object Divider : RnaMdBlock
    data class Paragraph(val text: String) : RnaMdBlock
}

private fun parseRnaMarkdownBlocks(raw: String): List<RnaMdBlock> {
    val result = mutableListOf<RnaMdBlock>()
    val lines = raw.replace("\r\n", "\n").replace("\r", "\n").lines()
    var i = 0
    while (i < lines.size) {
        val rawLine = lines[i]
        val leadingSpaces = rawLine.takeWhile { it == ' ' || it == '\t' }.length
        val trimmed = rawLine.trim()
        when {
            trimmed.startsWith("```") -> {
                val lang = trimmed.removePrefix("```").trim()
                val sb = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(lines[i])
                    i++
                }
                result.add(RnaMdBlock.CodeBlock(lang, sb.toString()))
                i++
            }
            trimmed.startsWith("#### ") -> {
                result.add(RnaMdBlock.Heading(4, trimmed.removePrefix("#### ").trim()))
                i++
            }
            trimmed.startsWith("### ") -> {
                result.add(RnaMdBlock.Heading(3, trimmed.removePrefix("### ").trim()))
                i++
            }
            trimmed.startsWith("## ") -> {
                result.add(RnaMdBlock.Heading(2, trimmed.removePrefix("## ").trim()))
                i++
            }
            trimmed.startsWith("# ") -> {
                result.add(RnaMdBlock.Heading(1, trimmed.removePrefix("# ").trim()))
                i++
            }
            trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                result.add(RnaMdBlock.Divider)
                i++
            }
            trimmed.startsWith("> ") || trimmed == ">" -> {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && (lines[i].trim().startsWith("> ") || lines[i].trim() == ">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trim())
                    i++
                }
                result.add(RnaMdBlock.Quote(quoteLines.joinToString("\n")))
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                val indent = (leadingSpaces / 2).coerceIn(0, 2)
                result.add(RnaMdBlock.Bullet("•", trimmed.drop(2).trim(), indent))
                i++
            }
            Regex("^\\d+\\.\\s+.*").matches(trimmed) -> {
                val indent = (leadingSpaces / 2).coerceIn(0, 2)
                val marker = trimmed.substringBefore(".") + "."
                val content = trimmed.substringAfter(". ").trim()
                result.add(RnaMdBlock.Bullet(marker, content, indent))
                i++
            }
            trimmed.isBlank() -> {
                i++
            }
            else -> {
                result.add(RnaMdBlock.Paragraph(trimmed))
                i++
            }
        }
    }
    return result
}

/**
 * Parses rich inline Markdown into a Compose [AnnotatedString]:
 * supports ***bold italic***, **bold**, __bold__, *italic*, _italic_, ~~strikethrough~~,
 * `inline code`, and [links](url).
 */
fun parseRnaInlineMarkdown(
    text: String,
    accentColor: Color = CyanPrimary,
    boldColor: Color = Color.White,
    italicColor: Color = Color(0xFFE2E8F0),
    codeBgColor: Color = Color(0xFF151E32)
): AnnotatedString {
    return buildAnnotatedString {
        var idx = 0
        val len = text.length
        while (idx < len) {
            when {
                // Escaped markdown characters like \* or \_
                text[idx] == '\\' && idx + 1 < len && text[idx + 1] in charArrayOf('*', '_', '`', '~', '[', ']', '#') -> {
                    append(text[idx + 1])
                    idx += 2
                }
                // ***bold italic***
                text.startsWith("***", idx) -> {
                    val end = text.indexOf("***", idx + 3)
                    if (end > idx + 3) {
                        withStyle(
                            SpanStyle(
                                fontWeight = FontWeight.Bold,
                                fontStyle = FontStyle.Italic,
                                color = boldColor
                            )
                        ) {
                            append(text.substring(idx + 3, end))
                        }
                        idx = end + 3
                    } else {
                        append(text[idx++])
                    }
                }
                // **bold**
                text.startsWith("**", idx) -> {
                    val end = text.indexOf("**", idx + 2)
                    if (end > idx + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = boldColor)) {
                            append(text.substring(idx + 2, end))
                        }
                        idx = end + 2
                    } else {
                        append(text[idx++])
                    }
                }
                // __bold__
                text.startsWith("__", idx) -> {
                    val end = text.indexOf("__", idx + 2)
                    if (end > idx + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = boldColor)) {
                            append(text.substring(idx + 2, end))
                        }
                        idx = end + 2
                    } else {
                        append(text[idx++])
                    }
                }
                // ~~strikethrough~~
                text.startsWith("~~", idx) -> {
                    val end = text.indexOf("~~", idx + 2)
                    if (end > idx + 2) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                            append(text.substring(idx + 2, end))
                        }
                        idx = end + 2
                    } else {
                        append(text[idx++])
                    }
                }
                // `inline code`
                text[idx] == '`' -> {
                    val end = text.indexOf('`', idx + 1)
                    if (end > idx + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = MonoFontFamily,
                                color = accentColor,
                                background = codeBgColor
                            )
                        ) {
                            append(" ${text.substring(idx + 1, end)} ")
                        }
                        idx = end + 1
                    } else {
                        append(text[idx++])
                    }
                }
                // [label](url)
                text[idx] == '[' -> {
                    val closeBracket = text.indexOf(']', idx + 1)
                    if (closeBracket > idx + 1 && closeBracket + 1 < len && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen > closeBracket + 2) {
                            val label = text.substring(idx + 1, closeBracket)
                            withStyle(
                                SpanStyle(
                                    color = accentColor,
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ) {
                                append(label)
                            }
                            idx = closeParen + 1
                        } else {
                            append(text[idx++])
                        }
                    } else {
                        append(text[idx++])
                    }
                }
                // *italic*
                text[idx] == '*' && idx + 1 < len && text[idx + 1] != '*' && !text[idx + 1].isWhitespace() -> {
                    val end = text.indexOf('*', idx + 1)
                    if (end > idx + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = italicColor)) {
                            append(text.substring(idx + 1, end))
                        }
                        idx = end + 1
                    } else {
                        append(text[idx++])
                    }
                }
                // _italic_ (avoid triggering inside snake_case_identifiers)
                text[idx] == '_' &&
                    (idx == 0 || !text[idx - 1].isLetterOrDigit()) &&
                    idx + 1 < len && text[idx + 1] != '_' && !text[idx + 1].isWhitespace() -> {
                    val end = text.indexOf('_', idx + 1)
                    val validClose = end > idx + 1 && (end + 1 >= len || !text[end + 1].isLetterOrDigit())
                    if (validClose) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = italicColor)) {
                            append(text.substring(idx + 1, end))
                        }
                        idx = end + 1
                    } else {
                        append(text[idx++])
                    }
                }
                else -> append(text[idx++])
            }
        }
    }
}

/**
 * Compact inline Markdown text — ideal for release notes first-sentence previews and short cards.
 * Strips leading block markers (`#`, `-`, `>`) cleanly while rendering **bold**, *italic*,
 * ~~strikethrough~~, `code`, and [links](url).
 */
@Composable
fun RnaMarkdownInlineText(
    markdown: String,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFFE4E6F0),
    boldColor: Color = color,
    accentColor: Color = CyanPrimary,
    codeBgColor: Color = Color(0xFF151E32),
    fontFamily: FontFamily = BodyFontFamily,
    fontSize: TextUnit = 13.5.sp,
    lineHeight: TextUnit = 19.sp,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val sanitized = remember(markdown) {
        markdown
            .trim()
            .replace(Regex("^#{1,6}\\s+"), "")
            .replace(Regex("^[-*•>]\\s+"), "")
            .trim()
    }
    val annotated = remember(sanitized, accentColor, boldColor, color, codeBgColor) {
        parseRnaInlineMarkdown(
            text = sanitized,
            accentColor = accentColor,
            boldColor = boldColor,
            italicColor = color,
            codeBgColor = codeBgColor
        )
    }
    Text(
        text = annotated,
        color = color,
        fontFamily = fontFamily,
        fontSize = fontSize,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier
    )
}

/**
 * Full block + inline Markdown renderer shared across RNA AI, Voice AI, ADB AI Agent,
 * ADB Shell, and Release Notes ("More" full changelog popup).
 */
@Composable
fun RnaMarkdownBlockView(
    markdown: String,
    modifier: Modifier = Modifier,
    textColor: Color = Color(0xFFE2E8F0),
    headingColor: Color = Color.White,
    accentColor: Color = CyanPrimary,
    codeBgColor: Color = Color(0xFF0A0F1C),
    codeTextColor: Color = Color(0xFFE2E8F0),
    codeBorderColor: Color = Color(0x22FFFFFF),
    inlineCodeBgColor: Color = Color(0xFF151E32),
    fontSize: TextUnit = 14.5.sp,
    lineHeight: TextUnit = 21.5.sp,
    blockSpacing: Dp = 8.dp
) {
    val blocks = remember(markdown) { parseRnaMarkdownBlocks(markdown) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(blockSpacing)
    ) {
        blocks.forEach { block ->
            when (block) {
                is RnaMdBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = codeBgColor,
                        border = BorderStroke(1.dp, codeBorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            if (block.language.isNotBlank()) {
                                Text(
                                    text = block.language.uppercase(Locale.US),
                                    color = accentColor,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier.padding(bottom = 5.dp)
                                )
                            }
                            Text(
                                text = block.code,
                                color = codeTextColor,
                                fontFamily = MonoFontFamily,
                                fontSize = (fontSize.value - 2f).coerceAtLeast(11.5f).sp,
                                lineHeight = (lineHeight.value - 3f).coerceAtLeast(16.5f).sp
                            )
                        }
                    }
                }
                is RnaMdBlock.Heading -> {
                    val hSize = when (block.level) {
                        1 -> (fontSize.value + 5.5f).sp
                        2 -> (fontSize.value + 3.0f).sp
                        3 -> (fontSize.value + 1.5f).sp
                        else -> (fontSize.value + 0.5f).sp
                    }
                    Text(
                        text = parseRnaInlineMarkdown(
                            text = block.text,
                            accentColor = accentColor,
                            boldColor = headingColor,
                            italicColor = headingColor,
                            codeBgColor = inlineCodeBgColor
                        ),
                        color = headingColor,
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = hSize,
                        lineHeight = (hSize.value + 6f).sp,
                        letterSpacing = (-0.25).sp
                    )
                }
                is RnaMdBlock.Bullet -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 14).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = block.marker,
                            color = accentColor,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = fontSize,
                            modifier = Modifier.padding(top = 1.dp)
                        )
                        Text(
                            text = parseRnaInlineMarkdown(
                                text = block.text,
                                accentColor = accentColor,
                                boldColor = headingColor,
                                italicColor = textColor,
                                codeBgColor = inlineCodeBgColor
                            ),
                            color = textColor,
                            fontFamily = BodyFontFamily,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is RnaMdBlock.Quote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(accentColor.copy(alpha = 0.08f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Text(
                            text = parseRnaInlineMarkdown(
                                text = block.text,
                                accentColor = accentColor,
                                boldColor = headingColor,
                                italicColor = textColor,
                                codeBgColor = inlineCodeBgColor
                            ),
                            color = textColor.copy(alpha = 0.92f),
                            fontFamily = BodyFontFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                RnaMdBlock.Divider -> {
                    HorizontalDivider(
                        color = codeBorderColor,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
                is RnaMdBlock.Paragraph -> {
                    Text(
                        text = parseRnaInlineMarkdown(
                            text = block.text,
                            accentColor = accentColor,
                            boldColor = headingColor,
                            italicColor = textColor,
                            codeBgColor = inlineCodeBgColor
                        ),
                        color = textColor,
                        fontFamily = BodyFontFamily,
                        fontSize = fontSize,
                        lineHeight = lineHeight
                    )
                }
            }
        }
    }
}

/**
 * Right-side vertical Up & Down scroll controls for TV D-Pad & pointer scrolling in
 * LazyColumn containers (ADB AI Chat, ADB Shell, RNA AI Chat).
 */
@Composable
fun TvRightSideScrollArrows(
    listState: LazyListState,
    accentColor: Color = CyanPrimary,
    upTestTag: String,
    downTestTag: String,
    modifier: Modifier = Modifier,
    scrollStepPx: Float = 280f
) {
    val scope = rememberCoroutineScope()
    val canUp = listState.canScrollBackward
    val canDown = listState.canScrollForward

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TvScrollArrowButton(
            icon = Icons.Default.KeyboardArrowUp,
            contentDescription = "Scroll Up",
            enabled = canUp,
            accentColor = accentColor,
            testTag = upTestTag,
            onClick = {
                scope.launch {
                    runCatching { listState.animateScrollBy(-scrollStepPx) }
                }
            }
        )
        TvScrollArrowButton(
            icon = Icons.Default.KeyboardArrowDown,
            contentDescription = "Scroll Down",
            enabled = canDown,
            accentColor = accentColor,
            testTag = downTestTag,
            onClick = {
                scope.launch {
                    runCatching { listState.animateScrollBy(scrollStepPx) }
                }
            }
        )
    }
}

/**
 * Right-side vertical Up & Down scroll controls for standard verticalScroll containers
 * (Voice AI reply stage, Full Changelog dialog).
 */
@Composable
fun TvRightSideScrollArrows(
    scrollState: ScrollState,
    accentColor: Color = CyanPrimary,
    upTestTag: String,
    downTestTag: String,
    modifier: Modifier = Modifier,
    scrollStepPx: Int = 240
) {
    val scope = rememberCoroutineScope()
    val canUp = scrollState.value > 0
    val canDown = scrollState.value < scrollState.maxValue

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TvScrollArrowButton(
            icon = Icons.Default.KeyboardArrowUp,
            contentDescription = "Scroll Up",
            enabled = canUp,
            accentColor = accentColor,
            testTag = upTestTag,
            onClick = {
                scope.launch {
                    runCatching {
                        scrollState.animateScrollTo((scrollState.value - scrollStepPx).coerceAtLeast(0))
                    }
                }
            }
        )
        TvScrollArrowButton(
            icon = Icons.Default.KeyboardArrowDown,
            contentDescription = "Scroll Down",
            enabled = canDown,
            accentColor = accentColor,
            testTag = downTestTag,
            onClick = {
                scope.launch {
                    runCatching {
                        scrollState.animateScrollTo((scrollState.value + scrollStepPx).coerceAtMost(scrollState.maxValue))
                    }
                }
            }
        )
    }
}

@Composable
private fun TvScrollArrowButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    Surface(
        shape = CircleShape,
        color = when {
            focused -> Color.White
            enabled -> Color(0xE6141C2E)
            else -> Color(0x88101624)
        },
        border = BorderStroke(
            width = if (focused) 2.dp else 1.dp,
            color = when {
                focused -> Color.White
                enabled -> accentColor.copy(alpha = 0.55f)
                else -> Color.White.copy(alpha = 0.12f)
            }
        ),
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .focusable(interactionSource = interactionSource)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    focused -> Color(0xFF070A12)
                    enabled -> Color.White
                    else -> Color(0xFF475569)
                },
                modifier = Modifier.size(26.dp)
            )
        }
    }
}
