package io.github.istudyatuni.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleContentsTest {
  @Test
  fun repeatedHeadingsHaveDistinctAnchorsAndKeepTheirMarkup() {
    val first = """<a href="https://example.org/">Раздел</a><br> А &amp; <code>Б</code>"""
    val body = "<h2>$first</h2>\n<p>Текст</p><h3>Раздел  А &amp;\nБ</h3>"
    val result = prepareReaderContent(body)
    assertEquals(listOf(
      ArticleHeading(2, "Раздел А & Б", "section-0"),
      ArticleHeading(3, "Раздел А & Б", "section-1"),
    ), result.headings)
    assertEquals(
      """<h2 id="section-0">$first</h2>""" + "\n<p>Текст</p>" +
        """<h3 id="section-1">Раздел  А &amp;""" + "\nБ</h3>",
      result.html,
    )
  }

  @Test
  fun includesAllHeadingLevelsAndDecodesTextOnce() {
    val body = (1..6).joinToString("") { "<h$it>&lt;T&gt; &amp;lt;</h$it>" } +
      """<h4><img src="images/0" alt="&quot;Диаграмма&quot;"></h4>"""
    val headings = prepareReaderContent(body).headings
    assertEquals((1..6).toList() + 4, headings.map { it.level })
    assertEquals("<T> &lt;", headings.first().label)
    assertEquals("\"Диаграмма\"", headings.last().label)
  }

  @Test
  fun ignoresEmptyHeadingsAndCodeThatLooksLikeMarkup() {
    val body = "<h2> \u00a0<br><b></b></h2><pre>&lt;h1&gt;Example&lt;/h1&gt;</pre>"
    val result = prepareReaderContent(body)
    assertTrue(result.headings.isEmpty())
    assertEquals(body, result.html)
  }
}
