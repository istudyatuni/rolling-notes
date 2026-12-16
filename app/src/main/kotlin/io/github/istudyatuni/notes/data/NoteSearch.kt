package io.github.istudyatuni.notes.data

import java.io.Serializable

data class NoteSearch(val text: String = "", val filter: TagFilter = TagFilter.None) {
  val active: Boolean get() = text.isNotBlank() || filter != TagFilter.None
}

sealed interface TagFilter : Serializable {
  data object None : TagFilter
  data object Untagged : TagFilter
  data class Selected(
    val ids: Set<Long>,
    val matchAny: Boolean = false,
    val excludedIds: Set<Long> = emptySet(),
  ) : TagFilter {
    init { require(ids.isNotEmpty() && ids.containsAll(excludedIds)) }

    val includedIds: Set<Long> get() = ids - excludedIds
    val canChooseMode: Boolean get() = ids.size - excludedIds.size > 1

    fun toggleExclusion(id: Long): Selected =
      copy(excludedIds = if (id in excludedIds) excludedIds - id else excludedIds + id)
  }

  fun toggle(id: Long): TagFilter {
    if (this !is Selected) return Selected(setOf(id))
    if (id !in ids) return copy(ids = ids + id)
    return if (ids.size == 1) None else copy(ids = ids - id, excludedIds = excludedIds - id)
  }

  fun cycle(id: Long): TagFilter =
    if (this is Selected && id in ids && id !in excludedIds) toggleExclusion(id) else toggle(id)

  fun retain(available: Set<Long>): TagFilter {
    if (this !is Selected) return this
    val remaining = ids.intersect(available)
    return if (remaining.isEmpty()) None else copy(ids = remaining, excludedIds = excludedIds.intersect(available))
  }
}

data class NoteSearchResult(val notes: List<NoteWithChildren>, val matchedIds: Set<Long>)
