package io.github.istudyatuni.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R

internal fun tagBackground(rgb: Int) = Color(rgb or 0xff000000.toInt())

internal fun tagContentColor(background: Color): Color {
  val luminance = background.luminance()
  val blackContrast = (luminance + 0.05f) / 0.05f
  val whiteContrast = 1.05f / (luminance + 0.05f)
  return if (blackContrast >= whiteContrast) Color.Black else Color.White
}

@Composable
internal fun TagChip(
  name: String,
  rgb: Int,
  modifier: Modifier = Modifier,
  filled: Boolean = true,
  highlighted: Boolean = false,
  excluded: Boolean = false,
  onClickLabel: String? = null,
  onLongClickLabel: String? = null,
  onLongClick: (() -> Unit)? = null,
  onClick: (() -> Unit)? = null,
) {
  val background = tagBackground(rgb)
  val shape = RoundedCornerShape(6.dp)
  val content = tagContentColor(background)
  val interactive = if (onClick == null) modifier else modifier.clip(shape).combinedClickable(
    onClickLabel = onClickLabel,
    role = Role.Button,
    onLongClickLabel = onLongClickLabel,
    onLongClick = onLongClick,
    onClick = onClick,
  )
  val excludedLabel = if (excluded) stringResource(R.string.tag_excluded) else null
  Surface(
    modifier = if (highlighted || excluded) interactive.semantics(mergeDescendants = highlighted) {
      if (highlighted) selected = true
      if (excludedLabel != null) stateDescription = excludedLabel
    } else interactive,
    shape = shape,
    color = if (filled) background else Color.Transparent,
    contentColor = if (filled) content else MaterialTheme.colorScheme.onSurface,
    border = when {
      highlighted -> BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
      !filled -> BorderStroke(1.dp, background)
      else -> null
    },
  ) {
    Row(
      modifier = Modifier.padding(start = if (excluded) 6.dp else 10.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (excluded) Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
      Text(
        name,
        style = MaterialTheme.typography.labelLarge,
        textDecoration = if (excluded) TextDecoration.LineThrough else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
