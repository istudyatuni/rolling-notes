package io.github.istudyatuni.notes

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.rolling_notes_ffi.extractArticle

class ArticleLinkTest {
  @Test
  fun articleLinksAndContentsShareTheSameTargetWithoutOverwritingGeneratedIds() {
    val article = extractArticle("""
      <article><p>${"Some text about the author. ".repeat(40)}
        <a href="#section-0">Next</a> <a href="/post#A&amp;B">Details</a>
        <a href="https://example.org/other#section-0">Other article</a></p>
        <h2>First</h2><h2 id="section-0">Second</h2><h3 id="A&amp;B">Third</h3>
      </article>
    """.trimIndent(), "https://example.org/post", 60u)
    val reader = prepareReaderContent(article.html)
    assertEquals(listOf("section-0", "ref-section-0", "ref-A&B"), reader.headings.map { it.anchor })
    assertTrue(reader.html.contains("""<a href="#ref-section-0">Next</a>"""))
    assertTrue(reader.html.contains("""<h2 id="section-0">First</h2>"""))
    assertTrue(reader.html.contains("""<h2 id="ref-section-0">Second</h2>"""))
    assertTrue(reader.html.contains("""<h3 id="ref-A&amp;B">Third</h3>"""))
    assertTrue(reader.html.contains("""<a href="https://example.org/other#section-0">"""))
  }

  @Test
  fun copiedFragmentsUseThePublicArticleAddress() {
    val article = "https://example.org/post?v=1#start".toHttpUrl()
    val local = "https://articles.invalid/article.html#ref-%D0%AF".toHttpUrl()
    assertEquals("https://example.org/post?v=1#%D0%AF", articleLinkUrl(article, local).toString())
    val external = "https://example.org/other#ref-note".toHttpUrl()
    assertEquals(external, articleLinkUrl(article, external))
  }

  @Test
  fun marksTheAvatarBesideALinkLabelAfterArticleExtraction() {
    val article = extractArticle("""
      <article><p>${"Some text about the author. ".repeat(40)}
        <a class="github-user " href="https://github.com/m-ou-se">
          <img alt="m-ou-se's github avatar" class="gh-avatar" src="https://github.com/m-ou-se.png">
          <span>m-ou-se</span>
        </a>
      </p></article>
    """.trimIndent(), "https://example.org/post", 60u)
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
