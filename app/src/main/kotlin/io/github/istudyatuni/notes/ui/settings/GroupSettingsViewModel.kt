package io.github.istudyatuni.notes.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.GroupDeletionResult
import io.github.istudyatuni.notes.data.GroupWithNoteStatus
import io.github.istudyatuni.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class GroupSettingsViewModel(private val repository: NotesRepository) : ViewModel() {
  private val state = MutableStateFlow(GroupSettingsUiState())
  val uiState = state.asStateFlow()

  init {
    viewModelScope.launch {
      repository.observeGroupsWithNoteStatus()
        .catch { state.update { it.copy(loadFailed = true) } }
        .collect { groups -> state.update { it.copy(groups = groups) } }
    }
  }

  fun showDialog(dialog: GroupSettingsDialog?) {
    state.update { if (it.isWriting) it else it.copy(dialog = dialog, error = null) }
  }

  fun saveGroup(name: String?, iconKey: String) {
    val dialog = state.value.dialog as? GroupSettingsDialog.Edit ?: return
    if (name?.isBlank() == true || (dialog.groupId == null && name == null)) return
    write {
      if (dialog.groupId == null) {
        if (repository.observeGroups().first().size >= MAX_VISIBLE_GROUPS) return@write R.string.group_limit
        repository.addGroup(checkNotNull(name), iconKey)
      } else {
        repository.updateGroup(dialog.groupId, name, iconKey)
      }
      null
    }
  }

  fun moveGroup(id: Long, offset: Int) {
    val current = state.value
    val groups = current.groups ?: return
    if (current.isWriting || current.dialog != null) return
    val index = groups.indexOfFirst { it.group.id == id }
    val target = index + offset
    if (index == -1 || target !in groups.indices || target == index) return

    val reordered = groups.toMutableList()
    reordered.add(target, reordered.removeAt(index))
    state.update { it.copy(groups = reordered) }
    write {
      try {
        repository.moveGroup(id, offset)
        null
      } catch (exception: Exception) {
        state.update { it.copy(groups = groups) }
        throw exception
      }
    }
  }

  fun deleteGroup() {
    val dialog = state.value.dialog as? GroupSettingsDialog.Delete ?: return
    write {
      when (repository.deleteGroup(dialog.groupId)) {
        GroupDeletionResult.Deleted -> null
        GroupDeletionResult.HasNotes -> R.string.group_has_notes
        GroupDeletionResult.LastGroup -> R.string.keep_one_group
      }
    }
  }

  private fun write(change: suspend () -> Int?) {
    if (state.value.isWriting) return
    state.update { it.copy(isWriting = true, error = null) }
    viewModelScope.launch {
      val error = try {
        change()
      } catch (exception: CancellationException) {
        throw exception
      } catch (_: Exception) {
        R.string.group_update_error
      }
      state.update { it.copy(isWriting = false, dialog = it.dialog.takeIf { error != null }, error = error) }
    }
  }
}

internal const val MAX_VISIBLE_GROUPS = 4

internal data class GroupSettingsUiState(
  val groups: List<GroupWithNoteStatus>? = null,
  val loadFailed: Boolean = false,
  val dialog: GroupSettingsDialog? = null,
  val isWriting: Boolean = false,
  val error: Int? = null,
)

internal sealed interface GroupSettingsDialog {
  data class Edit(val groupId: Long? = null) : GroupSettingsDialog
  data class Delete(val groupId: Long) : GroupSettingsDialog
}
