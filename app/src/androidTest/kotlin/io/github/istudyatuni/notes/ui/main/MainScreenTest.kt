package io.github.istudyatuni.notes.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getFirstLinkBounds
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.NotesApplication
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.ArticlePreview
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.data.MarkdownExportOptions
import io.github.istudyatuni.notes.data.NewTag
import io.github.istudyatuni.notes.data.Note
import io.github.istudyatuni.notes.data.NoteHighlights
import io.github.istudyatuni.notes.data.NoteSearch
import io.github.istudyatuni.notes.data.NoteTimestamp
import io.github.istudyatuni.notes.data.NoteWithChildren
import io.github.istudyatuni.notes.data.Tag
import io.github.istudyatuni.notes.data.TagFilter
import io.github.istudyatuni.notes.data.TagUsage
import io.github.istudyatuni.notes.data.VoiceAttachment
import io.github.istudyatuni.notes.data.durationLabel
import io.github.istudyatuni.notes.voice.RecordingState
import io.github.istudyatuni.notes.voice.publishFixture
import io.github.istudyatuni.notes.voice.writeSilentAdts
import java.util.UUID
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.flowOf
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MainScreenTest {
  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  private val today = LocalDate.of(2026, 11, 26)
  private val personal = Group(id = 1, name = null, iconKey = "person", sortOrder = 1)
  private val work = Group(id = 2, name = "Work", iconKey = "star", sortOrder = 2)
  private val root = Note(
    id = 1,
    text = "Root note",
    createdAt = OffsetDateTime.parse("2026-11-26T01:23:00+03:00"),
    createdZoneId = ZoneId.of("Europe/Moscow"),
    groupId = personal.id,
    day = today,
    sortOrder = 1,
  )

  @Test
  fun previewsSelectedSubnoteInExportDialog() {
    val child = root.copy(id = 2, parentId = root.id, day = null, groupId = null, text = "Selected reply")
    val entry = NoteWithChildren(root, listOf(child))
    val export = DayExportState.Ready(today, personal, listOf(entry), selectedIds = setOf(child.id))
    composeTestRule.setContent {
      DayExportDialog(export, MarkdownExportOptions(includeHeader = false), false, {}, {})
    }

    composeTestRule.onNodeWithText("- Selected reply\n").assertIsDisplayed()
  }

  @Test
  fun showsEmptyDayWithLocalizedGroupNameAndCount() {
    val activity = composeTestRule.activity
    val groupName = activity.getString(R.string.default_group_name)
    val message = activity.getString(R.string.empty_notes, groupName)
    val count = activity.resources.getQuantityString(R.plurals.note_count, 0, 0)

    showNotes(emptyList())

    composeTestRule.onNodeWithText(message).assertIsDisplayed()
    composeTestRule.onNodeWithText(count).assertIsDisplayed()
    composeTestRule.onNodeWithText(groupName).assertIsSelected()
  }

  @Test
  fun showsCardsAndExposesSpokenCountAndTimestamps() {
    val activity = composeTestRule.activity
    val edited = root.copy(
      updatedAt = OffsetDateTime.parse("2026-11-26T04:56:00-08:00"),
      updatedZoneId = ZoneId.of("America/Los_Angeles"),
    )
    val child = root.copy(
      id = 2,
      text = "Child note",
      createdAt = root.createdAt.plusMinutes(1),
      groupId = null,
      day = null,
      parentId = root.id,
    )
    val count = activity.resources.getQuantityString(R.plurals.note_count, 1, 1)
    val childCount = activity.resources.getQuantityString(R.plurals.child_note_count, 1, 1)
    val countWithChildren = activity.getString(R.string.note_count_with_children, count, 1)
    val spokenCount = activity.getString(R.string.note_count_spoken, count, childCount)

    showNotes(listOf(NoteWithChildren(edited, listOf(child))))

    composeTestRule.onNodeWithText(countWithChildren, useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithText(countWithChildren).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(spokenCount).assertIsDisplayed()
    composeTestRule.onNodeWithText(root.text).assertIsDisplayed()
    composeTestRule.onNodeWithText(child.text).assertIsDisplayed()
    val rootTime = composeTestRule.onNodeWithText("01:23", useUnmergedTree = true)
    val childTime = composeTestRule.onNodeWithText("01:24", useUnmergedTree = true)
    rootTime.assertIsDisplayed()
    childTime.assertIsDisplayed()
    assertEquals(
      composeTestRule.onNodeWithText(root.text).fetchSemanticsNode().boundsInRoot.left,
      rootTime.fetchSemanticsNode().boundsInRoot.left,
      0.5f,
    )
    assertEquals(
      composeTestRule.onNodeWithText(child.text).fetchSemanticsNode().boundsInRoot.left,
      childTime.fetchSemanticsNode().boundsInRoot.left,
      0.5f,
    )
    composeTestRule.onNodeWithText("01:23").assertDoesNotExist()
    composeTestRule.onNodeWithText("04:56", substring = true, useUnmergedTree = true).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(
      activity.getString(R.string.note_updated_at, "04:56"),
      useUnmergedTree = true,
    ).assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription("America/Los_Angeles", substring = true).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.note_time_details)).assertIsDisplayed()
    composeTestRule.onNodeWithText("Europe/Moscow", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("America/Los_Angeles", substring = true).assertIsDisplayed()
  }

  @Test
  fun collapsesSubnotesAndKeepsThemVisibleDuringSelectionAndSearch() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, text = "Child note", groupId = null, day = null, parentId = root.id)
    val entries = listOf(NoteWithChildren(root, listOf(child)))
    var selection by mutableStateOf<NoteSelectionState?>(null)
    var searchQuery by mutableStateOf<NoteSearch?>(null)

    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries, searchQuery = searchQuery, matchedIds = setOf(child.id)),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        selectionState = selection,
        searchQuery = searchQuery,
      )
    }

    val collapse = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.collapse_subnotes))
    val expand = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.expand_subnotes))
    val copy = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.copy_note_text))
    val childText = composeTestRule.onNodeWithText(child.text)
    childText.assertIsDisplayed()
    assertTrue(collapse.fetchSemanticsNode().boundsInRoot.right <= copy.fetchSemanticsNode().boundsInRoot.left)
    collapse.performClick()
    childText.assertDoesNotExist()
    composeTestRule.onNodeWithText(root.text).assertIsDisplayed()

    composeTestRule.runOnIdle { selection = NoteSelectionState() }
    childText.assertIsOff()
    composeTestRule.runOnIdle { selection = null }
    childText.assertDoesNotExist()

    composeTestRule.runOnIdle { searchQuery = NoteSearch("Child") }
    childText.assertIsDisplayed()
    expand.assertDoesNotExist()
    composeTestRule.runOnIdle { searchQuery = null }
    childText.assertDoesNotExist()

    expand.performClick()
    childText.assertIsDisplayed()
  }

  @Test
  fun linksValidDatesInNotesAndSubnotes() {
    val note = root.copy(text = "See (2024-02-29), 2026-02-30, 12026-12-14.")
    val child = root.copy(id = 2, text = "2027-01-03", groupId = null, day = null, parentId = note.id)
    val entries = listOf(NoteWithChildren(note, listOf(child)))
    val opened = mutableListOf<LocalDate>()
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        onDateLink = { opened.add(it) },
      )
    }

    for (text in listOf(note.text, child.text)) {
      val preview = composeTestRule.onNodeWithText(text, useUnmergedTree = true)
      val annotated = preview.fetchSemanticsNode().config[SemanticsProperties.Text].single()
      assertEquals(1, annotated.getLinkAnnotations(0, annotated.length).size)
      val linkCenter = checkNotNull(preview.getFirstLinkBounds()).center
      preview.performTouchInput { click(linkCenter) }
    }
    composeTestRule.runOnIdle {
      assertEquals(listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2027, 1, 3)), opened)
    }
  }

  @Test
  fun articlePickerOffersDistinctExplicitLinksOnly() {
    val first = "https://example.com/first"
    val second = "https://example.com/second"
    val note = root.copy(text = "example.org $first $second $first")
    showNotes(listOf(NoteWithChildren(note, emptyList())))
    val activity = composeTestRule.activity
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.note_options)).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.cache_article)).performClick()
    composeTestRule.onNodeWithText(first).assertIsDisplayed().assertIsOff().performClick().assertIsOn()
    composeTestRule.onNodeWithText(second).assertIsDisplayed().assertIsOff()
    composeTestRule.onNodeWithText("example.org").assertDoesNotExist()
    composeTestRule.onNodeWithText(activity.getString(R.string.cancel)).performClick()
    composeTestRule.onNodeWithText(first).assertDoesNotExist()
  }

  @Test
  fun articlePickerConfirmsOnlyCheckedAvailableLinksInNoteOrder() {
    val first = "https://example.com/first".toHttpUrl()
    val second = "https://example.com/second".toHttpUrl()
    val third = "https://example.com/third".toHttpUrl()
    val loading = "https://example.com/loading".toHttpUrl()
    val urls = listOf(first, second, third, loading).associateWith { it.toString() }
    val confirmed = mutableListOf<HttpUrl>()
    composeTestRule.setContent {
      ArticlePicker(
        urls = urls,
        isDownloading = { it == loading },
        onConfirm = { confirmed.addAll(it) },
        onDismiss = {},
      )
    }

    val confirm = composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.cache_selected_articles))
    confirm.assertIsNotEnabled()
    composeTestRule.onNodeWithText(loading.toString()).assertIsNotEnabled().assertIsOff()
    val secondRow = composeTestRule.onNodeWithText(second.toString())
    secondRow.performClick().assertIsOn()
    confirm.assertIsEnabled()
    secondRow.performClick().assertIsOff()
    confirm.assertIsNotEnabled()
    composeTestRule.onNodeWithText(third.toString()).performClick().assertIsOn()
    composeTestRule.onNodeWithText(first.toString()).performClick().assertIsOn()
    composeTestRule.runOnIdle { assertTrue(confirmed.isEmpty()) }
    confirm.performClick()
    composeTestRule.runOnIdle { assertEquals(listOf(first, third), confirmed) }
  }

  @Test
  fun articlePickerSelectsAndClearsAllAvailableLinks() {
    val first = "https://example.com/first".toHttpUrl()
    val loading = "https://example.com/loading".toHttpUrl()
    val last = "https://example.com/last".toHttpUrl()
    val urls = listOf(first, loading, last).associateWith { it.toString() }
    val confirmed = mutableListOf<HttpUrl>()
    composeTestRule.setContent {
      ArticlePicker(
        urls = urls,
        isDownloading = { it == loading },
        onConfirm = { confirmed.addAll(it) },
        onDismiss = {},
      )
    }

    val activity = composeTestRule.activity
    val selectAll = composeTestRule.onNodeWithText(activity.getString(R.string.select_all))
    val confirm = composeTestRule.onNodeWithText(activity.getString(R.string.cache_selected_articles))
    val firstRow = composeTestRule.onNodeWithText(first.toString())
    val lastRow = composeTestRule.onNodeWithText(last.toString())
    selectAll.assertIsOff().performClick().assertIsOn()
    firstRow.assertIsOn()
    lastRow.assertIsOn()
    composeTestRule.onNodeWithText(loading.toString()).assertIsNotEnabled().assertIsOff()
    selectAll.performClick().assertIsOff()
    firstRow.assertIsOff()
    lastRow.assertIsOff()
    confirm.assertIsNotEnabled()

    lastRow.performClick()
    selectAll.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
    selectAll.performClick().assertIsOn()
    confirm.performClick()
    composeTestRule.runOnIdle { assertEquals(listOf(first, last), confirmed) }
  }

  @Test
  fun articleTitlesFollowLinkOrderAndRespectPrivateMode() {
    val first = ArticlePreview("a", "https://example.com/first".toHttpUrl(), "First", 12L)
    val last = ArticlePreview("b", "https://example.com/last".toHttpUrl(), "Last", 12L)
    val kept = ArticlePreview("c", "https://example.com/kept".toHttpUrl(), "Kept", 12L)
    val note = root.copy(text = "https://EXAMPLE.com:443/first ${last.url}", articles = listOf(kept, last, first))
    var hidden by mutableStateOf(false)
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, listOf(NoteWithChildren(note, emptyList()))),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {}, privateMode = hidden,
      )
    }
    val titles = listOf(first, last, kept).map { composeTestRule.onNodeWithText(it.title) }
    val tops = titles.map { it.fetchSemanticsNode().boundsInRoot.top }
    assertTrue(tops[0] < tops[1] && tops[1] < tops[2])
    composeTestRule.runOnIdle { hidden = true }
    titles.forEach { it.assertDoesNotExist() }
  }

  @Test
  fun highlightsMatchingSubstringsInSubnotesAndArticleTitlesWithoutChangingLinks() {
    val url = "https://example.com/test"
    val article = ArticlePreview("a", url.toHttpUrl(), "Test page", 12L)
    val child = root.copy(id = 2, parentId = root.id, day = null, groupId = null, text = url, articles = listOf(article))
    val entries = listOf(NoteWithChildren(root, listOf(child)))
    val query = NoteSearch("est")
    val highlights = NoteHighlights(
      text = listOf(url.length - 3 until url.length),
      titles = mapOf(article.uuid to listOf(1 until 4)),
    )
    var searching by mutableStateOf(true)
    composeTestRule.setContent {
      val search = query.takeIf { searching }
      MainScreen(
        uiState = MainScreenUiState.Content(
          listOf(personal), personal, today, today, entries, searchQuery = search,
          matchedIds = if (searching) setOf(child.id) else emptySet(),
          highlights = if (searching) mapOf(child.id to highlights) else emptyMap(),
        ),
        searchQuery = search,
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
      )
    }

    fun preview(text: String) = composeTestRule.onNodeWithText(text, useUnmergedTree = true)
      .fetchSemanticsNode().config[SemanticsProperties.Text].single()
    fun marked(text: String) = preview(text).spanStyles.filter { it.item.background != Color.Unspecified }
      .map { text.substring(it.start, it.end) }
    assertEquals(listOf("est"), marked(url))
    assertEquals(listOf("est"), marked(article.title))
    assertTrue(marked(root.text).isEmpty())
    val link = preview(url).getLinkAnnotations(0, url.length).single()
    assertEquals(url, url.substring(link.start, link.end))
    composeTestRule.runOnIdle { searching = false }
    assertTrue(marked(url).isEmpty())
    assertTrue(marked(article.title).isEmpty())
  }

  @Test
  fun linksOnlyWebAddressesWithExplicitProtocol() {
    val url = "https://example.com"
    val note = root.copy(text = "example.com www.example.org example.com:8080/path $url")
    showNotes(listOf(NoteWithChildren(note, emptyList())))

    val preview = composeTestRule.onNodeWithText(note.text, useUnmergedTree = true)
    val text = preview.fetchSemanticsNode().config[SemanticsProperties.Text].single()
    val link = text.getLinkAnnotations(0, text.length).single()
    assertEquals(url, text.text.substring(link.start, link.end))
  }

  @Test
  fun opensWebLinksOnlyInVisibleNotePreviews() {
    val activity = composeTestRule.activity
    val rootUrl = "https://example.com/2026-12-14"
    val childUrl = "http://www.example.org"
    val note = root.copy(text = "See $rootUrl")
    val child = root.copy(id = 2, text = childUrl, groupId = null, day = null, parentId = note.id)
    val entries = listOf(NoteWithChildren(note, listOf(child)))
    val openedUris = mutableListOf<String>()
    val uriHandler = object : UriHandler {
      override fun openUri(uri: String) {
        openedUris.add(uri)
      }
    }
    var privateMode by mutableStateOf(false)
    var editorState by mutableStateOf(NoteEditorState())

    composeTestRule.setContent {
      CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        MainScreen(
          uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
          onSelectGroup = {},
          onSelectDay = {},
          onShiftDay = {},
          onShowToday = {},
          privateMode = privateMode,
          editorState = editorState,
        )
      }
    }

    val rootPreview = composeTestRule.onNodeWithText(note.text, useUnmergedTree = true)
    val linkedText = rootPreview.fetchSemanticsNode().config[SemanticsProperties.Text].single()
    assertEquals(1, linkedText.getLinkAnnotations(0, linkedText.length).size)
    val childPreview = composeTestRule.onNodeWithText(child.text, useUnmergedTree = true)
    val rootLinkCenter = checkNotNull(rootPreview.getFirstLinkBounds()).center
    val childLinkCenter = checkNotNull(childPreview.getFirstLinkBounds()).center
    rootPreview.performTouchInput { click(rootLinkCenter) }
    childPreview.performTouchInput { click(childLinkCenter) }

    val list = composeTestRule.onNode(hasScrollAction())
    val rootLinkInList = rootPreview.fetchSemanticsNode().boundsInRoot.topLeft + rootLinkCenter -
      list.fetchSemanticsNode().boundsInRoot.topLeft
    val expectedUris = listOf(rootUrl, childUrl)
    composeTestRule.runOnIdle {
      assertEquals(expectedUris, openedUris)
      privateMode = true
    }
    val hiddenLabel = activity.getString(R.string.note_text_hidden)
    composeTestRule.onAllNodesWithContentDescription(hiddenLabel)[0].assertIsDisplayed()
    list.performTouchInput { click(rootLinkInList) }
    rootPreview.assertIsDisplayed()
    composeTestRule.runOnIdle { assertEquals(expectedUris, openedUris) }

    rootPreview.performTouchInput { click(rootLinkCenter) }
    rootPreview.assertIsDisplayed()
    composeTestRule.runOnIdle {
      assertEquals(expectedUris + rootUrl, openedUris)
      editorState = NoteEditorState(NoteDraft(personal.id, today, noteId = note.id, originalText = note.text))
    }
    val editor = composeTestRule.onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText]
    assertEquals(note.text, editor.text)
    assertTrue(editor.getLinkAnnotations(0, editor.length).isEmpty())
  }

  @Test
  fun privateModeTogglesNotesIndependentlyAndKeepsTheEditorReadable() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, text = "Child note", groupId = null, day = null, parentId = root.id)
    val entries = listOf(NoteWithChildren(root, listOf(child)))
    var privateMode by mutableStateOf(false)
    var editorState by mutableStateOf(NoteEditorState())

    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        privateMode = privateMode,
        onPrivateModeChange = { privateMode = it },
        editorState = editorState,
        onEditorAction = { action ->
          if (action is NoteEditorAction.Edit) {
            editorState = NoteEditorState(
              NoteDraft(personal.id, today, noteId = action.note.id, originalText = action.note.text),
            )
          }
        },
      )
    }

    val toggle = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.private_mode))
    val hidden = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.note_text_hidden))
    val rootText = composeTestRule.onNodeWithText(root.text)
    val childText = composeTestRule.onNodeWithText(child.text)
    toggle.assertIsOff()
    rootText.assertIsDisplayed()
    childText.assertIsDisplayed()

    toggle.performClick().assertIsOn()
    rootText.assertDoesNotExist()
    childText.assertDoesNotExist()
    val list = composeTestRule.onNode(hasScrollAction())
    val rootBounds = hidden[0].fetchSemanticsNode().boundsInRoot
    val childBounds = hidden[1].fetchSemanticsNode().boundsInRoot
    assertTrue(rootBounds.bottom <= childBounds.top)
    val cardTopInList = rootBounds.top - list.fetchSemanticsNode().boundsInRoot.top
    list.performTouchInput {
      click(Offset(24.dp.toPx(), cardTopInList + 8.dp.toPx()))
    }
    rootText.assertIsDisplayed()
    childText.assertDoesNotExist()
    hidden[0].performTouchInput { click(Offset(center.x, 6.dp.toPx())) }
    childText.assertIsDisplayed()
    rootText.performClick()
    rootText.assertDoesNotExist()
    childText.assertIsDisplayed()

    toggle.performClick().assertIsOff()
    toggle.performClick().assertIsOn()
    childText.assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.edit_note)).performClick()
    composeTestRule.onNode(hasSetTextAction()).assertIsDisplayed().assert(hasText(root.text))
  }

  @Test
  fun firstTagUsesMenuAndExistingTagsUsePencilIndependentlyForSubnotes() {
    val activity = composeTestRule.activity
    val tag = Tag(9, "Project", 0x155588)
    val child = root.copy(id = 2, text = "Child", groupId = null, day = null, parentId = root.id, tags = listOf(tag))
    var hidden by mutableStateOf(false)
    val edited = mutableListOf<Long>()
    val searched = mutableListOf<Long>()
    composeTestRule.setContent {
      MainScreen(
        onTagTap = { searched.add(it) },
        uiState = MainScreenUiState.Content(
          listOf(personal), personal, today, today, listOf(NoteWithChildren(root, listOf(child))),
        ),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        privateMode = hidden,
        onEditorAction = { if (it is NoteEditorAction.EditTags) edited.add(it.note.id) },
      )
    }
    val chip = composeTestRule.onNodeWithText(tag.name)
    val edit = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.edit_tags))
    val add = composeTestRule.onNodeWithText(activity.getString(R.string.add_tag))
    chip.assertIsDisplayed()
    edit.performClick()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.note_options)).performClick()
    add.performClick()
    composeTestRule.runOnIdle { assertEquals(listOf(child.id, root.id), edited) }
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.subnote_options)).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.promote_subnote)).assertIsDisplayed()
    add.assertDoesNotExist()
    androidx.test.espresso.Espresso.pressBack()
    val pencilBounds = edit.fetchSemanticsNode().boundsInRoot
    composeTestRule.runOnIdle { hidden = true }
    chip.assertDoesNotExist()
    edit.assertDoesNotExist()
    val concealed = composeTestRule.onNodeWithContentDescription(
      activity.getString(R.string.tags_hidden), useUnmergedTree = true,
    )
    concealed.assertIsDisplayed()
    val row = concealed.fetchSemanticsNode().boundsInRoot
    assertTrue(row.contains(pencilBounds.center))
    concealed.performTouchInput { click(pencilBounds.center - row.topLeft) }
    chip.assertIsDisplayed()
    edit.assertIsDisplayed()
    composeTestRule.runOnIdle {
      assertEquals(listOf(child.id, root.id), edited)
      assertTrue(searched.isEmpty())
    }
    chip.performClick()
    composeTestRule.runOnIdle { assertEquals(listOf(tag.id), searched) }
  }

  @Test
  fun cardSearchDoesNotFocusTextAndHeaderFiltersCanAlwaysBeRemoved() {
    val activity = composeTestRule.activity
    val tag = Tag(9, "Project", 0x155588)
    val note = root.copy(tags = listOf(tag))
    val entries = listOf(NoteWithChildren(note, emptyList()))
    var query by mutableStateOf<NoteSearch?>(null)
    var tapsEnabled by mutableStateOf(true)
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(
          listOf(personal), personal, today, today, entries, searchQuery = query, matchedIds = setOf(note.id),
        ),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        searchQuery = query,
        searchTags = SearchTags(listOf(TagUsage(tag, 1))),
        onOpenSearch = { query = NoteSearch() },
        onCloseSearch = { query = null },
        onSearchQueryChange = { query = query?.copy(text = it) },
        onSearchFilterChange = { query = query?.copy(filter = it) },
        searchOnTagTap = tapsEnabled,
        onTagTap = { id ->
          val current = query ?: NoteSearch()
          query = current.copy(filter = current.filter.toggle(id))
        },
      )
    }
    val filters = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.filter_by_tags))
    filters.assertDoesNotExist()
    composeTestRule.onNodeWithText(tag.name).performClick()
    val field = composeTestRule.onNode(hasSetTextAction())
    field.assertIsNotFocused()
    filters.assertIsDisplayed()
    composeTestRule.onNodeWithText(activity.getString(R.string.search_all_days)).assertIsDisplayed()
    composeTestRule.onNode(hasText(tag.name) and isSelected()).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(), query) }
    composeTestRule.onNodeWithText(tag.name).performClick()
    composeTestRule.runOnIdle {
      tapsEnabled = false
      query = query?.copy(text = "Root")
    }
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.clear_note_search)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(filter = TagFilter.Selected(setOf(tag.id))), query) }
    composeTestRule.onNode(hasText(tag.name) and !isSelected()).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(), query) }
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.close_note_search)).performClick()
    composeTestRule.onNodeWithText(tag.name).assertHasNoClickAction()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.search_notes)).performClick()
    field.assertIsFocused()
    composeTestRule.onNodeWithText(tag.name).performClick()
    composeTestRule.onNode(hasText(tag.name) and isSelected()).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(), query) }
  }

  @Test
  fun changingTagFilterKeepsCardAndMatchCountWhileAwaitingResults() {
    val tag = Tag(9, "Project", 0x155588)
    val entries = listOf(NoteWithChildren(root.copy(tags = listOf(tag)), emptyList()))
    val result = NoteSearch(filter = TagFilter.Selected(setOf(tag.id)))
    var input by mutableStateOf(result)
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries, result, setOf(root.id)),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        searchQuery = input,
        searchTags = SearchTags(listOf(TagUsage(tag, 1))),
        onSearchFilterChange = { input = input.copy(filter = it) },
      )
    }
    composeTestRule.onNode(hasText(tag.name) and !isSelected()).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(), input) }
    composeTestRule.onNodeWithText(root.text).assertIsDisplayed()
    composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.search_match_count, 1)).assertIsDisplayed()
  }

  @Test
  fun longPressTogglesTagExclusionAndTapRemovesTheFilter() {
    val activity = composeTestRule.activity
    val catalog = SearchTags(listOf(TagUsage(Tag(1, "First", 0), 2), TagUsage(Tag(2, "Second", 0xffffff), 1)))
    val selected = TagFilter.Selected(setOf(1, 2), matchAny = true)
    var filter by mutableStateOf<TagFilter>(selected)
    composeTestRule.setContent {
      ActiveTagFilters(filter, catalog) { filter = it }
    }
    val first = composeTestRule.onNodeWithText("First")
    val mode = composeTestRule.onNodeWithText(activity.getString(R.string.match_any_tag))
    first.performTouchInput { longClick() }
    composeTestRule.runOnIdle { assertEquals(selected.toggleExclusion(1), filter) }
    first.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, activity.getString(R.string.tag_excluded)))
    mode.assertDoesNotExist()
    first.performTouchInput { longClick() }
    composeTestRule.runOnIdle { assertEquals(selected, filter) }
    mode.assertIsDisplayed()
    first.performTouchInput { longClick() }
    first.performClick()
    first.assertDoesNotExist()
    composeTestRule.runOnIdle { assertEquals(selected.toggle(1), filter) }
  }

  @Test
  fun tagSheetStagesSelectionAcrossNameSearchAndCancel() {
    val activity = composeTestRule.activity
    val catalog = SearchTags(listOf(TagUsage(Tag(1, "First", 0), 2), TagUsage(Tag(2, "Second", 0xffffff), 1)))
    var query by mutableStateOf(NoteSearch(filter = TagFilter.Untagged))
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, emptyList(), query),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        searchQuery = query,
        searchTags = catalog,
        onSearchFilterChange = { query = query.copy(filter = it) },
        onToggleSearchOption = { query = query.toggle(it) },
      )
    }
    val filters = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.filter_by_tags))
    val options = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.search_options))
    val untagged = composeTestRule.onNodeWithText(activity.getString(R.string.untagged))
    untagged.assertDoesNotExist()
    options.performClick()
    untagged.assertIsSelected().performClick()
    options.performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(), query) }
    filters.performClick()
    untagged.assertDoesNotExist()
    val first = composeTestRule.onNodeWithText("First")
    first.assertIsOff().performClick().assertIsOn()
    first.performClick().assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
    first.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, activity.getString(R.string.tag_excluded)))
    first.performClick().assertIsOff()
    first.performClick().assertIsOn()
    composeTestRule.onNodeWithText(activity.getString(R.string.search_tags)).performTextReplacement("Sec")
    composeTestRule.onNodeWithText("First").assertDoesNotExist()
    composeTestRule.onNodeWithText("Second").performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.match_all_tags)).assertIsSelected()
    composeTestRule.onNodeWithText(activity.getString(R.string.match_any_tag)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch(), query) }
    composeTestRule.onNodeWithText(activity.getString(R.string.apply_tags)).performClick()
    val selected = TagFilter.Selected(setOf(1, 2), matchAny = true)
    composeTestRule.runOnIdle {
      assertEquals(selected, query.filter)
      query = query.copy(text = "Root")
    }
    composeTestRule.onNodeWithText(activity.getString(R.string.match_any_tag)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch("Root", selected.copy(matchAny = false)), query) }
    composeTestRule.onNodeWithText(activity.getString(R.string.match_all_tags_short)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch("Root", selected), query) }
    filters.performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.reset_tags)).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.cancel)).performClick()
    composeTestRule.runOnIdle { assertEquals(selected, query.filter) }
    options.performClick()
    untagged.performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSearch("Root", TagFilter.Untagged), query) }
    val articles = composeTestRule.onNodeWithText(activity.getString(R.string.filter_articles))
    articles.performScrollTo().performClick().assertIsSelected()
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, activity.getString(R.string.with_articles)))
    articles.performClick().assertIsSelected()
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, activity.getString(R.string.without_articles)))
    composeTestRule.onNodeWithText(activity.getString(R.string.with_audio)).performScrollTo().performClick()
    options.performClick()
    untagged.assertDoesNotExist()
    composeTestRule.runOnIdle {
      assertEquals(NoteSearch("Root", TagFilter.Untagged, hasArticles = false, withAudio = true), query)
    }
  }

  @Test
  fun expandsSiblingContextWithoutCountingItAndShowsAllChildrenOnRootHit() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, parentId = root.id, day = null, groupId = null, text = "Match")
    val other = child.copy(id = 3, text = "Other")
    val entries = listOf(NoteWithChildren(root, listOf(child, other)))
    val query = NoteSearch(filter = TagFilter.Untagged)
    var hits by mutableStateOf(setOf(child.id))
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries, query, hits),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        searchQuery = query,
      )
    }
    val count = composeTestRule.onNodeWithText(activity.getString(R.string.search_match_count, 1))
    val sibling = composeTestRule.onNodeWithText(other.text)
    count.assertIsDisplayed()
    composeTestRule.onNodeWithText(child.text).assertExists()
    sibling.assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.show_other_subnotes)).performClick()
    sibling.assertExists()
    count.assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.hide_other_subnotes)).performClick()
    sibling.assertDoesNotExist()
    composeTestRule.runOnIdle { hits = setOf(root.id) }
    sibling.assertExists()
    count.assertIsDisplayed()
  }

  @Test
  fun tagPickerStagesCustomColorUntilDone() {
    val activity = composeTestRule.activity
    val tag = Tag(9, "Project", 0x155588)
    var saved: Pair<Set<Long>, List<NewTag>>? = null
    composeTestRule.setContent {
      TagPickerSheet(
        TagPickerState(root.id, setOf(tag.id), tags = listOf(tag)),
        onSave = { existing, newTags -> saved = existing to newTags },
        onDismiss = {},
      )
    }
    composeTestRule.onNodeWithText(tag.name).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.create_tag)).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.tag_name)).performTextInput("Travel")
    composeTestRule.onNodeWithText(activity.getString(R.string.tag_custom_color)).performScrollTo().performClick()
    composeTestRule.onNodeWithText("HEX").performScrollTo().performTextReplacement("#0D12EF")
    composeTestRule.onNodeWithText(activity.getString(R.string.save_note)).performClick()
    composeTestRule.runOnIdle { assertEquals(null, saved) }
    composeTestRule.onNodeWithText("Travel").assertIsOn().performClick().assertIsOff().performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.tags_done)).performClick()
    composeTestRule.runOnIdle {
      assertEquals(emptySet<Long>() to listOf(NewTag("Travel", 0x0d12ef)), saved)
    }
  }

  @Test
  fun movingSubnoteShowsOnlyEligibleRootsAndDismissalKeepsThePickerOpen() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, parentId = root.id, day = null, groupId = null, text = "Reply")
    val target = root.copy(id = 3, text = "Other note")
    val sibling = child.copy(id = 4, parentId = target.id, text = "Hidden reply")
    val notes = listOf(NoteWithChildren(root, listOf(child)), NoteWithChildren(target, listOf(sibling)))
    var move by mutableStateOf<ParentMoveState?>(null)
    var confirmed: Long? = null
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, notes),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        parentMove = move,
        onParentMove = { action ->
          when (action) {
            is ParentMoveAction.Start -> move = ParentMoveState(action.id, root.id)
            is ParentMoveAction.Select -> move = move?.copy(targetId = action.id)
            ParentMoveAction.Dismiss -> move = move?.copy(targetId = null)
            ParentMoveAction.Cancel -> move = null
            ParentMoveAction.Confirm -> confirmed = move?.targetId
          }
        },
      )
    }

    val menuItem = composeTestRule.onNodeWithText(activity.getString(R.string.move_under_note))
    composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.note_options))[0].performClick()
    menuItem.assertIsNotEnabled()
    composeTestRule.onNodeWithText(activity.getString(R.string.move_to_date)).performClick()
    composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.subnote_options))[0].performClick()
    menuItem.performClick()
    val title = composeTestRule.onNodeWithText(activity.getString(R.string.choose_parent_note))
    title.assertIsDisplayed()
    for (hidden in listOf(root, child, sibling)) composeTestRule.onNodeWithText(hidden.text).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.add_note)).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.next_day)).assertIsEnabled()
    composeTestRule.onNodeWithText(target.text).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.cancel)).performClick()
    title.assertIsDisplayed()
    composeTestRule.onNodeWithText(target.text).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.confirm_note_transfer)).performClick()
    composeTestRule.runOnIdle {
      assertEquals(child.id, move?.id)
      assertEquals(target.id, confirmed)
    }
  }

  @Test
  fun audioMenuActionsOnlyAppearOnTheNoteWithTheRecording() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, text = "Child", groupId = null, day = null, parentId = root.id)
    val rootAudio = VoiceAttachment(UUID.randomUUID().toString(), root.id, 1000)
    val childAudio = VoiceAttachment(UUID.randomUUID().toString(), child.id, 1000)
    var audio by mutableStateOf(mapOf(root.id to rootAudio, child.id to childAudio))
    val actions = mutableListOf<NoteEditorAction.DeleteAudio>()
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(
          listOf(personal), personal, today, today, listOf(NoteWithChildren(root, listOf(child), audio)),
        ),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        onEditorAction = { action ->
          if (action is NoteEditorAction.DeleteAudio) {
            actions.add(action)
            audio = audio - action.audio.noteId
          }
        },
      )
    }

    val rootMenu = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.note_options))
    val childMenu = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.subnote_options))
    val delete = composeTestRule.onNodeWithText(activity.getString(R.string.delete_audio))
    val share = composeTestRule.onNodeWithText(activity.getString(R.string.share_audio))
    rootMenu.performClick()
    share.assertIsDisplayed()
    delete.performClick()
    rootMenu.performClick()
    val move = composeTestRule.onNodeWithText(activity.getString(R.string.move_to_date))
    move.assertIsDisplayed()
    delete.assertDoesNotExist()
    share.assertDoesNotExist()
    move.performClick()
    childMenu.performClick()
    share.assertIsDisplayed()
    delete.performClick()
    childMenu.performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.promote_subnote)).assertIsDisplayed()
    delete.assertDoesNotExist()
    share.assertDoesNotExist()
    val placeholder = activity.getString(R.string.audio_deleted_placeholder)
    composeTestRule.runOnIdle {
      assertEquals(listOf(rootAudio, childAudio).map { NoteEditorAction.DeleteAudio(it, placeholder) }, actions)
    }
  }

  @Test
  fun seekingByTouchPreviewsSilentlyAndPreservesPlaybackState() {
    val activity = composeTestRule.activity
    val app = activity.application as NotesApplication
    val controller = composeTestRule.runOnIdle { app.recording }
    composeTestRule.waitUntil(5_000) { controller.state.value == RecordingState.Idle }
    val player = controller.playback
    val uuid = UUID.randomUUID().toString()
    val files = app.voice.files
    try {
      files.file(uuid, "adts").writeSilentAdts(frames = 2500)
      val audio = VoiceAttachment(uuid, root.id, files.publishFixture(uuid))
      showNotes(listOf(NoteWithChildren(root, emptyList(), mapOf(root.id to audio))))
      val waveform = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.voice_seek), useUnmergedTree = true)
      val play = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.voice_play))

      waveform.performTouchInput { click(center) }
      val halfway = composeTestRule.runOnIdle { checkNotNull(player.state.value) }
      assertEquals(false, halfway.isPlaying)
      assertEquals(audio.durationMs * 0.5, halfway.positionMs.toDouble(), 100.0)
      play.performClick()
      composeTestRule.waitUntil(5_000) { (player.state.value?.positionMs ?: 0L) > halfway.positionMs + 100 }

      waveform.performTouchInput { down(center) }
      val held = composeTestRule.runOnIdle { checkNotNull(player.state.value) }
      assertEquals(false, held.isPlaying)
      waveform.performTouchInput { moveTo(Offset(width * 0.25f, center.y)) }
      composeTestRule.onNodeWithText(durationLabel(audio.durationMs / 4), useUnmergedTree = true).assertIsDisplayed()
      composeTestRule.runOnIdle { assertEquals(held, player.state.value) }
      waveform.performTouchInput { up() }
      composeTestRule.waitUntil(5_000) {
        val current = player.state.value
        current != null && current.isPlaying && current.positionMs in (audio.durationMs / 4 + 100)..<halfway.positionMs
      }

      composeTestRule.onNodeWithContentDescription(activity.getString(R.string.voice_pause)).performClick()
      waveform.performTouchInput {
        down(center)
        moveTo(Offset(width * 0.75f, center.y))
        up()
      }
      val paused = composeTestRule.runOnIdle { checkNotNull(player.state.value) }
      assertEquals(false, paused.isPlaying)
      assertEquals(audio.durationMs * 0.75, paused.positionMs.toDouble(), 100.0)
    } finally {
      composeTestRule.runOnUiThread { player.stop() }
      listOf("adts", "part", "m4a").forEach { files.file(uuid, it).delete() }
    }
  }

  @Test
  fun enablingPrivacyPausesAudioAndOnlyRevealedCardsCanPlay() {
    val activity = composeTestRule.activity
    val app = activity.application as NotesApplication
    val controller = composeTestRule.runOnIdle { app.recording }
    composeTestRule.waitUntil(5_000) { controller.state.value == RecordingState.Idle }
    val uuid = UUID.randomUUID().toString()
    val files = app.voice.files
    try {
      files.file(uuid, "adts").writeSilentAdts(frames = 2500)
      val audio = VoiceAttachment(uuid, root.id, files.publishFixture(uuid))
      val entry = NoteWithChildren(root, emptyList(), mapOf(root.id to audio))
      var privateMode by mutableStateOf(false)
      composeTestRule.setContent {
        MainScreen(
          uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, listOf(entry)),
          onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
          privateMode = privateMode, onPrivateModeChange = { privateMode = it },
        )
      }
      val play = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.voice_play))
      val seek = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.voice_seek), useUnmergedTree = true)
      val hidden = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.voice_hidden), useUnmergedTree = true)
      val total = composeTestRule.onNodeWithText(durationLabel(audio.durationMs), useUnmergedTree = true)
      total.assertIsDisplayed()
      play.performClick()
      composeTestRule.waitUntil(5_000) { (controller.playback.state.value?.positionMs ?: 0L) >= 1_000L }
      total.assertDoesNotExist()
      composeTestRule.onNodeWithContentDescription(activity.getString(R.string.private_mode)).performClick().assertIsOn()
      hidden.assertIsDisplayed()
      seek.assertDoesNotExist()
      play.assertDoesNotExist()
      val paused = composeTestRule.runOnIdle { checkNotNull(controller.playback.state.value) }
      assertEquals(uuid, paused.uuid)
      assertEquals("Enabling private mode should pause playback", false, paused.isPlaying)

      hidden.performTouchInput { click(Offset(width - 24.dp.toPx(), center.y)) }
      hidden.assertDoesNotExist()
      composeTestRule.onNodeWithText(durationLabel(paused.positionMs), useUnmergedTree = true).assertIsDisplayed()
      val progress = ProgressBarRangeInfo(paused.positionMs.toFloat() / audio.durationMs, 0f..1f)
      composeTestRule.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, progress), useUnmergedTree = true,
      ).assertIsDisplayed()
      play.performClick()
      composeTestRule.waitUntil(5_000) { (controller.playback.state.value?.positionMs ?: 0L) > paused.positionMs }
      composeTestRule.onNodeWithText(root.text, useUnmergedTree = true).performTouchInput { click() }
      hidden.assertIsDisplayed()
      seek.assertDoesNotExist()
      play.assertDoesNotExist()
      composeTestRule.runOnIdle {
        assertEquals("Hiding the revealed note should pause playback", false, controller.playback.state.value?.isPlaying)
      }
    } finally {
      composeTestRule.runOnUiThread { controller.playback.stop() }
      listOf("adts", "part", "m4a").forEach { files.file(uuid, it).delete() }
    }
  }

  @Test
  fun captionlessNotesRetainDurationAndIdentityInSelectionAndReorderModes() {
    val parent = root.copy(text = "")
    val child = parent.copy(id = 2, parentId = parent.id, day = null, groupId = null)
    val entries = listOf(NoteWithChildren(parent, listOf(child), mapOf(
      parent.id to VoiceAttachment(UUID.randomUUID().toString(), parent.id, 154_000),
      child.id to VoiceAttachment(UUID.randomUUID().toString(), child.id, 3_661_000),
    )))
    var selection by mutableStateOf<NoteSelectionState?>(NoteSelectionState())
    var reorder by mutableStateOf<NoteReorderState?>(null)
    val toggled = mutableListOf<Long>()
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {}, onSelectDay = {}, onShiftDay = {}, onShowToday = {},
        selectionState = selection, reorderState = reorder,
        onSelectionAction = { if (it is NoteSelectionAction.Toggle) toggled.add(it.id) },
      )
    }
    val rootSummary = composeTestRule.onNodeWithText("🎙 02:34")
    val childSummary = composeTestRule.onNodeWithText("🎙 61:01")
    rootSummary.performClick()
    childSummary.performClick()
    composeTestRule.runOnIdle {
      assertEquals(listOf(parent.id, child.id), toggled)
      selection = null
      reorder = NoteReorderState()
    }
    rootSummary.assertIsDisplayed()
    childSummary.assertDoesNotExist()
    composeTestRule.runOnIdle { reorder = NoteReorderState(parentId = parent.id) }
    childSummary.assertIsDisplayed()
  }

  @Test
  fun showsSelectionControlsAndMakesNotesAndSubnotesToggleable() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, text = "Child note", groupId = null, day = null, parentId = root.id)
    val entries = listOf(NoteWithChildren(root, listOf(child)))
    var selection by mutableStateOf<NoteSelectionState?>(null)
    val actions = mutableListOf<NoteSelectionAction>()

    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        selectionState = selection,
        onSelectionAction = { actions.add(it) },
      )
    }

    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.more_options)).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.select_notes)).performClick()
    composeTestRule.runOnIdle {
      assertEquals(listOf(NoteSelectionAction.Start), actions)
      selection = NoteSelectionState()
    }

    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.add_note)).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.add_subnote)).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.edit_note)).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.edit_subnote)).assertDoesNotExist()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.select_all)).assertIsDisplayed()
    val menu = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.more_options))
    menu.assertIsNotEnabled()

    val rootCard = composeTestRule.onNodeWithText(root.text)
    val rootBounds = rootCard.fetchSemanticsNode().boundsInRoot
    val textTop = composeTestRule.onNodeWithText(root.text, useUnmergedTree = true)
      .fetchSemanticsNode().boundsInRoot.top
    rootCard.performTouchInput {
      click(Offset(center.x, textTop - rootBounds.top - 8.dp.toPx()))
    }

    val childCard = composeTestRule.onNodeWithText(child.text)
    val childBounds = childCard.fetchSemanticsNode().boundsInRoot
    assertTrue(rootBounds.bottom <= childBounds.top)
    val listLeft = composeTestRule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot.left
    childCard.assertIsOff().performTouchInput {
      val childSurfaceLeft = listLeft + 2 * 16.dp.roundToPx()
      click(Offset(childSurfaceLeft - childBounds.left + 4.dp.toPx(), center.y))
    }
    composeTestRule.runOnIdle {
      assertEquals(
        listOf(NoteSelectionAction.Start, NoteSelectionAction.Toggle(root.id), NoteSelectionAction.Toggle(child.id)),
        actions,
      )
      selection = NoteSelectionState(setOf(child.id))
    }
    childCard.assertIsOn()
    rootCard.assertIsOff()
    menu.performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.export_selected_notes)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSelectionAction.Export, actions.last()) }
    menu.performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.delete_note)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSelectionAction.RequestDelete, actions.last()) }
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.cancel_note_selection)).performClick()
    composeTestRule.runOnIdle { assertEquals(NoteSelectionAction.Cancel, actions.last()) }
  }

  @Test
  fun selectsNotesByTappingTextAndTogglesVisibilityWithButtonsInPrivateMode() {
    val activity = composeTestRule.activity
    val child = root.copy(id = 2, text = "Child note", groupId = null, day = null, parentId = root.id)
    val entries = listOf(NoteWithChildren(root, listOf(child)))
    val actions = mutableListOf<NoteSelectionAction>()

    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        selectionState = NoteSelectionState(),
        onSelectionAction = { actions.add(it) },
        privateMode = true,
      )
    }

    val hidden = composeTestRule.onAllNodesWithContentDescription(
      activity.getString(R.string.note_text_hidden),
      useUnmergedTree = true,
    )
    val reveal = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.reveal_note_text))
    val hide = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.hide_note_text))
    val rootText = composeTestRule.onNodeWithText(root.text, useUnmergedTree = true)
    val childText = composeTestRule.onNodeWithText(child.text, useUnmergedTree = true)

    hidden.assertCountEquals(2)
    hidden[0].performTouchInput { click(center) }
    hidden[1].performTouchInput { click(center) }
    hidden.assertCountEquals(2)

    reveal.assertCountEquals(2)
    reveal[0].performTouchInput { click(center) }
    rootText.assertIsDisplayed().performTouchInput { click(center) }
    hidden.assertCountEquals(1)
    hide.performTouchInput { click(center) }
    hidden.assertCountEquals(2)

    reveal[1].performTouchInput { click(center) }
    childText.assertIsDisplayed().performTouchInput { click(center) }
    hidden.assertCountEquals(1)
    hide.performTouchInput { click(center) }
    hidden.assertCountEquals(2)

    composeTestRule.runOnIdle {
      val expectedActions = listOf(root.id, child.id, root.id, child.id).map { NoteSelectionAction.Toggle(it) }
      assertEquals(expectedActions, actions)
    }
  }

  @Test
  fun togglesReorderingPreviewAcrossTheCardBodyInPrivateMode() {
    val activity = composeTestRule.activity
    val entries = listOf(
      NoteWithChildren(root, emptyList()),
      NoteWithChildren(root.copy(id = 2, text = "Other note"), emptyList()),
    )
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        reorderState = NoteReorderState(),
        privateMode = true,
      )
    }

    val text = composeTestRule.onNodeWithText(root.text)
    val list = composeTestRule.onNode(hasScrollAction())
    val handle = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.reorder_note))[0]
    val handleInList = handle.fetchSemanticsNode().boundsInRoot.topLeft - list.fetchSemanticsNode().boundsInRoot.topLeft

    text.assertDoesNotExist()
    list.performTouchInput { click(handleInList + Offset(-4.dp.toPx(), 6.dp.toPx())) }
    text.assertIsDisplayed()
    handle.performTouchInput { click(center) }
    text.assertIsDisplayed()
    list.performTouchInput { click(handleInList + Offset(-4.dp.toPx(), 6.dp.toPx())) }
    text.assertDoesNotExist()
  }

  @Test
  fun reordersSubnotesInTheirCardWhileKeepingTheRestOfTheScreen() {
    val activity = composeTestRule.activity
    val child = root.copy(
      id = 2,
      text = "First subnote\nSecond line",
      groupId = null,
      day = null,
      parentId = root.id,
      createdAt = root.createdAt.plusMinutes(1),
    )
    val sibling = child.copy(id = 3, text = "Second subnote", createdAt = root.createdAt.plusMinutes(2))
    val otherParent = root.copy(id = 4, text = "Other parent", createdAt = root.createdAt.plusHours(1))
    val otherChild = child.copy(
      id = 5,
      text = "Other subnote",
      parentId = otherParent.id,
      createdAt = otherParent.createdAt,
    )
    val entries = listOf(
      NoteWithChildren(root, listOf(child, sibling)),
      NoteWithChildren(otherParent, listOf(otherChild)),
    )
    var reordering by mutableStateOf<NoteReorderState?>(null)
    val moves = mutableListOf<Pair<Long, Int>>()

    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        reorderState = reordering,
        onStartSubnoteReordering = { reordering = NoteReorderState(parentId = it) },
        onFinishReordering = { reordering = null },
        onMoveNote = { id, offset -> moves.add(id to offset) },
      )
    }

    val collapse = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.collapse_subnotes))[0]
    val menu = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.note_options))[0]
    val copy = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.copy_note_text))[0]
    val rootText = composeTestRule.onNodeWithText(root.text)
    val childText = composeTestRule.onNodeWithText(child.text)
    val rootTop = rootText.fetchSemanticsNode().boundsInRoot.top
    assertTrue(menu.fetchSemanticsNode().boundsInRoot.right <= copy.fetchSemanticsNode().boundsInRoot.left)
    menu.performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.reorder_notes)).performClick()

    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.previous_day)).assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.add_note)).assertIsDisplayed()
    composeTestRule.onNodeWithText(activity.getString(R.string.default_group_name)).assertIsSelected()
    rootText.assertIsDisplayed()
    assertEquals(rootTop, rootText.fetchSemanticsNode().boundsInRoot.top, 0.5f)
    composeTestRule.onNodeWithText("01:23", useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("01:24", useUnmergedTree = true).assertDoesNotExist()
    composeTestRule.onNodeWithText("01:25", useUnmergedTree = true).assertDoesNotExist()
    val layouts = mutableListOf<TextLayoutResult>()
    childText.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    assertEquals(1, layouts.single().lineCount)
    composeTestRule.onNodeWithText(sibling.text).assertIsDisplayed()
    val handles = composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.reorder_subnote))
    handles.assertCountEquals(2)
    val first = handles[0]
    val travel = handles[1].fetchSemanticsNode().boundsInRoot.center.y - first.fetchSemanticsNode().boundsInRoot.center.y
    first.performTouchInput {
      down(center)
      moveTo(center + Offset(0f, travel / 2))
      moveTo(center + Offset(0f, travel))
      up()
    }
    composeTestRule.runOnIdle { assertEquals(listOf(child.id to 1), moves) }

    val list = composeTestRule.onNode(hasScrollAction())
    list.performScrollToNode(hasText(otherChild.text))
    composeTestRule.onNodeWithText(otherChild.text).assertIsDisplayed()
    list.performScrollToNode(hasText(root.text))
    val done = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.finish_reordering))
    done.performClick()
    handles.assertCountEquals(0)
    composeTestRule.onNodeWithText("01:24", useUnmergedTree = true).assertIsDisplayed()
    collapse.performClick()
    menu.performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.reorder_notes)).performClick()
    childText.assertIsDisplayed()
    done.performClick()
    childText.assertDoesNotExist()
  }

  @Test
  fun dropsCardAcrossTwoNeighborsAndIgnoresCancelledDrag() {
    val activity = composeTestRule.activity
    val moveNote = activity.getString(R.string.reorder_note)
    val child = root.copy(id = 4, text = "Child note", groupId = null, day = null, parentId = root.id)
    val multilineNote = root.copy(id = 2, text = "A taller note\nSecond line\nThird line")
    val entries = listOf(
      NoteWithChildren(root, listOf(child)),
      NoteWithChildren(multilineNote, emptyList()),
      NoteWithChildren(root.copy(id = 3, text = "Last note"), emptyList()),
    )
    val moves = mutableListOf<Pair<Long, Int>>()

    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, entries),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        reorderState = NoteReorderState(),
        onMoveNote = { id, offset -> moves.add(id to offset) },
      )
    }

    composeTestRule.onNodeWithText(child.text).assertDoesNotExist()
    val layouts = mutableListOf<TextLayoutResult>()
    composeTestRule.onNodeWithText(multilineNote.text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
      it(layouts)
    }
    assertEquals(1, layouts.single().lineCount)

    val handles = composeTestRule.onAllNodesWithContentDescription(moveNote)
    val first = handles[0]
    val last = handles[2]
    first.assertIsDisplayed()
    last.assertIsDisplayed()
    val travel = last.fetchSemanticsNode().boundsInRoot.center.y - first.fetchSemanticsNode().boundsInRoot.center.y

    first.performTouchInput {
      down(center)
      moveTo(center + Offset(0f, travel / 2))
      moveTo(center + Offset(0f, travel))
      cancel()
    }
    composeTestRule.runOnIdle { assertEquals(emptyList<Pair<Long, Int>>(), moves) }

    first.performTouchInput {
      down(center)
      moveTo(center + Offset(0f, travel / 2))
      moveTo(center + Offset(0f, travel))
      up()
    }
    composeTestRule.runOnIdle { assertEquals(listOf(root.id to 2), moves) }
  }

  @Test
  fun switchesDayAndGroupAndConfirmsCurrentCalendarSelection() {
    val activity = composeTestRule.activity
    val yesterday = today.minusDays(1)
    var calendarSelection: LocalDate? = null

    composeTestRule.setContent {
      var day by remember { mutableStateOf(today) }
      var group by remember { mutableStateOf(personal) }
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal, work), group, day, today, emptyList()),
        onSelectGroup = { group = if (it == work.id) work else personal },
        onSelectDay = {
          calendarSelection = it
          day = it
        },
        onShiftDay = { day = day.plusDays(it) },
        onShowToday = { day = today },
        observeNoteDays = { groupId -> flowOf(if (groupId == work.id) setOf(yesterday) else emptySet()) },
      )
    }

    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.next_day)).assertIsEnabled()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.previous_day)).performClick()
    composeTestRule.onNodeWithText("Work").performClick()
    composeTestRule.onNodeWithText("Work").assertIsSelected()

    composeTestRule.onNodeWithText(dateLabel(yesterday)).performClick()
    val hasNotes = SemanticsMatcher.expectValue(
      SemanticsProperties.StateDescription,
      activity.getString(R.string.calendar_day_has_notes),
    )
    composeTestRule.onNode(hasNotes).assertIsSelected()
    composeTestRule.onNodeWithText(activity.getString(R.string.confirm_day)).performClick()
    composeTestRule.runOnIdle { assertEquals(yesterday, calendarSelection) }

    composeTestRule.onNodeWithText(activity.getString(R.string.today)).performClick()
    composeTestRule.onNodeWithText(dateLabel(today)).assertIsDisplayed()
    composeTestRule.onNodeWithText("Work").assertIsSelected()
  }

  @Test
  fun selectsADayInTheNextYearAndStepsForward() {
    val activity = composeTestRule.activity
    val lastDay = LocalDate.of(2026, 12, 31)
    val nextDay = lastDay.plusDays(1)
    composeTestRule.setContent {
      var day by remember { mutableStateOf(lastDay) }
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, day, lastDay, emptyList()),
        onSelectGroup = {},
        onSelectDay = { day = it },
        onShiftDay = { day = day.plusDays(it) },
        onShowToday = { day = lastDay },
        observeNoteDays = { flowOf(setOf(nextDay)) },
      )
    }

    composeTestRule.onNodeWithText(dateLabel(lastDay)).performClick()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.next_month)).performClick()
    composeTestRule.onNode(SemanticsMatcher.expectValue(
      SemanticsProperties.StateDescription,
      activity.getString(R.string.calendar_day_has_notes),
    )).performClick()
    composeTestRule.onNodeWithText(activity.getString(R.string.confirm_day)).performClick()
    composeTestRule.onNodeWithText(dateLabel(nextDay)).assertIsDisplayed()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.next_day)).performClick()
    composeTestRule.onNodeWithText(dateLabel(nextDay.plusDays(1))).assertIsDisplayed()
  }

  @Test
  fun selectingOverflowGroupKeepsSearchOpenWithoutRefocusingTheField() {
    val groups = listOf(personal, work) + (3L..5L).map { id ->
      Group(id = id, name = "Group $id", iconKey = "home", sortOrder = id)
    }
    val query = NoteSearch("Root")
    composeTestRule.setContent {
      var group by remember { mutableStateOf(personal) }
      MainScreen(
        uiState = MainScreenUiState.Content(groups, group, today, today, emptyList(), query),
        searchQuery = query,
        onSelectGroup = { id -> group = groups.first { it.id == id } },
        onSelectDay = {}, onShiftDay = {}, onShowToday = {},
      )
    }

    val field = composeTestRule.onNode(hasSetTextAction() and hasText(query.text))
    field.assertIsFocused().performImeAction()
    composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.more_groups)).performClick()
    composeTestRule.onNodeWithText("Group 5").performClick()
    composeTestRule.onNodeWithText("Group 5").assertIsSelected()
    field.assertIsNotFocused()
    field.performClick().assertIsFocused()
  }

  @Test
  fun switchesOverflowGroupsFromTheFourthTab() {
    val more = composeTestRule.activity.getString(R.string.more_groups)
    val allGroups = listOf(personal, work) + (3L..5L).map { id ->
      Group(id = id, name = "Group $id", iconKey = "home", sortOrder = id)
    }
    var groups by mutableStateOf(allGroups.take(4))

    composeTestRule.setContent {
      var group by remember { mutableStateOf(personal) }
      MainScreen(
        uiState = MainScreenUiState.Content(groups, group, today, today, emptyList()),
        onSelectGroup = { id -> group = groups.first { it.id == id } },
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
      )
    }

    composeTestRule.onNodeWithText("Group 4").assertIsDisplayed()
    composeTestRule.onNodeWithText(more).assertDoesNotExist()

    composeTestRule.runOnIdle { groups = allGroups }
    composeTestRule.onNodeWithText("Group 4").assertDoesNotExist()
    composeTestRule.onNodeWithText(more).performClick()
    composeTestRule.onNodeWithText("Group 4").assertIsDisplayed()
    composeTestRule.onNodeWithText("Group 5").performClick()
    composeTestRule.onNodeWithText("Group 5").assertIsSelected().performClick()
    composeTestRule.onNodeWithText("Group 4").performClick()
    composeTestRule.onNodeWithText("Group 4").assertIsSelected()

    composeTestRule.onNodeWithText("Work").performClick()
    composeTestRule.onNodeWithText("Work").assertIsSelected()
    composeTestRule.onNodeWithText(more).assertIsDisplayed()
  }

  @Test
  fun scrollsToLastCardAboveGroupBar() {
    val notes = List(30) { index ->
      NoteWithChildren(root.copy(id = index + 1L, text = "Note ${index + 1}"), emptyList())
    }
    val lastText = notes.last().note.text

    showNotes(notes)

    composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(lastText))
    composeTestRule.onNodeWithText(lastText).assertIsDisplayed()
  }

  @Test
  fun editorInsertsFutureDateAndResumesTypingAfterIt() {
    val activity = composeTestRule.activity
    val day = LocalDate.of(2026, 12, 31)
    var draft by mutableStateOf(NoteDraft(personal.id, day, text = "Due then."))
    var picker by mutableStateOf<EditorPicker?>(null)
    composeTestRule.setContent {
      val state = NoteEditorState(draft = draft)
      Column {
        NoteEditor(
          draft, state,
          onAction = { if (it is NoteEditorAction.ChangeText) draft = draft.copy(text = it.text) },
          today = day,
          picker = picker,
          onDismissPicker = { picker = null },
        )
        NoteEditorActionBar(state, onAction = {}, onPick = { picker = it })
      }
    }

    val field = composeTestRule.onNode(hasSetTextAction())
    field.performTextInputSelection(TextRange(4, 8))
    val insert = activity.getString(R.string.insert_date)
    composeTestRule.onNodeWithContentDescription(insert).performClick()
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.next_month)).performClick()
    val days = composeTestRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
    days[0].performClick()
    composeTestRule.onNodeWithText(insert).performClick()
    field.assertIsFocused().performTextInput("!")
    composeTestRule.runOnIdle {
      assertEquals("Due 2027-01-01!.", draft.text)
      assertEquals(day, draft.day)
    }
  }

  @Test
  fun editorTimePickerDefaultsToNowAndRestoresSelectionAfterCancel() {
    val activity = composeTestRule.activity
    var draft by mutableStateOf(NoteDraft(personal.id, today, text = "At noon."))
    var picker by mutableStateOf<EditorPicker?>(null)
    composeTestRule.setContent {
      val state = NoteEditorState(draft = draft)
      Column {
        NoteEditor(
          draft, state,
          onAction = { if (it is NoteEditorAction.ChangeText) draft = draft.copy(text = it.text) },
          today = today, picker = picker, onDismissPicker = { picker = null },
        )
        NoteEditorActionBar(state, onAction = {}, onPick = { picker = it })
      }
    }

    val field = composeTestRule.onNode(hasSetTextAction())
    field.performTextInputSelection(TextRange(3, 7))
    val insert = activity.getString(R.string.insert_time)
    val button = composeTestRule.onNodeWithContentDescription(insert)
    button.performClick()
    composeTestRule.onNode(hasText(activity.getString(R.string.cancel)) and hasAnyAncestor(isDialog()))
      .assertIsDisplayed().performClick()
    composeTestRule.runOnIdle { assertEquals("At noon.", draft.text) }
    val before = LocalTime.now().format(clockFormat)
    button.performClick()
    composeTestRule.onNodeWithText(insert).performClick()
    val after = LocalTime.now().format(clockFormat)
    field.assertIsFocused().performTextInput("!")
    composeTestRule.runOnIdle {
      assertTrue(draft.text in listOf("At $before!.", "At $after!."))
    }
  }

  @Test
  fun longPressOnEditorActionsShowsLabelsWithoutSavingOrCancelling() {
    val state = NoteEditorState(draft = NoteDraft(personal.id, today, text = "Note"))
    val actions = mutableListOf<NoteEditorAction>()
    composeTestRule.setContent {
      NoteEditorActionBar(state, onAction = { actions.add(it) }, onPick = { error("Unexpected picker") })
    }

    for (labelId in listOf(R.string.insert_date, R.string.insert_time, R.string.cancel, R.string.save_note)) {
      val label = composeTestRule.activity.getString(labelId)
      composeTestRule.onNodeWithContentDescription(label).performTouchInput { longClick() }
      composeTestRule.onNodeWithText(label).assertIsDisplayed()
    }
    composeTestRule.runOnIdle { assertTrue(actions.isEmpty()) }
  }

  @Test
  fun editorBarKeepsCancelAndSaveFixedWhileOtherActionsScroll() {
    val activity = composeTestRule.activity
    val draft = NoteDraft(personal.id, today)
    var state by mutableStateOf(NoteEditorState(draft = draft))
    val actions = mutableListOf<NoteEditorAction>()
    composeTestRule.setContent {
      NoteEditorActionBar(state, { actions.add(it) }, onPick = {}, modifier = Modifier.width(280.dp)) {
        repeat(10) { index ->
          IconButton(onClick = {}) { Text("Action $index") }
        }
      }
    }

    val cancel = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.cancel))
    val save = composeTestRule.onNodeWithContentDescription(activity.getString(R.string.save_note))
    save.assertIsNotEnabled()
    val cancelBounds = cancel.fetchSemanticsNode().boundsInRoot
    val saveBounds = save.fetchSemanticsNode().boundsInRoot
    assertTrue(cancelBounds.right <= saveBounds.left)
    composeTestRule.onNodeWithText("Action 9").performScrollTo().assertIsDisplayed()
    assertEquals(cancelBounds, cancel.fetchSemanticsNode().boundsInRoot)
    assertEquals(saveBounds, save.fetchSemanticsNode().boundsInRoot)

    cancel.performClick()
    composeTestRule.runOnIdle { state = state.copy(draft = draft.copy(text = "Note")) }
    save.performClick()
    composeTestRule.runOnIdle {
      assertEquals(listOf(NoteEditorAction.Cancel, NoteEditorAction.Save), actions)
      state = state.copy(isWriting = true)
    }
    cancel.assertIsNotEnabled()
    save.assertIsNotEnabled()
  }

  @Test
  fun addingWhileScrolledRevealsTheEditorAndKeepsTheSavedCardVisible() {
    val activity = composeTestRule.activity
    val initialNotes = List(30) { index ->
      NoteWithChildren(root.copy(id = index + 1L, text = "Note " + (index + 1)), emptyList())
    }
    var notes by mutableStateOf(initialNotes)
    var savedNote: NoteWithChildren? = null
    val savedText = "First line\nSecond line"

    composeTestRule.setContent {
      var editorState by remember { mutableStateOf(NoteEditorState()) }
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, notes),
        editorState = editorState,
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
        onEditorAction = { action ->
          when (action) {
            NoteEditorAction.Add -> {
              editorState = NoteEditorState(draft = NoteDraft(personal.id, today, created = NoteTimestamp.now()))
            }
            is NoteEditorAction.ChangeText -> {
              editorState = editorState.copy(draft = editorState.draft?.copy(text = action.text))
            }
            NoteEditorAction.Save -> {
              val note = root.copy(id = 31L, text = checkNotNull(editorState.draft).text)
              savedNote = NoteWithChildren(note, emptyList())
              editorState = NoteEditorState(savedRootNoteId = note.id)
            }
            is NoteEditorAction.SavedNoteShown -> editorState = NoteEditorState()
            else -> Unit
          }
        },
      )
    }

    composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(initialNotes.last().note.text))
    composeTestRule.onNodeWithContentDescription(activity.getString(R.string.add_note)).performClick()

    val field = composeTestRule.onNode(hasSetTextAction())
    val save = composeTestRule.onNodeWithText(activity.getString(R.string.save_note))
    field.assertIsDisplayed().assertIsFocused()
    save.assertIsNotEnabled()
    field.performTextInput(savedText)
    save.assertIsDisplayed().performClick()
    composeTestRule.runOnIdle {
      // Room may emit the new list only after the editor has closed and the list has been laid out again.
      notes = listOf(checkNotNull(savedNote)) + initialNotes
    }
    composeTestRule.onNodeWithText(savedText).assertIsDisplayed()
  }

  private fun showNotes(notes: List<NoteWithChildren>) {
    composeTestRule.setContent {
      MainScreen(
        uiState = MainScreenUiState.Content(listOf(personal), personal, today, today, notes),
        onSelectGroup = {},
        onSelectDay = {},
        onShiftDay = {},
        onShowToday = {},
      )
    }
  }

  private fun dateLabel(day: LocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
      .withLocale(composeTestRule.activity.resources.configuration.locales[0])
      .format(day)
}
