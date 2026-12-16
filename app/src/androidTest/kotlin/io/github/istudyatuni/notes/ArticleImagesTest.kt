package io.github.istudyatuni.notes

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.istudyatuni.notes.article.ArticleOption
import io.github.istudyatuni.notes.article.ArticleSettings
import io.github.istudyatuni.notes.article.compressImages
import io.github.istudyatuni.notes.article.imagePreview
import io.github.istudyatuni.notes.article.inspectImages
import io.github.istudyatuni.notes.article.openArticleImage
import io.github.istudyatuni.notes.ui.settings.ImageOrder
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArticleImagesTest {
  @get:Rule val folder = TemporaryFolder()

  @Test fun inspectorAndEncoderUseTheSameConfiguredResolutionLimit() = runBlocking {
    val directory = folder.newFolder()
    val bitmap = Bitmap.createBitmap(1200, 1000, Bitmap.Config.ARGB_8888)
    directory.resolve("0").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    bitmap.recycle()
    val settings = checkNotNull(ArticleSettings().updated(mapOf(ArticleOption.Megapixels to 1)))
    assertEquals(R.string.compression_too_large, inspectImages(directory, settings).single().unavailable)
    val images = inspectImages(directory)
    assertTrue(images.single().compressible)
    assertTrue(compressImages(images, folder.newFolder(), 80, settings).single().failed)
  }

  @Test fun inspectorCreatesSeparateWebpPreservingDimensionsAndTransparency() = runBlocking {
    val directory = folder.newFolder("original")
    directory.resolve("article.html").writeText("<p>Test</p>")
    val original = directory.resolve("2")
    val random = Random(42)
    val pixels = IntArray(512 * 256) { if (it < 512) 0 else random.nextInt() or 0xff000000.toInt() }
    val bitmap = Bitmap.createBitmap(pixels, 512, 256, Bitmap.Config.ARGB_8888)
    original.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    bitmap.recycle()
    val before = original.readBytes()
    directory.resolve("5").writeText("""<svg xmlns="http://www.w3.org/2000/svg"><rect width="8" height="8"/></svg>""")
    val images = ImageOrder.Size.arrange(inspectImages(directory))
    assertEquals(listOf("2", "5"), images.map { it.file.name })
    assertTrue(images.first().compressible)
    assertEquals("SVG", images.last().format)
    assertFalse(images.last().compressible)

    val stage = folder.newFolder("preview")
    val result = compressImages(images.filter { it.compressible }, stage, 75).single()
    assertFalse(result.failed)
    val compressed = checkNotNull(result.compressed)
    assertTrue(result.size in 1 until before.size.toLong())
    assertEquals(stage, compressed.parentFile)
    assertArrayEquals(before, original.readBytes())
    val (type, stream) = checkNotNull(openArticleImage(compressed))
    assertEquals("image/webp", type)
    val decoded = stream.use { BitmapFactory.decodeStream(it)!! }
    assertEquals(512, decoded.width)
    assertEquals(256, decoded.height)
    assertEquals(0, decoded.getPixel(0, 0) ushr 24)
    assertNotNull(imagePreview(compressed, 128))
    assertEquals(128, imagePreview(original, 128)?.width)
  }
}
