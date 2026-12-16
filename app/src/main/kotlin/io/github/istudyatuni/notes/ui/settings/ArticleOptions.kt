package io.github.istudyatuni.notes.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.article.ArticleOption
import io.github.istudyatuni.notes.article.ArticleSettings

private val qualityOptions = listOf(ArticleOption.QualityMin, ArticleOption.QualityMax, ArticleOption.QualityDefault)

private val ArticleOption.label: Int
  get() = when (this) {
    ArticleOption.PageMiB -> R.string.article_html_size
    ArticleOption.ArticleMiB -> R.string.article_total_size
    ArticleOption.ImageMiB -> R.string.article_image_size
    ArticleOption.ImageCount -> R.string.article_image_count
    ArticleOption.Redirects -> R.string.article_redirects
    ArticleOption.TimeoutSeconds -> R.string.article_timeout
    ArticleOption.Megapixels -> R.string.article_resolution
    ArticleOption.QualityMin -> R.string.article_quality_min
    ArticleOption.QualityMax -> R.string.article_quality_max
    ArticleOption.QualityDefault -> R.string.article_quality_default
  }

@Composable
private fun ArticleOption.unit(): String = when (this) {
  ArticleOption.PageMiB, ArticleOption.ArticleMiB, ArticleOption.ImageMiB -> stringResource(R.string.article_mib)
  ArticleOption.TimeoutSeconds -> stringResource(R.string.article_seconds)
  ArticleOption.Megapixels -> stringResource(R.string.article_mp)
  ArticleOption.ImageCount, ArticleOption.Redirects -> ""
  else -> "%"
}

@Composable
internal fun ArticleOptions(settings: ArticleSettings, onSettingsChange: (ArticleSettings) -> Unit) {
  var editing by rememberSaveable { mutableStateOf<ArticleOption?>(null) }
  @Composable
  fun group(@StringRes title: Int, vararg options: ArticleOption) {
    Text(
      stringResource(title), Modifier.padding(start = 16.dp, top = 12.dp),
      style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
      Column {
        for ((index, option) in options.withIndex()) {
          if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
          val quality = option == ArticleOption.QualityDefault
          Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { editing = option }
              .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              stringResource(if (quality) R.string.article_webp_quality else option.label),
              Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            )
            val value = if (quality) {
              val range = settings.qualityRange
              "${settings.quality}% (${range.first}–${range.last}%)"
            } else {
              "${settings[option]} ${option.unit()}".trimEnd()
            }
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
          }
        }
      }
    }
  }

  group(
    R.string.article_sizes, ArticleOption.PageMiB, ArticleOption.ArticleMiB, ArticleOption.ImageMiB,
    ArticleOption.ImageCount,
  )
  group(R.string.article_network, ArticleOption.Redirects, ArticleOption.TimeoutSeconds)
  group(R.string.article_images, ArticleOption.Megapixels, ArticleOption.QualityDefault)
  editing?.let { option ->
    ArticleOptionDialog(option, settings, onDismiss = { editing = null }, onSave = {
      onSettingsChange(it)
      editing = null
    })
  }
}

@Composable
private fun ArticleOptionDialog(
  option: ArticleOption,
  settings: ArticleSettings,
  onDismiss: () -> Unit,
  onSave: (ArticleSettings) -> Unit,
) {
  val quality = option == ArticleOption.QualityDefault
  val options = if (quality) qualityOptions else listOf(option)
  var inputs by rememberSaveable { mutableStateOf(options.map { settings[it].toString() }) }
  val values = options.mapIndexed { i, field -> inputs[i].toIntOrNull()?.takeIf { it in field.range } }
  val validFields = values.all { it != null }
  val updated = if (validFields) settings.updated(options.zip(values.requireNoNulls()).toMap()) else null
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(if (quality) R.string.article_webp_quality else option.label)) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (option == ArticleOption.Megapixels) Text(stringResource(R.string.article_resolution_hint))
        options.forEachIndexed { index, field ->
          val range = field.range
          OutlinedTextField(
            value = inputs[index],
            onValueChange = { text ->
              if (text.length <= 4 && text.all(Char::isDigit)) inputs = inputs.toMutableList().apply { set(index, text) }
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (quality) stringResource(field.label) else stringResource(R.string.article_limit)) },
            suffix = { Text(field.unit()) },
            supportingText = { Text("${range.first}–${range.last}") },
            singleLine = true,
            isError = values[index] == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          )
        }
        if (quality && validFields && updated == null) {
          Text(stringResource(R.string.article_quality_invalid), color = MaterialTheme.colorScheme.error)
        }
        TextButton(onClick = { inputs = options.map { it.default.toString() } }) {
          Text(stringResource(R.string.article_restore_default))
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = updated != null,
        onClick = { updated?.let(onSave) },
      ) { Text(stringResource(R.string.save_note)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}
