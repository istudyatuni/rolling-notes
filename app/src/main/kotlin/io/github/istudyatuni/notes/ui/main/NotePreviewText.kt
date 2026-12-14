package io.github.istudyatuni.notes.ui.main

import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import java.time.LocalDate
import java.time.format.DateTimeParseException

private val datePattern = Regex("""\b[0-9]{4}-[0-9]{2}-[0-9]{2}\b""")
private val urlScheme = Regex("""[A-Za-z][A-Za-z0-9+.-]*://""")

@Composable
internal fun NotePreviewText(
  text: String,
  hidden: Boolean,
  style: TextStyle,
  color: Color,
  onDateLink: (LocalDate) -> Unit,
) {
  NoteTextVisibility(hidden) {
    if (hidden) {
      Text(text, style = style, color = color)
    } else {
      val linkColor = MaterialTheme.colorScheme.primary
      val preview = remember(text, linkColor, onDateLink) {
        val spannable = SpannableString(text)
        Linkify.addLinks(spannable, Linkify.WEB_URLS)

        val linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        buildAnnotatedString {
          append(text)
          for (span in spannable.getSpans(0, text.length, URLSpan::class.java)) {
            val start = spannable.getSpanStart(span)
            // Linkify adds http:// to bare domains, so check the original text.
            if (!urlScheme.matchesAt(text, start)) continue
            addLink(LinkAnnotation.Url(span.url, linkStyles), start, spannable.getSpanEnd(span))
          }
          for (match in datePattern.findAll(text)) {
            val start = match.range.first
            val end = match.range.last + 1
            if (spannable.getSpans(start, end, URLSpan::class.java).isNotEmpty()) continue
            val date = try {
              LocalDate.parse(match.value)
            } catch (_: DateTimeParseException) {
              continue
            }
            addLink(LinkAnnotation.Clickable(match.value, linkStyles) { onDateLink(date) }, start, end)
          }
        }
      }
      Text(preview, style = style, color = color)
    }
  }
}
