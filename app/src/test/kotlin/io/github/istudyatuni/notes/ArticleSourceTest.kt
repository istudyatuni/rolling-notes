package io.github.istudyatuni.notes

import androidx.compose.ui.text.SpanStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ArticleSourceTest {
  @Test
  fun findsLiteralTextAcrossBlocksIgnoringCase() {
    val html = "a".repeat(SOURCE_BLOCK_SIZE - 2) + "Те.Ст + те.ст"
    val matches = articleSourceMatches(html, "те.ст")
    assertEquals(2, matches.size)
    assertEquals(SOURCE_BLOCK_SIZE - 2, matches[0])
    assertEquals(SOURCE_BLOCK_SIZE + 6, matches[1])
    assertEquals(0, articleSourceMatches(html, "те*ст").size)
    assertEquals(0, articleSourceMatches(html, "").size)
  }

  @Test
  fun highlightsOnlyTheMatchedTextOnBothSidesOfABlockBoundary() {
    val match = SOURCE_BLOCK_SIZE - 2
    val html = "a".repeat(match) + "📙Текст и ещё текст"
    val highlight = SpanStyle()
    val first = highlightedSourceBlock(html, 0, match, 7, highlight).spanStyles.single()
    val second = highlightedSourceBlock(html, 1, match, 7, highlight).spanStyles.single()
    assertEquals(match, first.start)
    assertEquals(SOURCE_BLOCK_SIZE, first.end)
    assertEquals(0, second.start)
    assertEquals(5, second.end)
  }

  @Test
  fun longSourceKeepsUnicodeCharactersIntactAcrossBlocks() {
    val first = "a".repeat(SOURCE_BLOCK_SIZE - 1) + "📙"
    val middle = "b".repeat(SOURCE_BLOCK_SIZE - 1)
    val last = "<p>Конец</p>"
    val html = first + middle + last
    assertEquals(first, articleSourceBlock(html, 0))
    assertEquals(middle, articleSourceBlock(html, 1))
    assertEquals(last, articleSourceBlock(html, 2))
  }
}
