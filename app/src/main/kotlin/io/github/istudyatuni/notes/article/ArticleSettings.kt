package io.github.istudyatuni.notes.article

import android.content.SharedPreferences

internal const val MIB = 1024 * 1024

// Keep the upper bounds for stored files in sync with storage/backup/articles.rs.
// Lowering a download limit must not make existing articles unreadable.
internal enum class ArticleOption(val key: String, val default: Int, val range: IntRange) {
  PageMiB("article_page_mib", 4, 1..16),
  ArticleMiB("article_total_mib", 25, 1..128),
  ImageMiB("article_image_mib", 5, 1..16),
  ImageCount("article_image_count", 60, 1..255),
  Redirects("article_redirects", 5, 0..20),
  TimeoutSeconds("article_timeout_seconds", 20, 1..300),
  Megapixels("article_megapixels", 8, 1..32),
  QualityMin("article_quality_min", 40, 0..99),
  QualityMax("article_quality_max", 95, 1..100),
  QualityDefault("article_quality_default", 80, 0..100),
}

internal class ArticleSettings private constructor(private val values: Map<ArticleOption, Int>) {
  constructor() : this(emptyMap())

  operator fun get(option: ArticleOption): Int = values[option] ?: option.default

  val qualityRange = this[ArticleOption.QualityMin]..this[ArticleOption.QualityMax]
  val quality = this[ArticleOption.QualityDefault]
  val maxPixels = this[ArticleOption.Megapixels] * 1_000_000L

  private val validQuality get() = qualityRange.first < qualityRange.last && quality in qualityRange

  fun updated(changes: Map<ArticleOption, Int>): ArticleSettings? {
    if (changes.any { (option, value) -> value !in option.range }) return null
    return ArticleSettings(values + changes).takeIf { it.validQuality }
  }

  fun save(preferences: SharedPreferences) {
    val editor = preferences.edit()
    for (option in ArticleOption.entries) editor.putInt(option.key, this[option])
    editor.apply()
  }

  companion object {
    fun load(preferences: SharedPreferences): ArticleSettings {
      val values = ArticleOption.entries.associateWith { option ->
        preferences.getInt(option.key, option.default).takeIf { it in option.range } ?: option.default
      }
      val settings = ArticleSettings(values)
      if (settings.validQuality) return settings
      return ArticleSettings(values - setOf(ArticleOption.QualityMin, ArticleOption.QualityMax, ArticleOption.QualityDefault))
    }
  }
}
