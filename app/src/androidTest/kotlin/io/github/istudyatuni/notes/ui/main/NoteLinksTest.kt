package io.github.istudyatuni.notes.ui.main

import io.github.istudyatuni.notes.data.ArticlePreview
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteLinksTest {
  @Test
  fun comparesCanonicalUrlsWithoutChangingTheTextOfLinks() {
    val first = "https://Example.com:443"
    val second = "https://example.com/"
    val links = NoteLinks("$first $second", emptyList())
    assertEquals(listOf(first, second), links.links.map { it.url })
    assertEquals(listOf(second.toHttpUrl()), links.articleUrls)
    assertEquals(mapOf(second.toHttpUrl() to first), links.uncachedUrls)
    val cached = ArticlePreview("a", second.toHttpUrl(), "Title", 42L)
    assertEquals(emptyMap<HttpUrl, String>(), NoteLinks(first, listOf(cached)).uncachedUrls)
  }

  @Test
  fun pickerKeepsTheOriginalSpellingOfUnicodePaths() {
    val url = "https://example.com/статья"
    val encoded = url.toHttpUrl()
    val links = NoteLinks("$url $encoded", emptyList())
    assertEquals(mapOf(encoded to url), links.uncachedUrls)
  }

  @Test
  fun keepsDistinctProtocolsPathsAndQueriesInTextOrder() {
    val urls = listOf(
      "http://example.com/post", "https://example.com/post", "https://example.com/post/",
      "https://example.com/post?a=1", "https://example.com/post?a=2",
    )
    assertEquals(urls.map { it.toHttpUrl() }, NoteLinks(urls.joinToString(" "), emptyList()).articleUrls)
  }

  @Test
  fun removingTextAfterALinkKeepsItsUrlAndCachedArticle() {
    for (url in listOf("https://example.com/", "https://example.com/post/", "https://example.com/?id=abc==")) {
      for (text in listOf("$url какой-то текст", url)) {
        val links = NoteLinks(text, emptyList())
        assertEquals(url, links.links.single().url)
        assertEquals(listOf(url.toHttpUrl()), links.articleUrls)
        val cached = ArticlePreview("a", url.toHttpUrl(), "Title", 42L)
        assertEquals(listOf(cached.url), NoteLinks(text, listOf(cached)).articleUrls)
      }
    }
  }

  @Test
  fun distinguishesParenthesesInThePathFromSurroundingPunctuation() {
    val url = "https://example.com/wiki/Title_(topic)"
    assertEquals(listOf(url.toHttpUrl()), NoteLinks("($url). Текст", emptyList()).articleUrls)
    assertEquals(listOf(url.toHttpUrl()), NoteLinks(url, emptyList()).articleUrls)
  }

  @Test
  fun recognizesPreviouslyShortenedUrlsWithoutMatchingOtherPaths() {
    val url = "https://example.com/post".toHttpUrl()
    val cached = listOf(ArticlePreview("a", url, "Title", 42L))
    assertEquals(listOf(url), NoteLinks("$url/ текст", cached).articleUrls)
    assertEquals(listOf(url), NoteLinks("$url/", cached).articleUrls)
    assertEquals(listOf("$url/2".toHttpUrl()), NoteLinks("$url/2", cached).articleUrls)
    assertEquals(listOf("$url/".toHttpUrl(), url), NoteLinks("$url/ $url", cached).articleUrls)
    assertEquals(emptyList<HttpUrl>(), NoteLinks("Остался только текст", cached).articleUrls)
  }
}
