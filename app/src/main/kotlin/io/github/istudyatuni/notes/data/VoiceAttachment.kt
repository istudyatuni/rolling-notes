package io.github.istudyatuni.notes.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import io.github.istudyatuni.notes.voice.WAVEFORM_SIZE
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "audio", foreignKeys = [
  ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["noteId"], onDelete = ForeignKey.CASCADE),
], indices = [Index(value = ["noteId"], unique = true)])
data class VoiceAttachment(
  @PrimaryKey val uuid: String,
  val noteId: Long,
  val durationMs: Long,
  val waveform: List<Int>? = null,
) {
  init {
    require(waveform == null || (waveform.size == WAVEFORM_SIZE && waveform.all { it in 0..255 }))
  }
}

@Entity(tableName = "voice_drafts", foreignKeys = [
  ForeignKey(entity = Group::class, parentColumns = ["id"], childColumns = ["groupId"], onDelete = ForeignKey.RESTRICT),
  ForeignKey(entity = Note::class, parentColumns = ["id"], childColumns = ["parentId"], onDelete = ForeignKey.RESTRICT),
], indices = [Index("groupId"), Index("parentId")])
internal data class VoiceDraft(
  @PrimaryKey val uuid: String,
  val groupId: Long,
  val day: LocalDate,
  val parentId: Long?,
  val createdAt: OffsetDateTime,
  val createdZoneId: ZoneId,
  val intent: DraftIntent = DraftIntent.Record,
)

internal enum class DraftIntent { Record, Save, Discard }

internal data class NoteWithAudio(
  @Embedded val note: Note,
  @Relation(parentColumn = "id", entityColumn = "noteId") val audio: VoiceAttachment?,
)

internal data class NoteTree(
  @Embedded val note: NoteWithAudio,
  @Relation(entity = Note::class, parentColumn = "id", entityColumn = "parentId") val children: List<NoteWithAudio>,
)

internal fun durationLabel(ms: Long): String = String.format(Locale.ROOT, "%02d:%02d", ms / 60000, ms / 1000 % 60)
