package io.github.istudyatuni.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class ArticleLinkTest {
  @Test
  fun previewKeepsLinksUpToTheLimitAndIncludesTheEllipsisInTheLimit() {
    val link = "https://example.com/".padEnd(120, 'a')
    assertEquals(link, articleLinkPreview(link))
    assertEquals(link.take(119) + "…", articleLinkPreview("$link?query=42#part"))
  }

  @Test
  fun previewKeepsTheLastUnicodeCodePointIntact() {
    val prefix = "https://example.com/#".padEnd(118, 'a')
    assertEquals("${prefix}📙…", articleLinkPreview("${prefix}📙chapter"))
  }
}
