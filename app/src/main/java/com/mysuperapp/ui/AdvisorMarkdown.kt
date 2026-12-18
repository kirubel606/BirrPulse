package com.mysuperapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MarkdownText
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import java.net.URI

private val parser = Parser.builder().extensions(listOf(TablesExtension.create())).build()
private val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = Brand.slate100)
private val boldStyle = SpanStyle(fontWeight = FontWeight.Bold)

@Composable
internal fun AdviserMarkdown(source: String) {
    val blocks = remember(source) { parser.parse(source).children().toList() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (block in blocks) {
            if (block is TableBlock) {
                MarkdownTable(block)
            } else {
                val text = remember(block) { buildAnnotatedString { appendNode(block) } }
                Text(text, color = Brand.slate800, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
    }
}

@Composable
private fun MarkdownTable(table: TableBlock) {
    val rows = remember(table) {
        table.children().flatMap { it.children() }.map { row ->
            row.children().filterIsInstance<TableCell>().map { cell ->
                buildAnnotatedString {
                    withStyle(if (cell.isHeader) boldStyle else SpanStyle()) { appendNode(cell) }
                }
            }.toList()
        }.toList()
    }
    if (rows.isEmpty()) return
    // Measure each column independently so values stay aligned as the table scrolls.
    Row(Modifier.horizontalScroll(rememberScrollState()).background(Brand.slate50)) {
        for (column in rows.first().indices) {
            Column {
                for (row in rows) {
                    Text(
                        row.getOrElse(column) { AnnotatedString("") },
                        modifier = Modifier.widthIn(min = 96.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                        color = Brand.slate800,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

private fun AnnotatedString.Builder.appendNode(node: Node, depth: Int = 0) {
    when (node) {
        is MarkdownText -> append(node.literal)
        is Heading -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp)) { appendChildren(node, depth) }
        is StrongEmphasis -> withStyle(boldStyle) { appendChildren(node, depth) }
        is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendChildren(node, depth) }
        is Code -> withStyle(codeStyle) { append(node.literal) }
        is FencedCodeBlock -> withStyle(codeStyle) { append(node.literal.trimEnd('\n')) }
        is IndentedCodeBlock -> withStyle(codeStyle) { append(node.literal.trimEnd('\n')) }
        is SoftLineBreak -> append(" ")
        is HardLineBreak -> append("\n")
        is ThematicBreak -> append("────────")
        is BlockQuote -> withStyle(SpanStyle(color = Brand.slate600, fontStyle = FontStyle.Italic)) {
            node.children().forEachIndexed { index, child ->
                if (index > 0) append("\n")
                append("│ ")
                appendNode(child, depth)
            }
        }
        is BulletList -> appendList(node, depth)
        is OrderedList -> appendList(node, depth, node.markerStartNumber ?: 1)
        is Link -> {
            val uri = runCatching { URI(node.destination) }.getOrNull()
            if (uri?.scheme?.lowercase() in listOf("https", "http") && uri?.host != null) {
                val styles = TextLinkStyles(SpanStyle(color = Brand.emerald700, textDecoration = TextDecoration.Underline))
                withLink(LinkAnnotation.Url(node.destination, styles)) { appendChildren(node, depth) }
            } else {
                appendChildren(node, depth)
            }
        }
        else -> appendChildren(node, depth)
    }
}

private fun AnnotatedString.Builder.appendChildren(node: Node, depth: Int) {
    node.children().forEach { appendNode(it, depth) }
}

private fun AnnotatedString.Builder.appendList(node: Node, depth: Int, start: Int? = null) {
    node.children().forEachIndexed { index, item ->
        if (index > 0) append("\n")
        append("  ".repeat(depth))
        append(if (start == null) "• " else "${start + index}. ")
        item.children().forEachIndexed { blockIndex, block ->
            if (blockIndex > 0) append("\n")
            appendNode(block, depth + 1)
        }
    }
}
