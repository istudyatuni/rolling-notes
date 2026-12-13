package io.github.istudyatuni.notes.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R

internal val tagPalette = listOf(
  0xF9AAA5, 0xFFC088, 0xF7DA75, 0xB6DC8B, 0x7ED9BF,
  0x83D8EC, 0x9CC8FF, 0xBEAFF8, 0xEDACE2, 0xBBC4CE,
  0xAD3945, 0x97531E, 0x716216, 0x39733B, 0x00766A,
  0x0B7285, 0x345DAB, 0x6B48AC, 0x913773, 0x525D6B,
)

private fun String.singleLineTag() = filterNot { it == '\n' || it == '\r' || it == '\u0000' }

private fun Int.hex() = toString(16).padStart(6, '0').uppercase()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagEditorDialog(
  initialName: String,
  takenNames: List<String>,
  initialColor: Int? = null,
  saving: Boolean = false,
  failed: Boolean = false,
  onDelete: (() -> Unit)? = null,
  onDismiss: () -> Unit,
  onSave: (String, Int) -> Unit,
) {
  var name by rememberSaveable { mutableStateOf(initialName.singleLineTag()) }
  var rgb by rememberSaveable { mutableStateOf(initialColor ?: tagPalette[takenNames.size % tagPalette.size]) }
  var custom by rememberSaveable { mutableStateOf(rgb !in tagPalette) }
  var hex by rememberSaveable { mutableStateOf(rgb.hex()) }
  val trimmed = name.trim()
  val normalized = trimmed.lowercase()
  val duplicate = takenNames.any { it.lowercase() == normalized }
  val valid = trimmed.isNotEmpty() && !duplicate && (!custom || hex.length == 6)
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(if (initialColor == null) R.string.create_tag else R.string.edit_tag)) },
    text = {
      Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it.singleLineTag() },
          enabled = !saving,
          singleLine = true,
          label = { Text(stringResource(R.string.tag_name)) },
          isError = duplicate,
          modifier = Modifier.fillMaxWidth(),
        )
        if (duplicate) Text(stringResource(R.string.duplicate_tag), color = MaterialTheme.colorScheme.error)
        TagChip(trimmed.ifEmpty { stringResource(R.string.tag_preview) }, rgb)
        if (custom) {
          CustomTagColor(rgb, hex, !saving) { input ->
            hex = input
            if (input.length == 6) rgb = input.toInt(16)
          }
        } else {
          FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, maxItemsInEachRow = 5) {
            for (color in tagPalette) {
              val background = tagBackground(color)
              val label = "#${color.hex()}"
              Box(
                Modifier.size(48.dp).clip(CircleShape)
                  .selectable(rgb == color, enabled = !saving, role = Role.RadioButton) { rgb = color }
                  .semantics { contentDescription = label }
                  .padding(6.dp).background(background, CircleShape),
                contentAlignment = Alignment.Center,
              ) {
                if (rgb == color) Icon(Icons.Filled.Check, null, tint = tagContentColor(background))
              }
            }
          }
        }
        TextButton(
          onClick = {
            hex = rgb.hex()
            custom = !custom
          },
          enabled = !saving,
        ) {
          Text(stringResource(if (custom) R.string.tag_presets else R.string.tag_custom_color))
        }
        if (failed) Text(stringResource(R.string.tag_update_error), color = MaterialTheme.colorScheme.error)
      }
    },
    confirmButton = {
      FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)) {
        val padding = if (onDelete == null) ButtonDefaults.TextButtonContentPadding else PaddingValues(horizontal = 4.dp)
        if (onDelete != null) {
          Box(Modifier.weight(1f)) {
            TextButton(
              onClick = onDelete,
              enabled = !saving,
              colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
              contentPadding = padding,
            ) {
              Text(stringResource(R.string.delete_note))
            }
          }
        }
        TextButton(onClick = onDismiss, enabled = !saving, contentPadding = padding) {
          Text(stringResource(R.string.cancel))
        }
        TextButton(onClick = { onSave(trimmed, rgb) }, enabled = valid && !saving, contentPadding = padding) {
          Text(stringResource(R.string.save_note))
        }
      }
    },
  )
}

private fun hsv(rgb: Int) = FloatArray(3).also { AndroidColor.colorToHSV(rgb, it) }

@Composable
private fun CustomTagColor(rgb: Int, hex: String, enabled: Boolean, onChange: (String) -> Unit) {
  // Keep the hue even when saturation or brightness is zero.
  var hue by rememberSaveable { mutableFloatStateOf(hsv(rgb)[0]) }
  var saturation by rememberSaveable { mutableFloatStateOf(hsv(rgb)[1]) }
  var value by rememberSaveable { mutableFloatStateOf(hsv(rgb)[2]) }
  fun publish() {
    val color = AndroidColor.HSVToColor(floatArrayOf(hue, saturation, value))
    onChange((color and 0xffffff).hex())
  }
  ColorSlider(stringResource(R.string.tag_hue), hue / 360f, enabled, (0..6).map { Color.hsv(it * 60f, 1f, 1f) }) {
    hue = it * 360f
    publish()
  }
  ColorSlider(
    stringResource(R.string.tag_saturation), saturation, enabled,
    listOf(Color.hsv(hue, 0f, value), Color.hsv(hue, 1f, value)),
  ) {
    saturation = it
    publish()
  }
  ColorSlider(
    stringResource(R.string.tag_brightness), value, enabled,
    listOf(Color.Black, Color.hsv(hue, saturation, 1f)),
  ) {
    value = it
    publish()
  }
  OutlinedTextField(
    value = hex,
    onValueChange = { input ->
      val digits = input.removePrefix("#").uppercase()
      if (digits.length <= 6 && digits.all { it in "0123456789ABCDEF" }) {
        if (digits.length == 6) {
          val channels = hsv(digits.toInt(16))
          hue = channels[0]
          saturation = channels[1]
          value = channels[2]
        }
        onChange(digits)
      }
    },
    label = { Text("HEX") },
    prefix = { Text("#") },
    singleLine = true,
    enabled = enabled,
    isError = hex.length != 6,
    modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
private fun ColorSlider(label: String, value: Float, enabled: Boolean, colors: List<Color>, onChange: (Float) -> Unit) {
  Column {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Box(contentAlignment = Alignment.Center) {
      Box(
        Modifier.fillMaxWidth().height(16.dp).background(Brush.horizontalGradient(colors), CircleShape)
          .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
      )
      Slider(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = label },
        colors = SliderDefaults.colors(
          activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent,
        ),
      )
    }
  }
}
