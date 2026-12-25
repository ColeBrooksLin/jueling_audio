use std::path::PathBuf;
use std::sync::{Arc, RwLock};

use axum::{
    extract::{
        ws::{Message, WebSocket, WebSocketUpgrade},
        Path as AxumPath, State,
    },
    http::{header, StatusCode},
    response::{Html, IntoResponse},
    routing::{get, post},
    Json, Router,
};
use jueling_core::model::{AppSnapshot, DsdOutputMode, QueueTrack};
use jueling_core::{CoreCallback, JuelingCore};
use serde::{Deserialize, Serialize};
use tokio::sync::broadcast;
use tower_http::cors::CorsLayer;
use tower_http::services::ServeDir;

const INDEX_HTML: &str = include_str!("../static/index.html");
const LOGO_PNG: &[u8] = include_bytes!("../static/logo.png");

#[derive(Clone)]
struct AppState {
    core: Arc<JuelingCore>,
    latest_snapshot: Arc<RwLock<AppSnapshot>>,
    ws_tx: broadcast::Sender<String>,
}

struct WebCallback {
    latest_snapshot: Arc<RwLock<AppSnapshot>>,
    ws_tx: broadcast::Sender<String>,
}

fn sanitize_snapshot_for_web(mut snap: AppSnapshot) -> AppSnapshot {
    if let Some(ref p) = snap.player.cover_file_path {
        if let Some(name) = std::path::Path::new(p).file_name().and_then(|s| s.to_str()) {
            snap.player.cover_file_path = Some(format!("/covers/{name}"));
        }
    }
    for item in &mut snap.browser.items {
        if let Some(ref p) = item.thumb_file_path {
            if let Some(name) = std::path::Path::new(p).file_name().and_then(|s| s.to_str()) {
                item.thumb_file_path = Some(format!("/covers/{name}"));
            }
        }
    }
    snap
}

#[derive(Serialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum WsEvent<'a> {
    Snapshot { data: &'a AppSnapshot },
    Toast { message: &'a str },
    NasShares { ip: &'a str, shares: &'a [String] },
}

impl CoreCallback for WebCallback {
    fn on_snapshot(&self, snapshot: AppSnapshot) {
        let web_snap = sanitize_snapshot_for_web(snapshot);
        *self.latest_snapshot.write().unwrap() = web_snap.clone();
        if let Ok(json) = serde_json::to_string(&WsEvent::Snapshot { data: &web_snap }) {
            let _ = self.ws_tx.send(json);
        }
    }

    fn on_toast(&self, message: String) {
        if let Ok(json) = serde_json::to_string(&WsEvent::Toast { message: &message }) {
            let _ = self.ws_tx.send(json);
        }
    }

    fn on_nas_shares_found(&self, ip: String, shares: Vec<String>) {
        if let Ok(json) = serde_json::to_string(&WsEvent::NasShares {
            ip: &ip,
            shares: &shares,
        }) {
            let _ = self.ws_tx.send(json);
        }
    }
}

#[derive(Deserialize)]
#[serde(tag = "action", rename_all = "snake_case")]
enum ActionRequest {
    RefreshSources,
    RebuildTrackIndex,
    OpenDir { disk: i32, idx: i32 },
    GoParent,
    Search { keyword: String },
    ConnectDevice { ip: String },
    ScanNas { ip: String, user: String, pass: String },
    MountNas { ip: String, user: String, pass: String, shares: Vec<String> },
    DeleteSource { disk: i32 },
    RescanSource { disk: i32, item_type: String },
    CreatePlaylist { name: String },
    DeletePlaylist { id: i64 },
    ToggleFav { track: QueueTrack },
    AddTracksToPlaylist { playlist_id: i64, tracks: Vec<QueueTrack> },
    AddTracksToFavorites { tracks: Vec<QueueTrack> },
    AddFolderToPlaylist { playlist_id: i64, disk: i32, idx: i32, folder_name: String, full_path: String },
    RemoveTrackFromPlaylist { playlist_id: i64, index: u32 },
    ValidatePlaylist { playlist_id: i64 },
    ClearInvalidTracks { playlist_id: i64 },
    PlayPlaylist { playlist_id: i64, start_index: u32 },
    PlayDirTrack { dir_name: String, tracks: Vec<QueueTrack>, start_index: u32 },
    PlayQueueIndex { index: u32 },
    RemoveQueueIndex { index: u32 },
    ClearQueue,
    TogglePlay,
    NextTrack,
    PrevTrack,
    ToggleMute,
    Seek { sec: u32 },
    SetVolume { vol: u8 },
    CyclePlayMode,
    SetDsdOutput { mode: DsdOutputMode },
    ToggleDsdSwap,
    ToggleGapless,
    SetPcmFilter { index: u8 },
    SetDsdFilter { index: u8 },
    ToggleBacklight,
    StandbyDevice,
    ClearDeviceSettings,
    ToggleCoverFace,
}

#[tokio::main]
async fn main() {
    let port: u16 = std::env::var("JUELING_PORT")
        .ok()
        .and_then(|s| s.parse().ok())
        .unwrap_or(8080);
    let data_dir = std::env::var("JUELING_DATA_DIR").unwrap_or_else(|_| "./data".to_string());
    let cache_dir = std::env::var("JUELING_CACHE_DIR").unwrap_or_else(|_| "./cache".to_string());
    std::fs::create_dir_all(&data_dir).expect("create data dir");
    std::fs::create_dir_all(&cache_dir).expect("create cache dir");
    let covers_dir = PathBuf::from(&cache_dir).join("covers");
    std::fs::create_dir_all(&covers_dir).expect("create covers dir");

    let latest_snapshot = Arc::new(RwLock::new(AppSnapshot::default()));
    let (ws_tx, _) = broadcast::channel::<String>(64);
    let callback = WebCallback {
        latest_snapshot: Arc::clone(&latest_snapshot),
        ws_tx: ws_tx.clone(),
    };

    let core = JuelingCore::new(data_dir, cache_dir, Box::new(callback))
        .expect("initialize JuelingCore");
    *latest_snapshot.write().unwrap() = sanitize_snapshot_for_web(core.current_snapshot());

    if let Ok(ip) = std::env::var("JUELING_DEVICE_IP") {
        let ip = ip.trim().to_string();
        if !ip.is_empty() {
            core.connect_device(ip);
        }
    }

    let state = AppState {
        core,
        latest_snapshot,
        ws_tx,
    };

    let app = Router::new()
        .route("/", get(serve_index))
        .route("/logo.png", get(serve_logo))
        .route("/ws", get(ws_handler))
        .route("/api/snapshot", get(get_snapshot))
        .route("/api/playlists/:id/tracks", get(get_playlist_tracks))
        .route("/api/nas/latest", get(get_latest_nas))
        .route("/api/action", post(handle_action))
        .nest_service("/covers", ServeDir::new(covers_dir))
        .layer(CorsLayer::permissive())
        .with_state(state);

    let addr = format!("0.0.0.0:{port}");
    println!("Jueling Audio Web Daemon listening on http://{addr}");
    let listener = tokio::net::TcpListener::bind(&addr).await.expect("bind port");
    axum::serve(listener, app).await.expect("serve http");
}

async fn serve_index() -> Html<&'static str> {
    Html(INDEX_HTML)
}

async fn serve_logo() -> impl IntoResponse {
    (
        [
            (header::CONTENT_TYPE, "image/png"),
            (header::CACHE_CONTROL, "public, max-age=86400"),
        ],
        LOGO_PNG,
    )
}

async fn get_snapshot(State(st): State<AppState>) -> Json<AppSnapshot> {
    Json(st.latest_snapshot.read().unwrap().clone())
}

async fn get_playlist_tracks(
    State(st): State<AppState>,
    AxumPath(id): AxumPath<i64>,
) -> Json<Vec<QueueTrack>> {
    Json(st.core.get_playlist_tracks(id))
}

async fn get_latest_nas(State(st): State<AppState>) -> impl IntoResponse {
    Json(st.core.load_latest_nas_profile())
}

async fn handle_action(
    State(st): State<AppState>,
    Json(req): Json<ActionRequest>,
) -> impl IntoResponse {
    let mut created_id: Option<i64> = None;
    match req {
        ActionRequest::RefreshSources => st.core.refresh_sources(),
        ActionRequest::RebuildTrackIndex => st.core.rebuild_track_index(),
        ActionRequest::OpenDir { disk, idx } => st.core.open_dir(disk, idx),
        ActionRequest::GoParent => st.core.go_parent_or_refresh(),
        ActionRequest::Search { keyword } => st.core.search(keyword),
        ActionRequest::ConnectDevice { ip } => st.core.connect_device(ip),
        ActionRequest::ScanNas { ip, user, pass } => st.core.scan_nas_shares(ip, user, pass),
        ActionRequest::MountNas { ip, user, pass, shares } => {
            st.core.mount_nas_shares(ip, user, pass, shares);
        }
        ActionRequest::DeleteSource { disk } => st.core.delete_source(disk),
        ActionRequest::RescanSource { disk, item_type } => st.core.rescan_source(disk, item_type),
        ActionRequest::CreatePlaylist { name } => {
            created_id = st.core.create_playlist(name).ok();
        }
        ActionRequest::DeletePlaylist { id } => st.core.delete_playlist(id),
        ActionRequest::ToggleFav { track } => st.core.toggle_quick_favorite(track),
        ActionRequest::AddTracksToPlaylist { playlist_id, tracks } => {
            if tracks.len() == 1 {
                st.core.add_track_to_playlist(playlist_id, tracks.into_iter().next().unwrap());
            } else {
                st.core.add_tracks_to_playlist(playlist_id, tracks);
            }
        }
        ActionRequest::AddTracksToFavorites { tracks } => st.core.add_tracks_to_favorites(tracks),
        ActionRequest::AddFolderToPlaylist {
            playlist_id,
            disk,
            idx,
            folder_name,
            full_path,
        } => st.core.add_folder_to_playlist(playlist_id, disk, idx, folder_name, full_path),
        ActionRequest::RemoveTrackFromPlaylist { playlist_id, index } => {
            st.core.remove_track_from_playlist(playlist_id, index);
        }
        ActionRequest::ValidatePlaylist { playlist_id } => st.core.validate_playlist(playlist_id),
        ActionRequest::ClearInvalidTracks { playlist_id } => {
            st.core.clear_invalid_tracks(playlist_id);
        }
        ActionRequest::PlayPlaylist { playlist_id, start_index } => {
            st.core.play_playlist(playlist_id, start_index);
        }
        ActionRequest::PlayDirTrack {
            dir_name,
            tracks,
            start_index,
        } => st.core.play_dir_track(dir_name, tracks, start_index),
        ActionRequest::PlayQueueIndex { index } => st.core.play_queue_index(index),
        ActionRequest::RemoveQueueIndex { index } => st.core.remove_queue_index(index),
        ActionRequest::ClearQueue => st.core.clear_queue(),
        ActionRequest::TogglePlay => st.core.toggle_play(),
        ActionRequest::NextTrack => st.core.next_track(),
        ActionRequest::PrevTrack => st.core.prev_track(),
        ActionRequest::ToggleMute => st.core.toggle_mute(),
        ActionRequest::Seek { sec } => st.core.seek(sec),
        ActionRequest::SetVolume { vol } => st.core.set_volume(vol),
        ActionRequest::CyclePlayMode => st.core.cycle_play_mode(),
        ActionRequest::SetDsdOutput { mode } => st.core.set_dsd_output(mode),
        ActionRequest::ToggleDsdSwap => st.core.toggle_dsd_swap(),
        ActionRequest::ToggleGapless => st.core.toggle_gapless(),
        ActionRequest::SetPcmFilter { index } => st.core.set_pcm_filter(index),
        ActionRequest::SetDsdFilter { index } => st.core.set_dsd_filter(index),
        ActionRequest::ToggleBacklight => st.core.toggle_backlight(),
        ActionRequest::StandbyDevice => st.core.standby_device(),
        ActionRequest::ClearDeviceSettings => st.core.clear_device_settings(),
        ActionRequest::ToggleCoverFace => st.core.toggle_cover_face(),
    }
    (StatusCode::OK, Json(serde_json::json!({ "ok": true, "created_id": created_id })))
}

async fn ws_handler(ws: WebSocketUpgrade, State(st): State<AppState>) -> impl IntoResponse {
    ws.on_upgrade(move |socket| handle_ws(socket, st))
}

async fn handle_ws(mut socket: WebSocket, st: AppState) {
    let initial = {
        let snap = st.latest_snapshot.read().unwrap();
        serde_json::to_string(&WsEvent::Snapshot { data: &*snap }).ok()
    };
    if let Some(msg) = initial {
        if socket.send(Message::Text(msg)).await.is_err() {
            return;
        }
    }
    let mut rx = st.ws_tx.subscribe();
    loop {
        tokio::select! {
            res = rx.recv() => {
                match res {
                    Ok(txt) => {
                        if socket.send(Message::Text(txt)).await.is_err() {
                            break;
                        }
                    }
                    Err(broadcast::error::RecvError::Lagged(_)) => continue,
                    Err(_) => break,
                }
            }
            msg = socket.recv() => {
                match msg {
                    Some(Ok(Message::Close(_))) | None => break,
                    Some(Ok(_)) => {}
                    Some(Err(_)) => break,
                }
            }
        }
    }
}
