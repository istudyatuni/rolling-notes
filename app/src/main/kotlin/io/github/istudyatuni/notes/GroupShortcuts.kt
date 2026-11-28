package io.github.istudyatuni.notes

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Icon
import android.os.PersistableBundle
import io.github.istudyatuni.notes.data.Group
import io.github.istudyatuni.notes.ui.groupIconDrawable
import kotlin.math.roundToInt

internal class GroupShortcuts(private val context: Context) {
  private val manager = context.getSystemService(ShortcutManager::class.java)

  fun requestPin(group: Group): Boolean {
    return try {
      manager != null && manager.isRequestPinShortcutSupported &&
        manager.requestPinShortcut(buildShortcut(group, manager), null)
    } catch (_: IllegalStateException) {
      // The activity may have gone into the background before the launcher received the request.
      false
    }
  }

  fun sync(groups: List<Group>) {
    val manager = manager ?: return
    val groupsById = groups.associateBy(Group::id)
    val updates = mutableListOf<ShortcutInfo>()
    val removed = mutableListOf<String>()
    val restored = mutableListOf<String>()
    for (shortcut in manager.pinnedShortcuts) {
      if (!shortcut.id.startsWith(ID_PREFIX)) continue
      val groupId = shortcut.id.removePrefix(ID_PREFIX).toLongOrNull() ?: continue
      val group = groupsById[groupId]
      if (group == null) {
        if (shortcut.isEnabled) removed.add(shortcut.id)
      } else {
        if (!shortcut.isEnabled) restored.add(shortcut.id)
        if (shortcut.shortLabel.toString() != label(group) ||
          shortcut.extras?.getString(ICON_KEY) != group.iconKey
        ) {
          updates.add(buildShortcut(group, manager))
        }
      }
    }
    if (removed.isNotEmpty()) manager.disableShortcuts(removed, context.getString(R.string.group_shortcut_deleted))
    if (restored.isNotEmpty()) manager.enableShortcuts(restored)
    if (updates.isNotEmpty()) manager.updateShortcuts(updates)
  }

  private fun label(group: Group): String =
    context.getString(R.string.group_shortcut_label, group.name ?: context.getString(R.string.default_group_name))

  private fun buildShortcut(group: Group, manager: ShortcutManager): ShortcutInfo {
    val visibleSize = minOf(manager.iconMaxWidth, manager.iconMaxHeight)
    val size = (visibleSize * (1 + 2 * AdaptiveIconDrawable.getExtraInsetFraction())).roundToInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    requireNotNull(context.getDrawable(R.drawable.ic_launcher_background)).apply {
      setBounds(0, 0, size, size)
      draw(canvas)
    }
    val inset = size / 4
    requireNotNull(context.getDrawable(groupIconDrawable(group.iconKey))).mutate().apply {
      setTint(context.getColor(R.color.launcher_foreground))
      setBounds(inset, inset, size - inset, size - inset)
      draw(canvas)
    }
    val intent = Intent(context, MainActivity::class.java).apply {
      action = ACTION_CREATE
      putExtra(EXTRA_GROUP_ID, group.id)
      flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return ShortcutInfo.Builder(context, "$ID_PREFIX${group.id}")
      .setShortLabel(label(group))
      .setIcon(Icon.createWithAdaptiveBitmap(bitmap))
      .setIntent(intent)
      .setExtras(PersistableBundle().apply { putString(ICON_KEY, group.iconKey) })
      .build()
  }

  companion object {
    private const val ID_PREFIX = "create-in-group-"
    private const val ICON_KEY = "iconKey"
    private const val ACTION_CREATE = "io.github.istudyatuni.notes.CREATE_GROUP_NOTE"
    private const val EXTRA_GROUP_ID = "groupId"

    fun targetGroup(intent: Intent): Long? =
      if (intent.action == ACTION_CREATE && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
        intent.getLongExtra(EXTRA_GROUP_ID, 0).takeIf { it > 0 }
      } else null
  }
}
