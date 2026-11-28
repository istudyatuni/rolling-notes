package io.github.istudyatuni.notes.ui

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.composables.icons.lucide.R as LucideResources
import io.github.istudyatuni.notes.R
import io.github.istudyatuni.notes.data.Group

internal const val DEFAULT_GROUP_ICON_KEY = "list"

private const val LUCIDE_DRAWABLE_PREFIX = "lucide_ic_"

internal val groupIconDrawables by lazy {
  LucideResources.drawable::class.java.fields
    .filter { it.name.startsWith(LUCIDE_DRAWABLE_PREFIX) }
    .sortedBy { it.name }
    .associate { field ->
      field.name.removePrefix(LUCIDE_DRAWABLE_PREFIX).replace('_', '-') to field.getInt(null)
    }
}

internal fun groupIconDrawable(key: String): Int =
  groupIconDrawables[key] ?: LucideResources.drawable.lucide_ic_list

@Composable
internal fun GroupIcon(key: String, contentDescription: String? = null) {
  Icon(painterResource(groupIconDrawable(key)), contentDescription)
}

@Composable
internal fun Group.displayName(): String = name ?: stringResource(R.string.default_group_name)
