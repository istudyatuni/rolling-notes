package io.github.istudyatuni.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class ReaderContent(val html: String, val headings: List<ArticleHeading>)
internal data class ArticleHeading(val level: Int, val label: String, val anchor: String)

private val headingTag = Regex("""<(/?)h([1-6])(?: id="(ref-[^"]+)")?>""")
private val inlineTag = Regex("""<[^>]*>""")
private val spaces = Regex("""[\s\u00a0]+""")

// The cached HTML contains only normalized tags and escaped text. Add IDs to the
// reader copy so old articles get anchors without changing the backup format.
internal fun prepareReaderContent(body: String): ReaderContent {
  val headings = mutableListOf<ArticleHeading>()
  val html = StringBuilder()
  var copied = 0
  var opening: MatchResult? = null
  for (tag in headingTag.findAll(body)) {
    val (slash, level) = tag.destructured
    if (slash.isEmpty()) {
      opening = tag
      continue
    }
    val start = opening ?: continue
    opening = null
    if (start.groupValues[2] != level) continue
    val label = headingLabel(body.substring(start.range.last + 1, tag.range.first))
    if (label.isEmpty()) continue
    val existing = start.groups[3]?.value?.let(::decodeArticleText)
    val anchor = existing ?: "section-${headings.size}"
    headings += ArticleHeading(level.toInt(), label, anchor)
    if (existing != null) continue
    html.append(body, copied, start.range.first).append("""<h$level id="$anchor">""")
    copied = start.range.last + 1
  }
  val anchored = if (headings.isEmpty()) body else html.append(body, copied, body.length).toString()
  return ReaderContent(markInlineImages(anchored), headings)
}

private fun headingLabel(html: String): String {
  val text = inlineTag.replace(html) { match ->
    when {
      match.value == "<br>" -> " "
      match.value.startsWith("<img ") -> match.value.substringAfter(" alt=\"", "").substringBefore('"')
      else -> ""
    }
  }
  return decodeArticleText(text).replace(spaces, " ").trim()
}

private fun decodeArticleText(text: String) =
  text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")

@Composable
internal fun ArticleContents(
  visible: Boolean,
  title: String,
  headings: List<ArticleHeading>,
  onDismiss: () -> Unit,
  onSelect: (String) -> Unit,
) {
  if (headings.isEmpty()) return
  val listState = rememberLazyListState()
  val topLevel = remember(headings) { headings.minOf { it.level } }
  val label = stringResource(R.string.article_contents)
  AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
    Box(
      Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = .32f))
        .clickable(
          interactionSource = null,
          indication = null,
          onClickLabel = stringResource(R.string.close),
          onClick = onDismiss,
        ),
    )
  }
  BoxWithConstraints(Modifier.fillMaxWidth()) {
    val limit = maxHeight * .75f
    AnimatedVisibility(
      visible,
      enter = slideInVertically { -it },
      exit = slideOutVertically { -it },
    ) {
      Surface(
        modifier = Modifier.fillMaxWidth().heightIn(max = limit).semantics { paneTitle = label },
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 4.dp,
      ) {
        LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
          item { ContentsRow(title, 0) { onSelect("top") } }
          items(headings, key = { it.anchor }) { heading ->
            ContentsRow(heading.label, heading.level - topLevel + 1) { onSelect(heading.anchor) }
          }
        }
      }
    }
  }
}

@Composable
private fun ContentsRow(label: String, depth: Int, onClick: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
      .heightIn(min = 48.dp).padding(start = (16 + 16 * depth).dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    contentAlignment = Alignment.CenterStart,
  ) {
    Text(
      label,
      style = when (depth) {
        0 -> MaterialTheme.typography.titleMedium
        1 -> MaterialTheme.typography.bodyLarge
        else -> MaterialTheme.typography.bodyMedium
      },
      maxLines = 3,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
