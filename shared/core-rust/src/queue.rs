use crate::model::{PlayMode, PlayQueueState, QueueTrack};
use std::time::{Duration, Instant};

/// Manages playlist/folder playback queue and anti-double-skip auto-advance.
pub struct QueueScheduler {
    state: PlayQueueState,
    switch_guard_until: Option<Instant>,
    last_position_sec: u32,
    seen_expected_playing: bool,
    rng_seed: u64,
}

impl QueueScheduler {
    pub fn new(initial: Option<PlayQueueState>, play_mode: PlayMode) -> Self {
        let mut state = initial.unwrap_or_default();
        state.play_mode = play_mode;
        Self {
            state,
            switch_guard_until: None,
            last_position_sec: 0,
            seen_expected_playing: false,
            rng_seed: 0x9e37_79b9_7f4a_7c15,
        }
    }

    pub fn state(&self) -> &PlayQueueState {
        &self.state
    }

    pub fn set_play_mode(&mut self, mode: PlayMode) {
        self.state.play_mode = mode;
    }

    pub fn load_queue(&mut self, name: String, is_from_playlist: bool, tracks: Vec<QueueTrack>, start_index: u32) -> Option<&QueueTrack> {
        self.state.queue_source_name = name;
        self.state.is_from_playlist = is_from_playlist;
        self.state.tracks = tracks;
        self.state.current_index = if self.state.tracks.is_empty() {
            0
        } else {
            start_index.min((self.state.tracks.len() - 1) as u32)
        };
        self.arm_guard();
        self.current_track()
    }

    pub fn current_track(&self) -> Option<&QueueTrack> {
        self.state.tracks.get(self.state.current_index as usize)
    }

    pub fn select_index(&mut self, index: u32) -> Option<&QueueTrack> {
        if (index as usize) < self.state.tracks.len() {
            self.state.current_index = index;
            self.arm_guard();
            self.current_track()
        } else {
            None
        }
    }

    pub fn remove_index(&mut self, index: u32) {
        let idx = index as usize;
        if idx >= self.state.tracks.len() {
            return;
        }
        self.state.tracks.remove(idx);
        if self.state.tracks.is_empty() {
            self.state.current_index = 0;
        } else if (self.state.current_index as usize) >= self.state.tracks.len() {
            self.state.current_index = (self.state.tracks.len() - 1) as u32;
        } else if idx < self.state.current_index as usize {
            self.state.current_index -= 1;
        }
        if !self.state.tracks.is_empty() && !self.state.is_from_playlist {
            // Once user customizes the queue, switch to App-managed queue mode
            self.state.is_from_playlist = true;
        }
    }

    pub fn clear(&mut self) {
        self.state.tracks.clear();
        self.state.current_index = 0;
        self.state.is_from_playlist = false;
        self.state.queue_source_name.clear();
        self.switch_guard_until = None;
        self.seen_expected_playing = false;
    }

    pub fn release_takeover(&mut self) {
        self.state.is_from_playlist = false;
        self.switch_guard_until = None;
        self.seen_expected_playing = false;
    }

    /// Replace tracks when the underlying playlist is modified, preserving current track highlight if possible.
    pub fn replace_tracks_preserving_current(&mut self, tracks: Vec<QueueTrack>) {
        let prev = self.current_track().cloned();
        self.state.tracks = tracks;
        if self.state.tracks.is_empty() {
            self.state.current_index = 0;
            return;
        }
        if let Some(p) = prev {
            if let Some(pos) = self
                .state
                .tracks
                .iter()
                .position(|t| (t.disk == p.disk && t.idx == p.idx) || t.title == p.title)
            {
                self.state.current_index = pos as u32;
                return;
            }
        }
        if (self.state.current_index as usize) >= self.state.tracks.len() {
            self.state.current_index = (self.state.tracks.len() - 1) as u32;
        }
    }

    /// Manual "Next" button in playlist mode: always advances even during SingleLoop.
    pub fn advance_next_manual(&mut self) -> Option<&QueueTrack> {
        let len = self.state.tracks.len();
        if len == 0 {
            return None;
        }
        self.state.current_index = match self.state.play_mode {
            PlayMode::ListLoop | PlayMode::SingleLoop => ((self.state.current_index as usize + 1) % len) as u32,
            PlayMode::Shuffle => {
                if len == 1 {
                    0
                } else {
                    self.rng_seed = self.rng_seed.wrapping_mul(6364136223846793005).wrapping_add(1);
                    let mut next = ((self.rng_seed >> 32) as usize) % len;
                    if next == self.state.current_index as usize {
                        next = (next + 1) % len;
                    }
                    next as u32
                }
            }
        };
        self.arm_guard();
        self.current_track()
    }

    pub fn advance_next(&mut self) -> Option<&QueueTrack> {
        let len = self.state.tracks.len();
        if len == 0 {
            return None;
        }
        self.state.current_index = match self.state.play_mode {
            PlayMode::ListLoop => ((self.state.current_index as usize + 1) % len) as u32,
            PlayMode::SingleLoop => self.state.current_index,
            PlayMode::Shuffle => {
                if len == 1 {
                    0
                } else {
                    self.rng_seed = self.rng_seed.wrapping_mul(6364136223846793005).wrapping_add(1);
                    let mut next = ((self.rng_seed >> 32) as usize) % len;
                    if next == self.state.current_index as usize {
                        next = (next + 1) % len;
                    }
                    next as u32
                }
            }
        };
        self.arm_guard();
        self.current_track()
    }

    pub fn advance_prev(&mut self) -> Option<&QueueTrack> {
        let len = self.state.tracks.len();
        if len == 0 {
            return None;
        }
        self.state.current_index = if self.state.current_index == 0 {
            (len - 1) as u32
        } else {
            self.state.current_index - 1
        };
        self.arm_guard();
        self.current_track()
    }

    fn arm_guard(&mut self) {
        self.switch_guard_until = Some(Instant::now() + Duration::from_millis(1500));
        self.last_position_sec = 0;
        self.seen_expected_playing = false;
    }

    pub fn is_in_switch_guard(&self) -> bool {
        self.switch_guard_until
            .map(|until| Instant::now() < until)
            .unwrap_or(false)
    }

    /// Sync queue highlight from hardware :info: when in native directory mode.
    pub fn sync_from_info(&mut self, disk: i32, idx: i32) -> bool {
        if self.state.is_from_playlist || self.state.tracks.is_empty() {
            return false;
        }
        if let Some(pos) = self
            .state
            .tracks
            .iter()
            .position(|t| t.disk == disk && t.idx == idx)
        {
            if self.state.current_index != pos as u32 {
                self.state.current_index = pos as u32;
                return true;
            }
        }
        false
    }

    /// Evaluate incoming :info: status; returns next track to CMD_PONE if playlist auto-advance triggers.
    pub fn on_info_tick(
        &mut self,
        disk: i32,
        idx: i32,
        pos_sec: u32,
        duration_sec: u32,
        is_playing: bool,
    ) -> Option<&QueueTrack> {
        if disk == 998 || disk == 999 || !self.state.is_from_playlist || self.state.tracks.is_empty() {
            self.last_position_sec = pos_sec;
            return None;
        }
        if let Some(until) = self.switch_guard_until {
            if Instant::now() < until {
                self.last_position_sec = pos_sec;
                return None;
            }
            self.switch_guard_until = None;
        }

        let (exp_disk, exp_idx) = {
            let expected = self.current_track()?;
            (expected.disk, expected.idx)
        };
        if exp_disk == disk && exp_idx == idx {
            self.seen_expected_playing = true;
        }
        if !self.seen_expected_playing {
            self.last_position_sec = pos_sec;
            return None;
        }

        let drifted = exp_disk != disk || exp_idx != idx;
        // Proactive 1s early advance when still on expected track so hardware doesn't play local next track first.
        let early_end = !drifted
            && duration_sec > 1
            && is_playing
            && pos_sec >= duration_sec.saturating_sub(1);
        // Same-track natural end (e.g., stopped/reset to 0 at end).
        let near_end_same = !drifted
            && duration_sec > 0
            && self.last_position_sec >= duration_sec.saturating_sub(2)
            && (pos_sec <= 1 || !is_playing);
        // Fallback: if hardware preemptively started its local next track within the last 5s, keep playlist mode.
        let drifted_near_end = drifted
            && duration_sec > 0
            && self.last_position_sec >= duration_sec.saturating_sub(5)
            && pos_sec <= 3;

        self.last_position_sec = pos_sec;
        if early_end || near_end_same || drifted_near_end {
            self.advance_next()
        } else {
            None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_tracks() -> Vec<QueueTrack> {
        vec![
            QueueTrack { title: "T1".into(), source_name: "USB1".into(), fmt_label: "FLAC".into(), disk: 1, idx: 10, dir_path: "/".into() },
            QueueTrack { title: "T2".into(), source_name: "NAS".into(), fmt_label: "DSD64".into(), disk: 10, idx: 20, dir_path: "/".into() },
        ]
    }

    #[test]
    fn test_guard_prevents_double_skip_and_advances_on_end() {
        let mut qs = QueueScheduler::new(None, PlayMode::ListLoop);
        qs.load_queue("Test".into(), true, sample_tracks(), 0);

        // Inside 1500ms guard window: drifted old :info: should NOT trigger skip
        assert!(qs.on_info_tick(9, 99, 10, 200, true).is_none());

        // Clear guard manually for deterministic unit test
        qs.switch_guard_until = None;
        // Even after guard expires, if expected track hasn't been seen yet, do NOT loop-skip
        assert!(qs.on_info_tick(9, 99, 10, 200, true).is_none());

        // At 198/200, still playing normally; at 199/200 (last 1s), proactively advances to T2
        assert!(qs.on_info_tick(1, 10, 198, 200, true).is_none());
        let next = qs.on_info_tick(1, 10, 199, 200, true).unwrap();
        assert_eq!(next.title, "T2");
    }

    #[test]
    fn test_drifted_near_end_keeps_playlist_but_mid_song_drift_does_not() {
        let mut qs = QueueScheduler::new(None, PlayMode::ListLoop);
        qs.load_queue("Test".into(), true, sample_tracks(), 0);
        qs.switch_guard_until = None;

        // Mid-song drift: should NOT advance_next (allows lib.rs to switch to hardware dir mode)
        assert!(qs.on_info_tick(1, 10, 100, 200, true).is_none());
        assert!(qs.on_info_tick(9, 99, 0, 200, true).is_none());

        // Near-end drift (within last 5s, new track at pos <= 3): advances playlist to T2
        assert!(qs.on_info_tick(1, 10, 196, 200, true).is_none());
        let next = qs.on_info_tick(9, 99, 1, 200, true).unwrap();
        assert_eq!(next.title, "T2");
    }
}
