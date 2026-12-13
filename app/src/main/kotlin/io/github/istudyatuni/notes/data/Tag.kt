package io.github.istudyatuni.notes.data

/** Color is stored as opaque 0xRRGGBB, independent of the current theme. */
data class Tag(val id: Long, val name: String, val color: Int)

data class TagUsage(val tag: Tag, val noteCount: Long)

data class NewTag(val name: String, val color: Int) : java.io.Serializable
