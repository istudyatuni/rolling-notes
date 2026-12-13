use rusqlite::{Connection, TransactionBehavior, params};
use serde::{Deserialize, Serialize};

use super::{Error, NotesStore, Result, trim_text};

#[derive(Clone, Debug, PartialEq, Eq, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct Tag {
    pub id: i64,
    pub name: String,
    /// Opaque sRGB, packed as 0xRRGGBB.
    pub color: i32,
}

pub struct TagUsage {
    pub tag: Tag,
    pub note_count: i64,
}

pub struct NewTag {
    pub name: String,
    pub color: i32,
}

fn validated_name(name: &str) -> Result<&str> {
    let name = trim_text(name);
    if name.is_empty() || name.contains(['\n', '\r', '\0']) {
        return Err(Error::InvalidInput("expected a nonempty tag on one line"));
    }
    Ok(name)
}

pub(super) fn insert_tag(db: &Connection, id: Option<i64>, name: &str, color: i32) -> Result<i64> {
    let name = validated_name(name)?;
    db.execute(
        "INSERT INTO tags(id, name, normalizedName, color) VALUES (?1, ?2, ?3, ?4)",
        params![id, name, name.to_lowercase(), color],
    )?;
    Ok(db.last_insert_rowid())
}

impl NotesStore {
    pub fn tags(&self) -> Result<Vec<TagUsage>> {
        let mut stmt = self.connection.prepare(
            "SELECT id, name, color, (SELECT count(*) FROM note_tags WHERE tagId = tags.id)
             FROM tags ORDER BY normalizedName",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(TagUsage {
                tag: Tag {
                    id: row.get(0)?,
                    name: row.get(1)?,
                    color: row.get(2)?,
                },
                note_count: row.get(3)?,
            })
        })?;
        Ok(rows.collect::<rusqlite::Result<_>>()?)
    }

    pub fn add_tag(&self, name: &str, color: i32) -> Result<i64> {
        insert_tag(&self.connection, None, name, color)
    }

    pub fn update_tag(&self, id: i64, name: &str, color: i32) -> Result<()> {
        let name = validated_name(name)?;
        if self.connection.execute(
            "UPDATE tags SET name = ?2, normalizedName = ?3, color = ?4 WHERE id = ?1",
            params![id, name, name.to_lowercase(), color],
        )? == 0
        {
            return Err(Error::Conflict("tag no longer exists"));
        }
        Ok(())
    }

    pub fn delete_tag(&self, id: i64) -> Result<()> {
        self.connection
            .execute("DELETE FROM tags WHERE id = ?1", [id])?;
        Ok(())
    }

    /// Create pending tags and replace the selection together. A stale selection
    /// must never clear the old links or leave unused new tags behind.
    pub fn set_note_tags(
        &mut self,
        note_id: i64,
        existing: &[i64],
        new_tags: &[NewTag],
    ) -> Result<()> {
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        if !tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM notes WHERE id = ?1)",
            [note_id],
            |r| r.get::<_, bool>(0),
        )? {
            return Err(Error::Conflict("note no longer exists"));
        }
        tx.execute("DELETE FROM note_tags WHERE noteId = ?1", [note_id])?;
        {
            let mut link = tx.prepare("INSERT INTO note_tags(noteId, tagId) VALUES (?1, ?2)")?;
            for &id in existing {
                link.execute([note_id, id])?;
            }
            for tag in new_tags {
                let id = insert_tag(&tx, None, &tag.name, tag.color)?;
                link.execute([note_id, id])?;
            }
        }
        tx.commit()?;
        Ok(())
    }
}
