package io.github.istudyatuni.notes.data

import java.io.Serializable
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneId

data class NoteTimestamp(val dateTime: OffsetDateTime, val zoneId: ZoneId) : Serializable {
  companion object {
    fun now(clock: Clock = Clock.systemDefaultZone()): NoteTimestamp =
      NoteTimestamp(OffsetDateTime.now(clock), clock.zone)
  }
}
