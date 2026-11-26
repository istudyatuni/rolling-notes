package io.github.istudyatuni.notes.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group

@Composable
internal fun Group.displayName(): String = name ?: stringResource(R.string.default_group_name)

internal enum class GroupIcon(val key: String, val label: Int, val image: ImageVector) {
  Person("person", R.string.group_icon_person, Icons.Filled.Person),
  Home("home", R.string.group_icon_home, Icons.Filled.Home),
  Favorite("favorite", R.string.group_icon_favorite, Icons.Filled.Favorite),
  Star("star", R.string.group_icon_star, Icons.Filled.Star),
  List("list", R.string.group_icon_list, Icons.AutoMirrored.Filled.List);

  companion object {
    fun forKey(key: String): GroupIcon = entries.firstOrNull { it.key == key } ?: List
  }
}
