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

@Composable
internal fun NotePreviewText(text: String, hidden: Boolean, style: TextStyle, color: Color = Color.Unspecified) {
  NoteTextVisibility(hidden) {
    if (hidden) {
      Text(text, style = style, color = color)
    } else {
      val linkColor = MaterialTheme.colorScheme.primary
      val preview = remember(text, linkColor) {
        val spannable = SpannableString(text)
        if (!Linkify.addLinks(spannable, Linkify.WEB_URLS)) return@remember AnnotatedString(text)

        val linkStyles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        buildAnnotatedString {
          append(text)
          for (span in spannable.getSpans(0, text.length, URLSpan::class.java)) {
            addLink(LinkAnnotation.Url(span.url, linkStyles), spannable.getSpanStart(span), spannable.getSpanEnd(span))
          }
        }
      }
      Text(preview, style = style, color = color)
    }
  }
}
