package io.github.istudyatuni.notes.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.ui.DEFAULT_GROUP_ICON_KEY
import io.github.istudyatuni.notes.ui.groupIconDrawables

@Composable
internal fun GroupIconPickerDialog(
  selectedKey: String,
  onSelect: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var query by rememberSaveable { mutableStateOf("") }
  val searchTerm = query.trim().replace(' ', '-')
  val icons = remember { groupIconDrawables.entries.toList() }
  val results = remember(icons, searchTerm) {
    if (searchTerm.isEmpty()) icons else icons.filter { it.key.contains(searchTerm, ignoreCase = true) }
  }
  val visibleSelection = if (selectedKey in groupIconDrawables) selectedKey else DEFAULT_GROUP_ICON_KEY

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.choose_group_icon)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          modifier = Modifier.fillMaxWidth(),
          label = { Text(stringResource(R.string.search_group_icons)) },
          singleLine = true,
          keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
        )
        Box(Modifier.fillMaxWidth().height(288.dp), contentAlignment = Alignment.Center) {
          GroupIconGrid(
            icons = results,
            selectedKey = visibleSelection,
            onSelect = onSelect,
            modifier = Modifier.fillMaxSize(),
          )
          if (results.isEmpty()) {
            Text(stringResource(R.string.no_matching_group_icons))
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
    },
  )
}
