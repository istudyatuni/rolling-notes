package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.R
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArticleSettingsTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun qualityRangeAndDefaultAreValidatedTogether() {
    val defaults = ArticleSettings()
    assertEquals(40..95, defaults.qualityRange)
    assertEquals(80, defaults.quality)
    assertEquals(8_000_000L, defaults.maxPixels)
    assertNull(defaults.updated(mapOf(ArticleOption.QualityMax to 79)))
    assertNull(defaults.updated(mapOf(ArticleOption.QualityMin to 80, ArticleOption.QualityMax to 80)))
    assertNull(defaults.updated(mapOf(ArticleOption.ImageCount to 256)))
    assertNull(defaults.updated(mapOf(ArticleOption.TimeoutSeconds to 0)))
    val settings = checkNotNull(defaults.updated(mapOf(
      ArticleOption.QualityMin to 0, ArticleOption.QualityMax to 100, ArticleOption.QualityDefault to 100,
      ArticleOption.Megapixels to 12,
    )))
    assertEquals(0..100, settings.qualityRange)
    assertEquals(100, settings.quality)
    assertEquals(12_000_000L, settings.maxPixels)
    assertNotNull(settings.updated(mapOf(ArticleOption.QualityDefault to 0)))
  }

  @Test fun settingsApplyToEveryRequestAndLimitUniqueImagesBeforeDownloading() {
    val urls = mutableListOf<String>()
    val html = """<article><p>${"Some text. ".repeat(100)}</p>
      <img src="/1"><img src="/1"><img src="/2"></article>"""
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      assertEquals(TimeUnit.SECONDS.toNanos(37), chain.call().timeout().timeoutNanos())
      assertEquals(37_000, chain.readTimeoutMillis())
      val path = chain.request().url.encodedPath
      urls.add(path)
      val response = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK")
      when (path) {
        "/start" -> response.code(302).header("Location", "/page").body("".toResponseBody())
        "/page" -> response.code(200).body(html.toResponseBody())
        "/1" -> response.code(200).body("<svg/>".toResponseBody())
        else -> error(path)
      }.build()
    }.build()
    val downloader = ArticleDownloader(client)
    fun download(redirects: Int) = runBlocking {
      val settings = checkNotNull(ArticleSettings().updated(mapOf(
        ArticleOption.TimeoutSeconds to 37, ArticleOption.Redirects to redirects, ArticleOption.ImageCount to 1,
      )))
      downloader.download("https://example.org/start".toHttpUrl(), folder.newFolder(), settings = settings)
    }
    val issue = assertThrows(DownloadFailure::class.java) { download(0) }.issue
    assertEquals(R.string.download_redirect_limit, issue.reason)
    assertEquals(0, issue.limit)
    assertEquals(listOf("/start"), urls)
    urls.clear()
    val article = download(1)
    assertEquals(listOf("/start", "/page", "/1"), urls)
    assertEquals(1, article.savedImages)
    val missing = article.failedImages.single()
    assertEquals("https://example.org/2", missing.source)
    assertEquals(DownloadIssue(R.string.download_image_count_limit, limit = 1), missing.issue)
  }

  @Test fun pageArticleAndImageLimitsAreIndependentAndOldDownloadsStayReadable() {
    val image = "GIF89a".toByteArray().copyOf(5 * MIB + 1)
    val page = """<article><p>${"Some text. ".repeat(100)}</p><img src="/image"></article>"""
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val body = when (chain.request().url.encodedPath) {
        "/large" -> ByteArray(MIB + 1).toResponseBody()
        "/page" -> page.toResponseBody()
        else -> image.toResponseBody()
      }
      Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK").code(200).body(body).build()
    }.build()
    val downloader = ArticleDownloader(client)
    fun download(path: String, vararg changes: Pair<ArticleOption, Int>, directory: java.io.File = folder.newFolder()) =
      runBlocking {
        val settings = checkNotNull(ArticleSettings().updated(changes.toMap()))
        downloader.download("https://example.org/$path".toHttpUrl(), directory, settings = settings)
      }
    val issue = assertThrows(DownloadFailure::class.java) { download("large", ArticleOption.PageMiB to 1) }.issue
    assertEquals(DownloadIssue(R.string.download_page_limit, limit = 1), issue)
    val article = download("page", ArticleOption.ArticleMiB to 5, ArticleOption.ImageMiB to 6)
    assertEquals(DownloadIssue(R.string.download_article_limit, limit = 5), article.failedImages.single().issue)
    val smaller = download("page", ArticleOption.ImageMiB to 2)
    assertEquals(DownloadIssue(R.string.download_image_limit, limit = 2), smaller.failedImages.single().issue)
    val directory = folder.newFolder()
    assertEquals(1, download("page", ArticleOption.ImageMiB to 6, directory = directory).savedImages)
    val (type, stream) = checkNotNull(openArticleImage(directory.resolve("0")))
    stream.close()
    assertEquals("image/gif", type)
  }
}
