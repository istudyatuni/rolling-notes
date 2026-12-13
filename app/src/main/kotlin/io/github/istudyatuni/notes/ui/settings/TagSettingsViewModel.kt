package io.github.istudyatuni.notes.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.data.NotesRepository
import io.github.istudyatuni.notes.data.TagUsage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface TagDialog {
  val id: Long?
  data class Edit(override val id: Long? = null) : TagDialog
  data class Delete(override val id: Long) : TagDialog
}

internal data class TagSettingsState(
  val tags: List<TagUsage>? = null,
  val dialog: TagDialog? = null,
  val saving: Boolean = false,
  val failed: Boolean = false,
)

internal class TagSettingsViewModel(private val repository: NotesRepository) : ViewModel() {
  private val state = MutableStateFlow(TagSettingsState())
  val uiState = state.asStateFlow()

  init {
    viewModelScope.launch {
      repository.observeTags()
        .catch { state.update { it.copy(failed = true) } }
        .collect { tags -> state.update { it.copy(tags = tags) } }
    }
  }

  fun show(dialog: TagDialog?) {
    state.update { if (it.saving) it else it.copy(dialog = dialog, failed = false) }
  }

  fun save(name: String, color: Int) {
    val edit = state.value.dialog as? TagDialog.Edit ?: return
    write {
      if (edit.id == null) repository.addTag(name, color) else repository.updateTag(edit.id, name, color)
    }
  }

  fun delete() {
    val delete = state.value.dialog as? TagDialog.Delete ?: return
    write { repository.deleteTag(delete.id) }
  }

  private fun write(action: suspend () -> Unit) {
    if (state.value.saving) return
    state.update { it.copy(saving = true, failed = false) }
    viewModelScope.launch {
      try {
        action()
        state.update { it.copy(saving = false, dialog = null) }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        state.update { it.copy(saving = false, failed = true) }
      }
    }
  }
}
