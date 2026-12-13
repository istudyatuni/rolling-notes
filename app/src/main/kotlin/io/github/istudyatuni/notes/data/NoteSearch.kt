package io.github.istudyatuni.notes.data

import java.io.Serializable

data class NoteSearch(val text: String = "", val filter: TagFilter = TagFilter.None) {
  val active: Boolean get() = text.isNotBlank() || filter != TagFilter.None
}

sealed interface TagFilter : Serializable {
  data object None : TagFilter
  data object Untagged : TagFilter
  data class Selected(val ids: Set<Long>, val matchAny: Boolean = false) : TagFilter {
    init { require(ids.isNotEmpty()) }
  }

  fun toggle(id: Long): TagFilter {
    if (this !is Selected) return Selected(setOf(id))
    val updated = if (id in ids) ids - id else ids + id
    return if (updated.isEmpty()) None else copy(ids = updated)
  }

  fun retain(available: Set<Long>): TagFilter {
    if (this !is Selected) return this
    val remaining = ids.intersect(available)
    return if (remaining.isEmpty()) None else copy(ids = remaining)
  }
}

data class NoteSearchResult(val notes: List<NoteWithChildren>, val matchedIds: Set<Long>)
