package io.github.istudyatuni.notes.article

import io.github.istudyatuni.notes.R
import java.io.File
import java.io.IOException
import java.io.InputStream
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
import uniffi.rolling_notes_ffi.ArticleImage
import uniffi.rolling_notes_ffi.ArticleImageMetadata
import uniffi.rolling_notes_ffi.StoreException
import uniffi.rolling_notes_ffi.SvgException
import uniffi.rolling_notes_ffi.extractArticle
import uniffi.rolling_notes_ffi.prepareArticleSvg

private const val SVG = "image/svg+xml"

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
    .build()
}

internal class ArticleDownloader(private val client: OkHttpClient = http) {
  private val permits = Semaphore(4)

  suspend fun download(
    url: HttpUrl,
    directory: File,
    previous: PreviousImages? = null,
    settings: ArticleSettings = ArticleSettings(),
  ): DownloadedArticle = ArticleDownload(client, permits, settings).download(url, directory, previous)
}

// Each article and its image requests use a single snapshot, even during a settings change.
private class ArticleDownload(
  baseClient: OkHttpClient,
  private val permits: Semaphore,
  private val settings: ArticleSettings,
) {
  private val timeout = settings[ArticleOption.TimeoutSeconds].toLong()
  private val client = baseClient.newBuilder()
    .callTimeout(timeout, TimeUnit.SECONDS)
    .connectTimeout(timeout, TimeUnit.SECONDS)
    .readTimeout(timeout, TimeUnit.SECONDS)
    .writeTimeout(timeout, TimeUnit.SECONDS)
    .build()
  private val articleLimit = settings[ArticleOption.ArticleMiB] * MIB
  private val imageLimit = settings[ArticleOption.ImageMiB] * MIB

  private fun fail(reason: Int, detail: String? = null): Nothing {
    val limit = when (reason) {
      R.string.download_page_limit -> settings[ArticleOption.PageMiB]
      R.string.download_article_limit -> settings[ArticleOption.ArticleMiB]
      R.string.download_image_limit -> settings[ArticleOption.ImageMiB]
      R.string.download_redirect_limit -> settings[ArticleOption.Redirects]
      else -> null
    }
    throw DownloadFailure(DownloadIssue(reason, detail, limit = limit))
  }

  private fun <T> fetch(
    url: HttpUrl,
    limit: Int,
    limitError: Int,
    conditional: ((HttpUrl, Request.Builder) -> T?)? = null,
    read: (Response, Buffer) -> T,
  ): T {
    // Never enable cleartext traffic for the entire app to accommodate old links.
    var target = if (url.isHttps) url else url.newBuilder().scheme("https").build()
    try {
      repeat(settings[ArticleOption.Redirects] + 1) {
        if (!target.isHttps) fail(R.string.download_insecure_redirect)
        if (target.username.isNotEmpty() || target.password.isNotEmpty()) fail(R.string.download_credentials)
        // OkHttp can skip Dns.lookup for IP literals.
        val host = target.host
        if ((':' in host || host.all { it.isDigit() || it == '.' }) && !publicAddress(InetAddress.getByName(host))) {
          fail(R.string.download_blocked_address)
        }
        val request = Request.Builder().url(target).header("User-Agent", "RollingNotes/1.0")
        val cached = conditional?.invoke(target, request)
        client.newCall(request.build()).execute().use { response ->
          if (response.code == 304 && cached != null) return cached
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
      throw DownloadFailure(e.networkIssue(settings[ArticleOption.TimeoutSeconds]).copy(redirectedTo = redirected))
    }
  }

  suspend fun download(url: HttpUrl, directory: File, previous: PreviousImages?): DownloadedArticle = coroutineScope {
    val article = permits.withPermit {
      fetch(url, settings[ArticleOption.PageMiB] * MIB, R.string.download_page_limit) { response, body ->
        val type = response.body.contentType()
        if (type != null && type.subtype !in setOf("html", "xhtml+xml")) {
          fail(R.string.download_not_html, "${type.type}/${type.subtype}")
        }
        val html = body.readString(type?.charset() ?: Charsets.UTF_8)
        try {
          extractArticle(html, response.request.url.toString(), settings[ArticleOption.ImageCount].toUByte())
        } catch (e: StoreException.Failed) {
          fail(R.string.download_extract, e.reason)
        }
      }
    }
    val page = File(directory, "article.html")
    page.writeText(article.html)
    var size = page.length()
    if (size > articleLimit) fail(R.string.download_article_limit)
    val metadata = arrayOfNulls<ArticleImageMetadata>(article.images.size)
    val failures = article.images.mapIndexed { index, image ->
      async(Dispatchers.IO) {
        permits.withPermit {
          ensureActive()
          val limit = synchronized(page) { minOf(imageLimit.toLong(), articleLimit - size).toInt() }
          try {
            val saved = downloadImage(image, index.toUByte(), limit, previous)
            val bytes = saved.bytes
            synchronized(page) {
              if (size + bytes.size > articleLimit) fail(R.string.download_article_limit)
              size += bytes.size
            }
            File(directory, index.toString()).writeBytes(bytes)
            metadata[index] = saved.metadata
            null
          } catch (e: DownloadFailure) {
            val source = when (image) {
              is ArticleImage.Url -> image.url.safeImageUrl()
              is ArticleImage.Svg -> null
            }
            ImageFailure(source, e.issue, index)
          }
        }
      }
    }.awaitAll().filterNotNull()
    if (failures.isNotEmpty() && "<picture>" in article.html) {
      val repaired = repairPictures(article.html, failures.mapNotNull { it.index }.toSet())
      if (repaired != article.html) {
        val originalSize = page.length()
        page.writeText(repaired)
        size += page.length() - originalSize
      }
    }
    DownloadedArticle(
      article.title, size, article.images.size - failures.size,
      failures + article.skippedImages.map { it.imageFailure(settings[ArticleOption.ImageCount]) },
      metadata.filterNotNull(),
    )
  }

  private fun downloadImage(image: ArticleImage, index: UByte, limit: Int, previous: PreviousImages?): ImageData {
    if (limit <= 0) fail(R.string.download_article_limit)
    val limitError = if (limit < imageLimit) R.string.download_article_limit else R.string.download_image_limit
    fun svg(bytes: ByteArray, type: String?): ByteArray {
      if (bytes.size > limit) fail(limitError)
      val prepared = try {
        prepareArticleSvg(bytes)
      } catch (e: SvgException) {
        throw DownloadFailure(e.imageIssue(type))
      }
      if (prepared.size > limit) fail(limitError)
      return prepared
    }
    return when (image) {
      is ArticleImage.Svg -> ImageData(svg(image.data, SVG))
      is ArticleImage.Url -> {
        val url = image.url.toHttpUrlOrNull() ?: fail(R.string.download_image_no_url)
        fetch(url, limit, limitError, conditional = { target, request ->
          previous?.conditional(target, request, index, limit)
        }) { response, body ->
          val bytes = body.readByteArray()
          if (rasterMimeType(bytes) != null) {
            val metadata = response.imageMetadata(index, bytes)
            previous?.matching(metadata, limit) ?: ImageData(bytes, metadata)
          } else {
            ImageData(svg(bytes, response.body.contentType()?.let { "${it.type}/${it.subtype}" }))
          }
        }
      }
    }
  }
}

// WebView won't retry the fallback after a selected source fails to load.
// Match only the local picture prefix produced by the article renderer.
private val picture = Regex("""<picture>((?:<source [^>]+>){1,2})<img src="images/([0-9]+)"""")
private val pictureSource = Regex("""<source [^>]+ srcset="images/([0-9]+)">""")

private fun repairPictures(html: String, missing: Set<Int>): String = picture.replace(html) { match ->
  val (sources, fallback) = match.destructured
  val available = pictureSource.findAll(sources).filter { it.groupValues[1].toInt() !in missing }.toList()
  val replacement = if (fallback.toInt() in missing && available.isNotEmpty()) {
    available.first().groupValues[1]
  } else fallback
  val remaining = available.filter { it.groupValues[1] != replacement }.joinToString("") { it.value }
  """<picture>$remaining<img src="images/$replacement""""
}

// A backup can supply arbitrary bytes. Check SVGs again before serving them,
// while still streaming raster images directly from disk.
internal fun openArticleImage(file: File): Pair<String, InputStream>? {
  if (file.length() !in 1..(ArticleOption.ImageMiB.range.last * MIB).toLong()) return null
  val header = ByteArray(12)
  file.inputStream().use { it.read(header) }
  rasterMimeType(header)?.let { return it to file.inputStream() }
  val svg = try {
    prepareArticleSvg(file.readBytes())
  } catch (_: SvgException) {
    return null
  }
  return SVG to svg.inputStream()
}

// We also probe unrecognized responses for SVG. A failure before we know the
// root element shouldn't turn an HTML error page into an SVG diagnostic.
private fun SvgException.imageIssue(type: String?): DownloadIssue {
  fun beforeRoot(reason: Int, detail: String? = null) =
    if (type == SVG) DownloadIssue(reason, detail) else DownloadIssue(R.string.download_image_format, type)

  return when (this) {
    is SvgException.Empty -> beforeRoot(R.string.download_svg_empty)
    is SvgException.InvalidEncoding -> beforeRoot(R.string.download_svg_encoding)
    is SvgException.InvalidXml -> beforeRoot(R.string.download_svg_xml, detail)
    is SvgException.InvalidRoot -> beforeRoot(R.string.download_svg_root)
    is SvgException.InvalidNamespace -> DownloadIssue(R.string.download_svg_namespace)
    is SvgException.ComplexityLimit -> beforeRoot(R.string.download_svg_complexity)
    is SvgException.EntityDeclaration -> beforeRoot(R.string.download_svg_entity)
    is SvgException.ProcessingInstruction -> DownloadIssue(R.string.download_svg_instruction)
    is SvgException.ForeignObject -> DownloadIssue(R.string.download_svg_foreign_object)
    is SvgException.ExternalReference -> DownloadIssue(R.string.download_svg_reference, "<$element href=…>")
  }
}

internal fun rasterMimeType(bytes: ByteArray): String? {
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
