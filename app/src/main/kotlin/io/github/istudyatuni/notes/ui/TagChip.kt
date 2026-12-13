package io.github.istudyatuni.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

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
  onClickLabel: String? = null,
  onClick: (() -> Unit)? = null,
) {
  val background = tagBackground(rgb)
  val shape = RoundedCornerShape(6.dp)
  val content = tagContentColor(background)
  val interactive = if (onClick == null) modifier else modifier.clip(shape)
    .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
  Surface(
    modifier = if (highlighted) interactive.semantics(mergeDescendants = true) { selected = true } else interactive,
    shape = shape,
    color = if (filled) background else Color.Transparent,
    contentColor = if (filled) content else MaterialTheme.colorScheme.onSurface,
    border = when {
      highlighted -> BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface)
      !filled -> BorderStroke(1.dp, background)
      else -> null
    },
  ) {
    Text(
      name,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
      style = MaterialTheme.typography.labelLarge,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
