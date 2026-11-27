package io.github.istudyatuni.notes

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey

@Serializable data object Settings : NavKey

@Serializable data object GroupSettings : NavKey

@Serializable data object BackupSettings : NavKey
