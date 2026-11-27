package io.github.istudyatuni.notes.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Group::class, Note::class, NoteFts::class], version = 2, exportSchema = true)
@TypeConverters(NotesConverters::class)
internal abstract class NotesDatabase : RoomDatabase() {
  abstract fun notesDao(): NotesDao

  companion object {
    private val migration1To2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE VIRTUAL TABLE `notes_fts` USING FTS4(`text` TEXT NOT NULL, tokenize=unicode61, content=`notes`)")
        db.execSQL("INSERT INTO notes_fts(notes_fts) VALUES ('rebuild')")
      }
    }

    fun open(context: Context, name: String = "notes.db"): NotesDatabase =
      Room.databaseBuilder<NotesDatabase>(context.applicationContext, name)
        .addMigrations(migration1To2)
        .addCallback(object : RoomDatabase.Callback() {
          override fun onCreate(db: SupportSQLiteDatabase) {
            db.execSQL("INSERT INTO note_groups (name, iconKey, sortOrder) VALUES (NULL, 'user', 1)")
          }
        })
        .build()
  }
}
