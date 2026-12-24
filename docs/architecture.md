# 应用架构与 UI 结构

## 1. 包体与资源分布

`jueling_audio-V1.0.3.apk` 共包含 72 个条目：

- `AndroidManifest.xml`：应用清单（单 Activity，允许备份，`debuggable="true"`）
- `classes.dex`：共 548 个类
  - `android.support.v4.*`：502 个类（Support v4 兼容库，主要用于 `ViewPager` 与 `PagerAdapter`）
  - `com.example.jueling_audio.*`：46 个类（全部业务与通信代码）
- `resources.arsc`：65 条字符串资源与资源索引表
- `res/layout/`：7 个布局文件（`activity_main.xml`、`music.xml`、`browser.xml`、`nas.xml`、`config.xml`、`list_item.xml`、`nas_list_item.xml`）
- `res/menu/main.xml`：菜单资源
- `res/drawable*/`：图标、按钮状态与背景资源
- `assets/`：4 个图标字体文件（`app_ctrl.ttf`、`icomoon.ttf`、`icomoon_src.ttf`、`list_op.ttf`）
- `META-INF/`：JAR 签名文件（`CERT.RSA`、`CERT.SF`、`MANIFEST.MF`）

---

## 2. 类结构与职责划分

| 类名 | 基类/接口 | 职责 |
| :--- | :--- | :--- |
| `MainActivity` | `Activity` | 主界面容器、UI 事件分发、`parse_msg()` 协议解析中心、状态机与定时器管理 |
| `SocThread` | `Thread` | UDP `19505` 端口监听线程，接收设备广播包并向主线程转发 `:IPIP:` 与 `IP<ip>\|<payload>` |
| `tcp_thread` | `Thread` | TCP `32505` 端口长连接线程，维护发送队列、自动重连、行读取与 `:BMPF:`/`:JPGF:` 十六进制图片接收 |
| `MainActivity$CMD_AsyncTask` | `AsyncTask` | TCP `32505` 短连接任务（`2000ms` 超时），发送单条命令并按文本行或 `Bitmap` 处理返回 |
| `MainActivity$NewsAsyncTask` | `AsyncTask` | TCP `32505` 短连接缩略图加载任务，发送 `CMD_ISML` 并写入 `LruCache` 内存缓存 |
| `MainActivity$MyAdapter` | `BaseAdapter` | 浏览页（`browser.xml`）文件/目录列表适配器，使用 `icomoon.ttf` 与 `list_item.xml` |
| `MainActivity$MyAdapter_nas` | `BaseAdapter` | NAS 页（`nas.xml`）共享卷勾选列表适配器，使用 `nas_list_item.xml` |
| `MainActivity$14` | `PagerAdapter` | 管理 `ViewPager` 内的 4 个页面视图 |
| `MainActivity$MyOnPageChangeListener` | `OnPageChangeListener` | 监听页面切换；在浏览页左滑/边界滚动时触发返回上级目录 `CMD_PDIR` |
| `MainActivity$15` / `$16` / `$17` | `Handler` | 分别对应 `mhandler_rcv`（UDP）、`mhandler_rcv_tcp`（TCP）、`mhandler_noti`（列表刷新/图片通知），最终均调用 `parse_msg()` 或刷新适配器 |
| `MainActivity$18` | `TimerTask` | 周期性心跳与防抖倒计时任务：发送 `CMD_CHCK`，检查 `heart_beat_cnt` 超时并触发 `TCP_thread.close()` |
| `MainActivity$19` | `TimerTask` | 列表可见区域异步缩略图触发任务：在列表滚动稳定后通知 `:NOTI:` 触发 `NewsAsyncTask` |
| `MainActivity$2` ~ `$5` | `OnCheckedChangeListener` | 配置页 `RadioGroup` 监听（DSD 输出模式、PCM 滤波器、DSD 滤波器、设备 IP 选择） |
| `MainActivity$6` / `$7` | `OnItemClickListener` / `OnItemLongClickListener` | 浏览页列表点击（进目录 `CMD_LDIR` / 播单曲 `CMD_PONE` / DLNA `CMD_DLNA`）与长按弹窗（重扫 `CMD_SCAN`、删除 `CMD_DELE`、重连 DLNA `CMD_RSDL`） |
| `MainActivity$8` | `OnItemClickListener` | NAS 共享卷列表点击勾选切换 |
| `MainActivity$9` ~ `$11` | `OnTouchListener` | 播放/上一曲/下一曲按钮按下态视觉反馈 |
| `MainActivity$12` / `$13` | `OnSeekBarChangeListener` | 音量条（`CMD_SVOL`）与播放进度条（`CMD_SEEK`）拖动控制 |
| `MainActivity$20` / `$21` | `DialogInterface.OnClickListener` | 二次确认弹窗：清除设置（`CMD_CLRD`）与待机（`CMD_SDBY`） |

---

## 3. UI 页面与控件布局

主布局 [res/layout/activity_main.xml] 顶部为 4 个 Tab 导航栏（`浏览`、`播放`、`设置`、`NAS`），下方为 `ViewPager`：

1. **浏览页（`browser.xml`，Tab 0）**
   - 顶部工具栏：搜索框（`search_name`）、搜索按钮（`CMD_SRCH`）、收藏按钮（`CMD_FAVI`，代码中默认设为 `INVISIBLE=4`）、根目录按钮（`btn_home` → `CMD_PDIR...0`）、刷新按钮（`btn_refresh` → `CMD_PDIR`）。
   - 当前路径与条目数：`tv_cur_dir`、`tv_item_num`。
   - 文件列表：`ListView`（`lv_browse`），每项对应 `list_item.xml`（图标 + 名称）。

2. **播放页（`music.xml`，Tab 1）**
   - 封面图：`ImageView`（`img_face`），点击在 `CMD_IMAG` 与 `CMD_BACK` 间切换。
   - 曲目与格式信息：跑马灯曲名 `tv_music_name`、音频格式/采样率/位深 `tv_fmt`。
   - 进度控制：当前时间、进度 `SeekBar`（`CMD_SEEK`）、总时长。
   - 播控按钮：静音（`CMD_MUTE`）、上一曲（`CMD_PREV`）、播放/暂停（`CMD_PLAY`）、下一曲（`CMD_NEXT`）、播放模式（`CMD_MODE`）。

3. **设置页（`config.xml`，Tab 2，`ScrollView`）**
   - **音量控制**：`SeekBar` `seek_vol`（0–100，发送 `CMD_SVOL`）。
   - **DSD 输出设置**：`RadioGroup`（`Native` → `CMD_DOPF0 `、`DoP` → `CMD_DOPF1 `、`PCM` → `CMD_DOPF2 `）。
   - **DSD 声道设置**：`Switch` `sw_dsd_lr`（`CMD_DLRF`）。
   - **无缝播放设置**：`Switch` `sw_gapless_play`（`CMD_GAPL`）。
   - **设备控制**：`屏显开关`（`CMD_DOFF`）、`清除设置`（弹窗确认后发 `CMD_CLRD`）、`数播待机`（弹窗确认后发 `CMD_SDBY`）。
   - **DAC PCM 滤波器设置**：6 选 1（`CMD_DACP0 ` ~ `CMD_DACP5 `）。
   - **DAC DSD 滤波器设置**：2 选 1（`CMD_DACD0 ` ~ `CMD_DACD1 `）。
   - **版本与设备连接**：显示 APP 版本、设备型号（`g_type`）、核心版本（`g_core_version`）、音频处理版本（`g_audio_version`）；支持手动输入 IP 并点击 `连接数播`（调用 `tcp_thread.SetIP()` + `close()` 重连），下方 `ip_group` 提供最多 5 个自动发现设备的 `RadioButton` 槽位。

4. **NAS 页（`nas.xml`，Tab 3）**
   - 输入区：`IP`、`用户名`（空值默认回退为 `jialong`）、`密码`（空值默认回退为 `1234`）。
   - 操作按钮：`查看共享卷`（`CMD_NASV`）、`设置共享卷`（`CMD_NASS`）。
   - 共享卷列表：`ListView`（`nas_list_item.xml`，`CheckBox` + 卷名）。

---

## 4. 线程通信与本地存储

```
[SocThread (UDP 19505)] ──(inHandler: mhandler_rcv)──────┐
[tcp_thread (TCP 32505)] ─(inHandler: mhandler_rcv_tcp)──┼──> MainActivity.parse_msg()
[CMD_AsyncTask (TCP 32505)] ─────────────────────────────┘       │
                                                                 ├─> 更新 UI 控件与状态字段
[Timer1 / MainActivity$19] ─(mhandler_noti: ":NOTI:")──> 触发 NewsAsyncTask (TCP 32505)
```

- **内存缓存**：`MainActivity$1` 继承 `android.util.LruCache`，用于缓存列表缩略图（key 格式为 `<disk_idx>-<idx>`）。
- **私有文件**：`tcp_thread` 接收 `:BMPF:` 或 `:JPGF:` 数据后，通过 `Context.openFileOutput(..., MODE_PRIVATE)` 写入应用私有目录的 `bmp.bmp` 或 `jpg.jpg`，再由 `MainActivity.parse_msg()` 通过 `openFileInput()` 解码展示到 `img_face`。
