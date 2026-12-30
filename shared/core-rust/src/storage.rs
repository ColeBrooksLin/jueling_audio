use crate::error::CoreError;
use crate::model::{NasProfile, PlayMode, PlayQueueState, PlaylistSummary, QueueTrack};
use rusqlite::{params, Connection};
use std::path::Path;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

pub struct Storage {
    conn: Mutex<Connection>,
}

fn now_sec() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
}

impl Storage {
    pub fn open(db_path: &Path) -> Result<Self, CoreError> {
        if let Some(parent) = db_path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let conn = Connection::open(db_path)?;
        conn.execute_batch(
            "
            PRAGMA journal_mode = WAL;
            PRAGMA foreign_keys = ON;

            CREATE TABLE IF NOT EXISTS playlists (
                id            INTEGER PRIMARY KEY AUTOINCREMENT,
                name          TEXT NOT NULL,
                is_system_fav INTEGER NOT NULL DEFAULT 0,
                sort_order    INTEGER NOT NULL DEFAULT 0,
                created_at    INTEGER NOT NULL,
                updated_at    INTEGER NOT NULL
            );

            INSERT INTO playlists (id, name, is_system_fav, sort_order, created_at, updated_at)
            SELECT 1, '我喜欢的音乐', 1, 0, strftime('%s','now'), strftime('%s','now')
            WHERE NOT EXISTS (SELECT 1 FROM playlists WHERE is_system_fav = 1);

            CREATE TABLE IF NOT EXISTS playlist_tracks (
                id           INTEGER PRIMARY KEY AUTOINCREMENT,
                playlist_id  INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
                position     INTEGER NOT NULL,
                title        TEXT NOT NULL,
                source_name  TEXT NOT NULL,
                fmt_label    TEXT NOT NULL DEFAULT '',
                disk         INTEGER NOT NULL,
                idx          INTEGER NOT NULL,
                dir_path     TEXT NOT NULL DEFAULT '',
                added_at     INTEGER NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_playlist_tracks_pid
                ON playlist_tracks(playlist_id, position);

            CREATE TABLE IF NOT EXISTS nas_profiles (
                id                INTEGER PRIMARY KEY AUTOINCREMENT,
                ip                TEXT NOT NULL UNIQUE,
                username          TEXT NOT NULL,
                password          TEXT NOT NULL,
                last_shares_json  TEXT NOT NULL DEFAULT '[]',
                updated_at        INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS app_prefs (
                key   TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE TABLE IF NOT EXISTS track_index (
                id        INTEGER PRIMARY KEY AUTOINCREMENT,
                disk      INTEGER NOT NULL,
                idx       INTEGER NOT NULL,
                title     TEXT NOT NULL,
                full_path TEXT NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_track_index_disk_idx ON track_index(disk, idx);
            CREATE INDEX IF NOT EXISTS idx_track_index_title ON track_index(title);
            ",
        )?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn list_playlists(&self) -> Result<Vec<PlaylistSummary>, CoreError> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT p.id, p.name, p.is_system_fav, COUNT(t.id)
             FROM playlists p
             LEFT JOIN playlist_tracks t ON t.playlist_id = p.id
             GROUP BY p.id
             ORDER BY p.is_system_fav DESC, p.sort_order ASC, p.id ASC",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(PlaylistSummary {
                id: row.get(0)?,
                name: row.get(1)?,
                is_system_fav: row.get::<_, i64>(2)? != 0,
                track_count: row.get::<_, i64>(3)? as u32,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn replace_track_index(&self, entries: &[(i32, i32, String, String)]) -> Result<(), CoreError> {
        let mut conn = self.conn.lock().unwrap();
        let tx = conn.transaction()?;
        tx.execute("DELETE FROM track_index", [])?;
        {
            let mut stmt = tx.prepare(
                "INSERT INTO track_index (disk, idx, title, full_path) VALUES (?1, ?2, ?3, ?4)",
            )?;
            for (disk, idx, title, full_path) in entries {
                stmt.execute(params![disk, idx, title, full_path])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn count_track_index(&self) -> usize {
        let conn = self.conn.lock().unwrap();
        conn.query_row("SELECT COUNT(*) FROM track_index", [], |r| r.get::<_, i64>(0))
            .unwrap_or(0)
            .max(0) as usize
    }

    pub fn lookup_full_path(&self, disk: i32, idx: i32, title: &str) -> Option<String> {
        let conn = self.conn.lock().unwrap();
        if let Ok(path) = conn.query_row(
            "SELECT full_path FROM track_index WHERE disk = ?1 AND idx = ?2 LIMIT 1",
            params![disk, idx],
            |r| r.get::<_, String>(0),
        ) {
            return Some(path);
        }
        conn.query_row(
            "SELECT full_path FROM track_index WHERE disk = ?1 AND title = ?2 LIMIT 1",
            params![disk, title],
            |r| r.get::<_, String>(0),
        )
        .ok()
        .or_else(|| {
            conn.query_row(
                "SELECT full_path FROM track_index WHERE title = ?1 LIMIT 1",
                params![title],
                |r| r.get::<_, String>(0),
            )
            .ok()
        })
    }

    pub fn query_tracks_in_dir(&self, disk: i32, full_path: &str) -> Vec<QueueTrack> {
        self.query_tracks_by_sql(
            "SELECT disk, idx, title, full_path FROM track_index
             WHERE disk = ?1 AND full_path = ?2
             ORDER BY id ASC",
            params![disk, full_path],
        )
    }

    pub fn query_tracks_under_path(&self, disk: i32, path_prefix: &str) -> Vec<QueueTrack> {
        let sub_pattern = format!("{path_prefix} / %");
        self.query_tracks_by_sql(
            "SELECT disk, idx, title, full_path FROM track_index
             WHERE disk = ?1 AND (full_path = ?2 OR full_path LIKE ?3)
             ORDER BY id ASC",
            params![disk, path_prefix, sub_pattern],
        )
    }

    fn query_tracks_by_sql<P: rusqlite::Params>(&self, sql: &str, p: P) -> Vec<QueueTrack> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = match conn.prepare(sql) {
            Ok(s) => s,
            Err(_) => return Vec::new(),
        };
        let rows = match stmt.query_map(p, |r| {
            let d: i32 = r.get(0)?;
            let idx: i32 = r.get(1)?;
            let title: String = r.get(2)?;
            let full_path: String = r.get(3)?;
            Ok(QueueTrack {
                title,
                source_name: full_path.clone(),
                fmt_label: String::new(),
                disk: d,
                idx,
                dir_path: full_path,
            })
        }) {
            Ok(r) => r,
            Err(_) => return Vec::new(),
        };
        rows.filter_map(Result::ok).collect()
    }

    pub fn create_playlist(&self, name: &str) -> Result<i64, CoreError> {
        let conn = self.conn.lock().unwrap();
        let ts = now_sec();
        conn.execute(
            "INSERT INTO playlists (name, is_system_fav, sort_order, created_at, updated_at)
             VALUES (?1, 0, 100, ?2, ?2)",
            params![name.trim(), ts],
        )?;
        Ok(conn.last_insert_rowid())
    }

    pub fn delete_playlist(&self, playlist_id: i64) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "DELETE FROM playlists WHERE id = ?1 AND is_system_fav = 0",
            params![playlist_id],
        )?;
        Ok(())
    }

    pub fn get_playlist_tracks(&self, playlist_id: i64) -> Result<Vec<QueueTrack>, CoreError> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT title, source_name, fmt_label, disk, idx, dir_path
             FROM playlist_tracks
             WHERE playlist_id = ?1
             ORDER BY position ASC, id ASC",
        )?;
        let rows = stmt.query_map(params![playlist_id], |row| {
            Ok(QueueTrack {
                title: row.get(0)?,
                source_name: row.get(1)?,
                fmt_label: row.get(2)?,
                disk: row.get(3)?,
                idx: row.get(4)?,
                dir_path: row.get(5)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn add_track_to_playlist(&self, playlist_id: i64, track: &QueueTrack) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap();
        let exists: i64 = conn.query_row(
            "SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id = ?1 AND title = ?2 AND source_name = ?3",
            params![playlist_id, track.title, track.source_name],
            |r| r.get(0),
        )?;
        if exists > 0 {
            return Ok(());
        }
        let max_pos: i64 = conn
            .query_row(
                "SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlist_id = ?1",
                params![playlist_id],
                |r| r.get(0),
            )
            .unwrap_or(-1);
        conn.execute(
            "INSERT INTO playlist_tracks (playlist_id, position, title, source_name, fmt_label, disk, idx, dir_path, added_at)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)",
            params![
                playlist_id,
                max_pos + 1,
                track.title,
                track.source_name,
                track.fmt_label,
                track.disk,
                track.idx,
                track.dir_path,
                now_sec()
            ],
        )?;
        Ok(())
    }

    pub fn add_tracks_to_playlist(&self, playlist_id: i64, tracks: &[QueueTrack]) -> Result<usize, CoreError> {
        let mut conn = self.conn.lock().unwrap();
        let tx = conn.transaction()?;
        let mut next_pos: i64 = tx
            .query_row(
                "SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlist_id = ?1",
                params![playlist_id],
                |r| r.get(0),
            )
            .unwrap_or(0);
        let ts = now_sec();
        let mut added = 0usize;
        for track in tracks {
            let exists: i64 = tx.query_row(
                "SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id = ?1 AND title = ?2 AND source_name = ?3",
                params![playlist_id, track.title, track.source_name],
                |r| r.get(0),
            )?;
            if exists > 0 {
                continue;
            }
            tx.execute(
                "INSERT INTO playlist_tracks (playlist_id, position, title, source_name, fmt_label, disk, idx, dir_path, added_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)",
                params![
                    playlist_id,
                    next_pos,
                    track.title,
                    track.source_name,
                    track.fmt_label,
                    track.disk,
                    track.idx,
                    track.dir_path,
                    ts
                ],
            )?;
            next_pos += 1;
            added += 1;
        }
        if added > 0 {
            tx.execute("UPDATE playlists SET updated_at = ?1 WHERE id = ?2", params![ts, playlist_id])?;
        }
        tx.commit()?;
        Ok(added)
    }

    pub fn remove_track_at(&self, playlist_id: i64, index: u32) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap();
        let target_id: Option<i64> = conn
            .query_row(
                "SELECT id FROM playlist_tracks WHERE playlist_id = ?1 ORDER BY position ASC, id ASC LIMIT 1 OFFSET ?2",
                params![playlist_id, index],
                |r| r.get(0),
            )
            .ok();
        if let Some(id) = target_id {
            conn.execute("DELETE FROM playlist_tracks WHERE id = ?1", params![id])?;
        }
        Ok(())
    }

    pub fn update_playlist_track_location(
        &self,
        playlist_id: i64,
        old_disk: i32,
        old_idx: i32,
        title: &str,
        new_disk: i32,
        new_idx: i32,
    ) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "UPDATE playlist_tracks SET disk = ?1, idx = ?2 WHERE playlist_id = ?3 AND disk = ?4 AND idx = ?5 AND title = ?6",
            params![new_disk, new_idx, playlist_id, old_disk, old_idx, title],
        )?;
        Ok(())
    }

    pub fn remove_playlist_tracks_matching(&self, playlist_id: i64, keys: &[String]) -> Result<usize, CoreError> {
        if keys.is_empty() {
            return Ok(0);
        }
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT id, title, disk, idx FROM playlist_tracks WHERE playlist_id = ?1",
        )?;
        let rows: Vec<(i64, String, i32, i32)> = stmt
            .query_map(params![playlist_id], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?)))?
            .filter_map(|r| r.ok())
            .collect();
        drop(stmt);
        let mut removed = 0usize;
        for (id, title, disk, idx) in rows {
            let key = format!("{playlist_id}|{title}|{disk}|{idx}");
            if keys.iter().any(|k| k == &key) {
                conn.execute("DELETE FROM playlist_tracks WHERE id = ?1", params![id])?;
                removed += 1;
            }
        }
        Ok(removed)
    }

    pub fn toggle_favorite(&self, track: &QueueTrack) -> Result<bool, CoreError> {
        let conn = self.conn.lock().unwrap();
        let existing: Option<i64> = conn
            .query_row(
                "SELECT id FROM playlist_tracks WHERE playlist_id = 1 AND title = ?1 AND source_name = ?2 LIMIT 1",
                params![track.title, track.source_name],
                |r| r.get(0),
            )
            .ok();
        if let Some(id) = existing {
            conn.execute("DELETE FROM playlist_tracks WHERE id = ?1", params![id])?;
            return Ok(false);
        }
        drop(conn);
        self.add_track_to_playlist(1, track)?;
        Ok(true)
    }

    pub fn is_favorite(&self, title: &str) -> Result<bool, CoreError> {
        let conn = self.conn.lock().unwrap();
        let count: i64 = conn.query_row(
            "SELECT COUNT(*) FROM playlist_tracks WHERE playlist_id = 1 AND title = ?1",
            params![title],
            |r| r.get(0),
        )?;
        Ok(count > 0)
    }

    pub fn save_nas_profile(&self, profile: &NasProfile) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap();
        let shares_json = serde_json::to_string(&profile.last_shares).unwrap_or_else(|_| "[]".to_string());
        conn.execute(
            "INSERT INTO nas_profiles (ip, username, password, last_shares_json, updated_at)
             VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(ip) DO UPDATE SET
               username = excluded.username,
               password = excluded.password,
               last_shares_json = excluded.last_shares_json,
               updated_at = excluded.updated_at",
            params![profile.ip, profile.username, profile.password, shares_json, now_sec()],
        )?;
        Ok(())
    }

    pub fn load_latest_nas_profile(&self) -> Result<Option<NasProfile>, CoreError> {
        let conn = self.conn.lock().unwrap();
        let mut stmt = conn.prepare(
            "SELECT ip, username, password, last_shares_json FROM nas_profiles ORDER BY updated_at DESC LIMIT 1",
        )?;
        let mut rows = stmt.query([])?;
        if let Some(row) = rows.next()? {
            let shares_json: String = row.get(3)?;
            let last_shares = serde_json::from_str(&shares_json).unwrap_or_default();
            Ok(Some(NasProfile {
                ip: row.get(0)?,
                username: row.get(1)?,
                password: row.get(2)?,
                last_shares,
            }))
        } else {
            Ok(None)
        }
    }

    pub fn set_pref(&self, key: &str, val: &str) -> Result<(), CoreError> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO app_prefs (key, value) VALUES (?1, ?2)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![key, val],
        )?;
        Ok(())
    }

    pub fn get_pref(&self, key: &str) -> Result<Option<String>, CoreError> {
        let conn = self.conn.lock().unwrap();
        let val = conn
            .query_row("SELECT value FROM app_prefs WHERE key = ?1", params![key], |r| r.get(0))
            .ok();
        Ok(val)
    }

    pub fn save_queue_snapshot(&self, queue: &PlayQueueState) -> Result<(), CoreError> {
        if let Ok(json) = serde_json::to_string(queue) {
            self.set_pref("active_queue_json", &json)?;
        }
        Ok(())
    }

    pub fn load_queue_snapshot(&self) -> Result<Option<PlayQueueState>, CoreError> {
        if let Some(json) = self.get_pref("active_queue_json")? {
            if let Ok(q) = serde_json::from_str::<PlayQueueState>(&json) {
                return Ok(Some(q));
            }
        }
        Ok(None)
    }

    pub fn load_play_mode(&self) -> PlayMode {
        self.get_pref("play_mode")
            .ok()
            .flatten()
            .map(|s| PlayMode::from_str_lossy(&s))
            .unwrap_or(PlayMode::ListLoop)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    #[test]
    fn test_playlist_crud_and_favorites() {
        let dir = tempdir().unwrap();
        let db = Storage::open(&dir.path().join("test.db")).unwrap();

        let pls = db.list_playlists().unwrap();
        assert_eq!(pls.len(), 1);
        assert!(pls[0].is_system_fav);

        let track = QueueTrack {
            title: "Hotel California".into(),
            source_name: "USB1".into(),
            fmt_label: "DSD64".into(),
            disk: 1,
            idx: 12,
            dir_path: "/Eagles".into(),
        };
        assert!(db.toggle_favorite(&track).unwrap());
        assert!(db.is_favorite("Hotel California").unwrap());
        assert!(!db.toggle_favorite(&track).unwrap());
        assert!(!db.is_favorite("Hotel California").unwrap());

        let custom_id = db.create_playlist("试音天碟").unwrap();
        db.add_track_to_playlist(custom_id, &track).unwrap();
        assert_eq!(db.get_playlist_tracks(custom_id).unwrap().len(), 1);
    }
}
