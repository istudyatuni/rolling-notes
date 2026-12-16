package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.ui.GroupIcon
import io.github.istudyatuni.notes.ui.displayName

private const val MAX_GROUP_TABS = 4

@Composable
internal fun GroupBar(groups: List<Group>, selectedGroupId: Long, onSelectGroup: (Long) -> Unit) {
  val hasOverflow = groups.size > MAX_GROUP_TABS
  val visibleGroups = if (hasOverflow) groups.take(MAX_GROUP_TABS - 1) else groups

  NavigationBar {
    for (group in visibleGroups) {
      NavigationBarItem(
        selected = group.id == selectedGroupId,
        onClick = { onSelectGroup(group.id) },
        icon = { GroupIcon(group.iconKey) },
        label = { GroupTabLabel(group.displayName()) },
      )
    }
    if (hasOverflow) {
      MoreGroupsItem(groups.drop(visibleGroups.size), selectedGroupId, onSelectGroup)
    }
  }
}

@Composable
private fun RowScope.MoreGroupsItem(groups: List<Group>, selectedGroupId: Long, onSelectGroup: (Long) -> Unit) {
  var expanded by remember { mutableStateOf(false) }
  val focus = LocalFocusManager.current
  val selectedGroup = groups.firstOrNull { it.id == selectedGroupId }

  NavigationBarItem(
    selected = selectedGroup != null,
    onClick = {
      // Otherwise the focused search field can reopen the keyboard when the popup closes.
      focus.clearFocus()
      expanded = true
    },
    label = { GroupTabLabel(selectedGroup?.displayName() ?: stringResource(R.string.more_groups)) },
    icon = {
      Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (selectedGroup != null) {
            GroupIcon(selectedGroup.iconKey)
          }
          Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          for (group in groups) {
            val isSelected = group.id == selectedGroupId
            DropdownMenuItem(
              text = { Text(group.displayName(), maxLines = 2, overflow = TextOverflow.Ellipsis) },
              leadingIcon = { GroupIcon(group.iconKey) },
              trailingIcon = if (isSelected) {
                { Icon(Icons.Filled.Check, contentDescription = null) }
              } else null,
              modifier = Modifier.semantics { selected = isSelected },
              onClick = {
                expanded = false
                onSelectGroup(group.id)
              },
            )
          }
        }
      }
    },
  )
}

@Composable
private fun GroupTabLabel(name: String) {
  Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
}
