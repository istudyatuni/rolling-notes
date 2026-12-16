package io.github.istudyatuni.notes.ui.settings

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.istudyatuni.notes.ArticleSourceDialog
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.UpdateSettingsToolbar
import io.github.istudyatuni.notes.article.ArticleOption
import io.github.istudyatuni.notes.article.ImageResult
import io.github.istudyatuni.notes.article.SavedImage
import io.github.istudyatuni.notes.article.imagePreview
import io.github.istudyatuni.notes.ui.TooltipIconButton
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.rolling_notes_ffi.SavedArticle

internal enum class ImageOrder(val label: Int) {
  Size(R.string.articles_by_size),
  Article(R.string.images_article_order);

  fun arrange(images: List<SavedImage>): List<SavedImage> = when (this) {
    Size -> images.sortedByDescending { it.size }
    Article -> images.sortedBy { it.file.name.toInt() }
  }
}

@Composable
private fun ImageOrderMenu(order: ImageOrder, onChange: (ImageOrder) -> Unit) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    TextButton(onClick = { expanded = true }) {
      Text(stringResource(order.label))
      Icon(Icons.Default.ArrowDropDown, contentDescription = null)
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      for (item in ImageOrder.entries) {
        DropdownMenuItem(
          text = { Text(stringResource(item.label)) },
          trailingIcon = if (item == order) { { Icon(Icons.Default.Check, contentDescription = null) } } else null,
          modifier = Modifier.semantics { selected = item == order },
          onClick = {
            expanded = false
            onChange(item)
          },
        )
      }
    }
  }
}

@Composable
internal fun ArticleInspector(model: ManageArticlesViewModel, article: SavedArticle) {
  val results = model.results
  val reviewing = results != null
  val busy = model.compressing || model.saving
  fun back() {
    if (model.saving) return
    if (model.compressing || reviewing) model.cancelCompression() else model.closeInspector()
  }
  BackHandler { back() }
  UpdateSettingsToolbar(R.string.article_inspector, ::back, backEnabled = !model.saving)
  val images = model.images
  if (images == null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      val error = model.error
      if (error == null) CircularProgressIndicator() else Text(stringResource(error))
    }
    return
  }
  var order by rememberSaveable { mutableStateOf(ImageOrder.Size) }
  val shown = remember(images, results, order) {
    order.arrange(results?.map { it.original } ?: images)
  }
  val candidates = results.orEmpty().associateBy { it.original.file.name }
  val available = shown.filter {
    if (reviewing) candidates[it.file.name]?.compressed != null else it.compressible
  }.map { it.file.name }
  var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
  var keep by rememberSaveable(reviewing) { mutableStateOf(if (reviewing) available else emptyList()) }
  var options by rememberSaveable { mutableStateOf(false) }
  val range = model.settings.qualityRange
  var quality by rememberSaveable { mutableIntStateOf(model.settings.quality) }
  var comparing by rememberSaveable(reviewing) { mutableStateOf<String?>(null) }
  val checked = if (reviewing) keep else selected
  fun select(names: List<String>) {
    if (reviewing) keep = names else selected = names
  }
  val savings = results.orEmpty().filter { it.original.file.name in keep }.sumOf { it.original.size - it.size }

  Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(
        article.preview.title, Modifier.weight(1f).padding(vertical = 10.dp),
        style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
      )
      if (shown.size > 1) ImageOrderMenu(order) { order = it }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (images.isEmpty()) {
      Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.article_no_images)) }
      return@Column
    }
    if (!busy && available.isNotEmpty()) {
      Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
          SelectAllRow(checked.size, available.size) { select(if (it) available else emptyList()) }
        }
        Text(
          fileSize(shown.filter { it.file.name in checked || checked.isEmpty() }.sumOf { it.size }),
          Modifier.padding(end = 16.dp), style = MaterialTheme.typography.labelLarge,
        )
      }
    }
    HorizontalDivider()
    key(reviewing, order) {
      LazyColumn(Modifier.weight(1f)) {
        if (reviewing) {
          item {
            Text(
              stringResource(if (available.isEmpty()) R.string.compression_none else R.string.compression_compare_hint),
              Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
            )
          }
        }
        items(shown, key = { it.file.name }) { image ->
          val name = image.file.name
          val result = candidates[name]
          val enabled = !busy && name in available
          val toggle = { select(if (name in checked) checked - name else checked + name) }
          ImageRow(
            image, result, enabled, name in checked, toggle, model.settings[ArticleOption.Megapixels],
            onClick = { if (reviewing) comparing = name else toggle() },
          )
        }
      }
    }
    model.error?.let { Text(stringResource(it), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
    if (available.isNotEmpty() || reviewing || busy) {
      HorizontalDivider()
      Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
      ) {
        if (busy || reviewing) {
          TextButton(enabled = !model.saving, onClick = model::cancelCompression) { Text(stringResource(R.string.cancel)) }
        }
        if (reviewing && available.isNotEmpty()) {
          Button(enabled = !busy && keep.isNotEmpty(), onClick = { model.keep(keep.toSet()) }) {
            Text(stringResource(R.string.compression_keep, fileSize(savings)))
          }
        } else if (!reviewing && !busy) {
          Button(enabled = selected.isNotEmpty(), onClick = { options = true }) { Text(stringResource(R.string.compress_images)) }
        }
      }
    }
  }

  if (options) {
    AlertDialog(
      onDismissRequest = { options = false },
      title = { Text(stringResource(R.string.compress_images)) },
      text = {
        Column {
          Text(stringResource(R.string.compression_preview_hint))
          Text(stringResource(R.string.compression_quality, quality), Modifier.padding(top = 16.dp))
          Slider(
            value = quality.toFloat(),
            onValueChange = { quality = it.roundToInt() },
            valueRange = range.first.toFloat()..range.last.toFloat(),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = {
          options = false
          model.compress(shown.filter { it.file.name in selected }, quality)
        }) { Text(stringResource(R.string.compress_images)) }
      },
      dismissButton = { TextButton(onClick = { options = false }) { Text(stringResource(R.string.cancel)) } },
    )
  }
  comparing?.let { name ->
    candidates[name]?.let { CompareImages(it) { comparing = null } }
  }
}

@Composable
private fun ImageRow(
  image: SavedImage,
  result: ImageResult?,
  enabled: Boolean,
  checked: Boolean,
  toggle: () -> Unit,
  megapixels: Int,
  onClick: () -> Unit,
) {
  Row(
    Modifier.fillMaxWidth().then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
      .padding(horizontal = 4.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(checked, onCheckedChange = { toggle() }, enabled = enabled)
    val preview by produceState<Bitmap?>(null, image.file) {
      if (image.format != "SVG") value = withContext(Dispatchers.IO) { imagePreview(image.file, 192) }
    }
    val thumbnail = Modifier.size(60.dp).clip(MaterialTheme.shapes.small)
    preview?.let { Image(it.asImageBitmap(), null, thumbnail) } ?: Icon(Icons.Default.Image, null, thumbnail)
    Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
      val dimensions = if (image.width > 0) " · ${image.width}×${image.height}" else ""
      Text("images/${image.file.name} · ${image.format}$dimensions", style = MaterialTheme.typography.bodySmall)
      val before = fileSize(image.size)
      Text(
        if (result?.compressed != null) "$before → ${fileSize(result.size)}" else before,
        style = MaterialTheme.typography.titleSmall,
      )
      val hint = when {
        image.unavailable != null -> image.unavailable
        result == null || result.compressed != null -> null
        result.failed -> R.string.compression_image_failed
        else -> R.string.compression_no_gain
      }
      if (hint != null) {
        Text(
          if (hint == R.string.compression_too_large) stringResource(hint, megapixels) else stringResource(hint),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    if (image.format == "SVG") SvgSourceButton(image.file)
  }
}

@Composable
internal fun SvgSourceButton(file: File) {
  var open by rememberSaveable(file) { mutableStateOf(false) }
  TooltipIconButton(
    icon = Icons.Default.Code,
    label = stringResource(R.string.article_view_svg_source),
    onClick = { open = true },
  )
  if (open) {
    val context = LocalContext.current
    var source by remember(file) { mutableStateOf<String?>(null) }
    LaunchedEffect(file) {
      try {
        source = withContext(Dispatchers.IO) { file.readText() }
      } catch (_: IOException) {
        open = false
        Toast.makeText(context, R.string.article_svg_read_failed, Toast.LENGTH_SHORT).show()
      }
    }
    source?.let {
      ArticleSourceDialog(it, title = stringResource(R.string.article_svg_source, file.name)) { open = false }
    }
  }
}

@Composable
private fun CompareImages(result: ImageResult, dismiss: () -> Unit) {
  val compressed = result.compressed ?: return
  Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize()) {
      var after by rememberSaveable { mutableStateOf(false) }
      var zoom by remember { mutableFloatStateOf(1f) }
      var pan by remember { mutableStateOf(Offset.Zero) }
      val previews by produceState<Pair<Bitmap?, Bitmap?>?>(null, result) {
        value = withContext(Dispatchers.IO) {
          imagePreview(result.original.file, 2048) to imagePreview(compressed, 2048)
        }
      }
      val bitmap = if (after) previews?.second else previews?.first
      var viewport by remember { mutableStateOf(IntSize.Zero) }
      val transform = rememberTransformableState { scale, delta, _ ->
        if (bitmap != null) {
          val next = (zoom * scale).coerceIn(1f, 8f)
          val fit = minOf(viewport.width.toFloat() / bitmap.width, viewport.height.toFloat() / bitmap.height)
          val x = (bitmap.width * fit * next - viewport.width).coerceAtLeast(0f) / 2
          val y = (bitmap.height * fit * next - viewport.height).coerceAtLeast(0f) / 2
          val moved = pan * (next / zoom) + delta
          pan = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
          zoom = next
        }
      }
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
          Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { viewport = it }.transformable(transform),
          contentAlignment = Alignment.Center,
        ) {
          when {
            previews == null -> CircularProgressIndicator()
            bitmap == null -> Text(stringResource(R.string.download_image_format))
            else -> Image(
              bitmap.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
              },
            )
          }
        }
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(!after, onClick = { after = false }, label = {
            Text(stringResource(R.string.compression_before, fileSize(result.original.size)))
          })
          FilterChip(after, onClick = { after = true }, label = {
            Text(stringResource(R.string.compression_after, fileSize(result.size)))
          })
        }
        TextButton(onClick = dismiss) { Text(stringResource(R.string.close)) }
      }
    }
  }
}
