package io.github.istudyatuni.notes.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.istudyatuni.notes.R

@Composable
internal fun rememberReorderableListState(
  listState: LazyListState,
  order: List<Long>,
  enabled: Boolean,
  onMove: (Long, Int) -> Unit,
  nestedItemSpacing: Dp? = null,
): ReorderableListState {
  val currentOnMove by rememberUpdatedState(onMove)
  val density = LocalDensity.current
  val spacing = nestedItemSpacing?.let { with(density) { it.roundToPx() } }
  val state = remember(listState, order, enabled, spacing) {
    ReorderableListState(listState, order, enabled, spacing) { id, offset -> currentOnMove(id, offset) }
  }
  val id = state.draggedId
  LaunchedEffect(state, id, density) {
    if (id == null) return@LaunchedEffect
    val edge = with(density) { 40.dp.toPx() }
    val maxSpeed = with(density) { 480.dp.toPx() }
    var previousFrame = withFrameNanos { it }
    while (state.draggedId == id) {
      val frame = withFrameNanos { it }
      val seconds = (frame - previousFrame) / 1_000_000_000f
      state.scrollAtEdge(edge, seconds * maxSpeed)
      previousFrame = frame
    }
  }
  return state
}

@Composable
internal fun ReorderableItem(
  state: ReorderableListState,
  id: Long,
  content: @Composable (dragging: Boolean, handle: @Composable (String) -> Unit) -> Unit,
) {
  var itemTop by remember { mutableFloatStateOf(0f) }
  val dragging = state.draggedId == id
  Box(
    Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f)
      .onGloballyPositioned {
        itemTop = it.positionInRoot().y
        state.updateItemCoordinates(id, it)
      },
  ) {
    Box(Modifier.graphicsLayer { translationY = state.translation(id, itemTop) }) {
      content(dragging) { description -> ReorderHandle(state, id, description) }
    }
  }
}

@Composable
private fun ReorderHandle(state: ReorderableListState, id: Long, description: String) {
  val pinnableContainer = LocalPinnableContainer.current
  var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
  val modifier = if (state.enabled) {
    Modifier.onGloballyPositioned { coordinates = it }
      .pointerInput(state, id, pinnableContainer) {
        var pin: PinnableContainer.PinnedHandle? = null
        fun releasePin() {
          pin?.release()
          pin = null
        }
        try {
          detectVerticalDragGestures(
            onDragStart = { touch ->
              val handle = coordinates?.takeIf { it.isAttached }
              if (handle != null && state.start(id, handle.localToRoot(touch).y)) {
                // Keep the handle's pointer input alive when its original slot scrolls away.
                pin = pinnableContainer?.pin()
              }
            },
            onDragEnd = {
              state.finish(id)
              releasePin()
            },
            onDragCancel = {
              state.cancel(id)
              releasePin()
            },
            onVerticalDrag = { _, amount -> state.dragBy(id, amount) },
          )
        } finally {
          state.cancel(id)
          releasePin()
        }
      }
  } else {
    Modifier
  }
  val moveUp = stringResource(R.string.move_up)
  val moveDown = stringResource(R.string.move_down)
  val actions = if (state.enabled && state.draggedId == null) {
    buildList {
      if (state.canMove(id, -1)) add(CustomAccessibilityAction(moveUp) { state.move(id, -1) })
      if (state.canMove(id, 1)) add(CustomAccessibilityAction(moveDown) { state.move(id, 1) })
    }
  } else {
    emptyList()
  }
  Box(
    modifier = Modifier.size(48.dp).then(modifier).semantics(mergeDescendants = true) {
      customActions = actions
    },
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      painterResource(R.drawable.ic_drag_handle),
      contentDescription = description.takeIf { state.enabled },
      tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (state.enabled) 1f else 0.38f),
    )
  }
}

internal class ReorderableListState(
  private val listState: LazyListState,
  private val order: List<Long>,
  enabled: Boolean,
  private val nestedItemSpacing: Int?,
  private val onMove: (Long, Int) -> Unit,
) {
  private val indices = order.withIndex().associate { (index, id) -> id to index }
  private val nestedItems = mutableMapOf<Long, LayoutCoordinates>()
  val enabled = enabled && order.size > 1
  private var drag by mutableStateOf<Drag?>(null)
  val draggedId by derivedStateOf { drag?.id }
  private var viewportTop by mutableFloatStateOf(0f)
  val viewportModifier = Modifier.onGloballyPositioned { viewportTop = it.positionInRoot().y }

  fun updateItemCoordinates(id: Long, coordinates: LayoutCoordinates) {
    if (nestedItemSpacing != null) nestedItems[id] = coordinates
  }

  private fun nestedBounds(id: Long, index: Int): ItemBounds? {
    val coordinates = nestedItems[id]?.takeIf { it.isAttached } ?: return null
    return ItemBounds(index, coordinates.positionInRoot().y - viewportTop, coordinates.size.height)
  }

  fun start(id: Long, fingerInRoot: Float): Boolean {
    if (!enabled || drag != null) return false
    val index = indices[id] ?: return false
    val bounds = if (nestedItemSpacing != null) {
      nestedBounds(id, index)
    } else {
      val layout = listState.layoutInfo
      val item = layout.visibleItemsInfo.firstOrNull { it.key == id } ?: return false
      ItemBounds(index, (item.offset - layout.viewportStartOffset).toFloat(), item.size)
    } ?: return false
    drag = Drag(
      id = id,
      index = index,
      target = index,
      top = bounds.top,
      size = bounds.size,
      finger = fingerInRoot - viewportTop,
    )
    return true
  }

  fun dragBy(id: Long, amount: Float) {
    val current = drag?.takeIf { it.id == id } ?: return
    val moved = current.copy(top = current.top + amount, finger = current.finger + amount)
    drag = moved.copy(target = targetIndex(moved))
  }

  fun finish(id: Long) {
    val current = drag?.takeIf { it.id == id } ?: return
    val offset = targetIndex(current) - current.index
    drag = null
    if (offset != 0) onMove(id, offset)
  }

  fun cancel(id: Long) {
    if (drag?.id == id) drag = null
  }

  fun canMove(id: Long, offset: Int): Boolean {
    val index = indices[id] ?: return false
    return enabled && drag == null && index + offset in 0 until indices.size
  }

  fun move(id: Long, offset: Int): Boolean {
    if (!canMove(id, offset)) return false
    onMove(id, offset)
    return true
  }

  fun translation(id: Long, itemTopInRoot: Float): Float {
    val current = drag ?: return 0f
    if (id == current.id) {
      val top = if (nestedItemSpacing == null) current.top else {
        val first = nestedBounds(order.first(), 0)?.top ?: current.top
        val last = nestedBounds(order.last(), order.lastIndex)?.bottom ?: (current.top + current.size)
        current.top.coerceIn(first, maxOf(first, last - current.size))
      }
      return viewportTop + top - itemTopInRoot
    }
    val index = indices[id] ?: return 0f
    val spacing = (current.size + (nestedItemSpacing ?: listState.layoutInfo.mainAxisItemSpacing)).toFloat()
    return when (index) {
      in (current.index + 1)..current.target -> -spacing
      in current.target until current.index -> spacing
      else -> 0f
    }
  }

  suspend fun scrollAtEdge(edge: Float, maxAmount: Float) {
    val current = drag ?: return
    val viewportSize = listState.layoutInfo.viewportSize.height
    val threshold = edge.coerceAtMost(viewportSize / 2f)
    if (threshold <= 0f) return
    val ratio = when {
      current.finger < threshold && listState.canScrollBackward -> (current.finger - threshold) / threshold
      current.finger > viewportSize - threshold && listState.canScrollForward ->
        (current.finger - viewportSize + threshold) / threshold
      else -> return
    }
    val amount = ratio.coerceIn(-1f, 1f) * maxAmount
    val scroll = if (nestedItemSpacing == null) amount else {
      val first = nestedBounds(order.first(), 0) ?: return
      val last = nestedBounds(order.last(), order.lastIndex) ?: return
      amount.coerceIn(minOf(0f, first.top), maxOf(0f, last.bottom - viewportSize))
    }
    if (scroll == 0f) return
    listState.scrollBy(scroll)
    val active = drag?.takeIf { it.id == current.id } ?: return
    drag = active.copy(target = targetIndex(active))
  }

  private fun targetIndex(current: Drag): Int {
    val positions = if (nestedItemSpacing != null) {
      order.mapIndexedNotNull { index, id -> nestedBounds(id, index) }
    } else {
      val layout = listState.layoutInfo
      layout.visibleItemsInfo.mapNotNull { item ->
        val id = item.key as? Long ?: return@mapNotNull null
        val index = indices[id] ?: return@mapNotNull null
        val top = (item.offset - layout.viewportStartOffset).toFloat()
        ItemBounds(index, top, item.size)
      }
    }
    return reorderTarget(current.index, current.target, current.top, current.size, positions)
  }

  private data class Drag(
    val id: Long,
    val index: Int,
    val target: Int,
    val top: Float,
    val size: Int,
    val finger: Float,
  )
}

private data class ItemBounds(val index: Int, val top: Float, val size: Int) {
  val center: Float get() = top + size / 2f
  val bottom: Float get() = top + size
}

private fun reorderTarget(index: Int, previous: Int, top: Float, size: Int, positions: List<ItemBounds>): Int {
  val first = positions.firstOrNull() ?: return previous
  val last = positions.last()
  val origin = positions.firstOrNull { it.index == index }
  return when {
    first.index > index || (origin != null && top > origin.top) ->
      positions.lastOrNull { it.index > index && top + size >= it.center }?.index ?: maxOf(index, first.index - 1)
    last.index < index || (origin != null && top < origin.top) ->
      positions.firstOrNull { it.index < index && top <= it.center }?.index ?: minOf(index, last.index + 1)
    else -> index
  }
}
