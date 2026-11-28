package com.pumppan.controlx2.help

import android.content.Context
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import java.util.Locale

/** 应用内说明页的最小 Markdown 块：只覆盖当前修订稿用到的标题、引用、段落和列表。 */
sealed interface BolusHelpBlock {
    data class Title(val text: AnnotatedString) : BolusHelpBlock
    data class Heading(val text: AnnotatedString) : BolusHelpBlock
    data class Quote(val text: AnnotatedString) : BolusHelpBlock
    data class Paragraph(val text: AnnotatedString) : BolusHelpBlock
    data class Bullet(val text: AnnotatedString, val ordered: Boolean) : BolusHelpBlock
}

object BolusHelpMarkdown {
    private const val ZH_ASSET = "help/bolus_v2.md"
    private const val EN_ASSET = "help/bolus_v2_en.md"
    private val ORDERED_PREFIX = Regex("^\\d+\\.\\s+")

    fun assetForLocale(context: Context): String {
        val locale: Locale = context.resources.configuration.locales[0]
        return if (locale.language == Locale.SIMPLIFIED_CHINESE.language) ZH_ASSET else EN_ASSET
    }

    fun load(context: Context, assetPath: String): String =
        context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }

    fun parse(markdown: String): List<BolusHelpBlock> = markdown.lineSequence().mapNotNull { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() || line == "---" -> null
            line.startsWith("# ") -> BolusHelpBlock.Title(parseInline(line.removePrefix("# ")))
            line.startsWith("## ") -> BolusHelpBlock.Heading(parseInline(line.removePrefix("## ")))
            line.startsWith("> ") -> BolusHelpBlock.Quote(parseInline(line.removePrefix("> ")))
            line.startsWith("- ") -> BolusHelpBlock.Bullet(parseInline(line.removePrefix("- ")), ordered = false)
            ORDERED_PREFIX.containsMatchIn(line) -> BolusHelpBlock.Bullet(
                parseInline(ORDERED_PREFIX.replace(line, "")),
                ordered = true,
            )
            else -> BolusHelpBlock.Paragraph(parseInline(line))
        }
    }.toList()

    private fun parseInline(text: String): AnnotatedString = buildAnnotatedString {
        var remaining = text
        while (remaining.isNotEmpty()) {
            val boldStart = remaining.indexOf("**")
            if (boldStart < 0) {
                append(remaining)
                break
            }
            append(remaining.substring(0, boldStart))
            val boldEnd = remaining.indexOf("**", boldStart + 2)
            if (boldEnd < 0) {
                append(remaining.substring(boldStart))
                break
            }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(remaining.substring(boldStart + 2, boldEnd))
            }
            remaining = remaining.substring(boldEnd + 2)
        }
    }
}
