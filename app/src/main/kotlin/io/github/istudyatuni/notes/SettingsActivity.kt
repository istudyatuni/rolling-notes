package io.github.istudyatuni.notes

import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewGroupCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentTransaction
import androidx.fragment.app.commit
import androidx.fragment.app.commitNow
import androidx.fragment.app.replace
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.istudyatuni.notes.ui.settings.SettingsTopBar
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme

class SettingsActivity : FragmentActivity() {
  private var toolbar by mutableStateOf(SettingsToolbarState(R.string.settings, true, ::closeSettings))
  private var openingSection = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    val contentView = FragmentContainerView(this).apply { id = R.id.settings_content }
    val toolbarView = ComposeView(this).apply {
      setContent {
        RollingNotesTheme {
          val background = MaterialTheme.colorScheme.background.toArgb()
          SideEffect { contentView.setBackgroundColor(background) }
          SettingsTopBar(toolbar.title, toolbar.onBack, toolbar.backEnabled)
        }
      }
    }
    val layout = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      addView(toolbarView, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
      addView(contentView, LayoutParams(MATCH_PARENT, 0, 1f))
    }
    ViewGroupCompat.installCompatInsetsDispatch(layout)
    setContentView(layout)

    supportFragmentManager.addOnBackStackChangedListener { openingSection = false }
    if (supportFragmentManager.findFragmentById(R.id.settings_content) == null) {
      supportFragmentManager.commitNow {
        setReorderingAllowed(true)
        replace<SettingsRootFragment>(R.id.settings_content)
      }
    }
  }

  internal fun openSection(section: Class<out Fragment>) {
    val manager = supportFragmentManager
    if (openingSection || manager.isStateSaved) return
    val current = manager.findFragmentById(R.id.settings_content)
    if (current !is SettingsRootFragment &&
      !(current is TagOptionsFragment && section == TagSettingsFragment::class.java) &&
      !(current is ArticleSettingsFragment && section == ManageArticlesFragment::class.java)
    ) return

    openingSection = true
    manager.commit {
      setReorderingAllowed(true)
      replace(R.id.settings_content, section, null)
      setTransition(FragmentTransaction.TRANSIT_FRAGMENT_OPEN)
      addToBackStack(null)
    }
  }

  internal fun closeSection() {
    val manager = supportFragmentManager
    if (!manager.isStateSaved && manager.backStackEntryCount > 0) manager.popBackStack()
  }

  internal fun closeSettings() {
    if (!openingSection && supportFragmentManager.backStackEntryCount == 0) finish()
  }

  internal fun updateToolbar(@StringRes title: Int, onBack: () -> Unit, backEnabled: Boolean) {
    toolbar = SettingsToolbarState(title, backEnabled, onBack)
  }
}

private data class SettingsToolbarState(
  @param:StringRes val title: Int,
  val backEnabled: Boolean,
  val onBack: () -> Unit,
)

@Composable
internal fun UpdateSettingsToolbar(@StringRes title: Int, onBack: () -> Unit, backEnabled: Boolean = true) {
  val activity = LocalActivity.current as SettingsActivity
  val handleBack by rememberUpdatedState(onBack)
  LifecycleResumeEffect(title, backEnabled) {
    activity.updateToolbar(title, onBack = { handleBack() }, backEnabled = backEnabled)
    onPauseOrDispose {}
  }
}
