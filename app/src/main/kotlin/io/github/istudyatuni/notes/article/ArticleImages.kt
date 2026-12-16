package io.github.istudyatuni.notes.article

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.StringRes
import io.github.istudyatuni.notes.R
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class SavedImage(
  val file: File,
  val size: Long,
  val format: String,
  val width: Int,
  val height: Int,
  @param:StringRes val unavailable: Int?,
) {
  val compressible: Boolean get() = unavailable == null
}

internal data class ImageResult(val original: SavedImage, val compressed: File?, val size: Long, val failed: Boolean)

// prepareArticleSvg saves the root element without an XML prolog. This is only
// a label for the inspector. WebView still validates the full file in openArticleImage.
private val svgRoot = Regex("""<(?:[\w.-]+:)?svg(?=[\s/>])""")

private fun imageFormatHint(file: File): String? {
  val header = ByteArray(1024)
  val count = file.inputStream().use { it.read(header) }
  if (count <= 0) return null
  if (count >= 12) rasterMimeType(header)?.let { return it.substringAfter('/').uppercase() }
  val prefix = String(header, 0, count, Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
  return if (prefix.startsWith('<') && svgRoot.containsMatchIn(prefix)) "SVG" else null
}

internal fun inspectImages(directory: File, settings: ArticleSettings = ArticleSettings()): List<SavedImage> {
  val files = directory.listFiles() ?: throw IOException("Missing article directory")
  return files.filter { it.name.toIntOrNull() != null }.map { file ->
    val hint = imageFormatHint(file)
    if (hint == "SVG") {
      return@map SavedImage(file, file.length(), hint, -1, -1, R.string.compression_unsupported)
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val format = bounds.outMimeType?.substringAfter('/')?.substringBefore('+')?.uppercase() ?: hint ?: "?"
    val pixels = bounds.outWidth.toLong() * bounds.outHeight
    val unavailable = when {
      bounds.outWidth <= 0 || pixels <= 0 -> R.string.compression_unsupported
      pixels > settings.maxPixels -> R.string.compression_too_large
      format == "PNG" && isAnimatedPng(file) -> R.string.compression_animated
      format == "WEBP" && isAnimatedWebP(file) -> R.string.compression_animated
      format == "AVIF" && isAvifSequence(file) -> R.string.compression_animated
      format in setOf("JPEG", "PNG", "WEBP", "AVIF") -> null
      else -> R.string.compression_unsupported
    }
    SavedImage(file, file.length(), format, bounds.outWidth, bounds.outHeight, unavailable)
  }
}

// Android can expose only the first frame of an APNG. acTL must precede IDAT.
private fun isAnimatedPng(file: File): Boolean = DataInputStream(file.inputStream().buffered()).use { input ->
  input.skipBytes(8)
  while (input.available() >= 8) {
    val size = input.readInt()
    when (input.readInt()) {
      0x6163544c -> return true // acTL
      0x49444154 -> return false // IDAT
    }
    if (size < 0 || size > input.available() - 4 || input.skipBytes(size + 4) != size + 4) break
  }
  true
}

private fun isAnimatedWebP(file: File): Boolean = DataInputStream(file.inputStream()).use {
  it.skipBytes(12)
  it.available() >= 9 && it.readInt() == 0x56503858 && it.skipBytes(4) == 4 && it.read() and 2 != 0
}

private fun isAvifSequence(file: File): Boolean = DataInputStream(file.inputStream()).use {
  it.skipBytes(8)
  it.available() >= 4 && it.readInt() == 0x61766973 // avis
}

internal suspend fun compressImages(
  images: List<SavedImage>,
  temp: File,
  quality: Int,
  settings: ArticleSettings = ArticleSettings(),
): List<ImageResult> {
  require(quality in settings.qualityRange)
  return images.map { image ->
    currentCoroutineContext().ensureActive()
    val target = File(temp, image.file.name)
    try {
      check(image.compressible)
      val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(image.file)) { decoder, info, _ ->
        check(!info.isAnimated && info.size.width.toLong() * info.size.height <= settings.maxPixels)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      }
      try {
        @Suppress("DEPRECATION")
        val webp = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        target.outputStream().buffered().use { check(bitmap.compress(webp, quality, it)) }
      } finally {
        bitmap.recycle()
      }
      val size = target.length()
      check(size > 0)
      val smaller = size < image.size
      if (!smaller) target.delete()
      ImageResult(image, target.takeIf { smaller }, size, failed = false)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      target.delete()
      ImageResult(image, null, image.size, failed = true)
    }
  }
}

internal fun imagePreview(file: File, maxSide: Int): Bitmap? = try {
  ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
    val side = maxOf(info.size.width, info.size.height)
    if (side > maxSide) {
      decoder.setTargetSize(
        (info.size.width.toLong() * maxSide / side).toInt().coerceAtLeast(1),
        (info.size.height.toLong() * maxSide / side).toInt().coerceAtLeast(1),
      )
    }
  }
} catch (_: Exception) {
  null
}
