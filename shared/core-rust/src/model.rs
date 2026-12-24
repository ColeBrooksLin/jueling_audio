use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ConnectionStatus {
    Disconnected,
    Connecting { ip: String },
    Connected { ip: String },
    Error { ip: String, message: String },
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum PlayMode {
    ListLoop,
    Shuffle,
    SingleLoop,
}

impl PlayMode {
    pub fn as_str(&self) -> &'static str {
        match self {
            PlayMode::ListLoop => "ListLoop",
            PlayMode::Shuffle => "Shuffle",
            PlayMode::SingleLoop => "SingleLoop",
        }
    }

    pub fn from_str_lossy(s: &str) -> Self {
        match s {
            "Shuffle" => PlayMode::Shuffle,
            "SingleLoop" => PlayMode::SingleLoop,
            _ => PlayMode::ListLoop,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum DsdOutputMode {
    Native,
    DoP,
    Pcm,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SourceKind {
    LocalUsb,
    LocalDisk,
    OpticalCd,
    Dlna,
    NasShare,
}

#[derive(Clone, Debug, Serialize, Deserialize, uniffi::Record)]
pub struct DiscoveredDevice {
    pub ip: String,
    pub last_seen_epoch_ms: i64,
    pub is_selected: bool,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, uniffi::Record)]
pub struct AudioSpec {
    pub format_name: String,
    pub bits_per_sample: u32,
    pub sample_rate_hz: u32,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, uniffi::Record)]
pub struct PlayerState {
    pub is_playing: bool,
    pub is_muted: bool,
    pub volume: u8,
    pub position_sec: u32,
    pub duration_sec: u32,
    pub play_mode: PlayMode,
    pub track_title: String,
    pub dir_name: String,
    pub source_label: String,
    pub audio_spec: AudioSpec,
    pub disk: i32,
    pub idx: i32,
    pub cover_file_path: Option<String>,
    pub is_current_fav: bool,
}

impl Default for PlayMode {
    fn default() -> Self {
        PlayMode::ListLoop
    }
}

#[derive(Clone, Debug, Serialize, Deserialize, uniffi::Record)]
pub struct HardwareSettings {
    pub device_model: String,
    pub core_version: String,
    pub audio_version: String,
    pub dsd_output: DsdOutputMode,
    pub dsd_channel_swap: bool,
    pub gapless_play: bool,
    pub pcm_filter_index: u8,
    pub dsd_filter_index: u8,
    pub backlight_on: bool,
    pub auto_lyrics: bool,
}

impl Default for HardwareSettings {
    fn default() -> Self {
        Self {
            device_model: String::new(),
            core_version: String::new(),
            audio_version: String::new(),
            dsd_output: DsdOutputMode::Native,
            dsd_channel_swap: false,
            gapless_play: true,
            pcm_filter_index: 0,
            dsd_filter_index: 0,
            backlight_on: true,
            auto_lyrics: true,
        }
    }
}

#[derive(Clone, Debug, Serialize, Deserialize, uniffi::Record)]
pub struct SourceCard {
    pub id: String,
    pub kind: SourceKind,
    pub name: String,
    pub disk: i32,
    pub subtitle: String,
    pub nas_ip: Option<String>,
}

#[derive(Clone, Debug, Serialize, Deserialize, uniffi::Record)]
pub struct MediaItem {
    pub disk: i32,
    pub idx: i32,
    pub item_type: String,
    pub is_dir: bool,
    pub title: String,
    pub subtitle: String,
    pub thumb_file_path: Option<String>,
    pub is_fav: bool,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, uniffi::Record)]
pub struct BrowserState {
    pub current_source_name: String,
    pub current_disk: i32,
    pub current_dir_idx: i32,
    pub current_path_label: String,
    pub is_search_mode: bool,
    pub is_loading: bool,
    pub sources: Vec<SourceCard>,
    pub items: Vec<MediaItem>,
}

#[derive(Clone, Debug, Serialize, Deserialize, uniffi::Record)]
pub struct PlaylistSummary {
    pub id: i64,
    pub name: String,
    pub is_system_fav: bool,
    pub track_count: u32,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct QueueTrack {
    pub title: String,
    pub source_name: String,
    pub fmt_label: String,
    pub disk: i32,
    pub idx: i32,
    pub dir_path: String,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, uniffi::Record)]
pub struct PlayQueueState {
    pub queue_source_name: String,
    pub is_from_playlist: bool,
    pub play_mode: PlayMode,
    pub current_index: u32,
    pub tracks: Vec<QueueTrack>,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, uniffi::Record)]
pub struct NasProfile {
    pub ip: String,
    pub username: String,
    pub password: String,
    pub last_shares: Vec<String>,
}

#[derive(Clone, Debug, Serialize, Deserialize, uniffi::Record)]
pub struct AppSnapshot {
    pub connection: ConnectionStatus,
    pub devices: Vec<DiscoveredDevice>,
    pub player: PlayerState,
    pub settings: HardwareSettings,
    pub browser: BrowserState,
    pub playlists: Vec<PlaylistSummary>,
    pub queue: PlayQueueState,
    #[serde(default)]
    pub invalid_track_keys: Vec<String>,
}

impl Default for AppSnapshot {
    fn default() -> Self {
        Self {
            connection: ConnectionStatus::Disconnected,
            devices: Vec::new(),
            player: PlayerState::default(),
            settings: HardwareSettings::default(),
            browser: BrowserState::default(),
            playlists: Vec::new(),
            queue: PlayQueueState::default(),
            invalid_track_keys: Vec::new(),
        }
    }
}
