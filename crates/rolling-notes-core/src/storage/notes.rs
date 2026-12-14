use rusqlite::{Connection, OptionalExtension, Params, TransactionBehavior, params};
use std::sync::Arc;

use super::{Error, NotesStore, Result, Timestamp, trim_text, validate_day};

/// The original location of a promoted child. Undo verifies that both notes still belong there.
#[derive(Debug, Clone)]
pub struct NotePromotion {
    epoch: Arc<()>,
    note_id: i64,
    parent_id: i64,
    child_order: i64,
    group_id: i64,
    day: String,
}

impl NotePromotion {
    pub fn note_id(&self) -> i64 {
        self.note_id
    }

    pub fn parent_id(&self) -> i64 {
        self.parent_id
    }
}

#[derive(Clone, Copy)]
struct Position {
    id: i64,
    order: i64,
}

pub(super) enum Siblings<'a> {
    Roots(i64, &'a str),
    Children(i64),
}

impl Siblings<'_> {
    pub(super) fn free_position(&self, db: &Connection, order: i64) -> Result<()> {
        let siblings = self.positions(db)?;
        free_order(
            db,
            &siblings,
            order,
            order <= i64::MAX - siblings.len() as i64,
        )
    }

    pub(super) fn next_order(&self, db: &Connection) -> Result<i64> {
        let max: Option<i64> = match self {
            Self::Roots(group, day) => db.query_row(
                "SELECT MAX(sortOrder) FROM notes WHERE groupId = ?1 AND day = ?2",
                params![group, day],
                |r| r.get(0),
            ),
            Self::Children(parent) => db.query_row(
                "SELECT MAX(sortOrder) FROM notes WHERE parentId = ?1",
                [parent],
                |r| r.get(0),
            ),
        }?;
        max.unwrap_or(0)
            .checked_add(1)
            .ok_or(Error::Conflict("No higher sort position available"))
    }

    fn positions(&self, db: &Connection) -> Result<Vec<Position>> {
        fn read(db: &Connection, sql: &str, params: impl Params) -> Result<Vec<Position>> {
            let mut query = db.prepare_cached(sql)?;
            Ok(query
                .query_map(params, |r| {
                    Ok(Position {
                        id: r.get(0)?,
                        order: r.get(1)?,
                    })
                })?
                .collect::<rusqlite::Result<_>>()?)
        }
        match self {
            Self::Roots(group, day) => read(
                db,
                "SELECT id, sortOrder FROM notes WHERE groupId = ?1 AND day = ?2 ORDER BY sortOrder",
                params![group, day],
            ),
            Self::Children(parent) => read(
                db,
                "SELECT id, sortOrder FROM notes WHERE parentId = ?1 ORDER BY sortOrder",
                [parent],
            ),
        }
    }
}

fn root_location(db: &Connection, id: i64) -> Result<Option<(i64, String, i64)>> {
    Ok(db
        .query_row(
            "SELECT groupId, day, sortOrder FROM notes
         WHERE id = ?1 AND groupId IS NOT NULL AND day IS NOT NULL",
            [id],
            |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
        )
        .optional()?)
}

fn note_text(text: &str) -> Result<&str> {
    let text = trim_text(text);
    if text.is_empty() {
        return Err(Error::InvalidInput("A note requires nonblank text"));
    }
    Ok(text)
}

fn set_order(db: &Connection, id: i64, order: i64) -> Result<()> {
    db.prepare_cached("UPDATE notes SET sortOrder = ?1 WHERE id = ?2")?
        .execute(params![order, id])?;
    Ok(())
}

// Move contiguous positions starting with `order` toward the nearest gap in the specified direction.
// Updating from the gap first preserves the unique index after each statement.
fn free_order(db: &Connection, siblings: &[Position], order: i64, increase: bool) -> Result<()> {
    let Ok(index) = siblings.binary_search_by_key(&order, |p| p.order) else {
        return Ok(());
    };
    if increase {
        let mut end = index;
        while end + 1 < siblings.len()
            && siblings[end].order.checked_add(1) == Some(siblings[end + 1].order)
        {
            end += 1;
        }
        for p in siblings[index..=end].iter().rev() {
            set_order(
                db,
                p.id,
                p.order
                    .checked_add(1)
                    .ok_or(Error::Conflict("No higher sort position available"))?,
            )?;
        }
    } else {
        let mut start = index;
        while start > 0 && siblings[start].order.checked_sub(1) == Some(siblings[start - 1].order) {
            start -= 1;
        }
        for p in &siblings[start..=index] {
            set_order(
                db,
                p.id,
                p.order
                    .checked_sub(1)
                    .ok_or(Error::Conflict("No lower sort position available"))?,
            )?;
        }
    }
    Ok(())
}

fn move_in_list(db: &Connection, siblings: &[Position], id: i64, offset: i32) -> Result<()> {
    let Some(index) = siblings.iter().position(|p| p.id == id) else {
        return Ok(());
    };
    // Positions are in ascending order in this slice. The UI displays descending order.
    let target = index as i64 - i64::from(offset);
    if target < 0 || target >= siblings.len() as i64 {
        return Ok(());
    }
    let target = target as usize;
    // Imported positions can start at zero and can have gaps.
    let mut temporary = 0;
    for p in siblings {
        if p.order > temporary {
            break;
        }
        if p.order == temporary {
            temporary += 1;
        }
    }
    set_order(db, id, temporary)?;
    let mut vacant = siblings[index].order;
    let mut shift = |p: &Position| {
        set_order(db, p.id, vacant)?;
        vacant = p.order;
        Ok::<(), Error>(())
    };
    if target > index {
        for p in &siblings[index + 1..=target] {
            shift(p)?;
        }
    } else {
        for p in siblings[target..index].iter().rev() {
            shift(p)?;
        }
    }
    set_order(db, id, vacant)
}

impl NotesStore {
    pub fn add_note(
        &mut self,
        group_id: i64,
        day: &str,
        text: &str,
        created: Timestamp<'_>,
    ) -> Result<i64> {
        validate_day(day)?;
        let text = note_text(text)?;
        created.validate()?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let order = Siblings::Roots(group_id, day).next_order(&tx)?;
        tx.execute(
            "INSERT INTO notes(text, createdAt, createdZoneId, groupId, day, sortOrder)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
            params![
                text,
                created.date_time,
                created.zone_id,
                group_id,
                day,
                order
            ],
        )?;
        let id = tx.last_insert_rowid();
        tx.commit()?;
        Ok(id)
    }

    pub fn add_child_note(
        &mut self,
        parent_id: i64,
        text: &str,
        created: Timestamp<'_>,
    ) -> Result<i64> {
        let text = note_text(text)?;
        created.validate()?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let is_root: bool = tx.query_row(
            "SELECT EXISTS(SELECT 1 FROM notes WHERE id = ?1 AND groupId IS NOT NULL)",
            [parent_id],
            |r| r.get(0),
        )?;
        if !is_root {
            return Err(Error::InvalidInput("A child note requires a root parent"));
        }
        let order = Siblings::Children(parent_id).next_order(&tx)?;
        tx.execute(
            "INSERT INTO notes(text, createdAt, createdZoneId, parentId, sortOrder)
             VALUES (?1, ?2, ?3, ?4, ?5)",
            params![text, created.date_time, created.zone_id, parent_id, order],
        )?;
        let id = tx.last_insert_rowid();
        tx.commit()?;
        Ok(id)
    }

    pub fn update_note(&mut self, id: i64, text: &str, updated: Timestamp<'_>) -> Result<()> {
        let text = trim_text(text);
        updated.validate()?;
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let (original, audio): (String, bool) = tx.query_row(
            "SELECT text, EXISTS(SELECT 1 FROM audio WHERE noteId = ?1) FROM notes WHERE id = ?1",
            [id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?
        .ok_or(Error::Conflict("Note no longer exists"))?;
        if text.is_empty() && !audio {
            return Err(Error::InvalidInput("An empty note requires audio"));
        }
        if text != original {
            tx.execute(
                "UPDATE notes SET text = ?1, updatedAt = ?2, updatedZoneId = ?3 WHERE id = ?4",
                params![text, updated.date_time, updated.zone_id, id],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    pub fn move_root_note(&mut self, id: i64, offset: i32) -> Result<()> {
        if offset == 0 {
            return Ok(());
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        if let Some((group, day, _)) = root_location(&tx, id)? {
            move_in_list(
                &tx,
                &Siblings::Roots(group, &day).positions(&tx)?,
                id,
                offset,
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    pub fn move_child_note(&mut self, parent_id: i64, id: i64, offset: i32) -> Result<()> {
        if offset == 0 {
            return Ok(());
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        move_in_list(
            &tx,
            &Siblings::Children(parent_id).positions(&tx)?,
            id,
            offset,
        )?;
        tx.commit()?;
        Ok(())
    }

    pub fn transfer_root_note(
        &mut self,
        id: i64,
        source_group: i64,
        source_day: &str,
        target_group: i64,
        target_day: &str,
    ) -> Result<()> {
        self.transfer_root_notes(
            &[(id, source_day)],
            source_group,
            target_group,
            Some(target_day),
        )
    }

    /// Moves roots in display order. When no target day is provided, each root keeps its day.
    pub fn transfer_root_notes(
        &mut self,
        sources: &[(i64, &str)],
        source_group: i64,
        target_group: i64,
        target_day: Option<&str>,
    ) -> Result<()> {
        if let Some(day) = target_day {
            validate_day(day)?;
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        {
            let mut update = tx.prepare_cached(
                "UPDATE notes SET groupId = ?1, day = ?2, sortOrder = ?3
                WHERE id = ?4 AND parentId IS NULL AND groupId = ?5 AND day = ?6",
            )?;
            // Each move inserts at the top, so start with the last note in display order.
            for &(id, source_day) in sources.iter().rev() {
                validate_day(source_day)?;
                let day = target_day.unwrap_or(source_day);
                if source_group == target_group && source_day == day {
                    continue;
                }
                let order = Siblings::Roots(target_group, day).next_order(&tx)?;
                let changed = update.execute(params![
                    target_group,
                    day,
                    order,
                    id,
                    source_group,
                    source_day
                ])?;
                if changed != 1 {
                    return Err(Error::Conflict(
                        "Note no longer belongs to its original group and day",
                    ));
                }
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn move_under_note(
        &mut self,
        id: i64,
        previous_parent_id: Option<i64>,
        target_id: i64,
    ) -> Result<()> {
        if id == target_id || previous_parent_id == Some(target_id) {
            return Err(Error::InvalidInput("Select a different parent note"));
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        if root_location(&tx, target_id)?.is_none() {
            return Err(Error::Conflict("The destination must be a root note"));
        }
        let order = Siblings::Children(target_id).next_order(&tx)?;
        // A pending recording also needs its parent to remain a root until publication.
        let changed = tx.execute(
            "UPDATE notes SET parentId = ?1, sortOrder = ?2, groupId = NULL, day = NULL
             WHERE id = ?3 AND parentId IS ?4
             AND NOT EXISTS (SELECT 1 FROM notes WHERE parentId = ?3)
             AND NOT EXISTS (SELECT 1 FROM voice_drafts WHERE parentId = ?3)",
            params![target_id, order, id, previous_parent_id],
        )?;
        if changed != 1 {
            return Err(Error::Conflict("Note can no longer be moved"));
        }
        tx.commit()?;
        Ok(())
    }

    pub fn promote_child_note(&mut self, id: i64) -> Result<Option<NotePromotion>> {
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        let (parent, child_order): (Option<i64>, i64) = tx
            .query_row(
                "SELECT parentId, sortOrder FROM notes WHERE id = ?1",
                [id],
                |r| Ok((r.get(0)?, r.get(1)?)),
            )
            .optional()?
            .ok_or(Error::Conflict("Note no longer exists"))?;
        let Some(parent_id) = parent else {
            return Ok(None);
        };
        let (group_id, day, parent_order) = root_location(&tx, parent_id)?
            .ok_or(Error::Conflict("Parent is no longer a root note"))?;
        let roots = Siblings::Roots(group_id, &day).positions(&tx)?;
        let above = roots.len() - roots.partition_point(|p| p.order <= parent_order);
        let order = if parent_order < i64::MAX - above as i64 {
            free_order(&tx, &roots, parent_order + 1, true)?;
            parent_order + 1
        } else {
            // Shift the parent too, leaving its former slot available for the promoted child.
            free_order(&tx, &roots, parent_order, false)?;
            parent_order
        };
        tx.execute(
            "UPDATE notes SET parentId = NULL, groupId = ?1, day = ?2, sortOrder = ?3 WHERE id = ?4",
            params![group_id, day, order, id],
        )?;
        tx.commit()?;
        Ok(Some(NotePromotion {
            epoch: self.epoch.clone(),
            note_id: id,
            parent_id,
            child_order,
            group_id,
            day,
        }))
    }

    pub fn undo_promotion(&mut self, promotion: &NotePromotion) -> Result<()> {
        if !Arc::ptr_eq(&self.epoch, &promotion.epoch) {
            return Err(Error::Conflict(
                "promotion belongs to another database snapshot",
            ));
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        Siblings::Children(promotion.parent_id).free_position(&tx, promotion.child_order)?;
        let changed = tx.execute(
            "UPDATE notes SET parentId = ?1, sortOrder = ?2, groupId = NULL, day = NULL
            WHERE id = ?3 AND parentId IS NULL AND groupId = ?4 AND day = ?5
            AND EXISTS (SELECT 1 FROM notes WHERE id = ?1 AND groupId = ?4 AND day = ?5)
            AND NOT EXISTS (SELECT 1 FROM notes WHERE parentId = ?3)",
            params![
                promotion.parent_id,
                promotion.child_order,
                promotion.note_id,
                promotion.group_id,
                promotion.day
            ],
        )?;
        if changed != 1 {
            return Err(Error::Conflict("Promoted note can no longer be restored"));
        }
        tx.commit()?;
        Ok(())
    }

    pub fn delete_note(&mut self, id: i64) -> Result<()> {
        self.delete_notes(&[id])
    }

    pub fn delete_notes(&mut self, ids: &[i64]) -> Result<()> {
        if ids.is_empty() {
            return Ok(());
        }
        let tx = self
            .connection
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        {
            let mut delete = tx.prepare_cached("DELETE FROM notes WHERE id = ?1")?;
            for id in ids {
                delete.execute([id])?;
            }
        }
        tx.commit()?;
        self.cleanup_after_commit();
        Ok(())
    }
}
