package io.github.istudyatuni.notes.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
internal fun TagChip(name: String, rgb: Int, modifier: Modifier = Modifier) {
  val background = tagBackground(rgb)
  Surface(modifier, shape = RoundedCornerShape(6.dp), color = background, contentColor = tagContentColor(background)) {
    Text(
      name,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
      style = MaterialTheme.typography.labelLarge,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}
