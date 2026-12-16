package io.github.istudyatuni.notes.article

import androidx.annotation.StringRes
import io.github.istudyatuni.notes.R
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import uniffi.rolling_notes_ffi.ArticleImageMetadata
import uniffi.rolling_notes_ffi.SkippedImage
import uniffi.rolling_notes_ffi.StoreException

internal data class DownloadIssue(
  @StringRes val reason: Int,
  val detail: String? = null,
  val redirectedTo: String? = null,
  val limit: Int? = null,
)

internal class DownloadFailure(val issue: DownloadIssue) : IOException(issue.detail)
internal class BlockedHost : UnknownHostException()

// A null source represents embedded SVG data. An empty string means no URL or alt text.
internal data class ImageFailure(val source: String?, val issue: DownloadIssue, val index: Int? = null)

internal data class DownloadedArticle(
  val title: String,
  val size: Long,
  val savedImages: Int,
  val failedImages: List<ImageFailure>,
  val imageMetadata: List<ArticleImageMetadata> = emptyList(),
) {
  val hadDownloadErrors: Boolean get() = failedImages.isNotEmpty()
}

internal class DownloadReport(
  val url: String,
  val failure: DownloadIssue? = null,
  val article: DownloadedArticle? = null,
) {
  val message = if (failure != null) R.string.article_download_failed else R.string.article_missing_images
}

internal fun HttpUrl.displayUrl(): String = newBuilder().username("").password("").build().toString()

internal fun SkippedImage.imageFailure(maxImages: Int): ImageFailure = when (this) {
  is SkippedImage.NoUrl -> ImageFailure(alt, DownloadIssue(R.string.download_image_no_url))
  is SkippedImage.LongUrl -> ImageFailure(url.safeImageUrl() + "…", DownloadIssue(R.string.download_image_long_url))
  is SkippedImage.Limit -> ImageFailure(url?.safeImageUrl(), DownloadIssue(R.string.download_image_count_limit, limit = maxImages))
}

internal fun String.safeImageUrl(): String = toHttpUrlOrNull()?.displayUrl()
  ?: takeIf { '@' !in it }?.take(256).orEmpty()

internal fun IOException.networkIssue(timeoutSeconds: Int): DownloadIssue {
  if (this is DownloadFailure) return issue
  val reason = when (this) {
    is BlockedHost -> R.string.download_blocked_address
    is UnknownHostException -> R.string.download_dns
    is InterruptedIOException -> R.string.download_timeout
    is SSLException -> R.string.download_tls
    is ConnectException -> R.string.download_connection
    else -> R.string.download_network
  }
  return DownloadIssue(reason, message?.take(512), limit = timeoutSeconds.takeIf { reason == R.string.download_timeout })
}

internal fun Exception.downloadIssue(): DownloadIssue = when (this) {
  is DownloadFailure -> issue
  is StoreException.Failed -> DownloadIssue(R.string.download_save, reason)
  is IOException -> DownloadIssue(R.string.download_save, message)
  else -> DownloadIssue(R.string.download_unexpected, message ?: javaClass.simpleName)
}
