package io.github.istudyatuni.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class ArticleSourceTest {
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
