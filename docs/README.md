# 爵聆数播 (`jueling_audio`) 项目与文档总览

本项目为爵聆数播（如 `J15A`）跨端现代客户端工程，采用 **Rust 共享内核 (`shared/core-rust`) + 原生 UI 客户端（`android/` Jetpack Compose 已上线实测，预留 `ios/` SwiftUI 与 HarmonyOS 绑定）** 架构，协议基准来自对原版 [jueling_audio-V1.0.3.apk](../jueling_audio-V1.0.3.apk) 的只读静态分析与真机联调验证。

---

## 1. 当前工程状态

| 模块 | 状态 | 说明 |
| :--- | :--- | :--- |
| **共享内核 (`shared/core-rust`)** | 已完成 | UDP `19505` 发现、TCP `32505` 长连接与心跳重连、GBK/UTF-8 适配、`:BMPF:`/`:JPGF:` 封面缓存、SQLite 歌单/队列/全库路径索引 (`track_index`)、双模式队列调度 (`queue.rs`)、UniFFI 导出 |
| **Android 客户端 (`android/`)** | 已完成并真机验证 | Jetpack Compose 暗夜 Hi-Fi UI、4-Tab 导航、悬浮可收起/拖拽迷你播放条、Media3 前台保活服务、NAS SMB 挂载管理、歌单校验与删除、全局搜索队列接管 |
| **iOS 客户端 (`ios/`)** | 待开发 | 需 macOS + Xcode，通过 `uniffi-bindgen` 生成 Swift 绑定并打包 `JuelingCore.xcframework` 复用 Rust 内核 |

---

## 2. 原版 APK (`jueling_audio-V1.0.3.apk`) 基准信息

| 属性 | 值 |
| :--- | :--- |
| **应用名称** | 爵聆数播 |
| **包名** | `com.example.jueling_audio` |
| **版本名称 / 版本号** | `1.0.3` / `20190628` |
| **编译/目标 SDK** | `minSdkVersion=17`, `targetSdkVersion=17` (Android 4.2.2) |
| **文件大小** | `1,042,686` 字节（72 个 ZIP 条目） |
| **原生库 (`lib/`)** | 无（纯 Java/Dalvik 实现，`classes.dex` 大小 `802,772` 字节） |
| **声明权限** | `android.permission.INTERNET`、`android.permission.ACCESS_WIFI_STATE` |
| **签名证书** | Android Debug 调试证书（`CN=Android Debug, O=Android, C=US`，`SHA256withRSA`，有效期 `2018-12-01` ~ `2048-11-23`） |

---

## 2. 核心架构概览

该应用采用**单 Activity + `ViewPager` 四页面**架构，逻辑全部集中在 `com.example.jueling_audio` 包下的 46 个类中，通过三条网络通道与局域网内的爵聆数播硬件设备通信：

1. **UDP 广播发现通道（端口 `19505` / `0x4c31`）**：`SocThread` 监听局域网设备广播，自动发现设备 IP 并维护最多 5 个候选设备列表。
2. **TCP 主控长连接通道（端口 `32505` / `0x7ef9`）**：`tcp_thread` 维持与选中设备的长连接，采用**换行分隔的文本行协议**，负责发送控制指令（`CMD_*`）、心跳保活（`CMD_CHCK`）、接收状态同步（`:info:`、`:nmsg:`、`:LIST:`、`:LDIR:` 等）以及分段十六进制编码的封面图片（`:BMPF:` / `:JPGF:`）。
3. **TCP 短连接异步任务通道（端口 `32505` / `0x7ef9`）**：`MainActivity$NewsAsyncTask` 与 `MainActivity$CMD_AsyncTask` 在需要时发起短连接（`soTimeout = 2000ms`），分别用于列表缩略图流式加载（`CMD_ISML`）与单次图文/命令请求。

---

## 3. 文档导航

- **[应用架构与 UI 结构 (`architecture.md`)](architecture.md)**：原版 APK 包体组成、Manifest、核心类职责及线程/Handler 协作模型。
- **[通信协议规范 (`protocol.md`)](protocol.md)**：UDP 发现、TCP 长/短连接时序、心跳与重连机制、`:BMPF:`/`:JPGF:` 图片传输格式、完整下行指令（`CMD_*`）与上行响应（`:XXXX:`）字段解析表。
- **[新版 UI 设计规范 (`ui-design.md`)](ui-design.md)**：4-Tab 信息架构（媒体源 / 歌单 / 播放 / 设置）、网易云风格队列抽屉、歌词切换及协议控件映射。
- **[技术架构与持久化详细设计 (`tech-design.md`)](tech-design.md)**：`shared/core-rust` 模块划分、UniFFI 数据模型与接口契约、队列连播状态机、SQLite Schema 及 Android 后台保活规范。
