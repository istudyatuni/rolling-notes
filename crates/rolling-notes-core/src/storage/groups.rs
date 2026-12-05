use super::{Error, NotesStore, Result, trim_text};
use rusqlite::{TransactionBehavior, params};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum GroupDeletionResult {
    Deleted,
    HasNotes,
    LastGroup,
}

fn group_name(name: &str) -> Result<&str> {
    let name = trim_text(name);
    if name.is_empty() {
        return Err(Error::InvalidInput("group name must contain text"));
    }
    Ok(name)
}

impl NotesStore {
    pub fn add_group(&mut self, name: &str, icon_key: &str) -> Result<i64> {
        let name = group_name(name)?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let previous: i64 = tx.query_row(
            "SELECT COALESCE(MAX(sortOrder), 0) FROM note_groups",
            [],
            |r| r.get(0),
        )?;
        let position = previous
            .checked_add(1)
            .ok_or(Error::Conflict("group positions exhausted"))?;
        tx.execute(
            "INSERT INTO note_groups(name, iconKey, sortOrder) VALUES (?1, ?2, ?3)",
            params![name, icon_key, position],
        )?;
        let id = tx.last_insert_rowid();
        tx.commit()?;
        Ok(id)
    }

    pub fn update_group(&mut self, id: i64, name: Option<&str>, icon_key: &str) -> Result<()> {
        let name = name.map(group_name).transpose()?;
        let changed = self.connection.execute(
            "UPDATE note_groups SET name = ?2, iconKey = ?3 WHERE id = ?1",
            params![id, name, icon_key],
        )?;
        if changed == 0 {
            return Err(Error::Conflict("group no longer exists"));
        }
        Ok(())
    }

    pub fn move_group(&mut self, id: i64, offset: i32) -> Result<()> {
        if offset == 0 {
            return Ok(());
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let mut positions = tx
            .prepare("SELECT id, sortOrder FROM note_groups ORDER BY sortOrder, id")?
            .query_map([], |r| Ok((r.get::<_, i64>(0)?, r.get::<_, i64>(1)?)))?
            .collect::<rusqlite::Result<Vec<_>>>()?;
        let Some(index) = positions.iter().position(|&(group, _)| group == id) else {
            return Ok(());
        };
        let Some(target) = index
            .checked_add_signed(offset as isize)
            .filter(|&i| i < positions.len())
        else {
            return Ok(());
        };
        let range = &mut positions[index.min(target)..=index.max(target)];
        let orders: Vec<_> = range.iter().map(|&(_, order)| order).collect();
        if index < target {
            range.rotate_left(1);
        } else {
            range.rotate_right(1);
        }
        {
            let mut update = tx.prepare("UPDATE note_groups SET sortOrder = ?1 WHERE id = ?2")?;
            for (&(group, _), order) in range.iter().zip(orders) {
                update.execute(params![order, group])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn delete_group(&mut self, id: i64) -> Result<GroupDeletionResult> {
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let (has_notes, has_other): (bool, bool) = tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM notes WHERE groupId = ?1),
                    EXISTS(SELECT 1 FROM note_groups WHERE id != ?1)",
            [id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )?;
        if has_notes {
            return Ok(GroupDeletionResult::HasNotes);
        }
        if !has_other {
            return Ok(GroupDeletionResult::LastGroup);
        }
        tx.execute("DELETE FROM note_groups WHERE id = ?1", [id])?;
        tx.commit()?;
        Ok(GroupDeletionResult::Deleted)
    }
}
