# 爵聆数播通信协议规范

本文档整理自 `jueling_audio-V1.0.3.apk` 的反汇编字节码（`SocThread`、`tcp_thread`、`MainActivity` 及异步任务类），描述 App 与数播硬件设备之间的完整网络通信协议。

---

## 1. 传输通道总览

| 通道 | 传输层 | 端口 | 负责类 | 编码与成帧 | 主要用途 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **设备发现** | UDP | `19505` (`0x4c31`) | `SocThread` | 原始字节包（最大 `1024B`），UTF-8 负载 + 校验 | 接收局域网设备广播，发现设备 IP 与状态推送 |
| **主控长连接** | TCP | `32505` (`0x7ef9`) | `tcp_thread` | 换行符分隔文本行（`println` / `readLine`）；图片段为 hex 行 | 全部播控/配置/目录指令、心跳、设备状态同步、大图传输 |
| **缩略图短连接** | TCP | `32505` (`0x7ef9`) | `MainActivity$NewsAsyncTask` | 请求文本行 + 原始二进制图片流（`soTimeout=2000ms`） | 异步拉取列表项专辑封面缩略图（`CMD_ISML`） |
| **单次命令短连接** | TCP | `32505` (`0x7ef9`) | `MainActivity$CMD_AsyncTask` | 请求文本行 + 单行文本或图片流（`soTimeout=2000ms`） | 封面大图切换（`CMD_IMAG`/`CMD_BACK`）等短连接请求 |

---

## 2. 核心交互流程

```mermaid
sequenceDiagram
    participant App as App (MainActivity)
    participant UDP as SocThread (UDP:19505)
    participant TCP as tcp_thread (TCP:32505)
    participant Dev as 数播设备

    Dev-->>UDP: 局域网 UDP 广播包 (port 19505)
    UDP->>App: ":IPIP:<dev_ip>" & "IP<dev_ip>|<utf8_payload>"
    App->>TCP: SetIP(dev_ip) & close() 触发连接
    TCP->>Dev: TCP Connect (dev_ip:32505)
    TCP->>App: ":TCPO:" (连接成功)

    loop 周期保活与状态同步
        App->>TCP: Send("CMD_CHCK<cnt>")
        TCP->>Dev: "CMD_CHCK<cnt>\n"
        Dev-->>TCP: ":CHCK:..." / ":info:..." / ":nmsg:..."
        TCP->>App: 转发至 parse_msg() 更新 UI
    end

    App->>TCP: Send("CMD_LDIR0010")
    TCP->>Dev: "CMD_LDIR0010\n"
    Dev-->>TCP: ":LDIR:..." + 多行 ":LIST:..." + ":NOTI:..."
    TCP->>App: 更新目录列表并触发 NewsAsyncTask 拉取缩略图
```

---

## 3. 各通道协议细节

### 3.1 UDP 设备发现 (`SocThread`)
- 绑定本地 `DatagramSocket(19505)`，缓冲区 `1024` 字节。
- 收到报文后：
  1. 提取发送方源 IP，向 `MainActivity` 发送内部消息 `:IPIP:<ip>`，将其填入设置页 `ip_group` 的 5 个槽位之一（若尚未连接则自动选为 `cur_ip` 并连接 TCP）。
  2. 对报文有效载荷执行字节校验（校验失败时记录 `"CRC FAILED"` 日志并丢弃）。
  3. 校验通过后，将载荷按 `UTF-8` 解码，拼接为 `IP<ip>|<payload>` 发送给 `parse_msg()`；`parse_msg()` 校验 `<ip>` 与 `cur_ip` 一致（或 `cur_ip` 为空）后，截取首个 `:` 起的内容交由统一帧分发逻辑处理。

### 3.2 TCP 主控长连接 (`tcp_thread`)
- **连接参数**：目标端口 `32505`，`Socket.setSoTimeout(300)`（300ms 读超时）。
- **发送机制**：`Send(cmd)` 将指令包装进 `HashMap("cmd", cmd)` 加入 `ArrayList` 队列，工作线程循环调用 `SendTo()` 使用 `PrintWriter.println()` 发送并 `flush()`。其中 `CMD_CHCK` 心跳指令在发送后更新 `last_tm`。
- **心跳与断线重连**：
  - `MainActivity$18` 定时器定期发送 `CMD_CHCK<seq>` 并递减 `heart_beat_cnt`；收到 `:CHCK:` 响应时将 `heart_beat_cnt` 恢复为 `3`。当 `heart_beat_cnt == 0` 时判定超时，置 `g_connected_flag = false` 并调用 `TCP_thread.close()`。
  - `tcp_thread.run()` 在 `client == null` 或 `isConnected()==false` / `isClosed()==true` 或空闲计数超限时重置连接、向主线程发送 `:SLST:` 断线通知，并休眠后调用 `conn()` 重连。

### 3.3 TCP 图片传输协议
App 支持两种图片获取路径：
1. **短连接直接解码（`NewsAsyncTask` / `CMD_AsyncTask`）**：
   - 连接 `ip:32505`（`soTimeout = 2000ms`），发送命令行后直接调用 `BitmapFactory.decodeStream(client.getInputStream())`。
2. **长连接文本行十六进制传输（`tcp_thread` 的 `:BMPF:` / `:JPGF:`）**：
   - 服务端发送帧头 `:BMPF:<行数>` 或 `:JPGF:<行数>`。
   - App 打开私有文件 `bmp.bmp` 或 `jpg.jpg`，逐行读取后续文本（遇到以 `:` 开头的行或达到指定行数时结束）。
   - 每行内容按**十六进制字符串**解析（`Integer.valueOf(sub, 16)`）还原为原始字节写入文件。
   - 接收完成后关闭文件流，向主线程发送 `:BMPF:`、`:JPGF:` 或 `:IMAG:`，由 `parse_msg()` 读取对应文件并更新 `img_face`。

---

## 4. 下行控制指令集 (`CMD_*`)

所有指令均以文本行（末尾 `\n`）发送；其中 `format_3` 为 `DecimalFormat("000")`，将磁盘编号格式化为 **3 位数字**。

### 4.1 播放与音量控制
| 指令 | 触发场景 | 完整格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `CMD_PLAY` | 点击播放/暂停按钮 | `CMD_PLAY` | 切换播放与暂停状态 |
| `CMD_NEXT` | 点击下一曲按钮 | `CMD_NEXT` | 播放下一曲 |
| `CMD_PREV` | 点击上一曲按钮 | `CMD_PREV` | 播放上一曲 |
| `CMD_MODE` | 点击循环模式按钮 | `CMD_MODE` | 切换单曲循环/列表循环/随机等模式 |
| `CMD_MUTE` | 点击静音按钮 | `CMD_MUTE` | 切换静音状态 |
| `CMD_SVOL` | 拖动音量条 `seek_vol` | `CMD_SVOL<vol>` | `<vol>` 为 `0`~`100` 整数 |
| `CMD_SEEK` | 拖动播放进度条 `seek` | `CMD_SEEK<pos>` | `<pos>` 为进度条整数值 |

### 4.2 目录浏览、播放与搜索
| 指令 | 触发场景 | 完整格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `CMD_LDIR` | 点击目录/盘符条目 | `CMD_LDIR<disk:3位><idx>` | 列出指定磁盘与索引下的子目录/文件 |
| `CMD_PDIR` | 返回上级/刷新/回根目录 | `CMD_PDIR<disk:3位><idx>` | 传入当前 `g_idx` 为刷新；传 `0` 为回根目录 |
| `CMD_PONE` | 点击曲目条目 | `CMD_PONE<disk:3位><idx>` | 播放指定磁盘与索引的曲目 |
| `CMD_SRCH` | 点击搜索按钮 | `CMD_SRCH<keyword>` | 按关键词搜索本地曲库 |
| `CMD_FAVI` | 点击收藏按钮 | `CMD_FAVI` | 获取收藏列表 |
| `CMD_SCAN` | 长按条目选择“重新扫描” | `CMD_SCAN<disk:3位><type>` | 重新扫描指定磁盘（`<type>` 为单字符类型） |
| `CMD_DELE` | 长按条目选择“从登记中删除” | `CMD_DELE<disk:3位>` | 从登记中删除指定条目 |
| `CMD_DLNA` | 点击 DLNA 类型条目（`type` 为 `'5'`/`'6'`） | `CMD_DLNA<type>` | 切换/操作 DLNA 模式 |
| `CMD_RSDL` | 长按提示重连 DLNA | `CMD_RSDL` | 重置/重连 DLNA 服务 |

### 4.3 封面与图片
| 指令 | 触发场景 | 完整格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `CMD_ISML` | `NewsAsyncTask` 加载列表缩略图 | `CMD_ISML<disk:3位> <idx>` | 注意 `<disk>` 与 `<idx>` 之间有一个空格 |
| `CMD_IMAG` | 点击 `img_face`（封面正面） | `CMD_IMAG<disk:3位><g_idx>` | 请求当前曲目大图（通过 `CMD_AsyncTask`） |
| `CMD_BACK` | 再次点击 `img_face`（切换背面） | `CMD_BACK<disk:3位><g_idx>` | 请求曲目背面/附加图（通过 `CMD_AsyncTask`） |

### 4.4 DAC 与硬件配置
| 指令 | 触发场景 | 完整格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `CMD_DOPF` | DSD 输出模式选择 | `CMD_DOPF0 ` / `CMD_DOPF1 ` / `CMD_DOPF2 ` | `0`=Native, `1`=DoP, `2`=PCM（**末尾带空格**） |
| `CMD_DACP` | DAC PCM 滤波器选择 | `CMD_DACP0 ` ~ `CMD_DACP5 ` | 6 种 PCM 滤波器预设（**末尾带空格**） |
| `CMD_DACD` | DAC DSD 滤波器选择 | `CMD_DACD0 ` / `CMD_DACD1 ` | `0`=39k~312kHz, `1`=76k~608kHz（**末尾带空格**） |
| `CMD_DLRF` | DSD 声道切换开关 | `CMD_DLRF` | 切换 DSD 左右声道交换 |
| `CMD_GAPL` | 无缝播放开关 | `CMD_GAPL` | 切换 Gapless 无缝播放 |
| `CMD_DOFF` | 屏显开关按钮 | `CMD_DOFF` | 切换数播屏幕/背光开关 |
| `CMD_SDBY` | 待机确认弹窗 | `CMD_SDBY` | 使数播进入待机状态 |
| `CMD_CLRD` | 清除设置确认弹窗 | `CMD_CLRD` | 清除 Wi-Fi、扫描列表等设置 |
| `CMD_CHCK` | 定时器心跳 | `CMD_CHCK<seq>` | 携带递增序号的心跳包 |

### 4.5 NAS 共享配置
| 指令 | 触发场景 | 完整格式 | 说明 |
| :--- | :--- | :--- | :--- |
| `CMD_NASV` | 点击“查看共享卷” | `CMD_NASV<ip>^^<user>^^<passwd>` | 字段以 `^^` 分隔；`user` 为空默认 `jialong`，`passwd` 为空默认 `1234` |
| `CMD_NASS` | 点击“设置共享卷” | `CMD_NASS<ip>^^<user>^^<passwd>^^<share>` | 对选中的共享卷（`sel="1"`）逐一发送挂载配置 |

---

## 5. 上行响应帧 (`:*:`)

`MainActivity.parse_msg(String msg)` 统一处理来自 UDP、TCP 与内部状态通知的消息，所有帧均以 **6 字符前缀 `:XXXX:`** 开头：

### 5.1 连接、发现与控制反馈
| 前缀 | 来源 | 负载格式与处理逻辑 |
| :--- | :--- | :--- |
| `:IPIP:` | `SocThread`（内部） | `:IPIP:<ip>`；更新设置页 `ip_group` 的 5 个设备 IP 槽位，必要时切换 `cur_ip` |
| `:TCPO:` | `tcp_thread`（内部） | TCP 连接建立；置 `g_connected_flag = true`，提示“连接数播成功” |
| `:SLST:` | `tcp_thread`（内部） | TCP 连接断开通知 |
| `:CHCK:` | 数播设备 | 心跳响应；将 `heart_beat_cnt` 恢复为 `3` |
| `:CLRD:` | 数播设备 | 清除设置完成；清空列表并提示“清除设置成功，需重新拔插 USB，重新设置 NAS” |
| `:RSDL:` | 数播设备 | 提示“请前往音乐 APP 重连 DLNA” |
| `:NCON:` | 内部状态 | 未连接提示，“正在连接播放器” |

### 5.2 目录与列表响应
| 前缀 | 负载格式（索引从 `0` 开始） | 说明 |
| :--- | :--- | :--- |
| `:LDIR:` | `[6..9)` `g_cur_disk` (3位)<br>`[9..15)` `g_dir_idx` / `parents` (6位)<br>`[15..)` 当前路径名 | 更新当前目录标题（`/` 或空显示“根目录”），清空 `listItems` 准备接收 `:LIST:` |
| `:LIST:` | `[6..9)` `disk` (3位)<br>`[9]` `type` (1字符)<br>`[10..16)` `idx` (6位)<br>`[16..)` 条目名称（`^^` 替换为 `\n`，`.` 替换为 `. `） | 向 `listItems` 追加一条目录/曲目项，并更新 `async_Start`/`async_End` |
| `:SRCH:` | `[6..)` 搜索标题/结果提示 | 进入 `search_mode = true`，清空列表并更新标题 |
| `:FAVI:` | `[6..)` 收藏标题 | 进入 `search_mode = true`，清空列表并更新标题 |
| `:LFAV:` | `[6..9)` `disk` (3位)、`[9]` `type`、`[10..19)` `start` (9位)、`[19..)` 由 `^^` 分隔 `path` / `uuid` / `str` | 解析收藏列表条目并加入 `listItems` |
| `:NOFL:` | 无附加参数 | Toast 提示“没有音乐文件” |
| `:NOTI:` | 内部/设备通知 | 刷新 `MyAdapter`，当当前播放项 `cur_item_pos > 5` 时平滑滚动列表，并触发可见区域缩略图加载 |

### 5.3 NAS 与图片响应
| 前缀 | 负载格式与处理逻辑 |
| :--- | :--- |
| `:NASV:` | `[6..)` 为发现的共享卷名称，添加到 `listItems_nas` 并刷新 NAS 列表 |
| `:NASS:` | Toast 提示“NAS 设置成功，请前往浏览页面查看”，并自动切回浏览页（Tab 0）发送 `CMD_PDIR` 刷新根目录 |
| `:BMPF:` | 通知主线程读取本地私有文件 `bmp.bmp` 解码并显示到 `img_face` |
| `:JPGF:` | 通知主线程读取本地私有文件 `jpg.jpg` 解码并显示到 `img_face` |
| `:IMAG:` | 图片传输结束/状态刷新信号 |

### 5.4 状态同步帧：`:nmsg:` 与 `:info:`

#### `:nmsg:`（精简状态同步，定长字符位）
| 偏移 | 长度 | 目标字段 | 含义 |
| :--- | :--- | :--- | :--- |
| `6` | 1 | `g_mute` | 静音状态（`'1'`=静音） |
| `7` | 1 | `g_pause` | 播放/暂停状态（`'0'`=播放/暂停图标切换） |
| `8` | 1 | `g_mode` | 循环模式（`'1'`/`'3'`/`'4'` 对应不同模式图标） |
| `9` | 1 | `g_dop_mode` | DSD 输出模式 |
| `10` | 1 | `g_dsd_lr_flag` | DSD 声道切换状态 |
| `11` | 1 | `g_gapless_play_flag` | 无缝播放状态 |

#### `:info:`（完整播放与硬件状态帧）
头部固定偏移解析后，尾部使用 `^^` 分隔曲目名称、目录名称与格式名称：

| 偏移 | 长度 | 类型 | 目标字段 | 含义 |
| :--- | :--- | :--- | :--- | :--- |
| `6..10` | 4 | String | `g_type` | 设备型号 |
| `10..16` | 6 | int | `g_idx` | 当前曲目索引 |
| `16..19` | 3 | int | `g_disk` | 当前磁盘编号（`998`/`999` 时 `g_parents` 置 `-1`） |
| `19..24` | 5 | int | `g_cur_time` | 当前播放时间（秒） |
| `24..29` | 5 | int | `g_duration` | 曲目总时长（秒） |
| `29..37` | 8 | int | `g_samples_per_sec` | 采样率（Hz） |
| `37` | 1 | char | `g_mute` | 静音状态 |
| `38` | 1 | char | `g_pause` | 播放/暂停状态 |
| `39` | 1 | char | `g_mode` | 播放模式 |
| `40..42` | 2 | int | `g_bps` | 位深（bit） |
| `42..45` | 3 | int | `g_vol` | 音量（`0`–`100`） |
| `45` | 1 | char | `g_dop_mode` | DSD 输出模式（`'0'`=Native 等） |
| `46` | 1 | char | `g_dsd_lr_flag` | DSD 声道切换（`'1'`=开启） |
| `47` | 1 | char | `g_gapless_play_flag` | 无缝播放（`'1'`=开启） |
| `48` | 1 | char | `g_dsd_filter_mode` | DSD 滤波器模式 |
| `49` | 1 | char | `g_pcm_filter_mode` | PCM 滤波器模式 |
| `50..56` | 6 | int | `g_parents` | 父目录索引 |
| `56..59` | 3 | int | `g_bk_light` | 屏幕背光状态 |
| `59..67` | 8 | String | `g_core_version` | 核心固件版本 |
| `67..72` | 5 | String | `g_audio_version` | 音频处理版本 |
| `72..` | 变长 | String | `cur_music_name ^^ cur_dir_name ^^ cur_fmt_name` | 曲名、所在目录、音频格式（以 `^^` 分隔） |
