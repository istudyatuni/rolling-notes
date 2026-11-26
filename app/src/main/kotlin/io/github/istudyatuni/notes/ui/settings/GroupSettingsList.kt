package io.github.istudyatuni.notes.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.GroupWithNoteStatus
import io.github.istudyatuni.notes.ui.GroupIcon
import io.github.istudyatuni.notes.ui.ReorderableItem
import io.github.istudyatuni.notes.ui.displayName
import io.github.istudyatuni.notes.ui.rememberReorderableListState

@Composable
internal fun GroupSettingsList(
  groups: List<GroupWithNoteStatus>,
  enabled: Boolean,
  onEdit: (Long) -> Unit,
  onMove: (Long, Int) -> Unit,
  modifier: Modifier = Modifier,
  footer: @Composable (Boolean) -> Unit,
) {
  val lineHeight = MaterialTheme.typography.titleMedium.lineHeight
  val rowHeight = with(LocalDensity.current) { maxOf(56.dp, lineHeight.toDp() + 16.dp) }
  val listState = rememberLazyListState()
  val reorder = rememberReorderableListState(listState, groups.map { it.group.id }, enabled, onMove)
  val canEdit = enabled && reorder.draggedId == null

  LazyColumn(
    modifier = modifier.then(reorder.viewportModifier),
    state = listState,
    userScrollEnabled = reorder.draggedId == null,
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(groups, key = { it.group.id }) { entry ->
      val group = entry.group
      val name = group.displayName()
      ReorderableItem(reorder, group.id) { dragging, handle ->
        Card(
          modifier = Modifier.fillMaxWidth().height(rowHeight),
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
          elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 4.dp else 0.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().height(rowHeight).padding(end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            handle(stringResource(R.string.reorder_group, name))
            Icon(GroupIcon.forKey(group.iconKey).image, contentDescription = null)
            Text(
              name,
              modifier = Modifier.weight(1f),
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { onEdit(group.id) }, enabled = canEdit) {
              Icon(Icons.Filled.Edit, stringResource(R.string.edit_named_group, name))
            }
          }
        }
      }
    }
    item(key = "group-settings-footer") { footer(canEdit) }
  }
}
