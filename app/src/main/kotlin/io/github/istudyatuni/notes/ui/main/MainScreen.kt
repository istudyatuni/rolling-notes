package io.github.istudyatuni.notes.ui.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.ui.GroupIcon
import io.github.istudyatuni.notes.ui.ReorderableItem
import io.github.istudyatuni.notes.ui.displayName
import io.github.istudyatuni.notes.ui.rememberReorderableListState
import java.time.LocalDate

@Composable
fun MainScreen(viewModel: MainScreenViewModel, onOpenSettings: () -> Unit) {
  val openSettings by rememberUpdatedState(onOpenSettings)
  LaunchedEffect(viewModel) {
    viewModel.openSettingsEvents.collect { openSettings() }
  }

  val context = LocalContext.current
  LifecycleResumeEffect(context, viewModel) {
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        viewModel.refreshToday()
      }
    }
    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_DATE_CHANGED)
      addAction(Intent.ACTION_TIME_CHANGED)
      addAction(Intent.ACTION_TIMEZONE_CHANGED)
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    viewModel.refreshToday()
    onPauseOrDispose { context.unregisterReceiver(receiver) }
  }

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val editorState by viewModel.editorState.collectAsStateWithLifecycle()
  val reorderState by viewModel.reorderState.collectAsStateWithLifecycle()
  val exportState by viewModel.exportState.collectAsStateWithLifecycle()
  MainScreen(
    uiState = uiState,
    onSelectGroup = viewModel::selectGroup,
    onSelectDay = viewModel::selectDay,
    onShiftDay = viewModel::shiftDay,
    onShowToday = viewModel::showToday,
    editorState = editorState,
    onEditorAction = viewModel::onEditorAction,
    onOpenSettings = viewModel::openSettings,
    onOpenExport = viewModel::openExport,
    reorderState = reorderState,
    onToggleReordering = viewModel::toggleReordering,
    onMoveRootNote = viewModel::moveRootNote,
  )
  exportState?.let { DayExportDialog(it, viewModel::closeExport) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MainScreen(
  uiState: MainScreenUiState,
  onSelectGroup: (Long) -> Unit,
  onSelectDay: (LocalDate) -> Unit,
  onShiftDay: (Long) -> Unit,
  onShowToday: () -> Unit,
  editorState: NoteEditorState = NoteEditorState(),
  onEditorAction: (NoteEditorAction) -> Unit = {},
  onOpenSettings: () -> Unit = {},
  onOpenExport: () -> Unit = {},
  reorderState: NoteReorderState = NoteReorderState.Inactive,
  onToggleReordering: () -> Unit = {},
  onMoveRootNote: (Long, Int) -> Unit = { _, _ -> },
) {
  val hasDraft = editorState.draft != null
  val reordering = reorderState != NoteReorderState.Inactive
  val keyboard = LocalSoftwareKeyboardController.current
  BackHandler(enabled = hasDraft && editorState.dialog == null && !WindowInsets.isImeVisible) {
    onEditorAction(NoteEditorAction.Back)
  }
  BackHandler(enabled = reordering, onBack = onToggleReordering)
  LaunchedEffect(hasDraft) {
    if (!hasDraft) keyboard?.hide()
  }

  NoteEditorDialogs(editorState, onEditorAction)
  Scaffold(
    topBar = {
      Column {
        TopAppBar(
          title = {
            Text(stringResource(if (reordering) R.string.reorder_notes else R.string.notes_title))
          },
          actions = {
            if (reordering) {
              TextButton(onClick = onToggleReordering, enabled = reorderState != NoteReorderState.Moving) {
                Text(stringResource(R.string.finish_reordering))
              }
            } else {
              NotesMenu(
                onOpenSettings = onOpenSettings,
                onOpenExport = onOpenExport,
                onOpenReordering = onToggleReordering,
                canExport = uiState is MainScreenUiState.Content && !editorState.isWriting,
                canReorder = uiState is MainScreenUiState.Content && uiState.notes != null,
              )
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
          ),
        )
        if (reorderState == NoteReorderState.Failed) {
          Text(
            stringResource(R.string.note_reorder_error),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    bottomBar = {
      if (uiState is MainScreenUiState.Content) {
        GroupBar(uiState.groups, uiState.group.id, onSelectGroup)
      }
    },
    floatingActionButton = {
      if (uiState is MainScreenUiState.Content && !reordering) {
        FloatingActionButton(onClick = { onEditorAction(NoteEditorAction.Add) }) {
          Icon(Icons.Filled.Add, stringResource(R.string.add_note))
        }
      }
    },
  ) { innerPadding ->
    val content = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()
    when (uiState) {
      MainScreenUiState.Loading -> Box(content, contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
      is MainScreenUiState.Error -> Box(content.padding(16.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.notes_load_error), textAlign = TextAlign.Center)
      }
      is MainScreenUiState.Content -> key(uiState.group.id, uiState.day) {
        NotesList(
          uiState = uiState,
          editorState = editorState,
          onEditorAction = onEditorAction,
          modifier = content,
          reorderState = reorderState,
          onMoveRootNote = onMoveRootNote,
        ) {
          DayHeader(uiState, onSelectDay, onShiftDay, onShowToday)
        }
      }
    }
  }
}

@Composable
private fun NotesMenu(
  onOpenSettings: () -> Unit,
  onOpenExport: () -> Unit,
  onOpenReordering: () -> Unit,
  canExport: Boolean,
  canReorder: Boolean,
) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.export_day)) },
        enabled = canExport,
        onClick = {
          expanded = false
          onOpenExport()
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.reorder_notes)) },
        enabled = canReorder,
        onClick = {
          expanded = false
          onOpenReordering()
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.settings)) },
        onClick = {
          expanded = false
          onOpenSettings()
        },
      )
    }
  }
}

@Composable
private fun NotesList(
  uiState: MainScreenUiState.Content,
  editorState: NoteEditorState,
  onEditorAction: (NoteEditorAction) -> Unit,
  modifier: Modifier,
  reorderState: NoteReorderState,
  onMoveRootNote: (Long, Int) -> Unit,
  header: @Composable () -> Unit,
) {
  val notes = uiState.notes
  val entries = notes.orEmpty()
  val reordering = reorderState != NoteReorderState.Inactive
  val draft = editorState.draft?.takeIf { it.groupId == uiState.group.id && it.day.isEqual(uiState.day) }
  val rootIndex = draft?.rootId?.let { rootId ->
    notes?.indexOfFirst { entry ->
      entry.note.id == rootId &&
        (draft.noteId == null || draft.noteId == rootId || entry.children.any { it.id == draft.noteId })
    }
  }
  val showTopEditor = draft != null && (draft.rootId == null || rootIndex == -1)
  val editorIndex = if (showTopEditor) 1 else rootIndex?.plus(1)
  val listState = rememberLazyListState()
  val reorder = rememberReorderableListState(
    listState = listState,
    order = if (reordering) entries.map { it.note.id } else emptyList(),
    enabled = reordering && reorderState != NoteReorderState.Moving,
    onMove = onMoveRootNote,
  )
  LaunchedEffect(editorIndex, draft?.rootId, draft?.noteId, draft?.created) {
    if (editorIndex != null &&
      (showTopEditor || listState.layoutInfo.visibleItemsInfo.none { it.key == draft?.rootId })
    ) {
      listState.scrollToItem(editorIndex)
    }
  }
  val savedRootNoteId = editorState.savedRootNoteId
  val savedRootIndex = savedRootNoteId?.let { id -> entries.indexOfFirst { it.note.id == id } } ?: -1
  LaunchedEffect(savedRootNoteId, savedRootIndex) {
    if (savedRootNoteId != null && savedRootIndex >= 0) {
      // Room can publish the new card after the editor closes. Override the previous card's scroll anchor.
      listState.requestScrollToItem(savedRootIndex + 1)
      onEditorAction(NoteEditorAction.SavedNoteShown(savedRootNoteId))
    }
  }
  val editor: @Composable () -> Unit = {
    if (draft != null) {
      key(draft.noteId, draft.parentId, draft.created) {
        NoteEditor(draft, editorState, onEditorAction)
      }
    }
  }
  LazyColumn(
    modifier = if (reordering) modifier.then(reorder.viewportModifier) else modifier,
    state = listState,
    userScrollEnabled = reorder.draggedId == null,
    contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = if (reordering) 12.dp else 88.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item(key = "day-header") { header() }
    if (showTopEditor) {
      item(key = "note-editor") {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
          Column(Modifier.padding(16.dp)) { editor() }
        }
      }
    }
    if (notes == null) {
      item {
        Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      }
    } else if (notes.isEmpty() && !showTopEditor) {
      item {
        Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
          Text(
            text = stringResource(R.string.empty_notes, uiState.group.displayName()),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
        }
      }
    }
    items(entries, key = { it.note.id }) { entry ->
      val id = entry.note.id
      if (reordering) {
        ReorderableItem(reorder, id) { dragging, handle ->
          NoteCard(
            entry = entry,
            draft = null,
            onEditorAction = onEditorAction,
            editor = editor,
            dragging = dragging,
          ) {
            handle(stringResource(R.string.reorder_note))
          }
        }
      } else {
        NoteCard(entry, draft?.takeIf { it.rootId == id }, onEditorAction, editor)
      }
    }
  }
}

@Composable
private fun GroupBar(groups: List<Group>, selectedGroupId: Long, onSelectGroup: (Long) -> Unit) {
  NavigationBar {
    for (group in groups) {
      NavigationBarItem(
        selected = group.id == selectedGroupId,
        onClick = { onSelectGroup(group.id) },
        icon = {
          Icon(GroupIcon.forKey(group.iconKey).image, contentDescription = null)
        },
        label = {
          Text(group.displayName(), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        },
      )
    }
  }
}
