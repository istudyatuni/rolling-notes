package io.github.istudyatuni.notes.data

import android.content.SharedPreferences
import io.github.istudyatuni.notes.article.ArticleSettings
import java.io.Closeable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uniffi.rolling_notes_ffi.ArticlePreview as StoreArticlePreview
import uniffi.rolling_notes_ffi.GroupDeletionResult as StoreDeletionResult
import uniffi.rolling_notes_ffi.NewTag as StoreNewTag
import uniffi.rolling_notes_ffi.PromotionToken
import uniffi.rolling_notes_ffi.SearchFilters
import uniffi.rolling_notes_ffi.StoreGroup
import uniffi.rolling_notes_ffi.StoreNote
import uniffi.rolling_notes_ffi.StoreNoteTree
import uniffi.rolling_notes_ffi.StoreRootNoteSource
import uniffi.rolling_notes_ffi.StoreTag
import uniffi.rolling_notes_ffi.StoreTimestamp
import uniffi.rolling_notes_ffi.TagFilter as StoreTagFilter

interface NotesRepository {
  val selectedGroupId: StateFlow<Long?>
  fun selectGroup(id: Long)
  val searchOnTagTap: StateFlow<Boolean>
  fun setSearchOnTagTap(enabled: Boolean)
  val privateMode: StateFlow<Boolean>
  fun setPrivateMode(enabled: Boolean)
  val markdownExportOptions: StateFlow<MarkdownExportOptions>
  fun updateMarkdownExportOptions(update: (MarkdownExportOptions) -> MarkdownExportOptions)
  fun observeTags(): Flow<List<TagUsage>>
  suspend fun addTag(name: String, color: Int): Long
  suspend fun updateTag(id: Long, name: String, color: Int)
  suspend fun deleteTag(id: Long)
  suspend fun setNoteTags(noteId: Long, existing: Set<Long>, newTags: List<NewTag>)
  fun observeGroups(): Flow<List<Group>>
  fun observeGroupsWithNoteStatus(): Flow<List<GroupWithNoteStatus>>
  suspend fun addGroup(name: String, iconKey: String): Long
  suspend fun updateGroup(id: Long, name: String?, iconKey: String)
  suspend fun moveGroup(id: Long, offset: Int)
  suspend fun deleteGroup(id: Long): GroupDeletionResult
  fun observeNotes(groupId: Long, day: LocalDate?): Flow<List<NoteWithChildren>>
  fun observeNoteDays(groupId: Long): Flow<Set<LocalDate>>
  fun searchNotes(groupId: Long, day: LocalDate?, query: NoteSearch): Flow<NoteSearchResult>
  suspend fun addNote(groupId: Long, day: LocalDate, text: String, created: NoteTimestamp): Long
  suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long
  suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp): List<ArticlePreview>
  suspend fun moveRootNote(id: Long, offset: Int)
  suspend fun transferRootNote(
    id: Long,
    sourceGroupId: Long,
    sourceDay: LocalDate,
    targetGroupId: Long,
    targetDay: LocalDate,
  ) = transferRootNotes(listOf(RootNoteSource(id, sourceDay)), sourceGroupId, targetGroupId, targetDay)
  suspend fun transferRootNotes(
    sources: List<RootNoteSource>,
    sourceGroupId: Long,
    targetGroupId: Long,
    targetDay: LocalDate?,
  )
  suspend fun moveChildNote(parentId: Long, id: Long, offset: Int)
  suspend fun moveUnderNote(id: Long, previousParentId: Long?, targetId: Long)
  suspend fun promoteChildNote(id: Long): NotePromotion?
  suspend fun undoPromotion(promotion: NotePromotion)
  suspend fun deleteNote(id: Long)
  suspend fun deleteAudio(audio: VoiceAttachment, placeholder: String, updated: NoteTimestamp): AudioDeletion?
  suspend fun deleteNotes(ids: Set<Long>)
}

data class RootNoteSource(val id: Long, val day: LocalDate)

interface AudioDeletion : Closeable {
  suspend fun undo()
}

class NotePromotion internal constructor(
  val noteId: Long,
  val parentId: Long,
  internal val token: PromotionToken,
) : Closeable {
  override fun close() = token.close()
}

data class MarkdownExportOptions(
  val includeHeader: Boolean = true,
  val includeSeparators: Boolean = true,
  val reverseNotes: Boolean = false,
  val includeDates: Boolean = true,
  val hideVoiceMarkers: Boolean = false,
)

internal class RustNotesRepository(
  internal val session: StoreSession,
  private val preferences: SharedPreferences,
  val voice: VoiceStorage,
) : NotesRepository {
  private val selection = MutableStateFlow(preferences.getLong(SELECTED_GROUP_KEY, 0).takeIf { it != 0L })
  override val selectedGroupId: StateFlow<Long?> = selection.asStateFlow()
  private val mutableSearchOnTagTap = MutableStateFlow(preferences.getBoolean(SEARCH_ON_TAG_TAP_KEY, true))
  override val searchOnTagTap: StateFlow<Boolean> = mutableSearchOnTagTap.asStateFlow()
  private val mutableArticleSettings = MutableStateFlow(ArticleSettings.load(preferences))
  val articleSettings: StateFlow<ArticleSettings> = mutableArticleSettings.asStateFlow()
  private val mutableArticleTabSize = MutableStateFlow(preferences.getInt(ARTICLE_TAB_SIZE_KEY, 4))
  val articleTabSize: StateFlow<Int> = mutableArticleTabSize.asStateFlow()
  private val mutablePrivateMode = MutableStateFlow(preferences.getBoolean(PRIVATE_MODE_KEY, false))
  override val privateMode: StateFlow<Boolean> = mutablePrivateMode.asStateFlow()
  private val mutableMarkdownExportOptions = MutableStateFlow(
    MarkdownExportOptions().let { defaults ->
      defaults.copy(
        includeHeader = preferences.getBoolean(EXPORT_INCLUDE_HEADER_KEY, defaults.includeHeader),
        includeSeparators = preferences.getBoolean(EXPORT_INCLUDE_SEPARATORS_KEY, defaults.includeSeparators),
        reverseNotes = preferences.getBoolean(EXPORT_REVERSE_NOTES_KEY, defaults.reverseNotes),
        includeDates = preferences.getBoolean(EXPORT_INCLUDE_DATES_KEY, defaults.includeDates),
        hideVoiceMarkers = preferences.getBoolean(EXPORT_HIDE_VOICE_MARKERS_KEY, defaults.hideVoiceMarkers),
      )
    },
  )
  override val markdownExportOptions: StateFlow<MarkdownExportOptions> = mutableMarkdownExportOptions.asStateFlow()

  @Synchronized
  override fun selectGroup(id: Long) {
    if (id == selection.value) return
    preferences.edit().putLong(SELECTED_GROUP_KEY, id).apply()
    selection.value = id
  }

  @Synchronized
  override fun setSearchOnTagTap(enabled: Boolean) {
    if (enabled == searchOnTagTap.value) return
    preferences.edit().putBoolean(SEARCH_ON_TAG_TAP_KEY, enabled).apply()
    mutableSearchOnTagTap.value = enabled
  }

  @Synchronized
  fun setArticleSettings(settings: ArticleSettings) {
    settings.save(preferences)
    mutableArticleSettings.value = settings
  }

  @Synchronized
  fun setArticleTabSize(size: Int) {
    require(size in ARTICLE_TAB_SIZES)
    if (size == articleTabSize.value) return
    preferences.edit().putInt(ARTICLE_TAB_SIZE_KEY, size).apply()
    mutableArticleTabSize.value = size
  }

  @Synchronized
  override fun setPrivateMode(enabled: Boolean) {
    if (enabled == privateMode.value) return
    preferences.edit().putBoolean(PRIVATE_MODE_KEY, enabled).apply()
    mutablePrivateMode.value = enabled
  }

  @Synchronized
  override fun updateMarkdownExportOptions(update: (MarkdownExportOptions) -> MarkdownExportOptions) {
    val currentOptions = markdownExportOptions.value
    val options = update(currentOptions)
    if (options == currentOptions) return
    preferences.edit()
      .putBoolean(EXPORT_INCLUDE_HEADER_KEY, options.includeHeader)
      .putBoolean(EXPORT_INCLUDE_SEPARATORS_KEY, options.includeSeparators)
      .putBoolean(EXPORT_REVERSE_NOTES_KEY, options.reverseNotes)
      .putBoolean(EXPORT_INCLUDE_DATES_KEY, options.includeDates)
      .putBoolean(EXPORT_HIDE_VOICE_MARKERS_KEY, options.hideVoiceMarkers)
      .apply()
    mutableMarkdownExportOptions.value = options
  }

  override fun observeTags(): Flow<List<TagUsage>> =
    session.observe { tags().map { TagUsage(it.tag.toTag(), it.noteCount) } }

  override suspend fun addTag(name: String, color: Int): Long = session.write { addTag(name, color) }

  override suspend fun updateTag(id: Long, name: String, color: Int) = session.write { updateTag(id, name, color) }

  override suspend fun deleteTag(id: Long) = session.write { deleteTag(id) }

  override suspend fun setNoteTags(noteId: Long, existing: Set<Long>, newTags: List<NewTag>) = session.write {
    setNoteTags(noteId, existing.toList(), newTags.map { StoreNewTag(it.name, it.color) })
  }

  override fun observeGroups(): Flow<List<Group>> = session.observe { groups().map(StoreGroup::toGroup) }

  override fun observeGroupsWithNoteStatus(): Flow<List<GroupWithNoteStatus>> =
    session.observe { groups().map { GroupWithNoteStatus(it.toGroup(), it.hasNotes) } }

  val backupAttachments = session.observe { BackupAttachments(hasAudio(), hasArticles()) }

  override suspend fun addGroup(name: String, iconKey: String): Long = session.write { addGroup(name, iconKey) }

  override suspend fun updateGroup(id: Long, name: String?, iconKey: String) =
    session.write { updateGroup(id, name, iconKey) }

  override suspend fun moveGroup(id: Long, offset: Int) = session.write { moveGroup(id, offset) }

  override suspend fun deleteGroup(id: Long): GroupDeletionResult = session.write {
    when (deleteGroup(id)) {
      StoreDeletionResult.HAS_NOTES -> GroupDeletionResult.HasNotes
      StoreDeletionResult.LAST_GROUP -> GroupDeletionResult.LastGroup
      StoreDeletionResult.DELETED -> {
        synchronized(this@RustNotesRepository) {
          if (selection.value == id) selectGroup(groups().first().id)
        }
        GroupDeletionResult.Deleted
      }
    }
  }

  override fun observeNotes(groupId: Long, day: LocalDate?): Flow<List<NoteWithChildren>> =
    session.observe { notes(groupId, day?.toString()).map(StoreNoteTree::toNotes) }

  override fun observeNoteDays(groupId: Long): Flow<Set<LocalDate>> =
    session.observe { noteDays(groupId).mapTo(mutableSetOf(), LocalDate::parse) }

  override fun searchNotes(groupId: Long, day: LocalDate?, query: NoteSearch): Flow<NoteSearchResult> =
    session.observe {
      val result = searchNotes(groupId, day?.toString(), query.text, query.toStoreFilters())
      NoteSearchResult(
        result.trees.map(StoreNoteTree::toNotes),
        result.matchedIds.toSet(),
        result.highlights.mapValues { (_, matches) ->
          NoteHighlights(
            matches.text.map { it.start until it.end },
            matches.titles.mapValues { (_, ranges) -> ranges.map { it.start until it.end } },
          )
        },
      )
    }

  override suspend fun addNote(groupId: Long, day: LocalDate, text: String, created: NoteTimestamp): Long =
    session.write { addNote(groupId, day.toString(), text, created.toStoreTimestamp()) }

  override suspend fun addChildNote(parentId: Long, text: String, created: NoteTimestamp): Long =
    session.write { addChildNote(parentId, text, created.toStoreTimestamp()) }

  override suspend fun updateNote(id: Long, text: String, updated: NoteTimestamp) =
    session.write { updateNote(id, text, updated.toStoreTimestamp()).mapNotNull(StoreArticlePreview::toPreview) }

  override suspend fun moveRootNote(id: Long, offset: Int) = session.write { moveRootNote(id, offset) }

  override suspend fun transferRootNotes(
    sources: List<RootNoteSource>,
    sourceGroupId: Long,
    targetGroupId: Long,
    targetDay: LocalDate?,
  ) = session.write {
    transferRootNotes(
      sources.map { StoreRootNoteSource(it.id, it.day.toString()) },
      sourceGroupId,
      targetGroupId,
      targetDay?.toString(),
    )
  }

  override suspend fun moveChildNote(parentId: Long, id: Long, offset: Int) =
    session.write { moveChildNote(parentId, id, offset) }

  override suspend fun moveUnderNote(id: Long, previousParentId: Long?, targetId: Long) =
    session.write { moveUnderNote(id, previousParentId, targetId) }

  override suspend fun promoteChildNote(id: Long): NotePromotion? = session.write {
    promoteChildNote(id)?.let { NotePromotion(it.noteId(), it.parentId(), it) }
  }

  override suspend fun undoPromotion(promotion: NotePromotion) = session.write { undoPromotion(promotion.token) }

  override suspend fun deleteNote(id: Long) = session.write { deleteNote(id) }

  override suspend fun deleteAudio(audio: VoiceAttachment, placeholder: String, updated: NoteTimestamp): AudioDeletion? {
    val token = session.write { deleteAudio(audio.noteId, audio.uuid, placeholder, updated.toStoreTimestamp()) }
      ?: return null
    return object : AudioDeletion {
      override suspend fun undo() = session.write { undoAudioDeletion(token) }
      override fun close() = token.close()
    }
  }

  override suspend fun deleteNotes(ids: Set<Long>) = session.write { deleteNotes(ids.toList()) }
}

internal fun NoteTimestamp.toStoreTimestamp() = StoreTimestamp(dateTime.format(ISO_OFFSET_DATE_TIME), zoneId.id)

internal fun NoteSearch.toStoreFilters() = SearchFilters(
  tags = when (val tags = filter) {
    TagFilter.None -> null
    TagFilter.Untagged -> StoreTagFilter.Untagged
    is TagFilter.Selected -> StoreTagFilter.Selected(
      tags.includedIds.toList(), tags.excludedIds.toList(), tags.matchAny,
    )
  },
  hasArticles = hasArticles,
  withAudio = withAudio,
)

private fun StoreGroup.toGroup() = Group(id, name, iconKey, sortOrder)

private fun StoreTag.toTag() = Tag(id, name, color)

internal fun StoreArticlePreview.toPreview(): ArticlePreview? =
  url.toHttpUrlOrNull()?.let { ArticlePreview(uuid, it, title, sizeBytes, storedUrl = url) }

private fun StoreNote.toNote() = Note(
  id = id,
  text = text,
  createdAt = OffsetDateTime.parse(createdAt),
  createdZoneId = ZoneId.of(createdZoneId),
  updatedAt = updatedAt?.let(OffsetDateTime::parse),
  updatedZoneId = updatedZoneId?.let(ZoneId::of),
  groupId = groupId,
  parentId = parentId,
  day = day?.let(LocalDate::parse),
  sortOrder = sortOrder,
  tags = tags.map(StoreTag::toTag),
  articles = articles.mapNotNull(StoreArticlePreview::toPreview),
)

private fun StoreNoteTree.toNotes() = NoteWithChildren(note.toNote(), children.map(StoreNote::toNote), buildMap {
  fun addAudio(entry: StoreNote) {
    entry.audio?.let { attachment ->
      put(entry.id, VoiceAttachment(
        uuid = attachment.uuid,
        noteId = entry.id,
        durationMs = attachment.durationMs,
        waveform = attachment.waveform?.map { it.toInt() and 255 },
      ))
    }
  }
  addAudio(note)
  children.forEach(::addAudio)
})

internal val ARTICLE_TAB_SIZES = 1..8

private const val SELECTED_GROUP_KEY = "selected_group_id"
private const val SEARCH_ON_TAG_TAP_KEY = "search_on_tag_tap"
private const val ARTICLE_TAB_SIZE_KEY = "article_tab_size"
private const val PRIVATE_MODE_KEY = "private_mode"
private const val EXPORT_INCLUDE_HEADER_KEY = "markdown_export_include_header"
private const val EXPORT_INCLUDE_SEPARATORS_KEY = "markdown_export_include_separators"
private const val EXPORT_REVERSE_NOTES_KEY = "markdown_export_reverse_notes"
private const val EXPORT_INCLUDE_DATES_KEY = "markdown_export_include_dates"
private const val EXPORT_HIDE_VOICE_MARKERS_KEY = "markdown_export_hide_voice_markers"
