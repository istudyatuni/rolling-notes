package io.github.istudyatuni.notes.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.ui.DEFAULT_GROUP_ICON_KEY
import io.github.istudyatuni.notes.ui.GroupIcon
import io.github.istudyatuni.notes.ui.displayName
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupSettingsScreen(viewModel: GroupSettingsViewModel, onBack: () -> Unit) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val groups = state.groups
  val dialog = state.dialog
  val closeDialog = { viewModel.showDialog(null) }
  BackHandler(enabled = state.isWriting) {}

  if (dialog != null) {
    val groupId = when (dialog) {
      is GroupSettingsDialog.Edit -> dialog.groupId
      is GroupSettingsDialog.Delete -> dialog.groupId
    }
    val entry = groups?.firstOrNull { it.group.id == groupId }
    if (groupId == null || entry != null) {
      val deletionBlock = when {
        entry?.hasNotes == true -> R.string.group_has_notes
        groups?.size == 1 -> R.string.keep_one_group
        else -> null
      }
      GroupEditorDialog(
        group = entry?.group,
        state = state,
        deletionBlock = deletionBlock,
        onSave = viewModel::saveGroup,
        onDismiss = closeDialog,
        onRequestDelete = { group -> viewModel.showDialog(GroupSettingsDialog.Delete(group.id)) },
        onCancelDelete = { viewModel.showDialog(GroupSettingsDialog.Edit(groupId)) },
        onConfirmDelete = viewModel::deleteGroup,
      )
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.group_settings)) },
        navigationIcon = {
          IconButton(onClick = onBack, enabled = !state.isWriting) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      )
    },
  ) { padding ->
    val content = Modifier.fillMaxSize().padding(padding)
    when {
      state.loadFailed -> Box(content.padding(16.dp), contentAlignment = Alignment.Center) {
        GroupError(R.string.group_load_error)
      }
      groups == null -> Box(content, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
      else -> GroupSettingsList(
        groups = groups,
        enabled = !state.isWriting && dialog == null,
        onEdit = { viewModel.showDialog(GroupSettingsDialog.Edit(it)) },
        onMove = viewModel::moveGroup,
        modifier = content,
      ) { enabled ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
          Button(
            onClick = { viewModel.showDialog(GroupSettingsDialog.Edit()) },
            enabled = enabled,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.Add, contentDescription = null)
              Text(stringResource(R.string.create_group))
            }
          }
          if (dialog == null) state.error?.let { GroupError(it) }
        }
      }
    }
  }
}

@Composable
private fun GroupEditorDialog(
  group: Group?,
  state: GroupSettingsUiState,
  deletionBlock: Int?,
  onSave: (String?, String) -> Unit,
  onDismiss: () -> Unit,
  onRequestDelete: (Group) -> Unit,
  onCancelDelete: () -> Unit,
  onConfirmDelete: () -> Unit,
) {
  val initialName = group?.displayName().orEmpty()
  var name by rememberSaveable(group?.id) { mutableStateOf(initialName) }
  var nameEdited by rememberSaveable(group?.id) { mutableStateOf(false) }
  var iconKey by rememberSaveable(group?.id) { mutableStateOf(group?.iconKey ?: DEFAULT_GROUP_ICON_KEY) }
  var choosingIcon by rememberSaveable(group?.id) { mutableStateOf(false) }
  val visibleName = if (nameEdited) name else initialName

  if (group != null && state.dialog is GroupSettingsDialog.Delete) {
    AlertDialog(
      onDismissRequest = onCancelDelete,
      title = { Text(stringResource(R.string.delete_group_title, initialName)) },
      text = {
        val error = state.error
        if (error != null) GroupError(error) else deletionBlock?.let { GroupHint(it) }
      },
      confirmButton = {
        TextButton(
          onClick = onConfirmDelete,
          enabled = !state.isWriting && deletionBlock == null,
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
          Text(stringResource(R.string.delete_note))
        }
      },
      dismissButton = { CancelButton(onCancelDelete, enabled = !state.isWriting) },
    )
    return
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(if (group == null) R.string.add_group else R.string.edit_group)) },
    text = {
      val nameFocus = remember { FocusRequester() }
      val focusManager = LocalFocusManager.current
      if (group == null && !choosingIcon) {
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(windowInfo, nameFocus) {
          snapshotFlow { windowInfo.isWindowFocused }.first { it }
          nameFocus.requestFocus()
        }
      }
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Match the space OutlinedTextField reserves above its border for the floating label.
          val labelTopPadding = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
          FilledTonalIconButton(
            onClick = {
              focusManager.clearFocus()
              choosingIcon = true
            },
            modifier = Modifier.padding(top = labelTopPadding),
            enabled = !state.isWriting,
          ) {
            GroupIcon(iconKey, contentDescription = stringResource(R.string.choose_group_icon))
          }
          OutlinedTextField(
            value = visibleName,
            onValueChange = {
              name = it
              nameEdited = true
            },
            modifier = Modifier.weight(1f).focusRequester(nameFocus),
            enabled = !state.isWriting,
            label = { Text(stringResource(R.string.group_name)) },
            singleLine = true,
          )
        }
        if (group != null) deletionBlock?.let { GroupHint(it) }
        state.error?.let { GroupError(it) }
      }
    },
    confirmButton = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val buttonPadding = if (group == null) ButtonDefaults.TextButtonContentPadding else PaddingValues(horizontal = 4.dp)
        val buttonModifier = if (group == null) Modifier else Modifier.weight(1f)
        if (group != null) {
          TextButton(
            onClick = { onRequestDelete(group) },
            modifier = buttonModifier,
            enabled = !state.isWriting && deletionBlock == null,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            contentPadding = buttonPadding,
          ) {
            Text(stringResource(R.string.delete_note), textAlign = TextAlign.Center)
          }
        }
        CancelButton(onDismiss, enabled = !state.isWriting, modifier = buttonModifier, contentPadding = buttonPadding)
        TextButton(
          onClick = { onSave(if (nameEdited) name else group?.name, iconKey) },
          modifier = if (group == null) Modifier else Modifier.weight(1.2f),
          enabled = !state.isWriting && visibleName.isNotBlank(),
          contentPadding = buttonPadding,
        ) {
          Text(stringResource(R.string.save_note), textAlign = TextAlign.Center)
        }
      }
    },
  )

  if (choosingIcon) {
    GroupIconPickerDialog(
      selectedKey = iconKey,
      onSelect = { key ->
        iconKey = key
        choosingIcon = false
      },
      onDismiss = { choosingIcon = false },
    )
  }
}

@Composable
private fun CancelButton(
  onClick: () -> Unit,
  enabled: Boolean,
  modifier: Modifier = Modifier,
  contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
) {
  TextButton(onClick = onClick, enabled = enabled, modifier = modifier, contentPadding = contentPadding) {
    Text(stringResource(R.string.cancel), textAlign = TextAlign.Center)
  }
}

@Composable
private fun GroupHint(label: Int) {
  Text(
    stringResource(label),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodySmall,
  )
}

@Composable
private fun GroupError(label: Int) {
  Text(stringResource(label), color = MaterialTheme.colorScheme.error)
}
