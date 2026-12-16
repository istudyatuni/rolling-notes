package io.github.istudyatuni.notes.article

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okio.ByteString.Companion.toByteString
import uniffi.rolling_notes_ffi.ArticleImageMetadata

internal fun ByteArray.sha256(): String =
  MessageDigest.getInstance("SHA-256").digest(this).toByteString().hex()

private fun HttpUrl.hashForCache() = toString().substringBefore('#').toByteArray().sha256()

private fun Response.validator(name: String) = header(name)?.takeIf { value ->
  value.isNotBlank() && value.length <= 512 && value.all { it in ' '..'~' }
}

internal class ImageData(val bytes: ByteArray, val metadata: ArticleImageMetadata? = null)

internal class PreviousImages(private val directory: File, private val entries: List<ArticleImageMetadata>) {
  // Only send a validator to the exact resource that provided it, even across redirects.
  fun conditional(target: HttpUrl, request: Request.Builder, index: UByte, limit: Int): ImageData? {
    val hash = target.hashForCache()
    val entry = entries.firstOrNull { it.urlHash == hash && it.compressedHash != null } ?: return null
    val condition = entry.etag?.takeUnless { it == "*" }?.let { "If-None-Match" to it }
      ?: entry.lastModified?.let { "If-Modified-Since" to it }
      ?: return null
    val bytes = readCompressed(entry, limit) ?: return null
    request.header(condition.first, condition.second)
    return ImageData(bytes, entry.copy(index = index))
  }

  fun matching(metadata: ArticleImageMetadata, limit: Int): ImageData? {
    // Prefer the user's choice for this URL when multiple images have identical bytes.
    val entry = entries.firstOrNull { it.urlHash == metadata.urlHash }
      ?: entries.firstOrNull { it.originalHash == metadata.originalHash && it.compressedHash != null }
      ?: return null
    if (entry.originalHash != metadata.originalHash) return null
    val bytes = readCompressed(entry, limit) ?: return null
    return ImageData(bytes, metadata.copy(compressedHash = entry.compressedHash))
  }

  private fun readCompressed(entry: ArticleImageMetadata, limit: Int): ByteArray? {
    val expected = entry.compressedHash ?: return null
    val file = File(directory, entry.index.toString())
    if (file.length() !in 1..limit.toLong()) return null
    return try {
      file.readBytes().takeIf { it.sha256() == expected }
    } catch (_: IOException) {
      null
    }
  }
}

internal fun Response.imageMetadata(index: UByte, original: ByteArray) = ArticleImageMetadata(
  index = index,
  urlHash = request.url.hashForCache(),
  originalHash = original.sha256(),
  compressedHash = null,
  etag = validator("ETag"),
  lastModified = validator("Last-Modified"),
)
