package io.github.istudyatuni.notes

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import io.github.istudyatuni.notes.article.ArticleSettings
import io.github.istudyatuni.notes.ui.settings.ArticleOptions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArticleOptionsTest {
  @get:Rule val compose = createComposeRule()

  @Test fun qualityFieldsValidateTogetherAndCanBeReset() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    var settings by mutableStateOf(ArticleSettings())
    compose.setContent {
      Column(Modifier.verticalScroll(rememberScrollState())) {
        ArticleOptions(settings) { settings = it }
      }
    }
    fun open() = compose.onNodeWithText(context.getString(R.string.article_webp_quality)).performScrollTo().performClick()
    val save = compose.onNodeWithText(context.getString(R.string.save_note))
    open()
    val fields = compose.onAllNodes(hasSetTextAction())
    fields[0].performTextReplacement("90")
    save.assertIsNotEnabled()
    fields[1].performTextReplacement("100")
    fields[2].performTextReplacement("97")
    save.performClick()
    compose.runOnIdle {
      assertEquals(90..100, settings.qualityRange)
      assertEquals(97, settings.quality)
    }
    open()
    compose.onNodeWithText(context.getString(R.string.article_restore_default)).performScrollTo().performClick()
    save.performClick()
    compose.runOnIdle {
      assertEquals(40..95, settings.qualityRange)
      assertEquals(80, settings.quality)
    }
  }
}
