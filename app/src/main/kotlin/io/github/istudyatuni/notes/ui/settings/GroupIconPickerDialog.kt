package io.github.istudyatuni.notes.ui.settings

import android.content.res.Resources
import android.util.LruCache
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.ui.DEFAULT_GROUP_ICON_KEY
import io.github.istudyatuni.notes.ui.groupIconDrawables
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val thumbnailSize = 24.dp
private val thumbnailDispatcher = Dispatchers.Default.limitedParallelism(2)

@Composable
internal fun GroupIconPickerDialog(
  selectedKey: String,
  onSelect: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var query by rememberSaveable { mutableStateOf("") }
  val searchTerm = query.trim().replace(' ', '-')
  val icons = remember { groupIconDrawables.entries.toList() }
  val results = remember(icons, searchTerm) {
    if (searchTerm.isEmpty()) icons else icons.filter { it.key.contains(searchTerm, ignoreCase = true) }
  }
  val gridState = rememberLazyGridState()
  val visibleSelection = if (selectedKey in groupIconDrawables) selectedKey else DEFAULT_GROUP_ICON_KEY
  val resources = LocalResources.current
  val sizePx = with(LocalDensity.current) { thumbnailSize.roundToPx().coerceAtLeast(1) }
  val thumbnails = remember(resources, sizePx) { IconThumbnails(resources, sizePx) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.choose_group_icon)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = query,
          onValueChange = {
            query = it
            gridState.requestScrollToItem(0)
          },
          modifier = Modifier.fillMaxWidth(),
          label = { Text(stringResource(R.string.search_group_icons)) },
          singleLine = true,
          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        )
        Box(Modifier.fillMaxWidth().height(288.dp), contentAlignment = Alignment.Center) {
          if (results.isEmpty()) {
            Text(stringResource(R.string.no_matching_group_icons))
          } else {
            LazyVerticalGrid(
              columns = GridCells.Adaptive(minSize = 48.dp),
              state = gridState,
              modifier = Modifier.fillMaxSize(),
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              items(results, key = { it.key }) { (key, drawableId) ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                  FilledIconToggleButton(
                    checked = key == visibleSelection,
                    onCheckedChange = { onSelect(key) },
                    modifier = Modifier.semantics { contentDescription = key.replace('-', ' ') },
                  ) {
                    IconThumbnail(thumbnails, drawableId)
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
    },
  )
}

@Composable
private fun IconThumbnail(thumbnails: IconThumbnails, drawableId: Int) {
  var bitmap by remember(thumbnails, drawableId) { mutableStateOf(thumbnails[drawableId]) }
  LaunchedEffect(thumbnails, drawableId) {
    if (bitmap == null) bitmap = thumbnails.load(drawableId)
  }

  val image = bitmap
  if (image == null) {
    Spacer(Modifier.size(thumbnailSize))
  } else {
    Icon(image, contentDescription = null, modifier = Modifier.size(thumbnailSize))
  }
}

private class IconThumbnails(private val resources: Resources, private val sizePx: Int) {
  private val cache = object : LruCache<Int, ImageBitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: Int, value: ImageBitmap): Int = value.asAndroidBitmap().allocationByteCount
  }

  operator fun get(drawableId: Int): ImageBitmap? = cache.get(drawableId)

  suspend fun load(drawableId: Int): ImageBitmap? = withContext(thumbnailDispatcher) {
    cache.get(drawableId) ?: try {
      val bitmap = resources.getDrawable(drawableId, null).mutate().toBitmap(sizePx, sizePx)
      bitmap.asImageBitmap().also { cache.put(drawableId, it) }
    } catch (_: Resources.NotFoundException) {
      null
    }
  }
}
