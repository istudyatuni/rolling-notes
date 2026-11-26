package io.github.istudyatuni.notes.ui.settings

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.GroupWithNoteStatus
import io.github.istudyatuni.notes.ui.GroupIcon
import io.github.istudyatuni.notes.ui.displayName
import kotlin.math.roundToInt

@Composable
internal fun GroupSettingsList(
  groups: List<GroupWithNoteStatus>,
  enabled: Boolean,
  onEdit: (Long) -> Unit,
  onMove: (Long, Int) -> Unit,
  modifier: Modifier = Modifier,
  footer: @Composable (Boolean) -> Unit,
) {
  val order = groups.map { it.group.id }
  val density = LocalDensity.current
  val lineHeight = MaterialTheme.typography.titleMedium.lineHeight
  val rowHeight = with(density) { maxOf(56.dp, lineHeight.toDp() + 16.dp) }
  val rowSpacing = 8.dp
  val contentPadding = 16.dp
  val stride = with(density) { (rowHeight.roundToPx() + rowSpacing.roundToPx()).toFloat() }
  val scroll = rememberScrollState()
  var drag by remember(order, stride, enabled) { mutableStateOf<GroupDrag?>(null) }
  val activeDrag = drag
  val canDrag = enabled && groups.size > 1

  LaunchedEffect(activeDrag?.index, stride) {
    val start = drag ?: return@LaunchedEffect
    val top = with(density) { contentPadding.roundToPx() }
    val center = top + start.index * stride + with(density) { rowHeight.toPx() / 2 } - start.startScroll
    val edge = with(density) { 40.dp.toPx() }
    val maxSpeed = with(density) { 480.dp.toPx() }
    var previousFrame = withFrameNanos { it }
    while (true) {
      val frame = withFrameNanos { it }
      val finger = center + (drag?.distance ?: break)
      val viewport = scroll.viewportSize
      val ratio = when {
        finger < edge && scroll.canScrollBackward -> (finger - edge) / edge
        finger > viewport - edge && scroll.canScrollForward -> (finger - viewport + edge) / edge
        else -> 0f
      }
      if (ratio != 0f) {
        val seconds = (frame - previousFrame) / 1_000_000_000f
        scroll.scrollBy(ratio.coerceIn(-1f, 1f) * maxSpeed * seconds)
      }
      previousFrame = frame
    }
  }

  val target = activeDrag?.targetIndex(scroll.value, stride, groups.lastIndex)
  Column(
    modifier = modifier.verticalScroll(scroll).padding(contentPadding),
    verticalArrangement = Arrangement.spacedBy(rowSpacing),
  ) {
    groups.forEachIndexed { index, entry ->
      val group = entry.group
      key(group.id) {
        val isDragged = activeDrag?.index == index
        val translation = when {
          activeDrag == null || target == null -> 0f
          isDragged -> activeDrag.offset(scroll.value).coerceIn(-index * stride, (groups.lastIndex - index) * stride)
          index in (activeDrag.index + 1)..target -> -stride
          index in target until activeDrag.index -> stride
          else -> 0f
        }
        val name = group.displayName()
        val moveUp = stringResource(R.string.move_up)
        val moveDown = stringResource(R.string.move_down)
        val reorder = stringResource(R.string.reorder_group, name)
        val actions = if (canDrag && activeDrag == null) {
          buildList {
            if (index > 0) {
              add(CustomAccessibilityAction(moveUp) {
                onMove(group.id, -1)
                true
              })
            }
            if (index < groups.lastIndex) {
              add(CustomAccessibilityAction(moveDown) {
                onMove(group.id, 1)
                true
              })
            }
          }
        } else {
          emptyList()
        }

        Card(
          modifier = Modifier.fillMaxWidth().height(rowHeight)
            .zIndex(if (isDragged) 1f else 0f).graphicsLayer { translationY = translation },
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          elevation = CardDefaults.cardElevation(defaultElevation = if (isDragged) 4.dp else 0.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().height(rowHeight).padding(end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val handle = if (canDrag && (activeDrag == null || isDragged)) {
              Modifier.pointerInput(order, stride, index) {
                detectVerticalDragGestures(
                  onDragStart = { if (drag == null) drag = GroupDrag(index, scroll.value) },
                  onDragCancel = { if (drag?.index == index) drag = null },
                  onDragEnd = {
                    val completed = drag?.takeIf { it.index == index } ?: return@detectVerticalDragGestures
                    val destination = completed.targetIndex(scroll.value, stride, groups.lastIndex)
                    drag = null
                    if (destination != index) onMove(group.id, destination - index)
                  },
                  onVerticalDrag = { _, amount ->
                    drag?.takeIf { it.index == index }?.let { drag = it.copy(distance = it.distance + amount) }
                  },
                )
              }
            } else {
              Modifier
            }
            Box(
              modifier = Modifier.size(48.dp).then(handle).semantics(mergeDescendants = true) {
                customActions = actions
              },
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                painterResource(R.drawable.ic_drag_handle),
                contentDescription = reorder.takeIf { canDrag },
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canDrag) 1f else 0.38f),
              )
            }
            Icon(GroupIcon.forKey(group.iconKey).image, contentDescription = null)
            Text(
              name,
              modifier = Modifier.weight(1f),
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { onEdit(group.id) }, enabled = enabled && activeDrag == null) {
              Icon(Icons.Filled.Edit, stringResource(R.string.edit_named_group, name))
            }
          }
        }
      }
    }
    footer(enabled && activeDrag == null)
  }
}

private data class GroupDrag(val index: Int, val startScroll: Int, val distance: Float = 0f) {
  fun offset(scroll: Int): Float = distance + (scroll - startScroll)

  fun targetIndex(scroll: Int, stride: Float, lastIndex: Int): Int =
    (index + (offset(scroll) / stride).roundToInt()).coerceIn(0, lastIndex)
}
