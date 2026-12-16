package io.github.istudyatuni.notes.data

import java.io.Serializable

enum class SearchOption { Untagged, Articles, WithAudio }

data class NoteSearch(
  val text: String = "",
  val filter: TagFilter = TagFilter.None,
  val hasArticles: Boolean? = null,
  val withAudio: Boolean = false,
) {
  val active: Boolean get() = text.isNotBlank() || filter != TagFilter.None || hasArticles != null || withAudio

  fun isSelected(option: SearchOption): Boolean = when (option) {
    SearchOption.Untagged -> filter == TagFilter.Untagged
    SearchOption.Articles -> hasArticles != null
    SearchOption.WithAudio -> withAudio
  }

  fun toggle(option: SearchOption): NoteSearch = when (option) {
    SearchOption.Untagged -> copy(filter = if (isSelected(option)) TagFilter.None else TagFilter.Untagged)
    SearchOption.Articles -> copy(hasArticles = when (hasArticles) {
      null -> true
      true -> false
      false -> null
    })
    SearchOption.WithAudio -> copy(withAudio = !withAudio)
  }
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

data class NoteHighlights(
  val text: List<IntRange> = emptyList(),
  val titles: Map<String, List<IntRange>> = emptyMap(),
)

data class NoteSearchResult(
  val notes: List<NoteWithChildren>,
  val matchedIds: Set<Long>,
  val highlights: Map<Long, NoteHighlights> = emptyMap(),
)
