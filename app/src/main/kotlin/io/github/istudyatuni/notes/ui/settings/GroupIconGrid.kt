package io.github.istudyatuni.notes.ui.settings

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val thumbnailDispatcher = Dispatchers.Default.limitedParallelism(2)

@Composable
internal fun GroupIconGrid(
  icons: List<Map.Entry<String, Int>>,
  selectedKey: String,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val select by rememberUpdatedState(onSelect)
  val checkedPosition = remember(icons, selectedKey) { icons.indexOfFirst { it.key == selectedKey } }
  val viewId = rememberSaveable { View.generateViewId() }
  val density = LocalDensity.current
  val style = with(density) {
    GridStyle(48.dp.roundToPx(), 40.dp.roundToPx() / 2f, 24.dp.roundToPx().coerceAtLeast(1), 4.dp.roundToPx())
  }
  val colors = IconButtonDefaults.filledIconToggleButtonColors()

  key(style, colors) {
    val scope = rememberCoroutineScope()
    AndroidView(
      modifier = modifier,
      factory = { context ->
        val iconAdapter = IconGridAdapter(icons, scope, style, colors, context.resources)
        GridView(context).apply {
          id = viewId
          numColumns = GridView.AUTO_FIT
          columnWidth = style.cellSize
          horizontalSpacing = style.spacing
          verticalSpacing = style.spacing
          stretchMode = GridView.STRETCH_COLUMN_WIDTH
          choiceMode = AbsListView.CHOICE_MODE_SINGLE
          isVerticalScrollBarEnabled = false
          clipToPadding = false
          outlineProvider = ViewOutlineProvider.BOUNDS
          clipToOutline = true
          setDrawSelectorOnTop(true)
          setRecyclerListener { (it as IconGridCell).clear() }
          adapter = iconAdapter
          if (checkedPosition >= 0) setItemChecked(checkedPosition, true)
          setOnItemClickListener { _, _, position, _ -> select(iconAdapter.getItem(position).key) }
        }
      },
      update = { grid ->
        val adapter = grid.adapter as IconGridAdapter
        if (adapter.submit(icons)) {
          grid.clearChoices()
          grid.setSelection(0)
        }
        if (grid.checkedItemPosition != checkedPosition) {
          grid.clearChoices()
          if (checkedPosition >= 0) grid.setItemChecked(checkedPosition, true)
        }
      },
    )
  }
}

private data class GridStyle(val cellSize: Int, val buttonRadius: Float, val iconSize: Int, val spacing: Int)

private class IconGridAdapter(
  private var icons: List<Map.Entry<String, Int>>,
  private val scope: CoroutineScope,
  private val style: GridStyle,
  private val colors: IconToggleButtonColors,
  resources: Resources,
) : BaseAdapter() {
  private val thumbnails = IconThumbnails(resources, style.iconSize)

  fun submit(icons: List<Map.Entry<String, Int>>): Boolean {
    if (this.icons === icons) return false
    this.icons = icons
    notifyDataSetChanged()
    return true
  }

  override fun getCount(): Int = icons.size
  override fun getItem(position: Int): Map.Entry<String, Int> = icons[position]
  override fun getItemId(position: Int): Long = getItem(position).value.toLong()
  override fun hasStableIds(): Boolean = true

  override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
    val view = convertView as? IconGridCell ?: IconGridCell(parent.context, style, colors, scope, thumbnails)
    val (key, drawableId) = getItem(position)
    view.bind(key, drawableId)
    return view
  }
}

private class IconGridCell(
  context: Context,
  private val style: GridStyle,
  colors: IconToggleButtonColors,
  private val scope: CoroutineScope,
  private val thumbnails: IconThumbnails,
) : View(context) {
  private val containerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG)
  private val containerColor = colors.containerColor.toArgb()
  private val checkedContainerColor = colors.checkedContainerColor.toArgb()
  private val tint = PorterDuffColorFilter(colors.contentColor.toArgb(), PorterDuff.Mode.SRC_IN)
  private val checkedTint = PorterDuffColorFilter(colors.checkedContentColor.toArgb(), PorterDuff.Mode.SRC_IN)
  private var drawableId: Int? = null
  private var bitmap: Bitmap? = null
  private var load: Job? = null

  init {
    layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.cellSize)
  }

  fun bind(key: String, drawableId: Int) {
    if (this.drawableId == drawableId) return
    load?.cancel()
    this.drawableId = drawableId
    contentDescription = key.replace('-', ' ')
    bitmap = thumbnails[drawableId]
    if (bitmap == null) {
      load = scope.launch {
        bitmap = thumbnails.load(drawableId)
        invalidate()
      }
    }
    invalidate()
  }

  fun clear() {
    load?.cancel()
    load = null
    drawableId = null
    bitmap = null
  }

  override fun drawableStateChanged() {
    super.drawableStateChanged()
    invalidate()
  }

  override fun onDraw(canvas: Canvas) {
    val centerX = width / 2f
    val centerY = height / 2f
    containerPaint.color = if (isActivated) checkedContainerColor else containerColor
    canvas.drawCircle(centerX, centerY, style.buttonRadius, containerPaint)
    bitmap?.let { icon ->
      iconPaint.colorFilter = if (isActivated) checkedTint else tint
      canvas.drawBitmap(icon, centerX - icon.width / 2f, centerY - icon.height / 2f, iconPaint)
    }
  }
}

private class IconThumbnails(private val resources: Resources, private val sizePx: Int) {
  private val cache = object : LruCache<Int, Bitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
  }

  operator fun get(drawableId: Int): Bitmap? = cache.get(drawableId)

  suspend fun load(drawableId: Int): Bitmap? = withContext(thumbnailDispatcher) {
    cache.get(drawableId) ?: try {
      resources.getDrawable(drawableId, null).mutate().toBitmap(sizePx, sizePx).also { bitmap ->
        bitmap.density = Bitmap.DENSITY_NONE
        bitmap.prepareToDraw()
        cache.put(drawableId, bitmap)
      }
    } catch (_: Resources.NotFoundException) {
      null
    }
  }
}
