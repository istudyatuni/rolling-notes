package io.github.istudyatuni.notes.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Group::class, Note::class], version = 1, exportSchema = true)
@TypeConverters(NotesConverters::class)
internal abstract class NotesDatabase : RoomDatabase() {
  abstract fun notesDao(): NotesDao

  companion object {
    fun open(context: Context, name: String = "notes.db"): NotesDatabase =
      Room.databaseBuilder<NotesDatabase>(context.applicationContext, name)
        .addCallback(object : RoomDatabase.Callback() {
          override fun onCreate(db: SupportSQLiteDatabase) {
            db.execSQL("INSERT INTO note_groups (name, iconKey, sortOrder) VALUES (NULL, 'person', 1)")
          }
        })
        .build()
  }
}
