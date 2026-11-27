# The group icon picker builds its keys from the Lucide drawable field names.
-keepclassmembers class com.composables.icons.lucide.R$drawable {
    public static int lucide_ic_*;
}

# Preserve the Java serialization format of drafts stored in SavedStateHandle.
-keep class io.github.istudyatuni.notes.ui.main.NoteDraft { *; }
-keep class io.github.istudyatuni.notes.data.NoteTimestamp { *; }
