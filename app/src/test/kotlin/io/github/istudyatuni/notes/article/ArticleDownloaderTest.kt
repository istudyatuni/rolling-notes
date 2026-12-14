package io.github.istudyatuni.notes.article

import java.io.File
import java.io.IOException
import java.net.InetAddress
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
    assertTrue(result.incomplete)
    assertTrue(page.readText().contains("images/0"))
    assertArrayEquals(png, File(directory, "0").readBytes())
    assertFalse(File(directory, "1").exists())
    assertEquals(page.length() + png.size, result.size)
  }

  @Test
  fun rejectsLocalAndCleartextRedirectsBeforeFetchingContent() {
    for (location in listOf("https://127.0.0.1/local", "http://example.org/insecure")) {
      val client = OkHttpClient.Builder().addInterceptor { chain ->
        assertEquals("/start", chain.request().url.encodedPath)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("Moved")
          .code(302).header("Location", location).body("".toResponseBody()).build()
      }.build()
      assertThrows(IOException::class.java) {
        runBlocking { ArticleDownloader(client).download("https://example.org/start".toHttpUrl(), folder.newFolder()) }
      }
    }
  }

  @Test
  fun excludesLocalAddressesAndUnsupportedImages() {
    for (ip in listOf("127.0.0.1", "192.168.10.1", "169.254.169.254", "100.64.0.1", "::1", "fc00::1")) {
      assertFalse(ip, publicAddress(InetAddress.getByName(ip)))
    }
    assertTrue(publicAddress(InetAddress.getByName("8.8.8.8")))
    assertEquals(null, imageMimeType("<svg onload='alert()'/>".toByteArray()))
  }
}
