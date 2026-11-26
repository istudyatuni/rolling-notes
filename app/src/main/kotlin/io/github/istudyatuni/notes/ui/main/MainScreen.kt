package io.github.istudyatuni.notes.ui.main

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group
import java.time.LocalDate

@Composable
fun MainScreen(viewModel: MainScreenViewModel) {
  val context = LocalContext.current
  LifecycleResumeEffect(context, viewModel) {
    val receiver = object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        viewModel.refreshToday()
      }
    }
    val filter = IntentFilter().apply {
      addAction(Intent.ACTION_DATE_CHANGED)
      addAction(Intent.ACTION_TIME_CHANGED)
      addAction(Intent.ACTION_TIMEZONE_CHANGED)
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    viewModel.refreshToday()
    onPauseOrDispose { context.unregisterReceiver(receiver) }
  }

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  MainScreen(
    uiState = uiState,
    onSelectGroup = viewModel::selectGroup,
    onSelectDay = viewModel::selectDay,
    onShiftDay = viewModel::shiftDay,
    onShowToday = viewModel::showToday,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreen(
  uiState: MainScreenUiState,
  onSelectGroup: (Long) -> Unit,
  onSelectDay: (LocalDate) -> Unit,
  onShiftDay: (Long) -> Unit,
  onShowToday: () -> Unit,
) {
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(stringResource(R.string.notes_title)) },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
      )
    },
    bottomBar = {
      if (uiState is MainScreenUiState.Content) {
        GroupBar(uiState.groups, uiState.group.id, onSelectGroup)
      }
    },
  ) { innerPadding ->
    val content = Modifier.fillMaxSize().padding(innerPadding)
    when (uiState) {
      MainScreenUiState.Loading -> Box(content, contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
      is MainScreenUiState.Error -> Box(content.padding(16.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.notes_load_error), textAlign = TextAlign.Center)
      }
      is MainScreenUiState.Content -> key(uiState.group.id, uiState.day) {
        LazyColumn(
          modifier = content,
          contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          item {
            DayHeader(uiState, onSelectDay, onShiftDay, onShowToday)
          }
          val notes = uiState.notes
          when {
            notes == null -> item {
              Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
              }
            }
            notes.isEmpty() -> item {
              Box(Modifier.fillParentMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                  text = stringResource(R.string.empty_notes, uiState.group.displayName()),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.Center,
                )
              }
            }
            else -> items(notes, key = { it.note.id }) { entry ->
              NoteCard(entry)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun GroupBar(groups: List<Group>, selectedGroupId: Long, onSelectGroup: (Long) -> Unit) {
  NavigationBar {
    for (group in groups) {
      NavigationBarItem(
        selected = group.id == selectedGroupId,
        onClick = { onSelectGroup(group.id) },
        icon = {
          val icon = when (group.iconKey) {
            "person" -> Icons.Filled.Person
            "home" -> Icons.Filled.Home
            "favorite" -> Icons.Filled.Favorite
            "star" -> Icons.Filled.Star
            else -> Icons.AutoMirrored.Filled.List
          }
          Icon(icon, contentDescription = null)
        },
        label = {
          Text(group.displayName(), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        },
      )
    }
  }
}

@Composable
private fun Group.displayName(): String = name ?: stringResource(R.string.default_group_name)
