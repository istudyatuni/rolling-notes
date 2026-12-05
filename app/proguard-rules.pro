# The group icon picker builds its keys from the Lucide drawable field names.
-keepclassmembers class com.composables.icons.lucide.R$drawable {
    public static int lucide_ic_*;
}

# Preserve the Java serialization format of drafts stored in SavedStateHandle.
-keep class io.github.istudyatuni.notes.ui.main.NoteDraft { *; }
-keep class io.github.istudyatuni.notes.data.NoteTimestamp { *; }

# JNA looks up native entry points, callbacks and structure fields by name.
-keep class com.sun.jna.** { *; }
-keep class uniffi.rolling_notes_ffi.** extends com.sun.jna.Structure { *; }
-keep interface uniffi.rolling_notes_ffi.** extends com.sun.jna.Callback { *; }
-keepclasseswithmembers,includedescriptorclasses class uniffi.rolling_notes_ffi.** {
    native <methods>;
}

# JNA also exposes desktop window handles. Android uses its direct native mapping API.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window
