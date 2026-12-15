package io.github.istudyatuni.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.rolling_notes_ffi.extractArticle

class ArticleLinkTest {
  @Test
  fun marksTheAvatarBesideALinkLabelAfterArticleExtraction() {
    val article = extractArticle("""
      <article><p>${"Some text about the author. ".repeat(40)}
        <a class="github-user " href="https://github.com/m-ou-se">
          <img alt="m-ou-se's github avatar" class="gh-avatar" src="https://github.com/m-ou-se.png">
          <span>m-ou-se</span>
        </a>
      </p></article>
    """.trimIndent(), "https://example.org/post")
    val html = markInlineImages(article.html)
    assertTrue(html.contains("""<a href="https://github.com/m-ou-se">"""))
    assertTrue(html.contains("""<img class="inline" src="images/0" alt="m-ou-se's github avatar">"""))
    assertTrue(html.contains("m-ou-se\n"))
  }

  @Test
  fun onlyMarksImagesSharingALinkWithText() {
    val image = """<img src="images/0" alt="A large photo">"""
    val link = """<a href="https://example.org/view">"""
    val illustrations = """
      <figure>$link
        $image
      </a><figcaption>A photo</figcaption></figure>
      <p>Text $image</p>
      $link$image<br>View photo</a>
      $link$image$image Gallery</a>
    """.trimIndent()
    assertEquals(illustrations, markInlineImages(illustrations))
    val icon = """<img class="inline" src="images/0" alt="A large photo">"""
    assertEquals("${link}Author $icon</a>", markInlineImages("${link}Author $image</a>"))
  }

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
