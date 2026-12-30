pub mod error;
pub mod lyrics;
pub mod model;
pub mod protocol;
pub mod queue;
pub mod storage;
pub mod transport;

uniffi::setup_scaffolding!();

use error::CoreError;
use model::*;
use protocol::*;
use queue::QueueScheduler;
use std::collections::{HashMap, HashSet, VecDeque};
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use storage::Storage;
use tokio::runtime::Runtime;
use tokio::sync::mpsc;
use transport::control::{spawn_control_loop, ControlEvent};
use transport::discovery::spawn_discovery;
use transport::image::ImageFetcher;

#[uniffi::export(callback_interface)]
pub trait CoreCallback: Send + Sync {
    fn on_snapshot(&self, snapshot: AppSnapshot);
    fn on_toast(&self, message: String);
    fn on_nas_shares_found(&self, ip: String, shares: Vec<String>);
}

struct PendingPlay {
    disk: i32,
    idx: i32,
    title: String,
    sent_at: Instant,
    auto_skip_attempts: u32,
}

struct ValidationJob {
    playlist_id: i64,
    tracks: Vec<QueueTrack>,
    cursor: usize,
    current_matches: Vec<(i32, i32, String)>,
    healed_count: u32,
    invalid_keys: Vec<String>,
}

struct IndexCrawlJob {
    queue: VecDeque<(i32, i32, String)>,
    visited: HashSet<(i32, i32)>,
    collected_tracks: Vec<(i32, i32, String, String)>,
    current_dir: Option<(i32, i32, String)>,
    dir_count: usize,
    pending_signature: String,
}

struct FolderAddJob {
    playlist_id: i64,
    folder_name: String,
    queue: VecDeque<(i32, i32, String)>,
    visited: HashSet<(i32, i32)>,
    collected_tracks: Vec<QueueTrack>,
    current_dir: Option<(i32, i32, String)>,
}

struct InnerState {
    snapshot: AppSnapshot,
    scheduler: QueueScheduler,
    cover_front: bool,
    pending_nas_ip: String,
    pending_nas_shares: Vec<String>,
    pending_play: Option<PendingPlay>,
    validation: Option<ValidationJob>,
    path_stack: Vec<String>,
    root_disks: HashMap<i32, String>,
    index_crawl: Option<IndexCrawlJob>,
    folder_add: Option<FolderAddJob>,
    pending_manual_index: bool,
    startup_index_done: bool,
}

#[derive(uniffi::Object)]
pub struct JuelingCore {
    rt: Runtime,
    storage: Arc<Storage>,
    image_fetcher: Arc<ImageFetcher>,
    callback: Arc<dyn CoreCallback>,
    state: Arc<Mutex<InnerState>>,
    ip_tx: mpsc::Sender<String>,
    cmd_tx: mpsc::Sender<String>,
}

#[uniffi::export]
impl JuelingCore {
    #[uniffi::constructor]
    pub fn new(
        data_dir: String,
        cache_dir: String,
        callback: Box<dyn CoreCallback>,
    ) -> Result<Arc<Self>, CoreError> {
        let rt = Runtime::new()?;
        let db_path = PathBuf::from(&data_dir).join("jueling.db");
        let storage = Arc::new(Storage::open(&db_path)?);
        let cover_dir = PathBuf::from(&cache_dir).join("covers");
        let image_fetcher = Arc::new(ImageFetcher::new(cover_dir.clone()));

        let play_mode = storage.load_play_mode();
        let saved_queue = storage.load_queue_snapshot().ok().flatten();
        let scheduler = QueueScheduler::new(saved_queue, play_mode);

        let mut snapshot = AppSnapshot::default();
        snapshot.playlists = storage.list_playlists()?;
        snapshot.queue = scheduler.state().clone();
        snapshot.player.play_mode = play_mode;
        snapshot.settings.auto_lyrics = storage
            .get_pref("auto_lyrics")?
            .map(|v| v == "1")
            .unwrap_or(true);

        let last_ip = storage.get_pref("last_device_ip")?.unwrap_or_default();
        let (ip_tx, ip_rx) = mpsc::channel::<String>(8);
        let (cmd_tx, cmd_rx) = mpsc::channel::<String>(64);
        let (disc_tx, mut disc_rx) = mpsc::channel(32);
        let (ctrl_tx, mut ctrl_rx) = mpsc::channel::<ControlEvent>(64);

        let state = Arc::new(Mutex::new(InnerState {
            snapshot,
            scheduler,
            cover_front: true,
            pending_nas_ip: String::new(),
            pending_nas_shares: Vec::new(),
            pending_play: None,
            validation: None,
            path_stack: Vec::new(),
            root_disks: HashMap::new(),
            index_crawl: None,
            folder_add: None,
            pending_manual_index: false,
            startup_index_done: false,
        }));
        let cb: Arc<dyn CoreCallback> = Arc::from(callback);

        let _guard = rt.enter();
        spawn_discovery(disc_tx);
        spawn_control_loop(ip_rx, cmd_rx, ctrl_tx, cover_dir);

        if !last_ip.is_empty() {
            let _ = ip_tx.try_send(last_ip);
        }

        // Event aggregator loop
        let state_ev = Arc::clone(&state);
        let storage_ev = Arc::clone(&storage);
        let cb_ev = Arc::clone(&cb);
        let ip_tx_ev = ip_tx.clone();
        let cmd_tx_ev = cmd_tx.clone();

        rt.spawn(async move {
            let mut index_ticker = tokio::time::interval(Duration::from_secs(300));
            index_ticker.tick().await;
            loop {
                tokio::select! {
                    _ = index_ticker.tick() => {
                        let should_check = {
                            let st = state_ev.lock().unwrap();
                            matches!(st.snapshot.connection, ConnectionStatus::Connected { .. })
                                && st.snapshot.browser.current_disk < 0
                                && !st.snapshot.browser.is_search_mode
                                && st.index_crawl.is_none()
                                && st.validation.is_none()
                        };
                        if should_check {
                            let _ = cmd_tx_ev.try_send(cmd_pdir(0, 0));
                        }
                    }
                    Some(dev) = disc_rx.recv() => {
                        let mut st = state_ev.lock().unwrap();
                        let now_ms = std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_millis() as i64)
                            .unwrap_or(0);
                        let mut found = false;
                        for d in &mut st.snapshot.devices {
                            if d.ip == dev.ip {
                                d.last_seen_epoch_ms = now_ms;
                                found = true;
                            }
                        }
                        if !found && st.snapshot.devices.len() < 5 {
                            let is_first = st.snapshot.devices.is_empty();
                            st.snapshot.devices.push(DiscoveredDevice {
                                ip: dev.ip.clone(),
                                last_seen_epoch_ms: now_ms,
                                is_selected: is_first,
                            });
                            if is_first && matches!(st.snapshot.connection, ConnectionStatus::Disconnected) {
                                st.snapshot.connection = ConnectionStatus::Connecting { ip: dev.ip.clone() };
                                let _ = ip_tx_ev.try_send(dev.ip.clone());
                            }
                        }
                        let is_selected_dev = st
                            .snapshot
                            .devices
                            .iter()
                            .any(|d| d.ip == dev.ip && d.is_selected);
                        let snap = st.snapshot.clone();
                        drop(st);
                        cb_ev.on_snapshot(snap);
                        if is_selected_dev {
                            if let Some(frame) = parse_inbound_line(&dev.payload) {
                                handle_frame(&state_ev, &storage_ev, &cb_ev, &cmd_tx_ev, frame);
                            }
                        }
                    }
                    Some(ev) = ctrl_rx.recv() => {
                        match ev {
                            ControlEvent::Connected(ip) => {
                                let mut st = state_ev.lock().unwrap();
                                st.snapshot.connection = ConnectionStatus::Connected { ip: ip.clone() };
                                let _ = storage_ev.set_pref("last_device_ip", &ip);
                                let snap = st.snapshot.clone();
                                drop(st);
                                cb_ev.on_snapshot(snap);
                                cb_ev.on_toast("连接数播成功".to_string());
                                let _ = cmd_tx_ev.try_send(cmd_pdir(0, 0));
                            }
                            ControlEvent::Disconnected(ip) => {
                                let mut st = state_ev.lock().unwrap();
                                st.snapshot.connection = ConnectionStatus::Disconnected;
                                let snap = st.snapshot.clone();
                                drop(st);
                                cb_ev.on_snapshot(snap);
                                let _ = ip;
                            }
                            ControlEvent::CoverSaved { path, .. } => {
                                let mut st = state_ev.lock().unwrap();
                                st.snapshot.player.cover_file_path = Some(path);
                                let snap = st.snapshot.clone();
                                drop(st);
                                cb_ev.on_snapshot(snap);
                            }
                            ControlEvent::Line(line) => {
                                if let Some(frame) = parse_inbound_line(&line) {
                                    handle_frame(&state_ev, &storage_ev, &cb_ev, &cmd_tx_ev, frame);
                                }
                            }
                        }
                    }
                }
            }
        });

        Ok(Arc::new(Self {
            rt,
            storage,
            image_fetcher,
            callback: cb,
            state,
            ip_tx,
            cmd_tx,
        }))
    }

    pub fn connect_device(&self, ip: String) {
        let mut st = self.state.lock().unwrap();
        for d in &mut st.snapshot.devices {
            d.is_selected = d.ip == ip;
        }
        st.snapshot.connection = ConnectionStatus::Connecting { ip: ip.clone() };
        let snap = st.snapshot.clone();
        drop(st);
        let _ = self.ip_tx.try_send(ip);
        self.callback.on_snapshot(snap);
    }

    pub fn refresh_sources(&self) {
        self.send_raw(cmd_pdir(0, 0));
    }

    pub fn rebuild_track_index(&self) {
        {
            let mut st = self.state.lock().unwrap();
            if st.index_crawl.is_some() {
                drop(st);
                self.callback.on_toast("曲库索引正在后台建立中，请稍候...".to_string());
                return;
            }
            st.pending_manual_index = true;
        }
        self.callback.on_toast("正在检查首层源并后台重建全量索引...".to_string());
        self.send_raw(cmd_pdir(0, 0));
    }

    pub fn delete_source(&self, disk: i32) {
        self.send_raw(cmd_dele(disk));
        self.send_raw(cmd_pdir(0, 0));
        self.callback.on_toast("已从数播移除该媒体源".to_string());
    }

    pub fn rescan_source(&self, disk: i32, item_type: String) {
        if let Some(ch) = item_type.chars().next() {
            self.send_raw(cmd_scan(disk, ch));
            self.callback.on_toast("已发送重新扫描指令".to_string());
        }
    }

    pub fn open_dir(&self, disk: i32, idx: i32) {
        if disk == 998 || disk == 999 {
            {
                let mut st = self.state.lock().unwrap();
                st.scheduler.release_takeover();
                st.pending_play = None;
                st.snapshot.queue = st.scheduler.state().clone();
                let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
            }
            if disk == 998 {
                self.send_raw(cmd_dlna('6'));
                self.callback.on_toast("已开启 AirPlay 接收（已暂停歌单接管）".to_string());
            } else {
                self.send_raw(cmd_dlna('5'));
                self.callback.on_toast("已开启 DLNA 接收（已暂停歌单接管）".to_string());
            }
            self.emit_snapshot();
        } else {
            {
                let mut st = self.state.lock().unwrap();
                if let Some(title) = st
                    .snapshot
                    .browser
                    .items
                    .iter()
                    .find(|it| it.is_dir && it.disk == disk && it.idx == idx)
                    .map(|it| it.title.clone())
                {
                    if st.snapshot.browser.current_disk < 0 {
                        st.path_stack = vec![title];
                    } else if st.path_stack.last() != Some(&title) {
                        st.path_stack.push(title);
                    }
                }
            }
            self.send_raw(cmd_ldir(disk, idx));
        }
    }

    pub fn go_parent_or_refresh(&self) {
        let mut st = self.state.lock().unwrap();
        let disk = st.snapshot.browser.current_disk;
        let idx = st.snapshot.browser.current_dir_idx;
        if !st.path_stack.is_empty() {
            st.path_stack.pop();
        }
        drop(st);
        self.send_raw(cmd_pdir(disk, idx));
    }

    pub fn search(&self, keyword: String) {
        if keyword.trim().is_empty() {
            self.refresh_sources();
        } else {
            self.send_raw(cmd_srch(&keyword));
        }
    }

    pub fn scan_nas_shares(&self, ip: String, user: String, pass: String) {
        let mut st = self.state.lock().unwrap();
        st.pending_nas_ip = ip.clone();
        st.pending_nas_shares.clear();
        drop(st);
        self.send_raw(cmd_nasv(&ip, &user, &pass));
    }

    pub fn mount_nas_shares(&self, ip: String, user: String, pass: String, shares: Vec<String>) {
        let _ = self.storage.save_nas_profile(&NasProfile {
            ip: ip.clone(),
            username: user.clone(),
            password: pass.clone(),
            last_shares: shares.clone(),
        });
        for s in shares {
            self.send_raw(cmd_nass(&ip, &user, &pass, &s));
        }
    }

    pub fn load_latest_nas_profile(&self) -> Option<NasProfile> {
        self.storage.load_latest_nas_profile().ok().flatten()
    }

    pub fn create_playlist(&self, name: String) -> Result<i64, CoreError> {
        let id = self.storage.create_playlist(&name)?;
        self.refresh_playlists_snapshot();
        Ok(id)
    }

    pub fn delete_playlist(&self, playlist_id: i64) {
        let _ = self.storage.delete_playlist(playlist_id);
        self.refresh_playlists_snapshot();
    }

    pub fn get_playlist_tracks(&self, playlist_id: i64) -> Vec<QueueTrack> {
        let mut tracks = self.storage.get_playlist_tracks(playlist_id).unwrap_or_default();
        let root_disks = self.state.lock().unwrap().root_disks.clone();
        for t in &mut tracks {
            let raw = if t.dir_path.is_empty() { &t.source_name } else { &t.dir_path };
            let clean = strip_legacy_digits(raw);
            if !clean.contains(" / ") && !clean.starts_with("//") {
                if let Some(full) = self.storage.lookup_full_path(t.disk, t.idx, &t.title) {
                    t.dir_path = full;
                } else if let Some(root) = root_disks.get(&t.disk) {
                    t.dir_path = if clean.is_empty() {
                        root.clone()
                    } else {
                        format!("{root} / {clean}")
                    };
                } else {
                    t.dir_path = clean;
                }
            } else {
                t.dir_path = clean;
            }
        }
        tracks
    }

    pub fn toggle_quick_favorite(&self, mut track: QueueTrack) {
        if !track.dir_path.contains(" / ") {
            if let Some(full) = self.storage.lookup_full_path(track.disk, track.idx, &track.title) {
                track.dir_path = full.clone();
                if track.source_name.is_empty() {
                    track.source_name = full;
                }
            }
        }
        if let Ok(added) = self.storage.toggle_favorite(&track) {
            self.refresh_playlists_snapshot();
            self.callback.on_toast(if added {
                "♥ 已添加到「我喜欢的音乐」".to_string()
            } else {
                "已从「我喜欢的音乐」移除".to_string()
            });
        }
    }

    pub fn add_track_to_playlist(&self, playlist_id: i64, mut track: QueueTrack) {
        if !track.dir_path.contains(" / ") {
            if let Some(full) = self.storage.lookup_full_path(track.disk, track.idx, &track.title) {
                track.dir_path = full.clone();
                if track.source_name.is_empty() {
                    track.source_name = full;
                }
            }
        }
        let _ = self.storage.add_track_to_playlist(playlist_id, &track);
        self.refresh_playlists_snapshot();
    }

    pub fn add_tracks_to_playlist(&self, playlist_id: i64, mut tracks: Vec<QueueTrack>) {
        for t in &mut tracks {
            if !t.dir_path.contains(" / ") {
                if let Some(full) = self.storage.lookup_full_path(t.disk, t.idx, &t.title) {
                    t.dir_path = full.clone();
                    if t.source_name.is_empty() {
                        t.source_name = full;
                    }
                }
            }
        }
        let added = self.storage.add_tracks_to_playlist(playlist_id, &tracks).unwrap_or(0);
        self.refresh_playlists_snapshot();
        self.callback.on_toast(if added > 0 {
            format!("已将 {added} 首曲目加入歌单")
        } else {
            "所选曲目均已在歌单中".to_string()
        });
    }

    pub fn add_tracks_to_favorites(&self, tracks: Vec<QueueTrack>) {
        let fav_id = self
            .storage
            .list_playlists()
            .ok()
            .and_then(|pls| pls.into_iter().find(|p| p.is_system_fav).map(|p| p.id))
            .unwrap_or(1);
        let added = self.storage.add_tracks_to_playlist(fav_id, &tracks).unwrap_or(0);
        self.refresh_playlists_snapshot();
        self.callback.on_toast(if added > 0 {
            format!("♥ 已收藏 {added} 首曲目")
        } else {
            "所选曲目均已收藏".to_string()
        });
    }

    pub fn add_folder_to_playlist(
        &self,
        playlist_id: i64,
        disk: i32,
        idx: i32,
        folder_name: String,
        full_path: String,
    ) {
        let indexed = self.storage.query_tracks_under_path(disk, &full_path);
        if !indexed.is_empty() {
            let added = self.storage.add_tracks_to_playlist(playlist_id, &indexed).unwrap_or(0);
            self.refresh_playlists_snapshot();
            self.callback.on_toast(if added > 0 {
                format!("已将「{folder_name}」共 {added} 首曲目加入歌单")
            } else {
                format!("「{folder_name}」曲目均已在歌单中")
            });
            return;
        }
        {
            let mut st = self.state.lock().unwrap();
            if st.index_crawl.is_some() || st.folder_add.is_some() {
                drop(st);
                self.callback.on_toast("正在后台扫描目录，请稍候再试".to_string());
                return;
            }
            let mut visited = HashSet::new();
            visited.insert((disk, idx));
            st.folder_add = Some(FolderAddJob {
                playlist_id,
                folder_name: folder_name.clone(),
                queue: VecDeque::new(),
                visited,
                collected_tracks: Vec::new(),
                current_dir: Some((disk, idx, full_path)),
            });
        }
        self.callback.on_toast(format!("正在读取「{folder_name}」并加入歌单..."));
        self.send_raw(cmd_ldir(disk, idx));
    }

    pub fn remove_track_from_playlist(&self, playlist_id: i64, index: u32) {
        let _ = self.storage.remove_track_at(playlist_id, index);
        self.refresh_playlists_snapshot();
    }

    pub fn validate_playlist(&self, playlist_id: i64) {
        let tracks = self.storage.get_playlist_tracks(playlist_id).unwrap_or_default();
        if tracks.is_empty() {
            self.callback.on_toast("歌单为空，无需校验".to_string());
            return;
        }
        let first_kw = search_keyword_for_title(&tracks[0].title);
        {
            let mut st = self.state.lock().unwrap();
            let prefix = format!("{playlist_id}|");
            st.snapshot.invalid_track_keys.retain(|k| !k.starts_with(&prefix));
            st.validation = Some(ValidationJob {
                playlist_id,
                tracks,
                cursor: 0,
                current_matches: Vec::new(),
                healed_count: 0,
                invalid_keys: Vec::new(),
            });
        }
        self.callback.on_toast("正在静默校验歌单路径（不中断当前播放）...".to_string());
        self.send_raw(cmd_srch(&first_kw));
    }

    pub fn clear_invalid_tracks(&self, playlist_id: i64) {
        let prefix = format!("{playlist_id}|");
        let keys: Vec<String> = {
            let mut st = self.state.lock().unwrap();
            let matched: Vec<String> = st
                .snapshot
                .invalid_track_keys
                .iter()
                .filter(|k| k.starts_with(&prefix))
                .cloned()
                .collect();
            st.snapshot.invalid_track_keys.retain(|k| !k.starts_with(&prefix));
            matched
        };
        let removed = self
            .storage
            .remove_playlist_tracks_matching(playlist_id, &keys)
            .unwrap_or(0);
        self.refresh_playlists_snapshot();
        self.callback.on_toast(if removed > 0 {
            format!("已清除 {removed} 首失效歌曲")
        } else {
            "当前没有已标记的失效歌曲，请先点击「校验」".to_string()
        });
    }

    pub fn play_playlist(&self, playlist_id: i64, start_index: u32) {
        let tracks = self.storage.get_playlist_tracks(playlist_id).unwrap_or_default();
        let name = self
            .storage
            .list_playlists()
            .ok()
            .and_then(|v| v.into_iter().find(|p| p.id == playlist_id))
            .map(|p| p.name)
            .unwrap_or_else(|| "歌单".to_string());
        let cmd = {
            let mut st = self.state.lock().unwrap();
            let c = st.scheduler.load_queue(name, true, tracks, start_index).cloned();
            st.snapshot.queue = st.scheduler.state().clone();
            let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
            if let Some(ref t) = c {
                st.pending_play = Some(PendingPlay {
                    disk: t.disk,
                    idx: t.idx,
                    title: t.title.clone(),
                    sent_at: Instant::now(),
                    auto_skip_attempts: 0,
                });
            }
            c.map(|t| cmd_pone(t.disk, t.idx))
        };
        if let Some(c) = cmd {
            self.send_raw(c);
        }
        self.emit_snapshot();
    }

    pub fn play_dir_track(&self, dir_name: String, tracks: Vec<QueueTrack>, start_index: u32) {
        let cmd = {
            let mut st = self.state.lock().unwrap();
            let is_takeover = st.snapshot.browser.is_search_mode;
            let queue_name = if is_takeover {
                "搜索结果".to_string()
            } else {
                dir_name
            };
            let c = st
                .scheduler
                .load_queue(queue_name, is_takeover, tracks, start_index)
                .cloned();
            st.snapshot.queue = st.scheduler.state().clone();
            let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
            if let Some(ref t) = c {
                st.pending_play = Some(PendingPlay {
                    disk: t.disk,
                    idx: t.idx,
                    title: t.title.clone(),
                    sent_at: Instant::now(),
                    auto_skip_attempts: 0,
                });
            }
            c.map(|t| cmd_pone(t.disk, t.idx))
        };
        if let Some(c) = cmd {
            self.send_raw(c);
        }
        self.emit_snapshot();
    }

    pub fn play_queue_index(&self, index: u32) {
        let cmd = {
            let mut st = self.state.lock().unwrap();
            let c = st.scheduler.select_index(index).cloned();
            st.snapshot.queue = st.scheduler.state().clone();
            let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
            if let Some(ref t) = c {
                st.pending_play = Some(PendingPlay {
                    disk: t.disk,
                    idx: t.idx,
                    title: t.title.clone(),
                    sent_at: Instant::now(),
                    auto_skip_attempts: 0,
                });
            }
            c.map(|t| cmd_pone(t.disk, t.idx))
        };
        if let Some(c) = cmd {
            self.send_raw(c);
        }
        self.emit_snapshot();
    }

    pub fn remove_queue_index(&self, index: u32) {
        let mut st = self.state.lock().unwrap();
        st.scheduler.remove_index(index);
        st.snapshot.queue = st.scheduler.state().clone();
        let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
        drop(st);
        self.emit_snapshot();
    }

    pub fn clear_queue(&self) {
        let mut st = self.state.lock().unwrap();
        st.scheduler.clear();
        st.snapshot.queue = st.scheduler.state().clone();
        let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
        drop(st);
        self.emit_snapshot();
    }

    pub fn toggle_play(&self) {
        self.send_raw(cmd_play().to_string());
    }

    pub fn next_track(&self) {
        let maybe_cmd = {
            let mut st = self.state.lock().unwrap();
            if st.scheduler.state().is_from_playlist {
                let c = st.scheduler.advance_next_manual().cloned();
                st.snapshot.queue = st.scheduler.state().clone();
                let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
                if let Some(ref t) = c {
                    st.pending_play = Some(PendingPlay {
                        disk: t.disk,
                        idx: t.idx,
                        title: t.title.clone(),
                        sent_at: Instant::now(),
                        auto_skip_attempts: 0,
                    });
                }
                c.map(|t| cmd_pone(t.disk, t.idx))
            } else {
                st.pending_play = None;
                None
            }
        };
        match maybe_cmd {
            Some(c) => {
                self.send_raw(c);
                self.emit_snapshot();
            }
            None => self.send_raw(cmd_next().to_string()),
        }
    }

    pub fn prev_track(&self) {
        let maybe_cmd = {
            let mut st = self.state.lock().unwrap();
            if st.scheduler.state().is_from_playlist {
                let c = st.scheduler.advance_prev().cloned();
                st.snapshot.queue = st.scheduler.state().clone();
                let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
                if let Some(ref t) = c {
                    st.pending_play = Some(PendingPlay {
                        disk: t.disk,
                        idx: t.idx,
                        title: t.title.clone(),
                        sent_at: Instant::now(),
                        auto_skip_attempts: 0,
                    });
                }
                c.map(|t| cmd_pone(t.disk, t.idx))
            } else {
                st.pending_play = None;
                None
            }
        };
        match maybe_cmd {
            Some(c) => {
                self.send_raw(c);
                self.emit_snapshot();
            }
            None => self.send_raw(cmd_prev().to_string()),
        }
    }

    pub fn toggle_mute(&self) {
        self.send_raw(cmd_mute().to_string());
    }

    pub fn seek(&self, sec: u32) {
        self.send_raw(cmd_seek(sec));
    }

    pub fn set_volume(&self, vol: u8) {
        self.send_raw(cmd_svol(vol));
    }

    pub fn cycle_play_mode(&self) {
        let mut st = self.state.lock().unwrap();
        let next_mode = match st.scheduler.state().play_mode {
            PlayMode::ListLoop => PlayMode::Shuffle,
            PlayMode::Shuffle => PlayMode::SingleLoop,
            PlayMode::SingleLoop => PlayMode::ListLoop,
        };
        let is_playlist = st.scheduler.state().is_from_playlist;
        st.scheduler.set_play_mode(next_mode);
        st.snapshot.player.play_mode = next_mode;
        st.snapshot.queue = st.scheduler.state().clone();
        let _ = self.storage.set_pref("play_mode", next_mode.as_str());
        drop(st);
        if !is_playlist {
            self.send_raw(cmd_mode().to_string());
        }
        self.emit_snapshot();
    }

    pub fn set_dsd_output(&self, mode: DsdOutputMode) {
        self.send_raw(cmd_dopf(mode).to_string());
    }

    pub fn toggle_dsd_swap(&self) {
        self.send_raw(cmd_dlrf().to_string());
    }

    pub fn toggle_gapless(&self) {
        self.send_raw(cmd_gapl().to_string());
    }

    pub fn set_pcm_filter(&self, index: u8) {
        self.send_raw(cmd_dacp(index));
    }

    pub fn set_dsd_filter(&self, index: u8) {
        self.send_raw(cmd_dacd(index));
    }

    pub fn toggle_backlight(&self) {
        self.send_raw(cmd_doff().to_string());
    }

    pub fn standby_device(&self) {
        self.send_raw(cmd_sdby().to_string());
    }

    pub fn clear_device_settings(&self) {
        self.send_raw(cmd_clrd().to_string());
    }

    pub fn toggle_cover_face(&self) {
        let (ip, cmd) = {
            let mut st = self.state.lock().unwrap();
            let ip = match &st.snapshot.connection {
                ConnectionStatus::Connected { ip } => ip.clone(),
                _ => return,
            };
            let disk = st.snapshot.player.disk;
            let idx = st.snapshot.player.idx;
            let cmd = if st.cover_front {
                cmd_imag(disk, idx)
            } else {
                cmd_back(disk, idx)
            };
            st.cover_front = !st.cover_front;
            (ip, cmd)
        };
        let fetcher = Arc::clone(&self.image_fetcher);
        let state = Arc::clone(&self.state);
        let cb = Arc::clone(&self.callback);
        self.rt.spawn(async move {
            if let Some(path) = fetcher.fetch_command_image(&ip, &cmd, "face").await {
                let mut st = state.lock().unwrap();
                st.snapshot.player.cover_file_path = Some(path);
                let snap = st.snapshot.clone();
                drop(st);
                cb.on_snapshot(snap);
            }
        });
    }

    fn send_raw(&self, cmd: String) {
        let _ = self.cmd_tx.try_send(cmd);
    }

    fn refresh_playlists_snapshot(&self) {
        if let Ok(pls) = self.storage.list_playlists() {
            let mut st = self.state.lock().unwrap();
            if st.scheduler.state().is_from_playlist {
                let src_name = st.scheduler.state().queue_source_name.clone();
                if let Some(pl) = pls.iter().find(|p| p.name == src_name) {
                    if let Ok(tracks) = self.storage.get_playlist_tracks(pl.id) {
                        st.scheduler.replace_tracks_preserving_current(tracks);
                        st.snapshot.queue = st.scheduler.state().clone();
                        let _ = self.storage.save_queue_snapshot(&st.snapshot.queue);
                    }
                }
            }
            st.snapshot.playlists = pls;
            let cur_title = st.snapshot.player.track_title.clone();
            st.snapshot.player.is_current_fav = self.storage.is_favorite(&cur_title).unwrap_or(false);
            for item in &mut st.snapshot.browser.items {
                if !item.is_dir {
                    item.is_fav = self.storage.is_favorite(&item.title).unwrap_or(false);
                }
            }
        }
        self.emit_snapshot();
    }

    fn emit_snapshot(&self) {
        let snap = self.state.lock().unwrap().snapshot.clone();
        self.callback.on_snapshot(snap);
    }
}

impl JuelingCore {
    pub fn current_snapshot(&self) -> AppSnapshot {
        self.state.lock().unwrap().snapshot.clone()
    }
}

fn handle_frame(
    state: &Arc<Mutex<InnerState>>,
    storage: &Arc<Storage>,
    cb: &Arc<dyn CoreCallback>,
    cmd_tx: &mpsc::Sender<String>,
    frame: InboundFrame,
) {
    match frame {
        InboundFrame::Ldir(ldir) => {
            let mut st = state.lock().unwrap();
            if st.index_crawl.is_some() || st.folder_add.is_some() {
                return;
            }
            st.snapshot.browser.current_disk = ldir.disk;
            st.snapshot.browser.current_dir_idx = ldir.dir_idx;
            if ldir.disk < 0 {
                st.path_stack.clear();
                st.root_disks.clear();
                st.snapshot.browser.current_path_label = "设备目录".to_string();
            } else {
                if st.path_stack.is_empty() && ldir.path != "根目录" {
                    st.path_stack = vec![ldir.path.clone()];
                }
                st.snapshot.browser.current_path_label = if st.path_stack.is_empty() {
                    ldir.path
                } else {
                    st.path_stack.join(" / ")
                };
            }
            st.snapshot.browser.is_search_mode = false;
            st.snapshot.browser.items.clear();
            let snap = st.snapshot.clone();
            drop(st);
            cb.on_snapshot(snap);
        }
        InboundFrame::SearchHeader(header) => {
            let mut st = state.lock().unwrap();
            if let Some(job) = st.validation.as_mut() {
                job.current_matches.clear();
                return;
            }
            st.snapshot.browser.is_search_mode = true;
            st.snapshot.browser.current_disk = -1;
            st.snapshot.browser.current_path_label = if header.trim().is_empty() {
                "搜索结果".to_string()
            } else {
                header.trim().to_string()
            };
            st.snapshot.browser.items.clear();
            let snap = st.snapshot.clone();
            drop(st);
            cb.on_snapshot(snap);
        }
        InboundFrame::List(item) => {
            let is_dir = matches!(item.item_type, 'D' | 'C' | 'O' | '0' | '1' | 'n' | '2' | '5' | '6');
            let mut st = state.lock().unwrap();
            if let Some(job) = st.index_crawl.as_mut() {
                if let Some((cur_disk, _, cur_path)) = job.current_dir.as_ref() {
                    if item.disk == *cur_disk {
                        if is_dir {
                            if !job.visited.contains(&(item.disk, item.idx)) {
                                job.queue.push_back((item.disk, item.idx, format!("{cur_path} / {}", item.name)));
                            }
                        } else {
                            job.collected_tracks.push((item.disk, item.idx, item.name, cur_path.clone()));
                        }
                    }
                }
                return;
            }
            if let Some(job) = st.folder_add.as_mut() {
                if let Some((cur_disk, _, cur_path)) = job.current_dir.as_ref() {
                    if item.disk == *cur_disk {
                        if is_dir {
                            if !job.visited.contains(&(item.disk, item.idx)) {
                                job.queue.push_back((item.disk, item.idx, format!("{cur_path} / {}", item.name)));
                            }
                        } else {
                            job.collected_tracks.push(QueueTrack {
                                title: item.name,
                                source_name: cur_path.clone(),
                                fmt_label: String::new(),
                                disk: item.disk,
                                idx: item.idx,
                                dir_path: cur_path.clone(),
                            });
                        }
                    }
                }
                return;
            }
            if let Some(job) = st.validation.as_mut() {
                if !is_dir {
                    job.current_matches.push((item.disk, item.idx, item.name));
                }
                return;
            }
            if st.snapshot.browser.current_disk < 0 && !st.snapshot.browser.is_search_mode {
                st.root_disks.insert(item.disk, item.name.clone());
            }
            let (title, subtitle) = if st.snapshot.browser.is_search_mode {
                let mut parts = item.name.splitn(2, '\n');
                let t = parts.next().unwrap_or("").trim().to_string();
                let s_raw = parts.next().unwrap_or("").trim().trim_start_matches('@').to_string();
                let s = storage.lookup_full_path(item.disk, item.idx, &t).unwrap_or(s_raw);
                (t, s)
            } else {
                (item.name, String::new())
            };
            let is_fav = !is_dir && storage.is_favorite(&title).unwrap_or(false);
            st.snapshot.browser.items.push(MediaItem {
                disk: item.disk,
                idx: item.idx,
                item_type: item.item_type.to_string(),
                is_dir,
                title,
                subtitle,
                thumb_file_path: None,
                is_fav,
            });
            let snap = st.snapshot.clone();
            drop(st);
            cb.on_snapshot(snap);
        }
        InboundFrame::NasVolume(share) => {
            let mut st = state.lock().unwrap();
            st.pending_nas_shares.push(share);
            let ip = st.pending_nas_ip.clone();
            let shares = st.pending_nas_shares.clone();
            drop(st);
            cb.on_nas_shares_found(ip, shares);
        }
        InboundFrame::NasSaved => {
            cb.on_toast("NAS 设置成功，已添加到媒体源".to_string());
            let _ = cmd_tx.try_send(cmd_pdir(0, 0));
        }
        InboundFrame::Noti => {
            if state.lock().unwrap().index_crawl.is_some() {
                advance_index_crawl(state, storage, cb, cmd_tx);
                return;
            }
            if state.lock().unwrap().folder_add.is_some() {
                advance_folder_add(state, storage, cb, cmd_tx);
                return;
            }
            let has_validation = state.lock().unwrap().validation.is_some();
            if has_validation {
                advance_validation_step(state, storage, cb, cmd_tx);
                return;
            }
            maybe_start_index_after_root(state, storage, cb, cmd_tx);
        }
        InboundFrame::NoFile => {
            if state.lock().unwrap().index_crawl.is_some() {
                advance_index_crawl(state, storage, cb, cmd_tx);
                return;
            }
            if state.lock().unwrap().folder_add.is_some() {
                advance_folder_add(state, storage, cb, cmd_tx);
                return;
            }
            let has_validation = state.lock().unwrap().validation.is_some();
            if has_validation {
                advance_validation_step(state, storage, cb, cmd_tx);
                return;
            }
            let mut st = state.lock().unwrap();
            if let Some(pending) = st.pending_play.take() {
                let toast = format!("路径已失效，已跳过：《{}》", pending.title);
                let total = st.scheduler.state().tracks.len() as u32;
                let can_skip = st.scheduler.state().is_from_playlist && total > 1 && pending.auto_skip_attempts + 1 < total;
                if can_skip {
                    if let Some(next) = st.scheduler.advance_next_manual().cloned() {
                        st.snapshot.queue = st.scheduler.state().clone();
                        let _ = storage.save_queue_snapshot(&st.snapshot.queue);
                        st.pending_play = Some(PendingPlay {
                            disk: next.disk,
                            idx: next.idx,
                            title: next.title.clone(),
                            sent_at: Instant::now(),
                            auto_skip_attempts: pending.auto_skip_attempts + 1,
                        });
                        let _ = cmd_tx.try_send(cmd_pone(next.disk, next.idx));
                    }
                }
                let snap = st.snapshot.clone();
                drop(st);
                cb.on_toast(toast);
                cb.on_snapshot(snap);
            } else {
                drop(st);
                cb.on_toast("没有音乐文件".to_string());
            }
        }
        InboundFrame::ResyncDlna => cb.on_toast("请前往音乐 APP 重连 DLNA".to_string()),
        InboundFrame::Cleared => cb.on_toast("清除设置成功，请重新拔插 USB 或挂载 NAS".to_string()),
        InboundFrame::Info(info) => {
            let is_fav = storage.is_favorite(&info.music_name).unwrap_or(false);
            let mut st = state.lock().unwrap();
            st.snapshot.player.disk = info.disk;
            st.snapshot.player.idx = info.idx;
            st.snapshot.player.position_sec = info.cur_time_sec;
            st.snapshot.player.duration_sec = info.duration_sec;
            st.snapshot.player.volume = info.vol;
            st.snapshot.player.is_muted = info.mute == '1';
            st.snapshot.player.is_playing = info.pause == '0';
            st.snapshot.player.track_title = info.music_name.clone();
            st.snapshot.player.dir_name = info.dir_name.clone();
            st.snapshot.player.is_current_fav = is_fav;
            st.snapshot.player.audio_spec = AudioSpec {
                format_name: info.fmt_name.clone(),
                bits_per_sample: info.bps,
                sample_rate_hz: info.sample_rate_hz,
            };
            st.snapshot.settings.device_model = info.model;
            st.snapshot.settings.core_version = info.core_version;
            st.snapshot.settings.audio_version = info.audio_version;
            st.snapshot.settings.dsd_output = match info.dop_mode {
                '1' => DsdOutputMode::DoP,
                '2' => DsdOutputMode::Pcm,
                _ => DsdOutputMode::Native,
            };
            st.snapshot.settings.dsd_channel_swap = info.dsd_lr == '1';
            st.snapshot.settings.gapless_play = info.gapless == '1';
            st.snapshot.settings.pcm_filter_index = (info.pcm_filter as u8).saturating_sub(b'0').min(5);
            st.snapshot.settings.dsd_filter_index = (info.dsd_filter as u8).saturating_sub(b'0').min(1);

            let is_playing_now = st.snapshot.player.is_playing;
            if let Some(pending) = st.pending_play.as_ref() {
                if (info.disk == pending.disk && info.idx == pending.idx)
                    || (!st.snapshot.player.track_title.is_empty() && st.snapshot.player.track_title == pending.title)
                    || pending.sent_at.elapsed() >= Duration::from_secs(10)
                {
                    st.pending_play = None;
                }
            }
            if let Some(next) = st.scheduler.on_info_tick(
                info.disk,
                info.idx,
                info.cur_time_sec,
                info.duration_sec,
                is_playing_now,
            ).cloned() {
                let c = cmd_pone(next.disk, next.idx);
                st.snapshot.queue = st.scheduler.state().clone();
                let _ = storage.save_queue_snapshot(&st.snapshot.queue);
                st.pending_play = Some(PendingPlay {
                    disk: next.disk,
                    idx: next.idx,
                    title: next.title.clone(),
                    sent_at: Instant::now(),
                    auto_skip_attempts: 0,
                });
                let _ = cmd_tx.try_send(c);
            } else if st.pending_play.is_none()
                && !st.scheduler.is_in_switch_guard()
                && !info.music_name.is_empty()
            {
                let in_current_queue = st
                    .scheduler
                    .state()
                    .tracks
                    .iter()
                    .any(|t| t.disk == info.disk && t.idx == info.idx);
                if in_current_queue {
                    if st.scheduler.sync_from_info(info.disk, info.idx) {
                        st.snapshot.queue = st.scheduler.state().clone();
                        let _ = storage.save_queue_snapshot(&st.snapshot.queue);
                    }
                } else {
                    // Track is not in current software queue => hardware is in directory mode; rebuild folder list.
                    let mut rebuilt = Vec::new();
                    let mut queue_name = info.dir_name.clone();
                    if let Some(full_path) = storage.lookup_full_path(info.disk, info.idx, &info.music_name) {
                        let dir_tracks = storage.query_tracks_in_dir(info.disk, &full_path);
                        if !dir_tracks.is_empty() {
                            if queue_name.is_empty() {
                                queue_name = full_path;
                            }
                            rebuilt = dir_tracks;
                        }
                    }
                    let start_idx = if !rebuilt.is_empty() {
                        rebuilt
                            .iter()
                            .position(|t| t.disk == info.disk && t.idx == info.idx)
                            .or_else(|| rebuilt.iter().position(|t| t.title == info.music_name))
                    } else {
                        None
                    };
                    if let Some(pos) = start_idx {
                        st.scheduler.load_queue(queue_name, false, rebuilt, pos as u32);
                    } else {
                        let single = QueueTrack {
                            title: info.music_name.clone(),
                            source_name: info.dir_name.clone(),
                            fmt_label: info.fmt_name.clone(),
                            disk: info.disk,
                            idx: info.idx,
                            dir_path: info.dir_name.clone(),
                        };
                        st.scheduler.load_queue(info.dir_name.clone(), false, vec![single], 0);
                    }
                    st.snapshot.queue = st.scheduler.state().clone();
                    let _ = storage.save_queue_snapshot(&st.snapshot.queue);
                }
            }
            let snap = st.snapshot.clone();
            drop(st);
            cb.on_snapshot(snap);
        }
        _ => {}
    }
}

fn strip_legacy_digits(s: &str) -> String {
    let mut rest = s.trim();
    while rest.chars().count() >= 6 {
        let chunk: String = rest.chars().take(6).collect();
        if chunk.chars().all(|c| c.is_ascii_digit()) {
            rest = &rest[chunk.len()..];
        } else {
            break;
        }
    }
    rest.trim().to_string()
}

fn search_keyword_for_title(title: &str) -> String {
    let base = match title.rfind('.') {
        Some(pos) if pos > 0 => &title[..pos],
        _ => title,
    };
    // J15A CMD_SRCH works reliably on single clean tokens without spaces/punctuation
    let best_token = base
        .split(|c: char| c.is_whitespace() || matches!(c, '-' | '_' | '(' | ')' | '（' | '）' | '[' | ']' | '&' | '\'' | '+'))
        .map(|s| s.trim())
        .filter(|s| s.chars().count() >= 2)
        .max_by_key(|s| s.chars().count())
        .unwrap_or(base.trim());
    best_token.chars().take(16).collect()
}

fn match_search_result(track: &QueueTrack, matches: &[(i32, i32, String)]) -> Option<(i32, i32)> {
    let candidates: Vec<(i32, i32, &str)> = matches
        .iter()
        .filter_map(|(disk, idx, raw)| {
            let mut parts = raw.splitn(2, '\n');
            let fname = parts.next()?.trim();
            let src = parts.next().unwrap_or("").trim();
            if fname == track.title {
                Some((*disk, *idx, src))
            } else {
                None
            }
        })
        .collect();
    if candidates.is_empty() {
        return None;
    }
    // 1. Exact original (disk, idx)
    if let Some((d, i, _)) = candidates.iter().find(|(d, i, _)| *d == track.disk && *i == track.idx) {
        return Some((*d, *i));
    }
    // 2. Same original disk (even if idx shifted)
    if let Some((d, i, _)) = candidates.iter().find(|(d, _, _)| *d == track.disk) {
        return Some((*d, *i));
    }
    // 3. Match source type: NAS vs local
    let is_nas_track = track.source_name.contains("192.168.")
        || track.source_name.starts_with("//")
        || track.dir_path.contains("192.168.")
        || track.dir_path.starts_with("//");
    if is_nas_track {
        if let Some((d, i, _)) = candidates.iter().find(|(_, _, s)| s.contains("192.168.")) {
            return Some((*d, *i));
        }
    } else if let Some((d, i, _)) = candidates.iter().find(|(_, _, s)| !s.contains("192.168.")) {
        return Some((*d, *i));
    }
    Some((candidates[0].0, candidates[0].1))
}

fn advance_validation_step(
    state: &Arc<Mutex<InnerState>>,
    storage: &Arc<Storage>,
    cb: &Arc<dyn CoreCallback>,
    cmd_tx: &mpsc::Sender<String>,
) {
    let mut finish_toast: Option<String> = None;
    let mut next_cmd: Option<String> = None;
    let mut snap_to_emit: Option<AppSnapshot> = None;

    {
        let mut st = state.lock().unwrap();
        let Some(mut job) = st.validation.take() else {
            return;
        };
        if job.cursor < job.tracks.len() {
            let track = &job.tracks[job.cursor];
            if let Some((new_disk, new_idx)) = match_search_result(track, &job.current_matches) {
                if new_disk != track.disk || new_idx != track.idx {
                    let _ = storage.update_playlist_track_location(
                        job.playlist_id,
                        track.disk,
                        track.idx,
                        &track.title,
                        new_disk,
                        new_idx,
                    );
                    job.healed_count += 1;
                }
            } else {
                job.invalid_keys.push(format!(
                    "{}|{}|{}|{}",
                    job.playlist_id, track.title, track.disk, track.idx
                ));
            }
            job.current_matches.clear();
            job.cursor += 1;
        }
        if job.cursor < job.tracks.len() {
            let kw = search_keyword_for_title(&job.tracks[job.cursor].title);
            next_cmd = Some(cmd_srch(&kw));
            st.validation = Some(job);
        } else {
            let total = job.tracks.len();
            let invalid_cnt = job.invalid_keys.len();
            let valid_cnt = total.saturating_sub(invalid_cnt);
            let healed = job.healed_count;
            let prefix = format!("{}|", job.playlist_id);
            st.snapshot.invalid_track_keys.retain(|k| !k.starts_with(&prefix));
            st.snapshot.invalid_track_keys.extend(job.invalid_keys);
            if let Ok(pls) = storage.list_playlists() {
                if st.scheduler.state().is_from_playlist {
                    let src_name = st.scheduler.state().queue_source_name.clone();
                    if let Some(pl) = pls.iter().find(|p| p.name == src_name) {
                        if let Ok(tracks) = storage.get_playlist_tracks(pl.id) {
                            st.scheduler.replace_tracks_preserving_current(tracks);
                            st.snapshot.queue = st.scheduler.state().clone();
                            let _ = storage.save_queue_snapshot(&st.snapshot.queue);
                        }
                    }
                }
                st.snapshot.playlists = pls;
            }
            finish_toast = Some(format!(
                "校验完成：有效 {valid_cnt} 首，自动修复 {healed} 首，失效 {invalid_cnt} 首"
            ));
            snap_to_emit = Some(st.snapshot.clone());
        }
    }

    if let Some(cmd) = next_cmd {
        let _ = cmd_tx.try_send(cmd);
    }
    if let Some(msg) = finish_toast {
        cb.on_toast(msg);
    }
    if let Some(snap) = snap_to_emit {
        cb.on_snapshot(snap);
    }
}

fn compute_root_signature(root_disks: &HashMap<i32, String>) -> String {
    let mut entries: Vec<(i32, String)> = root_disks
        .iter()
        .filter(|(&d, _)| d != 998 && d != 999)
        .map(|(&d, n)| (d, n.clone()))
        .collect();
    entries.sort_by_key(|(d, _)| *d);
    entries
        .into_iter()
        .map(|(d, n)| format!("{d}:{n}"))
        .collect::<Vec<_>>()
        .join("|")
}

fn maybe_start_index_after_root(
    state: &Arc<Mutex<InnerState>>,
    storage: &Arc<Storage>,
    cb: &Arc<dyn CoreCallback>,
    cmd_tx: &mpsc::Sender<String>,
) {
    let first_cmd = {
        let mut st = state.lock().unwrap();
        if st.index_crawl.is_some()
            || st.snapshot.browser.current_disk >= 0
            || st.snapshot.browser.is_search_mode
        {
            return;
        }
        let sig = compute_root_signature(&st.root_disks);
        if sig.is_empty() {
            st.pending_manual_index = false;
            return;
        }
        let manual = st.pending_manual_index;
        let needs_startup_refresh = !st.startup_index_done;
        st.pending_manual_index = false;
        let saved_sig = storage.get_pref("index_root_sig").ok().flatten().unwrap_or_default();
        let has_index = storage.count_track_index() > 0;
        if !manual && !needs_startup_refresh && has_index && saved_sig == sig {
            return;
        }
        st.startup_index_done = true;
        let mut queue = VecDeque::new();
        let mut roots: Vec<(i32, String)> = st
            .root_disks
            .iter()
            .filter(|(&d, _)| d != 998 && d != 999)
            .map(|(&d, n)| (d, n.clone()))
            .collect();
        roots.sort_by_key(|(d, _)| *d);
        for (d, n) in roots {
            queue.push_back((d, 0, n));
        }
        let Some((d, idx, p)) = queue.pop_front() else {
            return;
        };
        let mut visited = HashSet::new();
        visited.insert((d, idx));
        st.index_crawl = Some(IndexCrawlJob {
            queue,
            visited,
            collected_tracks: Vec::new(),
            current_dir: Some((d, idx, p)),
            dir_count: 1,
            pending_signature: sig,
        });
        Some(cmd_ldir(d, idx))
    };
    if let Some(cmd) = first_cmd {
        let _ = cmd_tx.try_send(cmd);
        cb.on_toast("正在后台同步曲库路径索引...".to_string());
    }
}

fn advance_index_crawl(
    state: &Arc<Mutex<InnerState>>,
    storage: &Arc<Storage>,
    cb: &Arc<dyn CoreCallback>,
    cmd_tx: &mpsc::Sender<String>,
) {
    let mut next_cmd: Option<String> = None;
    let mut finish_toast: Option<String> = None;
    let mut restore_root = false;

    {
        let mut st = state.lock().unwrap();
        let Some(mut job) = st.index_crawl.take() else {
            return;
        };
        while let Some((d, idx, p)) = job.queue.pop_front() {
            if job.visited.insert((d, idx)) {
                job.current_dir = Some((d, idx, p));
                job.dir_count += 1;
                next_cmd = Some(cmd_ldir(d, idx));
                break;
            }
        }
        if next_cmd.is_some() {
            st.index_crawl = Some(job);
        } else {
            let dirs = job.dir_count;
            let tracks = job.collected_tracks.len();
            let _ = storage.replace_track_index(&job.collected_tracks);
            let _ = storage.set_pref("index_root_sig", &job.pending_signature);
            finish_toast = Some(format!("曲库索引完成：{dirs} 个目录，{tracks} 首曲目"));
            restore_root = true;
        }
    }

    if let Some(cmd) = next_cmd {
        let _ = cmd_tx.try_send(cmd);
    }
    if let Some(msg) = finish_toast {
        cb.on_toast(msg);
    }
    if restore_root {
        let _ = cmd_tx.try_send(cmd_pdir(0, 0));
    }
}

fn advance_folder_add(
    state: &Arc<Mutex<InnerState>>,
    storage: &Arc<Storage>,
    cb: &Arc<dyn CoreCallback>,
    cmd_tx: &mpsc::Sender<String>,
) {
    let mut next_cmd: Option<String> = None;
    let mut finish_msg: Option<String> = None;
    let mut snap_to_emit: Option<AppSnapshot> = None;

    {
        let mut st = state.lock().unwrap();
        let Some(mut job) = st.folder_add.take() else {
            return;
        };
        while let Some((d, idx, p)) = job.queue.pop_front() {
            if job.visited.insert((d, idx)) {
                job.current_dir = Some((d, idx, p));
                next_cmd = Some(cmd_ldir(d, idx));
                break;
            }
        }
        if next_cmd.is_some() {
            st.folder_add = Some(job);
        } else {
            let added = storage
                .add_tracks_to_playlist(job.playlist_id, &job.collected_tracks)
                .unwrap_or(0);
            if let Ok(pls) = storage.list_playlists() {
                st.snapshot.playlists = pls;
            }
            finish_msg = Some(if added > 0 {
                format!("已将「{}」共 {added} 首曲目加入歌单", job.folder_name)
            } else {
                format!("「{}」中未发现新曲目", job.folder_name)
            });
            snap_to_emit = Some(st.snapshot.clone());
        }
    }

    if let Some(cmd) = next_cmd {
        let _ = cmd_tx.try_send(cmd);
    }
    if let Some(msg) = finish_msg {
        cb.on_toast(msg);
    }
    if let Some(snap) = snap_to_emit {
        cb.on_snapshot(snap);
    }
}
