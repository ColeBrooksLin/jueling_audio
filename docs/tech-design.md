# 爵聆数播技术架构与持久化详细设计（开发规范）

本文档面向最终实现（**`shared/core-rust` 共享内核 + `android/` Jetpack Compose 客户端**，并预留 iOS / 鸿蒙绑定接口），定义完整的工程结构、UniFFI 数据契约、核心状态机、SQLite Schema 及 Android 保活规范，可直接作为 AI 辅助编码的唯一技术蓝图。

---

## 1. 工程目录与构建规范

```text
jueling_audio/
├── docs/
│   ├── README.md                  # 项目与文档总览
│   ├── architecture.md            # 原版 APK 逆向结构参考
│   ├── protocol.md                # 线级通信协议规范（UDP 19505 / TCP 32505）
│   ├── ui-design.md               # 4-Tab UI 与交互规范
│   └── tech-design.md             # 本文档（模块、接口、状态机与持久化规范）
├── shared/
│   └── core-rust/
│       ├── Cargo.toml
│       ├── build.rs               # UniFFI scaffolding 生成
│       ├── examples/
│       │   └── hw_smoke.rs        # 物理机直连冒烟测试 CLI（验证编码/封面/切歌）
│       └── src/
│           ├── lib.rs             # UniFFI 导出入口、JuelingCore 实现
│           ├── jueling.udl        # 或使用 proc-macro (#[derive(uniffi::*)])
│           ├── error.rs           # 统一错误类型 CoreError
│           ├── model.rs           # 领域模型与 AppSnapshot
│           ├── protocol.rs        # CMD_* 构造与 :*: 帧解析（UTF-8/GBK 适配）
│           ├── transport/
│           │   ├── mod.rs
│           │   ├── discovery.rs   # UDP 19505 发现服务
│           │   ├── control.rs     # TCP 32505 长连接 + CMD_CHCK 心跳 + 队列
│           │   └── image.rs       # TCP 32505 短连接并发池 + :BMPF:/:JPGF: + LRU 缓存
│           ├── queue.rs           # 播放队列与 :info: 自动连播调度器
│           ├── storage.rs         # SQLite 持久化与迁移
│           └── lyrics.rs          # LRC 歌词解析与时间同步（预留）
└── android/
    ├── settings.gradle.kts
    ├── build.gradle.kts
    └── app/
        ├── build.gradle.kts       # Compose + Material 3 + Media3 + JNA
        └── src/main/
            ├── jniLibs/           # cargo-ndk 输出: arm64-v8a, armeabi-v7a, x86_64
            └── java/com/jueling/audio/
                ├── JuelingApp.kt
                ├── MainActivity.kt
                ├── bridge/        # CoreRepository (封装 JuelingCore + StateFlow)
                ├── service/       # PlaybackKeepAliveService (MediaSessionService)
                ├── ui/
                    ├── theme/     # Hi-Fi Dark 主题色板（#0D0F14 + #161922 + #F59E0B）
                    ├── components/# HiFiComponents, CompactInputs, QueueBottomSheet, NasConfigSheet, AddToPlaylistSheet
                    ├── sources/   # SourcesScreen (设备目录 + NAS + 搜索 + 索引)
                    ├── playlists/ # PlaylistsScreen (歌单列表 + 歌单详情 + 校验/删除)
                    ├── player/    # PlayerScreen (封面/歌词切换 + 播控)
                    └── settings/  # SettingsScreen (6 大区块)
```

### 1.1 `shared/core-rust/Cargo.toml` 关键依赖
- `crate-type = ["cdylib", "staticlib", "rlib"]`
- 异步运行时：`tokio = { version = "1", features = ["rt-multi-thread", "net", "io-util", "time", "sync", "macros"] }`
- 跨端绑定：`uniffi = "0.28"`（推荐使用 `#[uniffi::export]` proc-macro，无需手写 `.udl`）
- 持久化：`rusqlite = { version = "0.32", features = ["bundled"] }`（`bundled` 确保 Android/iOS/鸿蒙无需依赖系统 SQLite 版本）
- 序列化与编码：`serde`、`serde_json`、`encoding_rs`（UTF-8 / GBK 回退）、`thiserror`

---

## 2. 核心领域模型与 UniFFI 接口契约

所有导出结构体与枚举均需派生 `Clone, Debug, uniffi::Record` 或 `uniffi::Enum`，确保 Android (Kotlin)、iOS (Swift)、HarmonyOS (ArkTS) 侧获得强类型不可变数据。

### 2.1 状态快照模型 (`model.rs`)

```rust
pub enum ConnectionStatus {
    Disconnected,
    Connecting { ip: String },
    Connected { ip: String },
    Error { ip: String, message: String },
}

pub enum PlayMode {
    ListLoop,     // 列表循环
    Shuffle,      // 随机播放
    SingleLoop,   // 单曲循环
}

pub enum DsdOutputMode {
    Native, // CMD_DOPF0 
    DoP,    // CMD_DOPF1 
    Pcm,    // CMD_DOPF2 
}

pub enum SourceKind {
    LocalUsb,
    LocalDisk,
    OpticalCd,
    Dlna,
    NasShare,
}

pub struct DiscoveredDevice {
    pub ip: String,
    pub last_seen_epoch_ms: i64,
    pub is_selected: bool,
}

pub struct AudioSpec {
    pub format_name: String,    // e.g. "DSF", "FLAC", "WAV"
    pub bits_per_sample: u32,   // e.g. 1, 16, 24
    pub sample_rate_hz: u32,    // e.g. 2822400, 96000
}

pub struct PlayerState {
    pub is_playing: bool,
    pub is_muted: bool,
    pub volume: u8,             // 0..=100
    pub position_sec: u32,
    pub duration_sec: u32,
    pub play_mode: PlayMode,
    pub track_title: String,
    pub dir_name: String,
    pub source_label: String,   // e.g. "NAS · Music_Lossless"
    pub audio_spec: AudioSpec,
    pub disk: i32,
    pub idx: i32,
    pub cover_file_path: Option<String>, // 本地缓存封面路径
    pub is_current_fav: bool,
}

pub struct HardwareSettings {
    pub device_model: String,   // g_type
    pub core_version: String,   // g_core_version
    pub audio_version: String,  // g_audio_version
    pub dsd_output: DsdOutputMode,
    pub dsd_channel_swap: bool,
    pub gapless_play: bool,
    pub pcm_filter_index: u8,   // 0..=5
    pub dsd_filter_index: u8,   // 0..=1
    pub backlight_on: bool,
    pub auto_lyrics: bool,
}

pub struct SourceCard {
    pub id: String,
    pub kind: SourceKind,
    pub name: String,
    pub disk: i32,
    pub subtitle: String,
    pub nas_ip: Option<String>,
}

pub struct MediaItem {
    pub disk: i32,
    pub idx: i32,
    pub item_type: String,      // 原始单字符类型: 'D','C','O','0','1','2','5','6' 等
    pub is_dir: bool,
    pub title: String,
    pub subtitle: String,
    pub thumb_file_path: Option<String>,
    pub is_fav: bool,
}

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

pub struct PlaylistSummary {
    pub id: i64,
    pub name: String,
    pub is_system_fav: bool,
    pub track_count: u32,
}

pub struct QueueTrack {
    pub title: String,
    pub source_name: String,
    pub fmt_label: String,
    pub disk: i32,
    pub idx: i32,
    pub dir_path: String,
}

pub struct PlayQueueState {
    pub queue_source_name: String, // 歌单名或目录名
    pub is_from_playlist: bool,
    pub play_mode: PlayMode,
    pub current_index: u32,
    pub tracks: Vec<QueueTrack>,
}

pub struct AppSnapshot {
    pub connection: ConnectionStatus,
    pub devices: Vec<DiscoveredDevice>,
    pub player: PlayerState,
    pub settings: HardwareSettings,
    pub browser: BrowserState,
    pub playlists: Vec<PlaylistSummary>,
    pub queue: PlayQueueState,
    pub invalid_track_keys: Vec<String>,
}
```

### 2.2 回调与导出方法 (`lib.rs`)

```rust
pub trait CoreCallback: Send + Sync {
    fn on_snapshot(&self, snapshot: AppSnapshot);
    fn on_toast(&self, message: String);
    fn on_nas_shares_found(&self, ip: String, shares: Vec<String>);
}
```

`JuelingCore` 对外导出方法（按 UI 页面分组）：
- **生命周期与连接**：
  - `new(data_dir: String, cache_dir: String, callback: Box<dyn CoreCallback>) -> Result<Arc<Self>, CoreError>`
  - `start()`, `stop()`, `on_foreground()`, `on_background()`
  - `connect_device(ip: String)`
- **媒体源与浏览**：
  - `refresh_sources()`（发 `CMD_PDIR0000`）
  - `rebuild_track_index()`（触发后台静默全量路径索引重建）
  - `open_dir(disk: i32, idx: i32)`（发 `CMD_LDIR`）
  - `go_parent_or_refresh()`（发 `CMD_PDIR`）
  - `search(keyword: String)`（空串自动恢复根目录，非空发 `CMD_SRCH`）
  - `rescan_source(disk: i32, item_type: String)` / `delete_source(disk: i32)` / `reconnect_dlna()`
  - `scan_nas_shares(ip: String, user: String, pass: String)`（发 `CMD_NASV`）
  - `mount_nas_shares(ip: String, user: String, pass: String, shares: Vec<String>)`（发 `CMD_NASS`）
- **歌单与队列**：
  - `create_playlist(name: String) -> Result<i64, CoreError>`
  - `delete_playlist(playlist_id: i64)`
  - `get_playlist_tracks(playlist_id: i64) -> Vec<QueueTrack>`
  - `validate_playlist(playlist_id: i64)` / `clear_invalid_tracks(playlist_id: i64)`
  - `toggle_quick_favorite(track: QueueTrack)`（切换「我喜欢的音乐」）
  - `add_track_to_playlist(playlist_id: i64, track: QueueTrack)`
  - `remove_track_from_playlist(playlist_id: i64, index: u32)`
  - `play_playlist(playlist_id: i64, start_index: u32)`
  - `play_dir_track(dir_name: String, tracks: Vec<QueueTrack>, start_index: u32)`（搜索模式下自动设为 `takeover = true`、`搜索结果` 队列）
  - `play_queue_index(index: u32)` / `remove_queue_index(index: u32)` / `clear_queue()` / `save_queue_as_playlist(name: String)`
- **播控与硬件设置**：
  - `toggle_play()`, `next_track()`, `prev_track()`, `toggle_mute()`, `seek(sec: u32)`, `cycle_play_mode()`
  - `toggle_cover_face()`（`CMD_IMAG` / `CMD_BACK`）
  - `set_volume(vol: u8)`（带 80ms 节流防抖）
  - `set_dsd_output(mode: DsdOutputMode)`、`toggle_dsd_swap()`、`toggle_gapless()`
  - `set_pcm_filter(index: u8)`、`set_dsd_filter(index: u8)`
  - `toggle_backlight()`、`standby_device()`、`clear_device_settings()`、`set_auto_lyrics(enabled: bool)`

---

## 3. 关键状态机与防抖规则

### 3.1 TCP 长连接与心跳 (`transport/control.rs`)
1. **读循环与粘包处理**：使用 `tokio::io::BufReader` 按 `\n` 读取文本行；若读到 `:BMPF:<lines>` 或 `:JPGF:<lines>`，切换到十六进制行接收模式直到读满行数或遇到下一个 `:` 开头帧头，解码写入 `cache_dir/covers/hw_cover.{bmp|jpg}` 后触发 `:IMAG:` 更新。
2. **心跳保活**：每 `2000ms` 发送一次 `CMD_CHCK<seq>` 并使 `heartbeat_miss += 1`；收到 `:CHCK:` 时清零 `heartbeat_miss`。当 `heartbeat_miss >= 3`（约 6 秒无响应）判定断线，关闭当前 Socket、通知 `ConnectionStatus::Disconnected`，并在 `1500ms` 后自动重连。
3. **写节流**：音量拖动（`CMD_SVOL`）在 Rust 侧做 `80ms` 尾缘节流（trailing debounce），仅发送最后一次目标音量，避免拖动条触发上百条 TCP 行阻塞硬件。

### 3.2 歌单连播自动切歌调度器 (`queue.rs`)
由于数播硬件本身不保存歌单，App 处于 `is_from_playlist == true` 时由 `QueueScheduler` 负责在曲目结束时下发下一首 `CMD_PONE`：
- **防连跳与首帧确认锁 (`switch_guard_until` + `seen_expected_playing`)**：每次下发 `CMD_PONE` 后，设置 `1500ms` 保护窗口并记录 `PendingPlay`；仅当收到目标 `(disk, idx)` 且处于播放态之后才将 `seen_expected_playing` 置为 `true`，防止硬件尚未切歌前的残留 `:info:` 帧触发重复切歌或死循环。
- **切歌触发条件**（满足任一且不在保护窗口内）：
  1. `duration_sec > 0` 且上一帧 `position_sec >= duration_sec.saturating_sub(2)`，且当前帧出现 `position_sec <= 1` 或 `!is_playing`（自然播完）；
  2. 硬件自主切到了非预期曲目（`(info.disk, info.idx) != (expected.disk, expected.idx)` 且已过保护窗口）。
- **播放模式计算**：
  - `ListLoop`：`(current_index + 1) % len`
  - `Shuffle`：随机选取非当前索引
  - `SingleLoop`：重新下发当前曲目（或开启硬件单曲循环）
- **非播放态校验与重扫兜底**：支持通过 `validate_playlist` 发起非播放态 `CMD_SRCH` 批量核验路径是否有效（将失效项写入 `invalid_track_keys`）；若发送 `CMD_PONE` 后硬件仍未切到目标曲目，按 `QueueTrack.title` 与 `source_name` 尝试匹配恢复并更新 SQLite 中的 `(disk, idx)`。

### 3.3 后台静默全库路径索引 (`IndexCrawlJob`)
- **无卡顿建库**：在客户端处于空闲根目录时静默遍历各存储盘符（`CMD_LDIR`，跳过 `998/999` 流媒体服务），扫描过程中**不逐条触发 `on_snapshot`**，全部收集完成后单事务写入 SQLite `track_index` 表。
- **触发策略**：
  1. 每次 App 启动首次进入空闲根目录（`!startup_index_done`）执行一次刷新；
  2. 运行期间每 300 秒检查一次 `CMD_PDIR0000` 首层签名（`index_root_sig`），若首层存储源无变化且索引非空则跳过；
  3. 用户可通过媒体源页「索引」按钮（`rebuild_track_index()`）随时手动强制重建。

### 3.4 短连接缩略图并发池 (`transport/image.rs`)
- 全局 `tokio::sync::Semaphore::new(3)` 限制同时连向 `ip:32505` 的 `CMD_ISML` 短连接不超过 **3 路**，单次连接/读超时 `2000ms`。
- 请求前先查 `cache_dir/covers/thumb_{disk}_{idx}.img`，命中则直接返回路径；未命中再入队拉取并写入磁盘，定期按文件修改时间执行 `100 MB` LRU 淘汰。

---

## 4. SQLite 持久化 Schema (`storage.rs`)

数据库文件位于 `data_dir/jueling.db`，开启 `PRAGMA journal_mode = WAL;` 与 `PRAGMA foreign_keys = ON;`。

```sql
-- 1. 歌单表
CREATE TABLE IF NOT EXISTS playlists (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    name          TEXT NOT NULL,
    is_system_fav INTEGER NOT NULL DEFAULT 0, -- 1 = 内置「我喜欢的音乐」，不可删除
    sort_order    INTEGER NOT NULL DEFAULT 0,
    created_at    INTEGER NOT NULL,
    updated_at    INTEGER NOT NULL
);

-- 初始化内置收藏歌单（仅首次）
INSERT INTO playlists (id, name, is_system_fav, sort_order, created_at, updated_at)
SELECT 1, '我喜欢的音乐', 1, 0, strftime('%s','now'), strftime('%s','now')
WHERE NOT EXISTS (SELECT 1 FROM playlists WHERE is_system_fav = 1);

-- 2. 歌单曲目表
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
CREATE INDEX IF NOT EXISTS idx_playlist_tracks_pid ON playlist_tracks(playlist_id, position);

-- 3. NAS 历史配置表
CREATE TABLE IF NOT EXISTS nas_profiles (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    ip                TEXT NOT NULL UNIQUE,
    username          TEXT NOT NULL,
    password          TEXT NOT NULL,
    last_shares_json  TEXT NOT NULL DEFAULT '[]',
    updated_at        INTEGER NOT NULL
);

-- 4. App 偏好与队列恢复快照
CREATE TABLE IF NOT EXISTS app_prefs (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);
-- 约定 key:
-- 'last_device_ip'      -> "192.168.5.102"
-- 'play_mode'           -> "ListLoop" | "Shuffle" | "SingleLoop"
-- 'auto_lyrics'         -> "1" | "0"
-- 'active_queue_json'   -> PlayQueueState 的 JSON 快照（重启恢复队列）
-- 'index_root_sig'      -> 首层存储源签名（用于 300s 周期增量判定）

-- 5. 全库完整路径索引表
CREATE TABLE IF NOT EXISTS track_index (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    disk      INTEGER NOT NULL,
    idx       INTEGER NOT NULL,
    title     TEXT NOT NULL,
    full_path TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_track_index_disk_idx ON track_index(disk, idx);
CREATE INDEX IF NOT EXISTS idx_track_index_title ON track_index(title);
```

---

## 5. Android 端实现规范 (`android/`)

### 5.1 后台保活：`PlaybackKeepAliveService`
- 继承 AndroidX Media3 `MediaSessionService`，在用户开始播放（特别是歌单连播模式）或连接数播后以**前台服务**启动，展示常驻媒体通知栏（显示当前曲名、来源、上一曲/播放暂停/下一曲按钮）。
- 通知栏动作直接透传给 `CoreRepository`（即调用 `JuelingCore` 的 `toggle_play()` / `next_track()` / `prev_track()`），从而保证：
  1. 熄屏/切后台时进程不被系统挂起，`QueueScheduler` 可稳定监听 `:info:` 自动切歌；
  2. 支持锁屏界面与蓝牙耳机按键控制数播。

### 5.2 UI 状态驱动规范
- `CoreRepository` 作为进程级单例持有 `Arc<JuelingCore>`，在 `CoreCallback.on_snapshot()` 回调中更新 `MutableStateFlow<AppSnapshot>`。
- 4 个一级页面（`SourcesScreen`、`PlaylistsScreen`、`PlayerScreen`、`SettingsScreen`）均为无状态 Compose 函数，仅订阅 `StateFlow` 并派发意图给 `CoreRepository`，禁止在 UI 层直接操作 Socket 或解析协议字符串。

---

## 6. 物理机验证与开发里程碑

1. **Milestone 1（Rust 内核 + 物理机冒烟，已完成）**：实现 `protocol`、`discovery`、`control` 与 `examples/hw_smoke.rs`，连接物理机（`192.168.5.102`）完成编码、封面与切歌时序校准。
2. **Milestone 2（本地持久化与队列调度，已完成）**：完成 `storage.rs`（SQLite 5 张表含 `track_index`）与 `queue.rs`，`cargo test` 7 项单元测试全量通过。
3. **Milestone 3（Android Compose 客户端，已完成并真机验证）**：通过 `cargo-ndk` 编译 `arm64-v8a` / `armeabi-v7a` / `x86_64` 动态库，完成 `PlaybackKeepAliveService`、NAS SMB 挂载（`//192.168.5.220/data/music`）、全库路径索引、搜索队列接管与统一 Hi-Fi 组件库。
4. **Milestone 4（iOS SwiftUI 客户端，待开发）**：在 macOS + Xcode 环境交叉编译 `aarch64-apple-ios` 静态库并打包 `JuelingCore.xcframework`，配置 `NSLocalNetworkUsageDescription` 权限与前后台重连后实现 SwiftUI 4-Tab 视图。
