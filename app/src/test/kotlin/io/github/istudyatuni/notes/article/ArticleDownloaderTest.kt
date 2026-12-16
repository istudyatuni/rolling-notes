package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.R
import java.io.File
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArticleDownloaderTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun downloadsOfflineContentWithLocalImagesAndReportsMissingOnes() {
    val directory = folder.newFolder()
    val png = Base64.getDecoder().decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M/wHwAF/gL+XEN9NwAAAABJRU5ErkJggg==",
    )
    val content = """
      <title>Статья для чтения</title>
      <article><p>${"Текст статьи, ещё текст. ".repeat(40)}</p>
      <img src="/photo"><img src="/missing"></article>
    """.trimIndent()
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      assertTrue(request.url.isHttps)
      val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Test")
      when (request.url.encodedPath) {
        "/redirect" -> response.code(302).header("Location", "/read").body("".toResponseBody())
        "/read" -> response.code(200).body(content.toResponseBody("text/html".toMediaType()))
        "/photo" -> response.code(200).body(png.toResponseBody("image/png".toMediaType()))
        else -> response.code(404).body("".toResponseBody())
      }.build()
    }.build()
    val result = runBlocking { ArticleDownloader(client).download("http://example.org/redirect".toHttpUrl(), directory) }
    val page = File(directory, "article.html")
    assertEquals("Статья для чтения", result.title)
    assertEquals(1, result.savedImages)
    assertTrue(result.hadDownloadErrors)
    val failure = result.failedImages.single()
    assertEquals(1, failure.index)
    assertEquals("https://example.org/missing", failure.source)
    assertEquals(R.string.download_http, failure.issue.reason)
    assertEquals("HTTP 404 Test", failure.issue.detail)
    assertTrue(page.readText().contains("images/0"))
    assertArrayEquals(png, File(directory, "0").readBytes())
    assertFalse(File(directory, "1").exists())
    assertEquals(page.length() + png.size, result.size)
  }

  @Test
  fun cachesRemoteAndEmbeddedSvgAsStandaloneImages() {
    val directory = folder.newFolder()
    val svg = """<svg xmlns="http://www.w3.org/2000/svg"><path d="M0 0L1 1"/></svg>"""
    val content = """
      <article><p>${"A paragraph about diagrams. ".repeat(45)}</p>
        <img src="/diagram">
        <svg viewBox="0 0 10 10"><circle r="3"/></svg>
        <img src="data:image/svg+xml,%3Csvg%3E%3Crect/%3E%3C/svg%3E">
        <img src="/chart.svg">
      </article>
    """.trimIndent()
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      val body = when (request.url.encodedPath) {
        "/read" -> content.toResponseBody("text/html".toMediaType())
        "/diagram" -> ("<?xml version='1.0'?>\n<!-- diagram -->" + svg).toResponseBody()
        "/chart.svg" -> "<svg onload='init()'><script>init()</script><text>Chart</text></svg>"
          .toResponseBody("image/svg+xml".toMediaType())
        else -> error("Unexpected request")
      }
      Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200).body(body).build()
    }.build()
    val result = runBlocking {
      ArticleDownloader(client).download("https://example.org/read".toHttpUrl(), directory)
    }
    assertEquals(4, result.savedImages)
    assertFalse(result.hadDownloadErrors)
    val chart = File(directory, "3").readText()
    assertFalse(chart.contains("onload"))
    assertFalse(chart.contains("script"))
    assertFalse(chart.contains("init()"))
    assertEquals(directory.listFiles()!!.sumOf { it.length() }, result.size)
    assertFalse(File(directory, "article.html").readText().contains("<svg"))
    for ((index, element) in listOf("<path", "<circle", "<rect", "<text>Chart</text>").withIndex()) {
      val (type, stream) = requireNotNull(openArticleImage(File(directory, index.toString())))
      assertEquals("image/svg+xml", type)
      val text = stream.bufferedReader().use { it.readText() }
      assertTrue(text.contains(element))
      assertTrue(text.contains("xmlns=\"http://www.w3.org/2000/svg\""))
      if (index == 0) assertEquals(svg, text)
    }
  }

  @Test
  fun distinguishesEmbeddedSvgFailuresFromRemoteOnesWithoutFetchingEmbeddedLinks() {
    val directory = folder.newFolder()
    val content = """
      <article><p>${"A paragraph about diagrams. ".repeat(45)}</p>
        <img src="data:image/svg+xml,%3Csvg%3E%3Cscript/%3E%3Crect/%3E%3C/svg%3E">
        <img src="data:image/svg+xml,%3Csvg%3E%3Cimage%20href='https://example.org/private'/%3E%3C/svg%3E">
        <img src="/broken.svg">
        <img src="/widget.svg">
      </article>
    """.trimIndent()
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      val body = when (request.url.encodedPath) {
        "/read" -> content.toResponseBody("text/html".toMediaType())
        "/broken.svg" -> "<svg><g></svg>".toResponseBody("image/svg+xml".toMediaType())
        "/widget.svg" -> "<svg><foreignObject/></svg>".toResponseBody()
        else -> error("Unexpected request for ${request.url}")
      }
      Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200).body(body).build()
    }.build()
    val failures = runBlocking {
      ArticleDownloader(client).download("https://example.org/read".toHttpUrl(), directory)
    }.failedImages
    val embedded = File(directory, "0").readText()
    assertTrue(embedded.contains("<rect/>"))
    assertFalse(embedded.contains("script"))
    assertEquals(
      listOf(R.string.download_svg_reference, R.string.download_svg_xml, R.string.download_svg_foreign_object),
      failures.map { it.issue.reason },
    )
    assertEquals(listOf(null, "https://example.org/broken.svg", "https://example.org/widget.svg"),
      failures.map { it.source })
    assertEquals("<image href=…>", failures[0].issue.detail)
    assertTrue(failures[1].issue.detail.orEmpty().contains("1:"))
    val invalidCache = File(directory, "1").apply { writeText("<svg><script/><foreignObject/></svg>") }
    assertEquals(null, openArticleImage(invalidCache))
  }

  @Test
  fun downloadsPictureSourcesWithoutRequestingTheJxlFallback() {
    val content = """
      <article><p>${"A paragraph about diagrams. ".repeat(45)}</p>
        <picture>
          <source type="image/jxl" srcset="/unsupported">
          <source type="image/svg+xml" media="(prefers-color-scheme: dark)" srcset="/dark.svg">
          <source type="image/svg+xml" srcset="/default.svg">
          <img src="/fallback.jxl" alt="Diagram">
        </picture>
      </article>
    """.trimIndent()
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      val body = when (val path = request.url.encodedPath) {
        "/read" -> content.toResponseBody("text/html".toMediaType())
        "/default.svg", "/dark.svg" -> "<svg><title>$path</title></svg>".toResponseBody("image/svg+xml".toMediaType())
        else -> error("Unexpected request for $path")
      }
      Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200).body(body).build()
    }.build()
    val directory = folder.newFolder()
    val result = runBlocking {
      ArticleDownloader(client).download("https://example.org/read".toHttpUrl(), directory)
    }
    assertTrue(result.failedImages.isEmpty())
    assertFalse(result.hadDownloadErrors)
    assertEquals(2, result.savedImages)
    assertTrue(File(directory, "0").readText().contains("/default.svg"))
    assertTrue(File(directory, "1").readText().contains("/dark.svg"))
    assertTrue(File(directory, "article.html").readText().contains("""<img src="images/0" alt="Diagram">"""))
  }

  @Test
  fun cachesBothPictureThemesAndUsesTheSurvivingVariantIfOneFails() {
    val content = """
      <article><p>${"A paragraph about diagrams. ".repeat(45)}</p>
        <picture>
          <source media="(prefers-color-scheme: dark)" srcset="/assets/dark.svg" type="image/svg+xml">
          <img src="/assets/light.svg" alt="First, compute all the work." width="1280" height="470" loading="lazy">
        </picture>
      </article>
    """.trimIndent()
    for (missing in listOf(null, "/assets/light.svg", "/assets/dark.svg")) {
      val directory = folder.newFolder()
      val client = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Test")
        when (val path = request.url.encodedPath) {
          "/read" -> response.code(200).body(content.toResponseBody("text/html".toMediaType()))
          missing -> response.code(404).body("".toResponseBody())
          else -> response.code(200).body("<svg><title>$path</title></svg>".toResponseBody("image/svg+xml".toMediaType()))
        }.build()
      }.build()
      val result = runBlocking {
        ArticleDownloader(client).download("https://example.org/read".toHttpUrl(), directory)
      }
      val html = File(directory, "article.html").readText()
      assertEquals(directory.listFiles()!!.sumOf { it.length() }, result.size)
      assertTrue(html.contains("""alt="First, compute all the work.">"""))
      if (missing == null) {
        assertEquals(2, result.savedImages)
        assertTrue(result.failedImages.isEmpty())
        assertTrue(html.contains("""<source media="(prefers-color-scheme: dark)" srcset="images/1">"""))
        assertTrue(File(directory, "0").readText().contains("/assets/light.svg"))
        assertTrue(File(directory, "1").readText().contains("/assets/dark.svg"))
      } else {
        assertEquals(1, result.savedImages)
        assertEquals("https://example.org$missing", result.failedImages.single().source)
        assertFalse(html.contains("<source"))
      }
      val fallback = if (missing == "/assets/light.svg") 1 else 0
      assertTrue(html.contains("""<img src="images/$fallback""""))
    }
  }

  @Test
  fun reportsEachFailedImageIncludingOnesSkippedBeforeFetching() {
    val content = """
      <article><p>${"A paragraph about photos. ".repeat(45)}</p>
        <img src="/timeout"><img src="/redirect"><img src="/bad"><img src="/too-big">
        <img src="https://example.org/${"x".repeat(8192)}">
      </article>
    """.trimIndent()
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Test")
      when (request.url.encodedPath) {
        "/read" -> response.code(200).body(content.toResponseBody("text/html".toMediaType()))
        "/timeout" -> throw SocketTimeoutException("timeout")
        "/redirect" -> response.code(302).header("Location", "/gone").body("".toResponseBody())
        "/gone" -> response.code(410).body("Gone".toResponseBody())
        "/bad" -> response.code(200).body("<html/>".toResponseBody("text/html".toMediaType()))
        "/too-big" -> response.code(200).body(ByteArray(5 * 1024 * 1024 + 1).toResponseBody())
        else -> error("Unexpected request")
      }.build()
    }.build()
    val result = runBlocking {
      ArticleDownloader(client).download("https://example.org/read".toHttpUrl(), folder.newFolder())
    }
    assertEquals(0, result.savedImages)
    assertEquals(
      listOf(R.string.download_timeout, R.string.download_http, R.string.download_image_format,
        R.string.download_image_limit, R.string.download_image_long_url),
      result.failedImages.map { it.issue.reason },
    )
    val redirect = result.failedImages[1]
    assertEquals("https://example.org/redirect", redirect.source)
    assertEquals("https://example.org/gone", redirect.issue.redirectedTo)
    assertEquals("HTTP 410 Test", redirect.issue.detail)
    assertEquals("text/html", result.failedImages[2].issue.detail)
  }

  @Test
  fun reportsWhyThePageFailedToDownloadOrParse() {
    val client = OkHttpClient.Builder().addInterceptor { chain ->
      val request = chain.request()
      val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Test")
      when (request.url.encodedPath) {
        "/dns" -> throw UnknownHostException()
        "/error" -> response.code(403).body("not included in report".toResponseBody())
        "/loop" -> response.code(302).header("Location", "/loop").body("".toResponseBody())
        "/file" -> response.code(200).body("pdf".toResponseBody("application/pdf".toMediaType()))
        "/parse" -> response.code(200).body("<html></html>".toResponseBody("text/html".toMediaType()))
        else -> error("Unexpected request")
      }.build()
    }.build()
    fun failure(path: String) = assertThrows(DownloadFailure::class.java) {
      runBlocking { ArticleDownloader(client).download("https://example.org/$path".toHttpUrl(), folder.newFolder()) }
    }.issue
    assertEquals(R.string.download_dns, failure("dns").reason)
    assertEquals(DownloadIssue(R.string.download_http, "HTTP 403 Test"), failure("error"))
    assertEquals(R.string.download_redirect_limit, failure("loop").reason)
    assertEquals(DownloadIssue(R.string.download_not_html, "application/pdf"), failure("file"))
    assertEquals(R.string.download_extract, failure("parse").reason)
  }

  @Test
  fun rejectsLocalAndCleartextRedirectsBeforeFetchingContent() {
    for ((location, reason) in listOf(
      "https://127.0.0.1/local" to R.string.download_blocked_address,
      "http://example.org/insecure" to R.string.download_insecure_redirect,
      "https://name:secret@example.org/private" to R.string.download_credentials,
    )) {
      val client = OkHttpClient.Builder().addInterceptor { chain ->
        assertEquals("/start", chain.request().url.encodedPath)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("Moved")
          .code(302).header("Location", location).body("".toResponseBody()).build()
      }.build()
      val error = assertThrows(DownloadFailure::class.java) {
        runBlocking { ArticleDownloader(client).download("https://example.org/start".toHttpUrl(), folder.newFolder()) }
      }
      assertEquals(reason, error.issue.reason)
      assertEquals(location.replace("name:secret@", ""), error.issue.redirectedTo)
    }
  }

  @Test
  fun excludesLocalAddressesAndUnsupportedImages() {
    for (ip in listOf("127.0.0.1", "192.168.10.1", "169.254.169.254", "100.64.0.1", "::1", "fc00::1")) {
      assertFalse(ip, publicAddress(InetAddress.getByName(ip)))
    }
    assertTrue(publicAddress(InetAddress.getByName("8.8.8.8")))
    val image = folder.newFile()
    image.writeText("<svg><image href='https://example.org'/></svg>")
    assertEquals(null, openArticleImage(image))
  }

  @Test
  fun inspectorRecognizesSvgFromItsHeaderWhileTheReaderStillChecksTheWholeFile() {
    val directory = folder.newFolder()
    val image = directory.resolve("0")
    // The external reference appears beyond the header used for the list.
    image.writeText("""<svg xmlns="http://www.w3.org/2000/svg">${" ".repeat(2048)}<image href="https://example.org/"/></svg>""")
    val saved = inspectImages(directory).single()
    assertEquals("SVG", saved.format)
    assertEquals(image.length(), saved.size)
    assertFalse(saved.compressible)
    assertEquals(null, openArticleImage(image))
  }

  @Test
  fun stripsActiveContentWhenReadingAnImportedSvg() {
    val image = folder.newFile()
    image.writeText("<svg onload='init()'><script>init()</script><rect onclick='run()' width='1'/></svg>")
    val (_, stream) = requireNotNull(openArticleImage(image))
    val markup = stream.bufferedReader().use { it.readText() }
    assertTrue(markup.contains("width='1'"))
    for (removed in listOf("script", "onload", "onclick", "init()", "run()")) {
      assertFalse(markup.contains(removed))
    }
  }
}
