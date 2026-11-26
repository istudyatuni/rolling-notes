package io.github.istudyatuni.notes.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.istudyatuni.notes.R

@Composable
fun MainScreen(viewModel: MainScreenViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  MainScreen(uiState)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreen(uiState: MainScreenUiState) {
  Scaffold(
    topBar = {
      CenterAlignedTopAppBar(
        title = { Text(stringResource(R.string.notes_title)) },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer,
          titleContentColor = MaterialTheme.colorScheme.primary,
        ),
      )
    },
  ) { innerPadding ->
    val content = Modifier.fillMaxSize().padding(innerPadding)
    when (uiState) {
      MainScreenUiState.Loading -> Box(content, contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
      is MainScreenUiState.Error -> Box(content.padding(16.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.notes_load_error))
      }
      is MainScreenUiState.Success -> NotesContent(uiState, content)
    }
  }
}

@Composable
private fun NotesContent(state: MainScreenUiState.Success, modifier: Modifier) {
  if (state.notes.isEmpty()) {
    val groupName = state.group.name ?: stringResource(R.string.default_group_name)
    Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
      Text(stringResource(R.string.empty_notes, groupName))
    }
    return
  }

  LazyColumn(
    modifier = modifier,
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(state.notes, key = { it.note.id }) { entry ->
      Card(Modifier.fillMaxWidth()) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(entry.note.text)
          entry.children.forEach { child ->
            Text(child.text, modifier = Modifier.padding(start = 12.dp))
          }
        }
      }
    }
  }
}
