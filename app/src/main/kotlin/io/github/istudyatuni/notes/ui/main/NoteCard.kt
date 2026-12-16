package io.github.istudyatuni.notes.ui.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteHighlights
import io.github.istudyatuni.notes.data.NoteSearch
import io.github.istudyatuni.notes.data.TagFilter
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.VoiceAttachment
import io.github.istudyatuni.notes.ui.ReorderableItem
import io.github.istudyatuni.notes.ui.ReorderableListState
import io.github.istudyatuni.notes.ui.TagChip
import io.github.istudyatuni.notes.voice.RecordingState
import io.github.istudyatuni.notes.voice.shareAudio
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.first

private val offsetFormat = DateTimeFormatter.ofPattern("xxx")
internal val subnoteSpacing = 8.dp

@Composable
internal fun NoteCard(
  entry: NoteWithChildren,
  onRecordChild: (() -> Unit)? = null,
  childRecording: RecordingState.Live?,
  draft: NoteDraft?,
  onEditorAction: (NoteEditorAction) -> Unit,
  editor: @Composable () -> Unit,
  selection: NoteSelectionState?,
  onToggleSelection: (Long) -> Unit,
  query: NoteSearch?,
  matchedIds: Set<Long>,
  highlights: Map<Long, NoteHighlights>,
  onDateLink: (LocalDate) -> Unit,
  onTagTap: ((Long) -> Unit)?,
  revealedNoteIds: Set<Long>,
  onToggleVisibility: ((Long) -> Unit)?,
  onReorderChildren: (() -> Unit)?,
  canTransferGroup: Boolean,
  onTransfer: ((NoteTransferKind) -> Unit)?,
  onMoveUnder: ((Long) -> Unit)?,
  onPickParent: ((Long) -> Unit)?,
  expandChildren: Boolean,
  childReorder: ReorderableListState?,
  childReorderStatus: NoteReorderStatus?,
  onFinishReordering: () -> Unit,
) {
  val note = entry.note
  val privateMode = onToggleVisibility != null
  val textHidden = privateMode && note.id !in revealedNoteIds
  val editing = draft?.noteId == note.id
  val editingSubnote = draft?.parentId == note.id || childRecording != null
  val reorderingChildren = childReorder != null
  val toggleNoteText = onToggleVisibility?.let { toggle -> { toggle(note.id) } }
  val addingChild = draft != null && draft.noteId == null
  var childrenExpanded by rememberSaveable { mutableStateOf(true) }
  LaunchedEffect(editingSubnote, expandChildren) {
    if (editingSubnote || expandChildren) childrenExpanded = true
  }
  if (onPickParent != null) {
    NoteCardSurface {
      Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPickParent(note.id) }.padding(16.dp)) {
        NoteSelectionContent(note, entry.summary(note), null, textHidden, toggleNoteText)
      }
    }
    return
  }
  val links = remember(note.text, note.articles, textHidden) {
    if (textHidden) null else NoteLinks(note.text, note.articles)
  }
  val searching = query?.active == true
  val activeTags = query?.filter as? TagFilter.Selected
  val hasContext = searching && note.id !in matchedIds && entry.children.any { it.id !in matchedIds }
  var showContext by key(query, hasContext) { rememberSaveable { mutableStateOf(false) } }
  val showChildren = childrenExpanded || editingSubnote || selection != null || searching || reorderingChildren
  val visibleChildren = when {
    !showChildren -> emptyList()
    hasContext && !showContext -> entry.children.filter { it.id in matchedIds }
    else -> entry.children
  }
  val bottomPadding = if (addingChild || childRecording != null || visibleChildren.isNotEmpty()) 16.dp else 0.dp
  val childPadding = Modifier.padding(horizontal = 16.dp)
  val childContentPadding = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)
  NoteCardSurface {
    Column(
      modifier = Modifier.fillMaxWidth()
        .padding(bottom = bottomPadding),
      verticalArrangement = Arrangement.spacedBy(subnoteSpacing),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth()
          .toggleNoteSelection(note.id, selection, onToggleSelection)
          .tapToToggleNoteText(textHidden, toggleNoteText.takeUnless { editing || selection != null })
          .padding(start = 16.dp, top = 16.dp, end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (selection != null) {
          NoteSelectionContent(note, entry.summary(note), selection, textHidden, toggleNoteText, hasVisibleChildren = visibleChildren.isNotEmpty())
        } else {
          if (editing) {
            editor()
          } else {
            NoteBody(
              note, entry.audio[note.id],
              links = links,
              highlights = highlights[note.id],
              style = MaterialTheme.typography.bodyLarge,
              onDateLink = onDateLink,
            )
          }
          if (!editing && !reorderingChildren && note.tags.isNotEmpty()) {
            NoteTagRow(note, textHidden, Modifier.padding(top = 8.dp), onEditorAction, activeTags, onTagTap)
          }
          if (reorderingChildren) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
              Box(Modifier.weight(1f)) { NoteTime(note) }
              IconButton(
                onClick = onFinishReordering,
                enabled = childReorderStatus != NoteReorderStatus.Moving,
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
              ) {
                Icon(Icons.Filled.Check, stringResource(R.string.finish_reordering))
              }
            }
          } else {
            NoteActions(note, editing, onEditorAction, onRecordChild) { actionColors ->
              if (entry.children.isNotEmpty() && (!searching || hasContext)) {
                val expanded = if (hasContext) showContext else showChildren
                IconButton(
                  onClick = {
                    if (hasContext) showContext = !showContext else childrenExpanded = !childrenExpanded
                  },
                  enabled = !editingSubnote,
                  colors = actionColors,
                ) {
                  Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    stringResource(when {
                      hasContext && showContext -> R.string.hide_other_subnotes
                      hasContext -> R.string.show_other_subnotes
                      showChildren -> R.string.collapse_subnotes
                      else -> R.string.expand_subnotes
                    }),
                    modifier = Modifier.size(36.dp),
                  )
                }
              }
              val audio = entry.audio[note.id]
              if (onReorderChildren != null || onTransfer != null || audio != null ||
                (!textHidden && note.tags.isEmpty()) || !links?.uncachedUrls.isNullOrEmpty()
              ) {
                RootNoteMenu(
                  actionColors, entry.children.size > 1, onReorderChildren, canTransferGroup,
                  onTransfer, onMoveUnder.takeIf { entry.children.isEmpty() && !editingSubnote },
                  note, audio, onEditorAction, links,
                )
              }
            }
          }
        }
      }
      if (addingChild) {
        ChildSurface(modifier = childPadding) {
          Box(childContentPadding.padding(bottom = 8.dp)) { editor() }
        }
      }
      if (childRecording != null) {
        RecordingCard(childRecording, childPadding)
      }
      for (child in visibleChildren) {
        key(child.id) {
          val childTextHidden = privateMode && child.id !in revealedNoteIds
          val toggleChildText = onToggleVisibility?.let { toggle -> { toggle(child.id) } }
          if (childReorder != null) {
            ReorderableItem(childReorder, child.id) { dragging, handle ->
              ChildSurface(modifier = childPadding, dragging = dragging) {
                ReorderNoteRow(
                  text = entry.summary(child),
                  textHidden = childTextHidden,
                  onToggleVisibility = toggleChildText,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                  handle(stringResource(R.string.reorder_subnote))
                }
              }
            }
          } else {
            val childLinks = remember(child.text, child.articles, childTextHidden) {
              if (childTextHidden) null else NoteLinks(child.text, child.articles)
            }
            val editingChild = draft?.noteId == child.id
            val childModifier = if (selection != null) {
              Modifier.toggleNoteSelection(child.id, selection, onToggleSelection)
            } else {
              Modifier.tapToToggleNoteText(childTextHidden, toggleChildText.takeUnless { editingChild })
            }
            ChildSurface(modifier = childPadding) {
              Column(childModifier.then(childContentPadding)) {
                if (selection != null) {
                  NoteSelectionContent(child, entry.summary(child), selection, childTextHidden, toggleChildText)
                } else {
                  if (editingChild) {
                    editor()
                  } else {
                    NoteBody(
                      child, entry.audio[child.id],
                      links = childLinks,
                      highlights = highlights[child.id],
                      style = MaterialTheme.typography.bodyMedium,
                      onDateLink = onDateLink,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  if (!editingChild && child.tags.isNotEmpty()) {
                    NoteTagRow(
                      child, childTextHidden, Modifier.padding(top = 16.dp, bottom = 8.dp),
                      onEditorAction, activeTags, onTagTap,
                    )
                  }
                  NoteActions(child, editingChild, onEditorAction) { colors ->
                    NoteMenu(
                      colors, child, entry.audio[child.id], onEditorAction, childLinks, onMoveUnder,
                    ) { dismiss ->
                      DropdownMenuItem(
                        text = { Text(stringResource(R.string.promote_subnote)) },
                        onClick = {
                          dismiss()
                          onEditorAction(NoteEditorAction.PromoteChild(child.id))
                        },
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
      if (childReorderStatus == NoteReorderStatus.Failed) {
        Text(
          stringResource(R.string.note_reorder_error),
          modifier = childPadding,
          color = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
internal fun RecordingCard(live: RecordingState.Live, modifier: Modifier = Modifier) {
  val id = live.draft.uuid
  var shown by rememberSaveable(id) { mutableStateOf(false) }
  val visibility = remember(id) { MutableTransitionState(shown).apply { targetState = true } }
  val requester = remember { BringIntoViewRequester() }
  val density = LocalDensity.current
  LaunchedEffect(id) {
    if (shown) return@LaunchedEffect
    shown = true
    snapshotFlow { visibility.isIdle }.first { it }
    // Leave room below the waveform for the floating pause and save buttons.
    val bottom = with(density) { (48.dp + 88.dp).toPx() }
    requester.bringIntoView(Rect(0f, 0f, 1f, bottom))
  }
  AnimatedVisibility(
    visibleState = visibility,
    enter = expandVertically(tween(220), expandFrom = Alignment.Top) + fadeIn(tween(150)),
  ) {
    val row = Modifier.bringIntoViewRequester(requester)
    if (live.draft.parentId == null) {
      NoteCardSurface { LiveRecordingRow(live, Modifier.padding(16.dp).then(row)) }
    } else {
      ChildSurface(modifier) { LiveRecordingRow(live, Modifier.padding(12.dp).then(row)) }
    }
  }
}

private fun Modifier.toggleNoteSelection(
  id: Long,
  selection: NoteSelectionState?,
  onToggle: (Long) -> Unit,
): Modifier = if (selection == null) this else toggleable(
  value = id in selection.ids,
  enabled = !selection.isDeleting,
  role = Role.Checkbox,
  onValueChange = { onToggle(id) },
)

@Composable
private fun NoteSelectionContent(
  note: Note,
  summary: String,
  selection: NoteSelectionState?,
  textHidden: Boolean,
  onToggleVisibility: (() -> Unit)?,
  hasVisibleChildren: Boolean = false,
) {
  val subnote = note.parentId != null
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .sizeIn(minHeight = 48.dp)
      .padding(bottom = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.Top,
  ) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (hasVisibleChildren) 12.dp else 6.dp)) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selection != null) {
          Checkbox(checked = note.id in selection.ids, onCheckedChange = null, enabled = !selection.isDeleting)
        }
        NoteTextVisibility(textHidden) {
          Text(
            summary,
            style = if (subnote) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            color = if (subnote) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
          )
        }
      }
      NoteTime(note, interactive = false)
    }
    if (onToggleVisibility != null) {
      IconButton(
        onClick = onToggleVisibility,
        // Align the center of the 48 dp button with the 24 dp passive checkbox.
        modifier = Modifier.offset(y = (-12).dp),
        enabled = selection?.isDeleting != true,
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
      ) {
        Icon(
          if (textHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
          stringResource(if (textHidden) R.string.reveal_note_text else R.string.hide_note_text),
        )
      }
    }
  }
}

@Composable
internal fun ReorderNoteCard(
  text: String,
  dragging: Boolean,
  textHidden: Boolean,
  onToggleVisibility: (() -> Unit)?,
  handle: @Composable () -> Unit,
) {
  NoteCardSurface(dragging) {
    ReorderNoteRow(text, textHidden, onToggleVisibility, MaterialTheme.typography.bodyLarge, handle = handle)
  }
}

@Composable
private fun ReorderNoteRow(
  text: String,
  textHidden: Boolean,
  onToggleVisibility: (() -> Unit)?,
  style: TextStyle,
  color: Color = Color.Unspecified,
  handle: @Composable () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier = Modifier.weight(1f).fillMaxHeight()
        .tapToToggleNoteText(textHidden, onToggleVisibility)
        .padding(start = 16.dp, end = 8.dp),
      contentAlignment = Alignment.CenterStart,
    ) {
      NoteTextVisibility(hidden = textHidden) {
        Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
    handle()
  }
}

@Composable
private fun NoteCardSurface(dragging: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 4.dp else 0.dp),
    content = content,
  )
}

@Composable
private fun ChildSurface(
  modifier: Modifier,
  dragging: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.small,
    color = colors.onSurface.copy(alpha = 0.05f).compositeOver(colors.surfaceContainerHighest),
    contentColor = colors.onSurface,
    shadowElevation = if (dragging) 4.dp else 0.dp,
    content = content,
  )
}

@Composable
private fun NoteMenu(
  colors: IconButtonColors,
  note: Note,
  audio: VoiceAttachment?,
  onEditorAction: (NoteEditorAction) -> Unit,
  links: NoteLinks?,
  onMoveUnder: ((Long) -> Unit)?,
  items: @Composable (dismiss: () -> Unit) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  var choosingArticles by rememberSaveable(note.id) { mutableStateOf(false) }
  val urls = links?.uncachedUrls.orEmpty()
  val cache = (LocalContext.current.applicationContext as NotesApplication).articles
  if (choosingArticles && urls.isNotEmpty()) {
    val downloads by cache.downloads.collectAsStateWithLifecycle()
    ArticlePicker(
      urls = urls,
      isDownloading = { (note.id to it) in downloads },
      onConfirm = { selected ->
        choosingArticles = false
        selected.forEach { cache.download(note, it) }
      },
      onDismiss = { choosingArticles = false },
    )
  }
  Box {
    IconButton(onClick = { expanded = true }, colors = colors) {
      val label = if (note.parentId == null) R.string.note_options else R.string.subnote_options
      Icon(Icons.Filled.MoreVert, stringResource(label))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      if (urls.isNotEmpty()) {
        val downloads by cache.downloads.collectAsStateWithLifecycle()
        DropdownMenuItem(
          text = { Text(stringResource(R.string.cache_article)) },
          enabled = urls.keys.any { (note.id to it) !in downloads },
          onClick = {
            expanded = false
            if (urls.size == 1) cache.download(note, urls.keys.single()) else choosingArticles = true
          },
        )
      }
      if (links != null && note.tags.isEmpty()) {
        DropdownMenuItem(
          text = { Text(stringResource(R.string.add_tag)) },
          onClick = {
            expanded = false
            onEditorAction(NoteEditorAction.EditTags(note))
          },
        )
      }
      items { expanded = false }
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_under_note)) },
        enabled = onMoveUnder != null,
        onClick = {
          expanded = false
          onMoveUnder?.invoke(note.id)
        },
      )
      if (audio != null) {
        val placeholder = stringResource(R.string.audio_deleted_placeholder)
        val context = LocalContext.current
        DropdownMenuItem(
          text = { Text(stringResource(R.string.share_audio)) },
          onClick = {
            expanded = false
            shareAudio(context, audio.uuid, note.createdAt)
          },
        )
        DropdownMenuItem(
          text = { Text(stringResource(R.string.delete_audio)) },
          onClick = {
            expanded = false
            val player = (context.applicationContext as NotesApplication).recording.playback
            if (player.state.value?.uuid == audio.uuid) player.stop()
            onEditorAction(NoteEditorAction.DeleteAudio(audio, placeholder))
          },
        )
      }
    }
  }
}

@Composable
private fun RootNoteMenu(
  colors: IconButtonColors,
  canReorder: Boolean,
  onReorderChildren: (() -> Unit)?,
  canTransferGroup: Boolean,
  onTransfer: ((NoteTransferKind) -> Unit)?,
  onMoveUnder: ((Long) -> Unit)?,
  note: Note,
  audio: VoiceAttachment?,
  onEditorAction: (NoteEditorAction) -> Unit,
  links: NoteLinks?,
) {
  NoteMenu(colors, note, audio, onEditorAction, links, onMoveUnder) { dismiss ->
    if (onReorderChildren != null) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.reorder_notes)) },
        enabled = canReorder,
        onClick = {
          dismiss()
          onReorderChildren()
        },
      )
    }
    DropdownMenuItem(
      text = { Text(stringResource(R.string.move_to_group)) },
      enabled = canTransferGroup && onTransfer != null,
      onClick = {
        dismiss()
        onTransfer?.invoke(NoteTransferKind.Group)
      },
    )
    DropdownMenuItem(
      text = { Text(stringResource(R.string.move_to_date)) },
      enabled = onTransfer != null,
      onClick = {
        dismiss()
        onTransfer?.invoke(NoteTransferKind.Date)
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteTagRow(
  note: Note,
  hidden: Boolean,
  modifier: Modifier,
  onEditorAction: (NoteEditorAction) -> Unit,
  activeTags: TagFilter.Selected?,
  onTagTap: ((Long) -> Unit)?,
) {
  NoteTextVisibility(hidden, modifier, hiddenLabel = R.string.tags_hidden) {
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
      itemVerticalAlignment = Alignment.CenterVertically,
    ) {
      note.tags.forEach { tag ->
        val active = tag.id in activeTags?.ids.orEmpty()
        TagChip(
          tag.name, tag.color,
          highlighted = active,
          excluded = tag.id in activeTags?.excludedIds.orEmpty(),
          onClickLabel = stringResource(if (active) R.string.remove_tag_filter else R.string.search_by_tag),
          onClick = onTagTap?.takeUnless { hidden }?.let { tap -> { tap(tag.id) } },
        )
      }
      // A tap anywhere on a concealed row, including the pencil, should reveal the note.
      val edit = if (hidden) Modifier else Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) {
        onEditorAction(NoteEditorAction.EditTags(note))
      }
      Icon(
        Icons.Filled.Edit,
        contentDescription = if (hidden) null else stringResource(R.string.edit_tags),
        modifier = Modifier.size(32.dp).then(edit).padding(7.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteActions(
  note: Note,
  editing: Boolean,
  onEditorAction: (NoteEditorAction) -> Unit,
  onRecordChild: (() -> Unit)? = null,
  leadingAction: @Composable (IconButtonColors) -> Unit = {},
) {
  val actionColors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
  FlowRow(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    itemVerticalAlignment = Alignment.CenterVertically,
  ) {
    NoteTime(note)
    FlowRow(horizontalArrangement = Arrangement.End) {
      if (!editing) {
        leadingAction(actionColors)
        val context = LocalContext.current
        val clipLabel = stringResource(R.string.note_text)
        if (note.text.isNotEmpty()) IconButton(
          onClick = { copyTextToClipboard(context, clipLabel, note.text, R.string.note_copy_error) },
          colors = actionColors,
        ) {
          val label = if (note.parentId == null) R.string.copy_note_text else R.string.copy_subnote_text
          Icon(Icons.Filled.ContentCopy, stringResource(label))
        }
        IconButton(onClick = { onEditorAction(NoteEditorAction.Edit(note)) }, colors = actionColors) {
          val label = if (note.parentId == null) R.string.edit_note else R.string.edit_subnote
          Icon(Icons.Filled.Edit, stringResource(label))
        }
      }
      if (note.parentId == null) {
        if (onRecordChild != null) IconButton(onClick = onRecordChild, colors = actionColors) {
          Icon(Icons.Filled.Mic, stringResource(R.string.voice_add_child))
        }
        IconButton(onClick = { onEditorAction(NoteEditorAction.AddChild(note.id)) }, colors = actionColors) {
          Icon(Icons.Filled.Add, stringResource(R.string.add_subnote))
        }
      }
    }
  }
}

@Composable
private fun NoteTime(note: Note, interactive: Boolean = true) {
  val createdTime = note.createdAt.format(clockFormat)
  val updatedTime = note.updatedAt?.format(clockFormat)
  if (!interactive) {
    NoteTimeLabel(createdTime, updatedTime)
    return
  }

  val locale = LocalConfiguration.current.locales[0]
  val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale) }
  val created = stringResource(
    R.string.note_created_at,
    formattedTimestamp(note.createdAt, note.createdZoneId, dateFormat),
  )
  val updated = note.updatedAt?.let { time ->
    stringResource(R.string.note_updated_at, formattedTimestamp(time, note.updatedZoneId ?: time.offset, dateFormat))
  }
  val spoken = listOfNotNull(created, updated).joinToString("\n")
  var showDetails by rememberSaveable { mutableStateOf(false) }
  val minimumSize = LocalMinimumInteractiveComponentSize.current
  val horizontalPadding = 8.dp

  Box(
    modifier = Modifier
      .sizeIn(minWidth = minimumSize, minHeight = minimumSize)
      .wrapContentSize(Alignment.CenterStart)
      .offset { IntOffset(-horizontalPadding.roundToPx(), 0) }
      .clip(MaterialTheme.shapes.small)
      .clickable(
        role = Role.Button,
        onClickLabel = stringResource(R.string.show_time_details),
        onClick = { showDetails = true },
      )
      .clearAndSetSemantics { contentDescription = spoken }
      .padding(horizontal = horizontalPadding, vertical = 4.dp),
  ) {
    NoteTimeLabel(createdTime, updatedTime)
  }
  if (showDetails) {
    AlertDialog(
      onDismissRequest = { showDetails = false },
      title = { Text(stringResource(R.string.note_time_details)) },
      text = { Text(spoken, modifier = Modifier.verticalScroll(rememberScrollState())) },
      confirmButton = {
        TextButton(onClick = { showDetails = false }) { Text(stringResource(R.string.close)) }
      },
    )
  }
}

@Composable
private fun NoteTimeLabel(createdTime: String, updatedTime: String?) {
  val color = MaterialTheme.colorScheme.onSurfaceVariant
  Row(
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(createdTime, style = MaterialTheme.typography.labelMedium, color = color)
    if (updatedTime != null) {
      Icon(
        Icons.Filled.Edit,
        contentDescription = stringResource(R.string.note_updated_at, updatedTime),
        modifier = Modifier.size(12.dp),
        tint = color,
      )
    }
  }
}

@Composable
private fun formattedTimestamp(time: OffsetDateTime, zone: ZoneId, dateFormat: DateTimeFormatter): String =
  stringResource(
    R.string.note_full_time,
    time.format(dateFormat),
    time.format(clockFormat),
    zone.id,
    time.format(offsetFormat),
  )
