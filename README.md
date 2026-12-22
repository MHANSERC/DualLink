# DualLink

**简体中文** | [English](#english)

Android 双机蓝牙互通：两台安卓手机通过经典蓝牙 RFCOMM 建立一条常在线的点对点通道，**通知镜像**,**音乐控制**为主。不依赖云端、账号体系、局域网， App 不声明 `INTERNET` 权限。


- 当前版本：`1.1-RC2`（versionCode 12），迭代记录见 [CHANGES.md](CHANGES.md)
- 语言/框架：Kotlin + Jetpack Compose（Material 3），无第三方 SDK
- 许可证：GPL-3.0（见 [LICENSE](LICENSE)）

## 功能现状

### 已实现

| 功能 | 说明 |
| --- | --- |
| 主力机 / 备用机角色 | App 内选择，随时可改，与传输层监听/连接角色无关 |
| 通知镜像 | 标题/正文/包名/时间镜像到对端；支持方向预设（主力→备用 / 备用→主力 / 双向 / 自定义） |
| 通知消除同步 | 本机划掉，对端同步消失 |
| 消息同步白名单 | 选择哪些应用的通知才同步；默认关闭，关闭时行为与旧版一致 |
| 音乐控制 | 远程播放 / 暂停 / 上一首 / 下一首 / 音量调节 + 对端 mini player；支持「±1 档」微调与对端播放状态上岛（澎湃 OS 超级岛 / ColorOS 流体云，标准媒体通知，不接厂商私有通道） |
| 剪贴板同步 | 模块化内置模块：发送端通过快捷设置磁贴 / 通知按钮 / 透明页抓取文本，接收端默认收到即写入剪贴板（不做内容拦截，凭据拦截开关默认关闭），跨 ROM 兜底回读校验 |
| 模块页 | 底部「模块」页集中管理内置模块（电量看板 / 低电量提醒 / 剪贴板同步 / 靠近自动静音 / 防丢报警 / 找手机 / 美术皮肤），每个模块可单独开关，设置按模块 KV 落盘 |
| 电量看板与低电量提醒 | 主页卡片显示两台电量与充电状态；低电量自动提醒对端（#17） |
| 防丢报警 | 断连后冷静期再报警（响铃 / 震动 / 通知可选），连接态拿不到 RSSI，按断连兜底（#20） |
| 找手机 | 模块化内置模块：点一下让对端以闹钟通道强响铃 + 循环震动 + 高优先级通知，静音也能听到；不受角色 / 通知镜像开关影响；通知栏或发起端可停止，最长 120 秒自动停（#18） |
| 美术皮肤（energy） | 可整体开关的视觉皮肤：状态圆点 / 主按钮发光、充电时边线柔光律动（播放/暂停键不再随播放起律动灯光），关掉即回原界面 |
| 桌面图标底色 | 深色底 / 白色底两套启动图标，设置页「桌面图标」里随时切换（本机偏好，不同步对端；部分桌面可能需返回桌面后刷新） |
| 镜像到达震动 | 通知到达时本机主动震一下（渠道震动在部分 ROM 被吞，由 App 兜底） |
| 靠近自动静音 | 两机蓝牙已连接时，本机对会镜像的通知不响铃、不震动（系统通知音效抑制），由对端负责提醒；模块开关默认关闭 |
| ROM 识别与保活引导 | 加权打分识别 ColorOS / HyperOS / OriginOS / Flyme / HarmonyOS / MagicOS / One UI / myui（联想摩托罗拉）/ AOSP，逐 ROM 给出后台权限设置路径并支持深链跳转 |
| 兼容性自检 | 生成设备/权限/链路/诊断建议四段文本报告，一键复制回传 |
| 首启 5 步引导 | 选择角色 → 蓝牙权限 → 配对与连接 → 通知使用权（含通知发送权限）→ 电池与后台，一条向导走完；重入时直接落在第一个未完成步骤 |
| 主页编辑 | 设置页长按拖动调整主页 5 张卡片的显示顺序（拖动中抬起、松手落位动画），顺序只存本机；消息同步应用已并入通知镜像卡片 |
| 项目地址 | 设置页顶部卡片固定展示源码与更新仓库地址（`https://github.com/MHANSERC/DualLink`），支持一键打开浏览器或复制链接，方便找回更新 |
| 链路可靠性 | 心跳判活、断线自动重连（保留原角色）、前台服务单写者发送；心跳探针只报同端同钟可测的 RTT |
| 通知监听自愈 | 「授权在但系统未绑定」时后台每 60s 巡检并自动 `requestRebind`，主页显示重试次数，连续失败 3 次给「去放行自启动」入口（v1.1-beta7） |
| 监听器「真活」判据 | 授权位 ≠ 真在收通知：用 `activeNotifications` 探针 + 最近收通知时间戳判活，区分在线 / 假在线 / 长时间无通知（v1.1-beta8） |
| 通知对账补发 | 断连期产生的镜像与消除在重连后按账本差集补齐，不重复、不误撤；任一端账本为空时按 R7 保留已显示镜像 |
| 对端绑定识别 | 绑定卡片直接显示已绑定对端的设备名，换过备用机也能认出绑的是哪台；解绑一并清除记录 |
| 日志与截图隐私 | 日志面板 / logcat 与主页状态行只显示 deviceId 前 6 位，蓝牙 MAC 只留 OUI 前三段 |

### 保活手段（熄屏不断连）

1. `connectedDevice` 前台服务（`LinkService`）持有链路
2. CompanionDeviceManager 关联（`DualLinkCompanionService`），对端在附近时进程升为 perceptible
3. 开机自启（`BootReceiver`，仅监听系统保护广播）
4. 申请忽略电池优化 + 各 ROM 安全中心逐项引导

### 协议已预留、功能未实装

`/poke`（戳一下）已在协议层定义，应用层尚未实现。

### 明确不做

文件传输（厂商互联已覆盖）、云端中转与账号体系、无障碍读剪贴板。

## 架构

```
├── app            UI（Compose）+ 链路 + 通知 + 媒体 + ROM 适配
│   ├── link/      LinkService（前台服务）、LinkSession（RFCOMM 会话）、LinkHub（帧路由）、BootReceiver
│   ├── security/  IdentityKeyStore（AndroidKeyStore 长期身份密钥，协议 V3）
│   ├── notif/     NotifListenerService（收）、NotifRenderer（发）、NotifHaptics
│   ├── media/     MediaBridge（MediaSession 控制与状态）
│   ├── rom/       RomGuide（ROM 识别与保活引导）、NearbyPermGuide（附近设备权限引导）
│   ├── diag/      CompatReport（兼容性自检）
│   ├── prefs/     Prefs（SharedPreferences 封装）
│   └── ui/        主界面、消息同步白名单页、首启权限引导页
└── core-proto     纯 Kotlin/JVM 协议层，无 Android 依赖
    └── FrameCodec / FrameHmac / HandshakeCrypto / IdentityKey / JsonFlat / NotifPayload / MediaPayload / Paths
```

### 线上帧格式（`core-proto`）

```
+--------+------+-------+-------------+--------+-------+--------+------+------+----------+
| magic  | ver  | flags | len (4B BE) | pathL  | seq   | nonce  | path | body |   hmac   |
| 2B     | 1B   | 1B    |             | 2B BE  | 4B BE | 8B BE  | UTF8 | 见下 | 32B 可选 |
+--------+------+-------+-------------+--------+-------+--------+------+------+----------+
  0xD1 0x4C  0x03   bit0=加密 bit1=带HMAC
```

- 「长度前缀 + path 路由」设计：新增功能只加新 path，帧头不变
- 读循环处理半包/粘包；帧头非法直接断开重连，不尝试恢复
- **协议 V3（C 档加固，V2 硬切不互通）**：`/hello` 明文携带 deviceId、会话 nonce、临时 ECDH 公钥 `eph`、长期身份公钥 `idPub` 与身份签名 `sig`；双方验签 + TOFU 绑定身份公钥后，以 P-256 ECDH 共享秘密和握手摘要经 HKDF-SHA256 派生 `hmacKey`（帧尾 HMAC）与 `aeadKey`（载荷加密）。此后所有业务帧 body 用 AES-256-GCM 加密（IV = `seq‖nonce`，AAD = 帧头 22B + path，密文后附 16B tag）并带 HMAC；未加密 / 未认证帧直接断链。单帧上限保持 16MB；每会话临时密钥提供前向保密

### 连接模型

一端点「监听」（RFCOMM Server），另一端从已配对设备列表点「连接」（Client）。角色固定在 `listen()/connect()` 时，重连不换边。连接后走 `/hello` 握手，之后按 path 分发到通知/媒体各处理器。

## 权限说明

| 权限 | 用途 | 授权方式 |
| --- | --- | --- |
| BLUETOOTH_SCAN / BLUETOOTH_CONNECT | 建立链路（Android 12+ 运行时权限） | 首启引导页弹窗 |
| 通知使用权（NotificationListener） | 读取本机通知用于镜像 | 系统设置手动开启 |
| POST_NOTIFICATIONS | 渲染对端镜像通知 | 运行时弹窗 |
| 前台服务（connectedDevice） | 熄屏保持链路 | 声明即用 |
| 忽略电池优化 / 自启动 | 保活 | 系统设置，App 引导跳转 |
| MODIFY_AUDIO_SETTINGS / VIBRATE | 音量调节、到达震动 | 安装时普通权限 |

Android 11+ 包可见性（`<queries>`）仅声明厂商安全中心包名与 MAIN/LAUNCHER intent，未申请 `QUERY_ALL_PACKAGES`。

## 系统要求

- 双端均为 Android 8.0+（minSdk 26），targetSdk 37
- **两端必须安装同一构建**：通信协议为 V3（V2 硬切不互通），版本不一致会握手失败并反复重连
- 当前分发为 debug 签名，安装需允许未知来源

### 已实测机型

| 机型 | ROM | 角色 |
| --- | --- | --- |
| Xiaomi 17 Max | HyperOS 3 | 主力机 |
| Redmi Note 12 Turbo（marble） | ColorOS 17 移植包 | 备用机 |

Flyme、OriginOS、HarmonyOS、MagicOS、One UI、myui（联想摩托罗拉）仅有代码分支与引导文案，待外部测试者回报（回报方式见各版本「测试说明」）。

## 构建

- JDK 17+（Android Studio 自带 JBR 即可），Gradle 9.6 + AGP 9.5.3 + Kotlin 2.2.10 + Compose BOM 2026.12.00
- 依赖仅 AndroidX / Compose 与 `:core-proto` 本地模块，无任何第三方 SDK

```bash
./gradlew assembleDebug     # Windows 下 gradlew.bat assembleDebug
./gradlew :core-proto:test  # 协议层单元测试
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 快速上手

1. 两台手机安装同一个 APK，首次启动按引导授权蓝牙（附近设备）权限
2. App 内开启「通知使用权」与「允许发送通知」
3. 按「省电设置」卡片提示完成电池优化豁免与自启动（保活关键）
4. A 机点「监听」，B 机选中 A 机点「连接」，出现「握手完成」即可
5. A 机触发一条通知，验证 B 机是否镜像；熄屏静置再测一次是保活最关键项

## 已知限制

- 链路安全现状（协议 V3）：身份准入 = 信任列表 + TOFU 身份公钥绑定（AndroidKeyStore 托管的 P-256 长期密钥）+ `/hello` 身份签名；密钥协商 = 每会话临时 P-256 ECDH + HKDF-SHA256；业务帧 = AES-256-GCM 载荷加密 + 帧尾 HMAC + seq / nonce 防重放（K-01 / K-02 / K-05 / K-06 / K-14 已收口）。残余边界：`/hello` 本身仍明文（链路旁观者可见 deviceId、身份公钥、临时公钥与签名，看不到业务内容）；首次配对仍为 TOFU（不提供扫码等带外指纹核对）；清除应用数据 / 卸载重装会丢失 Keystore 身份密钥，需在本机首页点「解除绑定」后重新配对；对端设备本身失守不在威胁模型内
- 通知监听器「假在线」（显示开启但实际不回调）已有真活判据（`activeNotifications` 探针 + 最近收通知时间戳），但「授权在、系统未绑定」在 Flyme / OriginOS 上仍要靠 ROM 放行自启动 + 后台 60s 巡检重绑兜底
- 分发包为 debug 签名，仅用于测试分发---

<a id="english"></a>

# DualLink (English)

Android-to-Android Bluetooth bridge: two Android phones establish an always-on peer-to-peer channel over Classic Bluetooth RFCOMM, focused on **notification mirroring** and **music control**. No cloud, no accounts, no local network required; the app does not declare the `INTERNET` permission.

- Current version: `1.1-RC2` (versionCode 12); see [CHANGES.md](CHANGES.md) for the iteration log
- Language / framework: Kotlin + Jetpack Compose (Material 3), no third-party SDKs
- License: GPL-3.0 (see [LICENSE](LICENSE))

## Feature status

### Implemented

| Feature | Description |
| --- | --- |
| Primary / backup roles | Chosen in-app, changeable at any time; independent of the transport listen/connect role |
| Notification mirroring | Title / text / package name / time mirrored to the peer; direction presets (primary → backup / backup → primary / bidirectional / custom) |
| Notification dismissal sync | Dismissing on one phone removes the mirror on the other |
| Message sync whitelist | Choose which apps' notifications are mirrored; off by default (behaves like older versions when off) |
| Music control | Remote play / pause / previous / next / volume, plus a peer mini player; supports "±1 step" fine tuning and peer playback status in the island (HyperOS Super Island / ColorOS Fluid Cloud via standard media notifications, no vendor-private channels) |
| Clipboard sync | Built-in module: the sender captures text via Quick Settings tile / notification button / transparent activity; the receiver writes it to the clipboard on arrival by default (no content blocking; credential filter is off by default), with cross-ROM read-back verification fallback |
| Modules page | Bottom "Modules" tab manages built-in modules (battery dashboard / low-battery alert / clipboard sync / auto-mute when near / lost-phone alarm / find phone / art skin); each can be toggled separately, settings persist per module in KV storage |
| Battery dashboard & low-battery alert | Home card shows both phones' battery level and charging state; low battery automatically alerts the peer (#17) |
| Lost-phone alarm | Alarm after a cool-down once disconnected (ring / vibrate / notification selectable); RSSI is unavailable while connected, so it falls back to disconnect detection (#20) |
| Find phone | Built-in module: one tap makes the peer ring loudly on the alarm channel + vibrate repeatedly + post a high-priority notification, audible even when silenced; unaffected by roles / notification mirroring switches; stoppable from the notification or the sender, auto-stops after at most 120 s (#18) |
| Art skin (energy) | Toggleable visual skin: glowing status dot / primary button, soft edge glow animation while charging (play/pause no longer pulse with playback); turning it off restores the original UI |
| Launcher icon background | Two launcher icons — dark background (default) and white background — switchable in Settings → Launcher icon (local preference, not synced; some launchers may need a trip back to the home screen to refresh) |
| Mirror arrival haptics | Vibrates locally when a mirrored notification arrives (some ROMs swallow channel vibration; the app provides a fallback) |
| Auto-mute when near | While the two phones are Bluetooth-connected, notifications that would be mirrored stay silent and vibration-free locally (system notification effects suppressed), leaving the peer to alert; module off by default |
| ROM detection & keep-alive guidance | Weighted scoring recognizes ColorOS / HyperOS / OriginOS / Flyme / HarmonyOS / MagicOS / One UI / myui (Lenovo Motorola) / AOSP, with per-ROM background-permission steps and deep-link navigation |
| Compatibility self-check | Generates a four-section text report (device / permissions / link / diagnostics advice) with one-tap copy for feedback |
| 5-step onboarding | Choose role → Bluetooth permissions → Pair & connect → Notification access (plus notification posting) → Battery & background, all in one wizard; re-entry lands on the first unfinished step |
| Home editing | Long-press and drag on the Settings page to reorder the 5 home cards (lift on drag, settle animation on release); order is stored locally only; message sync apps merged into the notification mirroring card |
| Project link | A fixed card at the top of Settings shows the source/update repository (`https://github.com/MHANSERC/DualLink`) with one-tap open in browser or copy link |
| Link reliability | Heartbeat liveness, auto-reconnect on disconnect (keeping the original role), foreground service single-writer sending; heartbeat probe only reports RTT measurable on the same clock |
| Notification listener self-healing | When "access granted but not bound by the system", a background check runs every 60 s and calls `requestRebind`; home shows retry count and offers "allow auto-start" after 3 consecutive failures (v1.1-beta7) |
| Listener true-liveness check | Access bit ≠ actually receiving notifications: uses an `activeNotifications` probe + last-notification timestamp to distinguish online / fake-online / long-idle (v1.1-beta8) |
| Notification reconciliation | Mirrors and dismissals created while disconnected are reconciled by ledger diff after reconnect — no duplicates, no wrongful removals; when either side's ledger is empty, R7 keeps already-shown mirrors |
| Peer binding identity | The binding card shows the bound peer's device name, so a replaced backup phone is still identifiable; unbinding clears the record too |
| Log & screenshot privacy | Log panel / logcat and home status lines show only the first 6 chars of deviceId; Bluetooth MAC keeps only the OUI prefix |

### Keep-alive measures (stay connected with screen off)

1. `connectedDevice` foreground service (`LinkService`) holds the link
2. CompanionDeviceManager association (`DualLinkCompanionService`) promotes the process to perceptible when the peer is nearby
3. Boot auto-start (`BootReceiver`, listens only to system-protected broadcasts)
4. Request battery-optimization exemption + per-ROM security-center guidance

### Reserved in protocol, not yet implemented

`/poke` is defined at the protocol layer but not yet implemented in the app.

### Explicitly out of scope

File transfer (covered by vendor interconnects), cloud relay and accounts, accessibility-based clipboard reading.

## Architecture

```
├── app            UI (Compose) + link + notifications + media + ROM adaptation
│   ├── link/      LinkService (foreground service), LinkSession (RFCOMM session), LinkHub (frame routing), BootReceiver
│   ├── security/  IdentityKeyStore (AndroidKeyStore long-term identity key, protocol V3)
│   ├── notif/     NotifListenerService (receive), NotifRenderer (send), NotifHaptics
│   ├── media/     MediaBridge (MediaSession control and state)
│   ├── rom/       RomGuide (ROM detection & keep-alive guidance), NearbyPermGuide (nearby-device permission guide)
│   ├── diag/      CompatReport (compatibility self-check)
│   ├── prefs/     Prefs (SharedPreferences wrapper)
│   └── ui/        Main UI, message-sync whitelist page, onboarding permission wizard
└── core-proto     Pure Kotlin/JVM protocol layer, no Android dependencies
    └── FrameCodec / FrameHmac / HandshakeCrypto / IdentityKey / JsonFlat / NotifPayload / MediaPayload / Paths
```

### On-wire frame format (`core-proto`)

```
+--------+------+-------+-------------+--------+-------+--------+------+------------+----------+
| magic  | ver  | flags | len (4B BE) | pathL  | seq   | nonce  | path | body       | hmac     |
| 2B     | 1B   | 1B    |             | 2B BE  | 4B BE | 8B BE  | UTF8 | see below  | 32B opt. |
+--------+------+-------+-------------+--------+-------+--------+------+------------+----------+
  0xD1 0x4C  0x03   bit0=encrypted bit1=with HMAC
```

- "Length prefix + path routing": new features only add new paths; the frame header stays unchanged
- The read loop handles partial/sticky packets; an invalid header drops the connection for reconnect instead of trying to recover
- **Protocol V3 (C-tier hardening, hard cut from V2, not interoperable)**: `/hello` carries deviceId, session nonce, ephemeral ECDH public key `eph`, long-term identity public key `idPub`, and identity signature `sig` in plaintext; after both sides verify signatures + TOFU-bind the identity key, the P-256 ECDH shared secret and handshake transcript are passed through HKDF-SHA256 to derive `hmacKey` (frame-trailer HMAC) and `aeadKey` (payload encryption). All subsequent business-frame bodies are encrypted with AES-256-GCM (IV = `seq‖nonce`, AAD = 22-byte header + path, 16-byte tag appended) and authenticated with HMAC; unencrypted / unauthenticated frames drop the link. The single-frame limit stays 16 MB; per-session ephemeral keys provide forward secrecy

### Connection model

One endpoint "listens" (RFCOMM server); the other picks a paired device and taps "Connect" (client). Roles are fixed at `listen()/connect()` and do not swap on reconnect. After connecting, `/hello` performs the handshake, then frames are dispatched by path to notification/media handlers.

## Permissions

| Permission | Purpose | How it is granted |
| --- | --- | --- |
| BLUETOOTH_SCAN / BLUETOOTH_CONNECT | Establish the link (Android 12+ runtime permissions) | Onboarding prompt |
| Notification access (NotificationListener) | Read local notifications for mirroring | Manual toggle in system settings |
| POST_NOTIFICATIONS | Render peer-mirrored notifications | Runtime prompt |
| Foreground service (connectedDevice) | Keep the link alive with screen off | Declared only |
| Ignore battery optimization / auto-start | Keep-alive | System settings, guided by the app |
| MODIFY_AUDIO_SETTINGS / VIBRATE | Volume adjustment, arrival haptics | Normal install-time permissions |

On Android 11+, package visibility (`<queries>`) only declares vendor security-center package names and MAIN/LAUNCHER intents; `QUERY_ALL_PACKAGES` is not requested.

## System requirements

- Both phones on Android 8.0+ (minSdk 26), targetSdk 37
- **Both ends must run the same build**: the protocol is V3 (hard cut from V2, not interoperable); mismatched versions fail the handshake and reconnect repeatedly
- Current distribution is debug-signed; allow unknown sources to install

### Tested devices

| Device | ROM | Role |
| --- | --- | --- |
| Xiaomi 17 Max | HyperOS 3 | Primary |
| Redmi Note 12 Turbo (marble) | ColorOS 17 port | Backup |

Flyme, OriginOS, HarmonyOS, MagicOS, One UI and myui (Lenovo Motorola) currently have code branches and guidance text only, awaiting external test feedback (see each version's test notes for how to report back).

## Build

- JDK 17+ (Android Studio's bundled JBR works), Gradle 9.6 + AGP 9.5.3 + Kotlin 2.2.10 + Compose BOM 2026.12.00
- Dependencies are AndroidX / Compose only plus the local `:core-proto` module; no third-party SDKs

```bash
./gradlew assembleDebug     # on Windows: gradlew.bat assembleDebug
./gradlew :core-proto:test  # protocol-layer unit tests
```

Output: `app/build/outputs/apk/debug/app-debug.apk`

## Quick start

1. Install the same APK on both phones; on first launch follow the onboarding to grant Bluetooth (nearby devices) permission
2. Enable "Notification access" and "Allow posting notifications" in the app
3. Complete battery-optimization exemption and auto-start as prompted on the "Power saving" card (critical for keep-alive)
4. Tap "Listen" on phone A; on phone B select phone A and tap "Connect"; wait for "Handshake complete"
5. Trigger a notification on phone A and check whether it is mirrored on phone B; then retest with the screen off — this is the most important keep-alive check

## Known limitations

- Link security status (protocol V3): admission = trust list + TOFU identity-key binding (P-256 long-term key protected by AndroidKeyStore) + `/hello` identity signature; key agreement = per-session ephemeral P-256 ECDH + HKDF-SHA256; business frames = AES-256-GCM payload encryption + frame-trailer HMAC + seq / nonce replay protection (K-01 / K-02 / K-05 / K-06 / K-14 closed). Residual boundaries: `/hello` itself is still plaintext (a link observer sees deviceId, identity public key, ephemeral public key and signature, but not business content); first pairing is still TOFU (no out-of-band fingerprint verification such as QR codes); clearing app data / reinstalling loses the Keystore identity key, requiring "Unbind" on this phone's home screen before re-pairing; a compromised peer device is outside the threat model
- The "fake online" notification listener (access shown enabled but no callbacks) now has a true-liveness check (`activeNotifications` probe + last-notification timestamp), but "access granted, not system-bound" on Flyme / OriginOS still relies on ROM auto-start allowances + a 60 s background rebind loop
- Distribution packages are debug-signed and intended for test distribution only
