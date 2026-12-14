package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.VoiceAttachment
import java.io.Serializable
import java.time.LocalDate

internal data class NoteDraft(
  val groupId: Long,
  val day: LocalDate,
  val parentId: Long? = null,
  val noteId: Long? = null,
  val created: NoteTimestamp? = null,
  val originalText: String = "",
  val text: String = originalText,
  val hasAudio: Boolean = false,
) : Serializable {
  val rootId: Long? get() = parentId ?: noteId
  val isDirty: Boolean get() = text.trim() != originalText.trim()
  val canSave: Boolean get() = hasAudio || text.isNotBlank()
}

internal data class NoteEditorState(
  val draft: NoteDraft? = null,
  val dialog: NoteEditorDialog? = null,
  val error: NoteEditorError? = null,
  val isWriting: Boolean = false,
  val savedRootNoteId: Long? = null,
) {
  val canSave: Boolean get() = draft?.canSave == true && !isWriting
}

internal enum class NoteEditorDialog { UnsavedChanges, Delete }

internal enum class NoteEditorError { Save, Delete, Promote, UndoPromotion, UndoAudio }

internal sealed interface NoteEditorAction {
  data object Add : NoteEditorAction
  data class AddChild(val parentId: Long) : NoteEditorAction
  data class PromoteChild(val id: Long) : NoteEditorAction
  data class DeleteAudio(val audio: VoiceAttachment, val placeholder: String) : NoteEditorAction
  data class EditTags(val note: Note) : NoteEditorAction
  data class Edit(val note: Note) : NoteEditorAction
  data class ChangeText(val text: String) : NoteEditorAction
  data object Save : NoteEditorAction
  data class SavedNoteShown(val noteId: Long) : NoteEditorAction
  data object Cancel : NoteEditorAction
  data object Back : NoteEditorAction
  data object Discard : NoteEditorAction
  data object DismissDialog : NoteEditorAction
  data object RequestDelete : NoteEditorAction
  data object ConfirmDelete : NoteEditorAction
}
