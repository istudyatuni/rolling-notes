package io.github.istudyatuni.notes.data

import androidx.room.TypeConverter
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME

internal class NotesConverters {
  @TypeConverter
  fun encodeWaveform(levels: List<Int>): ByteArray = ByteArray(levels.size) { levels[it].toByte() }

  @TypeConverter
  fun decodeWaveform(bytes: ByteArray): List<Int> = bytes.map { it.toInt() and 255 }

  @TypeConverter
  fun encodeDay(value: LocalDate): String = value.toString()

  @TypeConverter
  fun decodeDay(value: String): LocalDate = LocalDate.parse(value)

  @TypeConverter
  fun encodeDateTime(value: OffsetDateTime): String = value.format(ISO_OFFSET_DATE_TIME)

  @TypeConverter
  fun decodeDateTime(value: String): OffsetDateTime = OffsetDateTime.parse(value)

  @TypeConverter
  fun encodeZone(value: ZoneId): String = value.id

  @TypeConverter
  fun decodeZone(value: String): ZoneId = ZoneId.of(value)
}
