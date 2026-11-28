package io.github.istudyatuni.notes.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Group::class, Note::class, NoteFts::class, VoiceAttachment::class, VoiceDraft::class], version = 4, exportSchema = true)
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

    private val migration2To3 = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE audio (uuid TEXT NOT NULL PRIMARY KEY, noteId INTEGER NOT NULL,
          durationMs INTEGER NOT NULL, FOREIGN KEY(noteId) REFERENCES notes(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE UNIQUE INDEX index_audio_noteId ON audio(noteId)")
        db.execSQL("""CREATE TABLE voice_drafts (uuid TEXT NOT NULL PRIMARY KEY, groupId INTEGER NOT NULL,
          day TEXT NOT NULL, parentId INTEGER, createdAt TEXT NOT NULL, createdZoneId TEXT NOT NULL, intent TEXT NOT NULL,
          FOREIGN KEY(groupId) REFERENCES note_groups(id) ON DELETE RESTRICT,
          FOREIGN KEY(parentId) REFERENCES notes(id) ON DELETE RESTRICT)""")
        db.execSQL("CREATE INDEX index_voice_drafts_groupId ON voice_drafts(groupId)")
        db.execSQL("CREATE INDEX index_voice_drafts_parentId ON voice_drafts(parentId)")
      }
    }

    private val migration3To4 = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE audio ADD COLUMN waveform BLOB")
      }
    }

    fun open(context: Context, name: String = "notes.db"): NotesDatabase =
      Room.databaseBuilder<NotesDatabase>(context.applicationContext, name)
        .addMigrations(migration1To2, migration2To3, migration3To4)
        .addCallback(object : RoomDatabase.Callback() {
          override fun onCreate(db: SupportSQLiteDatabase) {
            db.execSQL("INSERT INTO note_groups (name, iconKey, sortOrder) VALUES (NULL, 'user', 1)")
          }
        })
        .build()
  }
}
