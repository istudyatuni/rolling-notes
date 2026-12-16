package io.github.istudyatuni.notes

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.IdRes
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.istudyatuni.notes.ui.settings.AppearanceSettingsScreen
import io.github.istudyatuni.notes.ui.settings.ArticleSettingsScreen
import io.github.istudyatuni.notes.ui.settings.BackupSettingsScreen
import io.github.istudyatuni.notes.ui.settings.BackupSettingsViewModel
import io.github.istudyatuni.notes.ui.settings.GroupSettingsScreen
import io.github.istudyatuni.notes.ui.settings.GroupSettingsViewModel
import io.github.istudyatuni.notes.ui.settings.ManageArticlesScreen
import io.github.istudyatuni.notes.ui.settings.ManageArticlesViewModel
import io.github.istudyatuni.notes.ui.settings.SettingsScreen
import io.github.istudyatuni.notes.ui.settings.TagOptionsScreen
import io.github.istudyatuni.notes.ui.settings.TagSettingsScreen
import io.github.istudyatuni.notes.ui.settings.TagSettingsViewModel
import io.github.istudyatuni.notes.ui.theme.RollingNotesTheme

class SettingsRootFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    return settingsContent(R.id.settings_root_body) {
      SettingsScreen(
        onBack = activity::closeSettings,
        onOpenTags = { activity.openSection(TagOptionsFragment::class.java) },
        onOpenArticles = { activity.openSection(ArticleSettingsFragment::class.java) },
        onOpenGroups = { activity.openSection(GroupSettingsFragment::class.java) },
        onOpenBackup = { activity.openSection(BackupSettingsFragment::class.java) },
        onOpenAppearance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          { activity.openSection(AppearanceSettingsFragment::class.java) }
        } else {
          null
        },
      )
    }
  }
}

class TagOptionsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val repository = (activity.application as NotesApplication).notesRepository
    return settingsContent(R.id.settings_tag_options_body) {
      val enabled by repository.searchOnTagTap.collectAsStateWithLifecycle()
      TagOptionsScreen(
        searchOnTagTap = enabled,
        onSearchOnTagTapChange = repository::setSearchOnTagTap,
        onManageTags = { activity.openSection(TagSettingsFragment::class.java) },
        onBack = activity::closeSection,
      )
    }
  }
}

class TagSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val repository = (activity.application as NotesApplication).notesRepository
    return settingsContent(R.id.settings_tag_body) {
      TagSettingsScreen(
        viewModel = viewModel { TagSettingsViewModel(repository) },
        onBack = activity::closeSection,
      )
    }
  }
}

class ArticleSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val repository = (activity.application as NotesApplication).notesRepository
    return settingsContent(R.id.settings_article_body) {
      val tabSize by repository.articleTabSize.collectAsStateWithLifecycle()
      val settings by repository.articleSettings.collectAsStateWithLifecycle()
      ArticleSettingsScreen(
        settings = settings,
        onSettingsChange = repository::setArticleSettings,
        tabSize = tabSize,
        onTabSizeChange = repository::setArticleTabSize,
        onManageArticles = { activity.openSection(ManageArticlesFragment::class.java) },
        onBack = activity::closeSection,
      )
    }
  }
}

class ManageArticlesFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val cache = (activity.application as NotesApplication).articles
    return settingsContent(R.id.settings_manage_articles_body) {
      ManageArticlesScreen(viewModel { ManageArticlesViewModel(cache) }, activity::closeSection)
    }
  }
}

class GroupSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val repository = (activity.application as NotesApplication).notesRepository
    return settingsContent(R.id.settings_group_body) {
      GroupSettingsScreen(
        viewModel = viewModel { GroupSettingsViewModel(repository) },
        onBack = activity::closeSection,
      )
    }
  }
}

class BackupSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    val application = activity.application as NotesApplication
    return settingsContent(R.id.settings_backup_body) {
      BackupSettingsScreen(
        viewModel = viewModel {
          BackupSettingsViewModel(application.notesRepository, application.contentResolver, createSavedStateHandle())
        },
        onBack = activity::closeSection,
      )
    }
  }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class AppearanceSettingsFragment : Fragment() {
  override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
    val activity = requireActivity() as SettingsActivity
    return settingsContent(R.id.settings_appearance_body) {
      AppearanceSettingsScreen(
        onBack = activity::closeSection,
        onOpenLanguage = ::openLanguageSettings,
      )
    }
  }

  private fun openLanguageSettings() {
    val activity = requireActivity()
    val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", activity.packageName, null))
    try {
      activity.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
      Toast.makeText(activity, R.string.app_language_unavailable, Toast.LENGTH_SHORT).show()
    }
  }
}

private fun Fragment.settingsContent(@IdRes viewId: Int, content: @Composable () -> Unit): ComposeView =
  ComposeView(requireContext()).apply {
    id = viewId
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    setContent {
      RollingNotesTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          Box(
            Modifier.fillMaxSize()
              .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
          ) {
            content()
          }
        }
      }
    }
  }
