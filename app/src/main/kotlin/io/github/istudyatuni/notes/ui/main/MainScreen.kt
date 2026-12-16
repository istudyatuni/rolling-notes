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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.voice.RecordingState
import io.github.istudyatuni.notes.voice.RecordingController
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteSearch
import io.github.istudyatuni.notes.data.SearchOption
import io.github.istudyatuni.notes.data.TagFilter
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.ui.ReorderableItem
import io.github.istudyatuni.notes.ui.displayName
import io.github.istudyatuni.notes.ui.rememberReorderableListState
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun MainScreen(viewModel: MainScreenViewModel, onOpenSettings: () -> Unit, onCreateWidget: (Group) -> Unit) {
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
  val selectionState by viewModel.selectionState.collectAsStateWithLifecycle()
  val tagPicker by viewModel.tagPicker.collectAsStateWithLifecycle()
  val transferState by viewModel.transferState.collectAsStateWithLifecycle()
  val parentMove by viewModel.parentMove.collectAsStateWithLifecycle()
  val exportState by viewModel.exportState.collectAsStateWithLifecycle()
  val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
  val searchTags by viewModel.searchTags.collectAsStateWithLifecycle()
  val searchOnTagTap by viewModel.searchOnTagTap.collectAsStateWithLifecycle()
  val privateMode by viewModel.privateMode.collectAsStateWithLifecycle()
  val unlinked by viewModel.unlinkedArticles.collectAsStateWithLifecycle()
  unlinked.firstOrNull()?.let { article ->
    DeleteArticleDialog(article, unlinked = true, dismiss = viewModel::dismissUnlinkedArticle)
  }
  val snackbarHost = remember { SnackbarHostState() }
  val undoSnackbar by viewModel.undoSnackbar.collectAsStateWithLifecycle()
  val app = context.applicationContext as NotesApplication
  val reports by app.articles.reports.collectAsStateWithLifecycle()
  reports.firstOrNull()?.let { report ->
    ArticleDownloadFeedback(report, snackbarHost, undoPending = undoSnackbar != null) {
      app.articles.dismissReport(report)
    }
  }
  LaunchedEffect(undoSnackbar) {
    val snackbar = undoSnackbar ?: return@LaunchedEffect
    val result = snackbarHost.showSnackbar(
      message = context.getString(snackbar.message),
      actionLabel = context.getString(snackbar.actionLabel),
      withDismissAction = true,
      duration = SnackbarDuration.Indefinite,
    )
    viewModel.finishUndoSnackbar(snackbar, undo = result == SnackbarResult.ActionPerformed)
  }
  MainScreen(
    recording = app.recording,
    snackbarHost = {
      SnackbarHost(
        hostState = snackbarHost,
        modifier = Modifier.windowInsetsPadding(ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal)),
      ) { data ->
        SwipeToDismissBox(
          state = rememberSwipeToDismissBoxState(),
          backgroundContent = {},
          onDismiss = { data.dismiss() },
        ) {
          Snackbar(snackbarData = data)
        }
      }
    },
    uiState = uiState,
    onSelectGroup = viewModel::selectGroup,
    onSelectDay = viewModel::selectDay,
    onDateLink = viewModel::openDateLink,
    onShiftDay = viewModel::shiftDay,
    onShowToday = viewModel::showToday,
    onShowAllDays = viewModel::showAllDays,
    editorState = editorState,
    onEditorAction = viewModel::onEditorAction,
    onOpenSettings = viewModel::openSettings,
    onCreateWidget = onCreateWidget,
    onOpenExport = viewModel::openExport,
    reorderState = reorderState,
    onStartReordering = { viewModel.startReordering() },
    onStartSubnoteReordering = viewModel::startReordering,
    onRequestTransfer = viewModel::requestTransfer,
    parentMove = parentMove,
    onParentMove = viewModel::onParentMove,
    onFinishReordering = viewModel::finishReordering,
    onMoveNote = viewModel::moveNote,
    selectionState = selectionState,
    onSelectionAction = viewModel::onSelectionAction,
    searchQuery = searchQuery,
    searchTags = searchTags,
    searchOnTagTap = searchOnTagTap,
    onTagTap = viewModel::onTagTap,
    onSearchFilterChange = viewModel::updateSearchFilter,
    onToggleSearchOption = viewModel::toggleSearchOption,
    onOpenSearch = viewModel::openSearch,
    onSearchQueryChange = viewModel::updateSearchQuery,
    onCloseSearch = viewModel::closeSearch,
    privateMode = privateMode,
    onPrivateModeChange = viewModel::setPrivateMode,
    observeNoteDays = viewModel::observeNoteDays,
  )
  tagPicker?.let { state ->
    TagPickerSheet(state, onSave = viewModel::saveTags, onDismiss = viewModel::dismissTagPicker)
  }
  transferState?.let { state ->
    val content = uiState as? MainScreenUiState.Content ?: return@let
    if (state.sources.isEmpty()) {
      SelectParentForTransferDialog(onDismiss = viewModel::dismissTransfer)
      return@let
    }
    when (state.kind) {
      NoteTransferKind.Group -> NoteTransferDialog(
        state = state,
        groups = content.groups.filter { it.id != state.sourceGroupId },
        onConfirm = { viewModel.confirmTransfer(it) },
        onDismiss = viewModel::dismissTransfer,
      )
      NoteTransferKind.Date -> {
        val noteDays by remember(viewModel, state.sourceGroupId) { viewModel.observeNoteDays(state.sourceGroupId) }
          .collectAsStateWithLifecycle(initialValue = emptySet())
        NotesCalendarDialog(
          day = state.sources.first().day,
          today = content.today,
          noteDays = noteDays,
          onDismiss = viewModel::dismissTransfer,
          onSelectDay = { viewModel.confirmTransfer(state.sourceGroupId, it) },
          confirmLabel = { state.confirmLabel(it) },
          canConfirmDay = { day -> state.sources.any { it.day != day } },
          busy = state.isMoving,
          errorMessage = if (state.failed) stringResource(R.string.note_transfer_error) else null,
          message = if (state.hasUnselectedParents) stringResource(R.string.transfer_unselected_parents) else null,
        )
      }
    }
  }
  exportState?.let { state ->
    val options by viewModel.markdownExportOptions.collectAsStateWithLifecycle()
    DayExportDialog(state, options, privateMode, viewModel::updateMarkdownExportOptions, viewModel::closeExport)
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MainScreen(
  uiState: MainScreenUiState,
  onSelectGroup: (Long) -> Unit,
  onSelectDay: (LocalDate) -> Unit,
  onShiftDay: (Long) -> Unit,
  onShowToday: () -> Unit,
  onDateLink: (LocalDate) -> Unit = onSelectDay,
  onShowAllDays: () -> Unit = {},
  editorState: NoteEditorState = NoteEditorState(),
  onEditorAction: (NoteEditorAction) -> Unit = {},
  onOpenSettings: () -> Unit = {},
  onCreateWidget: (Group) -> Unit = {},
  onOpenExport: () -> Unit = {},
  reorderState: NoteReorderState? = null,
  onStartReordering: () -> Unit = {},
  onStartSubnoteReordering: (Long) -> Unit = {},
  onRequestTransfer: (Long, NoteTransferKind) -> Unit = { _, _ -> },
  parentMove: ParentMoveState? = null,
  onParentMove: (ParentMoveAction) -> Unit = {},
  onFinishReordering: () -> Unit = {},
  onMoveNote: (Long, Int) -> Unit = { _, _ -> },
  selectionState: NoteSelectionState? = null,
  onSelectionAction: (NoteSelectionAction) -> Unit = {},
  searchQuery: NoteSearch? = null,
  searchTags: SearchTags = SearchTags(),
  searchOnTagTap: Boolean = true,
  onTagTap: ((Long) -> Unit)? = null,
  onSearchFilterChange: (TagFilter) -> Unit = {},
  onToggleSearchOption: (SearchOption) -> Unit = {},
  onOpenSearch: () -> Unit = {},
  onSearchQueryChange: (String) -> Unit = {},
  onCloseSearch: () -> Unit = {},
  privateMode: Boolean = false,
  onPrivateModeChange: (Boolean) -> Unit = {},
  observeNoteDays: (Long) -> Flow<Set<LocalDate>> = { emptyFlow() },
  recording: RecordingController? = null,
  snackbarHost: @Composable () -> Unit = {},
) {
  val hasDraft = editorState.draft != null
  var editorPicker by rememberSaveable(hasDraft) { mutableStateOf<EditorPicker?>(null) }
  val editingText = hasDraft && editorState.dialog == null && editorPicker == null
  val showEditorBar = editingText && WindowInsets.isImeVisible
  val rootReorder = reorderState?.takeIf { it.parentId == null }
  val selecting = selectionState != null
  val choosingParent = parentMove != null
  val searching = searchQuery != null
  val canAdd = !selecting && !choosingParent && !searching && rootReorder == null
  val canTransfer = !editorState.isWriting && reorderState?.status != NoteReorderStatus.Moving
  val contentState = uiState as? MainScreenUiState.Content
  val daySelected = contentState?.day != null
  val notes = contentState?.notes
  val browsing = !searching && contentState?.searchQuery?.active != true
  val noteIds = remember(notes, selecting) { if (selecting) notes.orEmpty().noteIds() else emptySet() }
  val keyboard = LocalSoftwareKeyboardController.current
  val focus = LocalFocusManager.current
  var filtering by rememberSaveable(searching) { mutableStateOf(false) }
  var showSearchOptions by rememberSaveable(searching) { mutableStateOf(false) }
  if (searchQuery != null && filtering) {
    TagSearchSheet(
      initial = searchQuery.filter,
      catalog = searchTags,
      onApply = {
        filtering = false
        onSearchFilterChange(it)
      },
      onDismiss = { filtering = false },
    )
  }
  BackHandler(enabled = searching && !WindowInsets.isImeVisible, onBack = onCloseSearch)
  BackHandler(enabled = editingText && !WindowInsets.isImeVisible) {
    onEditorAction(NoteEditorAction.Back)
  }
  BackHandler(enabled = reorderState != null, onBack = onFinishReordering)
  BackHandler(enabled = selecting) { onSelectionAction(NoteSelectionAction.Cancel) }
  val cancelParentMove = { onParentMove(ParentMoveAction.Cancel) }
  BackHandler(enabled = choosingParent, onBack = cancelParentMove)
  if (parentMove?.targetId != null) {
    val target = notes?.firstOrNull { it.note.id == parentMove.targetId }
    ParentMoveDialog(parentMove, if (privateMode) null else target?.summary(target.note), onParentMove)
  }
  LaunchedEffect(hasDraft, searching) {
    if (!hasDraft && !searching) keyboard?.hide()
  }

  val recordingState = recording?.state?.collectAsStateWithLifecycle()?.value
  val recordingIdle = recordingState == null || recordingState == RecordingState.Idle
  val requestRecording = if (recording != null && uiState is MainScreenUiState.Content) {
    recordAction(recording, uiState)
  } else null
  val record = requestRecording.takeIf {
    recordingIdle && !hasDraft && canAdd && reorderState == null
  }
  if (recording != null && recordingState != null) RecordingDialogs(recordingState, recording)

  NoteEditorDialogs(editorState, onEditorAction)
  if (selectionState?.status == NoteSelectionStatus.ConfirmingDelete) {
    DeleteSelectedNotesDialog(
      includesChildren = notes.orEmpty().any { it.note.id in selectionState.ids && it.children.isNotEmpty() },
      onAction = onSelectionAction,
    )
  }
  Scaffold(
    topBar = {
      Column {
        TopAppBar(
          title = {
            if (choosingParent) {
              Text(stringResource(R.string.choose_parent_note))
            } else if (searchQuery != null) {
              NotesSearchField(searchQuery, onSearchQueryChange)
            } else if (!selecting) {
              val title = if (rootReorder != null) {
                stringResource(R.string.reorder_notes)
              } else {
                stringResource(R.string.notes_title_format, stringResource(R.string.notes_title))
              }
              Text(title)
            }
          },
          navigationIcon = {
            if (choosingParent) {
              IconButton(onClick = cancelParentMove) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cancel))
              }
            } else if (searching) {
              IconButton(onClick = onCloseSearch) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_note_search))
              }
            } else if (selectionState != null) {
              IconButton(
                onClick = { onSelectionAction(NoteSelectionAction.Cancel) },
                enabled = !selectionState.isDeleting,
              ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cancel_note_selection))
              }
            }
          },
          actions = {
            when {
              choosingParent -> Unit
              searchQuery != null -> {
                if (searchQuery.text.isNotEmpty()) {
                  IconButton(onClick = { onSearchQueryChange("") }) {
                    Icon(Icons.Filled.Clear, stringResource(R.string.clear_note_search))
                  }
                }
                IconToggleButton(checked = showSearchOptions, onCheckedChange = { showSearchOptions = it }) {
                  val count = SearchOption.entries.count(searchQuery::isSelected)
                  BadgedBox(badge = {
                    if (count > 0) Badge { Text(count.toString()) }
                  }) {
                    Icon(Icons.Filled.Tune, stringResource(R.string.search_options))
                  }
                }
                IconButton(onClick = {
                  focus.clearFocus()
                  filtering = true
                }) {
                  Icon(Icons.Filled.Sell, stringResource(R.string.filter_by_tags))
                }
              }
              selectionState != null -> NoteSelectionActions(
                selectionState,
                noteIds,
                canTransferGroup = (uiState as? MainScreenUiState.Content)?.groups.orEmpty().size > 1,
                onAction = onSelectionAction,
              )
              rootReorder != null -> {
                TextButton(onClick = onFinishReordering, enabled = rootReorder.status != NoteReorderStatus.Moving) {
                  Text(stringResource(R.string.finish_reordering))
                }
              }
              else -> {
                IconToggleButton(checked = privateMode, onCheckedChange = onPrivateModeChange) {
                  Icon(
                    if (privateMode) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    stringResource(R.string.private_mode),
                  )
                }
                IconButton(onClick = onOpenSearch, enabled = uiState is MainScreenUiState.Content && !editorState.isWriting) {
                  Icon(Icons.Filled.Search, stringResource(R.string.search_notes))
                }
                NotesMenu(
                  onOpenSettings = onOpenSettings,
                  onCreateWidget = if (uiState is MainScreenUiState.Content) {
                    { onCreateWidget(uiState.group) }
                  } else null,
                  onOpenExport = onOpenExport,
                  onOpenReordering = onStartReordering,
                  onStartSelection = { onSelectionAction(NoteSelectionAction.Start) },
                  onShowAllDays = onShowAllDays,
                  dayActionsEnabled = daySelected && !editorState.isWriting,
                  canReorder = browsing && notes != null && daySelected,
                  canSelect = browsing && !notes.isNullOrEmpty() && !editorState.isWriting,
                )
              }
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
          ),
        )
        if (searchQuery != null) {
          if (showSearchOptions) SearchOptions(searchQuery, onToggleSearchOption)
          ActiveTagFilters(searchQuery.filter, searchTags, onSearchFilterChange)
        }
        val error = when {
          editorState.error == NoteEditorError.Promote -> R.string.promote_subnote_error
          editorState.error == NoteEditorError.UndoPromotion -> R.string.undo_promotion_error
          editorState.error == NoteEditorError.UndoAudio -> R.string.undo_audio_error
          editorState.error == NoteEditorError.Delete && editorState.draft == null -> R.string.note_delete_error
          selectionState?.status == NoteSelectionStatus.DeleteFailed -> R.string.note_delete_error
          rootReorder?.status == NoteReorderStatus.Failed -> R.string.note_reorder_error
          else -> null
        }
        if (error != null) {
          Text(
            stringResource(error),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
    bottomBar = {
      if (uiState is MainScreenUiState.Content) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          snackbarHost()
          if (showEditorBar) {
            NoteEditorActionBar(
              editorState, onEditorAction,
              onPick = { editorPicker = it },
              modifier = Modifier.imePadding(),
            )
          } else {
            GroupBar(uiState.groups, uiState.group.id, onSelectGroup)
          }
        }
      }
    },
    floatingActionButton = {
      if (recordingState is RecordingState.Live) {
        LiveControls(recordingState, recording)
      } else if (uiState is MainScreenUiState.Content && !showEditorBar && canAdd && recordingIdle) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (record != null) FloatingActionButton(onClick = { record(null) }) {
            Icon(Icons.Filled.Mic, stringResource(R.string.voice_add))
          }
          FloatingActionButton(onClick = { onEditorAction(NoteEditorAction.Add) }) {
            Icon(Icons.Filled.Add, stringResource(R.string.add_note))
          }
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
        val displayed = remember(uiState, parentMove?.id, parentMove?.previousParentId) {
          if (parentMove == null) uiState else uiState.copy(
            notes = uiState.notes?.mapNotNull { entry ->
              if (parentMove.canSelect(entry.note.id)) entry.copy(children = emptyList()) else null
            },
          )
        }
        NotesList(
          uiState = displayed,
          record = record,
          recording = when (recordingState) {
            is RecordingState.Live -> recordingState
            is RecordingState.Saving -> recordingState.recording
            else -> null
          },
          editorState = editorState,
          onEditorAction = onEditorAction,
          editorPicker = editorPicker,
          onDismissPicker = { editorPicker = null },
          modifier = content,
          reorderState = reorderState,
          onStartSubnoteReordering = onStartSubnoteReordering.takeIf { browsing && !editorState.isWriting },
          onRequestTransfer = onRequestTransfer.takeIf { canTransfer },
          onMoveUnder = if (recordingIdle && canTransfer) { id -> onParentMove(ParentMoveAction.Start(id)) } else null,
          onPickParent = if (choosingParent) { id -> onParentMove(ParentMoveAction.Select(id)) } else null,
          onFinishReordering = onFinishReordering,
          onMoveNote = onMoveNote,
          selectionState = selectionState,
          onToggleSelection = { onSelectionAction(NoteSelectionAction.Toggle(it)) },
          privateMode = privateMode,
          onDateLink = onDateLink,
          onTagTap = if (searching || searchOnTagTap) onTagTap else null,
        ) {
          DayHeader(displayed, onSelectDay, onShiftDay, onShowToday, onShowAllDays, observeNoteDays, choosingParent)
        }
      }
    }
  }
}

@Composable
private fun NotesSearchField(query: NoteSearch, onQueryChange: (String) -> Unit) {
  val focusRequester = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  LaunchedEffect(focusRequester) {
    if (query.filter == TagFilter.None) {
      focusRequester.requestFocus()
      keyboard?.show()
    } else {
      keyboard?.hide()
    }
  }
  TextField(
    value = query.text,
    onValueChange = onQueryChange,
    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
    placeholder = { Text(stringResource(R.string.search_notes)) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
    colors = TextFieldDefaults.colors(
      focusedContainerColor = Color.Transparent,
      unfocusedContainerColor = Color.Transparent,
      focusedIndicatorColor = Color.Transparent,
      unfocusedIndicatorColor = Color.Transparent,
    ),
  )
}

@Composable
private fun NotesMenu(
  onOpenSettings: () -> Unit,
  onCreateWidget: (() -> Unit)?,
  onOpenExport: () -> Unit,
  onOpenReordering: () -> Unit,
  onStartSelection: () -> Unit,
  onShowAllDays: () -> Unit,
  dayActionsEnabled: Boolean,
  canReorder: Boolean,
  canSelect: Boolean,
) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.notes_all_days)) },
        enabled = dayActionsEnabled,
        onClick = {
          expanded = false
          onShowAllDays()
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.export_day)) },
        enabled = dayActionsEnabled,
        onClick = {
          expanded = false
          onOpenExport()
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.select_notes)) },
        enabled = canSelect,
        onClick = {
          expanded = false
          onStartSelection()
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
        text = { Text(stringResource(R.string.create_group_widget)) },
        enabled = onCreateWidget != null,
        onClick = {
          expanded = false
          onCreateWidget?.invoke()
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
  record: ((Note?) -> Unit)?,
  recording: RecordingState.Live?,
  uiState: MainScreenUiState.Content,
  editorState: NoteEditorState,
  onEditorAction: (NoteEditorAction) -> Unit,
  editorPicker: EditorPicker?,
  onDismissPicker: () -> Unit,
  modifier: Modifier,
  reorderState: NoteReorderState?,
  onStartSubnoteReordering: ((Long) -> Unit)?,
  onRequestTransfer: ((Long, NoteTransferKind) -> Unit)?,
  onMoveUnder: ((Long) -> Unit)?,
  onPickParent: ((Long) -> Unit)?,
  onFinishReordering: () -> Unit,
  onMoveNote: (Long, Int) -> Unit,
  selectionState: NoteSelectionState?,
  onToggleSelection: (Long) -> Unit,
  privateMode: Boolean,
  onDateLink: (LocalDate) -> Unit,
  onTagTap: ((Long) -> Unit)?,
  header: @Composable () -> Unit,
) {
  val notes = uiState.notes
  val entries = notes.orEmpty()
  val dayFormatter = rememberDayFormatter()
  var revealedNoteIds by remember(privateMode) { mutableStateOf(emptySet<Long>()) }
  if (privateMode) {
    LifecycleResumeEffect(Unit) {
      onPauseOrDispose { revealedNoteIds = emptySet() }
    }
  }
  val toggleNoteVisibility: ((Long) -> Unit)? = if (privateMode) {
    { id -> revealedNoteIds = if (id in revealedNoteIds) revealedNoteIds - id else revealedNoteIds + id }
  } else {
    null
  }
  val reordering = reorderState != null
  val reorderParentId = reorderState?.parentId
  val reorderingRoots = reordering && reorderParentId == null
  val published = remember(entries, recording?.draft?.uuid) {
    recording != null && entries.any { entry -> entry.audio.values.any { it.uuid == recording.draft.uuid } }
  }
  val preview = recording?.takeIf {
    notes != null && uiState.searchQuery == null && selectionState == null && !reorderingRoots && !published
  }
  val recordingDay = preview?.draft?.takeIf {
    it.parentId == null && it.groupId == uiState.group.id && (uiState.day == null || uiState.day == it.day)
  }?.day
  // The pending root takes the first slot of its day, including in the all-days list.
  val rows = remember(entries, recordingDay) {
    if (recordingDay == null) entries else buildList<NoteWithChildren?> {
      addAll(entries)
      val index = entries.indexOfFirst { it.note.day?.isAfter(recordingDay) != true }
      add(if (index < 0) size else index, null)
    }
  }
  val reorderNotes = when {
    reorderParentId != null -> entries.firstOrNull { it.note.id == reorderParentId }?.children.orEmpty()
    reorderingRoots -> entries.map { it.note }
    else -> emptyList()
  }
  val draft = editorState.draft?.takeIf {
    selectionState == null && it.groupId == uiState.group.id && (uiState.day == null || it.day == uiState.day)
  }
  val rootIndex = draft?.rootId?.let { rootId ->
    if (notes == null) null else rows.indexOfFirst { entry ->
      entry?.note?.id == rootId &&
        (draft.noteId == null || draft.noteId == rootId || entry.children.any { it.id == draft.noteId })
    }
  }
  val showTopEditor = draft != null && (draft.rootId == null || rootIndex == -1)
  val editorIndex = if (showTopEditor) 1 else rootIndex?.plus(1)
  val listState = rememberLazyListState()
  LaunchedEffect(preview?.draft?.uuid) {
    if (preview == null) return@LaunchedEffect
    val parentId = preview.draft.parentId
    if (recordingDay != null) {
      val index = rows.indexOf(null)
      listState.scrollToItem(if (index == 0) 0 else index + 1)
    } else if (parentId != null && listState.layoutInfo.visibleItemsInfo.none { it.key == parentId }) {
      val index = entries.indexOfFirst { it.note.id == parentId }
      if (index >= 0) listState.scrollToItem(index + 1)
    }
  }
  val reorder = rememberReorderableListState(
    listState = listState,
    order = reorderNotes.map(Note::id),
    enabled = reordering && reorderState.status != NoteReorderStatus.Moving,
    onMove = onMoveNote,
    nestedItemSpacing = subnoteSpacing.takeIf { reorderParentId != null },
  )
  LaunchedEffect(editorIndex, draft?.rootId, draft?.noteId, draft?.created) {
    if (editorIndex != null &&
      (showTopEditor || listState.layoutInfo.visibleItemsInfo.none { it.key == draft?.rootId })
    ) {
      listState.scrollToItem(editorIndex)
    }
  }
  val savedRootNoteId = editorState.savedRootNoteId
  val savedRootIndex = savedRootNoteId?.let { id -> rows.indexOfFirst { it?.note?.id == id } } ?: -1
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
        NoteEditor(draft, editorState, onEditorAction, uiState.today, editorPicker, onDismissPicker)
      }
    }
  }
  LazyColumn(
    modifier = if (reordering) modifier.then(reorder.viewportModifier) else modifier,
    state = listState,
    userScrollEnabled = reorder.draggedId == null,
    contentPadding = PaddingValues(
      start = 16.dp,
      top = 12.dp,
      end = 16.dp,
      bottom = if (reorderingRoots || selectionState != null || onPickParent != null || uiState.searchQuery != null) {
        12.dp
      } else {
        88.dp
      },
    ),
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
    if (uiState.searchFailed) {
      item {
        Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
          Text(stringResource(R.string.note_search_error), textAlign = TextAlign.Center)
        }
      }
    } else if (notes == null) {
      item {
        Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      }
    } else if (rows.isEmpty() && !showTopEditor) {
      item {
        Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
          Text(
            text = if (onPickParent != null) {
              stringResource(R.string.no_parent_notes)
            } else if (uiState.searchQuery?.active != true) {
              val message = if (uiState.day == null) R.string.empty_group else R.string.empty_notes
              stringResource(message, uiState.group.displayName())
            } else {
              stringResource(R.string.no_matching_notes)
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
        }
      }
    }
    if (reorderingRoots) {
      items(reorderNotes, key = Note::id) { note ->
        val id = note.id
        ReorderableItem(reorder, id) { dragging, handle ->
          ReorderNoteCard(
            text = entries.first { it.note.id == id }.summary(note),
            dragging = dragging,
            textHidden = privateMode && id !in revealedNoteIds,
            onToggleVisibility = toggleNoteVisibility?.let { toggle -> { toggle(id) } },
          ) {
            handle(stringResource(R.string.reorder_note))
          }
        }
      }
    } else {
      itemsIndexed(rows, key = { _, entry -> entry?.note?.id ?: "recording" }) { index, entry ->
        val day = entry?.note?.day ?: recordingDay
        val previousDay = if (index == 0) null else rows[index - 1]?.note?.day ?: recordingDay
        if (uiState.day == null && day != null && previousDay != day) {
          Text(
            day.format(dayFormatter),
            modifier = Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
          )
        }
        if (entry == null) {
          RecordingCard(requireNotNull(preview))
          return@itemsIndexed
        }
        val id = entry.note.id
        NoteCard(
          entry = entry,
          onRecordChild = record?.let { start -> { start(entry.note) } },
          childRecording = preview?.takeIf { it.draft.parentId == id },
          draft = draft?.takeIf { it.rootId == id },
          onEditorAction = onEditorAction,
          editor = editor,
          selection = selectionState,
          onToggleSelection = onToggleSelection,
          query = uiState.searchQuery,
          matchedIds = uiState.matchedIds,
          highlights = uiState.highlights,
          onDateLink = onDateLink,
          onTagTap = onTagTap,
          revealedNoteIds = revealedNoteIds,
          onToggleVisibility = toggleNoteVisibility,
          onReorderChildren = onStartSubnoteReordering?.let { start -> { start(id) } },
          canTransferGroup = uiState.groups.size > 1,
          onTransfer = onRequestTransfer?.let { request -> { kind -> request(id, kind) } },
          onMoveUnder = onMoveUnder,
          onPickParent = onPickParent,
          expandChildren = id == savedRootNoteId,
          childReorder = reorder.takeIf { id == reorderParentId },
          childReorderStatus = reorderState?.takeIf { it.parentId == id }?.status,
          onFinishReordering = onFinishReordering,
        )
      }
    }
  }
}
