package io.github.istudyatuni.notes.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.UpdateSettingsToolbar
import io.github.istudyatuni.notes.article.ArticleSettings
import io.github.istudyatuni.notes.data.ARTICLE_TAB_SIZES

@Composable
internal fun SettingsScreen(
  onBack: () -> Unit,
  onOpenGroups: () -> Unit,
  onOpenTags: () -> Unit,
  onOpenArticles: () -> Unit,
  onOpenBackup: () -> Unit,
  onOpenAppearance: (() -> Unit)?,
) {
  UpdateSettingsToolbar(R.string.settings, onBack)
  SettingsList {
    if (onOpenAppearance != null) {
      SettingsItem(
        title = R.string.appearance_settings,
        description = R.string.appearance_settings_description,
        icon = Icons.Filled.Palette,
        onClick = onOpenAppearance,
      )
    }
    SettingsItem(
      title = R.string.groups,
      description = R.string.groups_settings_description,
      icon = Icons.Filled.Group,
      onClick = onOpenGroups,
    )
    SettingsItem(
      title = R.string.tags,
      description = R.string.tags_settings_description,
      icon = Icons.Filled.Sell,
      onClick = onOpenTags,
    )
    SettingsItem(
      title = R.string.article_settings,
      description = R.string.article_settings_description,
      icon = Icons.Filled.Article,
      onClick = onOpenArticles,
    )
    SettingsItem(
      title = R.string.backup_settings,
      description = R.string.backup_settings_description,
      icon = Icons.Filled.Save,
      onClick = onOpenBackup,
    )
  }
}

@Composable
internal fun TagOptionsScreen(
  searchOnTagTap: Boolean,
  onSearchOnTagTapChange: (Boolean) -> Unit,
  onManageTags: () -> Unit,
  onBack: () -> Unit,
) {
  UpdateSettingsToolbar(R.string.tags, onBack)
  SettingsList {
    SettingsItem(
      title = R.string.search_on_tag_tap,
      icon = Icons.Filled.Search,
      checked = searchOnTagTap,
      onClick = { onSearchOnTagTapChange(!searchOnTagTap) },
    )
    SettingsItem(title = R.string.manage_tags, icon = Icons.Filled.Sell, onClick = onManageTags)
  }
}

@Composable
internal fun ArticleSettingsScreen(
  settings: ArticleSettings,
  onSettingsChange: (ArticleSettings) -> Unit,
  tabSize: Int,
  onTabSizeChange: (Int) -> Unit,
  onManageArticles: () -> Unit,
  onBack: () -> Unit,
) {
  UpdateSettingsToolbar(R.string.article_settings, onBack)
  var expanded by remember { mutableStateOf(false) }
  SettingsList {
    SettingsItem(
      title = R.string.article_tab_size,
      icon = Icons.Filled.Code,
      onClick = { expanded = true },
      trailingContent = {
        Box {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tabSize.toString(), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
          }
          DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (size in ARTICLE_TAB_SIZES) {
              DropdownMenuItem(
                text = { Text(size.toString()) },
                trailingIcon = if (size == tabSize) {
                  { Icon(Icons.Filled.Check, contentDescription = null) }
                } else null,
                modifier = Modifier.semantics { selected = size == tabSize },
                onClick = {
                  expanded = false
                  onTabSizeChange(size)
                },
              )
            }
          }
        }
      },
    )
    SettingsItem(title = R.string.manage_articles, icon = Icons.Filled.LibraryBooks, onClick = onManageArticles)
    ArticleOptions(settings, onSettingsChange)
  }
}

@Composable
internal fun AppearanceSettingsScreen(onBack: () -> Unit, onOpenLanguage: () -> Unit) {
  UpdateSettingsToolbar(R.string.appearance_settings, onBack)
  SettingsList {
    SettingsItem(
      title = R.string.app_language,
      icon = Icons.Filled.Translate,
      onClick = onOpenLanguage,
    )
  }
}

@Composable
private fun SettingsList(content: @Composable () -> Unit) {
  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    content()
  }
}

@Composable
private fun SettingsItem(
  @StringRes title: Int,
  @StringRes description: Int? = null,
  icon: ImageVector,
  checked: Boolean? = null,
  trailingContent: @Composable (() -> Unit)? = null,
  onClick: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val action = if (checked == null) {
    Modifier.clickable(role = Role.Button, onClick = onClick)
  } else {
    Modifier.toggleable(checked, role = Role.Switch) { onClick() }
  }
  Row(
    modifier = Modifier.fillMaxWidth()
      .heightIn(min = 88.dp)
      .clip(MaterialTheme.shapes.medium)
      .background(colors.surfaceContainerHigh)
      .then(action)
      .padding(horizontal = 16.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant)
    Column(Modifier.weight(1f)) {
      Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
      if (description != null) {
        Text(stringResource(description), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
      }
    }
    if (checked != null) Switch(checked = checked, onCheckedChange = null) else trailingContent?.invoke()
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsTopBar(@StringRes title: Int, onBack: () -> Unit, backEnabled: Boolean = true) {
  TopAppBar(
    title = { Text(stringResource(title)) },
    navigationIcon = {
      IconButton(onClick = onBack, enabled = backEnabled) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
      }
    },
    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
  )
}
