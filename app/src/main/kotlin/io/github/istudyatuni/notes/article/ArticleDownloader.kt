package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.R
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import uniffi.rolling_notes_ffi.StoreException
import uniffi.rolling_notes_ffi.extractArticle

private const val MIB = 1024 * 1024
private const val PAGE_LIMIT = 4 * MIB
private const val IMAGE_LIMIT = 5 * MIB
private const val ARTICLE_LIMIT = 25 * MIB

// Image URLs and redirects are supplied by the page. Apply the same restrictions
// to the addresses actually used for each connection, including after redirects.
private object PublicDns : Dns {
  override fun lookup(hostname: String): List<InetAddress> =
    Dns.SYSTEM.lookup(hostname).filter(::publicAddress).ifEmpty { throw BlockedHost() }
}

internal fun publicAddress(address: InetAddress): Boolean {
  if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
    address.isSiteLocalAddress || address.isMulticastAddress) return false
  val bytes = address.address
  val first = bytes[0].toInt() and 255
  if (bytes.size == 16) return first in 0x20..0x3f
  return first in 1..223 && !(first == 100 && (bytes[1].toInt() and 255) in 64..127)
}

private val http by lazy {
  OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY)
    .dns(PublicDns)
    .followRedirects(false)
    .callTimeout(20, TimeUnit.SECONDS)
    .build()
}

private fun fail(reason: Int, detail: String? = null): Nothing =
  throw DownloadFailure(DownloadIssue(reason, detail))

internal class ArticleDownloader(private val client: OkHttpClient = http) {
  private val permits = Semaphore(4)

  private fun <T> fetch(url: HttpUrl, limit: Int, limitError: Int, read: (Response, Buffer) -> T): T {
    // Never enable cleartext traffic for the entire app to accommodate old links.
    var target = if (url.isHttps) url else url.newBuilder().scheme("https").build()
    try {
      repeat(6) {
        if (!target.isHttps) fail(R.string.download_insecure_redirect)
        if (target.username.isNotEmpty() || target.password.isNotEmpty()) fail(R.string.download_credentials)
        // OkHttp can skip Dns.lookup for IP literals.
        val host = target.host
        if ((':' in host || host.all { it.isDigit() || it == '.' }) && !publicAddress(InetAddress.getByName(host))) {
          fail(R.string.download_blocked_address)
        }
        val request = Request.Builder().url(target).header("User-Agent", "RollingNotes/1.0").build()
        client.newCall(request).execute().use { response ->
          if (response.isRedirect) {
            target = response.header("Location")?.let { target.resolve(it) }
              ?: fail(R.string.download_bad_redirect, "HTTP ${response.code}")
            return@repeat
          }
          if (!response.isSuccessful) {
            fail(R.string.download_http, "HTTP ${response.code} ${response.message.take(120)}".trimEnd())
          }
          if (response.body.contentLength() > limit) fail(limitError)
          val source = response.body.source()
          val buffer = Buffer()
          while (source.read(buffer, limit + 1L - buffer.size) != -1L) {
            if (buffer.size > limit) fail(limitError)
          }
          if (buffer.size == 0L) fail(R.string.download_empty)
          return read(response, buffer)
        }
      }
      fail(R.string.download_redirect_limit)
    } catch (e: IOException) {
      val redirected = target.takeIf { it != url }?.displayUrl()
      throw DownloadFailure(e.networkIssue().copy(redirectedTo = redirected))
    }
  }

  suspend fun download(url: HttpUrl, directory: File): DownloadedArticle = coroutineScope {
    val article = permits.withPermit {
      fetch(url, PAGE_LIMIT, R.string.download_page_limit) { response, body ->
        val type = response.body.contentType()
        if (type != null && type.subtype !in setOf("html", "xhtml+xml")) {
          fail(R.string.download_not_html, "${type.type}/${type.subtype}")
        }
        val html = body.readString(type?.charset() ?: Charsets.UTF_8)
        try {
          extractArticle(html, response.request.url.toString())
        } catch (e: StoreException.Failed) {
          fail(R.string.download_extract, e.reason)
        }
      }
    }
    val page = File(directory, "article.html")
    page.writeText(article.html)
    var size = page.length()
    if (size > ARTICLE_LIMIT) fail(R.string.download_article_limit)
    val failures = article.images.mapIndexed { index, image ->
      async(Dispatchers.IO) {
        permits.withPermit {
          ensureActive()
          val limit = synchronized(page) { minOf(IMAGE_LIMIT.toLong(), ARTICLE_LIMIT - size).toInt() }
          try {
            val bytes = downloadImage(image, limit)
            synchronized(page) {
              if (size + bytes.size > ARTICLE_LIMIT) fail(R.string.download_article_limit)
              size += bytes.size
            }
            File(directory, index.toString()).writeBytes(bytes)
            null
          } catch (e: DownloadFailure) {
            ImageFailure(image.safeImageUrl(), e.issue, index)
          }
        }
      }
    }.awaitAll().filterNotNull()
    DownloadedArticle(
      article.title, size, article.images.size - failures.size,
      failures + article.skippedImages.map { it.imageFailure() },
    )
  }

  private fun downloadImage(image: String, limit: Int): ByteArray {
    if (limit <= 0) fail(R.string.download_article_limit)
    val url = image.toHttpUrlOrNull() ?: fail(R.string.download_image_no_url)
    val limitError = if (limit < IMAGE_LIMIT) R.string.download_article_limit else R.string.download_image_limit
    return fetch(url, limit, limitError) { response, body ->
      val bytes = body.readByteArray()
      if (imageMimeType(bytes) == null) {
        fail(R.string.download_image_format, response.body.contentType()?.let { "${it.type}/${it.subtype}" })
      }
      bytes
    }
  }
}

internal fun imageMimeType(bytes: ByteArray): String? {
  if (bytes.size < 12) return null
  return when {
    bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() -> "image/jpeg"
    bytes[0] == 0x89.toByte() && String(bytes, 1, 3) == "PNG" -> "image/png"
    String(bytes, 0, 4) == "GIF8" -> "image/gif"
    String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP" -> "image/webp"
    String(bytes, 4, 8) in setOf("ftypavif", "ftypavis") -> "image/avif"
    else -> null
  }
}
