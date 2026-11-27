package io.github.istudyatuni.notes.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Relation

@Fts4(contentEntity = Note::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "notes_fts")
internal data class NoteFts(val text: String)

internal data class NoteSearchMatch(
  @Embedded val note: Note,
  @Relation(parentColumn = "parentId", entityColumn = "id") val parent: Note?,
)
