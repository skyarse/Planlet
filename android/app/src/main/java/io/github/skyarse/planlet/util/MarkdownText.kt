package io.github.skyarse.planlet.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/**
 * Renders inline Markdown (**bold**, *italic*, `code`, [label](url)) and auto-detected
 * HTTP(S) URLs as clickable Compose LinkAnnotations.
 */
object MarkdownFormatter {
    private val TOKEN_REGEX = Regex(
        """\[([^\]\n]+)]\((https?://[^\s)]+)\)|(https?://[^\s<>()]+)|\*\*([^*\n]+)\*\*|`([^`\n]+)`|\*([^*\n]+)\*"""
    )

    private val URL_ONLY_REGEX = Regex("""https?://[^\s<>()]+""")

    fun extractUrls(text: String): List<String> =
        URL_ONLY_REGEX.findAll(text)
            .map { trimTrailingPunctuation(it.value) }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

    fun format(
        text: String,
        linkColor: Color,
        codeBackground: Color
    ): AnnotatedString = buildAnnotatedString {
        var cursor = 0
        for (match in TOKEN_REGEX.findAll(text)) {
            if (match.range.first > cursor) {
                append(text.substring(cursor, match.range.first))
            }
            val mdLinkLabel = match.groupValues[1]
            val mdLinkUrl = match.groupValues[2]
            val bareUrl = match.groupValues[3]
            val boldText = match.groupValues[4]
            val codeText = match.groupValues[5]
            val italicText = match.groupValues[6]

            when {
                mdLinkLabel.isNotEmpty() && mdLinkUrl.isNotEmpty() -> {
                    val start = length
                    append(mdLinkLabel)
                    addLink(
                        LinkAnnotation.Url(
                            url = mdLinkUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        ),
                        start,
                        length
                    )
                }
                bareUrl.isNotEmpty() -> {
                    val cleanUrl = trimTrailingPunctuation(bareUrl)
                    val trailing = bareUrl.substring(cleanUrl.length)
                    val start = length
                    append(cleanUrl)
                    addLink(
                        LinkAnnotation.Url(
                            url = cleanUrl,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        ),
                        start,
                        length
                    )
                    if (trailing.isNotEmpty()) append(trailing)
                }
                boldText.isNotEmpty() -> {
                    val start = length
                    append(boldText)
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                }
                codeText.isNotEmpty() -> {
                    val start = length
                    append(codeText)
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBackground
                        ),
                        start,
                        length
                    )
                }
                italicText.isNotEmpty() -> {
                    val start = length
                    append(italicText)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                }
                else -> append(match.value)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            append(text.substring(cursor))
        }
    }

    private fun trimTrailingPunctuation(url: String): String {
        var end = url.length
        while (end > 0 && url[end - 1] in listOf('.', ',', ';', ':', '!', '?', ')', ']')) {
            end--
        }
        return url.substring(0, end)
    }
}
