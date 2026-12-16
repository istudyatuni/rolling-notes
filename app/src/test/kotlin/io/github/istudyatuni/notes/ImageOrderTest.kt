package io.github.istudyatuni.notes

import io.github.istudyatuni.notes.article.SavedImage
import io.github.istudyatuni.notes.ui.settings.ImageOrder
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageOrderTest {
  @Test fun sortsSparseFileNumbersNumericallyAndCanReturnToLargestFirst() {
    fun image(index: Int, bytes: Long) = SavedImage(File(index.toString()), bytes, "PNG", 20, 20, null)
    val images = listOf(image(10, 300), image(2, 100), image(101, 400), image(0, 200))
    val ordered = ImageOrder.Article.arrange(images)
    assertEquals(listOf("0", "2", "10", "101"), ordered.map { it.file.name })
    assertEquals(listOf("101", "10", "0", "2"), ImageOrder.Size.arrange(ordered).map { it.file.name })
  }
}
