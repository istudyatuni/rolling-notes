package io.github.istudyatuni.notes.ui.main

import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import io.github.istudyatuni.notes.data.ArticlePreview
import java.time.LocalDate
import java.time.format.DateTimeParseException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val datePattern = Regex("""\b[0-9]{4}-[0-9]{2}-[0-9]{2}\b""")
private val urlScheme = Regex("""[A-Za-z][A-Za-z0-9+.-]*://""")
private val urlSuffix = Regex("""[/=+~#&*@$)-]+(?=$|[\s.,;:!?])""")

private fun completeUrl(text: String, end: Int, match: String): String {
  val suffix = urlSuffix.matchAt(text, end)?.value ?: return match
  if (')' !in suffix) return match + suffix
  // Keep closing parentheses in paths such as /wiki/Title_(topic), but not around a link.
  var open = match.count { it == '(' } - match.count { it == ')' }
  return match + suffix.takeWhile { it != ')' || open-- > 0 }
}

internal class NoteLinks(text: String, articles: List<ArticlePreview>) {
  // Linkify accepts trailing URL punctuation at end of input but drops it before
  // whitespace. Give every link the same boundary, then restore URL suffixes.
  val spannable = SpannableString("$text ").apply { Linkify.addLinks(this, Linkify.WEB_URLS) }
  // Linkify adds http:// to bare domains, so check the original text.
  val links = spannable.getSpans(0, text.length, URLSpan::class.java)
    .filter { urlScheme.matchesAt(text, spannable.getSpanStart(it)) }
    .sortedBy(spannable::getSpanStart)
    .map { span ->
      val start = spannable.getSpanStart(span)
      Link(start, completeUrl(text, spannable.getSpanEnd(span), span.url), span.url)
    }

  data class Link(val start: Int, val url: String, val originalMatch: String)

  val articleUrls: List<HttpUrl>
  val uncachedUrls: Map<HttpUrl, String>

  init {
    // Keep the first spelling in the picker, even when the canonical URL is percent-encoded.
    val web = linkedMapOf<HttpUrl, Link>()
    for (link in links) {
      val url = link.url.toHttpUrlOrNull() ?: continue
      web.putIfAbsent(url, link)
    }
    val cached = articles.mapTo(mutableSetOf()) { it.url }
    val available = linkedMapOf<HttpUrl, String>()
    articleUrls = web.map { (url, link) ->
      if (url in cached) return@map url
      // Older versions cached Linkify's shortened URL when text followed the link.
      if (cached.isNotEmpty() && link.originalMatch != link.url) {
        val shortened = link.originalMatch.toHttpUrlOrNull()
        if (shortened != null && shortened in cached && shortened !in web) return@map shortened
      }
      available[url] = text.substring(link.start, link.start + link.url.length)
      url
    }.distinct()
    uncachedUrls = available
  }
}

@Composable
internal fun highlightedText(text: String, ranges: List<IntRange>): AnnotatedString {
  val background = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.30f)
  return remember(text, ranges, background) {
    if (ranges.isEmpty()) return@remember AnnotatedString(text)
    buildAnnotatedString {
      append(text)
      val style = SpanStyle(background = background)
      for (range in ranges) addStyle(style, range.first, range.last + 1)
    }
  }
}

@Composable
internal fun NotePreviewText(
  text: String,
  links: NoteLinks?,
  style: TextStyle,
  color: Color,
  onDateLink: (LocalDate) -> Unit,
  highlights: List<IntRange>,
) {
  NoteTextVisibility(links == null) {
    if (links == null) {
      Text(text, style = style, color = color)
    } else {
      val linkColor = MaterialTheme.colorScheme.primary
      val highlighted = highlightedText(text, highlights)
      val preview = remember(highlighted, linkColor, onDateLink) {
        val spannable = links.spannable

        val linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        buildAnnotatedString {
          append(highlighted)
          for (link in links.links) {
            addLink(LinkAnnotation.Url(link.url, linkStyles), link.start, link.start + link.url.length)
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
