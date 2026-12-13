package io.github.istudyatuni.notes.ui.main

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R

@Composable
internal fun Modifier.tapToToggleNoteText(hidden: Boolean, onClick: (() -> Unit)?): Modifier {
  if (onClick == null) return this
  return clickable(
    role = Role.Button,
    onClickLabel = stringResource(if (hidden) R.string.reveal_note_text else R.string.hide_note_text),
    onClick = onClick,
  )
}

@Composable
internal fun NoteTextVisibility(
  hidden: Boolean,
  modifier: Modifier = Modifier,
  @StringRes hiddenLabel: Int = R.string.note_text_hidden,
  content: @Composable () -> Unit,
) {
  val textModifier = if (hidden) {
    val label = stringResource(hiddenLabel)
    val concealment = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocalView.current.isHardwareAccelerated) {
      Modifier.blur(radius = 16.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
      val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
      Modifier.drawWithContent {
        val radius = minOf(10.dp.toPx(), size.minDimension / 2)
        drawRoundRect(color = color, cornerRadius = CornerRadius(radius))
      }
    }
    Modifier.clearAndSetSemantics { contentDescription = label }.then(concealment)
  } else {
    Modifier
  }
  Box(modifier.then(textModifier)) { content() }
}
