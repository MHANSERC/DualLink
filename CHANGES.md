---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: f90f405aaffd28ddd81cc12480b850bc_3e1e5fecf44d11f1b65e52540072b1e8
    ReservedCode1: ff3k8HlN51nqI1XOhEZzeb3iWO6jj2ADydMT/kYUfUZzAqs05Kt4ASLYUfryIfuEaPRE/fYwkIVWrfpk5h48UMY+h4/tKLz3xx8fT2Ajpj3t9W3M2eRaArnc5hox3gs0cuzl2P4HQaYYS32zXFS+8MvUEbma7xGullAqkFWCCv52Btf0trkASX01dLY=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: f90f405aaffd28ddd81cc12480b850bc_3e1e5fecf44d11f1b65e52540072b1e8
    ReservedCode2: ff3k8HlN51nqI1XOhEZzeb3iWO6jj2ADydMT/kYUfUZzAqs05Kt4ASLYUfryIfuEaPRE/fYwkIVWrfpk5h48UMY+h4/tKLz3xx8fT2Ajpj3t9W3M2eRaArnc5hox3gs0cuzl2P4HQaYYS32zXFS+8MvUEbma7xGullAqkFWCCv52Btf0trkASX01dLY=
---

# CHANGES

本文件记录每个可分发构建的对外可见变化。历史条目禁止删除。

> 口径提示（2026-12-25，2026-12-26 补充）：下方部分 `## 未发布（...）` 的标题是写作当时状态——2026-12-25 及之前的条目随后均已覆盖到 `v1.1-RC3`；2026-12-26 的音乐控制、后台隐藏两条已随 `v1.1-RC4` 发布，README 声明一条在 tag 之后推送 `main`、不进 APK；实际发布归属对照见文末「口径勘误与发布归属」及其 2026-12-26 补充（只追加，不删改历史条目）。

## v1.1-beta1（versionCode 2）— 兼容性适配版

本版只做兼容性与可诊断性，不新增业务功能。

### ROM 识别

- `rom/RomGuide.kt` 识别算法由顺序 if-else 改为加权打分：
  - 系统串命中（`Build.DISPLAY` 含 FLYME / ORIGIN / FUNTOUCH / HYPEROS / MIUI / COLOROS / OPLUS / HARMONY / EMUI / MAGIC / SAMSUNG / ONEUI）= 3 分
  - 厂商安全中心包存在 = 2 分（`com.meizu.safe`、`com.vivo.permissionmanager`、`com.iqoo.secure`、`com.oplus.safecenter`、`com.coloros.safecenter`、`com.miui.securitycenter`、`com.huawei.systemmanager`、`com.hihonor.systemmanager`、`com.samsung.android.lool`）
  - `Build.MANUFACTURER` / `Build.BRAND` 命中厂商 = 1 分
  - 取最高分，无命中回退 AOSP；识别结果附带命中理由与总分，误判可直接从界面回报
- 新增魅族 `Rom.FLYME` 分支（旧版 Flyme 机型会被误判为 AOSP）。
- OriginOS 分支扩展为 5 步：后台高耗电、自启动、后台弹窗/关联启动、通知允许（OriginOS 默认折叠第三方通知）、最近任务锁定；深链候选增加 `PurviewTabActivity`、`WhiteListActivity`、`com.iqoo.secure` 系列。
- `AndroidManifest.xml` 增加 `<queries>`，声明 9 个厂商安全中心包：Android 11+ 包可见性限制下，不声明将无法识别 ROM、也跳不过去厂商设置页。
- 厂商设置页跳转统一走 `RomGuide.openBestSettings(ctx, guide)`，逐个尝试候选深链，全部失败才提示手动步骤（不再用 `resolveActivity` 预判，避免误判为不可跳）。

### 兼容性自检

- 新增 `diag/CompatReport.kt`：生成 `[设备]`、`[关键权限]`、`[链路]`、`[诊断建议]` 四段文本报告，字段读取全部 `runCatching` 包裹。
- 主界面新增「兼容性自检（ROM 名）」卡片：机型行、识别依据、App 版本、识别依据文本、「复制报告」、「打开后台设置」。
- 「复制报告」把整段报告写入剪贴板，外部测试者直接粘贴回传。

### 版本

- `versionCode 1 → 2`，`versionName "1.0" → "1.1-beta1"`，作为对外分发测试包标识。

### 实测记录

- `2edfbb59`（marble / PJZ110，ColorOS 17 移植包，厂商字段伪装 OnePlus）：识别为 ColorOS，3 分，证据 `com.oplus.safecenter + 厂商=oneplus`。
- `9e1d07a6`（byron / 2605EPN8EC，HyperOS）：识别为 HyperOS，3 分，证据 `com.miui.securitycenter + 厂商=xiaomi`。
- 双机链路回归：已连接、握手完成、通知监听器已连接、媒体控制就绪，无 crash buffer 记录。
- FlymeOS、OriginOS 无实机，仅有代码分支，待外部测试者回报。

### 已知限制

- 通知监听器「假在线」真活判据未做（旧待办），Flyme / OriginOS 上可能表现为监听器显示在线但收不到镜像。
- 分发包为 debug 签名，测试者需允许未知来源安装；两端必须同构建，否则出「功能无效」假故障。
*（内容由AI生成，仅供参考）*

## v1.1-beta2（versionCode 3）

仅兼容性与可诊断性，无功能变更。

- RomGuide：新增 `Rom.MAGIC_OS`（荣耀 MagicOS）独立分支，此前 MAGIC 系统串被并入 HarmonyOS。
  - 识别：系统串含 MAGIC（3 分）、`com.hihonor.systemmanager`（2 分）、`com.hihonor.android.launcher`（1 分）、厂商 honor（1 分）。
  - 引导：应用启动管理手动管理、更多电池设置休眠联网限制、耗电排行允许后台活动、通知与横幅、最近任务加锁。
  - 设置入口：荣耀启动管理、应用启动控制、受保护应用（ProtectActivity）。
- RomGuide：HarmonyOS 分支收敛为华为专属（含 `com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity`），补充通知允许步骤。
- RomGuide：One UI 引导扩充为 6 步（休眠应用排除、关闭未使用应用休眠、自适应电池、省电模式、通知、设备维护自动优化），新增 `DeviceCareActivity` 与 `com.samsung.android.sm` 入口。
- AndroidManifest：补充包可见性 `com.samsung.android.sm`、`com.hihonor.android.launcher`。
- 双机（ColorOS / HyperOS）覆盖安装验证通过，无 crash。

## v1.1-beta3（versionCode 4）

新增首启「开始界面」，专门处理 Android 12+ 的「附近的设备」权限（BLUETOOTH_SCAN / BLUETOOTH_CONNECT）。此前这两个权限只在主页「还需要授权」卡片里出现，国产 ROM 用户普遍不知道权限藏在「权限 → 附近的设备」这种二级页。

- 新增 `rom/NearbyPermGuide.kt`：按 `RomGuide.Rom` 给出各 ROM 的「附近的设备」权限设置路径文案 + 深链候选（HYPER_OS / COLOR_OS / HARMONY / MAGIC_OS / ORIGIN_OS / FLYME / ONE_UI / AOSP）；逐个 `startActivity` 尝试，不做 `resolveActivity` 预判（与 `openBestSettings` 一致，部分 ROM 组件声明了但被阉割）；全失败回落 `ACTION_APPLICATION_DETAILS_SETTINGS` 应用详情页，并返回带人工路径的中文提示。复用 `RomGuide.Rom` 与 `detect()`，`RomGuide.kt` 未改。
- 新增 `ui/StartPermissionScreen.kt`：标题与说明（明确「本应用不读取你的位置信息」）、本机识别卡（ROM label + 该 ROM 权限路径）、权限状态两行（「附近设备（蓝牙扫描）」/「蓝牙连接」，右侧「已授权 / 未授权」）、主按钮「允许查找附近的设备」（`RequestMultiplePermissions` + 复用 `requiredBtPermissions()`）、永久拒绝分支（`shouldShowRequestPermissionRationale` 全为 false 且已申请过时，提示「系统已不再弹窗，请到设置里手动开启」+「去系统设置开启」→ `NearbyPermGuide.openNearbyPermSettings`）、API < 31 文案降级（不显示申请按钮）、次要按钮「稍后设置」。用 `DisposableEffect + LifecycleEventObserver` 监听 ON_RESUME 刷新权限状态，未引入新依赖。
- `prefs/Prefs.kt`：新增 `Context.startPermissionDone`（键 `start_permission_done`，默认 false），既有键未动。
- `MainActivity.kt`：`setContent` 内、`Surface` 里增加首启分支（`startPermissionDone == false` 进开始界面，点「进入」或「稍后设置」后置 true 并进主页）；`MirrorScreen` 增加可选参数 `onOpenPermissionGuide`，主页「还需要授权」卡片新增「打开权限引导」按钮，复位首启标记重新进入引导。`MirrorScreen` 内部 `LinkService.ensureRunning` 等既有行为未改动。
- `link/LinkService.kt`：补蓝牙运行时权限守卫。撤销 BLUETOOTH_SCAN / BLUETOOTH_CONNECT 后再启动会走 `startForegroundService` → `startForeground(CONNECTED_DEVICE)`，实测抛 `SecurityException: Starting FGS with type connectedDevice requires BLUETOOTH_* permissions` 直接崩溃。现 `ensureRunning / listen / connect / disconnect` 与 `onCreate / goForeground` 均先判 `hasBtPermissions`，无权限时只打日志并 `stopSelf`，不拉起前台服务。
- 实测修正（HyperOS 2605EPN8EC / Android 17）：从外部 App 拉起 `com.miui.securitycenter` 的 `PermissionsEditorActivity` 等厂商权限编辑器，`startActivity` 不抛异常但页面会被系统立即 finish，用户看不到任何跳转。因此 `NearbyPermGuide` 的候选顺序改为「应用详情页（`ACTION_APPLICATION_DETAILS_SETTINGS`）优先，厂商深链补充」，保证点「去系统设置开启」必定落到 DualLink 的应用信息页（内含「权限管理」入口）。
- 硬规则遵守：未改 gradle/libs.versions.toml、根 build.gradle.kts、Gradle wrapper、JDK 配置；未新增第三方依赖；未改任何 `android:exported`；BootReceiver 与 RSSI 相关加固未动。
- 版本：versionCode 3→4，versionName "1.1-beta2"→"1.1-beta3"。

## v1.1-beta4（versionCode 5）

修「对端收到远端音乐暂停指令后本机不暂停」（FlymeOS 上反馈最明显）。前提已排除权限与链路：Flyme 上远程调音量正常，说明通知使用权已开、`MediaBridge.attach` 成功、RFCOMM 通道可用，因此本版只动媒体会话选择与控制执行。

### 根因

1. **候选会话过滤过严**：`pick()` 里 `filter { it.playbackState != null }` 叠加 `takeIf { score(it) > 0 }`，会把不上报 `playbackState` 的会话整条丢掉。国产 ROM / 部分播放器经常不上报或滞后上报状态，结果就是「能调音量、一按暂停却报没有活动会话」。
2. **TOGGLE 依赖不可靠的本地状态**：是否「正在响」只看 `MediaController.playbackState?.state == STATE_PLAYING`。状态漏报/滞后时会被判成「没在播」，于是 TOGGLE 走 `play()`，用户按暂停反而变成继续播放（FlymeOS 的表现）。
3. **单会话绑定 + 失败静默**：`transportControls ?: return false` 直接返回、`controller == null` 之外没有日志，第一会话不响应时既不重试也不留痕迹。
4. （实测追加）**候选列表缓存过期**：若沿用 attach 时那份缓存，对端先开过 A 播放器（暂停态）、随后才开 B 播放器（真正在响），pause 会下发给 A —— A 自报变 PAUSED、看起来「校验通过」，B 却还在响。属于假成功，必须一起修。

### 改动（`media/MediaBridge.kt`，`LinkHub.kt` 调用处未改）

- 播放态判据改为系统级组合信号：`MediaController.playbackState?.state == STATE_PLAYING` **或** `AudioManager.isMusicActive()`，任一成立即视为「正在响」。后者基于 STREAM_MUSIC 真实活跃度，不受播放器上报质量影响。`PAUSE` 仍无条件下发 `pause()`，不以任何状态判断为前提。
- `pick()` 改为 `rank()`：保留全部会话，`playbackState` 为 null/未知的给 1 分（排在后面但不丢弃），PLAYING 100 / 缓冲切歌 80 / PAUSED 50，带标题 +10，返回按分数降序的完整候选列表；`bindBest()` 取第一名绑定，同时把整份列表留作下发候选。
- `exec()` 增加降级重试与结果校验：每次下发前**实时重拉**并重排候选（缓存仅在实时读取失败时兜底），下发后 250ms 起、每 200ms 轮询一次、最长 1500ms 复核；未生效则按候选顺序切到下一个会话重试，最多试 3 个。重试只重发同一条动作（暂停场景只重试 `pause`、播放场景只重试 `play`），不会把暂停误发成播放。
- 校验判据：**暂停只认系统级** `isMusicActive()` 转为 false（会话自报 PAUSED 不算证据，否则会出现「日志说通过、耳朵里还在响」）；播放认 `isMusicActive()` 为 true 或会话自报 PLAYING。
- 补齐静默失败日志（TAG 仍为 `DualLink-Media`，中文）：`transportControls == null`、无候选会话 / `controller == null`、`appCtx` 或 `MediaSessionManager` 未就绪、实时读取被拒（`SecurityException`）、候选已试完，均带 action 名称与原因写 `Log.w`。
- 未引入 `AudioManager.dispatchMediaKeyEvent` 按键注入兜底（未经 Flyme 实测，先不加）；未改通知使用权判定与权限申请逻辑。
- 硬规则遵守：未改 gradle/libs.versions.toml、根 build.gradle.kts、Gradle wrapper、JDK 配置；未新增第三方依赖；未改任何 `android:exported`；BootReceiver、RSSI 安全加固、beta3 的 `hasBtPermissions` 守卫均未动。
- 版本：versionCode 4→5，versionName "1.1-beta3"→"1.1-beta4"。

### 实测记录（ColorOS 17 移植版 / HyperOS 双机覆盖安装）

- 构建：`gradlew.bat assembleDebug` EXIT=0，`app-debug.apk` 11952931 bytes（约 11.4 MB）。
- `2edfbb59`（ColorOS，被控端）：本机网易云播放 → 对端点暂停 → `dumpsys media_session` state 3→2、`dumpsys audio` 的 `state:started` 消失；日志 `收到 TOGGLE（musicActive=true，候选 1 个）→ 实际下发 PAUSE` / `执行 PAUSE → com.netease.cloudmusic（候选 1/1）` / `PAUSE 生效校验通过（state=2，musicActive=false，pkg=com.netease.cloudmusic）`。暂停生效。
- `9e1d07a6`（HyperOS，被控端）：先留网易云处于暂停态作干扰，再打开本地播放器（`bin.mt.plus`）真实播放 → 对端点暂停 → 实时排序把在播会话排第一，state 3→2、`state:started` 消失；日志 `收到 TOGGLE（musicActive=true，候选 2 个）→ 实际下发 PAUSE` / `执行 PAUSE → bin.mt.plus（候选 1/2）` / `PAUSE 生效校验通过（state=2，musicActive=false，pkg=bin.mt.plus）`。暂停生效，且未误暂停那条本来就暂停的会话。
- 「改前是否复现」说明：设备上现存的旧包是 1.0（versionCode 1），界面没有音乐控制区，无法作为有效对照，因此改前结论依据代码路径分析（上述根因 1~3）；另有一次中间构建留下真实对照证据：14:10:32 那版在 `9e1d07a6` 上出现「日志 `PAUSE 生效校验通过（state=2，musicActive=true）`、实际仍在出声」，正是根因 4 的假成功，本版已修复。
- FlymeOS 无实机，本版仍为纯代码分支，待外部测试者按上述日志格式回报。


## v1.1-beta5（versionCode 6）— 消息同步白名单

本版只加一个能力：**选哪些应用的通知才同步到对端**。默认关闭，升级上来的用户行为与 beta4 完全一致。

### 新增功能

- 新增「消息同步应用」页（`ui/NotifWhitelistScreen.kt`）：顶部标题 + 返回、总开关「仅同步所选应用」（显示已选数量）、搜索框（按应用名/包名实时本地过滤）、应用列表（图标 + 应用名 + 包名 + 开关，整行可点）、全选 / 清空。切换即时写入 Prefs，没有「保存」按钮。
- 列表来源：`PackageManager.queryIntentActivities(ACTION_MAIN + CATEGORY_LAUNCHER)`，按包名去重到应用级，排除本应用 `com.duallink.app`；已选应用排前面，其余按应用名排序；`LazyColumn` 可滚动。
- 主页新增「消息同步应用」卡片（`MainActivity.kt`）：显示当前状态「全部同步 / 仅同步所选 N 个」，点击进入白名单页，返回回到主页。导航用 Compose 状态变量（`remember { mutableStateOf(false) }`），未引入 Navigation 库。

### 过滤位置与语义

- 过滤点：`LinkHub.onLocalNotification()` 内、`session?.sendText(Paths.NOTIF_POST, p.toJson())` 之前（方向判断之后）。这是「一条通知从收到到发出」的唯一收口点：`NotifListenerService.onNotificationPosted` → `buildPayload(sbn)` → `LinkHub.onLocalNotification(payload)`。
- 判据：`if (ctx.notifWhitelistEnabled && p.pkg !in ctx.notifWhitelist) { log("应用 ${p.pkg} 不在消息同步白名单，跳过镜像"); return }`。
- 只影响「是否发给对端」，**本机通知栏不做任何隐藏或过滤**；`NotifRenderer.post()`、去重、方向判断、镜像字段均未改动。
- 消除帧（`onLocalNotificationRemoved` → `Paths.NOTIF_REMOVE`）**不加过滤**：对端 cancel 幂等，且没发出去过的通知对端本来就没有，加过滤反而会动到既有消除同步逻辑。
- 开关关闭时判据短路为 false，行为与 beta4 完全一致。
- 已知语义：开关打开但一个都没勾 = 一条通知都不同步。界面此时显式提示「还没有选任何应用」，避免用户误判成功能坏了。

### 存储

- `prefs/Prefs.kt` 新增两个键：`notif_whitelist_enabled`（Boolean，默认 **false**）、`notif_whitelist`（StringSet，默认空集）。读出时 `.toSet()` 复制一份，避免 SharedPreferences 返回集合不可变 / 共享引用的坑。
- 命名延续既有风格（`sp(ctx).edit().putXxx().apply()`），未新增依赖，既有键语义未改。
- 白名单是**单端意愿**，不同步对端（发不发由本机决定），因此没有 peer 同步逻辑。

### Manifest 包可见性

- `AndroidManifest.xml` 的 `<queries>` 内追加 MAIN / LAUNCHER 的 `<intent>` 声明。不声明时，targetSdk 37 下 `queryIntentActivities` 直接返回空列表（不抛错），界面会显示「读不到已安装应用列表」。
- 未新增 `QUERY_ALL_PACKAGES` 等敏感权限；未改任何 `android:exported`。

### 硬规则遵守

- 未改 gradle/libs.versions.toml、根 build.gradle.kts、Gradle wrapper、JDK 配置；未新增第三方依赖；BootReceiver、RSSI 安全加固、`hasBtPermissions` 守卫、beta4 的媒体会话重试逻辑均未动。
- 版本：versionCode 5→6，versionName "1.1-beta4"→"1.1-beta5"。

### 实测记录

- 本版**只做编译验证（assembleDebug），未做实机测试**。双机白名单过滤效果、各 ROM 下应用列表读取（包可见性差异）待用户连机验证。
- 验证时看两处即可：本机日志出现 `应用 <包名> 不在消息同步白名单，跳过镜像`；对端通知栏不再出现该应用的通知，而本机通知栏照常有。

## v1.1-beta6（versionCode 7）— 白名单可诊断性修复版

本版不改白名单语义，只修一处会把排查方向带偏的假日志，并把「一条通知为什么没发出去」的判断依据全部显式打到日志里。

### 问题现象
- 备用机开启「仅同步所选应用」并勾选 QQ 后，发送 QQ 消息，主力机没有出现镜像通知。

### 核查结论（逐行核对 beta5 实现）
- 写入路径无缺陷：`ui/NotifWhitelistScreen.kt:105-108`（总开关）、`:76-80`（单个应用 toggle）、`:170-178`（全选/清空）均直接调用 `ctx.notifWhitelistEnabled = ...` / `ctx.notifWhitelist = ...`，不存在「只改本地 remember 不写 Prefs」的路径；初始 state 来自 Prefs 同键（`:59-60`）。
- 键与类型无缺陷：`Prefs.kt` 中 `notif_whitelist_enabled`（Boolean，默认 false）/ `notif_whitelist`（StringSet，默认空集）读写同键；读出 `.toSet()` 复制，写入 `putStringSet(v.toSet())` 新副本，不存在集合被 SharedPreferences 共享引用污染。
- 存储内容即包名：列表项取 `ri.activityInfo.applicationInfo.packageName`（`:271-273`），与 `NotifListenerService.buildPayload()` 的 `pkg = sbn.packageName`（`:120`）同源，可字符串直接比较。
- 过滤点位置正确：在 `LinkHub.onLocalNotification()` 内、方向判断之后、连接判断之前；`Paths.NOTIF_POST` 全工程只有一个发送点（收帧分支是接收侧）。
- 单进程：`AndroidManifest.xml` 中 `LinkService`、`NotifListenerService` 均无 `android:process`，UI 与监听服务共用 `duallink_prefs`，不存在跨进程读写不同步。
- 结论：**beta5 的白名单代码路径本身未见缺陷**，实测失败更可能来自方向开关、连接状态、通知监听未生效或包名不符，需要日志确认，不臆造根因。

### 修复
- `link/LinkHub.kt` 发帧处的 `session?.sendText(...)` 改为显式判空：`session` 为空时记录 `会话为空，通知未发出：<应用> pkg=<包名>` 并返回，不再打「→ 发出通知」。原写法在「已 CONNECTED 但 session 尚未挂上」时会输出「已发出」的假日志，把排查方向带偏到「对端没渲染」。

### 新增诊断日志（TAG 仍为 `DualLink-Hub`）
- `收到本机通知 pkg=<包名> app=<应用名>`（Log.d）：通知监听器确实抓到了这条通知。
- `方向不允许，跳过：<应用> pkg=<包名> role=<角色> mirror=<镜像总开关> p2s=<主→副> s2p=<副→主>`：补全早退原因。
- `白名单检查 pkg=<包名> 命中=<true/false> 集合=<包名列表或(空)>`：总开关打开时无论命中与否都打印，最多列 20 个包名（`WL_LOG_MAX`），超出记总数。
- `会话为空，通知未发出：...`：连接状态与 session 不一致时的真实原因。

### 硬规则遵守
- 未改 gradle/libs.versions.toml、根 build.gradle.kts、Gradle wrapper、JDK 配置；未新增第三方依赖；未改任何 `android:exported`；BootReceiver、RSSI 安全加固、`hasBtPermissions` 守卫、beta4 媒体会话重试逻辑均未动；白名单过滤语义与 beta5 完全一致。
- 版本：versionCode 6→7，versionName "1.1-beta5"→"1.1-beta6"。

### 实测记录
- 本版仅做编译验证（assembleDebug），未实机复测。判读方式：`adb logcat -s DualLink-Hub:D` 后按「收到本机通知 → 白名单检查 → 发出通知」三段是否齐全定位断点。


## v1.1-beta7（versionCode 8）— 通知监听器绑定自愈

### 背景（备用机 2edfbb59 实测证据）

备用机（ColorOS 移植包，已 root）上通知使用权早已授予，但消息镜像一直不可用：

- 授权链三层记录全部正确：`Allowed notification listeners` 含 `com.duallink.app/com.duallink.app.notif.NotifListenerService (user: 0 isPrimary: true)`；`Approved uids for user 0: [10371]`；`All notification listeners (1) enabled for current profiles` 含该组件；`/data/system/notification_policy.xml`（ABX）内也能 strings 到该 listener 记录。
- 包与组件状态正常：`installed=true hidden=false suspended=false stopped=false enabled=0`，不在 `pm list packages -d`；service 声明与 `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` 保护权限正确；仅 user 0，无工作资料干扰。
- 进程与链路正常：App 进程存活、MainActivity 前台、`LinkService` 前台服务在跑、蓝牙心跳 `ping/pong` 正常。
- **断裂点在 AMS/NMS 的绑定完成阶段**：`ServiceRecord{cc1f048 u0 com.duallink.app/.notif.NotifListenerService c:android}` 的 `app=null`、`lastActivity == createTime`（创建后从未成功连接过一次）、`restartTime=--`，且该记录内**没有任何 ConnectionRecord**；`dumpsys notification` 的 `Live notification listeners` 里没有 DualLink（8 条全是系统自身），此后系统一直没有重试。
- 用户手动关闭再开启通知使用权时，系统确实执行了 `am_kill : [0,16665,com.duallink.app,200,NotificationService--PermissionHelper]`，但终止进程后本应发生的重新绑定没有完成。
- 对照：主力机 9e1d07a6 同 APK、同组件声明，`Live notification listeners (13)` 含该组件，`INotificationListener$Stub$Proxy@...` 实例存在 —— 说明不是 App 声明层面的问题。

### 根因判断

旧实现在 `instance == null` 时直接 `return false`，而备用机上绑定从未完成、实例永远是 null，于是自愈逻辑恰好把最需要自愈的场景挡在门外，形成「永远不自愈」。同时旧实现用反射取 `requestRebind`，在 API 37 上属不可靠路径。

### 改动

1. `notif/NotifListenerService.kt`
   - 删除反射版 `forceRebind()`，新增 `requestRebind(ctx: Context, reason: String): Boolean`：走 API 24+ 公开静态方法 `NotificationListenerService.requestRebind(ComponentName(...))`，无需反射、**不依赖实例是否存在**。
   - 节流：`REBIND_MIN_INTERVAL_MS = 30_000L` + `lastRebindAtMs`，同一进程最多每 30s 触发一次，被跳过时打 `重绑节流中，跳过本次触发（<reason>，距上次 Ns）`。
   - 日志：每次真正触发打 `尝试重新绑定通知监听器（<reason>）`；调用后 1.5s 回调检查实例，打 `重新绑定结果：已连接` / `重新绑定结果：仍未连接`；异常打 `重新绑定请求异常：<类型>: <消息>`。
   - `onListenerDisconnected` 的 3s 后重绑改调 `requestRebind(this, "onListenerDisconnected")`，不再走实例判空路径。
2. `link/LinkHub.kt`
   - `repairListener()` 改为 `repairListener(ctx: Context)`，转调 `NotifListenerService.requestRebind(ctx, "manual")`，按返回值提示「已请求重绑」或「被节流或失败」。
3. `MainActivity.kt`
   - 新增 `override fun onResume()`：`Prefs.isNotificationAccessGranted(this) && !NotifListenerService.hasInstance()` 时自动触发一次 `requestRebind(this, "onResume")`。靠内部 30s 节流避免频繁前后台切换刷爆；不满足条件不触发，无死循环。
   - `MirrorScreen` 新增状态：`listenerAlive`（每 1.2s 轮询 `hasInstance()` 刷新，**判定只看实例是否为 null，不用权限查询代替**）、`rebindMsg`、`rebindSeq`。
   - 「通知镜像」卡片、同步方向上方新增状态块：仅当 `notifAccess && !listenerAlive` 时显示 `通知监听未生效，消息无法镜像`，右侧 `重新绑定` 按钮点击后即时触发重绑；2.2s 后仍无实例则显示 `仍未连上，请在系统设置中关闭再开启通知使用权，或允许自启动`，成功则显示 `已重新绑定，监听器在线`。
4. 版本：`versionCode 7 → 8`，`versionName "1.1-beta6" → "1.1-beta7"`。

### 美术改造（Material 3 Expressive，并入本版本）

设计参考：Google《Google in the AI Era》的 energy 视觉语言，克制版 —— 灰阶中性表面，能量只点亮链路状态与两个主按钮。本次只改美术，不改任何业务逻辑。

1. 依赖与构建
   - `gradle/libs.versions.toml`：`composeBom` `2026.02.01` → `2026.12.00`（material3 1.4.0 → 1.5.0，Compose 1.10.4 → 1.13.1）；新增 `androidx-compose-material-icons-core`（不写版本，BOM 给出 1.7.8）。
   - `app/build.gradle.kts`：新增 `implementation(libs.androidx.compose.material.icons.core)`；`compileSdk` `release(37)` → `release(37) { minorApiLevel = 1 }`（Compose 1.13.1 的 AAR 元数据要求 compileSdk ≥ 37.1，`targetSdk` 未动）。
2. 主题
   - `ui/theme/Theme.kt`：改挂 `MaterialExpressiveTheme` + `MotionScheme.expressive()`，动态取色分支与函数签名不变；显式传 `colorScheme`（不传会落到 `expressiveLightColorScheme()`，深色模式会丢）。
   - `ui/theme/Color.kt`：追加 hue-shift 静态兜底（主色电光青、辅色暖粉，surface / error 族沿用库默认），旧 `Purple*` 常量保留未删。
   - 新增 `res/values-night/themes.xml`：修深色模式冷启动白闪（未改 manifest 与 `values/themes.xml`）。
3. 按钮
   - 新增 `ui/components/Buttons.kt`：`ConnectionActionRow`（监听 / 连接 / 断开）、`SegmentedChoiceRow`（单选分段）、`MediaTransportRow`（相连胶囊组）。
   - 「本机角色」「通知方向」「媒体方向」三处 `FilterChip` → 单选分段按钮；「连接」「播放/暂停」为 primary → tertiary 渐变主按钮（全屏仅此两处）；「断开」改 error 描边；媒体三键改相连胶囊组；白名单「返回」改图标按钮；开始页「稍后设置」降为 `TextButton`；去掉按钮上硬编码的 `fontSize`。
4. 图标
   - material-icons-core 只有 46 个图标，缺的自绘 8 个 24dp vector（`ic_bluetooth` / `ic_link` / `ic_link_off` / `ic_pause` / `ic_skip_previous` / `ic_skip_next` / `ic_content_copy` / `ic_volume_down`），替换原 emoji 字符。
5. 链路状态
   - 新增 `ui/components/LinkStatus.kt`：顶部标题行与连接卡各一个状态胶囊 —— 未连接灰点、监听 / 重连呼吸脉动、连接中 `LoadingIndicator`、已连接亮一次后静止、出错红点；只用 M3 角色色，不写死色值。
6. 动效
   - 屏幕切换淡入淡出；权限卡满足后收起；两处「③ 单方向开关」展开 / 收起；播放 ↔ 暂停图标文案快切。规格统一取 `MaterialTheme.motionScheme` 的 spatial / effects spec。
7. `@Preview`
   - 连接三键、分段选择、媒体传输、状态胶囊、开关行、权限状态行各补浅色 / 深色预览；三个整屏未加（直接依赖 Context、权限启动器与 1.2s 轮询，加了会崩）。

### 美术改造的验证

编译 `assembleDebug` EXIT=0；**未装机验证** —— 自绘图标造型、渐变主按钮观感、脉动只在监听 / 重连时出现这三点待实机确认。

### 硬规则遵守

监听器自愈部分未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、settings/wrapper/Gradle/JDK 配置，未新增依赖；同版本并入的美术改造改动了 catalog（`composeBom`）、新增 `material-icons-core` 依赖并把 `compileSdk` 提到 37.1（详见上方「美术改造」小节），根 `build.gradle.kts`、settings/wrapper/Gradle/JDK 仍未改；未改任何 `android:exported`；未动 BootReceiver、RSSI、`hasBtPermissions` 守卫、beta4 媒体逻辑；白名单过滤语义与 beta5/beta6 完全一致（`LinkHub.onLocalNotification` 判断行原样保留）。

### 已知局限

- 若该 ROM 在 AMS 层直接拒绝来自 system 的 `bindService`（大型定制机型的后台启动管控），`requestRebind` 只能让系统重新发起一次绑定请求，**App 侧无法突破**。届时需要用户在系统设置里为 DualLink 放开自启动/后台运行，或关闭再开启通知使用权，或重启整机后再观察。
- 自愈只解决「系统不重试」这一层，不修 ROM 缺陷本身；如果每次进程被杀后系统仍不重绑，则每次冷启动后需要一次 `onResume` 触发（已自动完成）。

### 验证记录

编译 `assembleDebug` EXIT=0 后覆盖安装到备用机 2edfbb59（versionCode=8 / 1.1-beta7），实测：

| 观测项 | beta6（改前） | beta7（改后，force-stop 冷启动 + onResume 自愈） |
|---|---|---|
| `ServiceRecord.app` | `null` | `ProcessRecord{fa40f0 22295:com.duallink.app/u0a371}` |
| `lastActivity` vs `createTime` | 完全相同（-18m39s287ms），从未建连 | `-21s186ms` vs `-28s424ms`，晚约 7s，即建连成功 |
| `restartTime` | `--` | `-21s186ms` |
| `Live notification listeners` | 8 条，无 DualLink | 9 条，含 `com.duallink.app/...NotifListenerService (user 0): INotificationListener$Stub$Proxy@348ef79` |
| App 内状态 | 假在线，`instance=null` | `✅ 通知监听器已连接`、`🎵 媒体控制已就绪`、首页显示「监听器在线」 |

关键日志（`TAG=DualLink-Hub`）：

```
12-10 22:30:18.399 I DualLink-Hub: ✅ 通知监听器已连接
12-10 22:30:19.682 I DualLink-Hub: 重新绑定结果：已连接
```

另在更早一轮 force-stop 复现中抓到系统侧拦截记录与前次误报：

```
12-10 22:28:33.725 I OplusAppStartupManager: prevent start com.duallink.app, cmp {com.duallink.app/com.duallink.app.notif.NotifListenerService} by android callingUid 1000, Type bsfn, scenePriority 0
12-10 22:28:36.354 I DualLink-Hub: 尝试重新绑定通知监听器（onResume）
12-10 22:28:37.857 I DualLink-Hub: 重新绑定结果：仍未连接
```

由此确认两点：① 该 ROM 的 `OplusAppStartupManager` 会拦截来自 system(uid 1000) 的后台服务绑定（Type bsfn），这是「系统一直不重试」的真凶；② 系统完成 bind 存在明显延迟（该轮实际在 onResume 触发约 10s 后才绑上），只判 1.5s 会误报失败，故结果检查改为 1.5s / 3.5s / 6s / 10s 连续补检，UI 也改为「等待系统响应…」后再判定。

已连接状态下再次退到后台并回到前台，未产生任何重绑日志（`!hasInstance()` 不成立），确认不会无谓重绑、不会死循环；首页「通知监听未生效，消息无法镜像」状态行也不出现。

结论：**备用机绑定已恢复**，自愈能力生效；但能否长期稳定取决于该 ROM 的启动管控（见已知局限）。


## v1.1-beta8（待发布）— 底部导航栏与日志独立页

> 本次未升 versionCode / versionName（仍为 8 / "1.1-beta7"），构建标识待发布时统一升级。

### 背景

`D:\安卓互联\网络安全风险与加固记录.md` 第 137 行 R5：通知标题/正文已不落 logcat，但 `LinkHub.log()` 会把对端 deviceId 片段推进 UI 日志面板，主页常驻显示时，任何系统截屏外发都会带出设备标识。本轮不做日志内容脱敏，改为 UI 结构隔离：日志移出主页，进入独立页，只有主动进入才显示。

### 改动

1. `MainActivity.kt` / `MirrorScreen`：新增 `var tab by remember { mutableStateOf(0) }`（0=主页，1=日志）；外层 `Column(Modifier.fillMaxSize())`，主页内容 `Modifier.weight(1f).verticalScroll(...)`，底部 `NavigationBar` + 两个 `NavigationBarItem`（`Icons.Filled.Home` / `Icons.Filled.List`）。
2. 主页末尾常驻日志面板（标题「日志」+「修复监听」「清空」+ 220.dp `Box` + `LazyColumn`）整体抽出为 `LogPane(logs, listState, onRepair, onClear, modifier)`，只在 `tab == 1` 时渲染，标题改为「运行日志」。
3. `LogPane` 的 `Column` 接收外部 `modifier` 并在调用处传 `Modifier.weight(1f)`：内层 `fillMaxSize()` 若无 weight 会吃掉整屏高度，把底部 `NavigationBar` 挤出屏幕，导致切到日志页后无法切回（本轮已实测复现并修复）。
4. 「修复监听」仍为 `LinkHub.repairListener(ctx)`；「清空」仍为 `logs.clear()` + `LinkHub.clearLog()`；日志缓冲条数上限（300）与 `LinkHub.uiLog` 注册/注销逻辑未改。
5. 新增 imports：`LazyListState`、`Icons.Filled.Home`、`NavigationBar`、`NavigationBarItem`。
6. `LogPane` 顶部在条数提示下方新增一行常显提示「截屏注意隐私：本页含对端设备标识，外发前请先遮挡」（`labelSmall` + `FontWeight.Medium`，`onSurface` 色）。仅加提示文案，未对日志内容做任何脱敏或过滤。

### 验证记录

install -r 覆盖安装至 `2edfbb59`、`9e1d07a6`，双端同 APK（`app-debug.apk`，13,961,950 字节）。

| 观测项 | 结果 |
|---|---|
| 首页 / 日志 Tab 均显示 | 双端均有「主页」「日志」两项，无截断 |
| 主页日志残留 | 无，主页内容完整，无灰色日志框 |
| 日志页填充高度 | 填满至底栏上方，无大片空白、无内容被遮挡 |
| 主页 → 日志 → 主页 往返 | 双端均成功，底栏始终可见 |
| 日志实时性 | 日志页持续追加新条目（如「← 对端已划掉 Android 系统」） |
| 链路状态 | 双端「已连接」，监听器在线，心跳 55ms / 59ms，对端 ID 互相匹配（PRIMARY / SECONDARY） |
| 日志页隐私提示 | 双端日志页均显示「截屏注意隐私：本页含对端设备标识，外发前请先遮挡」，位于条数提示下方、日志框上方，底栏未被挤出 |
| crash buffer | 无 `com.duallink.app` 记录（仅有第三方应用历史崩溃） |

### 硬规则遵守

未改 `libs.versions.toml`、`build.gradle.kts`、Gradle wrapper / JDK 配置、`android:exported`、`BootReceiver`、RSSI、`hasBtPermissions` 守卫与 beta4 媒体逻辑；本轮仅 `app/src/main/java/com/duallink/app/MainActivity.kt` 一个文件。

### 已知局限

- 本轮只做页面隔离，未做 deviceId 脱敏：日志页内的对端 ID 仍是明文，进入日志页后截屏仍会带出。
- deviceId 脱敏（R5 原始建议）仍未实施，留待下一项。


### 追加改动：R3 备份规则收紧（方案 B）

`D:\安卓互联\网络安全风险与加固记录.md` R3 / 待办清单阶段二第 5 项，选型为方案 B：只排除 `sharedpref` 域，保留整体备份机制与 device-transfer 迁移能力。

1. `app/src/main/res/xml/backup_rules.xml`：`<full-backup-content>` 内新增 `<exclude domain="sharedpref" path="."/>`（API 30 及以下生效）。原文件仅有模板注释，无任何生效规则。
2. `app/src/main/res/xml/data_extraction_rules.xml`：`<cloud-backup>` 内新增 `<exclude domain="sharedpref" path="."/>`（API 31 及以上生效）；`<device-transfer>` 未写 exclude，换机迁移仍会带走配置。
3. `AndroidManifest.xml` 未改：`allowBackup` 仍为 `true`，`fullBackupContent` / `dataExtractionRules` 引用不变。

为何只排 `sharedpref` 即可覆盖：全工程持久化只有 `Prefs.kt` 的 `duallink_prefs`（`peer_mac`、`peer_device_id`、`role`、`p2s`/`s2p`、`mirror_preset`、`direction_overridden`、`auto_connect`、`notif_whitelist*`、`notif_haptic`、`media_*`、`start_permission_done`、`channel_rev`），未使用 `filesDir` / `openFileOutput` / SQLite / Room，排除该域后云端备份集不含任何敏感键。

验证记录：

| 观测项 | 结果 |
|---|---|
| `assembleDebug` | BUILD SUCCESSFUL |
| APK 内 `res/xml/backup_rules.xml` | 含 `full-backup-content` + `sharedpref` + `exclude`，不含 `device-transfer` |
| APK 内 `res/xml/data_extraction_rules.xml` | 含 `cloud-backup` + `sharedpref` + `exclude`，不含 `device-transfer` |
| 双端 `install -r` | `2edfbb59`、`9e1d07a6` 均 Success，同一 APK |
| 双端启动与前台 | 进程存活，`MainActivity` 均为当前焦点窗口 |
| 升级后数据保留 | 双端 `shared_prefs/duallink_prefs.xml` 仍在，键集合完整（含 `peer_mac`、`peer_device_id`） |
| 运行时备份验证 | 机型 `bmgr enabled` 返回 Backup Manager disabled，`bmgr backupnow` 报 `Backup is not allowed`，本机无法跑通云备份流程，规则按静态校验结论为准 |

硬规则遵守：未改 `libs.versions.toml`、`build.gradle.kts`、Gradle wrapper / JDK 配置、版本号、`android:exported`、`BootReceiver`、RSSI 与既有业务逻辑；本轮仅两个 xml 资源文件。

已知局限：排除粒度是整域（`path="."`），后续若新增需云备份的非敏感 prefs，需改为按文件名细化；`device-transfer` 仍会带走对端标识，属有意保留的迁移体验。


### 追加改动：L-01 移除 RSSI 测试探针源码（方案 A）

待办清单阶段二第 6 项。M0 #12 的 RSSI 自检探针在 `59ef756` 已解除 Manifest 注册，源码 `m0/RssiProbe.kt`、`m0/RssiProbeReceiver.kt` 仍留在仓库，本轮按方案 A 删除。

1. 删除 `app/src/main/java/com/duallink/app/m0/RssiProbe.kt`（起 `startDiscovery()` 扫描 12 秒、逐台打印 MAC + RSSI + verdict，输出 PASS/FAIL）。
2. 删除 `app/src/main/java/com/duallink/app/m0/RssiProbeReceiver.kt`（`am broadcast` 触发口）。
3. `AndroidManifest.xml` 注释段改写：由「代码保留、复测时临时加回该行」改为「两个文件已删除、不再保留复测入口、将来复测须走临时分支」。

理由：M0 已结项、#12 结论已归档，保留一段可一键复原的对外可触发扫描代码只增加被误用或复制的风险；全仓无其他代码引用这两个文件，删除不影响任何运行逻辑。

验证记录：

| 观测项 | 结果 |
|---|---|
| `assembleDebug` | BUILD SUCCESSFUL |
| APK dex 符号 | 14 个 dex 均无 `RssiProbe` |
| APK Manifest | 无 `RssiProbeReceiver` 条目 |
| 双端 `install -r` | `2edfbb59`、`9e1d07a6` 均 Success |
| `pm dump` 组件表 | 双端均不含 `RssiProbe` |
| 显式广播 | `am broadcast -n com.duallink.app/.m0.RssiProbeReceiver` 返回 `result=0`（无接收者），`logcat -s DualLink-RSSI` 无输出 |
| 应用运行 | 双端启动正常，`MainActivity` 前台，进程存活 |

硬规则遵守：未改 `libs.versions.toml`、`build.gradle.kts`、Gradle wrapper / JDK 配置、版本号、`android:exported`、`BootReceiver`、RSSI 之外的任何业务逻辑；本轮仅删除 2 个 m0 测试文件 + Manifest 注释文字。

APK：`app-debug.apk`，13,961,950 字节，SHA256 `59E037F168AF4B748F7F346AEC6F6BD7C4DAAEBBE07A5A4E4E0D31CCD88B96C2`。


### 追加改动：移除 CDM 关联板块（方案 B）

CDM（CompanionDeviceManager）关联路线原本作为保活①：对端在附近时由系统绑定 `CompanionDeviceService`，进程变 perceptible。实测结论是这条路在 Android 17 上不成立——`onDeviceAppeared` 从不触发，系统不会因为 CDM 关联去绑定该服务，保活收益为零；剩下的唯一用途只是「记录对端设备」，而这项职责已由 K-01/K-02 的信任列表（`trusted_peer_ids`）承担。既然没有依赖、没有收益、也没有替代价值，按方案 B 整体删除，不做「只清界面、保留服务便于回退」的折中。

1. `app/src/main/java/com/duallink/app/MainActivity.kt`：删除 `cdmSummary` 状态与 1.2s 轮询里的 `cdmSummaryOf(ctx)` 赋值；删除 `cdmLauncher`（`StartIntentSenderForResult`）；删除首页保活卡内的「CDM 关联：…」「实测结论：…」两行文案与「关联对端设备（CDM，可选）」按钮（含 `CompanionDeviceManager.associate()` 回调流程与三处实测教训注释）；删除顶层 `cdmSummaryOf()`；清理随之失效的 4 个 import：`android.companion.AssociationRequest`、`android.companion.CompanionDeviceManager`、`android.content.IntentSender`、`androidx.activity.result.IntentSenderRequest`。
2. 删除 `app/src/main/java/com/duallink/app/link/DualLinkCompanionService.kt`（仅实现 `onDeviceAppeared` / `onDeviceDisappeared` 打日志）。
3. `AndroidManifest.xml`：删除 `.link.DualLinkCompanionService` service 声明（含 `android.permission.BIND_COMPANION_DEVICE_SERVICE` 与 `android.companion.CompanionDeviceService` intent-filter）；删除 3 条 install-time 权限 `REQUEST_COMPANION_RUN_IN_BACKGROUND`、`REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND`、`REQUEST_COMPANION_USE_DATA_IN_BACKGROUND`；删除 `<uses-feature android:name="android.software.companion_device_setup">`。原两处注释段改写为一段「CDM 路线已彻底移除」说明，保留可追溯性，不再保留复测入口。

未动的部分（与本板块无关，属于真实保活与连接能力）：保活卡 `① 前台服务 / ② 电池优化 / ③ 自启动·省电策略`、「自动重连：开/关｜上次对端」整行、`LinkService` 前台服务、`BootReceiver`、`NotifListenerService`、RFCOMM 链路、信任列表准入与解绑流程。对端信任与绑定存于 `Prefs.trusted_peer_ids` / `peer_device_id` / `peer_mac`，与 CDM 无任何数据依赖。

验证记录：

| 观测项 | 结果 |
|---|---|
| `assembleDebug` | BUILD SUCCESSFUL（38 tasks，无 error） |
| 全仓活引用检索 | `CompanionDeviceManager` / `CompanionDeviceService` / `AssociationRequest` / `cdmSummary` / `cdmLauncher` / `REQUEST_COMPANION` / `companion_device_setup` / `DualLinkCompanionService` 仅剩 Manifest 内说明注释 |
| APK 内 Manifest | 无任何 `companion` 相关声明（aapt2 dump xmltree 无命中） |
| APK dex 符号 | 无 `DualLinkCompanionService` 类；`classes13.dex` 内 `Landroid/companion/CompanionDeviceService;` 与 `BluetoothSocketException`、`CompanionException` 并列出现的平台类型索引，非本项目定义 |
| 保留项核对 | `MainActivity.kt` 保活卡 ①②③ 与「自动重连｜上次对端」仍在位 |
| 双端装机复测 | 未做，留待本批（K-01/K-02 + 本轮修复 + CDM 移除）一起覆盖安装验证 |

硬规则遵守：未改 `libs.versions.toml`、根 `build.gradle.kts`、Gradle wrapper / JDK 配置、版本号（仍 8 / `1.1-beta7`）、`android:exported` 既有值、`BootReceiver`、通知监听器与既有业务逻辑；本轮仅 1 个 Kotlin 文件增删改、1 个 xml 声明清理、1 个 Kotlin 文件删除。

APK：`app-debug.apk`，13,961,950 字节，SHA256 `10037564A68686F4D4915CEA9B95416221666B6E419B8008A3F51B087BC797BE`。

---

## 追加改动：主页底部文案调整

| 改动项 | 内容 |
|---|---|
| 操作提示上移 | 「A 机点「监听」→ B 机选中 A 点「连接」→ 触发一条微信通知看对端」从主页滚动内容末尾移入「连接」卡内（按钮下方） |
| 底部新文案 | 主页最底部改为两行居中 labelSmall：`云飞：「其实人是可以带两台手机的」` / `你的第二部手机，何必是苹果` |
| 代码范围 | 仅 `app/src/main/java/com/duallink/app/MainActivity.kt`：新增 `TextAlign` import，2 处 Text 改动 |
| 验证 | `assembleDebug` BUILD SUCCESSFUL；双机 2edfbb59 / 9e1d07a6 覆盖安装成功；force-stop 重启后截图确认底部两行文案居中显示 |
| 硬规则 | 未改构建配置、版本号（仍 1.1-beta7）、Gradle wrapper / JDK |


---

## 追加改动：K-03 / K-04 语义级加固（方案 B，拆开「方向同步」与「本机授权」）

| 改动项 | 内容 |
|---|---|
| 通知方向闸门（K-03） | `LinkHub.kt` NOTIF_DIR：本机 `mirrorEnabled == false` 时整帧不采纳，记「镜像已关闭，忽略对端方向同步（K-03）」后返回 |
| 角色不再被翻转（K-03） | 对端 `role` 只写入 `peerRole` 供界面显示；若与本机角色相同，记「对端声称与本体同为主力机——本机角色保持主力机，不按对端帧改写（K-03）」，不改本机 `ctx.role` |
| 音乐方向闸门（K-04） | `LinkHub.kt` MEDIA_DIR：本机 `mediaEnabled == false` 时不采纳方向（对端开关状态照记供提示），记「音乐控制已关闭，忽略对端方向同步（K-04）」 |
| 来源标记 | `Prefs.kt` 新增 `direction_source` / `media_direction_source`，取值 `local` / `peer`；推送出口写 `local`，同步采纳分支写 `peer`。死字段 `directionOverridden` / `mediaDirectionOverridden`（全工程只写不读）不再写入 |
| 界面标注 | `MainActivity.kt` 通知镜像与音乐控制方向选择器下方，来源为 `peer` 时显示「当前方向由对端设备同步而来；在本机改动会覆盖对端的设置」；1200ms 轮询刷新来源状态 |
| 信任边界注释 | `model/Config.kt` `peerMayControlMe` KDoc 写明三个入参必须是本机意愿，角色不由 `/notif/dir` 静默翻转、enabled 不由对端代开 |
| 代码范围 | 4 个 Kotlin 文件：`MainActivity.kt`、`link/LinkHub.kt`、`model/Config.kt`、`prefs/Prefs.kt`（133 insertions / 42 deletions），未改帧格式，与旧版本互通 |
| 编译与测试 | `:app:compileDebugKotlin`、`:app:assembleDebug`、`:app:testDebugUnitTest` 均 BUILD SUCCESSFUL |

双机复测（2026-12-11，`2edfbb59` ↔ `9e1d07a6`，APK 构建于 2026/12/11 18:55:55）：

| 验收项 | 结果 |
|---|---|
| A 关镜像后 B 改方向，A 方向不变 | 通过：A `p2s/s2p` 未变，日志「镜像已关闭，忽略对端方向同步（K-03）」 |
| A 开镜像后 B 改方向，A 跟随并标来源 | 通过：A 采纳、`direction_source=peer`，日志「已采纳对端同步方向（来源=对端）」，卡片出现「由对端同步而来」提示 |
| A 关音乐控制后 B 发方向帧，A 方向不变 | 通过：A 保持原方向，日志「音乐控制已关闭，忽略对端方向同步（K-04）」；B 侧显示「对端音乐控制开关是「关」」警告 |
| 对端帧声称同角色，本机角色不被改写 | 通过：双向验证，保持原角色并记「不按对端帧改写（K-03）」 |
| 反向正向路径 | 通过：A 重开音乐控制后推方向，B 采纳并标 `peer`；B 反向改音乐方向，A 采纳并渲染来源提示 |

复测后两端已复原基线（A=备用机 / B=主力机，通知方向备用→主力，镜像与音乐控制均开、音乐双向）。

硬规则遵守：未改 `libs.versions.toml`、根 `build.gradle.kts`、Gradle wrapper / JDK 配置、版本号（仍 8 / `1.1-beta7`）、`android:exported` 既有值；未删除既有逻辑与 workaround；一次只动语义闸门这一件事。

APK：`app-debug.apk`，13,961,950 字节，SHA256 `2655E2CB90B7B8F52D666985802DA01EEE60CB945D9CB380A93CB0C6E28405D8`。

---

## 追加改动：K-05 V2 帧级加固（seq / nonce / HMAC、PONG 直写、NTP 四时间戳探针）— beta8 定版

> **双端必须同时升级。** V2 帧头与 V1 互斥（收到 `version != 2` 立即关会话重连），本版不保留兼容窗口：一端装 beta8、另一端仍是 beta7 时握手必然失败（表现为连上即断、日志「协议版本不匹配」）。两台机器必须换成同一个 `app-debug.apk`。

### 背景

K-05（`D:\安卓互联\网络安全风险与加固记录.md`）指出：RFCOMM 链路目前只靠配对层保护，帧本身无完整性校验，任何能在 socket 上写入字节的一方（含 root / 同 MAC 欺骗 / 中间人）都能构造 `/notif`、`/media/dir` 等控制帧。本轮把「帧级完整性」落到协议层，并顺带清掉两个遗留项：PONG 走写队列导致的心跳 RTT 虚高，以及 RTT 无法拆出单向延迟。

### 改动

**1. `core-proto/.../proto/FrameCodec.kt`：帧格式 V1 → V2（硬切）**

```
+--------+-----+-------+------------+--------+--------+--------+------+------+-------+
| magic  | ver | flags | len (4B BE)| pathL  |  seq   | nonce  | path | body | hmac  |
| 2B     | 1B  |  1B   |            | 2B BE  | 4B BE  | 8B BE  | UTF8 | N B  | 32B?  |
+--------+-----+-------+------------+--------+--------+--------+------+------+-------+
 0xD1 0x4C  0x02   bit0=加密 bit1=带HMAC；len = pathLen + path 字节 + body 字节 +（带 HMAC 时 32）
```

| 项 | 内容 |
|---|---|
| 头长 | `V1_HEADER_SIZE = 10` → `HEADER_SIZE = 22`（新增 seq 4B、nonce 8B） |
| 版本硬切 | `VERSION = 2`；读到 `version != 2` 抛 `ProtocolException("协议版本不匹配…V1/V2 互斥，双端需同时升级")`，不做降级、不做兼容窗口 |
| 半包 / 粘包 | 仍全部走 `readFully` 读满：先读 10 字节识别 magic/version/len/pathL，再读 12 字节扩展（seq + nonce），最后读 payload；一次 `read()` 拿到半个头不会解析错位 |
| 边界校验 | `MAX_LEN 16 MiB`、`MIN_LEN 2`、`MAX_PATH 256`；`pathLen > len`、`payloadLen < pathLen` 一律判失步 |
| 调用兼容 | `encode()` 新增 `seq` / `nonce` / `hmacKey` 全部带默认值，旧调用 `FrameCodec.encode(path, body)` 原样编译；`Frame` 新增字段同样置尾带默认值 |

**2. `core-proto/.../proto/FrameGuard.kt`（新增 137 行）**

| 组件 | 职责 |
|---|---|
| `FrameHmac` | HMAC-SHA256，覆盖 `header[0..21] || path || body`（`hmac` 自身不参与，避免自指）；比较用 `MessageDigest.isEqual`（常量时间，挡时序侧信道）；`deriveKey(a, b)` = `SHA-256("DualLink/HMAC/v1" ‖ min ‖ max)`，min/max 按 deviceId 字典序取，保证双端算出一致结果且不落盘、不上线 |
| `FrameSequence` | 发送侧：`seq` 从 1 单调递增、溢出回绕到 1（绝不发 0/负数）；`nonce` 取 `SecureRandom.nextLong()` |
| `ReplayGuard` | 接收侧双条件：`seq` 必须严格大于已接受最大值、`nonce` 不得在窗口内重复；nonce 表按 5 分钟窗口 + 8192 条容量双裁剪，长会话内存不无界增长 |

**3. `app/.../link/LinkSession.kt`（+256 行）：会话密钥与加密通道**

| 项 | 内容 |
|---|---|
| 密钥协商 | `/hello` 是协商帧，必须明文发；其余路径在 `hmacKey` 未就绪时**直接丢弃**（宁可不发，也不发明文） |
| 建链 | `establishCrypto(peerDeviceId)` 用双方 deviceId 派生密钥；任一侧 deviceId 为空即 `dropPeer()` 断链，不做「空密钥继续跑」的静默半残 |
| 收帧 | `FrameCodec.read(input, hmacKey)`；`ReplayGuard.accept(seq, nonce)` 不通过即丢帧 |
| 日志脱敏 | `maskId()` 只露 deviceId 前 6 位（K-12） |
| 接线 | `LinkHub.kt` / `LinkService.kt` 各 +4 / +2 行接入 `establishCrypto`，`send()` 对外签名不变 |

**4. PONG 直写快路径**

`replyPong()` 在 reader 线程直接写 socket（`out.write` + `flush`），省掉队列与两次线程调度。两个前提缺一不可，任一不满足即回退写队列：

1. `writeQueue.isEmpty && !frameInFlight` —— `seq` 随帧单调递增，队列有积压时插队直写会让「大 seq 先落、小 seq 后落」，对端 `ReplayGuard` 会把后续帧全部当回退丢弃；
2. 持 `pipeLock` —— socket 是单写者通道，必须与 `writerLoop` 互斥。

配套：出队置「在途」标记在锁内完成；写失败退出时清在途标记（否则 `replyPong` 会永久走队列回退分支）；直写抛错即 `closeSocketQuietly()`（已写入 socket 的字节无法回滚，链路按污染处理）。

**5. NTP 四时间戳 RTT 探针（仅诊断）**

| 项 | 内容 |
|---|---|
| 魔数 | `PROBE_MAGIC = "D1"`，避免与旧版空 body 混淆 |
| 帧体 | ping `D1|T1|0|0`；pong `D1|T1|T2|T3`（`elapsedRealtimeNanos`，单调时钟，不受墙钟跳变影响） |
| 解算 | `RTT = T4-T1`；`delay = (T4-T1)-(T3-T2)`；`offset = ((T2-T1)+(T3-T4))/2`；上行 `= (T2-T1)-offset`、下行 `= (T4-T3)+offset` |
| 兼容 | 对端未升级时 ping 体解析失败（`parseProbeT1` 返回 -1）→ pong 回空 body，探针自动退化为普通心跳；不参与任何业务判定 |
| 口径更新 | **本段「解算」行的 `offset` / 上行 / 下行公式已作废**（阶段三 #37，2026-12-12 收敛）：两端取的都是各自开机后的 `elapsedRealtimeNanos`，基准差整体冲进 `offset`，解出的上行与下行恒等退化，单向延迟不携带信息。现行实现只算并打印 `RTT = T4 - T1`。此处原文仅作历史记录保留，现行口径见文末「追加改动：阶段三 #37 NTP 探针口径收敛（只保留 RTT）」 |

**6. 单元测试**

`FrameCodecTest` 15 例（magic 错误判失步、V1 头被拒、seq/nonce 往返、中文路径不乱码、加密位可读、带 HMAC 正常编解码、body 被篡改校验失败、帧头 seq 被篡改校验失败、半包逐字节读、len 越界、带 HMAC 无密钥报错、派生密钥与 deviceId 顺序无关、空 body、粘包连续两帧）+ `FrameGuardTest` 6 例（新增）。core-proto 4 套件合计 41 例。

### 版本（本次升版）

只改 `app/build.gradle.kts` 第 19–20 行，其余位置无硬编码版本号（`BuildConfig` 读取，全仓 `1.1-beta7` 仅剩历史注释）：

```
-        versionCode = 8
-        versionName = "1.1-beta7"
+        versionCode = 9
+        versionName = "1.1-beta8"
```

| 项 | 改动前 | 改动后 |
|---|---|---|
| `versionCode` | `8` | `9` |
| `versionName` | `"1.1-beta7"` | `"1.1-beta8"` |

### 升级要求

**双端必须同时升级。** 本版帧格式与 beta7 不兼容且无兼容窗口：beta7 对端发出的 10 字节 V1 头会被 beta8 在读完 10 字节后按 `version != 2` 拒绝并断链；beta8 发出的 22 字节头会让 beta7 的解析错位。因此不存在「先升一台、另一台稍后」的过渡期，两台机器必须安装同一份 `app-debug.apk` 后再建链。

### 验证记录

| 观测项 | 结果 |
|---|---|
| `:app:assembleDebug` | BUILD SUCCESSFUL（2026-12-11 22:08，38 tasks：7 executed / 31 up-to-date，无 error） |
| `output-metadata.json` | `versionCode: 9`、`versionName: "1.1-beta8"` |
| `aapt2 dump badging` | `package: name='com.duallink.app' versionCode='9' versionName='1.1-beta8'` |
| `:core-proto:test`（`--rerun-tasks` 强制重跑） | BUILD SUCCESSFUL，4 套件 41 例 0 失败（FrameCodec 15 / FrameGuard 6 / JsonFlat 8 / MediaPayload 12） |
| `:app:testDebugUnitTest` | BUILD SUCCESSFUL（ExampleUnitTest 1 例，0 失败） |
| APK | `app-debug.apk`，13,424,577 字节 |

### 硬规则遵守

未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、Gradle wrapper / JDK 配置、`AndroidManifest.xml` 中任何声明与 `android:exported` 既有值；未删除任何既有逻辑、workaround 或 CHANGES.md 历史记录；本轮相对工作区仅 `app/build.gradle.kts` 两行 + 本文件追加，代码改动来自上一次提交（`14f1fbf`）。按要求未执行 `git commit`。

### 已知局限

- 双端真机 `install -r` 覆盖安装与建链复测未在本轮执行，需两台机器同时装本 APK 后验证（单端升级必然握手失败，不能作为验收依据）。
- 密钥仅由 deviceId 派生、无 DH 交换：拿到双方 deviceId 的一方可推导同一密钥，只能防「不知 deviceId 的第三方注入」，不能防「已知 deviceId 的伪造」。真正的不可伪造需等 DH 密钥交换。
- 探针只有日志输出，未做界面化 RTT 展示；单向延迟结论需人工读 logcat `DualLink-Session`。

APK：`app-debug.apk`，13,424,577 字节，SHA256 `4A5F2C1E9715DB5FC5722C63DC81D54A06591A84A876D76083293B241A679441`。

---

## 追加改动：阶段三 #37 NTP 探针口径收敛（只保留 RTT）

### 背景

K-05 V2 的 NTP 四时间戳探针按 `offset = ((T2-T1)+(T3-T4))/2` 拆上行/下行，前提是两端共享同一时钟或存在可对齐的墙钟。实际两端取的都是各自开机后的 `elapsedRealtimeNanos`，基准差不是「被 offset 吸收」，而是整体冲进 `offset`，日志因此出现 `偏移 ≈ ±5.88×10^8ms`、上行恒等于下行，单向延迟结论无效（安全文档 §7.7.5）。

### 改动

- `LinkSession.logProbe()`：只解算并打印 `RTT = T4 - T1`（同端同钟，差值可靠），删掉 `offset` / 上行 / 下行 三个失效指标；不再解析 pong 体的 T2/T3。
- `LinkSession` 探针注释：把「基准差被 offset 吸收」的错误说明改为「无共享时钟源时单向延迟不可拆」，并注明 pong 体仍按 4 段回填 T2/T3 仅为兼容升级期旧版本对端自解算。
- `replyPong` 注释里引用旧单向指标的那句改为不依赖单向数字的表述。
- 帧格式、魔数、pong 回填、心跳周期、直写路径均未改动；探针仍只写日志，不参与任何业务判定。

### 验证记录

| 观测项 | 结果 |
|---|---|
| `:app:assembleDebug` | BUILD SUCCESSFUL（2026-12-12 19:13，38 tasks：4 executed / 34 up-to-date，无 error） |
| 双端覆盖安装后建链 | `2edfbb59` 与 `9e1d07a6` 均 CONNECTED、握手完成、对账无缺失 |
| 探针日志 | 两端均为单行 `探针 RTT xxms`，不再出现上行/下行/偏移；实测样本 62 / 95 / 58 / 414ms |
| 心跳逻辑 | `心跳正常，RTT xxms` 与探针同轮输出，链路未受影响 |

### 硬规则遵守

未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、Gradle wrapper / JDK 配置、`AndroidManifest.xml`；未删除任何既有逻辑、workaround 或本文件历史记录；本轮相对工作区仅 `LinkSession.kt` 与本文件追加。按要求未执行 `git commit`。

## 追加改动：阶段三 #4 R5 日志隐私脱敏（deviceId 短标识 + 蓝牙 MAC 打点）

### 背景

日志面板、logcat 与主页状态行原本会带出完整对端 `deviceId`，保活卡片还会显示完整蓝牙 MAC。这两样都是设备身份：一旦随截图（商店图、README 配图、报障截图）外发，等于把「这台机器 / 这台对端」永久留档，且无法撤回。2026-12-12 曾实现过一版并在真机验证，随后回撤未入库，本轮按同一方案重做，并补上当时漏掉的 MAC 一处。

### 改动

- `link/LinkHub.kt`
  - 新增 `redact(msg)`：`log()` 出口统一把本机 `deviceId` 与 `peerDeviceId` 本体替换成短标识。放在出口而不是各调用点，一是能兜住漏网的调用点，二是 logcat、环形缓冲、UI 面板共用同一字符串，一处覆盖三个出口。
  - `log()` 改为先 `redact()` 再落盘 / 打 logcat / 回调 UI。
  - 新增 `maskedId(id)`：前 6 位 + `…`（原短标识露 8 位）；`shortId()` 改为委托它，保留原调用点不改。
  - 新增 `maskedMac(mac)`：只留 OUI 前三段，后三段 `••:••:••`（非标准 MAC 原样返回）。
- `link/LinkService.kt`：自动重连的两行日志（「作为服务端监听」/「作为客户端连接」）显式 `maskedId`，不依赖出口兜底——这两行最常被截图。
- `MainActivity.kt`：主页 `peerLineOf()` 的「对端」行改 `maskedId`；保活卡片「上次对端」改 `maskedMac`（原先整段 MAC 直出）。
- 未改动：前端服务状态栏文案本就不含设备标识；`Prefs.lastPeerMac` / `lastPeerId` 的持久化格式未变（只是展示侧脱敏），已配对设备的自动重连仍按完整 MAC 找设备。

### 验证记录

| 观测项 | 结果 |
|---|---|
| `:app:assembleDebug` | BUILD SUCCESSFUL（2026-12-13 11:04，APK 13,542,347 字节，无 error） |
| 双端覆盖安装 | `2edfbb59` / `9e1d07a6` 均 `Success`，重启后链路重建 |
| 自动重连日志 | `本机 ID(2d9729…) < 对端(5a2794…) → 作为服务端监听`；`本机 ID(5a2794…) > 对端(2d9729…) → 作为客户端连接` |
| 握手日志 | `🤝 握手完成｜对端 2d9729…｜角色 SECONDARY`（A 侧 `对端 5a2794…｜PRIMARY`） |
| 主页显示 | 「对端 5a2794…（PRIMARY）」/「对端 2d9729…（SECONDARY）」；保活卡片「上次对端 A4:E2:87:••:••:••」 |
| logcat 残留扫描 | 两端全量日志按完整 MAC 正则与 ≥16 位 hex 串正则扫描，命中 **0** |
| 链路可用性 | 脱敏后连接、握手、心跳均正常（A PRIMARY / B SECONDARY，s2p 方向） |

### 硬规则遵守

未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、Gradle wrapper / JDK 配置、`AndroidManifest.xml`；未删除任何既有逻辑、workaround 或本文件历史记录；本轮相对工作区为 `LinkHub.kt`、`LinkService.kt`、`MainActivity.kt` 与本文件追加。按要求未执行 `git commit`（补注：本节与下节「对端绑定卡片显示对端设备名」在实际提交时已合并为一次提交，2026-12-13 推送至 `origin/main`，提交 `14ef62e`）。


## 追加改动：对端绑定卡片显示对端设备名

### 背景

「对端绑定」卡片原来只写「已绑定 N 台设备」，不说是哪台。换过备用机或对端恢复出厂的人，看不出绑定里躺的是新机还是旧记录——而旧记录正是一握手就被拒的原因（必须手点「解除绑定」）。蓝牙名（如「泠的Xiaomi 17 Max」）只在连接期拿得到，不转存的话断链后就只剩 deviceId 可看。

### 改动

- `prefs/Prefs.kt`：新增 `K_PEER_NAMES` / `peerNames`（deviceId → 设备名，用 StringSet 存 `deviceId\u0001name`；设备名可能带 `|`、`,` 等符号，分隔符只能用控制符）与 `rememberPeerName()`；`resetPeerBinding()` 一并清该集合，避免解绑后旧名字残留。
- `link/LinkSession.kt`：新增只读属性 `peerDeviceName`，连接建立时用 `safeName()` 写入（已兜住无权限时的 SecurityException），断链后保留。
- `link/LinkHub.kt`：握手通过后把 `session.peerDeviceName` 转存进 `peerNames`；退回 MAC 的（含 5 个冒号）不算名字，不记。
- `MainActivity.kt`：卡片状态行改由新增的 `bindingSummary()` 生成——有名字显示名字，没有（升级前就绑好的）退回 `maskedId` 短标识，不留空行；状态由 `trustedCount` 换成 `trustedIds` + `trustedNames`；轮询每 4 轮（约 5s）刷新一次，刚握手完不用重进页面；「解除绑定」同时清本地展示态。

### 验证记录

| 观测项 | 结果 |
|---|---|
| `:app:assembleDebug` | BUILD SUCCESSFUL（2026-12-13 11:33），APK 时间戳晚于全部源文件改动，无 error；仅两条既有 warning（Slider 弃用 / coroutines opt-in） |
| 双端覆盖安装 | `2edfbb59`（本机 REDMI Note 12 Turbo）/ `9e1d07a6`（本机 泠的Xiaomi 17 Max）均 `Success`，同一 APK（13,543,541 字节，11:33）；force-stop 后重启 |
| 重连与握手 | 两端 logcat 均见 `自动重连：本机 ID(…) … 对端(…)` → `[CONNECTED] 已连接：<对端蓝牙名>` → `🤝 握手完成｜角色 PRIMARY / SECONDARY｜方向 p2s=false s2p=true`；心跳 265ms / 416ms |
| `peer_names` 落库 | `2edfbb59`：`5a2794…→泠的Xiaomi 17 Max`；`9e1d07a6`：`2d9729…→REDMI Note 12 Turbo`。均为对端蓝牙名，无 MAC 形态（5 冒号）条目混入 |
| 卡片文案（真机取 UI 文本） | `2edfbb59`：`已绑定 1 台：泠的Xiaomi 17 Max，其他设备握手时会被拒绝`；`9e1d07a6`：`已绑定 1 台：REDMI Note 12 Turbo，其他设备握手时会被拒绝` |
| 解绑清空 | 未执行——解绑会中断绑定、需手动重新配对；`resetPeerBinding()` 已 `remove(K_PEER_NAMES)`，待用户在真机点「解除绑定」后复核 |

### 硬规则遵守

未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、Gradle wrapper / JDK 配置、`AndroidManifest.xml`；未删除既有逻辑或本文件历史记录；本轮相对工作区改动 `Prefs.kt`、`LinkSession.kt`、`LinkHub.kt`、`MainActivity.kt` 与本文件追加。按要求未执行 `git commit`（补注：本节与上节「阶段三 #4 R5 日志隐私脱敏」在实际提交时已合并为一次提交，2026-12-13 推送至 `origin/main`，提交 `14ef62e`）。

## 追加改动：R8 代码优化覆盖应用自身包

### 背景

`release` 构建类型的 `optimization { enable = true }` 已开启，但 `packageScope` 只列出 `androidx.**`、`kotlin.**`、`kotlinx.**` 三个库包，应用自身代码（`com.duallink.**`，含 app 与 core-proto）未参与 R8 优化与混淆，体积与反编译防护均有缺口。AGP 9.3+ 的 `enable = true` 官方语义已是同时开启代码优化与资源优化，旧 DSL 的 `isMinifyEnabled` / `isShrinkResources` 在本版本不生效。

### 改动

- `app/build.gradle.kts`：`packageScope` 补入 `com.duallink.**` 并改为多行列举；补中文注释说明 AGP 9.3+ 的实际优化语义与覆盖范围变化。未新增依赖，未改 `keepRules`。

### 验证记录

| 观测项 | 结果 |
|---|---|
| `:app:assembleRelease` | BUILD SUCCESSFUL in 38s（2026-12-13 16:32），48 actionable tasks: 7 executed, 41 up-to-date，无 error |
| `:app:assembleDebug` | BUILD SUCCESSFUL in 2s（2026-12-13），38 actionable tasks: 38 up-to-date，无 error |
| release APK 体积 | 1612.4 KB → 1451.9 KB，减少约 160.5 KB（约 10%），产物 `app-release-unsigned.apk`（2026-12-13 16:32:21） |
| 应用类参与混淆 | `mapping.txt` 中合成 Lambda 类被重命名为 `kk`、`mk`、`fj0` 等；`MainActivity` 因 Manifest 引用保留原名 |
| `usage.txt` | 45262 行 → 46706 行，移除项随优化范围同步增加 |

### 硬规则遵守

未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、Gradle wrapper / JDK 配置、`AndroidManifest.xml`、`app/src/main/keepRules/rules.keep`；未新增依赖；未删除既有逻辑或本文件历史记录；本轮相对工作区改动 `app/build.gradle.kts` 与本文件追加。

### 待复核

首次混淆应用自身代码，release 包真机回归重点：`Prefs.kt` 中 `Role` / `MirrorPreset` / `MediaPreset` 的 `valueOf` 读写与升级兼容、`NotifListenerService` / `MediaBridge` / `NotifGuard` 的动态注册、双机链路与扫码绑定主流程。

## 追加验证：R8 release 包双机实机回归

### 测试包与设备

| 项 | A 机 | B 机 |
|---|---|---|
| 序列号 | 2edfbb59 | 9e1d07a6 |
| 机型 / 系统 | REDMI Note 12 Turbo（PJZ110 / ColorOS） | 泠的Xiaomi 17 Max（2605EPN8EC / HyperOS） |
| prefs 角色 | SECONDARY（备用机） | PRIMARY（主力机） |

- 测试包：`app-release-unsigned.apk`（R8 优化，1451.9 KB）经 `zipalign` + debug keystore 签名生成 `app-release-r8.apk`（约 1.50 MB），`adb install -r` 覆盖安装，两端数据保留。
- 版本：`1.1-beta8`（versionCode 9）；主页兼容性自检卡片显示 `App 1.1-beta8（code 9，release）`，确认运行的为 release 构建而非 debug。
- 安装前后 `duallink_prefs.xml` 已导出备份比对：角色、镜像方向、白名单、`trusted_peer_ids`、`peer_names` 均未变化。

### 回归结论

| 检查项 | 结果 | 证据 |
|---|---|---|
| `Prefs` 枚举 `valueOf`（`Role` / `MirrorPreset` / `MediaPreset`） | 通过 | A 显示「当前：本机(备用) → 主力机」，B 显示「当前：备用机 → 本机(主力)」，与 prefs `mirror_preset=SECONDARY_TO_PRIMARY` 一致；`media_preset=BOTH` 生效 |
| 对端绑定卡片（K-01 准入） | 通过 | A「已绑定 1 台：泠的Xiaomi 17 Max，其他设备握手时会被拒绝」；B「已绑定 1 台：REDMI Note 12 Turbo」。`trusted_peer_ids` 与 `peer_names` 读取正常 |
| `NotifListenerService` 动态注册 | 通过 | logcat `DualLink-Hub: 收到本机通知 pkg=com.android.shell app=Shell`，回调链完整，未因混淆失效 |
| 白名单 / 方向判定 | 通过 | A：`白名单检查 pkg=com.android.shell 命中=false 集合=com.android.mms,com.tencent.mobileqq` → 跳过；B：`方向不允许，跳过：… role=PRIMARY mirror=true p2s=false s2p=true` |
| 双机链路握手与心跳 | 通过 | 两端均「已连接」，心跳 92–347 ms，对端标识 `5a2794…` / `2d9729…` 与 `PRIMARY` / `SECONDARY` 对应正确 |
| 断链 → 自动重连 | 通过 | 手动断开后 A 点「监听」进入「等待连接」，B 显示「重连中」，26 秒内两端恢复「已连接」 |
| 跨机指令通道 | 通过 | A 端执行「→ 同步消除 Android 系统：'GKD'正在其他应用的上层显示内容」，对端下发消除正常落地 |
| `MediaBridge` 媒体控制 | 通过 | A 显示对端播放曲目与「对端音量 42%」并可控制；B 显示「对端已暂停 / 对端音量 65%」 |
| 崩溃与进程存活 | 通过 | 两端 crash buffer 对 `com.duallink` 计数 0，无 `FATAL EXCEPTION` / ANR，观察约 20 分钟进程持续存活 |
| 前台服务与保活状态 | 通过 | 两端「前台服务运行中」「电池优化已豁免」显示正常 |
| 白名单编辑写回 | 通过 | 选择页勾选 / 取消后计数实时更新，写回 prefs 生效；临时勾选项已恢复为原有 QQ + 信息两项 |

### 未覆盖项

- **真实消息端到端镜像**：`cmd notification post` 只能以 `com.android.shell` 身份投递，无法伪造白名单包的通知，故只验证到「监听 → 白名单判定 → 方向判定」三段；跨机弹通知需一条真实 QQ / 短信闭环（当前配置 A 备用 → B 主力、白名单 QQ + 信息，已就绪）。
- **扫码重新配对**：需相机扫码，未执行。
- **全新首装（无历史数据）场景**：本轮为覆盖升级，未验证首装路径。

### 硬规则遵守

本轮为实机验证，未修改任何源码、构建脚本、依赖或 `AndroidManifest.xml`；未删除既有逻辑或本文件历史记录；本轮相对工作区仅本文件追加。按要求未执行 `git commit`。

---

## 模块化 P-0：框架基座（2026-12-13）

方案依据：`模块化-AB混合瘦身实施方案-2026-12-13.md` 第三章「宿主侧基础设施」、第四章 P-0、第十章 10.4。
本期只搭骨架，**行为与改造前完全一致**：没有任何 UI 变化，内置功能仍走原来的整条链路。

### 一、帧路由表改为 Map 登记（重构，逐分支迁移）

`app/src/main/java/com/duallink/app/link/LinkHub.kt`

`onFrame` 原来是 `when (frame.path)` 硬分支，每加功能都要回来改 switch。现改为可登记的
`frameRoutes: Map<String, (Frame) -> Unit>`（`linkedMapOf`，声明顺序与原分支一致），
`onFrame` 只做三件事：查表命中即执行；未命中交给 `ModuleRegistry.dispatch`；仍未命中打原 `else` 日志。

逐分支迁移对照（判定条件、日志文案、执行体逐条保留，原分支内的 `return` 只结束本帧处理）：

| 原 `when` 分支 | 新登记项 |
|---|---|
| `Paths.NOTIF_POST ->` | `Paths.NOTIF_POST to ::routeNotifPost` |
| `Paths.NOTIF_REMOVE ->` | `Paths.NOTIF_REMOVE to ::routeNotifRemove` |
| `Paths.NOTIF_DIR ->` | `Paths.NOTIF_DIR to ::routeNotifDir` |
| `Paths.MEDIA_CMD ->` | `Paths.MEDIA_CMD to ::routeMediaCmd` |
| `Paths.MEDIA_STATE ->` | `Paths.MEDIA_STATE to ::routeMediaState` |
| `Paths.MEDIA_DIR ->` | `Paths.MEDIA_DIR to ::routeMediaDir` |
| `Paths.SYNC_REQ ->` | `Paths.SYNC_REQ to ::routeSyncReq` |
| `Paths.SYNC_DATA ->` | `Paths.SYNC_DATA to ::routeSyncData` |
| `else -> log("未处理的路径：...")` | 保留在 `onFrame` 末尾 |

覆盖前跑过脚本逐分支比对（`strip` 后行序列完全一致，含原分支上方注释），结论 `ALL BRANCHES PRESERVED: True` 才落盘。

### 二、模块帧命名空间

`core-proto/src/main/java/com/duallink/proto/Paths.kt`（只追加，既有常量一行未动）

- `MODULE_PREFIX = "/m/"`：宿主保留前缀，模块帧统一 `/m/<moduleId>/<path>`；
- `moduleFrame(moduleId, path)` 拼全路径；`isModulePath` / `moduleIdOf` / `moduleSubPath` 三段解析。
- 帧头与编解码零改动：路径本来就是字符串。

### 三、新增模块层

新增包 `app/src/main/java/com/duallink/app/module/`：

- `DualLinkModule.kt`：`ModuleApi.VERSION=1`、`ModuleSource`、`ModuleFrameHandler`、`ModuleSetting`、
  `ModuleRenderSpec`（渲染声明占位）、`ModuleHost`（模块唯一可用的宿主视图：context / capabilities / log / send）、
  `DualLinkModule`（id / name / version / source / hostApi / settings / render / frames）。
- `ModuleRegistry.kt`：内置模块登记（当前工厂表为空）、查询、启用状态（落 Prefs）、`dispatch(frame)` 分发模块帧。
  拒收条件：id 不合 `^[A-Za-z0-9_-]{1,32}$`、`hostApi` 高于本机、id 重复。
- `CapabilityGateway.kt`：能力白名单（6 项枚举，`shizuku.shell` 刻意不在宿主白名单内）、
  `check()` 按「白名单 → 上下文 → 模块启用 → 单项授权」四步判定、`grant()`、`redact()` 统一脱敏出口；
  `ShizukuBridge.available()` 恒 `false`、`exec(cmd)` 恒返回「不支持」，即方案 §10.4 的「只留口不实现」。

### 四、Prefs 新增

`app/src/main/java/com/duallink/app/prefs/Prefs.kt`（只追加）

- 停用集合 `K_MODULE_DISABLED`（存停用而非启用：新模块默认开，用户不动就不写盘）+ `isModuleEnabled` / `setModuleEnabled`；
- 授权集合 `K_MODULE_GRANTS`（键 `moduleId\u0001capability`，按「模块 + 能力」一对一记）+ `moduleCapabilities` / `grantModuleCapability`。

### 五、验证

`./gradlew assembleDebug`（`JAVA_HOME=A:\AndroidStudio\jbr`）：`BUILD SUCCESSFUL in 6s`，
`38 actionable tasks: 8 executed, 30 up-to-date`，其中 `:core-proto:compileKotlin`、`:app:compileDebugKotlin` 均为实际执行，
无 Kotlin 警告输出。

### 六、边界

- 未新增任何依赖，未改 `libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、`gradle/wrapper`、`AndroidManifest.xml`；
- 未做任何 UI 变化（模块页 / 模块设置页 / 渲染器属 P-1）；
- 未删除既有逻辑，本文件历史记录未改动；按要求未执行 `git commit`；
- 模块相关入口当前无调用方，属预留窗口，故运行行为与改造前一致。

## 模块化 P-1：模块页 + 设置 KV + 声明式渲染器（2026-12-13）

阶段目标（方案 v2 §4 P-1）：`「模块」tab + 模块列表页 + 模块详情页 + 设置 KV + 声明式渲染器`，
验收标准「内置空模块可见可用」。

### 新增文件
- `app/src/main/java/com/duallink/app/module/ModuleSettings.kt`：模块设置门面。按声明取默认值、按类型归一化、只接受模块**声明过**的键；非法/过期值一律回默认值而不是喂给模块。
- `app/src/main/java/com/duallink/app/module/builtin/EmptyBuiltinModule.kt`：内置空模块（id `builtin_empty`）。三项设置分别覆盖 SWITCH / TEXT / CHOICE，声明 `render.supported=false` 走声明式渲染，只声明一个自检路由 `/m/builtin_empty/ping`；处理里读一次自身设置再打日志，用来证明 KV 真的被模块消费。
- `app/src/main/java/com/duallink/app/module/render/ModuleRenderer.kt`：声明式渲染器 `ModuleDeclarativeRenderer`，按 `ModuleSetting.type` 渲染开关 / 文本框 / 单选项；模块停用时控件置灰但不隐藏；无设置项时显式说明；带浅色/深色 @Preview。
- `app/src/main/java/com/duallink/app/ui/ModuleListScreen.kt`：模块列表页。数据源 `ModuleRegistry.all()`，每行显示名称/版本/来源/id + 启用开关，点卡片进详情；空态写明「后续版本陆续加入、P-2 导入尚未开放」；带 @Preview。
- `app/src/main/java/com/duallink/app/ui/ModuleDetailScreen.kt`：模块详情页。基本信息（宿主 API、声明帧路由、已改设置数）、启用开关、声明式设置区、能力授权区、自检区；模块被注销时有兜底页；带 @Preview。

### 修改文件
- `app/src/main/java/com/duallink/app/prefs/Prefs.kt`：新增模块设置 KV，键形如 `module_setting/<模块 id>/<设置键>`，含 `moduleSettingValue` / `setModuleSettingValue` / `moduleSettingValues` / `clearModuleSettings`；id 或键含 `/` 时直接拒绝，避免前缀清理跨模块误删。
- `app/src/main/java/com/duallink/app/module/DualLinkModule.kt`：`ModuleSetting` 追加 `options: List<String> = emptyList()`，供 CHOICE 渲染；纯增量，其它字段与顺序未动。
- `app/src/main/java/com/duallink/app/module/ModuleRegistry.kt`：`BUILTIN_FACTORIES` 由空表改为 `listOf({ EmptyBuiltinModule })`；登记/查询/分发逻辑未改。
- `app/src/main/java/com/duallink/app/MainActivity.kt`：底部栏新增「模块」tab（`Icons.Filled.Build`，位于「日志」右侧，避免主页/日志位移）；内容分支新增 `tab == 2`；新增二级导航状态 `openedModuleId`（null=列表页），使详情页切换 tab 后返回仍停在原处。

### 交互与边界
- 停用模块只让它不再收帧，**不删设置、不删授权**，重新启用后原样可用。
- 能力授权按「模块 + 能力」逐项记录；`Capability.SHIZUKU_SHELL` 不在宿主白名单，界面上置灰并标注「后续版本预留，当前版本不可用」，不写盘、不允许打开（未实现 Shizuku）。
- 自检按钮把 `Frame(Paths.moduleFrame(id, "ping"))` 交给 `ModuleRegistry.dispatch` 走一遍完整链路，结果指引用户去看「日志」页；这是 P-1 里唯一证明「模块可见且可用」的闭环动作，不发真实业务帧、不走网络。
- 未做 P-2 zip 导入（`ModuleSource.IMPORTED` 仍只有枚举位）；未削弱 `FrameGuard` / `redact` / 日志脱敏 / 路径白名单——模块日志一律走 `ModuleHost.log`，脱敏口径仍只有 `CapabilityGateway.redact` 一处。

### 验证
- `./gradlew assembleDebug`（JAVA_HOME=A:\AndroidStudio\jbr）：
  - 首轮 `BUILD SUCCESSFUL in 7s`，`38 actionable tasks: 5 executed, 33 up-to-date`；唯一警告是 `MainActivity.kt:1129` 的 `Slider` 弃用提示，属既有代码，非本阶段引入。
  - 发现并修正一处运行期问题：内置空模块初版 id 写成 `builtin.empty`，带点号会被注册表 `^[A-Za-z0-9_-]{1,32}$` 拒绝登记（编译期不报错），已改为 `builtin_empty` 并同步预览与文案。
  - 修正后复跑：`BUILD SUCCESSFUL in 3s`，`38 actionable tasks: 4 executed, 34 up-to-date`，无新增警告。
- 真机验证项（待人工执行）：模块 tab 可见 → 列表出现「内置空模块」→ 进详情改三项设置 → 切到日志页点自检，日志出现「内置空模块收到自检帧」，且「自检强度」显示为所选值。

### 边界与未做
- 未新增任何依赖、未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、`gradle/wrapper/*`、`AndroidManifest.xml`。
- 未删除既有逻辑：主页/日志两页结构、`LinkHub` 静态路由表、`FrameGuard`、日志脱敏全部保持原样。
- 未提交 commit（按阶段流程，等下一阶段开始前再交）。

## 功能追加 #17：`/battery` 电量看板（首个真实内置模块）（2026-12-13）

待办清单 #17 原文是「电量看板（双向电量 + 充电状态 + 看板卡片）」，现状标注「常量已定义，全库零引用」；
清单第 155 行同时提醒 `#17–#19` 属「隐形状」——`Paths.kt` 里有常量，但没有一条真实收发分支。
本次把这个隐形状落成 P-1 骨架上的**第一个真实内置模块**：注册表第一次装进会收发业务帧的模块，
`/m/` 命名空间第一次跑真实数据，历史内置路径第一次由模块接管（宿主静态路由表一行未加）。

### 新增文件
- `app/src/main/java/com/duallink/app/module/builtin/BatteryModule.kt`（约 320 行）：内置模块 `builtin_battery`（名称「电量看板」，版本 1.0.0）。含电量快照模型 `BatterySnapshot`（`level=-1` 表示读不到，不拿 0% 冒充未知）、对端快照 `PeerBattery`（带本机接收时刻，界面据此算「多久前」）、三项帧路由 `state` / `req` / `ping`、系统电量读取（`ACTION_BATTERY_CHANGED` 粘性广播优先，回退 `BATTERY_PROPERTY_CAPACITY`）、扁平 JSON 编解码、能力网关接入、链路上下线回调、`peer` / `note` 两个 `StateFlow`。
- `app/src/main/java/com/duallink/app/ui/BatteryBoardCard.kt`（约 250 行）：主页看板卡片。`BatteryBoardCard`（有状态：每 10s 读本机电量并同步变化、订阅模块 `peer` Flow）+ `BatteryBoardContent`（无状态，便于预览与复用）+ `BatteryValue` 单侧数值；两张 @Preview（已授权浅色 / 未授权深色）。

### 修改文件
- `app/src/main/java/com/duallink/app/module/DualLinkModule.kt`：`DualLinkModule` 新增 `legacyPaths: Map<String, String>`（默认空，历史内置路径 → 模块内相对路径）；新增 `LinkEventAwareModule` 接口（`onLinkConnected` / `onLinkDisconnected`，默认空实现）。两处都是纯增量，既有模块无需改动。
- `app/src/main/java/com/duallink/app/module/ModuleRegistry.kt`：`BUILTIN_FACTORIES` 追加 `{ BatteryModule }`；新增 `dispatchLegacy(frame)`（按模块声明的 `legacyPaths` 查表转交，认领了就当已处理，模块停用时打日志丢弃）；新增 `broadcastLinkState(connected)`（只转发给实现了 `LinkEventAwareModule` 且已启用的模块，单个模块抛异常只记日志、不外溢）。
- `app/src/main/java/com/duallink/app/link/LinkHub.kt`：`setState()` 在「连上」与「断开」两个方向各广播一次（放在状态已落定之后，模块回调里发帧才会被 `session.send` 正常收下）；`onFrame()` 在 `ModuleRegistry.dispatch` 之后、兜底日志之前插入 `ModuleRegistry.dispatchLegacy`，于是 `/battery` 这类老路径也有接收方，而静态 `frameRoutes` 表没动。
- `app/src/main/java/com/duallink/app/MainActivity.kt`：新增 `batteryCardOn` 状态与顶层 `batteryCardEnabled(ctx)`（读模块声明的 `home_card` 设置，不另建 Preference 键），主轮询每轮同步一次；tab=0 主页在「权限」卡片之前插入电量看板卡片，模块停用或卡片开关关闭时整块不显示（不留空壳）。

### 协议与数据
| 帧路径 | 方向 | 作用 | 授权 |
|---|---|---|---|
| `/m/builtin_battery/state` | 双向都能发，收到即显示 | 电量快照 `{level, charging, plugged, ts}` 扁平 JSON | 不需要（对端自愿推来的数据） |
| `/m/builtin_battery/req` | 发给对端 | 请求对端立刻回报一次 | 需要 `battery.read` |
| `/m/builtin_battery/ping` | 本地自检 | 等价 `req`，但不受授权影响，保证「模块装没装好」永远可验 | 不需要 |
| `/battery`（历史路径） | 双向 | 由 `legacyPaths` 映射到 `state`，语义与 `state` 完全一致 | 同 `state` |

- 只复用 `Paths.BATTERY` 与 `Paths.moduleFrame(...)`，**未新增任何未经定义的路径常量**；`FrameGuard`（HMAC、seq 单调、nonce 窗口）与日志脱敏一行未改，旧路径帧同样走完 `LinkSession` 的认证与防重放才进分发。
- 推送策略是「变了才推」：连上时无条件推一次，之后仅当 `level` 或 `charging` 变化才发，避免每 10s 白刷一对帧。
- 断开链路不清空对端电量，界面靠「X 分钟前」表达陈旧度——比清空成「—」更有信息量。

### 交互与边界
- 主页卡片的「刷新对端」按钮就是 `req`：未授权时按钮先走 `CapabilityGateway.grant` 再请求，同时正文提示可到「模块」→「电量看板」单独开关；授权状态与模块停用同源，不另设一套判定。
- 被动收帧不过能力网关（对端愿意推，拒收只会让看板空白），主动索要必须过网关——网关只管「对本机之外产生行为」的动作。
- 模块停用 → 既不再广播链路事件，也不再响应 `state` / `req`（`isEnabled` 前置检查在注册表侧），但设置与授权保留，重新启用即可用。
- 未做 P-2 zip 导入，未实现 Shizuku，未改 `AndroidManifest.xml`，未动只读 gradle 文件，未删除任何既有逻辑。

### 验证
- `./gradlew assembleDebug`（`JAVA_HOME=A:\AndroidStudio\jbr`）：`BUILD SUCCESSFUL in 8s`，`38 actionable tasks: 5 executed, 33 up-to-date`。
- 首轮输出把 `app:compileDebugKotlin` 列进 SKIP，为避免「任务被跳过所以没真正编译」的误判，追加 `./gradlew :app:compileDebugKotlin --rerun-tasks`：`BUILD SUCCESSFUL in 6s`，`8 actionable tasks: 8 executed`，确认新增两个文件与四处修改全部真编译通过。
- 警告仅既有三条，无新增：`MainActivity.kt:1144` `Slider` 弃用、`LinkSession.kt:652` `ExperimentalCoroutinesApi` opt-in、`NotifHaptics.kt:58` `vibrate` 弃用。
- 自检发现一处 UI 与行为不一致并当场修掉：未授权时按钮文案是「授权并刷新」，原实现只发请求不授权（点了等于白点）。改为未授权时先 `grantRead` 再 `requestPeer`，文案与行为对齐；修后复跑 `assembleDebug`：`BUILD SUCCESSFUL in 2s`，`38 actionable tasks: 4 executed, 34 up-to-date`。
- 真机验证项（原计划待人工执行，已由本节末尾「实测复核与修正」在双机上执行完毕）：主页出现「电量看板」卡片 → A 机看到本机百分比与充电状态 → 两机连上后在 B 机点「授权并刷新」，A 机日志出现「← 对端电量 xx%」且 B 机卡片「对端」栏同步显示 A 的电量 → 断开重连后日志出现「链路建立，已上报本机电量」；「模块」页应出现第二个模块「电量看板」，详情页含两项设置与 `battery.read` 授权。
- 未提交 commit（按要求本阶段只到「编译 + 记录」为止）。

### 实测复核与修正（同日追加）

装机冒烟后发现一处「记录与代码不一致」，已补齐：
- 复核 `LinkHub.setState()` 时只 grep 到 `NotifGuard.kick("link_connected")`，上面写的「连上/断开各广播一次 `broadcastLinkState`」实际并未落进文件（上一轮该处编辑没有生效，编译期也不会报错，因为 `broadcastLinkState` 有默认空实现的兄弟接口兜着思路，但宿主压根没调用）。本次补上：

```kotlin
if ((s == LinkState.CONNECTED) != (prev == LinkState.CONNECTED)) {
    ModuleRegistry.broadcastLinkState(s == LinkState.CONNECTED)
}
```

放在 `state = s` 之后，模块回调里 `host.send` 才不会被 `send()` 的「非 CONNECTED 丢弃」拦下。
- 补后 `assembleDebug`：`BUILD SUCCESSFUL in 2s`，`38 actionable tasks: 4 executed, 34 up-to-date`，无新增警告。

双机端到端实测（`2edfbb59` REDMI Note 12 Turbo / `9e1d07a6` Xiaomi 17 Max，两台均装同一份 debug 包，蓝牙链路已连）：

| 观察点 | 结果 |
|---|---|
| 主页卡片渲染 | 两机主页均出现「电量看板」卡片，本机栏显示 `79% 充电中` / `56% 充电中`，读数与系统电量一致 |
| 授权态切换 | 未授权时显示「单向（未授权）」+「授权并刷新」；授权后变「双向」+「刷新对端」 |
| B 机（9e1d07a6）对端栏 | 显示 `79% 充电中 ｜ 2 分钟前`，说明 `/m/builtin_battery/state` 跨设备送达并被 `onStateFrame` 成功解析 |
| A 机（2edfbb59）点「刷新对端」 | 经 `req` 请求后对端栏由「—」变为 `56% 充电中 ｜ 刚刚`，备注「已向对端请求电量」，说明双向收发与能力网关链路都通 |
| 未知电量口径 | 未收到对端数据时显示「—」+「等待对端上报」，不会伪造成 0% |

结论：双向电量 + 充电状态 + 看板卡片三件事在真机上闭环，`/m/` 命名空间第一次跑通真实业务帧，`/battery` 历史路径有了真实接收方。仍未 commit。


## 功能追加 #17.1：低电量提醒对端（2026-12-13）

在 #17 电量看板（`builtin_battery`）上继续长一项能力，没有新开模块、没有新增路径常量。

### 口径
- 发送端：本机电量跌破「自己设的阈值」时，自动向对端发一帧 `alert`。阈值档位固定为 `10% / 20% / 30% / 35% / 40% / 45% / 50%`，默认 `20%`（存的字面与界面看到的完全一致，判定时才去百分号转整数）。
- 接收端：收到帧后按**本机**两项独立设置决定要不要吵到机主 —— 系统通知、震动，各一个开关，可只震不弹、可只弹不震、可都关（都关时只写日志）。
- 设置入口：沿用声明式渲染器，「模块」→「电量看板」详情页自动生成四项控件，`ModuleRenderer` 一行未改、未扩控件类型。

### 新增文件
- `app/src/main/java/com/duallink/app/module/builtin/BatteryAlert.kt`：`LowBatteryAlert`（线上结构）+ `BatteryAlert`（编解码 + 本机呈现）。通知走独立渠道 `duallink_battery_alert`（`IMPORTANCE_DEFAULT`、渠道震动关闭），震动复用既有 `NotifHaptics.vibrateOnce`（已把 usage 标成 `NOTIFICATION`，避开「系统触感反馈关闭时震动被吞」的老坑）。

### 修改文件
- `app/src/main/java/com/duallink/app/module/builtin/BatteryModule.kt`：
  - 新增常量 `SUB_ALERT`、四个设置键、`THRESHOLD_OPTIONS`、`THRESHOLD_DEFAULT`、`RESET_MARGIN`；
  - `settings` 由 2 项扩到 6 项（原有两项顺序、键名、默认值均未动）；
  - `frames()` 追加 `alert` 路由，新增 `onAlertFrame`；
  - 新增 `watchLowBattery`、`alertArmed` 闸门、`settingOf` / `lowAlertEnabled` / `notifyEnabled` / `vibrateEnabled` / `thresholdValue`；
  - 新增 `lastAlert` StateFlow（只写不画，留给后续界面复用）。

### 四项设置（详情页自动生成）

| 设置键 | 控件 | 默认 | 作用 |
|---|---|---|---|
| `low_alert` | SWITCH | 开 | 低电量提醒总开关；关掉后只在本机记录，不打扰对端 |
| `battery_threshold` | CHOICE | `20%` | 阈值档位，选项即 `10%/20%/30%/35%/40%/45%/50%`；`thresholdValue()` 去百分号转整数再比较，外部改坏时退回默认档 |
| `alert_notify` | SWITCH | 开 | 收到对端提醒时弹系统通知（本机意愿） |
| `alert_vibrate` | SWITCH | 开 | 收到对端提醒时震动（本机意愿，与通知开关相互独立） |

### 协议
`/m/builtin_battery/alert`，走 `Paths.moduleFrame(id, "alert")`，复用 `FrameGuard` / HMAC / seq / nonce 全套校验，未放宽任何一项。

| 字段 | 类型 | 说明 |
|---|---|---|
| `level` | Int | 发送端电量 0–100 |
| `threshold` | Int | 发送端当时的阈值档位，接收端据此说清「为什么这条值得打扰你」 |
| `charging` | Bool | 只用于把通知文案说准，不参与「该不该响」的判定 |
| `ts` | Long | 发送端时间戳，通知时间戳直接用它 |

`level` 或 `threshold` 缺失即判为非法帧丢弃（缺了这两项通知只能说「电量低」，说不清低到什么程度，不如不响）；解析失败只记日志，不进任何界面状态。

### 防刷屏（两道闸）
1. `alertArmed` 闸门：一次跌破只发一帧，发完即关。
2. 复位线 = `阈值 + 5%`：电量必须先回升到这条线以上才重新上膛。于是在 20% 上下抖动不会连发，只有「真掉下去 → 被充回来 → 又掉下去」才响第二次。
   - 最高档 50% 的复位线是 55%，仍在正常电量区间，不会把判定线抬到离谱的位置；最低档 10% 的复位线是 15%，也够用。
3. 先关闸门再判总开关：总开关关着时跨过阈值也算「这一刻已提醒过」，免得用户事后打开开关就收到一条过时提醒。
4. 初始为「已上膛」：模块刚装、链路刚连上时若本机本来就很低电，也应该让对端知道一次，而不是等永远等不到的「下一次跌破」。

### 判定触发点
只在有真实读数的地方判定，不凭空造数据：
- `refresh()`（主页卡片可见时每 10s 一次）；
- `onLinkConnected()`（链路刚建立）；
- `onRequestFrame()`（对端来问电量，此刻提醒最不容易被错过）。
`watchLowBattery` 放在 `autoReport` 判断之前 —— 自动上报关了不该连带把低电量提醒也关掉，两个开关互不绑架。

### 权限检查（未改 Manifest）
先查后动，本次结论是**无需新增权限**：
- `POST_NOTIFICATIONS`：已在 `AndroidManifest.xml` 声明，`BatteryAlert.canPost` 再按 `Build.VERSION_CODES.TIRAMISU` 做运行时自检，未授予时不弹通知、日志里写明「已跳过」，不假装发过。
- `VIBRATE`：已声明（install-time 普通权限）。
- 因此 `AndroidManifest.xml` 一行未动。

### 验证
- `./gradlew assembleDebug`：`BUILD SUCCESSFUL in 2s`，`38 actionable tasks: 4 executed, 34 up-to-date`。
- 为排除「任务被跳过所以没真编译」的误判，追加 `./gradlew :app:compileDebugKotlin --rerun-tasks`：`BUILD SUCCESSFUL in 6s`，`8 actionable tasks: 8 executed`，新增一个文件与此处多处修改全部真编译通过。
- 警告仍只有既有三条，无新增：`MainActivity.kt:1144` `Slider` 弃用、`LinkSession.kt:652` `ExperimentalCoroutinesApi` opt-in、`NotifHaptics.kt:58` `vibrate` 弃用。
- 过程中修掉一处自身编译错误：`BatteryAlert` 起初 import `com.duallink.app.proto.JsonFlat`（实际包路径是 `com.duallink.proto`），`ModuleHost.context` 是 `Context?` 而呈现函数签名是 `Context`，两处都改掉后编译通过。
- 阈值档位由纯数字改为带 `%` 的字面（`10%`…`50%`）后，再跑一次 `assembleDebug`：`BUILD SUCCESSFUL in 2s`，`38 actionable tasks: 4 executed, 34 up-to-date`，`compileDebugKotlin` 真实执行且无新增警告。

### 边界与未做
- **不做后台巡检**：判定只在「界面在刷 / 链路刚连 / 对端来问」这三个时机发生。App 进程被系统冻结或长时间无界面交互时，本机掉电不会立刻发帧。要补这条得动 `LinkService` 加周期性任务，属于链路核心改动，本轮按「一次只做一个模块阶段」的约定没有做。
- 未接通知点击跳转（点击只 `autoCancel`），未做提醒历史列表，`lastAlert` 目前只写不画。
- 未做「提醒间隔节流」以外的静音时段（免打扰联动），未做阈值两端对齐校验（各存各的档位，语义上不冲突）。
- 未改 `AndroidManifest.xml`，未动只读 gradle/wrapper，未新增依赖，未扩 `ModuleRenderer` 控件类型，未删除任何既有逻辑。
- 未 commit（按要求只到「编译 + 记录」为止）。


## UI 改造：胶囊底栏「设置」页 + 二级页容器变换（2026-12-14，提交 `1a3004b`）

> 本章为 2026-12-15 补写。代码已于 12-14 提交（`1a3004b`），当时未落 CHANGES 记录；本章按该提交的真实 diff 追记，不含新代码。

### 底栏改为浮动胶囊四页签

- 新增 `FloatingPillNavBar` / `PillNavItem`，页签从三个扩到四个：**主页 / 日志 / 模块 / 设置**（`rememberVectorPainter(Icons.Filled.Settings)`）。
- 指示器跟随拖拽时用「追赶」缓动：`catchUp = max(CatchUpDistance, 4f * abs(drag.gap0))`，位移按 `drag.gap0 * exp(-abs(f - f0) / catchUp)` 衰减，跨页拖动不会瞬移；选中项与指示器各有 `animateFloatAsState` 缩放。
- 阴影 `shadow(elevation = 6.dp, shape = capsuleShape, clip = false)` —— clip 必须关掉，滑块才能完整弹到胶囊轮廓外；缩放放在 `clip` 之前，圆角底连同裁剪一起缩放。

### 四页预渲染在同一层，非当前页只「停放」不销毁

- 新增常量 `ParkedPageOffsetPx = -100_000`：非当前 tab 的页面用 `Modifier.offset` 挪到屏幕外停放，而不是从组合里移除。
- 效果是切页不重建：主页滚动位置、连接状态、日志滚动态都保留；代价是四页同时常驻组合（内存换体验，属于有意取舍）。
- 日志页滚动条改由 `LogAutoScroll` / `GatedLogPane` 管理，只在被选中的 tab 里跑自动滚动。

### 二级页改容器变换（从卡片长到整屏）

- 新增 `ExpandablePage` / `ExpandBackdrop` / `rememberExpandProgress` / `smoothRange`：二级页从被点击的那张卡片位置带圆角扩展到整屏，返回时原路缩回。
- `ExpandBackdrop` 三件套叠在下层：先铺背景矩形（`alpha = smoothRange(p, 0f, 0.4f)`）、再叠 `BlurEffect(radius, radius, TileMode.Clamp)`（`radius = 12.dp * smoothRange(p, 0f, 0.7f)`）、最后压一层 `Color.Black`（`0.3f * smoothRange(p, 0f, 0.7f)`）做压暗；三段的进度区间不同，避免模糊与压暗同步到位显得生硬。
- 三处二级页统一接入：模块详情（`moduleProgress`）、消息同步应用白名单（`whitelistProgress`）、权限引导（`guideProgress`）。

### 返回语义

- 系统返回手势与返回键不再直接退出应用：`ModuleDetailBackHandler` 与白名单 / 引导两处 `BackHandler(enabled = ... && !closing)` 先置 `closing = true` 触发收起动画，动画结束后才真正离开该层。

### 设置页收纳与「连接」卡调整

- 新增 `SettingsPane`：把原先堆在主页的**保活**、**省电设置（按 ROM）**、**兼容性自检（含复制报告）**三块整体挪进设置页，上下顺序照旧（保活文案里「去下面的省电设置里点一下」仍然指向正确位置）。理由：三块都是低频、排查时才看的诊断项，不占主页首屏。
- 「对端绑定」从主页独立区块挪进「连接」卡，标题改 `titleSmall`。
- 兼容性报告复制仍走 `ClipboardManager.setPrimaryClip`，与下节的调试探针无关（一个是用户主动点的功能，一个是 debug 注入）。

### 新增通用件

| 文件 | 新增 |
| --- | --- |
| `ui/components/Cards.kt` | `SectionCard`（带标题的区块卡） |
| `ui/components/Tags.kt` | `StatusTag` + `enum class TagTone { NEUTRAL, POSITIVE, WARNING, ERROR }` |
| `ui/theme/Theme.kt` | `object Spacing`（`page` / `pageTop` / `pageBottom` / `card` / `gap` / `inner` / `tight` / `iconText`） |
| `res/drawable/` | `ic_apps` / `ic_battery` / `ic_battery_charging` / `ic_music_note` / `ic_shield` / `ic_swap_horiz` |

改动规模：13 个文件，+1563 / −537。

### 验证

- 2026-12-15 补跑 `./gradlew :app:compileDebugKotlin --rerun-tasks`：`BUILD SUCCESSFUL in 15s`，`8 actionable tasks: 8 executed`，真编译通过。
- 警告仍只有既有三条，无新增：`MainActivity.kt:1139` `Slider` 弃用、`LinkSession.kt:652` `ExperimentalCoroutinesApi` opt-in、`NotifHaptics.kt:58` `vibrate` 弃用。
- 未改 `AndroidManifest.xml`，未动只读 gradle / wrapper，未新增依赖。

### 边界

- 四页常驻是这套「停放」方案的固有代价，后续若日志页或模块页变重（例如加图表动画），需要重新评估是否改为按需组合。
- 容器变换只做了缩放 + 圆角 + 模糊压暗三层，没做共享元素级别的形变（卡片内部内容不做逐元素过渡）。


## 调试工具：剪贴板 AppOps 探针 `clipfg` / `clipbg` / `clipread` / `clipbgr`（2026-12-15）

为回答「定案 API 37 上 `READ_CLIPBOARD` / `WRITE_CLIPBOARD` 的 `mode=foreground` 到底挡不挡得住本应用」，在 `LinkService` 加了一组只跑 debug 包的探针。结论已写入安全文档 §7.3 **K-14**，本章只记实现。

### 实现

- `LinkService` 新增 `private val clipProbe = Handler(Looper.getMainLooper())` 与 `probeClipboard(delayMs: Long, tag: String, readOnly: Boolean)`。
- 四个用例经既有 `debug_inject` 通道触发，在 `LinkService` 里就地分发（不占 `LinkSession.injectAttack` 的用例枚举，探针不经过链路、不需要会话来建立）：

| kind | 行为 |
| --- | --- |
| `clipfg` | 前台写（`delayMs = 0`） |
| `clipbg` | 后台写（排程 6000ms，期间回桌面） |
| `clipread` | 前台回读 |
| `clipbgr` | 后台回读（排程 6000ms） |

- **写与读必须分次判定**：两个 op 都是 `mode=foreground`，若后台写完立刻回读，「读不到」会被误判成「写不进」。因此写用例只写不读，回读用例单独发起，靠 marker `DLCLIP-<tag>-<ts>` 比对。
- 探针不复用旧栅栏：`isDebuggable()` 判定仍在最外层，release 收到 `debug_inject` 依然只打一行「调试注入已被忽略」，不执行任何写入。

### 实测结果（2026-12-15，Xiaomi 17 Max / HyperOS / API 37，debug 包）

| 用例 | 结果 | 判据 |
| --- | --- | --- |
| 前台写 → 前台读 | 一致（`DLCLIP-clipfg-…`） | 对照组，证明代码路径与回读机制有效 |
| 后台写 → 前台读 | 读到后台写入的 marker | `WRITE_CLIPBOARD` 后台生效 |
| 后台读 | `getPrimaryClip()` 返回 null，`runCatching` 无异常 | `READ_CLIPBOARD` 后台被拒，形态是静默返回空 |

平台佐证：`dumpsys appops` 显示两个 op 全局默认 `mode=foreground`；`com.milink.service`（小米互联）对两 op 显式 `allow` 且事件状态出现 `fgsvc`。**本应用后台能写的原因推断为持有 `connectedDevice` 前台服务、被 AppOps 计入前台态，该推断未做「关掉 FGS 后重测」的对照。**

同时修正一条此前误判：曾按 AOSP 文档认定「Android 14+ 后台 `setPrimaryClip` 被静默忽略」，本机实测不成立。**平台文档结论不能替代真机验证。**

### 对功能规划的影响

- 后台读被拒意味着剪贴板同步**不可能**做成「在别的 App 里复制、DualLink 自动捕获」——`OnPrimaryClipChangedListener` 回调能收到（回调本身不是读操作），但回调里读出的内容是空。
- 可行形态只有**「手动拉取、自动落地」**：发送方在 DualLink 前台点一下（此刻可读）→ 帧发出 → 接收方后台直接写入（已实测生效）。
- 因后台写入无需任何用户交互，剪贴板同步被定性为「用户无法察觉的注入面」，已作为**立项前置阻塞项**写入安全文档 K-14：上线前必须交付 `FLAG_ENCRYPTED` 的真正实现、ECDH 会话密钥协商、接收端需一次确认、敏感内容过滤、帧内 TTL。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL in 1s`，`38 actionable tasks: 38 up-to-date`。
- 为排除「任务被跳过」的误判，追加 `./gradlew :app:compileDebugKotlin --rerun-tasks`：`BUILD SUCCESSFUL in 15s`，`8 actionable tasks: 8 executed`，探针代码真编译通过，无新增警告。

### 边界与未做

- 未改 `send()`、未改帧格式 / `Paths`、未改 `AndroidManifest.xml`、未动只读 gradle / wrapper、未新增依赖。
- 未做「关闭前台服务后重测」的对照，后台写生效的归因仍是推断。
- 探针只存在于 debug 路径；`clipProbe` 与 `probeClipboard` 会随代码保留，调用点由 `isDebuggable()` 约束。
- 定案 API 37 的 AppOps 行为可能随 ROM 版本变化，换机或系统大版本升级后需重测。

## 功能追加 #18：剪贴板同步 P2（QS 磁贴 / 通知按钮 → 透明页抓取）（2026-12-15，未提交）

### 为什么是这个形态

AOSP `ClipboardService.clipboardAccessAllowed()` 里读侧要过两道门（签名权限 / 默认输入法 / 焦点窗口 / SystemUI / ContentCapture / 设备所有者之一，再过 AppOps），写侧源码注释写明 `Writing is allowed without focus`。所以「别的 App 里复制、这边自动捕获」普通应用做不到，能做的只有**手动拉取**：用户发令那一刻必须有一个**有焦点窗口的 Activity** 去读，读完立刻退出。

本提交只落地 P2：**用户下拉面板点磁贴 / 点常驻通知上的按钮 → 拉起一张无 UI 的透明页 → 透明页拿到焦点后读本机剪贴板 → 发 `/clip/text` → 自己结束**。读的瞬间系统会给「已粘贴」提示，属半自动，用户可感知。Shizuku（S2 user service）按用户要求延后。

### 实现

- `core-proto/.../Paths.kt`：新增 `CLIP_TEXT = "/clip/text"`，body 为 `{"v":1,"ts":毫秒,"len":字符数,"text":"..."}`。
- `app/clip/ClipGuard.kt`（新）：链路前的敏感内容闸门，纯 Kotlin 无 Android 依赖，便于单测。拒绝项：空白、超过 64K 字符、凭据关键字（`otpauth://`、`otpauth-migration://`、`-----begin`、`ssh-rsa`、`password=`、`passwd=`、`access_token`、`refresh_token`、`client_secret`、`api_key`）、Luhn 通过的 13~19 位数字、PEM/JWT 形态、40 位以上且大小写数字混排的长令牌。另附 K-14 要求的时效闸门 `isFresh()`：`TTL_MS = 5 分钟`、`FUTURE_SKEW_MS = 1 分钟`。
- `app/clip/ClipSync.kt`（新）：发送 + 接收。发送构造上述 JSON 走 `session.sendText`，**日志只记字数和长度，不落内容**。接收先过 `ClipGuard`，再过 `isFresh`（过期 / 未来时间戳直接丢，连通知都不挂，避免诱导误确认），然后**只挂待确认通知**（channel `duallink_clip`，id 2001），用户点确认才 `setPrimaryClip` 写入；点确认时再校验一次时效，过期就丢弃并 Toast 提示。
- `app/clip/ClipGrabActivity.kt`（新）：透明无 UI 抓取页。`onWindowFocusChanged` 拿到焦点就跑一次，另有 300ms 兜底定时；`done` 一次性闸门防止重复发送；发完 `finish()` 且禁用动画。
- `app/clip/ClipTileService.kt`（新）：QS 磁贴，label「同步剪贴板」，图标复用 `ic_content_copy`，连接态 ACTIVE、否则 INACTIVE；点击拉起抓取页（Android 14+ 走 `startActivityAndCollapse(PendingIntent)` 重载）。
- `app/link/LinkHub.kt`：`frameRoutes` 登记 `Paths.CLIP_TEXT to ::routeClipText`，新增 `routeClipText` 只做 JSON 解析后转 `ClipSync.onIncoming`，异常只记日志不外抛。
- `app/link/LinkService.kt`：新增 `ACTION_APPLY_CLIP`（只由待确认通知投递，用户点了才进得来）；`onStartCommand` 增加该分支；常驻通知追加 action「发送剪贴板」，拉起抓取页。
- `AndroidManifest.xml`：注册 `.clip.ClipGrabActivity`（透明主题、`noHistory`、`excludeFromRecents`、`exported`）与 `.clip.ClipTileService`（`BIND_QUICK_SETTINGS_TILE` + `QS_TILE` intent-filter）。未触碰任何第三方 SDK 的 permission / provider / service。
- `app/src/test/.../ClipGuardTest.kt`（新）：12 个用例覆盖闸门与 TTL 边界。

### 安全口径（对应安全文档 K-14）

- 「接收端默认用户确认」：已落地，写剪贴板必须用户点通知。
- 「敏感内容过滤」：已落地，见 `ClipGuard`，双端都会过滤（发送前拦一次，接收后再拦一次）。
- 「帧内时间戳与 TTL」：已落地，5 分钟 + 1 分钟时钟偏移。
- 尚未交付：`FLAG_ENCRYPTED` 真正实现、ECDH 会话密钥协商。即当前帧依赖既有链路保护，K-14 仍不能整体勾掉。

### 真机验证（两台，均为 debug 包）

- 发送：PJZ110 触发抓取页 → 日志 `→ 已发送剪贴板 28 字`；REDMI Note 12 Turbo → `← 收到对端剪贴板 28 字，已挂通知等用户确认`；点通知后 `已把对端剪贴板（28 字）写入本机剪贴板`，写入生效。
- 反向（Note 12 Turbo → PJZ110）同样走通；改动 TTL 后复测 17 字仍走通。
- 拦截：剪贴板内容为 `password=hunter2abc` 时 → `剪贴板同步已拦截：内容含疑似凭据（password=）`，对端无任何帧。
- 磁贴：Note 12 Turbo 经 `cmd statusbar add-tile` 后出现在面板首位；PJZ110（ColorOS 系）该命令不生效，需用户在编辑面板里手动添加。
- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`；`./gradlew :app:compileDebugKotlin --rerun-tasks` 无新增警告（仍只有 `MainActivity.kt:1139` Slider、`LinkSession.kt:652` opt-in、`NotifHaptics.kt:58` vibrate 三条既有警告）。
- `./gradlew :app:testDebugUnitTest --tests com.duallink.app.clip.ClipGuardTest`：`tests="12" failures="0" errors="0"`。

### 边界与未做

- 不做 Shizuku、不改默认输入法、不申请 root，均为下一阶段再议。
- 未做「剪贴板同步」的 UI 开关与说明页，当前入口只有 QS 磁贴与常驻通知按钮。（已由下方 #19 补齐：模块开关 + 说明页）
- 图片 / 富文本剪贴板未支持，只处理 `text/plain`；`content://` URI 型剪贴板内容按「无文本」处理。
- 未提交、未推送，等用户 commit。

---

## 功能追加 #19：剪贴板同步的模块开关与说明页（2026-12-15，未提交）

把 #18 的 P2 剪贴板从「一套独立入口 + 宿主静态路由」收进模块体系，补齐模块开关与说明页。

### 改动

- `module/DualLinkModule.kt`：新增 `ModuleAbout` / `ModuleAboutSection` 说明声明；`DualLinkModule.about`（默认 null，不声明就没有说明页入口）；新增可选回调接口 `ModuleSwitchAware`、`ModuleSettingAware`。
- 新增 `module/builtin/ClipModule.kt`：模块 id `clip_sync`，名称「剪贴板同步」，版本 `1.0.0`；声明 3 个设置项（常驻通知按钮 / 接收有效期 1·5·15 分钟 / 凭据过滤）与 4 段说明（怎么用 / 为什么不能自动同步 / 安全与隐私 / 关闭这个模块会怎样）；`frames()` 处理 `/m/clip_sync/text`，`legacyPaths` 认领 `/clip/text`。
- `module/ModuleRegistry.kt`：内置工厂加入 `ClipModule`；`setEnabled` 落盘后按 `ModuleSwitchAware` 广播一次；新增 `notifySettingChanged`（设置落盘后通知模块）。
- `ui/ModuleAboutScreen.kt`（新增）：说明页，只渲染模块声明的文案，宿主不写死内容；系统返回键由页内 `BackHandler` 先接管。
- `ui/ModuleDetailScreen.kt`：基本信息卡新增「使用说明 · 查看」入口（仅模块声明了 about 时出现）；说明页作为详情页下一层渲染，返回只退一层；设置写入后调用 `ModuleRegistry.notifySettingChanged`。
- `clip/ClipEntrances.kt`（新增）：`refreshAll` 刷 QS 磁贴与常驻通知，供启停/设置变更后同步系统侧入口。
- 开关口径统一：磁贴 `onClick` / `refresh`、`ClipSync.grabAndSend`、`send`、`onIncoming`、`applyPending`、常驻通知按钮全部读同一个 `clip_sync` 启用状态与模块设置。
- 停用即撤销待确认通知（`ClipSync.clearPending`）：否则「模块已关、通知仍能把对端内容写进剪贴板」。
- `LinkHub` 移除 `Paths.CLIP_TEXT` 静态路由与 `routeClipText`，`/clip/text` 改由模块 `legacyPaths` 认领——否则宿主静态表先命中，模块开关对接收侧不生效。
- `ClipGuard.check/isFresh` 增加 `filterSensitive` / `ttlMs` 参数（默认值与改造前一致），长度与空内容校验始终生效，`filterSensitive=false` 只跳过凭据规则。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`。
- `./gradlew :app:compileDebugKotlin --rerun-tasks`：无新增警告（仍只有 `MainActivity.kt:1139` Slider、`LinkSession.kt:652` opt-in、`NotifHaptics.kt:58` vibrate 三条既有警告）。
- `./gradlew :app:testDebugUnitTest --tests com.duallink.app.clip.ClipGuardTest`：`tests="12" failures="0" errors="0"`。
- 双机真机回归（PJZ110 + Note 12 Turbo，均覆盖安装）：模块列表出现「剪贴板同步 v1.0.0｜内置｜clip_sync」；详情页「使用说明 · 查看」入口可进说明页，返回键只退一层；关掉「启用模块」后设置项保留并提示「模块已停用」、`module_disabled` 含 `clip_sync`。
- 磁贴随开关切换：开 `state=ACTIVE` 副标题「点一下发送本机剪贴板」，关 `state=INACTIVE` 副标题「模块已关闭」。
- 首轮回归发现「关掉模块后常驻通知仍留『发送剪贴板』按钮」，已在 `LinkService.goForeground` 补判 `ModuleRegistry.isEnabled`；复测两台均随开关显隐。

### 边界

- 仍是 P2 手动触发语义：不做后台自动捕获、不引入 Shizuku、不改默认输入法。
- 未提交、未推送，等用户 commit。

## 缺陷修复 #20：透明抓取页吃触摸、读剪贴板过早判失败（2026-12-15，未提交）

#19 之后暴露两个回归：页面滑动「划了没反应，得划两三次」；按磁贴/通知按钮「识别不了剪贴板」。

### 根因（真机日志取证，不是推测）

- 读剪贴板过早：`am start` 拉起 `ClipGrabActivity` 后，`14:11:32.520` 首帧画出、`14:11:32.588` 就收到 `onWindowFocusChanged(true)` 并读剪贴板、`14:11:32.596` 结束——中间只有 76ms。`onWindowFocusChanged(true)` 早于系统侧 `focusedWindow` 真正切到本窗口，那一刻 `getPrimaryClip()` 仍是静默 null，旧实现「读一次就判失败」，于是绝大多数点击都提示「剪贴板为空或不可读」。
- 吃触摸：该页是全屏（`fillxfill`）且默认可触摸的窗口，存活期间所有滑动/点击都落在它身上，用户表现为一次手势无效。窗口期越长越明显，而默认 Activity 切换还带 `FROM_STYLE` 全屏过渡动画，进一步拉长了这段打断。

### 改动

- `clip/ClipGrabActivity.kt`：
  - 窗口加 `FLAG_NOT_TOUCHABLE`：透明页只为拿焦点，触摸必须穿透到下层应用。实测该 flag 不影响获焦——探测期间 `dumpsys input` 的 `FocusedWindows` 与 `dumpsys window` 的 `mCurrentFocus` 都是 `ClipGrabActivity`。
  - `windowAnimations = 0` 关掉 Activity 切换动画；背景强制 `ColorDrawable(TRANSPARENT)`。
  - 读取改为「焦点到了就探、读不到再等 120ms 重探」，最多 6 次（首探 250ms 起，约 850ms 上限）；另加 1.6s 硬超时，任何路径都不许这页长留。
  - 只有「记录到内容」才结束；`finished` 闸门保证不会重复发送。
- `clip/ClipSync.kt`：`Outcome` 增加 `retryable`——只有「此刻读不到」可重试，模块停用 / 链路断开 / 内容被拦为终态；空剪贴板、空文本标记可重试，日志补 `hasPrimaryClip`。实测该字段同样受 focus 门限制（剪贴板明明有内容仍返回 false），因此注释写明它不能作为提前结束的依据。

### 验证

- `./gradlew :app:assembleDebug`：`BUILD SUCCESSFUL`；`ClipGuardTest` 12 项通过。
- 窗口属性取证：`mAttrs` 含 `fl=NOT_TOUCHABLE`、`wanim=0`、`fmt=TRANSPARENT`。
- 重试链路取证（Note 12 Turbo）：`14:43:54.215`、`14:43:54.336` 两次「剪贴板读取被拒」，`14:43:54.458` 即「→ 已发送剪贴板 7 字」——正是旧实现会失败的时刻。
- 双机端到端（PJZ110 + Note 12 Turbo）：复制文本 → 磁贴发送 → 对端弹出「收到对端剪贴板（N 字）」且正文一致，双向各一轮均成功；两台主页、详情页、说明页均一次滑动即滚动，无「滑几次才动」；crash 日志为空。

### 边界

- 焦点仍在透明页那一瞬间开始滑动手势，仍可能被系统取消一次（输入焦点切换的固有行为），但已不再吞掉整段手势。
- 剪贴板本身为空时，会在约 850ms 后提示「剪贴板为空或不可读」，不再秒退。
- 未提交、未推送。

## 功能追加 #21：剪贴板接收端改为「收到即自动写入」（2026-12-15，未提交）

用户确认选择「直接自动写入」：对端片段到达后直接写进本机剪贴板，不再挂确认通知等点按。
明确不放开的两条：凭据过滤命中、时间戳过期 —— 这两类仍然拒收、不写入，只挂一条「未写入」提示。

### 改动

- `clip/ClipPolicy.kt`（新增）：把「过滤 → 时效 → 两种写入模式分岔」抽成纯函数 `ClipPolicy.decide`，返回 `Write` / `Stage` / `Reject` 三态。抽出来的目的是让这段判断脱离 Context 与 NotificationManager，能在 JVM 单测里钉死每种走向；同时保证闸门顺序固定 —— 凭据与时效都在分岔之前，自动模式不存在「跳过检查」的分支。
- `clip/ClipSync.kt`：
  - `onIncoming` 改为调用 `ClipPolicy.decide` 后按三态产生副作用：`Write` → `writeClipboard`；`Stage` → 原 `pending` + 确认通知；`Reject` → 日志 + 拒收提示。
  - 新增 `writeClipboard(ctx, text)`：`ClipboardManager.setPrimaryClip` 包 `runCatching`，失败返回 false 并记原因，由调用方决定提示方式。
  - 自动写入成功时若内存里还留着旧的 `pending`，顺手 `clearPending`：兜住「关掉再打开自动写入」的残留通知，否则它还能把上一段内容再写一次、盖掉刚写入的这段。
  - 新增独立拒收渠道 `CH_ID_REJECT` + 通知 `NOTIF_ID_REJECT=2002`，`notifyRejected(ctx, reason)` 只做告知：不带 contentIntent、不写 `pending`，拒收内容在通知栏不留任何「再点一下就能写进去」的入口。
  - 顶部注释、`pending` 注释、通知渠道描述、日志文案同步改为「默认收到即写」口径。
- `module/builtin/ClipModule.kt`：
  - 新增设置项 `KEY_AUTO_APPLY="auto_apply"`「收到对端剪贴板立即写入」，`SWITCH`，`defaultValue="true"`，声明式渲染自动出现在模块详情页，无需改 UI。
  - 新增 `autoApplyEnabled(ctx)`；`onSettingChanged` 不需要为新开关做刷新（下一帧读取时生效），已在注释里写明。
  - 说明页重写：summary 改为「接收端默认收到即写、不再需要点确认」；步骤 4 改为「直接写进剪贴板，不弹确认通知」、步骤 5 说明关掉开关的退路；新增「接收端怎么写进去」一节，写明无感知覆盖风险与关闭方式；安全与隐私补「自动模式同样受凭据/时效约束，命中只挂未写入提示」。TTL 设置项 summary 同步改为「不再写入 + 挂未写入提示」。
- `link/LinkService.kt`：`ACTION_APPLY_CLIP` 注释改为「仅通知确认模式使用，默认自动写入不走这里」。
- `link/LinkHub.kt`：`/clip/text` 迁移处的旧注释（「收到只挂待确认通知」）同步为新语义。
- `clip/ClipPolicyTest.kt`（新增，11 例）：覆盖自动写入、通知确认暂存、凭据命中在自动模式仍拒收、关闭凭据过滤后放行、空内容/关闭过滤仍拒收、过期帧拒收且原因含有效期、`ts == now - ttl` 边界可写入、未来时间戳拒收、确认模式同样拒收过期帧、超长两种模式都拒收。

### 验证

- `./gradlew :app:assembleDebug`：`BUILD SUCCESSFUL in 2s`（`compileDebugKotlin` 已随单测任务编译通过）。
- `./gradlew :app:testDebugUnitTest --tests "com.duallink.app.clip.*"`：`ClipGuardTest tests=12 failures=0 errors=0`、`ClipPolicyTest tests=11 failures=0 errors=0`。

### 边界

- 自动写入是无感知的：对端一发就会覆盖本机当前剪贴板，不给任何提示（成功与否只进日志页）。这是用户选定方案的既定代价，退路是关掉该开关。
- 通知权限被拒时拒收提示发不出去，只剩日志一行；自动写入本身不依赖通知权限，仍会正常写入。
- 剪贴板「读取」侧的门限没有变：发送仍必须由磁贴/通知按钮拉起焦点，本条目不涉及后台自动捕获。
- 未接真机回归（双机端到端待用户执行），未提交、未推送。

## 功能追加 #22：发送剪贴板入口读完即退回原应用（2026-12-15，未提交）

用户反馈「点复制剪贴板按钮会跳到 DualLink 软件」。根因不是透明页有界面，而是它当时和主界面
挤在同一个任务里：默认 taskAffinity 是包名，新加的 NEW_TASK 只是「把整个 DualLink 任务搬到前台」，
透明页 finish 之后露出来的是它下面的 MainActivity。改成独占任务后，透明页结束即销毁任务，
系统直接退回用户触发前的那个应用。

### 改动

- `AndroidManifest.xml`：`ClipGrabActivity` 增加 `android:taskAffinity="com.duallink.app.clipgrab"`，
  与主界面的默认亲和性（包名）分开；`excludeFromRecents` / `noHistory` / 半透明主题保持不变。
- `clip/ClipEntrances.kt`：新增 `grabIntent(ctx)` 与 `grabPendingIntent(ctx, requestCode)`，
  统一 `NEW_TASK | NO_ANIMATION | EXCLUDE_FROM_RECENTS` 三个 flag。此前磁贴与通知按钮各自拼 Intent，
  flag 一旦走偏就是「一边正常、一边跳界面」，现在只剩一份。
- `clip/ClipTileService.kt`：`onClick` 改走 `ClipEntrances.grabIntent` / `grabPendingIntent`（请求码 1），
  删掉本地重复的 PendingIntent 构造与不再使用的 `PendingIntent` / `Intent` 导入。
- `link/LinkService.kt`：常驻通知「发送剪贴板」按钮改走 `ClipEntrances.grabPendingIntent`（请求码 2），
  两个入口用不同请求码，避免 PendingIntent 按「同 component + 同请求码」被判成同一个对象互相覆盖；
  新增 `REQUEST_CODE_CLIP`，`ClipGrabActivity` 导入改为 `ClipEntrances`。
- `clip/ClipGrabActivity.kt`：收尾 `finish()` → `finishAndRemoveTask()`。任务里只有这一页，
  连任务一起撤掉才不会留空任务与任务快照（个别 ROM 上就是「残影」）。

### 验证

- `./gradlew :app:assembleDebug`：`BUILD SUCCESSFUL`。
- 新包内容核对（直接读 APK）：`AndroidManifest.xml` 内含 `com.duallink.app.clipgrab`；
  dex 内 `finishAndRemoveTask` 命中 1 处、`grabIntent` 3 处、`grabPendingIntent` 2 处。
- 真机取证（备份机 2edfbb59 / PJZ110，主力机 192.168.1.145:34205 / byron，均为覆盖安装后实测）：
  - 主界面任务与透明页任务 taskId 不同（609 vs 616；7428 vs 7450），
    透明页任务段 `A=…:com.duallink.app.clipgrab`、`translucent=true sz=1`。
  - 拉起前栈顶是 `com.android.settings`；拉起瞬间栈顶是 `ClipGrabActivity`；
    约 2 秒后栈顶回到 `com.android.settings`，不是 `com.duallink.app/.MainActivity`，透明页任务已消失。
  - `dumpsys activity recents` 中无 ClipGrab 任务命中，最近任务里只有 DualLink 主任务。

### 边界

- 任务切换本身仍是系统行为：极慢的 ROM 上可能看到一帧从系统设置到透明页的过渡，
  已用 `NO_ANIMATION` + 窗口 `windowAnimations=0` 压到最小，但做不到零帧。
- 发送结果仍用 Toast 反馈（`ClipSync.Outcome.message`），Toast 是系统窗口，不会把应用带到前台。
- 用户点按钮时 DualLink 主界面本来就在前台，退回的自然是主界面，这种情况不视为异常。
- versionName / versionCode 未变（1.1-beta8 / 9），靠 lastUpdateTime 区分是否为新包。
- 未提交、未推送。


## 2026-12-15 剪贴板接收端跨 ROM 兜底：回读校验 + 透明页补写 + 通知降级

### 背景

上一轮排查确认：对端发送成功、帧也送达，但接收端在 ColorOS 17（备份机 PJZ110）后台被系统静默拦下写入
（`AppOpsServiceExtImpl: eval write clipboard code foreground: uid=10371; foreground= false`、
`ClipboardService: clipboardAccessAllowed: op=30 result=false`）。旧 `writeClipboard()` 只看
`setPrimaryClip` 是否抛异常，拦截时不抛异常，于是误报「已自动写入」。剪贴板内容实际仍是旧文本。

### 改动

- `clip/ClipSync.kt`
  - `writeAndVerify()`：写入后回读比对，只有内容一致才返回 `VERIFIED`；服务缺失返回 `UNAVAILABLE`；
    其余 `UNVERIFIED`。成功日志改为「已确认写入本机剪贴板 N 字（直接写入，回读一致）」。
  - `writeObserved()`：直接写入的强化版，额外挂 `OnPrimaryClipChangedListener` 观察 350ms。
    收到系统变更回调即判定写入被系统接收（后台回读受限时不再把写成功误判成失败）。
  - `onIncoming()`：`Write` 分支先 `writeObserved()`；`VERIFIED` 才记成功并清 pending，
    `UNVERIFIED` 转 `fallbackToFocusPage()`，`UNAVAILABLE` 走拒收提示。
  - `fallbackToFocusPage()`：置 pending 后拉起 `ClipApplyActivity`（`userTap=false`，静默），
    并挂 3s 看门狗；透明页没回来就 `degradeToNotice()`。
  - `applyPendingInForeground()` / `onApplyFinished()`：透明页在前台写入，TTL 与凭据口径再校验一次；
    成功后撤通知，失败按是否用户点击区分反馈。
  - 降级通知文案中性化：标题「对端剪贴板已到达，未确认写入（N 字）」，
    正文「后台写入没能确认（系统可能拦下了）。粘贴不到就点「写入本机剪贴板」」——
    后台读不到剪贴板不等于没写进去，不能把成功误报成失败。
- `clip/ClipApplyActivity.kt`（新增）：透明、不可触摸、无动画的前台写入页，
  拿焦点后写入并回读，最多重试 6 次、硬超时 1600ms，结束 `finishAndRemoveTask()`。
- `clip/ClipEntrances.kt`：新增 `applyIntent()/applyPendingIntent()`，`REQUEST_CODE_APPLY=3`。
- `AndroidManifest.xml`：注册 `.clip.ClipApplyActivity`（`exported=false`、`noHistory`、
  `excludeFromRecents`、独立 `taskAffinity=com.duallink.app.clipapply`、透明主题）。
- `clip/ClipModule.kt`、`link/LinkService.kt`：说明页与注释同步去掉「写侧不需要焦点」的旧假设。
- 凭据过滤与 TTL 校验口径未放宽（`ClipPolicy` 分岔逻辑未动）。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`。
- 双机覆盖安装同一 `app-debug.apk`：`2edfbb59`（PJZ110 / ColorOS 17）、`9e1d07a6`（2605EPN8EC / HyperOS 4.0）。
- 场景一 主力机 → 备份机（ColorOS）后台接收：直接写入回读不一致 → 透明页自动拉起被
  `Background activity launch blocked!` + `BAL_BLOCK result code=102` 拦下 → 降级通知；
  手动点通知后透明页抢到焦点，日志「已把对端剪贴板（19 字）写入本机剪贴板（回读一致）」、
  「← 透明页补写成功」，备份机粘贴读回 `DLCLICK-VERIFY-2001`，与发送端一致。
- 场景二 备份机 → 主力机（HyperOS）后台接收：剪贴板粘贴读回 `DLREV2-2030`，与发送端一致；
  日志如实记「未收到剪贴板变更回调、回读也不一致，本次写入未确认」，未再误报成功。
- 判定口径一律以「粘贴读回文本 == 发送文本」为准，日志与通知不作为成功依据。

### 边界

- Android 14+ / ColorOS 的后台 Activity 启动限制（BAL）是系统行为，应用侧无法绕过；
  后台自动拉起透明页在 ColorOS 上必然被拦，该机器只能走「点击通知写入」。
- HyperOS 后台写剪贴板实际成功，但系统既不派发变更回调也不允许回读，应用侧无法区分
  「写成功但读不到」与「被拦没写」，因此统一按「未确认」处理并挂中性提示，
  宁可多一条提示，也不能误报成功。
- 后续可优化方向：申请「显示在其他应用上层」权限，使进程被判为可见，
  后台读取/写入成功率可能一并提升（需先确认权限声明与用户授权流程）。
- versionName / versionCode 未变（1.1-beta8 / 9），靠 lastUpdateTime 区分新旧包。
- 未提交、未推送。


## 2026-12-15 剪贴板「显示在其他应用上层」兼容方案：后台可见性 + 小米系第二道门引导

### 背景

上一轮跨 ROM 三段式兜底实测暴露出判定准确性缺口：HyperOS 4 上后台写入实际成功，但应用侧既收不到剪贴板变更回调、回读也拿不到内容（回读=0 字），只能判为「未确认」；
ColorOS 17 上则连写入都被 AppOps 静默拦下。两条系统门（`op=30` 写、`op=29` 读）的判定依据是「调用进程有没有可见窗口」，
后台进程天然过不去，于是判定结果与实际写入无法对齐。本轮改用「显示在其他应用上层」提升进程可见性，让后台回读有机会通过。

### 改动

- `AndroidManifest.xml`：声明 `android.permission.SYSTEM_ALERT_WINDOW`，注释写明用途（仅提升后台可见性，不授权仍走三段式兜底）。
- `rom/OverlayAccess.kt`（新增）：`isGranted()`（`Settings.canDrawOverlays`）、`settingsIntent()`（带包名的悬浮窗授权页，解析不到回退应用详情页）、
  `settingsPendingIntent()`、`openSettings()`、统一日志文案 `label()`；另加 `isMiuiFamily()`、`backgroundStartIntent()` /
  `backgroundStartPendingIntent()`（`miui.intent.action.APP_PERM_EDITOR` 权限编辑页）、`romHint()`。
- `clip/ClipSync.kt`：`writeObserved()` 按授权状态分档等待——未授权 350ms，已授权 600ms 且未收到变更回调时再多等 250ms 复比一次；
  判定口径不变，仍以「回读一致」或「收到系统剪贴板变更回调」为 `VERIFIED`，其余一律 `UNVERIFIED` 并进兜底。
  回读抽为 `readClipBack()`；`onIncoming()` 与降级日志统一带 `OverlayAccess.label()`。
  `notifyPending()` 引导分流：未授权 → 「开启后台可见」按钮跳悬浮窗设置页；已授权但仍失败且是小米系 ROM → 「允许后台弹出界面」按钮跳 MIUI 权限编辑页。
- `module/builtin/ClipModule.kt`：说明页「后台可见与判定准确性」补充小米系第二道门（后台弹出界面）的要求与入口。
- 未新增第三方 SDK，未改 `libs.versions.toml`/根 `build.gradle.kts`/`settings.gradle.kts`/wrapper；凭据过滤与 TTL 逻辑未动。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`（EXIT=0）。
- 双机覆盖安装同一 `app-debug.apk`（14156817 bytes，2026-12-15 20:33:44）：`2edfbb59`（PJZ110 / ColorOS 17）、`192.168.1.241:42427`（2605EPN8EC / HyperOS 4.0），两机 `SYSTEM_ALERT_WINDOW: allow`。
- 场景一 主力机 → 备用机（ColorOS）后台接收：直接写入仍判「未确认（回读=0 字，后台可见：已授权）」，透明页自动补写成功 → 「回读一致」，
  粘贴读回内容与发送端一致（`DLOVERLAY-AAAA` 经双向传递后在主力机剪贴板读回一致）。
- 场景二 备用机 → 主力机（HyperOS）后台接收：直接写入判「未确认（回读=0 字，后台可见：已授权）」，透明页补写成功 → 「回读一致」；主力机粘贴读回 `DLOVERLAY-AAAA`，与发送端一致。判定与实际写入一致。
- 未授权回退验证（备用机 `appops set SYSTEM_ALERT_WINDOW deny`）：日志显示「后台受限：未授权」，直接写入未确认 → 透明页补写超时 → 降级「点击写入」通知，未把未确认记成成功；通知 `actions=2`（写入本机剪贴板 + 开启后台可见）。验证后已恢复 `allow`。
- 边界：`ClipApplyActivity` 为 `exported=false`，`adb shell am start` 会被拒（Permission Denial），通知点击写入路径沿用上一轮实测结论，本轮未改动该路径。

### 边界与未做

- 「显示在其他应用上层」在实测两机上都没有让后台**直接**写入/回读通过，收益是让透明页补写路径在 HyperOS 上稳定可拉起（配合 ROM「后台弹出界面」开关放开），
  以及日志能区分「后台受限 / 后台可见」两种失败口径；ColorOS 后台自动弹页仍受 BAL 限制，需先放开 ROM 侧限制后才能自动补写。
- 小米系 ROM 的「后台弹出界面」仍需用户在系统里手动允许，应用只提供跳转入口，不做静默修改（`appops` 改写不在应用职责内）。
- 本次改动未提交、未推送。

## v1.1-beta9（versionCode 10）

音乐控制接上澎湃 OS 超级岛与 ColorOS 胶囊：用「标准媒体通知」镜像对端播放状态，不走厂商私有通道、不申请任何厂商授权。

### 为什么是这条路线

- 澎湃 OS：官方文档「媒体通知接入」明确写「接入媒体通知能力后，将自动上岛」，要求标准 `MediaSession` + `Notification.MediaStyle`；普通焦点通知/岛通知的 `miui.focus.param` 需要运营业务场景与权限开通，本项目不发该私有字段。
- ColorOS：官方流体云 UPK / `MediaUnit` 需要 OPPO 企业开发者认证、授权码与权限审核（7 个工作日），本轮明确放弃申请；改走系统对标准媒体通知的识别，表现为控制中心媒体卡与状态栏胶囊，不向 `oml`/`card-config.json` 写入任何内容。
- 未新增第三方依赖，未改 `gradle/libs.versions.toml`、根 `build.gradle.kts`、`settings.gradle.kts`、wrapper。

### 改动

- 新增 `media/MediaMirror.kt`：把对端 `MediaState` 镜像成本机 `MediaSession`（tag `DualLinkMirror`）+ `Notification.MediaStyle` 通知（渠道 `media_mirror`「对端播放控制」，`category=transport`，固定 id `0x4D50`）。
  - 会话 `Callback` 的 `onPlay/onPause/onStop/onSkipToNext/onSkipToPrevious` 统一回调宿主的 `sendMediaCmd`，即岛上按钮与通知按钮都走既有 `/media/cmd` 链路。
  - 进度按 `receivedAt` 推进，暂停态取对端采样值，避免岛上进度条回跳。
  - 仅在对端确有播放会话时发通知；断链、对端无会话、`release()` 时撤通知并把 `MediaSession` 置非 active（保留对象，避免 ColorOS 媒体卡闪烁）。
  - 类注释写明不做营销/推荐用途，符合小米「必须真实播放场景才可发媒体通知」的使用规范。
- 新增 `res/drawable/ic_play.xml`（此前只有 pause/next/previous）。
- `link/LinkHub.kt`：`init` 里 `MediaMirror.install(...)` 注入指令回调；`routeMediaState` 收到对端状态后 `MediaMirror.sync(...)`；`setState` 由 CONNECTED 掉线时 `MediaMirror.clear(...)`，避免岛上挂着冻结状态且按钮发不出去。
- `AndroidManifest.xml`：注册 `.media.MediaMirrorReceiver`，`exported=false`，只接本应用 `PendingIntent` 的显式广播（防第三方伪造上一首/暂停）。
- `media/MediaBridge.kt`：`rank()` 过滤 `packageName == 本应用` 的会话。

### 两个实测修出来的坑

- **会话回环**：镜像用本应用包名建会话，`getActiveSessions()` 会把它当成本机播放器列进来，`snapshot()` 于是把对端那首歌回推给对端，两端互相镜像成环。实测表现是 PLAY/PAUSE 每秒抖动、岛上歌名来回跳。已按包名在 `rank()` 整条滤掉，并在 `MediaMirror.sync` 加一层「对端报的播放源是本应用就直接吞掉」的防御。
- **Looper 崩溃**：`/media/state` 帧在读循环线程分发，那里没有 Looper，直接 `new MediaSession(...)` 会因 `new Handler(looper)` 抛 NPE（`Attempt to read from field 'android.os.MessageQueue android.os.Looper.mQueue' on a null object reference`），把整条链路打断成 16s 重连循环。已把创建/更新/撤销全部 post 到主线程，`MediaSession` 的 callback handler 也显式传主线程 Handler。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`（EXIT=0）。
- 双机覆盖安装同一 `app-debug.apk`：`9e1d07a6`（2605EPN8EC / HyperOS 4.0，`persist.sys.feature.island=1`、`notification_focus_protocol=3`）、`2edfbb59`（PJZ110 / ColorOS 17）。
- 链路：两端启动后正常握手，心跳 RTT 81~111ms，无 NPE、无重连循环（修复前为 16s 一次的断开重连）。
- 会话与通知：两端 `dumpsys media_session` 均有 `DualLinkMirror com.duallink.app/DualLinkMirror/…`；通知 `channel=media_mirror`、`category=transport`、`actions=3`。
- 状态同步：对端网易云 PLAYING(position 77138) 时，本端镜像 PLAYING(position 77004)，差值即链路延迟；对端暂停到 165401 时本端同步 165401；恢复播放对端回到 PLAYING。日志不再出现 PAUSE/PLAY 抖动。
- 上岛：播放态下两端桌面截图，HyperOS 状态栏中央出现播放胶囊、ColorOS 中央出现带播放控制与音波的流体云胶囊（暂停态不上岛，符合系统行为）。
- 端到端控制：本机对镜像会话派发 `pause` → 对端播放器真的暂停（position 推进到 165401），再派发 `play` → 对端恢复播放，等价于点岛上的按钮（同一条 `Callback` 路径）。

### 边界与未做

- 岛上只展示「对端正在放什么、并能上一首/暂停/下一首」，不做歌词、不做进度拖动（媒体通知本身不提供 seek 动作）。
- 本机自己也在播放时，会出现「本机媒体卡 + 镜像媒体卡」两张，暂未做互斥开关。
- ColorOS 侧胶囊当前由系统按标准媒体通知渲染，未做展开态的自定义文案，也未申请流体云模板。
- 未提交、未推送。

## 未发布（#25 音量相对 ±1 档）

音乐面板加「−1 / +1」按档调节：调的是对端系统的媒体音量档位，等价于在对端按一下音量键（耳机线控同一条系统路径），每次正好一格。

### 为什么另开动作而不是复用 SET_VOLUME

百分比是跨机型唯一有意义的单位，但落到档位必须四舍五入，两端档位数还不同：15 档机上 `100/15` 取整成 6%，连按 15 次也到不了顶；160 个内部索引的平板上「一格」约 0.6%，用百分比根本表达不出来。所以「相对一格」不能由 UI 算 `当前百分比 + 100/max` 后发绝对命令，必须让对端自己走 `AudioManager.adjustStreamVolume(STREAM_MUSIC, ADJUST_RAISE/ADJUST_LOWER, 0)`。

### 改动

- `core-proto/.../MediaPayload.kt`：`MediaAction` 新增 `VOL_UP`、`VOL_DOWN`；`MediaCmd.value` 语义按动作区分（`SET_VOLUME` 是百分比，`VOL_UP/VOL_DOWN` 是档数）；新增 `isVolume`（三个音量动作都命中，替代到处写 `== SET_VOLUME`）与 `isStep`（是否按档）。
- `media/MediaBridge.kt`：
  - 新增 `adjustVolumeSteps(ctx, steps)`：正数上调、负数下调，逐个 `adjustStreamVolume(..., 0)`（**不带** `FLAG_SHOW_UI`，不在对端屏幕弹音量条）；档数夹在 `MAX_VOLUME_STEPS = 5`；0 档直接返回 false；已在顶/底时系统不报错、音量不变，仍返回 true（与按到头的音量键手感一致，UI 以回推的 `vol` 为准）。
  - `exec()` 的拦截条件从 `== SET_VOLUME` 改为 `isVolume`；`when (action)` 补上两个新分支，保持穷尽。
- `link/LinkHub.kt`：
  - `handleIncomingMediaCmd` 按动作三分流：`SET_VOLUME → setVolumePercent`，`VOL_UP/VOL_DOWN → adjustVolumeSteps`（档数 ≤0 或未带时按 1 档，方向只由动作决定，不信报文里的正负号），其余 `exec`。
  - `sendMediaCmd` 对 `isStep` 的 `value` 做一次归一（≤0 → 1），避免让对端猜缺省值；日志区分「对端 x%」与「对端 VOL_UP n 档」。
- `MainActivity.kt`：音量标题行右侧加「−1 / +1」两个 `FilledTonalButton`，与滑块共用同一个 `canSetVolume`（已连接且方向允许才可点）。
- 未新增依赖，未改只读文件，未改 `versionCode/versionName`。

### 向后兼容

旧版本（v1.1-beta9）对端收到 `VOL_UP/VOL_DOWN` 时，`MediaCmd.fromJson` 会抛 `未知媒体动作`，被 `routeMediaCmd` 的 `runCatching` 接住并记一条「媒体指令解析失败」，**不会断链、不会崩**，表现为旧端点了没反应。反向（旧端 → 新端）不受影响。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`（EXIT=0）。
- 双机覆盖安装同一 `app-debug.apk`：`9e1d07a6`（2605EPN8EC / HyperOS，本机 SECONDARY）与 `2edfbb59`（MediaPad C5），链路已连接、方向「双向」。
- 按档调节（实测对端 `STREAM_MUSIC` 内部索引 0..160）：对端 0% 时连点 `+1` 两次 → `dumpsys` 音量 0 → 10 → 20；连点 `−1` 两次 → 20 → 10 → 0，日志两端对齐（`→ 发出音量指令：对端 VOL_UP 1 档` / `媒体音量相对 -1 档：20 → 10/160`）。
- 边界：已在最低档（0）再点 `−1`，音量保持 0，日志 `0 → 0/160`，`ok=true`，无异常。
- 回推：`+1` 后本机标题与滑块同步刷新为「对端音量 6%」（10/160 四舍五入），说明 `/media/state` 回推链路正常。
- 未提交、未推送。

## 未发布（#20 防丢方案：断连报警内置模块）

RSSI 防丢在 M0 已判死：经典蓝牙 RFCOMM 连接态拿不到对端 RSSI，`readRemoteRssi()` 只对 LE 有效，BLE 扫描在息屏/后台又被厂商限流。所以本轮不写测距代码，也不定义 `/prox/rssi`，而是把「防丢」落成一条可观测的三态判定——已连接 / 冷静期内重连 / 冷静期结束仍未重连→报警。按用户要求，开关与全部设置都放进模块自身，宿主只渲染。

### 改动

- 新增 `module/builtin/LostModule.kt`（内置模块 `builtin_lost`「防丢报警」）：
  - 实现 `DualLinkModule` + `LinkEventAwareModule` + `ModuleSettingAware` + `ModuleSwitchAware`，不画 UI、不发帧、不定义帧路由（除 `ping` 自检），因为防丢是单机自省功能，对端既不需要知道也不需要能让你别报警。
  - 声明七个设置：`断连报警`（总开关）、`冷静期`（0/10/20/30/60 秒，默认 20）、`报警次数`（1/3/5，默认 3，间隔 15 秒）、`提醒方式`（见下文「提醒模式」）、`响铃时长（每次）`（3/6/10 秒，默认 6）、`震动强度`（轻/标准/强，默认标准）、`只在息屏时报警`（默认开）。
  - 判定顺序：模块是否停用 → 总开关 → 本机蓝牙是否被关（关了判为用户主动，不报）→ 仅息屏模式下屏幕是否亮着 → 报警。每条拦截都写日志原因，避免「没响」却查不出为什么。
  - 装载令牌 `loadToken` 自增 + 清空 Handler 队列双保险：`close()` 与断连广播常在同一主线程消息里连着发生，只靠 `removeCallbacks` 会漏掉已入队的那一条。
  - 配置兜底：冷静期/次数解析失败退回默认档并夹在 `0..300` / `1..10`，不让脏值把冷静期静默变成 0 秒（那等于误报爆发）。
- `module/builtin/LostAlarm.kt`（新增）：独立渠道 `duallink_lost_alert`，`TYPE_ALARM` 铃声 6 秒 + 三段式强震 + 固定 tag 通知；`silence()` 幂等，重连/停用/关总开关三条路径都会调。
- `notif/NotifHaptics.kt`：新增 `vibratePattern(ctx, timings, repeat)`，Android 13+ 用 `VibrationAttributes.USAGE_ALARM`，低版本退 `AudioAttributes.USAGE_ALARM`。
- `module/DualLinkModule.kt`：`LinkEventAwareModule` 新增 `onLinkDisconnected(host, expectedByUser)`，默认实现转发到旧签名——老模块（电量看板）行为完全不变，只有关心断开原因的模块才重写。
- `module/ModuleRegistry.kt`：`broadcastLinkState(connected, expectedByUser = false)` 转发带因断开；`BUILTIN_FACTORIES` 追加 `{ LostModule }`。
- `link/LinkHub.kt`：新增 `userStopRequested` 标记 + `markUserStop()` / `clearUserStop()`；`setState` 广播时把「本次断开是否用户主动」带出去，**用完立刻清**——残留下来的话下一次真正的意外断线会被误判成人主动，报警就永远不响。`resetPeerBinding()` 也打标记（解绑是主动行为）。
- `link/LinkService.kt`：`ACTION_DISCONNECT` 先 `markUserStop()` 再 `close()`（`close()` 同步走 `setState(IDLE)`，标记晚一步就白打）；`ACTION_CONNECT` / `ACTION_LISTEN` 清标记。
- 未新增依赖，未改只读文件，未改 `AndroidManifest.xml`（报警复用已有通知权限与震动权限），未改 `versionCode/versionName`。

### 为什么主动断开要单独区分

链路层只认「连上/断开」这个结果，分不清是人自己掐的还是手机被拿走走远了。若不区分，每次手动断开都响一次，用户第一件事就是把功能关掉——功能等于白做。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`（EXIT=0），只有 `NotifHaptics` 既有的 `vibrate(VibrationEffect, AudioAttributes)` deprecation 警告，非本轮引入。
- 双机覆盖安装（`9e1d07a6` HyperOS、`2edfbb59` ColorOS 17）均 `Success`；模块列表出现「防丢报警 v1.0.0 ｜ 内置 ｜ builtin_lost」。
- 详情页确认 7 项设置全部由宿主按声明渲染（断连报警 / 冷静期 / 报警次数 / 通知 / 声音 / 震动 / 只在息屏），未声明自定义界面。
- 自检帧实测：`防丢报警自检：断开报警=开，冷静期=20 秒，报警=3 次，通知=开，声音=开，震动=开，仅息屏=是；通知权限=已授予`。
- 主动断开实测：日志为 `防丢报警：这次断开由用户主动发起，不报警`，未响铃、未震动——`markUserStop → LinkHub → broadcastLinkState(expectedByUser) → LostModule` 整条链路通。
- 顺带确认无副作用：`LISTENING → IDLE`（停止监听）不触发断开广播，不会误报。
- 未做：已连接状态下「意外断连 + 息屏」的正路径真机实测（本轮两端停在监听态，没再拉通链路）；未提交、未推送。

### 补充：提醒方式合并为单一档位

用户反馈「想要震动 / 消息 / 响铃这类提醒模式设置」。原实现是三个独立开关（通知 / 声音 / 震动），能组合出 8 种，但其中大半是没人要的组合，且用户要的是「这个场合该怎么被叫住」，不是自己拼开关。改为一个 CHOICE 加两个细节档：

- `提醒方式`（`lost_mode`）：`响铃 + 震动 + 通知`（默认）/ `响铃 + 震动（不弹通知）` / `仅响铃` / `仅震动` / `仅通知`。
- `响铃时长（每次）`（`lost_ring_seconds`）：`3秒` / `6秒`（默认）/ `10秒`。原实现写死 6 秒。
- `震动强度`（`lost_shake`）：`轻`（400ms×2）/ `标准`（700ms×3，默认）/ `强`（1000ms×3）。

实现要点：

- `notifyEnabled` / `soundEnabled` / `vibrateEnabled` 不再各读一个开关，改为由 `remindMode()` 派生：界面上只有一处选择，代码里也只有一处判定，不会出现「界面显示仅震动、旧开关残留还在响铃」的分裂。
- 旧键 `lost_notify` / `lost_sound` / `lost_vibrate` 不再读取（已落盘的值留在盘上成为死键，不影响行为）；升级后的默认档是「响铃 + 震动 + 通知」，与旧默认行为一致。
- `remindMode()` 的脏值兜底退回默认档而不是「全关」：防丢报警静默失败等于这个模块不存在。同理 `ringSeconds()` 兜 `1..30`，不允许 0 秒静音。
- `onSettingChanged(SETTING_MODE)`：报警正在响时改提醒方式，直接 `silence()` + `cancelPending()` + 重置轮次，不在设置回调里重放——报警节奏归 `fireOnce` 管，设置回调只负责别让旧声音留着。
- `LostAlarm.present(...)` 新增 `ringSeconds` / `vibrateTimings` 两个带默认值的参数，`playAlarmSound(ctx, seconds)` 按时长停表，震动节奏由模块给（开会用的轻震和厚包用的强震不该共用一套时间表）。
- 未改 `AndroidManifest.xml`、未新增权限、未改版本号。

验证：`./gradlew assembleDebug` 通过，双机（`9e1d07a6` / `2edfbb59`）覆盖安装均 `Success`；详情页确认渲染出「提醒方式（5 档）/ 响铃时长（3·6·10 秒）/ 震动强度（轻/标准/强）」三项；实测点「仅震动」落盘为 `module_setting/builtin_lost/lost_mode = 仅震动`，点回默认档落盘为 `响铃 + 震动 + 通知`，CHOICE 写入路径通。


## 缺陷修复：二级页（模块详情/说明/白名单/引导）慢速轻扫不滚动（2026-12-16，未提交）

#19 的 UI 改造给二级页套了 `ExpandablePage` 容器，容器根节点用一段 `pointerInput` 无条件 `consume()` 所有指针事件，目的是动画期间不让触摸穿到下层页。副作用是**展开完成后它依然在吃事件**：父节点在 Main pass 的消费抢在页内 `verticalScroll` 完成 touch slop 判定之前，慢速滑动时首帧位移追不上 slop，拖拽当场被判成已消费并取消 —— 表现就是二级页上轻轻一扫纹丝不动，非得甩一下才滚得动。

### 根因（真机手势取证）

同一位置、同一距离（300px），只改速度：

| 手势 | 修复前 | 修复后 |
| --- | --- | --- |
| 300px / 500ms（慢扫） | 位移 0（连测两次都不动） | 313 / 308 / 307 |
| 300px / 100ms（快甩） | 位移生效 | 生效 |

对照：同机型主页（不套 `ExpandablePage`）300px / 500ms 位移 302，一次即动 —— 排除输入注入与设备本身，锁定容器。

`gfxinfo framestats` 逐帧统计无掉帧（最大帧 12.8ms，120 帧里没有 >16.6ms 的帧），说明这是手势被吞，不是渲染卡。

### 改动

`MainActivity.kt` `ExpandablePage`：`consume()` 加条件 —— 只在 `progress.value < 0.999f`（容器尚未铺满，即展开/回缩动画期间）吃事件；铺满后一律放手，交给页内滚动与点击。动画终值由 `Animatable.animateTo(target = 1f)` 精确落在 1f，拦截不会残留。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL in 10s`；双机覆盖安装均 `Success`。
- 两台（PJZ110 / Note 12 Turbo）模块详情页：慢扫 300px 三次位移 313 / 308 / 307；上下双向 200px / 600ms 位移 191 / 190，跟手；返回与点击正常。
- 全局排查 `.consume()` 仅此一处；模块说明、通知白名单、启动引导共用同一容器，一并修复。

### 边界

- 容器铺满后不再兜底吃触摸：底部 80dp 悬浮胶囊空白区理论上可能把点击透给下层页（内容区整屏覆盖不受影响），实测未见误触，若后续出现再单点处理。
- 本次只改宿主容器，未动任何模块与 `AndroidManifest.xml`。
- 未提交、未推送。

## 未发布（#21 靠近自动静音：连接期间本机通知不响不震）

两台手机都带在身上时，一条通知镜像到对端本来就会提醒；本机再响一遍就是重复打扰。本模块让「会镜像到对端的本机通知」在本机保持安静，由对端负责提醒。开关放在内置模块「靠近自动静音」里，默认关闭。

### 判定与实现

- **靠近 = 蓝牙链路已连接**：连接态拿不到对端 RSSI（M0 #12 结论），BLE / 经典扫描测距的功耗与后台限制都不划算，用户确认「连接即算靠近」，不做测距、不加新权限。
- **静音手段**：不是改别的应用的通知（系统不允许），而是通过通知监听器向系统申请 `HINT_HOST_DISABLE_NOTIFICATION_EFFECTS`（`NotifListenerService.applyListenerHints`）：监听器绑定期间系统关闭通知音效——不响铃、不震动，通知照常显示，来电铃声不受影响。撤销传 0。
- **生效条件**（四者缺一不可）：模块启用、模块内「靠近时本机静音」开关打开、链路 CONNECTED、本机当前确实在往外镜像通知（`shouldSendNotification` 同口径：镜像总开关 + 当前角色的出站方向）。否则不会静音，避免备用机默认不收发时被无故静音。
- **恢复时机**：链路断开、关开关、停用模块、镜像总开关/方向改为不外发、监听器解绑（系统自动清空 hints）都立即恢复；监听器重绑成功后自动重新申请。

### 改动

- 新增 `module/builtin/NearMuteModule.kt`（内置模块 `builtin_near`「靠近自动静音」）：声明 1 项设置「靠近时本机静音」（SWITCH，默认关）+ 使用说明；不发帧、不定义帧路由，只跟随事件同步状态。
- `notif/NotifListenerService.kt`：新增 `applyListenerHints(hints)`；`onListenerConnected` 末尾广播 `ModuleRegistry.broadcastListenerConnected()`（系统解绑会清空 hints，重绑后由模块重新申请）。
- `module/DualLinkModule.kt`：新增可选接口 `ListenerEventAwareModule`（监听器已连接）、`MirrorConfigAwareModule`（镜像配置变化）。
- `module/ModuleRegistry.kt`：登记 `NearMuteModule`；新增 `broadcastListenerConnected()` / `broadcastMirrorConfigChanged()` 两个按接口转发的广播。
- `link/LinkHub.kt`：`pushDirectionConfig`（本机改总开关/角色/方向）与 `routeNotifDir`（采纳对端同步方向）末尾广播 `broadcastMirrorConfigChanged()`。
- 未新增依赖、未改 `AndroidManifest.xml`（不需要新权限）、未改只读文件、未改 `versionCode/versionName`。

### 边界（写进模块说明页）

- 系统级抑制作用于本机**全部通知**，不只镜像白名单里的那些：开了同步白名单时，白名单外的应用在本机也不会响。
- 依赖通知使用权：监听器被系统解绑期间本机提示音恢复，重绑后自动再次静音。
- 只影响通知音效，不影响闹钟与来电铃声；通知本身照常显示。

### 验证

- `./gradlew assembleDebug :core-proto:test`：`BUILD SUCCESSFUL`（EXIT=0）。
- 双机覆盖安装同一 `app-debug.apk`（`9e1d07a6` Xiaomi 17 Max / HyperOS，PRIMARY；`2edfbb59` Redmi Note 12 Turbo / ColorOS 17，SECONDARY），链路已连接（方向「备用→主力」）：
  - 开关生效：在 `2edfbb59`（出站方向开）打开「靠近时本机静音」→ 日志 `靠近静音：已生效，连接期间本机通知不响不震，由对端提醒（开关改为 true）`；`dumpsys notification` 出现 `mListenerHints: 2`、`mListenersDisablingEffects: (hint[2]:ComponentInfo{com.duallink.app/com.duallink.app.notif.NotifListenerService})`。
  - 出站判据：在 `9e1d07a6`（PRIMARY，当时 p2s=false 不外发）打开同一开关 → 配置落盘为 true，但 `mListenerHints: 0`，不静音；随后把方向改成「双向」→ 立即 `靠近静音：已生效…（镜像配置变化）`、`mListenerHints: 2`；对端采纳方向后也保持静音。
  - 静音期间镜像不受影响：两端 `mListenerHints: 2` 时在 `2edfbb59` 发 `cmd notification post` → `9e1d07a6` 日志 `← 收到通知 Shell：…`，镜像照常到达；`9e1d07a6` 侧仍出现 heads-up（`isPinned: true`），只是通知音效被系统抑制。
  - 断开恢复：`2edfbb59` 点「断开」→ 两端均 `靠近静音：已恢复本机提示音（链路已断开）`、`mListenerHints: 0`；`2edfbb59` 点「监听」、`9e1d07a6` 自动重连成功 → 两端 `靠近静音：已生效…（链路已连接）`、`mListenerHints: 2`。
  - 监听器重绑：`2edfbb59` 执行 `cmd notification disallow_listener` → 系统自动清空 hints（`mListenerHints: 0`）；`allow_listener` 重绑后日志 `靠近静音：监听器重连，已重新申请静音（监听器已连接）`、`mListenerHints: 2`。
  - 模块启停 / 开关切换：`9e1d07a6` 停用模块 → `已恢复本机提示音（模块已停用）`、hints 0；重新启用 → `已生效…（模块已启用）`、hints 2；开关关 → `已恢复…（开关改为 false）`、hints 0；再开 → `已生效…（开关改为 true）`、hints 2。
  - 说明页：模块详情 → 使用说明正常渲染三段（判断方式 / 静音原理 / 边界）。
  - 未做：听觉层面的「响 / 不响」实测（`cmd notification post` 的 shell 通知本身不产生可观测的音频播放记录），以系统 `mListenerHints: 2` + `mListenersDisablingEffects` 受理状态为准；建议日常使用时用真实 QQ / 微信通知听感复核一次。
- 测试后已把两台机器的方向恢复为「备用→主力」、`2edfbb59` 白名单恢复开启（QQ / 信息）；两台机器的「靠近时本机静音」开关保持打开，可直接体验。
- 未提交、未推送。

## 未发布（美术模块：可整体开关的 energy 皮肤）

一层能整体开关的视觉皮肤，按 Google「AI 时代视觉识别」的指导做：energy 隐喻、hue-shift 色板、半透明叠层出第三色、灰阶框架做底。开关放在内置模块「美术」里，拨动后全应用即时换肤，关掉后界面回到模块加入前的样子。模块随模块体系默认启用。

### 设计与实现

- **energy 只在有用时出现**：发光只落在链路状态圆点与两处主按钮（「连接」「播放/暂停」）；空闲与错误两态照旧不发光。
- **hue-shift 色板**：不沿线性曲线插值，而是在动态取色拿到的颜色上按规则偏移——蓝往电光青偏、红往暖粉偏，提亮时同步抬高饱和度，浅色不发灰、渐变不发泥。
- **叠层出第三色**：卡片、标签、胶囊改成半透明层；状态圆点的光晕与标题前的标记用加色混合，交汇处点亮出第三种颜色（1 + 1 = 3）。
- **灰阶框架做底**：文字与容器仍用 M3 角色色，energy 色只用在不承载文字的地方，对比度交给库把关。
- **字体**：品牌字体不可随包分发，仍用系统字体，只对齐字重、字距与行高。

### 改动

- 新增 `module/builtin/ArtModule.kt`（内置模块 `builtin_art`「美术」）：声明 3 项设置「能量发光 / 图标主色 / 环境光」（SWITCH，默认开）+ 使用说明；不发业务帧，只有一条自检路由 `/m/builtin_art/ping`。
- 新增 `ui/theme/ArtState.kt`：界面侧可观察的美术配置。模块启停与设置变更经 `ModuleSwitchAware` / `ModuleSettingAware` 实时推过来，不用重启、也不用等下一次进页面。
- 新增 `ui/theme/Energy.kt`：energy 色板（hue-shift、加色第三色、光晕与描边渐变）、环境光修饰符、标题前的 energy 标记。
- `ui/theme/Theme.kt` / `Type.kt`：`DualLinkTheme` 新增可选参数 `art`（默认读 `ArtState`），下发 `LocalArt` / `LocalEnergy`，开启时换用对齐过字重 / 字距 / 行高的字号体系；配色来源不变，仍是动态取色。
- `ui/components/Cards.kt` / `Tags.kt` / `LinkStatus.kt` / `Buttons.kt`：卡片、标签、状态胶囊改半透明层；卡片标题图标从灰阶改成单一主色；状态圆点光晕与主按钮描边加色发光。
- `MainActivity.kt`：启动时读一次盘上的美术配置；根容器叠一层静态环境光；主页标题前放 energy 标记；底栏胶囊改半透明、选中底再叠一层 energy 色。
- `module/ModuleRegistry.kt`：登记 `ArtModule`。
- 未新增依赖、未改 `AndroidManifest.xml`、未改只读文件、未改 `versionCode/versionName`。

### 边界

- 模块列表页与模块详情页的卡片是页面里自己写的 `Card`，不走共享组件，没有跟着改半透明。
- 桌面图标未改。
- 配色仍跟随系统动态取色，energy 色是在其上偏移出来的；字体仍是系统字体。
- 关掉模块后 energy 表现全部退场，不留残留。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`。
- 备用机 `2edfbb59`（PJZ110 / ColorOS 17）覆盖安装：模块页出现「美术」并可开关，详情页三项设置与使用说明正常渲染；拨动开关后全应用即时换肤，关掉后无残留。
- 深色 / 浅色两种模式截图核对：标题前的标记、卡片半透明与描边、状态圆点光晕、底栏胶囊均正常，文字对比度未受影响。验证时临时切到浅色模式，之后已恢复为深色。
- 修正两处：标题前的标记第一版把两片发光色整片相加，削成了白色，改为中明度底面 + 仅交汇处加色；底栏胶囊透明度由 0.8 收到 0.92，避免页面文字从底下透出来跟图标文字打架。
- 未在主力机 `9e1d07a6` 上安装验证；备用机上模块保持启用。
- 代码已提交到 `dev` 分支并推送。

## 未发布（能量律动：充电与播放时沿边线的柔光）

在美术模块的 energy 皮肤上加两处律动：任意一侧在充电时，电量看板的边线出现呼吸式柔光；对端在播放时，播放/暂停按钮的边线出现同样的柔光。

### 改动

- `ui/theme/Energy.kt`：新增 `energyBorder` 修饰符。沿边线等弧长放 96 颗光斑，圆心落在边线上、外侧那一半裁掉；每颗是一张柔光贴图（圆心最亮，往外平滑淡到没有），所以各个方向都是平滑淡出，没有棱线。亮度由三路慢波驱动（6 秒一个循环），出现和消失都是渐起渐落，不是整圈闪烁，也没有绕圈转动的光。可按横向位置加权，让某一侧起伏更足。
- `ui/BatteryBoardCard.kt`：任意一侧在充电时整张卡片的边线都在律动；充电的那一侧满强度，没在充的那一侧只剩 12%；两侧都不充时什么都不画。
- `ui/components/Buttons.kt`：对端在播放时，播放/暂停按钮的边线换成同一套柔光，按钮中间不发光。
- `MainActivity.kt`：把「主页此刻看得见」并进律动的条件，预渲染的隐藏页不空转动画。
- `module/builtin/ArtModule.kt`：模块说明文案补上律动。
- 未新增依赖、未改 `AndroidManifest.xml`、未改只读文件、未改 `versionCode/versionName`。

### 边界

- 只在美术模块开启且「能量发光」打开时绘制；两者任一关掉，律动全部退场。
- 充电侧与未充电侧在上下边的正中交界，交界处留了一小段过渡，不切硬边。
- 律动只在电量看板和播放/暂停按钮上，没有铺到其他卡片。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`。
- 备用机 `2edfbb59`（PJZ110 / ColorOS 17）覆盖安装，本机处于充电状态：截图核对柔光平滑、无棱线，充电的左侧明显更亮、右侧几乎看不出光；连续截 14 帧（间隔约 0.8 秒），相邻两帧都有变化，画面一直在平滑演进。
- 播放/暂停按钮的柔光未在设备上验证：主力机 `9e1d07a6` 不在线，而音乐卡片显示的是对端的播放状态；它与电量看板走的是同一个 `energyBorder`。
- 未在主力机 `9e1d07a6` 上安装验证。

## 未发布（#27 首次引导合一：角色 → 蓝牙权限 → 配对与连接 → 通知使用权 → 电池与后台）

原来首次启动只弹一页「附近的设备」权限，剩下的通知使用权、通知发送权限、配对连接、电池优化散在主页「还需要授权」卡和设置页「省电设置」里，用户得自己找。本项把这几件事串成一条 5 步向导（方案 §6.4「首次引导向导」、M5 验收②）。

### 步骤与行为

1. **选择角色**：主力机 / 备用机两张对比卡（整卡可点、选中态主色描边 + 勾标记）。首启只写角色，方向保持默认「主力→备用」（对两种角色都正确）；重入引导时用户可能已有方向配置，与主页「本机角色」同口径——翻转两个单方向开关保持实际通知流向不变，并把新配置推给对端。
2. **蓝牙权限**：原「开始界面」的全部逻辑与文案原样保留（ROM 识别与权限路径、附近设备 / 蓝牙连接两行状态、运行时权限申请、永久拒绝后跳 ROM 权限页、Android 12 以下降级文案）。
3. **配对与连接**：说明两台都要装 DualLink；「打开系统蓝牙配对」跳系统蓝牙设置；列出已配对设备（单选，默认选第一台，从系统设置返回或每秒轮询自动刷新）；内嵌监听 / 连接 / 断开三键与当前链路状态；没连上也可以直接下一步，之后在主页连接。
4. **通知使用权**：说明用途 → 「开启通知使用权」跳 `ACTION_NOTIFICATION_LISTENER_SETTINGS` → 返回后自动检测；同一页还有「通知发送权限」（Android 13+ `POST_NOTIFICATIONS`）。两样都给才算本步完成，点过跳转且条件满足时**自动进入下一步**（方案 §6.5：检测未授权 → 说明用途 → 一键跳转 → 返回后自动检测并继续）。
5. **电池与后台**：忽略电池优化状态与申请按钮（`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）、按本机 ROM 列出的后台 / 自启动步骤与「去开启后台权限」深链；最后一步按钮为「完成」，进入主页。

- 顶部固定标题 + 「第 N 步 / 共 5 步 · 步骤名」+ 5 段分段进度条；底部「上一步 / 下一步（末步为完成）」，首启另有「稍后设置」可整页跳过（引导是加速器，不是闸门，任何一步都不卡人）。
- 两个入口：首启（`startPermissionDone=false`）`firstRun=true` 从第 1 步开始；主页「打开权限引导」作为二级页重入 `firstRun=false`，右上角有「关闭」，且**直接落在第一个未完成的权限 / 设置步骤**（配对是可选项不参与起点判定，全部满足时回到第 1 步）。
- 系统返回手势：不在第 1 步时回上一步；在第 1 步时交还外层（重入时收起二级页）。

### 改动

- `ui/StartPermissionScreen.kt` 重命名并升级为 `ui/OnboardingScreen.kt`（`git mv`，原蓝牙权限逻辑、文案与预览保留在 `BluetoothStep` / `PermissionStateRow`）：
  - 新增 `OnboardingStep` / `OnboardingStatus` / `OnboardingFlow`（纯 Kotlin，可单测）：步骤顺序、进度、完成判据、重入起始步骤 `initialStep`、返回后自动前进 `shouldAutoAdvance`。
  - 新增无状态外框 `OnboardingShell`、`StepProgressBar`，以及 `RoleStep` / `BluetoothStep` / `PairStep` / `NotificationStep` / `BatteryStep` 五个步骤 Composable 与浅色 / 深色 `@Preview`。
  - `OnboardingScreen(firstRun, onDone)` 负责状态接线：`ON_RESUME` 刷新全部权限 / 链路 / 电池状态；每秒同步链路状态与已配对设备；`rememberSaveable` 保存当前步骤、是否已发起过权限弹窗、是否点过「开启通知使用权」跳转。
- `MainActivity.kt`：首启分支与主页「打开权限引导」二级页改调 `OnboardingScreen(firstRun = true / false)`；`MirrorScreen` 内部行为未动。
- 未新增依赖、未改 `AndroidManifest.xml`、未改只读文件、未改 `versionCode/versionName`。
- 新增 `app/src/test/java/com/duallink/app/ui/OnboardingFlowTest.kt`：12 个用例覆盖首末步导航、步号 / 进度、各步完成判据（未配对、计数为负、只给一半权限等边界）、重入起点、自动前进的触发条件。

### 边界

- 引导不校验「必须全部完成」：每一步都可以跳过，未完成项仍会出现在主页「还需要授权」卡 / 设置页里。
- 配对步骤列出的是系统已配对设备，不发起系统配对弹窗（配对本身由系统蓝牙设置完成）。
- 「通知使用权」自动前进只在点过跳转、且通知使用权与通知发送权限都已满足时发生；手动点「下一步 / 上一步」或系统返回会清掉待前进标记，不会出现「回到这步被强行弹走」。
- 重入引导改角色会同步翻转方向并推给对端（与主页一致）；首启改角色不翻转方向（用户还没配过方向，默认「主力→备用」对两种角色都成立）。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest`：`BUILD SUCCESSFUL`，`OnboardingFlowTest` 12/12 通过（app 单测合计 35 个全过）。
- 双机覆盖安装同一 `app-debug.apk`（`9e1d07a6` Xiaomi 17 Max / HyperOS 3；`2edfbb59` Redmi Note 12 Turbo / ColorOS 17）：主力机升级后主页正常（无崩溃、无权限卡），后续流程在备用机做真机全链路验证（先备份原 `shared_prefs`，`pm clear` 模拟首次安装，验证完已原样恢复）：
  - 首启第 1 步：默认选中主力机；点「备用机」后选中态与「通知怎么走」文案切换为「主力机的通知 → 本机（备用机）」，落盘 `role=SECONDARY`，方向键未写入（保持默认）。
  - 第 2 步：ColorOS 识别、权限路径与两项未授权状态正常；点「允许查找附近的设备」弹系统权限框 → 允许 → 返回后两行都变已授权，提示改为「已授权，点下一步继续」。
  - 第 3 步：列出 3 台已配对设备并默认选中第一台；选中「泠的Xiaomi 17 Max」，主力机点「监听」后本步点「连接」→ 状态标签变「已连接」、当前链路「已连接」、监听 / 连接置灰、断开可点，两端握手完成并恢复心跳。
  - 第 4 步：两项均未授权；点「开启通知使用权」跳 ColorOS 通知使用权页 → 列表底部找到 DualLink → 详情页打开「授予通知权限」→ 确认「允许」→ 返回后本步刷新为「已开启」且因通知发送权限未给未前进；点「允许发送通知」→ 系统弹窗允许 → **自动前进到第 5 步**（端到端验证「返回后自动检测并继续」）。
  - 第 5 步：忽略电池优化「未豁免」→ 点按钮 → 系统弹窗「要允许应用一直在后台运行吗？」→ 允许 → 返回刷新为「已豁免」，`dumpsys deviceidle whitelist` 恢复 `user,com.duallink.app,<uid>`；ColorOS 三步引导与「去开启后台权限」正常渲染。
  - 点「完成」进入主页：`状态：已连接`、`监听器在线 ｜ 心跳 43ms ｜ 对端 5a2794…（PRIMARY）`、`真活：最近收通知 0 秒前`；`start_permission_done=true`，TOFU 写入对端绑定。
  - 重入引导：`cmd notification disallow_listener` 后主页出现「还需要授权」卡 → 点「打开权限引导」→ 标题「设置引导」、右上角关闭按钮、无「稍后设置」，直接落在「第 4 步 / 共 5 步 · 通知使用权」（而非第 1 步）；点「开启通知使用权」→ 授权后返回自动前进到第 5 步；「上一步 / 下一步」在第 4、5 步间往返正常；点右上角关闭回到主页，权限卡消失、监听器在线、链路已连接。
- 测试后现场：备用机 `shared_prefs` 已恢复为测试前备份（逐字节 diff 一致：白名单 QQ / 信息、靠近静音、模块设置等全部还原）；两端运行时权限、通知使用权、电池优化白名单均保持开启；重新拉起两端后 `状态：已连接`，心跳 46ms / 311ms 正常，方向与角色配置未变。
- 截图留档：`D:\安卓互联\.shots\onboarding\`（首启 5 步、重入引导、连接成功、测试后恢复主页）。
- 未提交、未推送（按流程等确认后 commit）。

## 未发布（主页卡片整理：消息同步应用并入通知镜像）

主页原来「通知镜像」和「消息同步应用」是两张独立卡片，实际上后者只是前者的筛选条件（哪些应用的通知才镜像）。本项把两张卡合成一张，减少主页卡片数量。

### 改动

- `MainActivity.kt`：删除独立的「消息同步应用」卡片 item，在「通知镜像」卡片末尾加一条 `HorizontalDivider()`，下面接白名单小节——标题行「消息同步应用」+ 右侧 `StatusTag`（`仅同步所选 N 个` / `全部同步`）、一行说明文案、整宽 `FilledTonalButton`「选择要同步的应用」。
- `whitelistCardBounds` 声明移入通知镜像 item；改为跟踪白名单小节 `Column` 的 `boundsInRoot()`，白名单二级页的容器展开 / 缩回动画仍从原小节位置起落。
- 开关、方向、震动反馈、白名单轮询与二级页逻辑均未改；未新增依赖、未改 `AndroidManifest.xml`、未改只读文件、未改 `versionCode/versionName`。

### 验证

- `./gradlew assembleDebug`：`BUILD SUCCESSFUL`（仅原有 Slider 弃用警告）。
- 真机 `9e1d07a6`（Xiaomi 17 Max / HyperOS 3）覆盖安装：主页「通知镜像」卡内可见分隔线 + 「消息同步应用 / 全部同步」小节与「选择要同步的应用」按钮；点按钮从该小节正常展开白名单二级页（搜索框、全选 / 清空、共 105 个应用正常渲染），按返回回到主页。截图 `.shots/merged-card-9e1d07a6-2.png`、`.shots/merged-card-whitelist-9e1d07a6.png`。
- 备用机 `2edfbb59` 本轮不在线，未安装验证。

## 未发布（设置 → 主页编辑：主页卡片顺序可调）

设置页新增「主页编辑」卡片，主页的 5 张可排序卡片可以按自己的习惯调整从上到下的顺序，改完立即生效并记住。

### 改动

- 新增 `ui/HomeLayout.kt`：
  - `HomeCard` 枚举（`battery` 电量看板 / `connect` 连接 / `role` 本机角色 / `mirror` 通知镜像 / `media` 音乐控制），带 id、标题与一行摘要；
  - `HomeLayout` 纯逻辑：`defaultOrder`、`normalize(raw)`（空串 / 未知 id / 空段 / 重复 id 全部兜底，缺失卡片按默认顺序补末尾）、`move(order, index, delta)`（越界原样返回、不改入参）、`moveTo(order, from, to)` 绝对落点（拖拽松手用，不是位移）、`load/save`；
  - `HomeOrderEditorCard`：列出全部卡片与当前序号，每行右侧拖动把手（`Menu` 图标）、底部「恢复默认顺序」（已是默认时置灰），带浅色 / 深色预览；**长按任意一行上下拖动**调整顺序。拖动中只有被拖的行跟手并抬起（底色 + 阴影 + 置顶），其它行原地不动；**松手当场提交 `moveTo(from, to)`（不等动画），再播放落位过渡动画**（`Animatable` 进度 0→1，160–320ms，`FastOutSlowInEasing`）：按 `HomeLayout.previousIndex` 反推各卡移动前的视觉位置，残余平移 =（旧位置 − 新基础槽位）×（1 − 进度）——被拖的行从松手位置滑进新槽，被越过的行同时朝反方向滑一格让位（「划开」），进度到 1 时残余归零正好落在新基础布局上，不跳。取消手势不提交，只回弹 160ms 不改顺序。
- `prefs/Prefs.kt`：新增 `home_card_order`（卡片 id 逗号串，本机偏好、不同步对端）。
- `MainActivity.kt`：
  - `MirrorScreen` 持有 `homeOrder` 状态（首次 `HomeLayout.load(ctx)`），传 `SettingsPane` 并在编辑回调里更新状态 + `HomeLayout.save`；
  - 主页 5 张卡片的 `item { ... }` 原样改成本地 `@Composable` lambda，按 `homeOrder` 依次 `item(key = "home-card-${card.id}")` 发射；header / 权限提醒卡 / footer 加固定 key；
  - 权限提醒卡固定在 header 之后、所有卡片之前，不参与排序；
  - `SettingsPane` 顶部插入「主页编辑」卡片条目，页面副标题改为「主页编辑、保活、省电与兼容性自检」。
- 未新增依赖、未改 `AndroidManifest.xml`、未改只读文件、未改 `versionCode/versionName`。

### 边界

- 重排只改变显示位置：卡片内部逻辑、状态、开关、幂等键都不变；`key` 跟着卡片 id 走，调序不会重置卡片状态。
- 电量看板仍受模块开关 / 卡片设置控制显隐：即使排在第一位，隐藏时也不会出现空壳。
- 「主页编辑」只在本机生效，不推给对端；旧配置没有 `home_card_order` 时读出来就是默认顺序。
- 脏配置（未知 id、重复、空段、缺卡片）由 `normalize` 兜底：合法项的相对顺序保留，缺失项补在末尾。
- 落位动画期间不接新手势，且「恢复默认顺序」置灰，避免与动画状态机打架；动画进度用独立 `Animatable`，拖动位移仍走 `dragOffsetY`。`onDragCancel` 落点强制回起点（160ms 回弹）。拖动位移夹在首末行之间，拖不出卡片；落点计算放在松手时，期间不改数据顺序（`order` / 回调走 `rememberUpdatedState`，不进 `pointerInput` key，父级 1.2s 轮询重组不会打断手势）。
- 「上移 / 下移」按钮已移除，拖动是唯一排序入口（无单独的无障碍替代操作；行与把手带 `contentDescription`）。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest`：`BUILD SUCCESSFUL`，`HomeLayoutTest` 15 例全过（默认顺序 / 空配置 / 原样保留 / 未知 id 与空段 / 重复 id / 空白 / 缺失补末尾 / 上移下移 / 越界 / 移动后集合不变 / 不共享引用 / 绝对落点向上多格 / 绝对落点越界与原地 / 落位反推旧位置 / 反推对所有移动组合是合法置换且与卡片一一对应）。
- 真机 `9e1d07a6`（Xiaomi 17 Max / HyperOS 3）覆盖安装：
  - 设置页顶部出现「主页编辑 5 张卡片」：说明文案为「按住任意一行上下拖动调整顺序，松手即生效」，5 行等高、右侧均有拖动把手，底部「恢复默认顺序」。
  - `input draganddrop` 长按第 1 行（连接）向下拖到第 3 槽松手：列表即时变为 电量看板 → 本机角色 → 连接 → 通知镜像 → 音乐控制，页面没有跟着滚动；`duallink_prefs.xml` 落盘 `home_card_order=battery,role,connect,mirror,media`；切回主页顶部依次是「电量看板」「本机角色」「连接」三张卡（已连接状态、卡片内容正常）。
  - 修复向上拖动失效 / 落点乱跳：松手原先把「目标行号」当「位移」传给 `HomeLayout.move`（`move(order, 3, 2)` 实际移到下标 5 越界 → 不动；向下拖则多跳几格，看起来就是文字跳一下）。改用 `moveTo(order, from, to)` 后复测：末行「音乐控制」从第 5 行向上拖到第 3 行 → 落盘 `role,battery,media,mirror,connect`，列表与主页顺序一致；`HomeLayoutTest` 加 2 例覆盖向上多格 / 越界 / 原地。
  - 点「恢复默认顺序」→ 落盘回到 `battery,connect,role,mirror,media`。
  - 落位动画版真机复测（`9e1d07a6`）：拖动中抓帧（`.shots/sf/sf2.png`、`sf3.png`）可见被拖的「电量看板」行抬起、其余行保持原位不动；松手后落盘 `connect,media,battery,mirror,role`（正确落点），随后再拖「连接」下一格落盘 `media,connect,battery,mirror,role`，均与列表一致。
  - 「先提交后动画」验证（`9e1d07a6`）：「音乐控制」向下拖一格松手，同一帧窗口抓帧 `.shots/immediate-commit-mid.png` 可见序号已变成「2 音乐控制」并抬起悬在两槽之间（顺序已提交、仍在滑向新槽），背后「连接」已在第 1 行位置、被越过的行同步让位；随后 `duallink_prefs.xml` 为 `connect,media,battery,mirror,role`，落位后 `.shots/immediate-commit-after.png` 与最终顺序一致。说明：`run-as cat` 与松手同一 shell 链里读到的还是旧值，是 `SharedPreferences.apply()` 落盘异步所致（约毫秒级），下一帧前已写入。
  - 截图留档：`.shots/home-drag-settings.png`、`.shots/home-drag-after-1.png`、`.shots/home-drag-home.png`、`.shots/sf/sf2.png`、`.shots/sf/sf3.png`。
  - 未做：多指 / 拖到卡片外松手取消路径的真机验证（仅按代码路径：`onDragCancel` → 160ms 回弹回起点、不改顺序）。

## 缺陷修复：release 包「电量看板」不刷新对端电量（2026-12-17）

### 现象与根因

- 主力机装 1.1-beta9 **release** 包：对端每 10s 推来电量帧、日志有 `← 对端电量 77%（充电中）`，点「刷新对端」也立刻收到回包，但卡片一直显示「对端 — 等待对端上报」；同一份代码的 debug 包正常（点刷新后显示 77%）。
- 根因在 `ui/BatteryBoardCard.kt`：07ff322（能量律动）为「主页隐藏时冻结重组」把 `peerRaw / noteRaw` 包进 `remember { derivedStateOf { if (visible) peerRaw else … } }`（`peerRaw` 是 `collectAsState()` 的局部委托值）。debug 包正常，但 R8 release 包下对端帧写入 StateFlow 后该派生层不再触发重组——状态与日志都更新了，只有卡片文字不刷新。

### 修复

- `ui/BatteryBoardCard.kt`：去掉这层 `remember { derivedStateOf { … } }` 冻结，恢复直接 `val peer by BatteryModule.peer.collectAsState()` / `val note by BatteryModule.note.collectAsState()`；`visible` 仍用于 `LaunchedEffect` 轮询与充电律动开关。隐藏页上电量卡随状态重组（两张卡、数据量极小，可接受）。
- 其余 `derivedStateOf` 用法均为显式 `.value` 读取（tab / 模块详情 / 导航拖拽等），不受影响，未改。
- 临时诊断日志已删除；未新增依赖、未改只读文件、未改版本号（仍 1.1-beta9 / versionCode 10）。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest` 通过；`./gradlew assembleRelease` 通过并重新对齐签名。
- 真机 `9e1d07a6` 装修复 release 包：点「刷新对端」→ 日志 `← 对端电量 77%（充电中）` → 卡片显示「对端 77% 充电中｜刚刚」（修复前同场景一直「— / 等待对端上报」）；截图 `.shots/battery-fix-release-2.png`、修复前 `.shots/battery-bug-refresh.png`。
- `v1.1_beta9` prerelease 的 tag 与附件已替换为修复版（发布后不久，未对外扩散）。

## 未发布（v1.1 加固 A1~A4：单端生效的四项，2026-12-17）

### 改动

- **A1** `AndroidManifest.xml`：`clip.ClipGrabActivity` 改 `exported=false`，堵掉「任意本机 App 拉起它把剪贴板发给对端」。磁贴（`ClipTileService`）与常驻通知按钮本来就都走 `clip/ClipEntrances.kt` 的显式组件 `PendingIntent`（以本 App 身份执行，不受 `exported` 限制），拉起端无需改动；`ClipTileService` 自身 `exported=true` 保留（系统绑定磁贴服务需要）。副作用：`adb shell am start -n .../.clip.ClipGrabActivity` 调试入口失效，验证改走磁贴或通知按钮。
- **A4** `MainActivity.handleDebugInject()`：加 `FLAG_DEBUGGABLE` 早退，release 包连 `startService` 都不转发；与 `LinkService` 侧的 `isDebuggable()` 判定形成双保险。
- **A3** `clip/ClipGuard.kt`：拦截规则补 5 类——64 位十六进制私钥/种子、`0x`+40 位十六进制地址、12/24 词 BIP-39 英文助记词（新增 `clip/Bip39Words.kt` 标准 2048 词表，按词查表而非纯形状判断，避免误伤普通英文句子）、`Bearer` 令牌（≥20 位，或 8 位以上且含数字）、纯 4~8 位数字验证码（日期、邮编等同样形状一并拦，按用户决策接受）。`MAX_TTL_MS` 从 24 小时收紧到 60 分钟；`ClipModule.ttlMs()` 的校验上界改为直接引用 `ClipGuard.MAX_TTL_MS`，默认 5 分钟不变、设置项 1/5/15 分钟三档不变。
- **A2** `module/builtin/ClipModule.kt`：`KEY_AUTO_APPLY`（收到对端剪贴板立即写入）默认值 `true` → `false`，回到「挂确认通知，点一下才写」；说明页文案（summary / 怎么用 / 接收端怎么写进去 / 安全与隐私）同步改写，README 功能表、`ClipSync` / `LinkHub` / `LinkService` 相关注释同步。已改过设置的存量用户不受影响（盘上已有值优先），只影响新装与未改过该项的用户；`ModuleSettings` 未改。

### 边界

- 纯 4~8 位数字规则会连带拦下日期（如 `20261217`）、邮编、金额等纯数字内容；带文字的「验证码 123456」不拦（只判整段纯数字）。
- 64 位十六进制规则同样会拦 64 位裸哈希（如 SHA-256 校验和），按用户决策接受。
- 关闭「拦截疑似凭据内容」后新增规则与原有规则一并放开（长度与空内容校验始终生效）。
- 助记词只认英文词表（BIP-39 中文助记词无空格拼接、切词不可靠，不纳入）；词表是标准公开数据，不是密钥。
- B1~B2 未包含在本条目，单独提交。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test`：`BUILD SUCCESSFUL`，app 单测 62 例全过（`ClipGuardTest` 24 例，新增 12 例覆盖五类新规则、关闭过滤开关、TTL 60 分钟上限、词表完整性）、core-proto 41 例全过。
- 真机验证（待做）：A1 用磁贴与常驻通知按钮拉起抓取页各一次；A2 新装或 `pm clear` 后确认默认挂确认通知、点一下才写；A3 拿几段正常文本与一条验证码确认放行/拦截；A4 release 包 `am start -a debug_inject` 不转发。

## 未发布（v1.1 加固 B1~B2：会话密钥混合 + 单帧上限，2026-12-17）

### 改动

- **B1** 会话级密钥混合：
  - `core-proto/SessionNonce.kt`（新）：16 字节随机会话 nonce，32 位小写 hex，`generate()` / `isValid()`（长度、字符集不符一律非法）。
  - `core-proto/FrameGuard.kt`：新增 `FrameHmac.deriveSessionKey(deviceIdA, nonceA, deviceIdB, nonceB)`，公式 `SHA-256("DualLink/HMAC/v2" || id1 || 0x00 || nonce1 || 0x00 || id2 || 0x00 || nonce2 || 0x00)`，两端 (deviceId, nonce) 按 deviceId 字典序排序（deviceId 相同则按 nonce 排），对称。旧 `deriveKey` 保留但标 `@Deprecated`、生产代码零调用（静态派生跨会话复用密钥，不能再用于会话密钥）。
  - `link/LinkSession.kt`：`attach()` 每个新 socket 重新生成 `sessionNonce`（与旧密钥 / 序号 / 重放窗口一起重置）；`establishCrypto(peerDeviceId, peerNonce)` 用双方 deviceId + 双方 nonce 派生密钥，任一侧 deviceId / nonce 缺失或非法即 `dropPeer`，不退回静态派生。
  - `link/LinkHub.kt`：`buildHello` 增加 `nonce` 字段（`session.localSessionNonce`）；`onPeerHello` 在 `admitPeer` **之前**校验对端 nonce，缺失/非法一律 `rejectPeer` 断开（旧版 beta9 对端会因此被拒，双端必须同版本）。
  - 效果：上个会话抓到的合法帧，在新会话（新 nonce ⇒ 新密钥）下 HMAC 必不匹配，无法重放通过。
- **B2** `core-proto/FrameCodec.kt`：`MAX_LEN` 从 16MB 收紧到 512KB（`512 * 1024`）。合法业务帧最大的是剪贴板：64K 字符上限经 `JsonFlat` 编码后中文约 192KB、4 字节 emoji 约 256KB、控制字符转义成 `\uXXXX` 最坏约 384KB，512KB 留余量。超限编码侧 `require` 拒绝、读取侧按失步断链。
- README 协议说明与「已知限制」同步（会话密钥含会话 nonce、单帧上限 512KB、载荷未加密仍列已知限制）。

### 边界

- 会话 nonce 每会话（每次 socket attach）重新生成；同进程重连 = 新 nonce、新密钥，旧帧作废。
- `/hello` 的 `v` 字段保持 `1` 未改（无代码消费）；缺 `nonce` 的旧对端在 `admitPeer` 之前就被拒，不会写入信任列表。
- 未做：ECDH / Keystore 身份密钥 / AES-GCM 载荷加密（C 档，协议 V3）；TOFU 弹窗（B3）、有界队列限流（B4）仍留 v1.2。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test`：`BUILD SUCCESSFUL`，app 62 例全过、core-proto 52 例全过（`FrameCodecTest` 15→19 例：恰在 MAX_LEN 可编解码 / 超一字节编码被拒 / 读取 len 超新上限判失步 / 最坏剪贴板帧 < 512KB 且可编解码；`SessionNonceTest` 新增 7 例：生成合规且不重复 / 非法 nonce 拒绝 / 派生对称 / 换 nonce 即换密钥 / 新旧派生不同 / deviceId 相同仍对称 / 分隔符防拼接歧义）。
- 真机验证（待做）：双端同包装 v1.1 建链正常（握手日志「已混入会话 nonce」、心跳与镜像正常）；v1.1 与 beta9 混装应被拒并日志提示缺 nonce；抓上个会话的帧在新会话重放应被 HMAC 校验拒。

## 修正（按用户决策恢复剪贴板默认行为，2026-12-17）

用户明确否决了前一条 A2 / A3 中对剪贴板的行为改动，要求「剪贴板收到就自动落到接收端剪贴板、不要拦截」，本条目取代前一条中的对应部分（前一条记录保留不删）：

### 改动

- **A2 回退**：`ClipModule.KEY_AUTO_APPLY` 默认值恢复 `true`（收到即自动写入接收端剪贴板）；说明页 / README / `ClipSync`、`LinkHub`、`LinkService` 文案恢复「默认收到即写」口径。
- **A3 回退**：移除 5 类新增拦截规则（64 位十六进制私钥、`0x`+40 位地址、12/24 词助记词、`Bearer` 令牌、纯 4~8 位验证码）与 `clip/Bip39Words.kt` 词表、对应单测；**保留** `ClipGuard.MAX_TTL_MS` 60 分钟上限与 `ClipModule.ttlMs()` 上界引用（默认 5 分钟、1/5/15 档不变）。
- **凭据过滤默认关闭**：`ClipModule.KEY_FILTER_SENSITIVE` 默认值 `true` → `false`（与用户当前现场一致：剪贴板默认不拦任何内容，要拦凭据请手动打开开关）；设置项 summary 与说明页「安全与隐私」同步。
- 当时保留的 v1.1 加固：A1（`ClipGrabActivity` `exported=false`）、A4（`handleDebugInject` debuggable 早退）、B1（会话 nonce 混合）、B2（单帧上限 512KB，**随后亦按用户决策撤销**，见下方「修正（单帧上限恢复 16MB）」；最终保留 A1 / A4 / B1）。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 51 例、core-proto 52 例全过）。
- 真机双机（`9e1d07a6` 主力机 / `2edfbb59` 备用机，均 debug 包装 v1.1 同包）：
  - 备用机复制 `hello_v11` 点磁贴 → 主力机日志 `← 收到对端剪贴板 9 字，已挂通知等用户确认`（旧默认关闭时的确认链路仍可用）→ 点通知 `写入本机剪贴板` → `已确认写入本机剪贴板 9 字（回读一致）`；主力机剪贴板粘贴出 `hello_v11`。
  - 回退后复测：备用机复制 `123456`（验证码形态）点磁贴 → `→ 已发送剪贴板 6 字`；主力机日志 `← 已写入本机剪贴板 6 字（回读一致；后台可见：已授权「显示在其他应用上层」）` / `← 已确认写入本机剪贴板 6 字（直接写入，回读一致）`，**无待确认通知**，剪贴板粘贴出 `123456`（未被拦截）。
  - 说明：`filter_sensitive=false` 现场保留（主力机 prefs 原有），备用机无存储值时走新默认 `false`。

## 修正（单帧上限恢复 16MB，2026-12-17）

- 按用户决策撤销 B2 的收紧：`FrameCodec.MAX_LEN` 由 `512 * 1024` 恢复为 `16 * 1024 * 1024`（原值）；README 协议说明同步（"单帧上限保持 16MB"）。
- 原 B2 记录保留不删。`FrameCodecTest` 的单帧上限边界用例保留（恰好 MAX_LEN 可编解码 / 超一字节编码被拒 / 读取 len 超上限判失步 / 合法剪贴板最坏帧不超上限），新增断言 `MAX_LEN == 16MB`。
- 保留的加固：A1（`ClipGrabActivity` `exported=false`）、A4（`handleDebugInject` debuggable 早退）、B1（会话 nonce 混合）。
- 验证：`./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 51 例、core-proto 52 例全过）。

## 未发布（镜像通知彩色图标：来源 App 图标 + 聊天会话头像角标，2026-12-17）

### 背景

镜像通知卡上只显示系统单色 `smallIcon`，看不出是哪个 App 来的。`smallIcon` 被系统强制按单色模板渲染（彩色全丢），自定义 `RemoteViews` 又会吃掉系统原生 `InboxStyle` 的「更多 / 展开」入口（此前踩过并被用户投诉），因此采用方案 B：**只补 `setLargeIcon` 彩色合成图**，`smallIcon` / `InboxStyle` / 点击 / 展开 / 去重 / 对账逻辑全部不动，可回退。

### 改动

- 新增 `notif/NotifIcon.kt`：合成 64dp 彩色 largeIcon。底图为来源 App 图标（圆角方形铺满；本机未安装该 App 时回退 DualLink 自身图标）；仅当载荷带会话头像时，右下角叠一个白边圆形头像角标（居中裁方、圆形裁剪）。**非聊天软件 / 旧版对端不带头像 / 头像解析失败：只画来源 App 图标，不叠任何角标**。结果按 `包名|头像长度|头像哈希|像素尺寸` 做 LruCache（上限 4MB）。
- 新增 `notif/NotifAvatar.kt`：发送端只对聊天软件（QQ `com.tencent.mobileqq`、微信 `com.tencent.mm`、信息 `com.android.mms`）从通知 `EXTRA_LARGE_ICON`（Bitmap 或 Icon）提取会话头像，居中裁方缩到 96px 编码为 Base64：优先 PNG，超 24KB 转白底 JPEG，仍超降 64px，再超放弃（空串，接收端按无头像处理）。接收端解码有 40KB 字符串上限、512px 边长上限与异常兜底。
- `core-proto/NotifPayload.kt`：新增可选字段 `avatar`（Base64 字符串，缺省 `""`）。旧版对端不带该字段 → 新接收端为空串、按无头像渲染；新版对端带该字段 → 旧接收端按未知键忽略（`JsonFlat` 本就忽略未读取的键），双向兼容。
- `notif/NotifListenerService.kt`：`buildPayload` 附带 `avatar = NotifAvatar.encodeFromExtras(...)`；消除帧（`/notif/remove`）显式清空 `avatar`，不背几十 KB 图片。
- `notif/NotifRenderer.kt`：`post()` 只加一行 `NotifIcon.largeIcon(ctx, p.pkg, p.avatar)?.let { builder.setLargeIcon(it) }`。
- 未改 Manifest、依赖、只读文件、版本号。

### 测试与验证

- `./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test`：`BUILD SUCCESSFUL`（app 57 例全过，基础 51 例 + 新增 `NotifAvatarTest` 4 例 + `NotifAppIconTest` 2 例；core-proto 54 例全过，`JsonFlatTest` 新增 2 例：头像/来源图标字段往返原样保留 / 旧版帧无 avatar、appIcon 字段默认空串）。
- 原型与正式实现真机验证（双机 debug 包，`9e1d07a6` Xiaomi 17 Max / HyperOS 3，`2edfbb59` Redmi / ColorOS 17）：
  - 两 ROM 均渲染 `largeIcon` 彩色图（通知卡右侧）；ColorOS 同 App 多条通知折叠成组时，组摘要卡只显示 App 小图标，点开展开分组后单条卡片显示彩色 largeIcon。
  - 真实 QQ 活跃通知提取头像成功（9e 27,500B / 2e 25,252B Base64）；本机渲染 QQ 卡片为「QQ 企鹅 + 右下圆形头像角标」（截图 `D:/安卓互联/.shots/proto-largeicon/9e-v2-qq-avatar.png`、`2e-v2-qq-avatar.png`）。
  - 真实链路端到端（`2edfbb59` SECONDARY → `9e1d07a6` PRIMARY）：QQ 通知带 avatar 帧发出，接收端日志 `← 收到通知 QQ：note12turbo｜根本就`，通知卡显示 QQ 企鹅 + 头像角标（`9e-v2-e2e-qq.png`）。
  - 非聊天软件（WorkBuddy 真实通知）：只显示来源 App 图标，无额外角标（`9e-v2b-nonchat.png`）；微信无活跃通知时纯微信图标（`9e-v2b-wechat.png`）；未安装包回退 DualLink 图标（`9e-v2b-missing.png`）。
  - 已知未测：微信 / 短信真实新消息的头像提取（当前无活跃通知可测，逻辑与 QQ 相同；若 `largeIcon` 为空会自动退化为纯图标，不会出错）。
  - 临时验证钩子（`debug_inject` 的 `probe|` / `avatarsend|` 分支与 `debugPayloadFromActiveFor`）已全部移除；双机最终装入的是清理后的 debug 包。prefs 残留原型键 `proto_large_icon_style`（正式代码不读取，无害）。

### 补充：接收端未安装来源 App 时的图标兜底（2026-12-17 晚，微信场景）

- 现象：9e（PRIMARY，已装微信）→ 2e（SECONDARY，未装微信）镜像微信通知时，卡片底图回退成 DualLink 图标（会话头像角标已正常出现），看起来像「微信没识别成功」。
- 原因：接收端 `PackageManager.getApplicationIcon("com.tencent.mm")` 在未安装该 App 的设备上取不到图标，按原逻辑回退 DualLink 自身图标。
- 修复：`NotifPayload` 再新增可选字段 `appIcon`（Base64 PNG，缺省空串，旧对端互通规则同 `avatar`）。发送端新增 `notif/NotifAppIcon.kt`：取来源 App 图标（含自适应图标）画成 96px、PNG、按包名 LruCache 8 项，超 24KB 降 64px，Base64 上限 40KB，接收端解码限 512px 边长防炸。接收端 `NotifIcon` 底图优先级：本机已装 App 图标 → 载荷 `appIcon` → DualLink 自身图标；`onNotificationRemoved` 同时清空 `avatar` 与 `appIcon`。非聊天软件仍不叠头像角标（只影响底图来源图标是否真实）。
- 测试：`./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 57 例、core-proto 54 例）。新增 `NotifAppIconTest` 2 例（长度上限边界、24KB 膨胀余量）；`JsonFlatTest` 头像/图标往返与旧帧缺省断言同步更新。
- 真机：2e 未装微信场景，9e 发出带真实微信图标（appIcon=5648B）与会话头像的微信结构通知 → 2e 收到后卡片显示微信绿色图标 + 右下圆形头像角标（`2e-v3-wechat-appicon-expanded.png`）；QQ 等已有路径不受影响。微信真实新消息端到端待下次收到微信消息时复核（本次测试时 9e 的微信活跃通知已消失，故用同结构测试帧验证图标/头像/链路）。

### 补充：会话头像校准（2026-12-17 晚）

- 现象：微信偶发「标题/正文已是新消息、大图标还是上一条消息的头像」，短时间内重试又正常。
- 校准（新增 `notif/NotifCalibration.kt`，改动 `NotifListenerService`）：
  1. **同 ts 更新顺延**：同一通知 key 的新帧若 `ts` 未变但内容（头像 / 来源图标 / 标题 / 正文 / 大文本）变了，发送端把 `ts` 顺延（`prev.ts + 1`），避免对端按 `pkg|id|ts` 去重键当成重复帧丢掉（旧头像残留的直接原因之一）。
  2. **延迟复查**：聊天软件通知到达后延迟 350ms 复查一次系统活跃通知（`activeNotifications`），若与最近已发快照内容不同，补发修正帧（`ts` 顺延保证对端受理）；通知已被划掉/撤销则跳过。快照按通知 key 存在内存 LRU（上限 16 条），不落盘、不常驻增长；`onDestroy` / `onNotificationRemoved` 清理。
- 测试：新增 `NotifCalibrationTest` 8 例（内容差异判据、同 ts 顺延、ts 倒退顺延、新 ts 不倒退、延迟复查判据）；`./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 65 例、core-proto 54 例全过）。
- 耗电评估：无新增后台服务、轮询、定时任务或唤醒锁；只在既有「通知到达」事件上多几毫秒图片处理（头像提取/缩放/编码）与每条聊天通知一次 350ms 后的单次复查（一次 `activeNotifications` 读取 + 内容比较），增量耗电可忽略，故不加开关。

### 补充：聊天头像角标总开关（2026-12-17 晚，按用户要求增加）

- 设置位置：主页「通知镜像」卡片内、紧随「收到镜像通知时震动」下方，新增 `SwitchRow("显示聊天头像角标")`，副文案「关闭后本机不提取、不显示聊天会话头像，只保留来源 App 图标」。
- 存储：`Prefs.notifAvatarBadge`（键 `notif_avatar_badge`，默认 `true`，本机偏好不同步对端）。
- 生效范围：**本机双端收口**——发送端 `NotifListenerService.buildPayload` 开关关闭时不再提取/编码头像（`avatar=""`），并跳过头像校准的延迟复查；接收端 `NotifRenderer.post` 开关关闭时忽略载荷头像（`avatar=""`），只画来源 App 图标（来源图标 / `appIcon` 兜底不受影响）。
- 测试：`assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 65 例、core-proto 54 例，全过）。
- 真机（`9e1d07a6`，debug 包）：通知镜像卡片可见开关且默认开；发送测试用聊天载荷（合成红包头像）开→卡片为微信图标 + 头像角标（`9e-toggle-on.png`）；点开关→落盘 `notif_avatar_badge=false`、系统开关态变 false→再发同载荷卡片只剩微信图标无角标（`9e-toggle-off.png`）；再点回开→落盘 `true`，现场恢复默认开启。临时验证钩子已删净，双机最终装清理后的 debug 包。

## 未发布（音乐控制按钮改版 + 音量 ±1 移到音量条两侧，2026-12-17 晚）

### 改动

- `ui/components/Buttons.kt` `MediaTransportRow` 改为纯图标按钮组（按用户定稿的圆按钮 + 深色圆角主按钮样式，不再分段胶囊、不再带文字）：
  - 上一首 / 下一首：56dp 圆形，`surfaceContainerHighest` 底 + `onSurface` 图标（32dp）；禁用态统一 `onSurface` 12% 容器 + 38% 图标；
  - 播放 / 暂停：100×56dp、`RoundedCornerShape(18dp)`，`inverseSurface` 深色底 + `inverseOnSurface` 图标（34dp），深色模式自动反转为浅底深图标；保留美术模块的发光描边（`glow`）与播放中能量律动（`pulsing`），播放/暂停切换仍走快规格 `AnimatedContent`；
  - 播放图标改用 `R.drawable.ic_play`（与 `ic_pause` / `ic_skip_*` 同一套 24dp 自绘矢量），移除未再使用的 `Icons.Filled.PlayArrow` 导入。
- `MainActivity.kt` 音量区：
  - `−1` / `+1` 从标题行右侧移到 `Slider` 左右两侧（`[−1] —— 滑条 —— [+1]`）；
  - 移除滑块左侧 `ic_volume_down` 小图标与右侧 `%` 文本；标题「对端音量 xx%」改用 `volDraft` 实时显示拖动百分比（对端尚未上报时保持原提示）。
- `MainActivity.kt` `mediaLine`：去掉行首「▶ / ⏸」emoji 前缀（部分 ROM 渲染成橙色方块图标，按用户要求删除）；播放/暂停状态由「对端正在播放 / 对端已暂停」与中间按钮表达，「本机：」行同步生效。
- `MainActivity.kt` 音乐控制卡片文案整理（按用户要求）：删除副标题「① 总开关（与通知镜像互相独立）」；「② 控制方向」改为「控制方向」；删除「③ 单方向开关」小标题（两个单向开关保留）；底部状态行两句按用户要求对调：本机可控制对端时显示「本机可以被对端控制播放」，仅对端可控制本机时显示「本机可以控制对端播放」。

## 未发布（删除「内置空模块」，2026-12-17 晚）

### 改动

- 按用户要求彻底删除 P-1 验收样张模块（id `builtin_empty`，非隐藏）：
  - 删除 `app/src/main/java/com/duallink/app/module/builtin/EmptyBuiltinModule.kt`；
  - `ModuleRegistry.BUILTIN_FACTORIES` 移除该注册项，模块页现在只剩 5 个真实内置模块：电量看板 / 剪贴板同步 / 防丢报警 / 靠近自动静音 / 美术；
  - `ModuleDetailScreen` / `ModuleListScreen` 的 `@Preview` 依赖改为各自文件内的 private 假模块（id `preview_module`，名称「示例模块」；详情预览覆盖 SWITCH / TEXT / CHOICE 三种控件），不参与正式注册表。
- 兼容性：对端若仍持有旧版发来的 `/m/builtin_empty/*` 帧，注册表会按「未登记的模块，已丢弃」处理；设备 prefs 里残留的 `module_setting/builtin_empty/*` 旧键不再被读取，无害。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 65 例、core-proto 54 例全过）。
- 真机 `9e1d07a6` 打开底部「模块」页，uiautomator 列表确认只剩 5 个真实模块、无「内置空模块」（`.shots/music-icons/modules-after.png`）；双机已装新 debug 包。

### 验证

- `./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` 通过（app 65 例、core-proto 54 例全过）。
- 真机 `9e1d07a6` 浅色 / 深色模式截图核对（`.shots/music-icons/home-light.png`、`home-dark.png`）：浅色下两侧浅灰圆 + 深色图标、中间深色圆角矩形 + 白色播放图标，音量 ±1 分列滑条左右；深色模式配色自动反转、美术发光描边保留。双机已装新 debug 包；未改协议、依赖、Manifest、只读文件。

## 未发布（协议 V3 · C 档加固：ECDH + Keystore 身份密钥 + AES-GCM 载荷加密，2026-12-17）

### 背景

安全文档里 K-01 / K-02 / K-06 / K-14 的彻底方案（C 档）：每会话临时 ECDH 协商密钥 + AndroidKeyStore 长期身份密钥 + AES-256-GCM 载荷加密。此前 V2 的会话 HMAC 密钥只由双方 deviceId 与 nonce 派生，而二者在 `/hello` 里明文可见；通知 / 剪贴板 / 媒体载荷在应用层明文，只靠蓝牙链路加密。本轮把 C 档做成协议 V3，`FLAG_ENCRYPTED` 不再是空位。

### 改动

- **协议 V3（硬切，与 V2 不互通；双端必须同一构建）**：
  - `core-proto/FrameCodec.kt`：`VERSION = 3`。`encode(..., aeadKey)` 用 AES-256-GCM 加密 body（密文后附 16B tag），IV = `seq(4B BE) || nonce(8B BE)`（正好 12B，不加字段），AAD = 帧头 22B || path；带 HMAC 时 HMAC 覆盖密文态（帧头 22B + path + body 字段）。`read(..., aeadKey)` 先验 HMAC 再 GCM 解密；缺 `aeadKey` / GCM 认证失败抛 `ProtocolException`；传 `FLAG_ENCRYPTED` 但无 `aeadKey` 编码侧 `require` 拒绝（不允许假加密帧）。`MAX_LEN` 保持 16MB（按用户决策）。新增常量 `GCM_TAG_SIZE=16`、`GCM_IV_SIZE=12`。
  - `core-proto/HandshakeCrypto.kt`（新）：P-256（secp256r1）临时 ECDH（`generateEphemeral` / `parsePublicKey` 校验长度、P-256 曲线参数、点在曲线上且非无穷远点 / `sharedSecret`）；`helloSignaturePayload` = `"DualLink/HELLO/v3"` + 长度前缀(deviceId, nonce, eph)；`verifyHelloSignature`（SHA256withECDSA）；对称 `buildTranscript`（两端 `(deviceId, nonce, eph, idPub)` 按字典序排序）；`deriveSessionKeys` = HKDF-SHA256（salt = SHA-256(transcript)，info = `"DualLink/V3/session-keys"`，64B → `hmacKey` 32B + `aeadKey` 32B）；`hkdfSha256`（RFC 5869）；`deriveSession` 一步完成。
  - `core-proto/IdentityKey.kt`（新）：`IdentityKey` 接口（公钥 SPKI + `sign`）、`IdentityKeys.fingerprintHex / shortFingerprint`。
  - `app/security/IdentityKeyStore.kt`（新）：AndroidKeyStore 别名 `duallink_identity_v1`，EC P-256、`PURPOSE_SIGN|VERIFY`、摘要仅 SHA-256、不要求用户认证；懒加载缓存；失败返回 null 并落日志，**不降级软件密钥**；读出公钥再用 `HandshakeCrypto.isValidPublicKey` 复核；每次签名新建 `Signature("SHA256withECDSA")`。
  - `app/link/LinkHub.kt`：`buildHello` 升 `v=3`，新增 `eph`（临时公钥）/ `idPub`（身份公钥）/ `sig`（身份签名）Base64 字段，失败发空串并日志；`onPeerHello` 在 `admitPeer` **之前**解析并校验 eph / idPub / 验签（缺或错一律 `rejectPeer`，不写信任列表 / 不写绑定）；`admitPeer` 后做身份公钥 TOFU 绑定（`Prefs.peerIdentityKeys`：首次记录并日志「首次绑定对端身份密钥 xxxx」，之后不一致拒连并提示换机 / 清数据 / 疑似中间人）；随后 `session?.establishCrypto(...)` 失败即 `rejectPeer`；握手完成日志加身份短指纹。
  - `app/link/LinkSession.kt`：单字段 `sessionKeys: HandshakeCrypto.SessionKeys?`（@Volatile 一次赋值）+ `ephemeral` 临时密钥对；`attach()` 每会话重新生成临时密钥与会话 nonce；`localEphemeralSpki / localEphemeralBase64`；`localIdentityProvider` 注入点；`establishCrypto(peerDeviceId, peerNonce, peerEphemeralSpki, peerIdentitySpki): Boolean` 走 `HandshakeCrypto.deriveSession`，失败返回 false（不退回静态派生）；`send()` 非 `/hello` 必须密钥就绪并带 `hmacKey + aeadKey`；读循环按当前快照读取，非 `/hello` 帧必须同时 `isAuthenticated && isEncrypted`（否则 `ProtocolException` 断链）；`dispatch` 在 `sessionKeys` 已建立后忽略重复 / 重放的 hello；`replyPong` 无密钥丢弃、直写与回退都带两把密钥；`injectAttack` 适配加密帧（valid / stale / badhmac / tamperbody 带 aead，noauth 为明文无密钥帧）；`closeSocketQuietly` 清 keys + ephemeral。
  - `app/link/LinkService.kt`：注入 `localIdentityProvider = { IdentityKeyStore.get() }`。
  - `app/prefs/Prefs.kt`：新增 `peer_identity_keys`（`deviceId\u0001Base64(SPKI)` 的 StringSet）、`peerIdentityKeys`、`rememberPeerIdentityKey`；`resetPeerBinding()` 同步清身份绑定。
  - 未改 Manifest、依赖、只读文件、版本号。

### 边界

- **版本硬切**：V2 对端（beta9 及更早）在帧头版本校验即被拒（`协议版本不匹配：期望 3`）；V3 双端必须同包。
- `/hello` 本身仍明文（内含 deviceId、nonce、eph、idPub、sig；不含任何业务载荷）；业务帧全部加密 + HMAC。
- 首次配对仍为 TOFU：首次见到某 deviceId 时记下其身份公钥，之后强绑定；不提供带外指纹核对。
- 清除应用数据 / 卸载重装会丢 Keystore 身份密钥 → 对端身份绑定不一致而拒连，需在本机首页点「解除绑定」后重新配对。
- 重放 / 重绑：每会话临时 ECDH 密钥对与会话 nonce 都重生成（前向保密 + 跨会话重放作废）；握手完成后忽略重复 hello。

### 验证

- 单测：`./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test` `BUILD SUCCESSFUL`（app 65 例、core-proto 80 例全过）。
  - `FrameCodecTest` 30 例（新增 11 例加密相关：加密 + HMAC 往返与长度含 tag/HMAC、线上字节不含明文、空 body 加密、缺载荷密钥、错误密钥、密文篡改 GCM 失败、带 HMAC 篡改先被 HMAC 拦、seq 改导致 IV/AAD 变、半包、aeadKey 长度、同明文不同 IV 密文不同）。
  - `HandshakeCryptoTest` 15 例（RFC 5869 测试向量 1 / 3、HKDF 长度越界、两端派生一致、换临时公钥 / 任一握手字段即换密钥、摘要与传参顺序无关、畸形公钥 / 篡改点 / 非 P-256 曲线拒绝、非法公钥派生抛异常、签名验签各字段篡改失败、长度前缀防歧义、指纹）。
- 真机双机（`9e1d07a6` Xiaomi 17 Max / HyperOS 3 ↔ `2edfbb59` Redmi Note 12 Turbo / ColorOS 17，同 debug 包）：
  - 首次握手：两端日志 `身份密钥就绪｜指纹 …（AndroidKeyStore P-256）`（9e=446bde8dcd574ee3、2e=7f8c43a38da967c1）、`首次绑定对端身份密钥 …`、`会话密钥已建立｜…｜P-256 ECDH + HKDF（协议 V3）`、`握手完成｜…｜身份 …`；重启进程重连不再出现「首次绑定」（绑定复用、指纹一致）。
  - 加密心跳：空闲 15s ping/pong（直写 pong）正常，多次 RTT 186~394ms，无协议错误。
  - 加密通知镜像：2e 临时把 `com.android.shell` 加入白名单后 `cmd notification post` → 9e 日志 `← 收到通知 Shell：V3测试通知｜…`；测试后 2e 的 `duallink_prefs.xml` 已按备份原样写回（2760B、白名单无 shell）。
  - 注入用例（9e → 2e）：`valid` 对端收到并解密 ping（98B）回 pong；`replay` / `stale` 判 `丢弃重放/陈旧帧 /ping`；`badhmac` / `tamperbody` 判 `协议失步：HMAC 校验失败` 并自动重连重建 V3 会话；`noauth` 明文帧判 `协议失步：收到未认证或未加密帧 /ping（协议 V3 要求业务帧加密并带 HMAC）` 并自动重连恢复。
  - **实测中修掉的一个竞态**：`LinkSession.attach()` 原先先启动读循环再入队本端 hello，读循环可能先收到对端 hello 并触发应用层立刻回加密帧，抢在本端 hello 之前上线，对端无密钥读到后报「帧带 HMAC 但本端没有密钥」断链（首次实测第 1 轮出现）。已改为先 `helloProvider` 入写队列（seq=1、明文）再启动 writer / reader / watchdog，修正后首轮握手直接成功。
  - 未实测：旧版 V2 包与 V3 混装的拒连（按单测版本校验与硬切断定）；身份公钥不一致（换机 / 清数据）的真机拒连路径（需清数据破坏现场，仅代码路径 + 验签单测覆盖）。

## 未发布（设置页顶部加「项目地址」卡片，2026-12-17）

### 背景

方便用户以后找更新：把项目仓库地址放在设置页最上方，随时能打开或复制。

### 改动

- `MainActivity.kt`：
  - 新增常量 `PROJECT_URL = "https://github.com/MHANSERC/DualLink"`。
  - `SettingsPane` 顶部（「设置」标题下方、主页编辑之前）新增 `SectionCard`「项目地址」：图标 `ic_link`、副标题「源码与更新包都在这里」、主色显示 URL；内容区两个按钮——`FilledTonalButton`「打开主页」（`ACTION_VIEW` 交给系统浏览器，失败只落日志不崩）与 `OutlinedButton`「复制链接」（写剪贴板并在日志面板提示）。
  - 新增 `openProjectUrl(ctx)` / `copyProjectUrl(ctx)` 两个辅助函数。
  - 补充 `SettingsPane` 浅色 / 深色 `@Preview`（示例 `RomGuide.Guide` + `HomeLayout.defaultOrder`）。
  - 未改 Manifest / 依赖 / 只读文件 / 版本号；App 仍不声明 `INTERNET`（仅外部浏览器打开链接）。
- `README.md`：功能现状表「主页编辑」行后补一条本项目地址入口说明（设置页顶部，可打开 / 复制）。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` 通过（app 65 例全过）。
- 双机（`9e1d07a6` / `2edfbb59`）装新 debug 包：9e 设置页实测卡片位于页面最上方（`.shots/settings-project-url.png`，深色主题）；点「复制链接」日志「项目地址已复制：https://github.com/MHANSERC/DualLink」；点「打开主页」日志「已打开项目主页：…」并拉起系统浏览器入口（HyperOS 首次弹跨应用确认框 `ConfirmStartActivity`，属 ROM 正常行为）。
- 两机恢复前台后 V3 链路保持已连接，加密心跳正常（RTT 171 / 441ms）。

## 未发布（移除音乐播放律动灯光，2026-12-17）

### 背景

用户要求删掉主页「音乐控制」卡片播放/暂停键上的律动灯光（播放中贴边随机起伏的能量柔光）。

### 改动

- `ui/components/Buttons.kt`：`MediaTransportRow` 移除 `pulsing` 参数及其 `energyBorder(active = true)` 律动分支，播放/暂停键固定为静态外观（美术模块「能量发光」开启时仍保留原静态描边与同色投影）；KDoc 同步。
- `MainActivity.kt`：音乐控制卡片调用 `MediaTransportRow` 时不再传 `pulsing`（原来按 `CONNECTED && peerMediaState.playing && homeVisible` 计算）；`homeVisible` 仍供电量看板使用，保留。
- `module/builtin/ArtModule.kt`：模块说明里「充电、播放时…能量律动」改为「充电时…能量律动」（summary 与「开关与三项设置」两处）。
- `README.md`：美术皮肤一行同步去掉「对端播放时边线柔光律动」。
- 未改 Manifest / 依赖 / 只读文件 / 版本号；充电律动（电量看板）与连接按钮逻辑不动。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` 通过（app 65 例全过）。

## v1.1-RC（versionCode 11，2026-12-17）

首个 RC：在 v1.1-beta9 基础上，合入协议 V3 加密加固、镜像通知彩色图标、音乐控制改版、主页编辑与项目地址卡片等本日全部改动，并移除音乐播放律动灯光。

### 相对 v1.1-beta9 的主要变化

- **协议 V3 · C 档加固（重点）**：每会话临时 P-256 ECDH + HKDF-SHA256 派生 `hmacKey` / `aeadKey`；AndroidKeyStore 长期身份密钥（别名 `duallink_identity_v1`）+ `/hello` 身份签名 + TOFU 身份公钥绑定（`peer_identity_keys`）；所有业务帧 AES-256-GCM 加密并带 HMAC（IV=seq‖nonce，AAD=帧头‖path）。收口 K-01 / K-02 / K-06 / K-14。**V3 硬切，与 V2 不互通，双端必须同包**；清数据 / 重装丢身份密钥后需「解除绑定」重配。
- **镜像通知彩色图标**：来源 App 图标 + 聊天会话头像角标（QQ / 微信 / 信息），未装来源 App 时用发送端随帧携带的 `appIcon` 兜底；「显示聊天头像角标」总开关（默认开）；350ms 延迟头像校准 + 同 ts 顺延。
- **音乐控制**：播放控制改为圆按钮 + 深色圆角主按钮（纯图标）；音量 ±1 档移到滑条两侧；去掉状态行首 emoji；播放/暂停键不再随播放起能量律动（充电律动保留）。
- **新增内置模块**：低电量提醒 / 电量看板（#17）、防丢报警（#20）、靠近自动静音（#21）、剪贴板同步（收到即自动写入，凭据过滤默认关）；删除验收样张「内置空模块」，模块页只留 5 个真实模块。
- **主页与设置**：设置 → 主页编辑（长按拖动排序 + 落位动画）；设置页顶部新增「项目地址」卡片（`https://github.com/MHANSERC/DualLink`，可打开 / 复制）；通知镜像卡并入「消息同步应用」；设置独立进底部胶囊导航；二级页缩放转场；镜像通知会话历史页。
- **首启引导**：5 步合一（角色 → 蓝牙权限 → 配对与连接 → 通知使用权 → 电池与后台）。
- **美术皮肤（energy）**：可整体开关；状态圆点 / 主按钮发光、卡片叠层、充电边线律动；说明文案同步去掉播放律动。
- **安全**：保留 A1（`ClipGrabActivity` 不导出）、A4（非 debuggable 包忽略 `debug_inject`）、B1（会话 nonce 混入密钥）；按用户决策回退 A2 / A3（剪贴板默认收到即写、不做内容拦截）与 B2（单帧上限保持 16MB）；单帧上限 16MB。
- **修复**：release 包电量看板不刷新；二级页慢速轻扫不滚动；防丢通知渠道换新 ID；剪贴板透明页吃触摸 / 过早判失败；握手帧竞态（attach 先入队 hello 再启动读循环）。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test`：BUILD SUCCESSFUL（app 65 例、core-proto 80 例全过）。
- `assembleRelease`（R8）通过；产物 zipalign + debug keystore 签名 `DualLink_1.1-RC.apk`。
- 双机（`9e1d07a6` Xiaomi 17 Max / HyperOS 3 ↔ `2edfbb59` Redmi Note 12 Turbo / ColorOS 17）实测：协议 V3 握手 / 身份提交 / TOFU 复用、加密心跳、加密通知镜像、`valid / replay / stale / badhmac / tamperbody / noauth` 六类注入与自动重连、设置页项目地址卡片打开 / 复制、移除音乐律动后界面渲染。
- 未真机覆盖：旧 V2 包混装拒连、身份公钥不一致拒连路径（均以单测 / 代码路径判定）。

## 未发布（首页标题去掉 M0 阶段标记，标题改为跟随 app_name）

### 改动

- `MainActivity.kt`：首页顶部标题由硬编码 `Text("DualLink · M0")` 改为 `Text(stringResource(R.string.app_name))`，去掉 M0 阶段标记；标题与 `@string/app_name` 绑定，之后改软件名只需改 `res/values/strings.xml` 一处，桌面名与首页标题自动一致。
- 未改 Manifest / 依赖 / 只读文件 / 版本号；`m0/RfcommM0.kt` 的 SDP 服务名 `DualLink-M0`、UUID 与日志 TAG 属内部协议标识，与显示标题无关，保持不动。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug` 通过（仅既有 Slider deprecated 警告）。

## 未发布（适配联想摩托罗拉 myui / My UX，2026-12-20）

### 背景

扩展 ROM 识别与保活引导到联想摩托罗拉（国行 myui、海外 My UX）。myui 的权限管理、后台运行、应用自启都绑在自带「手机管家」（`com.motorola.deviceguard`，APK 名 PrcSecurityCenter）上，且系统设置里还有「应用待机优化」「应用启动管理」两层电池限制，通用 AOSP 引导覆盖不到。

### 改动

- `rom/RomGuide.kt`：
  - `Rom` 新增 `MYUI("联想摩托罗拉（myui / My UX）", "myui")`。
  - 加权识别：系统串含 `MYUI` / `ZUI`（3 分）；包 `com.motorola.deviceguard`（2 分，国行 myui 手机管家，海外 My UX 无此包）；厂商字段 `motorola` / `lenovo` / `zuk`（1 分，海外 My UX 靠这条兜底命中）。
  - 新增 `MYUI` 引导 6 步（文案取自摩托罗拉官方帮助中心与联想客服 FAQ）：手机管家 → 实用工具 → 后台运行（允许后台运行，旧版「后台运行智能」选「允许」）；手机管家 → 实用工具 → 应用自启 → 允许；应用管理 → DualLink → 应用的电池用量 → 允许后台使用（或 电池 → 应用待机优化 → 关「应用已优化」、待机休眠优化「无优化」）；电池 → 应用启动管理（新版「管理后台应用」）→ 自动启动 / 二次启动 / 始终允许；通知 → 应用通知 → DualLink → 允许通知与锁屏；多任务界面锁定 DualLink。
  - 深链候选：`launchable("com.motorola.deviceguard")`（按包名启动手机管家桌面入口，内部 Activity 名逐版本变化，不走显式 comp）→ 应用详情页 → 忽略电池优化列表。新增私有 `launchable(pkg)`（ACTION_MAIN + CATEGORY_LAUNCHER + setPackage）。
- `rom/NearbyPermGuide.kt`：`MYUI` 权限路径「设置 → 应用 → 应用管理 → DualLink → 权限 → 附近的设备」；候选沿用「应用详情页排第一 + 系统权限控制器兜底」（手机管家权限页 Activity 名未知，不猜）。
- `AndroidManifest.xml`：`<queries>` 增加 `com.motorola.deviceguard` 包可见性声明（只加 package 查询，未动第三方 SDK 的 permission / provider / service）。
- `README.md`：ROM 识别列表与未实测机型说明补上 myui（联想摩托罗拉）。
- 未改依赖 / 只读文件 / 版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest`：BUILD SUCCESSFUL（既有的 Slider deprecated 警告，单测全过）。
- 真机验证：**待补测**（需联想摩托罗拉设备：核对识别依据与分值、手机管家跳转、附近设备权限页、后台保活效果）。

## 未发布（修复 ColorOS 后台调音量失效：闭环相对步进 + 稀疏档位适配，2026-12-20）

### 背景

实测向 ColorOS 17 备用机发 `SET_VOLUME`（43% / 67% / 50%），对端 DualLink 不在前台时音量完全不变（回到前台才生效）。真机日志定位到两个事实：

1. ColorOS（OPPO / 一加 / realme，Android 12+）后台会静默忽略 `setStreamVolume(..., 0)`：不抛异常、读回也不变；但 `adjustStreamVolume` 的后台步进**仍然生效**（实测 60→70）。
2. 这台 ColorOS 的音量刻度是 `0..160`、**每档 10**（`getStreamMaxVolume` = 160），不是每档 1。第一版兜底把「目标 - 当前」当步数重复 `adjustStreamVolume(FLAG_SHOW_UI)`，一步冲到顶/底，真机表现为「会真的变音量，但只有 0% 和 100%」。

### 改动

- `media/MediaBridge.kt`：
  - `setVolumePercent`：静默 `setStreamVolume` 后读回校验（`settleVolume`，最多 2×30ms）；未到位先看是否被量化 ROM 吸附到更近可达档（接受），否则走 `driveVolumeTo` 相对步进闭环逼近。
  - 新增 `driveVolumeTo`：**不假设步长**，每次 `adjustStreamVolume` 后读回真实档位，到目标即停；穿过目标（或到头无变化）即停并取更近的一侧；第一次步进读回不动视为被 ROM 拦下。先静默步进（ColorOS 后台可行、不弹面板），静默也不行才带 `FLAG_SHOW_UI` 重试。
  - `adjustVolumeSteps`（±1 档）：判据改为「有变化 / 已到头无变化即成功」，不再假设每步 1 档；静默步进完全不动时带 `FLAG_SHOW_UI` 重试一次。
  - 删除上一版 `awaitVolume` / `applyVolumeWithUi`（固定步长假设的兜底）。
- `link/LinkHub.kt`：`routeMediaState` 日志「← 对端播放」末尾补 `｜音量 xx%`（或「音量未上报」）。
- 未改协议 / 依赖 / Manifest / 版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest`：BUILD SUCCESSFUL。
- 第一版兜底真机日志（ColorOS 后台，`2edfbb59` 22:11 实测）：`静默相对调音量未生效（60 → 70，目标 61/160，1 档）`、`带系统音量面板重试仍未生效（最终档位 0/160）` → 定位到档位粒度 10，用户反馈「会真的变音量，但是只要 100% 和 0%」。
- 第二版已装 `2edfbb59`（22:13:44，versionCode 11），真机复测通过（用户确认；22:14:45–22:15:00 logcat）：后台状态下连续发 51% / 72% / 20% / 80% / 40%，日志依次 `静默设置媒体音量未生效（42 → 42，目标 82/160，51%）…改用相对步进逼近目标` → `静默相对步进生效：媒体音量 51% → 档位 82/160（目标 82）`，后续分别落到 112/160、32/160、132/160、62/160（最近可达档，相邻步进 10）；全程未触发 `FLAG_SHOW_UI` 面板路径。前台 / `setStreamVolume` 成功的场景不变（22:14:40 `媒体音量设为 26% → 档位 42/160`）。

## 未发布（音乐控制 P0 收尾：拖动竞态、发送闭环、对端总开关门控，2026-12-20）

### 改动

- `MainActivity.kt`：
  - 音量滑块新增 `volDragging`：拖动期间 `/media/state` 回推不再覆盖 `volDraft`（上一条指令 500ms 的回推若落在拖动中途，会把松手要发的值改回旧值）；松手发送失败时回退到对端当前上报值。
  - 新增 `peerMediaOn` 轮询状态（来自 `LinkHub.peerMediaEnabled`）：对端音乐控制总开关关闭时，播放 / 切歌 / 滑块 / ±1 一并禁用；警告文案更新为「本机控制已禁用（指令会被对端拒收）」。
- `LinkHub.kt`：`sendMediaCmd` 发出前检查 `peerMediaEnabled`，关着直接拦截并记日志；检查 `session.sendText` 返回值，密钥协商窗口 / 刚断链时记「✗ 媒体指令未发出」并返回 false（旧实现照样记「→ 发出…」并返回 true）。
- `LinkSession.kt`：`send()` / `sendText()` 返回值改为 `Boolean`（未连接 / 会话密钥未就绪 / 写队列已关闭返回 false）；其他调用点忽略返回值不受影响。
- 未改协议 / 依赖 / Manifest / 版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest`：BUILD SUCCESSFUL（仅既有 Slider deprecated / ExperimentalCoroutinesApi 警告）。
- 已装 `2edfbb59`（22:22:15，versionCode 11），待真机复测：① 拖动中途有回推不再把松手值改回旧值；② 对端关闭音乐控制后本机控件禁用且日志给出原因；③ 重连后密钥未就绪时点按显示「✗ 媒体指令未发出」而不是假成功。

## 未发布（镜像通知图标/头像改 WebP 有损压缩，降低蓝牙传输耗电，2026-12-20）

### 背景

真机 batterystats（`2edfbb59`，自上次充电 3h46m）显示 DualLink 估算耗电 6.66 mAh，其中蓝牙 6.64 mAh（99.6%），蓝牙流量接收 3.97MB / 发送 236KB；载荷里占大头的是每条镜像通知都随帧携带的 appIcon（96px PNG，单张上限 24KB）与聊天会话 avatar（单张上限 24KB）。PNG 编码体积偏大，换 WebP 有损可显著削减每条通知的字节数。

### 改动

- 新增 `notif/NotifImageWebp.kt`：`Bitmap.compressWebp(quality)` 统一入口——API 30+ 用 `WEBP_LOSSY`，API 26~29 用已废弃的 `WEBP`（quality<100 即 lossy）。
- `notif/NotifAppIcon.kt`：96px 来源 App 图标编码 PNG → WebP 有损 q=85；仍超 24KB 时降 64px 再试；按包名编码缓存与协议字段（appIcon Base64）不变。
- `notif/NotifAvatar.kt`：96px 会话头像编码 PNG（超限退白底 JPEG）→ WebP 有损 q=85，超限降 64px 再试；去掉白底 JPEG 分支。
- 接收端 `BitmapFactory` 原生解 WebP，`NotifAppIcon.decodeBitmap` / `NotifAvatar.decodeBitmap` 的尺寸与长度上限校验未改；协议不变。
- 未改 Manifest / 依赖 / 版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest`：BUILD SUCCESSFUL（首次编译因扩展函数误写成普通调用失败，已修）。
- 已装两台设备（`2edfbb59`、`192.168.1.145:43073`），小米端重新打开后双机重连、握手与 `/sync` 对账正常、无崩溃；待用户用 QQ / 微信 / 短信实测图标与头像角标显示正常，并观察蓝牙流量下降。

## 未发布（省电小优化：MediaBridge 音量监听门控 + appLabel 缓存，2026-12-20）

### 背景

batterystats 评估里 CPU 侧还有两处可削：① `MediaBridge.watchVolume` 监听整张 `Settings.System`，部分 ROM（MIUI / HyperOS）任何系统设置变化都会回调根 uri，进而 `emit()` → `snapshot()` → `PackageManager` 查应用名——即使「音乐控制」总开关关着（默认关）也照跑；② `snapshot()` 每次回调都调 `getApplicationLabel`。

### 改动

- `media/MediaBridge.kt`：
  - 音量 ContentObserver 回调增加 `ctx.mediaEnabled` 门控：音乐控制总开关关闭时直接 return（不 snapshot、不查 PackageManager）；打开开关后 `pushMediaDirectionConfig → refreshMediaState()` 会补推，状态不丢。旧版单参 `onChange` 同样门控。
  - 新增 `appLabelCache`（`ConcurrentHashMap<String, String>`，上限 64，超限清空）按包名缓存应用名，`appLabel()` 先查缓存。
  - 未改协议 / 依赖 / Manifest / 版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest`：BUILD SUCCESSFUL（首次编译因 `mediaEnabled` 导入路径误写成 `com.duallink.app.prefs.mediaEnabled`，应为 `Prefs.mediaEnabled`，已修）。
- 已装两台设备（22:37），小米端重新打开后双机重新握手成功（2edfbb59 服务端监听 ↔ 小米连上、握手完成、靠近静音生效），媒体控制已就绪；待用户复测音乐控制（开关切换 / 音量 / ±1）。

## 未发布（#18 找手机：闹钟通道强响 + 循环震动 + 通知停止，2026-12-20）

### 背景

阶段四 #18：`/find/ring` `/find/stop` 此前只在 `Paths.kt` 有常量、全库零引用（隐形状）。方案 §7.1 定「找手机留 A 区」（不通过 P-2 的 zip 模块外置），本次按内置模块 `builtin_find` 落地：帧仍走预留历史路径，对端帧到达即同步执行。

### 改动

- 新增 `module/builtin/FindModule.kt`（id `builtin_find`，名「找手机」v1.0.0）：
  - `legacyPaths` 认领 `Paths.FIND_RING` / `Paths.FIND_STOP` → 模块内 `ring` / `stop`；另开 `/m/builtin_find/ping` 自检；`frames()` 含 ring / stop / ping。
  - 声明式设置：响铃最长时长（30 / 60 / 120 秒，默认 60 秒，非法值兜底 60）、同时震动（默认开）、强制调到最大音量（默认开）。
  - 发送侧 `ringPeer` / `stopPeer`：校验模块启用、能力网关 `find.ring`（Capability.FIND_DEVICE）、新增的 `ModuleHost.isConnected`（只读，LinkHub 实现 `state == CONNECTED`）；`hasRingGrant` / `grantRing` 供 UI 一键授权。
  - 接收侧 `ring` → `FindAlarm.start`；`stop` → `FindAlarm.stop`（幂等）；模块停用时注册表直接丢弃并在日志说明。
  - 说明页（about）：用法、静音 / 勿扰边界（USAGE_ALARM 静音下可响；勿扰把闹钟也静音时无法绕过，不假装能穿透）、不受角色 / 镜像开关 / 白名单影响、停止与收尾。
- 新增 `module/builtin/FindAlarm.kt`（呈现层）：
  - 循环闹钟铃声：Ringtone + `USAGE_ALARM`；API 28+ `isLooping=true`，API 26/27 用 1 秒看门狗续播。
  - 强制提音量：闹钟流临时调到最大（`setStreamVolume` 被 ROM 后台拦截时改走 `adjustStreamVolume` 闭环步进，必要时带 `FLAG_SHOW_UI`），停止后恢复原档位。
  - 循环强震动：`NotifHaptics.vibratePattern(..., repeat = 0)`（`USAGE_ALARM` 波形）；`NotifHaptics.cancel(ctx)` 新增用于停止。
  - 高重要级通知（渠道 `duallink_find_ring_v1`，渠道静默避免与自播铃声叠音）：「对方正在找这台手机」+「停止响铃」动作（显式广播 → `FindStopReceiver`，`exported=false` 接收器，Manifest 新增声明）。
- `ModuleRegistry` 注册 `FindModule`；`DualLinkModule.kt` 给 `ModuleHost` 增 `isConnected` 默认属性并在 `LinkHub` moduleHost 实现。
- 新增 `ui/FindActionCard.kt`：模块详情页「找手机」操作卡（本机正在响时显示「停止本机响铃」；「让对端响铃 / 授权并响铃」+「停止对端响铃」；结果 / 未授权 / 停用提示；含浅色、深色预览），在 `ModuleDetailScreen` 按 `FindModule.MODULE_ID` 插入。
- `MainActivity` 首页「连接」卡：已连接且模块启用时显示「找手机」「停止响铃」快捷按钮 + 结果提示。
- `README.md` 模块列表补「找手机」；未改协议版本 / 依赖 / 版本号。

### 验证

- 单测：新增 `FindModuleTest` 5 例（合法档位解析、去空白与无单位数字、非法/越界退回默认 60 秒、默认值落在选项里、legacy 路径认领与 frames 键）；`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` BUILD SUCCESSFUL。
- 真机双机（小米 `192.168.1.145:43073` ↔ ColorOS `192.168.1.228:39923`，同 debug 包）：
  - 模块列表出现「找手机 v1.0.0 内置 builtin_find」，详情页操作卡与声明式设置渲染正常；首次点「授权并响铃」→ 授权 `find.ring` 并发出指令。
  - 发送端日志 `🔔 → 向对端发出找手机响铃指令（最长 60 秒）`；接收端日志 `🔔 ← 对端发起找手机：本机立即响铃 60 秒（震动=开，强制提音量=开）：闹钟音量临时提到最大（原 12 档，停止后恢复） + 循环响铃（USAGE_ALARM） + 循环震动 + 高优先级通知（带「停止响铃」按钮）`。
  - 接收端 `dumpsys audio`：`STREAM_ALARM` streamVolume 12 → 16（Max 16）；`dumpsys notification`：渠道 `duallink_find_ring_v1` importance=4，通知 tag `duallink:find_ring` category=alarm，动作「停止响铃」为 PendingIntent broadcast。
  - 接收端退后台（按 HOME）后再发起：仍立即响铃并提音量至 16，不依赖前台。
  - 发送端点「停止对端响铃」：接收端日志 `找手机：响铃已停止（对端点了「停止响铃」）`、`dumpsys audio` 回到 12/16、通知清除；重复 stop 帧幂等（`收到停止响铃指令（本机当前没有在响）`）。
  - 未真机覆盖：通知栏「停止响铃」按钮实际点击（ColorOS 上 adb 无法展开通知栏；接收器与停止逻辑同一函数，已由发送端 stop 与代码路径确认）、60 秒自动停止计时器（代码路径确认）、首页「连接」卡快捷按钮未点测（编译通过，与操作卡同一入口）。

## v1.1-RC2（versionCode 12，2026-12-21）

第二个候选发布版：在 v1.1-RC 基础上合入 12-18 ～ 12-20 的修复与功能改动，并补齐首页中英双语 README。

### 相对 v1.1-RC 的主要变化

- **#18 找手机（内置模块 `builtin_find`）**：认领预留历史路径 `/find/ring` `/find/stop`（legacyPaths）+ `/m/builtin_find/ping` 自检；对端帧到达即以闹钟通道（`USAGE_ALARM`）循环强响铃 + 循环震动 + 高优先级通知（带「停止响铃」按钮），闹钟音量临时提到最大、停止后还原；声明式设置 3 项（响铃最长时长 30/60/120 秒、同时震动、强制提音量）；发送侧走能力网关 `find.ring` 授权，首页「连接」卡加「找手机 / 停止响铃」快捷按钮，模块详情页加操作卡；`FindModuleTest` 5 例。
- **修复 ColorOS 后台调音量失效**：ColorOS（Android 12+）后台静默忽略不带 UI 标志的 `setStreamVolume`，且该 ROM 音量刻度为 0..160、每档 10；`MediaBridge` 改为读回校验 + `driveVolumeTo` 闭环相对步进（不假设步长、到目标即停、穿目标取近侧），静默步进可行时不弹系统音量面板；`adjustVolumeSteps` 改「有变化或已到边即成功」；`/media/state` 日志补音量。
- **音乐控制 P0 收尾**：滑块拖动竞态（拖动期间 `/media/state` 回推不覆盖草稿）；`LinkSession.send()/sendText()` 返回 `Boolean`，`LinkHub.sendMediaCmd` 校验对端音乐控制总开关与发送结果；对端关闭时本机播放/切歌/滑块/±1 一并禁用。
- **ROM 适配扩展**：新增联想摩托罗拉 `myui / My UX`（`Rom.MYUI`，加权识别：系统串 MYUI/ZUI 3 分、包 `com.motorola.deviceguard` 2 分、厂商 motorola/lenovo/zuk 1 分；6 步保活引导 + 手机管家深链；`NearbyPermGuide` 路径；Manifest `<queries>` 加 `com.motorola.deviceguard`）。
- **省电**：镜像通知图标 / 聊天头像改 WebP 有损压缩（q=85，超 24KB 降 64px）；`MediaBridge` 音量监听加 `mediaEnabled` 门控，`appLabel` 加 LRU 缓存（上限 64）。
- **首页与文档**：首页标题去掉 M0 阶段标记，改为跟随 `@string/app_name`；README 补全英文版（简体中文 | English）；同步待办清单。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test`：BUILD SUCCESSFUL。
- #18 双机真机（小米 HyperOS ↔ ColorOS 17 移植包）：模块详情 / 授权并响铃 / 闹钟音量 12→16 / 高优先级通知 `duallink_find_ring_v1` / 退后台仍响 / 停止后还原 12 与通知清除 / 重复 stop 幂等，均通过；待补测：通知栏「停止响铃」按钮点击、60 秒自动停、首页快捷按钮。
- ColorOS 后台调音量真机复测通过（后台连续 51% / 72% / 20% / 80% / 40% 均静默相对步进生效，未弹面板）。
- 音乐控制 P0 真机复测通过；WebP 图标显示正常；myui 仅代码分支与引导文案，待真机验证。
- 未改协议版本（仍为 V3，与 v1.1-RC 可互通）。

## 未发布（修复镜像会话历史串台：不同对话的历史消息混在一起，2026-12-22）

### 问题

用户反馈镜像通知的历史消息会参杂进错误的对话里。

### 根因

- 收端会话键只有 `pkg|id`（对端通知 key）。部分聊天应用会把同一个通知 id 切换给不同联系人使用（或 id 相同、标题切到另一个会话），新会话的消息于是被追加进旧会话的历史桶；通知卡与历史详情页都按该桶取历史，导致 A 对话里出现 B 对话的消息。
- 同时通知每次更新若携带整段 InboxStyle 多行快照，原 `historyOf` 只把新帧逐行与「最后一条」比较，会把已在历史里的旧行再次追加（`[m1,m2]` 后收到 `[m1,m2,m3]` 变成 `[m1,m2,m1,m2,m3]`）。

### 改动

- 新增 `notif/NotifHistory.kt`（纯 Kotlin，无 Android 依赖）：
  - `normalizeTitle`：剥掉标题尾部未读角标（半/全角括号、方括号，`N条新消息 / 条未读 / 条消息 / 条`，可连续剥），普通括号不误伤。
  - `sessionKey`：会话键改为 `pkg|id|归一化标题`（标题为空时退回 `pkg|id`）。同 id 换联系人自然分桶；同一会话未读角标 `(2条新消息)`→`(7条新消息)` 仍归一为同一键；同名不同 id 不合并。
  - `merge`：整段快照按「已有历史尾部 == 新快照前缀」求最大重叠，只追加新增行并刷新重叠行时间戳；兼容最新在前的倒序快照；单条同文更新只刷新时间戳；乱序补发仍按 ts 重排；裁到 60 条上限。
- `notif/NotifRenderer.kt`：`keyOf` 委托 `NotifHistory.sessionKey`；`historyOf` 委托 `NotifHistory.merge`；删掉内联的 `linesOf` / 旧逐行追加逻辑；`Entry` 改用 `NotifHistory.Entry`；其余通知渲染、tag / id、撤下防抖、对账逻辑未动。
- `notif/MirrorHistoryActivity.kt`：`entries` 类型改 `NotifHistory.Entry`，会话 extra 注释同步。
- 未改协议（仍 V3）、依赖、Manifest、版本号。

### 验证

- 新增 `NotifHistoryTest` 17 例（角标归一化 3、会话键 4、拆行 2、合并 8），`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` BUILD SUCCESSFUL（17/17 通过，既有单测全过）。
- 真机验证：待补（需对端发来不同会话通知后点开历史页确认不再串台、同会话快照更新不重复）。

## 未发布（省电：通知图标/头像编码移到方向与白名单过滤之后，2026-12-22）

### 背景

2026-12-22 耗电排查发现：`NotifListenerService.onNotificationPosted` 先 `buildPayload(sbn)`（其中包含会话头像截取 + WebP 编码、来源 App 图标编码），再交给 `LinkHub.onLocalNotification` 做方向与白名单判断；被过滤掉的通知（镜像关闭、方向不允许、不在白名单）在这之前已经白做了整套图片处理。另外 `onNotificationRemoved` 构造消除帧时也会先编码头像/图标、再 `copy(avatar="", appIcon="")` 丢弃，纯属浪费。

### 改动

- `notif/NotifListenerService.kt`：
  - `buildPayload(sbn, withIcons: Boolean = true)`：`withIcons=false` 时不提取头像、不编码图标（返回空串）；标题/正文/多行解析与全部过滤条件保持原样。
  - `onNotificationPosted`：先只做轻量解析（`withIcons=false`），把「补图标」作为 enrich 回调交给 `LinkHub.onLocalNotification`，只有通过方向 + 白名单后才执行 `enrichPayload`（头像 + 图标编码）并 `alignWithPrevious`；返回 null（被过滤）时直接结束，不再排程头像校准。
  - 新增 `enrichPayload(sbn, header)`：在已通过过滤的轻量载荷上补 `avatar` 与 `appIcon`。
  - `onNotificationRemoved`：改用 `buildPayload(sbn, withIcons = false)`，不再做无用图片编码。
  - 头像校准 `calibrateAvatar` 仍用 `buildPayload(active)`（默认 withIcons=true），因为比较需要真实头像/图标。
- `link/LinkHub.kt`：
  - `onLocalNotification(p, enrich = { it })`：方向、白名单判断保持在最前；通过后才调用 `enrich(p)` 得到 `full`，后续 `rememberSent` / 连接判断 / `sendText` / 日志全部改用 `full`；被方向或白名单拦下返回 `null`，发帧后返回 `full`（供调用方决定是否排程头像校准）。
  - 过滤判定顺序、日志文案、记账与发送逻辑未变；未改协议、依赖、Manifest、版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` BUILD SUCCESSFUL（含 `NotifHistoryTest` 17 例与既有单测全过）。
- 未真机验证：需确认镜像正常发送时仍带头像/图标、关闭镜像或白名单不命中时日志与旧版一致且不再编辑图片（可通过耗时/行为观察）。

## 未发布（省电：链路看门狗由固定 2s 轮询改为按到期时刻睡眠，2026-12-22）

### 背景

`LinkSession.watchdogLoop` 连接期间固定 `delay(2000)` 每 2 秒醒一次检查心跳状态，空载一天约 4.3 万次唤醒；大多数时刻没有事情要做。

### 改动

- `link/LinkSession.kt`：
  - 删除固定 `WATCHDOG_TICK_MS = 2_000L`；新增纯函数 `watchdogWaitMs(now, pingSentAt, lastTxAt)`：有待回应 ping 时返回 `pingSentAt + HEARTBEAT_TIMEOUT_MS - now`（睡到超时判定截止点），空闲时返回 `lastTxAt + HEARTBEAT_IDLE_MS - now`（睡到该发下一次 ping 的时刻），下限 1ms 防忙等。
  - 看门狗循环改用 `withTimeoutOrNull(wait) { watchdogWake.receive() }`：按到期时刻睡眠；新增 `watchdogWake = Channel<Unit>(CONFLATED)`，`dispatch` 收到 PONG 且确有未决 ping 时 `trySend` 提前唤醒重算，正常心跳周期约每 15s 醒一次。
  - 超时 / 空闲判据边界由 `>` 改为 `>=`（睡到截止点即触发，避免恰好到期后再空转 1ms 轮次）；超时日志、判定条件、断链重连逻辑不变。`HEARTBEAT_IDLE_MS` / `HEARTBEAT_TIMEOUT_MS` 数值未改（仍 15s / 8s）。
- 新增 `LinkWatchdogScheduleTest` 7 例（空闲整窗 / 剩 5s / 已超时、ping 整窗 / 剩 5s / 已超时优先于空闲、初值全零）。
- 未改协议、依赖、Manifest、版本号、CHANGES 历史记录。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` BUILD SUCCESSFUL（新增 7 例全过，既有单测全过）。
- 真机待验证：连接后观察日志「空闲 15s，发送心跳 ping / 心跳正常，RTT xxms」仍按约 15s 周期出现；断链检测（对端强杀 / 关蓝牙）仍在心跳超时约 8s 后触发重连。

## 未发布（桌面图标支持深色底 / 白色底两套，设置页可切换，2026-12-22）

### 改动

- 新增白色底图标资源：`drawable/ic_launcher_background_light.xml`（纯白 `#FFFFFF` 108dp 矢量底）、`mipmap-anydpi/ic_launcher_light.xml` 与 `ic_launcher_round_light.xml`（复用现有 `ic_launcher_foreground` PNG 前景，自适应图标）；深色底沿用现有 `ic_launcher`。
- `AndroidManifest.xml`：桌面入口从 `MainActivity` 的 LAUNCHER intent-filter 改为两个 `activity-alias`（`.LauncherDark` 默认启用、`.LauncherLight` 默认禁用，均 MAIN/LAUNCHER + 对应 icon / roundIcon，targetActivity 均为 `.MainActivity`）。`MainActivity` 本身保留 `exported=true` 与原有属性。
- 新增 `launcher/LauncherIcon.kt`：`apply(ctx, light)` 先启用目标 alias、再禁用另一个（`DONT_KILL_APP`，不杀页面与前台服务），已是目标状态不重复调用；`switchTo` 成功后才落盘偏好；`syncFromPrefs` 启动时对齐系统状态与偏好（恢复备份 / 覆盖安装自愈）；纯逻辑 `isComponentOn` / `variantOf` 可单测。
- `prefs/Prefs.kt`：新增 `Context.launcherIconLight`（键 `launcher_icon_light`，默认 false = 深色底，本机外观偏好不同步对端）。
- `MainActivity.kt`：`onCreate` 调 `LauncherIcon.syncFromPrefs(this)`；设置页在「主页编辑」上方新增「桌面图标」卡片（深色底 / 白色底两按钮，当前项高亮，切换成功 Toast + 日志，失败提示并保持原状态）。
- 新增 `LauncherIconTest` 5 例（DEFAULT 跟随默认、ENABLED/DISABLED 系列、两 alias 组合与异常同开同关）。
- 未改协议、依赖、版本号；`README.md` 功能表补一行。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest` BUILD SUCCESSFUL（5/5 新增用例全过）。
- 真机 `2edfbb59`（ColorOS 17 移植包）：安装后默认 `resolve-activity LAUNCHER` = `.LauncherDark`；设置页点「白色底」→ 偏好 `launcher_icon_light=true`、`resolve-activity` = `.LauncherLight`、应用未被杀死（仍在前台），返回桌面截图确认图标变为白底；再点「深色底」→ 解析回 `.LauncherDark`，再点「白色底」→ `.LauncherLight`（双向切换通过，当前留在白色底）。

## 未发布（桌面图标前景缩小：InsetDrawable 四周缩 8dp，2026-12-22）

### 背景

新启动图标前景 PNG 的内容外接框约占 108dp 画布的 29%~71% × 21%~79%，自适应图标在圆形/圆角遮罩下视觉偏大、贴近安全区边缘，按用户要求「把图标缩小一点再看看效果」。

### 改动

- 新增 `drawable/ic_launcher_foreground_scaled.xml`：`<inset android:drawable="@drawable/ic_launcher_foreground" android:inset="8dp"/>`，把前景四周各缩 8dp（整体约 85.2%）。
- `mipmap-anydpi/ic_launcher.xml`、`ic_launcher_round.xml`、`ic_launcher_light.xml`、`ic_launcher_round_light.xml`：`foreground` 与 `monochrome` 改引用 `@drawable/ic_launcher_foreground_scaled`；深色底 / 白色底共用同一缩放，改幅度只动 inset 一处。
- 未改 PNG 原图、Manifest、代码、版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug` BUILD SUCCESSFUL；已 `adb -s 2edfbb59 install -r` 并截图对比：桌面图标前景在圆角方块内四周留白明显增大，居中正常、无裁切。

## 未发布（敏感操作对端确认：关闭找手机 / 关闭或修改防丢报警须对端允许，2026-12-23）

### 需求

关闭「找手机」模块，或关闭 / 修改「防丢报警」模块（含模块停用与全部设置项）会削弱找回能力，不能本机单方面生效，必须由已连接的对端确认后才允许修改。

### 改动

- `core-proto/Paths.kt`：新增宿主静态路径 `GUARD_REQ = "/guard/req"`、`GUARD_RESP = "/guard/resp"`（不受模块启停影响；协议仍 V3，仅加路径）。
- 新增 `module/GuardCodec.kt`（纯逻辑）：`GuardPolicy` 判定哪些操作需确认（停用：找手机 / 防丢报警；改设置：仅防丢报警）；`GuardCodec` 负责请求/应答扁平 JSON 编解码（畸形 JSON、缺字段、类型不符一律返回 null）与 SWITCH 值的中文展示（true/false → 开启/关闭）。
- 新增 `module/GuardConfirm.kt`：
  - 发起端：`requestDisable` / `requestLostSetting` 先查链路已连接、无待确认请求，生成 UUID 请求经 `/guard/req` 发出；本地先不改；`pending` StateFlow 供界面显示等待；只有收到 `approve=true` 的 `/guard/resp` 才执行停用或写设置；拒绝、60 秒超时、链路断开一律不改并回传原因；过期/未知应答忽略。
  - 被请求端：`onRequest` 校验模块/操作/设置键合法后，弹高优先级通知（渠道 `duallink_guard_confirm_v1`，带「允许 / 拒绝」按钮，60 秒自动消失；锁屏可见）+ 应用内 `AlertDialog`（两处共用 `respond`）；`/guard/resp` 由 `GuardConfirmReceiver`（exported=false）处理；未授予通知权限时记日志并放弃确认。
- `link/LinkHub.kt`：`frameRoutes` 注册 `/guard/req`、`/guard/resp`；`setState` 断链时通知 `GuardConfirm.onLinkStateChanged(false)`，等待中请求立即失败不等超时。
- `ui/ModuleDetailScreen.kt` / `ui/ModuleListScreen.kt`：停用找手机 / 防丢报警改为走 `GuardConfirm.requestDisable`，防丢报警设置项（`ModuleSettingAware` 写入前）改为走 `GuardConfirm.requestLostSetting`；等待期间禁用开关并显示「等待对端确认…」，结果提示成功 / 被拒 / 超时 / 未连接；详情页文案补充「停用需对端确认」「修改防丢报警设置需对端确认」。
- `MainActivity.kt`：收集 `GuardConfirm.incomingUi`，前台收到请求时弹不可点外部关闭的 `AlertDialog`（允许 / 拒绝），与通知按钮二选一确认。
- `AndroidManifest.xml`：新增 `GuardConfirmReceiver`（exported=false）。
- `README.md` 两语种补充确认规则说明。
- 新增 `GuardCodecTest` 9 例（策略边界、请求/应答编解码、特殊字符转义、缺字段/空串/畸形 JSON/类型错误、展示值转换）。
- 未改协议版本（仍 V3）、依赖、版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew assembleDebug :app:testDebugUnitTest :core-proto:test`：BUILD SUCCESSFUL（107+ 例全过）。
- 双机真机（`2edfbb59` 备用机 ↔ `9e1d07a6` 主力机，同 debug 包，已连接）：
  - 备用机在模块列表关「找手机」→ 本地保持启用、提示「等待对端确认：关闭「找手机」模块…」；主力机前台弹确认框 → 点「允许」→ 备用机模块停用、提示「对端已确认，修改已生效」；
  - 再启用后重复，主力机点「拒绝」→ 备用机保持启用、提示「对端拒绝了本次操作」；
  - 备用机改防丢报警「断连报警」开关 → 主力机提示「把「防丢报警」的「断连报警」改为「关闭」」→ 允许后设置落盘；恢复为「开启」同样经确认生效；
  - 备用机启用/停用「防丢报警」模块 → 停用需主力机「允许」后才落盘（`module_disabled` 出现 `builtin_lost`）；
  - 测试后设备状态已恢复：找手机启用、防丢报警停用、断连报警开启（默认值）。
- 未真机点测：后台/锁屏时通知栏「允许 / 拒绝」按钮，以及 60 秒超时与断链中途失败路径（逻辑已写，超时/断链走同一回调）。

## v1.1-RC3（versionCode 13，2026-12-23）

第三个候选发布版：在 v1.1-RC2 基础上合入 12-22 ～ 12-23 的修复与功能改动，并把签名从 debug 改成正式 release 密钥。

### 相对 v1.1-RC2 的主要变化

- **敏感操作对端确认**（`389d14c`）：关闭「找手机」、关闭或修改「防丢报警」须已连接对端点「允许」才生效；拒绝 / 60 秒超时 / 断链保持原样。新增宿主静态路径 `/guard/req` `/guard/resp`（协议仍 V3）、`GuardCodec`、`GuardConfirm`、`GuardCodecTest` 9 例。
- **镜像通知会话历史修复**（`f662458`）：历史消息不再串到别的对话（会话键加归一化标题，快照按重叠合并去重）；图标 / 头像编码移到方向与白名单过滤之后；链路看门狗由固定 2s 轮询改为按到期时刻睡眠。
- **桌面图标**（`a2a8710`、`73fae1f`）：新启动图标；设置页可切换深色底 / 白色底两套桌面图标（activity-alias 切换，不杀应用）；自适应前景四周缩 8dp。
- **README**：重写为中英双语，并同步网页端措辞修改。

### 签名

- `app/build.gradle.kts` 新增 `signingConfigs.release`，从仓库根目录 `keystore.properties`（不入库）读取 `keystore/duallink-release.jks`（不入库）；`assembleRelease` 产物直接为已签名 release 包。
- **证书变更**：签名证书由 debug（SHA-256 `b1cc4d00…d942`）换成正式 release 密钥（SHA-256 `c5c18b1e…dcac`），两者不同，**v1.1-RC2 及更早的 debug 签名包不能覆盖升级，需先卸载旧版再装**（会丢本机配置与配对绑定）；v1.1-RC3 起同签名包可覆盖升级。
- `versionCode 12 → 13`，`versionName "1.1-RC2" → "1.1-RC3"`。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleRelease`：BUILD SUCCESSFUL。
- `apksigner verify --print-certs` 通过，签名者 `CN=DualLink, OU=DualLink, O=DualLink, C=CN`；`aapt2 dump badging`：`versionCode='13' versionName='1.1-RC3'`。
- 未改协议版本（仍为 V3，可与 v1.1-RC / RC2 互通）。

## 未发布（剪贴板：模块详情页新增快捷设置磁贴引导，Android 13+ 一键添加，2026-12-23）

### 需求

剪贴板同步的主入口是快捷面板里的「同步剪贴板」磁贴，但系统不会主动把它摆到面板上，用户进编辑里翻找成本高；需要在使用入口边上给引导，并尽量一键完成。

### 改动

- 新增 `clip/ClipTileGuide.kt`（纯逻辑）：`LABEL = "同步剪贴板"`；`canOneTap()` 判定 API 33+；`resultMessage(code)` 把 `StatusBarManager.requestAddTileService` 的结果码（1 已存在 / 2 已添加 / 0 未添加 / 1000~1005 错误 / 未知）翻成用户能看懂的说明，未知值不误报成功并带原始码；`requestAdd(ctx, onResult)` 在前台页面调用系统接口（`ContextCompat.getMainExecutor`），取不到服务或抛异常返回 false。
- 新增 `ui/ClipGuideCard.kt`：插在「模块 → 剪贴板同步」详情页（与找手机操作卡同位）；说明磁贴用途；Android 13+ 显示「一键添加到快捷设置」按钮并回显结果；所有版本给手动步骤（下拉面板 → 编辑 → 拖「同步剪贴板」进面板）；补一句常驻通知「发送剪贴板」按钮是备用入口。
- `ui/ModuleDetailScreen.kt`：`module.id == ClipModule.MODULE_ID` 时渲染 `ClipGuideCard()`。
- 未改 Manifest（`requestAddTileService` 无需新增权限）、协议、依赖与版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest assembleDebug`：BUILD SUCCESSFUL；新增 `ClipTileGuideTest` 9 例全过。
- 真机未测（写作时无设备在线）：一键添加系统弹窗、HyperOS / ColorOS 上的回调结果与手动步骤待真机确认。

## 未发布（首次引导：通知使用权「受限设置」提示，2026-12-23）

### 需求

Android 13 及以上，直接装安装包（侧载）的应用开启「通知使用权」时开关会是灰的，系统提示受限设置；用户不知道要去应用详情右上角 ⋮ 里「允许受限的设置」。首次引导的通知使用权步骤要给出这个提示和入口。

### 改动

- `ui/OnboardingScreen.kt` `NotificationStep`：未开启通知使用权时，在原说明与按钮下方新增提示块——说明侧载限制（点 DualLink 弹出「系统已拒绝向此应用授予权限」，或开关变灰提示受限设置）、进应用详情右上角 ⋮ 放行「允许受限的设置 / 允许受限设置」、验证锁屏密码后回来重开；并提示菜单没出现时先在列表点一次 DualLink 触发拒绝提示；附「打开应用详情（右上角 ⋮）」按钮（`ACTION_APPLICATION_DETAILS_SETTINGS` + `package:` URI）。`NotificationStepPreview` 同步补参数。
- `README.md`：中英安装步骤第 2 条补受限设置处理说明。
- 未改 Manifest、协议、依赖与版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest assembleDebug`：BUILD SUCCESSFUL。
- 真机未测（写作时无设备在线）：受限提示弹窗、应用详情 ⋮ 入口位置待真机确认。

## 未发布（简单适配红魔 / 努比亚（RedMagic OS / MyOS），2026-12-23）

### 需求

之前只做到 One UI / myui 等，红魔（RedMagic OS）和努比亚 / 中兴（MyOS）没有 ROM 项，会落到 AOSP 通用回退；这两家同属中兴系且后台冻结激进（约 90 秒冻结进程），需要先给可用的识别与引导（未拿真机，先做简单适配）。

### 改动

- `rom/RomGuide.kt`：`Rom` 新增 `REDMAGIC("红魔（RedMagic OS）", "RedMagic")`、`NUBIA("努比亚 / 中兴（MyOS）", "MyOS")`。
  - 加权识别：系统串含 `REDMAGIC` / `RED MAGIC` 或厂商 `redmagic` → 红魔（3 分，先于 Nubia 判定避免并列）；系统串含 `MYOS` / `NUBIA` / `MIFAVOR` → Nubia（3 分）；包 `cn.nubia.security2`（努比亚手机管家 / 安全中心，红魔与努比亚都可能带，按 `looksRedMagic` 归属，2 分）；厂商 `redmagic` / `nubia` / `zte`（1 分）。
  - 两 ROM 共用 6 步引导：应用管理 → 电池用量 / 耗电管理 → 电池优化 → 后台运行「允许」（最关键）+ 自启动「允许」；手机管家 → 自启动管理；手机管家 → 电量节省 → 应用省电管理 → 「不管控」+ 后台清理保护；通知中心 → 通知管理与锁屏显示；最近任务下拉锁定。
  - 深链候选：`launchable("cn.nubia.security2")`（手机管家主页，具体 Activity 名未知）、应用详情、忽略电池优化。
- `rom/NearbyPermGuide.kt`：两 ROM 的附近设备权限路径（设置 → 应用 → 应用管理 → DualLink → 权限 → 附近的设备）；深链兜底补系统权限控制器。
- `AndroidManifest.xml`：`<queries>` 增加 `cn.nubia.security2`（包可见性，识别与启动手机管家依赖它）。
- `README.md`：中英 ROM 识别列表与未实测机型说明补上 RedMagic OS / MyOS。
- 未改协议、依赖与版本号。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleRelease`：BUILD SUCCESSFUL。
- 未拿真机验证：系统串 / 厂商字段实际值、手机管家包名与设置菜单路径（后台运行、自启动、应用省电管理）待真机回报后校正。

## 未发布（协议握手加固：hello v4 全字段签名 + `/hs/confirm` 密钥确认，2026-12-23）

### 需求

上一轮安全复盘后剩下的两处非「首次 TOFU」残留：
1. `/hello` 签名只覆盖 `(deviceId, nonce, eph)`，`role / enabled / p2s / s2p / m* / caps / ts` 与 `idPub` 不在签名和握手摘要里，在途可改初始参数（例如触发角色撞车逻辑改写本机持久角色）；
2. 重放旧 `/hello`：新会话 `replayGuard` 是新的，签名与 TOFU 仍能通过，本机用「新临时密钥 × 旧对端临时公钥」派生无法互通的密钥，却显示已连接并写入对端状态（假连接 / 顶掉会话）。

### 改动

- `core-proto/HandshakeCrypto.kt`：新增 `HELLO_VERSION = 4`、`HelloClaims` / `ParsedHello`、`encodeHelloJson` / `parseHelloJson`（严格全字段；缺字段、类型不符、超长 Base64 返回 null，不再默认取值）；签名载荷改为覆盖全部字段（固定顺序 + 长度前缀 + 定长整数）；`verifyHelloSignature(claims, sig)` 校验版本与字段上限；`buildTranscript` / `deriveSession` 改为接收双方 `HelloClaims`，每端以 `SHA-256(完整签名字段)` 进入摘要，并校验本端声明的临时公钥与实际密钥一致。
- `core-proto/Paths.kt`：新增 `HS_CONFIRM = "/hs/confirm"` 密钥确认帧路径。
- `app/link/LinkHub.kt`：`buildHello` 构造 `HelloClaims` 并保存本端声明 `localHelloClaims`；`onPeerHello(raw)` 改为严格解析 + 版本/字段/验签 + 只读准入与 TOFU 预检（不再提前写信任列表、身份绑定或 peer 状态），调用 `establishCrypto(localClaims, peerClaims)` 后仅暂存 `pendingPeer`；新增 `onHandshakeConfirmed()`，在密钥确认通过后才落盘信任 / 首次 TOFU 绑定、设置 `peer*` 字段、角色撞车让位、媒体补推与 `requestSync()`；`setState` 遇到非 CONNECTED 清空握手暂存。
- `app/link/LinkSession.kt`：socket 接入后先进入 `CONNECTING`（不再立刻 `CONNECTED`），握手期只允许发 `/hello`、`/hs/confirm`；`establishCrypto` 成功后加密发送 `/hs/confirm`（body = 对端 hello 里的 nonce）；收到通过 AEAD/HMAC 校验且回显本端 nonce 的 `/hs/confirm` 后才 `setState(CONNECTED)`、回调 `onHandshakeConfirmed` 并启动心跳看门狗；新增 `HANDSHAKE_CONFIRM_TIMEOUT_MS = 6000` 确认超时断开；`onPeerHello` 回调改传原始 JSON 文本。
- `app/link/LinkService.kt`：接线 `onHandshakeConfirmed = { LinkHub.onHandshakeConfirmed() }`。
- `README.md`：协议与安全章节（中英）更新为「V3 帧 + hello v4 握手」，写明全字段签名、`/hs/confirm` 密钥确认、与 RC3 及更早版本不互通；移除已修复的「握手窗口首帧电量上报会丢」已知限制。
- 兼容性：hello v4 与 RC3 及更早版本（hello v3 / 旧签名载荷）不互通，双端需同版本。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :core-proto:test :app:testDebugUnitTest assembleDebug`：BUILD SUCCESSFUL；core-proto 84 例、app 117 例全过（`HandshakeCryptoTest` 19 例，含全字段篡改、JSON 往返、旧版缺字段拒绝、本端声明一致性等）。
- 真机未测（当前无设备在线）：需双端装同一新包验证握手确认、重连、角色撞车、通知/音乐/剪贴板；新包与 RC3 旧包应互拒。

## 未发布（hello v5 明文元数据收敛 + 蓝牙恢复立即重连 + 断链写失败告警清理，2026-12-23）

### 需求

1. hello v4 虽然全字段签名，但明文 `/hello` 仍每次暴露稳定 deviceId、静态身份公钥、角色与开关方向，可被动关联设备；
2. 真机实测关蓝牙再开后被当前退避卡住（撞上 8s，最坏 32s）才重连；
3. 断链时写循环把正常的取消/关闭 socket 记成 W 级「写失败：… was cancelled」，刷告警。

### 改动

- `core-proto/HandshakeCrypto.kt`：`HELLO_VERSION = 5`；新增 `HelloEnvelope(v / nonce / eph)` 与 `encodeHelloEnvelope` / `parseHelloEnvelope`（明文信封不含任何稳定标识或配置）；新增 `deriveEnvelopeKeys`（ECDH 临时密钥 + 双方 nonce/eph 排序摘要，HKDF info `DualLink/V5/envelope-keys` 与最终会话密钥分域）；签名/摘要域改为 `DualLink/HELLO/v5`，`HelloClaims` 全部字段与签名改由 `/hello/auth` 加密携带。
- `core-proto/Paths.kt`：新增 `HELLO_AUTH = "/hello/auth"`。
- `app/link/LinkSession.kt`：
  - attach 时先生成并缓存本端完整声明（`buildHello`），明文 `/hello` 只发最小信封；收到对端信封后派生信封密钥（暂作 `sessionKeys`），再把完整声明作为 `/hello/auth` 加密发出。
  - 读循环在信封阶段（`finalKeysEstablished=false`）只接受 `/hello` 与 `/hello/auth`，防止算得出信封密钥的在途方注入业务帧；`/hello/auth` 经 `LinkHub` 验签、`establishCrypto` 确认 claims 的 nonce/eph 与本轮信封一致、派生最终密钥后，才置 `finalKeysEstablished=true` 并加密发送 `/hs/confirm`；`/hs/confirm` 必须等最终密钥建立后才接受。
  - 新增 `reconnectWake`（CONFLATED）+ `requestReconnectNow()`：退避等待改为 `withTimeoutOrNull(wait) { reconnectWake.receive() }`，被唤醒时重置退避档位立即重试。
  - 写循环清理：断链收尾阶段的取消 / socket 关闭 / Broken pipe 不再记 W「写失败」，降级为 D「写循环结束（链路已断开）」；其它真写失败仍 W。
- `app/link/LinkService.kt`：注册 `BluetoothAdapter.ACTION_STATE_CHANGED`（STATE_ON）与 `BluetoothDevice.ACTION_ACL_CONNECTED`（匹配 `lastPeerMac`）接收器，处于 `RECONNECTING` 时立即唤醒重连；`onDestroy` 反注册。
- `README.md`：协议与安全章节（中英）更新为 hello v5：明文信封只带随机值、完整声明走 `/hello/auth`、全字段签名 + `/hs/confirm`、与 v4 / RC3 及更早不互通。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :core-proto:test :app:testDebugUnitTest assembleRelease`：BUILD SUCCESSFUL；`HandshakeCryptoTest` 23 例（新增信封编解码/不含敏感字段、两端信封密钥一致性与换钥、信封密钥与最终密钥分域等），core-proto 88 例、app 117 例全过。
- 真机（`2edfbb59` Redmi Note 12 Turbo / ColorOS 与 `9e1d07a6` Xiaomi 17 Max / HyperOS，release 包覆盖安装）：
  - hello v5 首次连接成功：两端「会话密钥已建立…hello v5」→「握手校验通过，等待对端加密确认…」→ `[CONNECTED]` →「🤝 握手完成」，电量双向首帧正常（约 100–160ms 完成）。
  - 蓝牙恢复立即重连：关闭 `9e1d07a6` 蓝牙后处于 `RECONNECTING（4s 后重连 第 3 次）`，重新打开时收到「蓝牙/链路状态恢复，立即重连」→ 3ms 后即发起连接（不再等 4s 退避），随后 v5 握手、CONNECTED、电量双向与通知对账补发正常。
  - 断链日志：`写失败：eo1 was cancelled` 已消失，只留 D 级「写循环结束（链路已断开）」，W 级仅剩蓝牙关闭期间预期的「本轮连接失败：IOException: null」。

## 未发布（防丢报警模块全新安装默认关闭，2026-12-24）

### 需求

防丢报警会在链路意外断开时自动响铃/震动/通知，新装用户还没配好或没理解用途时容易被吓到；希望全新安装默认关闭，需要时自己去模块页开启。

### 改动

- `module/ModuleRegistry.kt`：新增 `FRESH_INSTALL_DISABLED_MODULES = setOf(LostModule.MODULE_ID)`（全新安装默认停用的模块清单）。
- `prefs/Prefs.kt`：模块启用状态仍以「停用集合」存盘；新增一次性迁移 `applyModuleDefaultsOnce` + 纯函数 `resolveInitialDisabledModules`——迁移前 prefs 为空（全新安装）才把默认停用清单写入停用集合；已有旧配置（旧版升级）不改任何模块开关，只打标记 `module_defaults_v1`，保留用户原来的启用/停用选择（包括旧用户已启用的防丢报警）。
- `link/LinkHub.kt`：`init()` 最前面执行该迁移（此时全新安装的 prefs 还没有任何键，能区分升级）。
- `README.md`：中英模块说明标注「全新安装默认关闭，旧版升级保留原开关」。
- 新增单测 `ModuleDefaultsTest` 3 例：全新安装写入停用集合、旧版升级保留用户原状态、旧版已停用保持不变。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest assembleDebug`：BUILD SUCCESSFUL（app 120 例全过）。
- 真机未测：全新安装（清应用数据后重装）应在「模块」页看到防丢报警为关；旧配置覆盖安装应保持原开关。

## 未发布（音乐控制：不允许控制对端时不再锁在播放状态，2026-12-26）

### 问题

本机实际不允许控制对端音乐时（本机总开关关闭 / 当前控制方向不允许 / 对端关闭音乐控制），卡片仍把对端最后上报的状态渲染成「对端正在播放」+ 暂停键，且 `/media/state` 到达后无条件挂进 `MediaMirror`，本机媒体会话 / 媒体通知一直锁在「对端正在播放」；权限被收回（关开关、改方向、对端关闭、角色变化）后也没有人清掉旧的 `peerMedia` 与镜像。

### 改动

- `model/Config.kt`：新增 `MediaControlBlock`（`ALLOWED` / `LOCAL_DISABLED` / `DIRECTION_DENIED` / `PEER_DISABLED`）与 `mediaControlBlock` / `canControlPeerMedia`，把「本机此刻能不能控制对端音乐」收敛成一个判据，界面禁用、状态展示、媒体镜像三处共用。
- `link/LinkHub.kt`：`routeMediaState` 只在判据放行时才记录对端状态并调用 `MediaMirror.sync`，否则丢弃并清除；新增 `refreshMediaAccess()`（允许则补推本机状态，不允许则清空 `peerMedia` 与 `MediaMirror.clear`），在本机开关 / 方向变动（`pushMediaDirectionConfig`）、对端 `/media/dir`（含本机关闭的 K-04 分支）、握手落定与角色撞车让位、切换角色后触发；`peerMedia` 随断链一并清空。
- `media/MediaMirror.kt`：`syncOnMain` 的 `MediaSession.isActive` 改为跟随 `state.playing`（原来无条件置 `true`，与注释相反；对端暂停后镜像会话仍占着本机媒体焦点与音量键）。
- `prefs/Prefs.kt`：`mediaPreset` setter 对 `CUSTOM` 只存预设名，不再用 `CUSTOM.toMediaSwitches()` 的兜底值覆盖已存的 `p2s` / `s2p`（原来在「双向」下单独关掉某个方向会落到 `CUSTOM` 并被写回 `false,true`，「不允许控制对端」设了又弹回来）。
- `MainActivity.kt`：音乐卡片按 `mediaControlBlock` 显示被拦下的原因（已关闭 / 对端未开启 / 当前方向不允许），不可控时不再用 `playing` 渲染暂停键、音量提示改为不可调；修正底部结论文案两个分支写反的问题（原来允许时显示「本机可以被对端控制播放」、不允许时显示「本机可以控制对端播放」）；切换角色后调用 `refreshMediaAccess()`。
- 新增 `MediaControlGateTest` 7 例：各闸单独拦住、原因优先级、双方向关闭、16 种布尔组合穷举。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleDebug`：BUILD SUCCESSFUL；app 127 例全过（含新增 `MediaControlGateTest` 7 例）。
- 真机未测（当前无设备在线）：需双机确认不允许控制对端时卡片显示原因且无暂停键 / 无本地媒体通知、本机媒体键与音量不被镜像会话占用、重新允许后恢复正常。
- 补充（2026-12-26）：双机真机已实测通过——不可控端切到允许方向后镜像恢复（`DualLinkMirror` active / `PLAYING`、`media_mirror` 通知出现），切回禁用方向或关闭音乐控制总开关后通知从活动列表消失、会话变为 `active=false` / `NONE`、卡片显示被拦原因且无暂停键；切歌不再镜像；可控端镜像正常，两端无崩溃。

## 未发布（设置：新增「后台隐藏」，可在最近任务隐藏卡片，2026-12-26）

### 改动

- `prefs/Prefs.kt`：新增 `hideFromRecents`（默认关，单端偏好不同步对端）。
- 新增 `ui/RecentsHide.kt`：通过 `ActivityManager.appTasks` 找到当前任务并调用 `setExcludeFromRecents(hidden)`，只隐藏「最近任务」卡片，不结束任务、不杀进程、不影响前台服务与蓝牙链路。
- `MainActivity.kt`：设置页新增「后台隐藏」卡片（标题 / 副标题「在「最近任务」隐藏卡片」/ 状态标签 已隐藏·显示中）。打开开关先弹确认框（标题「后台隐藏」，提示隐藏卡片可能导致部分设备无法给任务卡片加锁后台，建议先加锁后再隐藏），点「继续」才真正隐藏并落盘，点「取消」保持显示；关闭立即恢复显示。冷启动 `onCreate` 按持久化偏好重新应用任务属性。
- `CHANGES`：追加本条。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleDebug`：BUILD SUCCESSFUL（app 127 例全过）。
- 真机（Xiaomi 17 Max / HyperOS，release 包覆盖安装）：设置页可见「后台隐藏」卡片与「显示中」标签；拨开关弹出确认框（标题「后台隐藏」、副标题「在「最近任务」隐藏卡片」、加锁后台提示、取消 / 继续）；点「取消」保持显示中；点「继续」日志「已开启后台隐藏」、标签变「已隐藏」、最近任务列表不再出现 DualLink 卡片且进程与 `LinkService` 前台服务照常存活；force-stop 冷启动后偏好保留并自动重新隐藏，最近任务仍无卡片；关闭后日志「已关闭后台隐藏」、标签回「显示中」、最近任务卡片恢复（原有加锁状态保留）。

## 口径勘误与发布归属（2026-12-25，只追加不删改历史条目）

本文件按「历史条目禁止删除」记录各次构建的变化，导致下方多条 `## 未发布（...）` 与其实际发布状态脱节：这些改动写 CHANGES 时尚未发版，但随后均已合并 `main` 并覆盖更新到 tag `v1.1-RC3`（当前指向 `142c0bd`，GitHub Release 494431269，安装包 `DualLink_1.1-RC3.apk`，sha256 `1f08ec02350d609c29d7ee17d87cdc1c0788727bea298b7875ef323bf9f51b51`）。以本勘误表为准，原「未发布」标题保留作历史痕迹：

| 原条目 | 实际提交 | 并入 main / RC3 的合并提交 | 归属发布 |
| --- | --- | --- | --- |
| 剪贴板：模块详情页新增快捷设置磁贴引导（2026-12-23） | `44d7743` | `dcf6b94` | v1.1-RC3 |
| 首次引导：通知使用权「受限设置」提示（2026-12-23） | `44d7743` | `dcf6b94` | v1.1-RC3 |
| 简单适配红魔 / 努比亚（RedMagic OS / MyOS）（2026-12-23） | `4f65dca` | `3567d85` | v1.1-RC3 |
| 协议握手加固：hello v4 全字段签名 + `/hs/confirm` 密钥确认（2026-12-23） | `09ef954` | `25b4672` | v1.1-RC3（随后被 hello v5 取代） |
| hello v5 明文元数据收敛 + 蓝牙恢复立即重连 + 断链写失败告警清理（2026-12-23） | `e1ad5a2` | `109b078` | v1.1-RC3 |
| 防丢报警模块全新安装默认关闭（2026-12-24） | `959a810` | `142c0bd` | v1.1-RC3 |

另外，`## v1.1-RC3（versionCode 13，2026-12-23）` 一节写于 RC3 首次发布时（`a746a60` / `21067f6`），其中「未改协议版本（仍为 V3，可与 v1.1-RC / RC2 互通）」仅对该初始构建成立：随后 hello v4、v5 依次覆盖 RC3，最终 RC3（`142c0bd`）为 **V3 帧 + hello v5 握手**，与 v1.1-RC / RC2 及早期 RC3 构建均不互通，双端须同版；签名证书由 debug `b1cc4d00…d942` 换成 release `c5c18b1e…dcac`，旧 debug 包不能直接覆盖安装，需先卸载。

各条目的真机验证状态（含未点测项）以《DualLink-待办清单-2026-12-10.md》为准，对外发布说明以 `归档/release-draft/rc3-body.md` 及 GitHub Release 494431269 为准。

## v1.1-RC4（versionCode 14，2026-12-26）

小更新：在 v1.1-RC3 基础上修一处音乐控制权限问题，并在设置页新增「后台隐藏」。协议不变（V3 帧 + hello v5），签名不变，可从 v1.1-RC3 直接覆盖升级，与 v1.1-RC3 互通。

### 相对 v1.1-RC3 的变化

- **音乐控制：不允许控制对端时不再锁在播放状态**：本机总开关关闭 / 当前方向不允许 / 对端未开启时，不再把对端上报的状态镜像到本机媒体会话与通知，卡片改为显示被拦原因、无暂停键、音量不可调；关闭开关、改方向、对端关闭、切换角色、断链时统一清理旧状态与镜像；修正底部结论文案写反、`CUSTOM` 预设覆盖方向开关、镜像会话 `isActive` 恒为 true 三处附带问题；新增 `MediaControlGateTest` 7 例。
- **设置：后台隐藏**：设置页新增「后台隐藏」开关（默认关，仅本机），开启前弹确认，确认后把 DualLink 从系统「最近任务」隐藏；不结束任务、不杀进程，前台服务与蓝牙链路不受影响；冷启动按偏好自动重新应用，关闭即恢复显示。
- `README.md` 当前版本同步为 `1.1-RC4`（versionCode 14）。
- 更细的改动说明与验证记录见上文两条 `## 未发布（…，2026-12-26）`。

### 版本

- `versionCode 13 → 14`，`versionName "1.1-RC3" → "1.1-RC4"`。
- 签名证书不变（release，SHA-256 `c5c18b1e…dcac`），可直接覆盖 v1.1-RC3；协议仍为 V3 帧 + hello v5。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleRelease`：BUILD SUCCESSFUL（app 127 例全过）。
- 双机真机（Xiaomi 17 Max / HyperOS ↔ Redmi Note 12 Turbo / ColorOS，release 包覆盖安装）：音乐控制在重新允许 / 收回方向 / 关闭总开关 / 切歌场景均符合预期，两端无崩溃；后台隐藏的确认弹窗、开关、冷启动保持与关闭恢复在 Xiaomi 17 Max 上通过。

## 未发布（README：新增 AI 使用声明（作者意愿，非许可条款），2026-12-26）

### 改动

- `README.md`（中英双语）在许可证说明后新增「AI 使用声明」：作者不希望 Anthropic 及其关联方、员工或代理，以及 Claude、Claude Code、ClaudeBot 等 Anthropic 旗下模型与自动化系统查看、读取、修改、编辑、训练、微调、蒸馏或评估本仓库的代码与文档，也不希望他人将本项目代码交给这些模型处理。
- 同段明确标注：**仅为作者个人意愿，不构成许可证附加条件，不改变 `LICENSE` 的 GPL-3.0 授权**（GPL-3.0 不允许附加使用限制；若需法律约束力须改用 source-available 许可，如 MITNC 类协议）。

### 说明

- 未改动 `LICENSE`（仍为 GPL-3.0 原文），未改代码；仅文档声明，无需重新构建/发布。
- 该声明不具备技术拦截能力：GitHub 公开仓库仍可被任何人访问，Anthropic 爬虫遵守的是各站点自身 `robots.txt`，仓库内放置的 robots.txt 对 github.com 不生效。
- 更正（2026-12-26）：声明标题与措辞收窄为只针对 Anthropic / Claude（中文「关于 Claude 的声明」、英文「Notice regarding Claude」），并注明不涉及其他 AI 工具或模型；`LICENSE` 未动。

### 补充（2026-12-26）：v1.1-RC4 与其后的 README 文档提交

- `## 未发布（音乐控制：不允许控制对端时不再锁在播放状态，2026-12-26）`、`## 未发布（设置：新增「后台隐藏」，可在最近任务隐藏卡片，2026-12-26）` 两条的实际归属：dev 提交 `3edd39a`（音乐控制权限闸补全 + 设置页新增后台隐藏）→ `a9d53b3`（release: v1.1-RC4，versionCode 14）→ 合并 `main` `251a192`，即 tag `v1.1-RC4` / GitHub Release 498147827（`DualLink_1.1-RC4.apk`，1,776,071 B，sha256 `df70d452c137f3b237fcc4eefb45a03a51e68c625a27d3dfa4967ad4ebe96a5d`，附件 id 945056719）；签名证书 `c5c18b1e…dcac` 不变，可直接覆盖 v1.1-RC3，协议仍为 V3 帧 + hello v5，与 v1.1-RC3 互通。
- `## 未发布（README：新增 AI 使用声明（作者意愿，非许可条款），2026-12-26）` 的标题同样只代表写作当时状态：该文档改动经 `8191dc1`（dev，首次新增声明）→ `4c4c9c8`（收窄为只针对 Anthropic / Claude）→ `70d745e`（合并 `main`）→ `f34e1b7`（`main` 网页端补中文呼吁）→ `0c58504`（英文段同步呼吁）推送至 `origin/main` 与 `origin/dev`。属纯文档提交，位于 tag `v1.1-RC4`（`251a192`）之后，未打入 RC4 安装包，无需重新构建/发布；`LICENSE` 未改动（仍为 GPL-3.0 原文）。
- 截至 2026-12-26，`dev` / `main` / `origin/dev` / `origin/main` 均在 `0c58504`，工作树干净。

## 未发布（主页新增「历史消息」卡片与二级页：按会话查看镜像历史，2026-12-26）

### 改动

- 主页新增「历史消息」卡片（`ui/HomeLayout.kt` 新增 `HomeCard.HISTORY`，id `history`，默认排在最后；可在「设置 → 主页编辑」调整顺序，旧版配置缺少该 id 时由 `HomeLayout.normalize` 自动补在末尾、原相对顺序不变）：显示会话数、消息总数、最近一条预览（来源应用 · 会话标题 + 正文前两行），「查看历史消息」按钮打开二级页。卡片读 `NotifRenderer.historyVersion`（Compose 可观察状态）即时刷新，不新增轮询。
- 新增「历史消息」二级页 `ui/NotifHistoryScreen.kt`：复用与「消息同步应用」相同的决定容器变换（`ExpandablePage` 从卡片位置长到整屏、返回缩回卡片，系统返回手势先收起二级页；`ExpandableBackdrop` 同步压暗）。按会话列出镜像到本机的通知历史（最近活跃的会话在前；每行显示会话标题、来源应用、条数、最近时间、最新一条预览）；点会话手风琴展开/收起、按时间从旧到新逐条查看（时间 + 正文），较长正文（>48 字或多行）可再点一下展开全文/收起；每次只展开一个会话。只读、不提供删除；空状态与页头写明历史只保存在本机内存，重启应用或进程被回收后会清空。
- `notif/NotifHistory.kt`：新增 `SessionMeta` / `Session` / `metaFromKey` / `sessionsOf` 纯逻辑——会话快照整理、空会话过滤、元信息缺失逐级兜底（应用名 → 包名，标题 → 包名 → 「未命名会话」）、按最近消息时间倒序（同时间条数多者在前，再按会话键保证稳定）、返回列表副本；不从会话键拆标题（对端通知 id 本身可能含竖线，如 QQ 的 `0|com.tencent.mobileqq|100|null|10234`）。
- `notif/NotifRenderer.kt`：新增会话展示元信息（应用名 / 归一化标题，随会话 LRU 淘汰一并清理）、`sessions()` 快照读取与 Compose 可观察的 `historyVersion`（每记录一帧历史自增，供主页卡片与二级页即时刷新）；每条会话最多 60 条、最多 128 个会话、内存存储等既有规则不变。
- 资源：新增 `res/drawable/ic_history.xml`（「历史消息」卡片标题图标，源码注释说明为自绘）。
- 测试：`NotifHistoryTest` 新增 8 例（会话快照时间倒序与空会话过滤、元信息缺失 / 字段为空逐级兜底、包名与标题皆空退回「未命名会话」、通知 id 含竖线时不误拆标题且标题由元信息原样提供、同时间条数多者在前再按键稳定排序、快照副本与内部列表隔离、空历史）；`HomeLayoutTest` 更新为 6 张卡并新增「旧版配置无历史消息卡自动补末尾」「新卡上移」「末张拖到最前」等边界断言。

### 说明

- 未改动协议、未新增依赖、未改 `AndroidManifest.xml` 与任何只读文件，无新增权限；历史仍只在本机内存（与镜像通知点开后进入的会话历史页同一份数据），不使用磁盘持久化。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleDebug` BUILD SUCCESSFUL（app 136 例、core-proto 88 例全过）。
- 尚未真机点测（adb 当前无设备在线）：主页卡片预览与点开动画、二级页手风琴展开 / 长文展开、新通知到达时页面实时刷新待真机确认。

## 未发布（监听器手动重绑失败后新增直达通知权限开关的入口，2026-12-26）

### 改动

- `MainActivity.kt`：通知监听告警里的手动「重新绑定」流程增加失败态 `rebindFailed` —— 等完既有观察窗（2.2s + 6s）仍无实例时置位，并在告警里追加两个直达按钮：
  - 「打开通知权限开关（关闭再打开）」：新增 `openNotifListenerDetail(ctx)`。Android 11+ 优先发 `Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` 并携带本机监听器 `ComponentName`（ColorOS 17 实测落到「设备和应用通知 → DualLink」页，首屏开关即「授予通知权限」）；个别 ROM 不认详情页时退回 `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS` 列表页。打不开不崩，原因写日志。
  - 「去放行自启动 / 后台运行」：复用既有 `RomGuide.openBestSettings`，显示条件改为 `guardFailures >= 3 || rebindFailed`，失败原因写日志。
- 失败文案改为「仍未连上，请点下方按钮打开通知权限开关，关闭再打开一次」；新增 `LaunchedEffect(listenerAlive, freshness, notifAccess)`：监听器恢复在线或权限被收回时清空 `rebindMsg` 与 `rebindFailed`，避免下次掉线时显示过期结论和无关按钮；再次点「重新绑定」时先复位失败态。

### 说明

- 仅界面与系统设置跳转，不改监听器绑定/重绑逻辑、协议与权限声明；按钮沿用告警的 errorContainer 配色。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :app:assembleRelease` BUILD SUCCESSFUL（app 136 例全过）；release 包覆盖安装两台真机（versionCode 14）。
- ColorOS 端真机核实（`2edfbb59` / PJZ110 / ColorOS 17）：`am force-stop` 后重启可复现 `NotifListenerService` 的 ServiceRecord `app=null` 假在线，主页正常显示「通知监听未生效，消息无法镜像」与「重新绑定」；点「重新绑定」后约 3s 系统完成绑定、告警自动退场。另用 adb 实测 `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` + 组件名在本机解析到 `com.android.settings/.Settings$NotificationAccessDetailsActivity`，页面显示 DualLink 的「授予通知权限」开关。
- 失败态两个新按钮未在真机实际点过：本次复测时手动重绑直接成功，未进入失败分支（失败分支待系统持续拒绝绑定时再确认）。

## 未发布（历史消息保留来源应用图标，会话点击改为复用通知点击的历史页，2026-12-26）

### 改动

- 来源图标与会话头像角标保留（与镜像通知的 largeIcon 同一套 `NotifIcon.largeIcon` 合成与缓存）：
  - `notif/NotifHistory.kt`：`SessionMeta` 新增 `appIcon` / `avatar`（Base64 PNG，缺省空串）；`Session` 快照带出同名字段，`sessionsOf` 透传元信息、缺失时为空串。
  - `notif/NotifRenderer.kt`：记录历史时一并保存每会话的 `appIcon` / `avatar`（后续帧未携带时沿用上次非空值）；新增 `metaOf(session)` 供会话历史页取图标元信息；会话被 LRU 淘汰时元信息一并清理。
  - `ui/NotifHistoryScreen.kt`：主页「历史消息」卡片最近一条预览、二级页每个会话行都显示来源应用图标（本机装了来源应用优先用本机图标，没装用载荷带来的来源图标兜底；本机「显示聊天头像角标」开关关闭时只留来源图标，与通知一致）。
  - `notif/MirrorHistoryActivity.kt`：顶部新增「来源图标 + 标题 / 来源说明」头部布局（原来只有纯文字标题）；补齐状态栏 inset（`setOnApplyWindowInsetsListener`），避免图标与标题钻到状态栏下面。
- 会话点击直接复用点通知的入口：
  - `notif/NotifRenderer.kt`：抽出 `historyIntent(ctx, session, title, app)`（原 `detailIntent` 改用它），通知点击与历史消息页会话点击共用同一 Intent（相同 extras、`FLAG_ACTIVITY_NEW_TASK` + 独立 taskAffinity）。
  - `ui/NotifHistoryScreen.kt`：移除二级页内联手风琴展开 / 长文展开（本文件 17:00 左右的「手风琴」实现被本条替代），会话卡片改为可点击行（右侧箭头提示），点击即打开对应会话的 `MirrorHistoryActivity`——与点镜像通知打开的是同一个页面、同样的返回行为；页内统计、空状态、实时刷新保留。
- 测试：`NotifHistoryTest` 新增「会话快照带出来源图标与会话头像，缺失时为空串」1 例（app 137 例全过）。

### 说明

- 无协议 / 依赖 / 权限 / 清单改动；图标原始 Base64 串随会话元信息存内存，仍受 128 会话 LRU 与 60 条/会话上限约束，进程结束即清。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :app:assembleRelease` BUILD SUCCESSFUL（app 137 例全过）；release 包重装两台真机（versionCode 14）。
- 真机核实（Xiaomi 17 Max / HyperOS，收到 ColorOS 端镜像来的真实 QQ 通知；截图 `.shots/history-list-real.png`、`.shots/history-detail-real.png`）：主页「历史消息」卡片显示 QQ 图标 + 头像角标 + 最新一条；二级页会话行显示 QQ 图标 + 头像角标；点会话打开与点通知相同的 `MirrorHistoryActivity`（独立任务 t9003，标题左侧带来源图标、状态栏不遮挡、时间 + 正文逐条）；未读消息到达时列表实时刷新；返回回到历史消息页正常。

## 未发布（主页「历史消息」卡片去掉消息预览，2026-12-26）

### 改动

- `ui/NotifHistoryScreen.kt`：主页「历史消息」卡片移除「最近：应用 · 会话 + 最新一条正文」预览块（连同其中的来源图标）；有历史时只显示「共 N 个会话 · M 条消息」与「查看历史消息」按钮，无历史仍显示「还没有历史镜像消息」。二级页会话行、来源图标与点击进入会话历史页（复用点通知效果）均不变。

### 说明

- 原因：主页是最常被截图分享的界面，预览会把聊天标题与正文带到主页；消息内容与来源图标留在点进去后的二级页 / 会话历史页展示（见前一条 17:21 的未发布记录）。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :app:assembleRelease` BUILD SUCCESSFUL（app 137 例全过）；release 包覆盖安装两台真机（versionCode 14）；Xiaomi 真机链接恢复并收到 1 条真实镜像通知后截图确认卡片只显示「共 1 个会话 · 1 条消息」+ 按钮，无任何预览文本（截图 `.shots/history-home-nopreview.png`）。

## 未发布（修复同一 QQ 群聊被拆成多条会话：会话键去掉不可靠的通知 id，2026-12-26）

### 根因

- ColorOS 17 上 QQ 群聊每条消息单独发一条通知：`sbn.key` 里的通知 id 每条都不同（如 `1799383665`、`1799383667`…，真机 `dumpsys notification` 同时可见 30 条同标题不同 id 的 QQ 通知）、标题相同（`烛枫公会| 活跃用户总群 `，尾部带空格）、`groupKey` 相同。旧会话键 `pkg|id|归一化标题` 把通知 id 放进键里，每条消息各起一个会话——历史页出现同标题多条「QQ · 1 条」，同一群被拆成 7 个会话。
- 2026-12-22 的串台问题（同一通知槽位被复用给不同联系人）靠「键里带标题」已经解决，并不依赖 id；id 对会话归属反而不可靠。

### 改动

- `notif/NotifHistory.kt`：`sessionKey` 改为 `pkg|归一化标题`（标题为空时仍退回 `pkg|id`）；更新顶部说明、方法注释与 `metaFromKey` 注释（会话键格式变化）。代价写入注释：同一应用下两个恰好同名的会话会共用一段历史（通知 id 不可靠后没有额外信息可区分）。
- `notif/NotifRenderer.kt`：同步 `keyOf` 注释（逻辑未改，直接复用 `NotifHistory.sessionKey`）；`notif/MirrorHistoryActivity.kt` 同步 `EXTRA_SESSION` 注释。
- `NotifHistoryTest`：把「同名不同通知 id 不能并进同一个会话」改为「同名不同通知 id 仍并进同一会话」（含 QQ 群标题带竖线 / 尾部空格 / 未读角标、3 个不同 id 全部相等）；保留「同一 id 换联系人分桶」「不同应用同名不合并」「空标题退回 pkg|id」等断言。
- 其它历史合并、图标、复用通知点击页逻辑不变；会话键只存在内存，改键不涉及磁盘迁移。

### 说明

- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :app:assembleRelease` BUILD SUCCESSFUL（app 137 例全过）；release 包重装两台真机（versionCode 14）。真机现象证据来自重装前接收端历史页截图（`.shots` 之外，用户提供）：同标题 7 条会话；以及发送端 `dumpsys notification --noredact` 实时抓到的同标题不同 id 的 QQ 通知。
- 重装会清空内存历史；修复后的真实 QQ 群消息合并效果待下一批群消息到达后复看（群聊当时停止发言，未在本次窗口内等到新帧）。

## 未发布（新增独立模块「验证码复制」：镜像通知识别验证码、通知快捷复制、可自动写入剪贴板，2026-12-26）

### 新增模块

- 新增内置模块「验证码复制」（`module/builtin/OtpModule.kt`，`MODULE_ID = "builtin_otp"`，version 1.0.0），已在 `ModuleRegistry` 注册，模块页自动出现详情与设置页；独立于「剪贴板同步」模块（不发任何帧、停用互不影响），不读短信、不申请新权限、不改协议。
- 模块设置（声明式渲染，默认值均开）：
  - 「验证码自动写入剪贴板」（`auto_copy`，默认开）：镜像通知里识别到验证码时自动复制到本机剪贴板；关闭后只在通知上保留「复制验证码」按钮，点一下才复制。
  - 「复制成功后撤掉镜像通知」（`dismiss_after_copy`，默认开）：手动点按钮或自动复制成功后立即撤掉那条镜像通知（历史消息仍保留原文）；关闭后通知继续留在通知栏。

### 识别与复制

- `notif/OtpCode.kt`：纯文本识别（无 Android 依赖）。必须同时命中关键词（验证码 / 校验码 / 动态码 / 确认码 / OTP / verification code 等中英文写法）与 4~8 位数字（前后不贴字母数字，不截取手机号/订单号等长数字子串）；只扫描标题 + 最新一条正文；数字与关键词相对位置不限、间隔上限 24 字符，取最近候选（同距离 6 位优先于 4 位）；排除日期时间（`2026-12-26`、`12:30`）、金额（`¥1000`、`1000元`）、脱敏号码（`138****1234`）与「尾号1234」这类账号尾号。没有关键词的纯数字不识别（宁可漏、不乱复制）。
- `notif/NotifRenderer.kt`：`post()` 里调用 `OtpCopier.isAvailable` + `OtpCode.detect`；命中时给镜像通知加一个 `Notification.Action`「复制验证码 123456」（icon `ic_content_copy`，PendingIntent 指向透明写入页，requestCode 由通知 id 派生、`FLAG_UPDATE_CURRENT` 更新验证码）；`nm.notify` 之后再按开关尝试自动复制。新增 `dismissNow(ctx, notifId)`：立即撤通知并清理待撤任务（不走 800ms 防闪断延迟），只撤通知不清历史；原 `cancelNow` 改为复用它。
- `otp/OtpCopier.kt`：`autoCopyIfEnabled` 先走 `ClipSync.writeObserved(..., sensitive = true)` 直接写 + 变更回调/回读校验；未确认则拉起透明页 `otp/OtpCopyActivity` 抢焦点补写（3s 看门狗，超时只补日志，通知上的按钮始终保留）；同一条通知 + 同一个验证码只自动复制一次。复制成功后按 `dismiss_after_copy` 决定是否 `NotifRenderer.dismissNow`。日志只记验证码位数与结果，不记内容。
- `otp/OtpCopyActivity.kt`：透明写入页（沿用 `ClipApplyActivity` 的透明、不吃触摸、零动画、独立 taskAffinity/noHistory/excludeFromRecents、回读重试与 1.6s 硬超时）；用户点按钮（`user_tap=true`）成功/失败弹 Toast「已复制验证码」/「复制失败，请重试」，后台自动补写保持安静；结束 `finishAndRemoveTask()`。
- `clip/ClipSync.kt`：`WriteResult`、`writeObserved`、`writeAndVerify` 改为 `internal` 并新增 `sensitive: Boolean = false` 参数；新增 `clipData(text, sensitive)`：`sensitive=true` 时给 `ClipDescription.extras` 写 `EXTRA_IS_SENSITIVE = true`（Android 13+ 系统剪贴板浮层不预览、输入法不收进剪贴板历史）。现有剪贴板同步调用保持默认 `false`，行为不变。
- `AndroidManifest.xml`：新增 `.otp.OtpCopyActivity`（`exported=false`、`noHistory`、`excludeFromRecents`、独立 `taskAffinity`、系统半透明主题）；不涉及第三方 SDK 的 permission / provider / service。
- 文档：`README.md` 中英文模块列表新增「验证码复制」条目，并把「没做的」里的「验证码或短信读取」改为「短信或系统敏感通知读取」（本模块只处理已镜像到本机的通知文本，源设备 Android 15+ 被系统遮盖的敏感通知仍然镜像不过来）。

### 说明

- 未改动协议、依赖、`libs.versions.toml`、根构建脚本、Gradle/JDK 配置与任何只读文件；未改「剪贴板同步」模块的任何设置与帧路由。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleDebug` BUILD SUCCESSFUL；新增 `OtpCodeTest` 20 例（中英文关键词、数字前后位置、4~8 位、前导 0、距离/位数优先、无关键词纯数字、手机号、脱敏号码、日期时间、金额、账号尾号、超长数字串、空输入）与 `OtpModuleTest` 4 例（模块标识、两项默认值、设置声明、说明页分节），app 161 例全过。
- 尚未真机点测：通知动作按钮展示与点击复制、后台自动写入 / 透明页补写、两个开关在 HyperOS 与 ColorOS 上的表现待双机实测确认。

## 未发布（验证码复制：修复自动复制在受限 ROM 上无感失败，副标题直显验证码，重复同码消息重新复制，2026-12-26）

### 问题与原因

- 实测反馈「两张图的验证码都没识别到」。查 ColorOS 17（`2edfbb59`）日志：两条镜像通知（QQ、短信）都识别出了 6 位验证码，也挂了「复制验证码」动作，但自动复制失败且没有任何可见反馈，折叠的通知卡又看不到动作按钮，体感就是「压根没识别」：
  - ColorOS 未授权「显示在其他应用上层」时，后台 `setPrimaryClip` 被 AppOps 静默拦掉（`clipboardAccessAllowed: op=30 result=false callingPackage=com.duallink.app`），回读也是空；
  - 随后的透明页补写被后台启动限制（BAL）拦下且 `startActivity` 不抛异常，只能等 3s 看门狗写一行日志收场。
- 另一台（HyperOS）复测：同一会话连续发两条同验证码消息，第二条被 `lastAutoKey = notifId|code` 判成重复帧跳过自动复制（新消息时间戳变了，但键里没有 ts）。

### 改动

- `otp/OtpCopier.kt`：
  - 去重键改为 `notifId|ts|code`（`autoCopyIfEnabled` 新增 `ts` 参数），同一条通知的重复更新仍跳过，新消息同码会重新复制。
  - 自动复制未确认 → 拉透明页（看门狗 3s→2s）→ 透明页失败/超时/拉起异常时，降级发一条兜底提示通知「已识别验证码：123456 / 点此复制到剪贴板」（独立渠道 `duallink_otp`，HIGH 但静音不震动，锁屏 PRIVATE；点一下走透明页用户手势写入并 Toast，成功后撤掉提示并按开关撤镜像通知）。
  - 兜底提示带引导动作：未授权「显示在其他应用上层」时显示「开启后台自动复制」直达系统页；小米系已授权时显示「允许后台弹出界面」（复用 `OverlayAccess`）。
  - `onMirrorRemoved` 在镜像通知被撤掉时清掉对应兜底提示，避免留旧码；新增日志「已识别验证码并弹出点击复制提示」。
- `notif/NotifRenderer.kt`：
  - 识别到验证码时通知副标题直接带上验证码：`来自 短信 · 验证码 322261`（多条时 `… · 验证码 322261 · 共 N 条`），折叠态也能确认识别成功。
  - `dismissNow` 撤镜像通知时通知 `OtpCopier.onMirrorRemoved`；自动复制调用带上 `p.ts`。
- `module/builtin/OtpModule.kt`：设置摘要与说明页补上副标题显码、点击复制兜底提示、授权「显示在其他应用上层」后自动复制可后台直接生效等说明。
- `OtpCodeTest` 新增 2 例（短信「…雨课堂验证码是：322261，请不要透露给他人…」与 QQ「该喝喝【XX】您的验证码为123456，5分钟内有效」），确认识别口径本身覆盖这两种真实文案。

### 说明

- 识别逻辑本身未改（日志显示两条均识别为 6 位）；修复的是受限 ROM 上「识别到了但没有任何可见结果」的体验与重复同码去重。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleDebug` BUILD SUCCESSFUL（app 163 例全过）。
- 真机复测：release 包重新安装到两台设备，待用户确认副标题显码、ColorOS 兜底点击复制提示、授权后自动复制与重复同码消息的表现。

## 未发布（验证码复制：敏感剪贴板标记改为模块开关、默认关闭，2026-12-26）

### 改动

- `module/builtin/OtpModule.kt`：新增设置项「验证码剪贴板标记为敏感内容」（`sensitive_clip`，SWITCH，默认 `false`）+ 读取方法 `sensitiveClipEnabled`。默认关闭时与「剪贴板同步」写入的普通文本行为一致：会出现在键盘上方剪贴板候选条（点选即可粘贴），也可能被输入法收进剪贴板历史；打开后才给 `ClipData` 打 `EXTRA_IS_SENSITIVE`（Android 13+ 候选条/系统剪贴板预览不显示、输入法不入历史）。说明页与设置摘要同步更新。
- `otp/OtpCopier.kt`：自动复制（`writeObserved`）与透明页写入（`writeAndVerify`）不再写死 `sensitive = true`，改为读 `OtpModule.sensitiveClipEnabled(ctx)`。
- `OtpModuleTest`：默认值断言补上「敏感标记默认关」，设置声明断言改为三项开关。
- `OtpCopier.kt` 写回 `sensitive` 参数本身未变（`ClipSync.clipData` 仍是原来的通用能力），剪贴板同步模块行为不变。

### 说明

- 原因：上一版验证码写入固定带敏感标记，Android 13+ 输入法/系统会忽略敏感剪贴板，导致键盘上方候选条不显示，表现为「悄悄写入」；用户要求默认不标记并做成开关。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleDebug` BUILD SUCCESSFUL（app 163 例全过）；release 包重装两台设备（versionCode 仍 14）。

## 未发布（「显示在其他应用上层」补进首次引导 + 设置页常驻入口，2026-12-26）

### 改动

- 首次引导（`ui/OnboardingScreen.kt`）：
  - `OnboardingStep` 在「通知使用权」与「电池与后台」之间新增可选的「后台可见」（`OVERLAY`），共 6 步；`OnboardingStatus` 新增 `overlayGranted`，判据 `OverlayAccess.isGranted`。
  - 新增 `OverlayStep` 步骤组件：说明 ColorOS 17 等系统后台拦截剪贴板写入（未授权只能弹提示等用户点一下、授权后后台自动写入直接生效），状态标签「已授权/未授权」，未授权给「去开启『显示在其他应用上层』」按钮（`OverlayAccess.openSettings`）；小米系（`OverlayAccess.isMiuiFamily`）额外提示并在同一页给出「打开小米权限编辑页（后台弹出界面）」按钮；页尾注明可选、随时可在设置页补开。
  - 点「去开启」后置 `overlayPendingReturn`，从系统设置返回 `ON_RESUME` 刷新 `overlayOk`，`OnboardingFlow.shouldAutoAdvance` 扩展到 `NOTIFICATION` 与 `OVERLAY` 两步：授权成功自动进入下一步；返回/下一步/上一步时同步复位标记。
  - 「后台可见」与配对一样是可选步骤：`initialStep`（重入引导起点）不把它当判据，未授权不阻塞引导完成。
  - 新增 `OverlayStepPreview`（浅色/深色）；版本说明与注释同步为 6 步。
- 设置页常驻入口（`MainActivity.kt`）：
  - 新增「显示在其他应用上层」卡片（副标题「后台自动写入剪贴板（剪贴板同步 / 验证码复制）」）：右侧状态标签「已授权/未授权」，未授权时给「去开启『显示在其他应用上层』」按钮（`OverlayAccess.openSettings`，失败 Toast + 日志）；小米系额外显示「打开小米权限编辑页（后台弹出界面）」按钮。`overlayOk` 状态随主页轮询（约 1.2s）刷新，从系统设置返回即可见；设置页预览补参数。
- 文档：无协议 / 依赖 / 只读文件改动；`OtpModule` 说明页上一轮已说明该权限作用，本次未再改。

### 说明

- 这是可选权限：未授权时验证码复制仍可通过通知动作 / 兜底提示点击复制，「剪贴板同步」仍走原来的三段兜底；授权后 ColorOS 等系统后台自动写入与透明页补写可直接通过。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleDebug` BUILD SUCCESSFUL；`OnboardingFlowTest` 更新为 6 步顺序/步号/进度，新增「后台可见判据」「返回自动前进_后台可见」「起始步骤_后台可见可选」3 例，app 166 例全过。
- release 包重装两台真机，待用户验证首次引导第 5 步展示与跳转、设置页卡片状态刷新与入口。

## 未发布（历史消息二级页：会话卡片支持左滑删除，2026-12-27）

### 改动

- `notif/NotifHistory.kt`：新增纯逻辑 `removeSession(history, key)`——从历史表里就地删掉一个会话并返回是否真的删掉；键为空 / 空白、会话不存在（已删过 / 已被 LRU 淘汰）返回 `false` 且不动表。
- `notif/NotifRenderer.kt`：新增 `removeSession(session)`——在历史锁内删掉该会话的历史条目与展示元信息，并自增 `historyVersion`（主页「历史消息」卡片与二级页随之刷新）；会话不存在 / 键为空白时返回 `false`、不刷版本号。只动本机内存，不撤通知栏镜像、不动对端 / 对账账本；同一会话之后再来新消息，由 `historyOf` 的 `getOrPut` 重新建一段从新消息开始的历史。
- `ui/NotifHistoryScreen.kt`：二级页会话卡片外包一层 Material3 `SwipeToDismissBox`（`rememberSwipeToDismissBoxState` + 仅开启 `EndToStart` 方向，`enableDismissFromStartToEnd = false`），左滑露出 `errorContainer` 红底 + 删除图标「删除」（`SwipeDeleteBackground`，与卡片同圆角）；滑过阈值松手、落定到 `EndToStart` 后由 `onDismiss` 调 `NotifRenderer.removeSession` 删除该会话，日志只记条数不记标题正文；列表头提示补「左滑删除」，`NotifHistoryContent` 增加 `onDeleteSession` 参数、预览同步补参；KDoc 去掉「只读、不提供删除」旧描述。
- `NotifHistoryTest`：新增 5 例——删除只删目标会话其余保留、不存在 / 空键 / 空白键返回 `false` 不改表、重复删除第二次返回 `false`、删掉最后一个会话后快照为空且空表删除安全、删除后同会话再来新消息从新消息重新累积。

### 说明

- 删除只作用于本机内存里的历史（历史本来就只存内存、重启应用或进程被回收即清空）：不撤通知栏里正在显示的镜像通知，也不通知对端；对端之后再来该会话的新消息会重新出现为新会话。
- 会话历史详情页（`MirrorHistoryActivity`）仍只读；本次只在二级页（会话列表）做整段会话的左滑删除，未做逐条消息删除。
- 验证：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleDebug` BUILD SUCCESSFUL（app 171 例全过，`NotifHistoryTest` 31 例）；`assembleRelease` 成功（1,809,515 B，sha256 `04f0dc12…7b89`，versionCode 仍 14），已 `install -r` 覆盖两台真机（保留数据）。真机左滑手势与删除效果待验证（测试时备用机 2edfbb59 历史为空）。

## 未发布（音乐控制：新增「唤醒对端音乐软件」，2026-12-27）

对端没打开音乐 App 时没有活跃 MediaSession，`/media/cmd` 的 PLAY 无处可发（卡片只能显示「没有正在播放的音乐」）。本次在音乐控制卡片新增「唤醒对端音乐软件」：一键让对端把指定的音乐软件拉到前台，等它建立会话后现有播放 / 暂停 / 音量控件即可正常使用；不需要任何新权限（前台服务进程从后台 `startActivity` 在 ColorOS 17 / HyperOS 4.0 真机探针均通过）。设计于 12-27 下午按用户要求改为**两端各自设置自己的「可被对端唤醒」应用列表**（单向同步给对端画按钮、各端最多 8 个，互不影响、不合并）。

- `core-proto/Paths.kt`：新增 `/media/wake`（同步本端可被对端唤醒的应用列表）、`/media/launch`（请求对端启动某个可唤醒应用）、`/media/launch/ack`（回执）。
- `core-proto/MediaPayload.kt`：新增 `MediaWakeApp`（pkg / app）、`MediaWakeList`（apps + ts；列表压成 `\n` 分隔、pkg 与 app 之间 `\u0001` 的字符串字段，单帧上限 16 条防异常报文，ts 仅诊断不参与合并；坏行跳过而非整帧报错，重名保留先出现的）、`MediaLaunchReq`（id / pkg / ts）、`MediaLaunchAck`（id / ok / reason）。
- `model/MediaWakePolicy.kt`（新文件）：纯逻辑策略——`isValidWakePkg` 包名校验；`sanitizeWakeApps` 对端列表清洗（非法包名丢弃、按包名去重、展示名去控制字符并截断、上限 8 个）；`mediaWakeRejectReason(requestPkg, allowedPkgs, peerAllowed)` 请求放行判定（顺序 NOT_AUTHORIZED > BAD_PKG > NO_TARGET > NOT_IN_LIST——先看 `peerMayControlMe` 授权，再校验包名合法、本机列表非空、且请求包名在本机列表里——对端不能借这个帧启动任意应用）。
- `media/MediaWake.kt`（新文件）：本机启动器——`getLaunchIntentForPackage` + `startActivity(NEW_TASK)` 启动指定包，`resolveLabel` 解析本地应用名（解析不到退回同步来的展示名 / 包名）；结果分 Ok / NotInstalled / Failed。
- `prefs/Prefs.kt`：新增 `mediaWakeApps`（`List<MediaWakeApp>`，本机设置、本机所有，持久化为 `\n` + `\u0001` 字符串；展示名可空，包名为空才丢）；对端发来的列表不写入此项。
- `link/LinkHub.kt`：新增 `peerWakeApps` 内存态（对端同步来的列表，清洗后保存，断链即清空）；路由 `/media/wake`（清洗后覆盖、列表不变不刷）、`/media/launch`（`peerMayControlMe` + 本机列表校验，回 ack；成功后 1.2s / 2.5s 各 `MediaBridge.refresh()` + 强制补推一次状态，等对端音乐软件建会话）、`/media/launch/ack`（只认在途 id，文案取发送时记录的 `wakePendingLabel`）；`sendMediaWake(ctx, pkg)` 走与 `sendMediaCmd` 相同的权限闸（已连接 + 本机开关 + 方向 + 对端总开关）+ 包名合法性校验，5s 无回执提示超时；`pushMediaWakeConfig` 在握手完成与本机改列表后同步（空列表也发，让对端清掉按钮）；`wakeStatus` / `wakeStatusTone` 供卡片显示结果；断链时作废在途请求并清空 `peerWakeApps`。
- `MainActivity.kt`：音乐控制卡片新增唤醒区块——「本机允许被对端唤醒」行（本机列表展示 + 设置 / 修改按钮）、按对端列表逐应用画「唤醒对端「X」」按钮（与播放控件同一套 `mediaAllowed` 闸，名字优先用本机解析的同包名应用名，解析不到退回同步名 / 包名）、无列表 / 未连接时的引导文案、结果状态行按语气着色；`MediaWakePickerDialog` 改为多选（搜索应用名 / 包名 + Checkbox + 「已选 N/8」计数 + 选满提示，勾选即保存并经 `pushMediaWakeConfig` 同步，点「完成」关闭），含浅 / 深色 @Preview；复用 `NotifWhitelistScreen.kt` 的 `loadLaunchableApps` / `AppEntry`（改为 internal）。
- 测试：`MediaWakeTest` 15 例（包名合法 / 空值 / 超长边界 / 非法字符；未授权 / 非法包名 / 空列表 / 不在列表 / 放行；列表清洗去非法 / 去重 / 截断 / 控制字符 / 空输入）；`MediaPayloadTest` 新增 9 例（新帧往返、缺字段默认值、trim、嵌套 JSON 拒绝、ack 缺 ok 默认失败、坏行跳过、重复包名保留首个、单帧上限截断）。

### 说明

- 两端**各自设置自己的列表**：本机列表 = 「对端可以唤醒本机哪些应用」，经 `/media/wake` 单向同步给对端画按钮；对端点按钮只带包名请求，本机按**自己**的列表校验后才启动。旧版「共享单一目标 + `(ts, pkg)` 收敛」方案已废弃，协议字段随之从 `pkg/app/ts` 改为 `apps/ts`，**两端需同装新包**。
- 唤醒只负责把 App 拉到前台（等价于点桌面图标），不自动播放；音乐软件建立 MediaSession 后对端会收到新的 `/media/state`，再用现有播放键控制。后续可选：唤醒后等会话出现自动补发 PLAY。
- 安全：`/media/launch` 与 `/media/cmd` 同一套授权闸，且只允许启动本机自己列表里的包；协议帧仍走 V3 加密 + 认证。
- 验证（改为「各自设置列表」后）：`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleDebug` BUILD SUCCESSFUL（core-proto 101 例、app 186 例全过，`MediaWakeTest` 15 例）。旧单目标版（12-27 15:47–16:00）曾双机真机实测通过（唤醒成功 / 未安装提示 / 清除设置 / 搜索过滤），但协议与 UI 均已改为各自列表，**两端已同装新构建包（16:07 以 release 签名覆盖安装两台并拉起主页），待真机手测**：多选上限 8、对端列表逐项按钮唤醒成功 / 未安装失败回执、列表修改即时同步、断链后重连握手重发、两端列表不同互不影响；本版尚未上真机。
- 12-27 16:13 UI 调整（按用户反馈）：唤醒按钮移到音量调整下方；对端应用按钮改紧凑样式——一行三个（`chunked(3)` + 等宽 `weight(1f)`、不足三个补空位）、按钮上只显示软件名（超长省略）；`Prefs` 新增 `mediaWakeConsentOk`（本机布尔、默认 false）——第一次添加唤醒软件时弹「允许 DualLink 打开软件？」确认框（说明只限勾选应用、取消勾选即收回授权），点「允许」才写入并同步、取消不写，之后再添加不再弹；取消勾选不需要确认。
- 验证（16:13）：`testDebugUnitTest + core-proto:test + assembleDebug + assembleRelease` BUILD SUCCESSFUL（core-proto 101 / app 186），release 1,825,899 B sha256 `8f24ae0a…` 已 `install -r` 覆盖两台并 `force-stop` 后重启主页。
### 已知限制与权限（12-27 16:17 实测，目标机 DualLink 在后台时）

- 被唤醒的目标机 DualLink 若处在**后台**，`startActivity` 会被系统静默拦截（不抛异常，DualLink 仍回执「✅ 已唤醒」但应用没起来），需目标机授予系统权限：
  - **显示在其他应用的上层**（`SYSTEM_ALERT_WINDOW`）：Android 后台启动（BAL）门槛；HyperOS 4.0 缺它报 `ActivityTaskManager: Background activity launch blocked! ... BAL_BLOCK`（ColorOS 17 已授权时正常）。
  - **后台弹出界面**（小米/HyperOS 专有，`MIUIOP(10021)`）：缺它时即便 BAL 放行，仍被 `MIUILOG- Permission Denied Activity` + `Abort background activity starts from <uid>` 拦截。
- 实测对照（`9e1d07a6` 小米 17 Max / HyperOS 4.0，`appops set` 后从 `2edfbb59` 点唤醒）：仅 10021 allow → `BAL_BLOCK`；仅 SAW allow → `BAL_ALLOW_SAW_PERMISSION` 后仍 MIUI 拒；两者都 allow → 网易云直接置前台，链路成功。
- 已通过 `appops set com.duallink.app SYSTEM_ALERT_WINDOW allow` 与 `appops set com.duallink.app 10021 allow` 给 `9e1d07a6` 放行；权限引导与失败回执已补进代码（见下条）。
- 12-27 16:24 权限引导 + 后台被拦时返回失败回执（两条都做进代码）：
  - `rom/OverlayAccess.kt`：新增 `backgroundStartAllowed(ctx)`——反射 `AppOpsManager.checkOpNoThrow(int,int,String)` 读 MIUIOP 10021 状态（字符串 `MIUIOP(10021)` 不能被 `strOpToOp` 解析，实测 `appops get … 'MIUIOP(10021)'` 报 Unknown operation string）；true=允许 / false=拒绝 / null=读不到或非小米系。
  - `link/LinkHub.kt`：`routeMediaLaunch` 在授权与列表校验通过后、`MediaWake.launch` 之前做后台启动预检：`isAppVisible()` 用 `ActivityManager.getMyMemoryState` 的 importance，只有 FOREGROUND(100) / VISIBLE(200) 算可见（注意 FOREGROUND_SERVICE=125 数值比 VISIBLE=200 小，不能写 `<= VISIBLE`，第一版踩过这个坑）；不可见时——① 无「显示在其他应用的上层」→ 回执失败「本机 DualLink 在后台且未开启「显示在其他应用的上层」，已被系统拦截」；② 小米系 `backgroundStartAllowed == false` → 回执失败「本机未允许「后台弹出界面」，已被 HyperOS 拦截」；③ 状态读不到（null）记日志后仍尝试。状态读不到时按「可见」处理，不误拦。
  - `MainActivity.kt`：唤醒设置行下方按状态显示权限提示 +「去开启」：`!overlayOk` 红字提示「显示在其他应用的上层」（`OverlayAccess.openSettings`）；小米系且 `miuiBgOk != true`（轮询里 `backgroundStartAllowed` 刷新）提示「后台弹出界面」（`OverlayAccess.backgroundStartIntent`）；已授权后提示自动消失。
  - 真机验证（9e1d07a6 主力机后台 + 2edfbb59 点按钮，`uiautomator dump` 定位 + `input tap`）：仅撤销悬浮窗 → 备机显示「❌ 唤醒失败：本机 DualLink 在后台且未开启「显示在其他应用的上层」，已被系统拦截」，主力机未起应用；仅撤销 10021（悬浮窗保留）→「❌ 唤醒失败：本机未允许「后台弹出界面」，已被 HyperOS 拦截」；两项都放行 → 网易云置前台成功。界面提示：10021 被拒时出现提示行，改 allow 后一个轮询周期内消失（反射读取在 HyperOS 4.0 可用）；权限恢复后两台停在 DualLink 主页（主力机）。
  - 构建：`testDebugUnitTest + core-proto:test + assembleDebug + assembleRelease` BUILD SUCCESSFUL（core-proto 101 / app 186），release 已重装两台并 force-stop 重启。
- 12-27 16:31 熄屏 / 锁屏唤醒补全（全屏通知 + 「锁屏显示」权限 + 失败回执）：
  - 实测现象（9e1d07a6 熄屏、SAW + 10021 都已开）：`startActivity` 被 `MIUILOG- Permission Denied Activity KeyguardLocked` + `Abort background activity starts` 拦下；放开 `MIUIOP(10020)`（锁屏显示）后任务能切到锁屏后面，但屏幕仍 `mWakefulness=Dozing`（用户看不到）。
  - `AndroidManifest.xml`：新增 `USE_FULL_SCREEN_INTENT` 权限（HyperOS 4.0 实测默认 `granted=true`）。
  - `media/WakeAlert.kt`（新文件）：熄屏唤醒专用高重要性无声渠道 `wake_screen_fsi` + 全屏通知（`setFullScreenIntent` 指向目标应用 LAUNCHER 意图，`CATEGORY_ALARM`，8 秒超时自动消失）；`canUseFullScreen`（Android 14+ `canUseFullScreenIntent()`）与 `settingsIntent`（「全屏通知」设置页，解析不到退回应用详情）。
  - `media/MediaWake.kt`：抽出 `launchIntent(ctx, pkg)`（LAUNCHER 意图 + NEW_TASK）供普通启动与全屏通知共用。
  - `rom/OverlayAccess.kt`：抽出 `miuiOpAllowed(ctx, op)`（反射 `checkOpNoThrow(int,int,String)`），`backgroundStartAllowed` 改为 `miuiOpAllowed(ctx, 10021)`；补 10020 =「锁屏显示」用途说明。
  - `link/LinkHub.kt`：`routeMediaLaunch` 授权 / 列表校验后先判「熄屏或锁屏」（`!PowerManager.isInteractive || KeyguardManager.isKeyguardLocked`）：小米系 `miuiOpAllowed(10020) == false` → 回执失败「本机未允许「锁屏显示」，锁屏时无法唤醒」；未安装 →「本机未安装该应用」；否则发全屏通知，成功回 ok（日志「🌙 已用全屏通知唤醒「X」（熄屏/锁屏）」+ 1.5s / 3s 补推媒体状态）；`WakeAlert.launch` 失败 → 回执「本机熄屏且未开启「全屏通知」权限，无法亮屏唤醒」。非熄屏 / 锁屏才走原来的 BAL 预检 + `startActivity`。
  - `MainActivity.kt`：权限提示块新增「全屏通知」提示（`!fsiOk` 红字 + 去开启 → `WakeAlert.settingsIntent`）；小米系提示合并为「后台弹出界面与锁屏显示」（`miuiBgOk != true || miuiLockOk != true`）；`fsiOk` / `miuiLockOk` 随轮询刷新。
  - 真机验证（9e1d07a6 熄屏 + 2edfbb59 点按钮）：熄屏 → 日志「🌙 已用全屏通知唤醒…」，`mWakefulness` 从 `Dozing` 变 `Awake`，`mFocusedApp` 为网易云（锁屏盖在上层，解锁后即网易云——网易云本身不支持锁屏上层显示，无法绕过安全锁屏）；仅撤 10020 → 备机显示「❌ 唤醒失败：本机未允许「锁屏显示」，锁屏时无法唤醒」，恢复 allow 后正常。
  - 构建：`testDebugUnitTest + core-proto:test + assembleDebug + assembleRelease` BUILD SUCCESSFUL，release 重装两台。
- 12-27 16:42 熄屏唤醒覆盖所有 ROM（三层兜底 + ColorOS 实测）：
  - 现象（2edfbb59 ColorOS 17 熄屏实测）：FSI 通知已发（渠道 `mImportance=4`，但 Oplus 日志 `importance=3 / notification_type=others`）、`USE_FULL_SCREEN_INTENT` appops 也已 allow，系统仍不触发亮屏（`mWakefulness` 仍 `Asleep`）；换带默认提示音的渠道（`wake_screen_fsi_v2`）后仍然不亮——确认 ColorOS 不走 FSI 亮屏，不是「无声渠道」的问题。
  - `AndroidManifest.xml`：新增 `WAKE_LOCK`（普通权限）。
  - `media/WakeAlert.kt`：渠道改为 `wake_screen_fsi_v2`（保留默认提示音）；新增 `wakeUpScreen(ctx)`——`FULL_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP | ON_AFTER_RELEASE` 持 4 秒请求亮屏（AOSP PowerManagerService 仍支持，ColorOS 靠它亮屏）。
  - `link/LinkHub.kt` 熄屏 / 锁屏分支改为三层兜底：① `WakeAlert.wakeUpScreen` 亮屏；② `WakeAlert.launch` 全屏通知；③ 持有「显示在其他应用的上层」豁免时才直接 `startActivity` 把目标应用放到锁屏下层（无悬浮窗时不信任 `startActivity` 的结果，避免被 BAL 静默拦下还回成功）。成功条件 `fsi || canDirectStart`；失败回执「本机熄屏且未开启「全屏通知」权限，无法拉起应用（已尝试亮屏）」；日志区分「🌙 已用全屏通知唤醒…」与「🌙 已亮屏并拉起…（FSI 不可用，走悬浮窗豁免）」。
  - 真机验证：ColorOS 17（2edfbb59）熄屏 → `Asleep→Awake`、`mFocusedApp=com.netease.cloudmusic`（锁屏盖在上层，解锁即网易云）；HyperOS 4.0（9e1d07a6）熄屏 → 仍 `🌙 已用全屏通知唤醒…`、Awake、netease focused；HyperOS 撤销 `USE_FULL_SCREEN_INTENT` 后 → 降级日志「🌙 已亮屏并拉起…（FSI 不可用，走悬浮窗豁免）」，Awake、netease focused；10020 缺失回执仍生效。
  - 构建：`testDebugUnitTest + core-proto:test + assembleDebug + assembleRelease` BUILD SUCCESSFUL；release 重装两台；测后恢复主力机 `USE_FULL_SCREEN_INTENT=allow`。ColorOS 上 `USE_FULL_SCREEN_INTENT` 保持 allow、ColorOS 的「显示在其他应用的上层」原本已 allow。
- 12-27 16:45 其它 ROM 的唤醒权限指引（RomGuide 接入）：
  - `rom/RomGuide.kt`：新增 `wakeGuide(ctx)`——复用已有的 ROM 识别（11 种：HyperOS / ColorOS / HarmonyOS / MagicOS / OriginOS / Flyme / One UI / myui / RedMagic / MyOS / AOSP），按 ROM 给出唤醒要开的开关步骤；跳转候选依次为（小米系先 `OverlayAccess.backgroundStartIntent`）→ 悬浮窗页 → 全屏通知页 → 该 ROM 原有候选设置页 → 应用详情 / 电池优化页，`openBestSettings` 逐个 try/catch，不假设私有开关一定存在（文案带「如有」）。
  - `MainActivity.kt`：本机列表非空时在权限提示下方加「唤醒权限设置指引（按本机 ROM）」入口，点击弹 AlertDialog 显示该 ROM 的步骤 +「打开设置页」「关闭」。
  - 说明：非小米 ROM 的私有开关（后台弹出界面 / 关联启动 / 锁屏显示等）App 读不到状态，无法像 MIUI 那样做自动检测与失败回执；命中与否取决于该 ROM 是否遵从 AOSP 标准路径（唤醒锁 + SAW + FSI）。已实测：HyperOS 4.0、ColorOS 17；项目既有结论其余 ROM（OriginOS / Flyme / MagicOS / One UI / myui / 红魔 / 努比亚）仍无真机回报，需外部测试后用同样方法补私有 op 适配。
  - 真机核验：ColorOS 备机弹窗标题「唤醒权限指引 · OPPO / 一加 / realme（ColorOS）」、HyperOS 主力机「唤醒权限指引 · 小米 HyperOS / MIUI」，步骤与 ROM 对应；tests + assembleDebug + assembleRelease BUILD SUCCESSFUL，release 重装两台。
## v1.2-beta1（versionCode 15，2026-12-27）

在 v1.1-RC4 基础上新增「唤醒对端音乐软件」（含熄屏唤醒与跨 ROM 权限指引）与「历史消息会话左滑删除」。协议仍为 V3 帧 + hello v5，签名不变，可从 v1.1-RC4 直接覆盖升级。

### 相对 v1.1-RC4 的变化

- **唤醒对端音乐软件**（音乐控制卡片，音量条下方）：对端没开音乐 App 时没有 MediaSession，PLAY 无处可发；两端各自设置「本机允许被对端唤醒」的音乐软件列表（最多 8 个，首次添加弹「允许 DualLink 打开软件？」确认框），经 `/media/wake` 单向同步给对端画按钮（一行三个、只显示软件名）；对端按自己的列表校验 `/media/launch{pkg}` 并回 `/media/launch/ack`，未安装 / 未授权 / 超时 / 断链均有明确文案。
- **熄屏 / 锁屏唤醒（三层兜底）**：普通 `startActivity` 熄屏只把任务切到锁屏后、屏幕不亮；改为 全屏通知（`WakeAlert`，`USE_FULL_SCREEN_INTENT`，8s 自动消失）+ `FULL_WAKE_LOCK|ACQUIRE_CAUSES_WAKEUP` 亮屏 + 有悬浮窗豁免时直接拉起。HyperOS 4.0 / ColorOS 17 熄屏均验证可亮屏并拉起目标应用。
- **权限与失败回执**：`OverlayAccess` 反射读 MIUIOP 10021（后台弹出界面）/ 10020（锁屏显示）；后台或锁屏缺权限时回执明确失败原因（不再误报成功）；卡片按状态显示「显示在其他应用的上层」「全屏通知」「后台弹出界面 / 锁屏显示」提示 + 去开启（授权后自动消失）。
- **其它 ROM 指引**：`RomGuide.wakeGuide` 按 11 种 ROM 给出唤醒权限步骤 + 设置页跳转候选；主页新增「唤醒权限设置指引（按本机 ROM）」弹窗。
- **历史消息会话左滑删除**：二级页会话卡片支持左滑删除（只删本机内存历史，不撤镜像通知、不通知对端）。
- `README.md` 当前版本同步为 `1.2-beta1`（versionCode 15）。

### 版本

- `versionCode 14 → 15`，`versionName "1.1-RC4" → "1.2-beta1"`。
- 协议仍为 V3 帧 + hello v5；新增三条业务路径 `/media/wake`、`/media/launch`、`/media/launch/ack`（唤醒功能需两端均为本版）。
- 签名证书不变（release，SHA-256 `c5c18b1e…dcac`），可直接覆盖 v1.1-RC4；Manifest 新增 `USE_FULL_SCREEN_INTENT`、`WAKE_LOCK`（无新增第三方依赖）。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleRelease`：BUILD SUCCESSFUL（core-proto 101 例、app 186 例全过）。
- 双机真机（9e1d07a6 Xiaomi 17 Max / HyperOS 4.0 ↔ 2edfbb59 Redmi Note 12 Turbo / ColorOS 17）：各自多选应用、对端按钮逐项唤醒、未安装 / 权限缺失回执、列表即时同步、后台 / 熄屏 / 锁屏三层兜底、ROM 权限指引弹窗均已验证。
- 包体：`DualLink_1.2-beta1.apk` 1,842,355 字节，sha256 `5cde0802…9480`，versionCode 15 / versionName 1.2-beta1，签名证书 `c5c18b1e…dcac`。

### 已知限制

- 安全锁屏无法被第三方 App 绕过：熄屏 / 锁屏唤醒后屏幕亮起，解锁即见目标应用（目标应用不支持锁屏上层显示）。
- 其它 ROM（OriginOS / Flyme / MagicOS / One UI / myui / 红魔 / 努比亚）无实机验证，走标准三层兜底 + ROM 权限指引，待外部回报。
- 其余历史遗留 / 未点测项以《DualLink-待办清单-2026-12-10.md》为准。

## 未发布（蓝牙耳机流转 · M0 反射探针验证，2026-12-27）

- 新增临时调试入口：`diag/AudioProbe.kt` + `ui/AudioProbeCard.kt`（设置页最底部「蓝牙耳机流转 · M0 探针（调试）」卡片）。功能：列出全部已配对设备及 A2DP / HFP 状态；按设备反射调用 `BluetoothA2dp.disconnect / connect(BluetoothDevice)`、`BluetoothHeadset.disconnect(BluetoothDevice)`；可开关的广播监听（A2DP / HFP 连接状态 + ACL 上下线）。结果全部写入「日志」页（MAC 走 `LinkHub.maskedMac` 脱敏），调用后 2.5s 自动回读状态。仅用户点击触发、无 exported 组件、不改 Manifest、无新依赖。
- 真机结果（Xiaomi 17 Max / HyperOS 4.0 与 Redmi Note 12 Turbo / ColorOS 17，均 Android 17 / targetSdk 37，仅持 `BLUETOOTH_CONNECT`）：三项反射**全部放行**，两机 logcat 我方进程均无 `hiddenapi` / `Accessing hidden` 记录——
  - HyperOS：`A2DP.disconnect` → true（0ms），广播 已连接→断开中→未连接（约 0.75s），HFP 仍已连接；`HFP.disconnect` → true（3ms），+0.2s ACL 已断开；`A2DP.connect` → true（1ms），+1.2s A2DP 已连接。
  - ColorOS：`A2DP.connect`（接管）→ true（11ms），+1.7s ACL、+2.5s A2DP 已连接、+6s HFP 由耳机自连；`A2DP.disconnect` / `HFP.disconnect` 同样成功（HFP 断开后 +0.2s ACL 释放）。
  - 端到端手动流转（小米断 A2DP+HFP → Redmi 反射 connect 接管）成功，期间小米侧无回连广播；反向同样成功。测后耳机已还原回小米机，两端广播监听已停。
- 结论：评估报告主线「普通 App 反射 A2DP connect/disconnect + HFP disconnect」在目标两台机成立，不需要 Shizuku / `BLUETOOTH_PRIVILEGED`；可进入正式「手动一键流转」模块开发（对端确认复用 `GuardConfirm`）。探针为临时入口，正式模块落地时移除或收编。
- 单测：新增 `AudioProbeTest` 7 例（设备名兜底 / 音频大类 / 状态文案 / 快照行）；`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleDebug` 与 `:app:assembleRelease` 通过；release 包（versionCode 15，同 RC 签名，sha256 `010b88e2…b990`）`install -r -d` 覆盖安装两台验证（保留配对与配置）。

## 未发布（蓝牙耳机流转：正式模块「手动一键流转」，2026-12-27）

- **新增内置模块 `builtin_audio`「蓝牙耳机流转」**（默认启用模块、开关「允许耳机流转」默认关；两机都打开才能流转）：
  - `audio/AudioHandover.kt`：手动一键流转状态机。发起端 `WAIT_ACK → RELEASING_A2DP → RELEASING_HFP → GUARD`，接管端 `WAIT_CONFIRM → WAIT_GO → CONNECTING`；A2DP / HFP 断开与连接一律以广播 + 状态回读为准（不以反射返回 true 判成功）；失败 / 超时 / 断链 / 策略关闭时回滚重连本机耳机；回连顶回有 12s 窗口、最多 4 次、500ms 最小间隔。
  - `audio/AudioBridge.kt`：蓝牙侧读状态 + 反射调用（`BluetoothA2dp.connect/disconnect`、`BluetoothHeadset.disconnect`）；日志 MAC 走 `LinkHub.maskedMac` 脱敏。
  - `audio/AudioHandoverCodec.kt` + `audio/AudioGuardPolicy.kt`：四条消息编解码（`/audio/handover/req|ack|go|result`，宿主静态路由不受模块启停影响）、原因码文案、回连顶回判定纯逻辑；MAC 校验归一化、畸形输入返回 null 不抛异常。
  - `module/builtin/AudioModule.kt` + `ModuleRegistry`：声明式开关 / 使用说明 / `ping` 自检帧；启停、开关变更、链路连接时预热蓝牙代理并驱动策略变更中止。
  - `ui/AudioHandoverCard.kt`（`ModuleDetailScreen` 在模块 id 匹配时插入）：每 1s 刷新设备/A2DP/HFP 状态与代理状态；只给「当前 A2DP 已连接本机」的耳机画「把「X」切到对端」按钮；状态行显示进行中 / 最近一次结果与失败原因。
  - 对端确认：`MainActivity` 前台弹 AlertDialog（允许 / 拒绝），后台 / 锁屏弹高优先级通知（`AudioHandoverReceiver`，Manifest `exported=false`）；30s 超时自动拒绝并回执。
  - `Paths.kt` 新增 `AUDIO_HANDOVER_REQ/ACK/GO/RESULT`；`LinkHub` 静态路由表接 4 条 + `setState` 断链时中止流转；`MainActivity` 设置页移除 M0 临时探针卡片，删除 `diag/AudioProbe.kt`、`ui/AudioProbeCard.kt`、`AudioProbeTest.kt`（已收编）。
- **真机验证（Xiaomi 17 Max / HyperOS 4.0 ↔ Redmi Note 12 Turbo / ColorOS 17，均 Android 17；耳机 MOONDROP PILL 两机均已配对）**：
  - 正向小米 → Redmi：对端弹窗（耳机名 + 脱敏 MAC）→ 允许 → 小米 A2DP.disconnect true、广播 断开中→未连接，HFP.disconnect true、HFP 未连接 → 350ms 后发 GO → Redmi A2DP.connect true、ACL +1.7s、A2DP 已连接 +3.0s → Redmi 回执成功，小米显示「已完成（不含人工确认等待约 4s）」；最终 Redmi A2DP/HFP 已连接（HFP 约 +6s 由耳机自连），小米无残留，期间无回连广播。
  - 反向 Redmi → 小米：同样成功，Redmi 显示「已切到对端（10.2s，含人工确认等待）」、小米「已切到本机（1.1 秒）」并接管耳机（A2DP+HFP 已连接）。
  - 拒绝路径：Redmi 发起 → 小米点「拒绝」→ Redmi 显示「对端未允许：对端用户拒绝」，耳机仍在 Redmi（two active_a2dp 校验仅 Redmi 持有）。
  - 对端开关关闭：小米关闭「允许耳机流转」→ Redmi 发起 → 立即回执「对端未允许：对端未开启耳机流转（模块停用或开关关闭）」，小米不弹确认。
  - 自检帧：`耳机流转自检：模块启用=是，开关「允许耳机流转」=开，蓝牙=开，代理=A2DP 代理=就绪｜HFP 代理=就绪，链路=已连接`；两端 logcat 无 `FATAL EXCEPTION`。
  - 单测：新增 `AudioHandoverCodecTest` 13 例（MAC 校验/四条消息编解码/畸形与类型错误/原因文案/守护窗口与次数边界）；`JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test assembleDebug` 与 `:app:assembleRelease` 通过（app 199 例全过）；release 包（versionCode 15，同 RC 签名，sha256 `3dd25875…a48d`）`install -r -d` 覆盖安装两台验证，测后耳机还原回小米机、两端模块开关恢复为开。
- 已知边界（未点测项）：回连顶回分支未自然触发（本轮观察无回连，仅逻辑单测覆盖）；后台/锁屏通知按钮路径、30s 确认超时自动拒绝、断链回滚重连、对端「未配对耳机」拒绝均未真机点测；未检测通话状态（操作前请先结束蓝牙通话）；仅支持经典蓝牙 A2DP + HFP，不含 LE Audio；其它 ROM 未验证。

## 未发布（蓝牙耳机流转：新增「默认允许流转」开关，2026-12-27）

- 内置模块 `builtin_audio` 新增声明式开关「默认允许流转」（`audio_auto_accept`，默认关）：本机关闭时行为不变（对端请求仍弹前台弹窗 / 后台通知，由用户允许 / 拒绝）；打开后 `AudioHandover.presentIncoming` 跳过确认弹窗与通知，直接 `approveIncoming(auto = true)` 回 `ack(true)` 并进入等待对端释放（GO）阶段。只省掉「点允许」这一步——模块启用、总开关、已配对、正忙、蓝牙 / 权限 / 代理校验照旧，失败回执逻辑不变。
- `AudioHandoverCard` 在「默认允许流转」开启时显示提示行「已开启「默认允许流转」：对端发来的接管请求会直接允许，不弹确认；关闭后再恢复确认」；`ping` 自检输出增加「默认允许流转=开/关」；模块使用说明与 README 中英模块清单同步。
- 构建：`:app:testDebugUnitTest :core-proto:test assembleDebug assembleRelease` BUILD SUCCESSFUL（app 199 例 / core-proto 101 例）；release 包 1,858,779 B、sha256 `38eb68a662cffc7e153e7be86054fac556f3d427d20099770543a894d1f2b468`（versionCode 15，同 RC 签名），已 `install -r -d` 覆盖安装两台；两端 ping 自检可读到「默认允许流转=开」（用户可随时关闭）。自动接管（无弹窗）路径待用户真机自测。

## 未发布（蓝牙耳机流转：新增「把对端耳机拉到本机」pull 方向，2026-12-27）

- **操作卡**：本机未连的已配对音频设备行由提示文字改为按钮「把「X」拉到本机」，点击调用 `AudioHandover.startPull`；已连本机的耳机仍为「把「X」切到对端」。卡片说明同步为双向（本机连着的切到对端 / 对端连着的拉到本机）。
- **协议**：`Paths` 新增 `/audio/handover/pull`（`{"id","mac","name","ts"}`，接入方→持有方），`LinkHub` 静态路由表加 `routeAudioHandoverPull` → `AudioHandover.onPull`；`AudioReason` 新增 `not_connected`「对端当前没有连着该耳机」。
- **状态机**：`AudioHandover` 新增 `Phase.WAIT_PULL_ACK`；拉取发起方（接入方）`startPull / checkPullStart`（要求本机未连着该耳机，其余校验同「切到对端」）→ 发 pull、等 ack（20s）→ `onAckAsPuller`（拒绝 / 允许→WAIT_GO→等 GO 10s）→ 走既有 `onGo` connect / `targetConnected` 回执流程。持有方 `onPull` 校验耳机当前 A2DP 连在本机（否则回 `not_connected`）→ `presentPullIncoming`（弹窗 / 通知 / 「默认允许流转」自动允许）→ `confirmPull` 回 ack(true) 后 `beginRelease`（与「切到对端」共用释放、回连守护、GO、等 result 流程；`onAck` 拆为 `onAckAsReleaser / onAckAsPuller`、释放段抽出 `beginRelease`）。
- **确认界面**：`Incoming` 增 `pull` 标志——`MainActivity` 前台弹窗与后台通知按 pull 切换标题 / 文案（「对端请求拉取蓝牙耳机…允许后本机会断开该耳机，对端尝试连接」）；`respondInternal` 按 `role` 分流（SOURCE=pull 持有方 → `confirmPull`，TARGET=普通请求 → `approveIncoming`）；`onPolicyChanged` 补 pull 待确认分支回 `ack(false, aborted)`。
- 单测：`AudioHandoverCodecTest` 补充 `not_connected` 文案断言（13 个用例函数 / 14 处断言，app 测试总数 199）；`assembleDebug` / `assembleRelease` 通过；release 包 1,858,779 B、sha256 `7d00c1e1…e346f`（versionCode 15 同签名）已 `install -r -d` 覆盖安装两台；dex 已核对含 `/audio/handover/pull` 与「拉到本机」字符串。拉取真机点测由用户完成。


### 补充（2026-12-27）：耳机流转两个按钮视觉区分

- 用户反馈「拉取和切换按钮颜色一样、没辨识度」：`ui/AudioHandoverCard.kt` 把两个动作分开——
  - 「把「X」切到对端」= 主色按钮（青，primary/onPrimary）+ `Icons.AutoMirrored.Filled.ArrowForward`（→ 送出本机）；
  - 「把「X」拉到本机」= 第三色按钮（粉，tertiary/onTertiary，禁用态沿用 onSurface 12%/38%）+ `Icons.AutoMirrored.Filled.ArrowBack`（← 收进本机）。
- 构建 `:app:testDebugUnitTest :core-proto:test assembleDebug assembleRelease` 通过；release sha256 `2d271cb8…e4`（1,858,779 B，versionCode 15 同签名）已覆盖安装两台。


### 补充（2026-12-27 18:58）：拉到本机改为空心按钮

- 按用户要求「拉到本机换为空心按钮」：`ui/AudioHandoverCard.kt` 的「把「X」拉到本机」由第三色实心 `Button` 改为 `OutlinedButton`（空心描边，M3 默认配色：primary 文字 + outline 边框，← 图标保留）；「把「X」切到对端」仍为实心主色 `Button`（→ 图标），两个动作一个实心一个空心区分。
- 构建 `:app:testDebugUnitTest :core-proto:test assembleDebug assembleRelease` 通过；release sha256 `5c64c4bc…4a8d`（1,858,779 B，versionCode 15 同签名）已覆盖安装两台。


### 补充（2026-12-27 19:00）：拉到本机空心按钮边框高亮

- 按用户要求「虽然是空心，但是边框要高亮」：`ui/AudioHandoverCard.kt` 的 `OutlinedButton`「把「X」拉到本机」加 `BorderStroke(2.dp, tertiary)` 高亮边框并设 `contentColor = tertiary`（图钉/文字同色高亮）；禁用时边框回落 `onSurface` 12%，避免高亮色在不可点时误导。切到对端仍为实心主色 Button。
- 构建通过；release sha256 `3a67c35f…ec53`（1,858,779 B，versionCode 15 同签名）已覆盖安装两台。


## 未发布（蓝牙耳机流转：主页「音乐控制」卡片在「控制方向」上方显示耳机流转，2026-12-27）

- 按用户需求「若一端有蓝牙耳机连接，耳机切换 UI 显示在「音乐控制」里「控制方向」上面的位置」：
  - `ui/AudioHandoverCard.kt` 新增 `HomeAudioHandoverBlock`（+ 纯参数版 `HomeAudioHandoverContent` 与预览）：本机 A2DP 已连的耳机 → 实心主色按钮「把「X」切到对端」（→）；对端上报已连的耳机 → 空心高亮描边按钮「把「X」拉到本机」（←）；另显示 `AudioHandover.status` 状态行、未连接提示；两端都没连耳机时整块不出现不占位。显示门槛 = 模块启用 + 「允许耳机流转」开。
  - `MainActivity` 音乐控制卡片内在 `Text("控制方向")` 之前插入 `HomeAudioHandoverBlock()`。
- 新增两端耳机连接态同步 `/audio/state`（`{"items":"<mac>\u0001<name>\n...","reply":bool,"ts":...}`）：
  - `Paths.AUDIO_STATE` + `LinkHub` 路由 `routeAudioState` → `AudioHandover.onState`；
  - `AudioHandoverCodec` 新增 `State/encodeState/parseState`（非法 MAC 项跳过、去重、最多 8 项、名字清理换行/分隔符；缺 items 或非字符串返回 null，空列表合法）；
  - `AudioHandover` 新增 `peerEarphones: StateFlow<List<PeerEarphone>>`、`stateReceiver`（A2DP/HFP 终态广播触发重发）、`registerStateWatch/unregisterStateWatch`、`pushLocalAudioState`（指纹去重 + 代理未就绪时延后重试 `scheduleStatePush`）、`onLinkUp/onLinkStateChanged`（连上即同步、断链清空并撤监听）、`onPolicyChanged`（开关开→注册并同步；关→撤监听、清对端状态并通知对端清空）、`onState`（收到非 reply 帧时回一份 reply 帧，防两端互发循环）。
- 单测：`AudioHandoverCodecTest` 新增 state 3 例（往返/reply、空列表与畸形与非法项跳过、超上限与分隔符清理）→ app 202 例 / core-proto 101 例全过；`assembleDebug` / `assembleRelease` 通过；release 1,858,779 B、sha256 `b3b8ea22…ae84`（versionCode 15 同签名），已 `install -r -d` 覆盖安装两台。真机效果由用户测试。


## 未发布（全局优化：音乐控制卡片删除两个单向开关，改为方向一行摘要，2026-12-27）

- 按用户要求「主力机可控制备用机 / 备用机可控制主力机 两个开关与上方控制方向分段选择功能重复，删掉，并加一行字用箭头表示当前方向」：
  - `MainActivity.kt` 删除 `mediaPresetState == BOTH` 时展开两个 `SwitchRow` 的 `AnimatedVisibility` 块（连带 `mediaSwitchesToPreset` import）；上方「控制方向」分段选择（主力控备用 / 备用控主力 / 双向）仍保留，切换仍走 `pushMediaDirectionConfig` 同步对端。
  - 原位置新增一行方向摘要 `Text`（bodySmall / primary）：`当前方向：主力机 → 备用机`、`当前方向：备用机 → 主力机`、`当前方向：主力机 ↔ 备用机（双向控制）`、`当前方向：自定义（两端暂不互相控制）`（箭头指向被控方；CUSTOM 仅在存量对端下发两开关全关时出现）。
  - 行为未改：`mP2s / mS2p` 仍在分段选择 `onSelect` 与 1200ms 轮询中刷新，`mediaControlBlock`、`pushMediaDirectionConfig` 等逻辑未动。
- 构建：`:app:testDebugUnitTest`（app 202 例全过）+ `assembleDebug` + `assembleRelease` BUILD SUCCESSFUL；release 1,858,779 B、sha256 `0138b25e7e4aa77af868e178d29548d1584eab7e79a845fe75405ecc1cf1cf81`（versionCode 15 同签名），已 `install -r -d` 覆盖在线设备 2edfbb59（Redmi / ColorOS）；9e1d07a6（Xiaomi）当前离线待连接后补装。真机 UI 由用户自测。


### 补充（2026-12-27 23:16）：音乐控制卡片删除「本机可以控制对端播放」提示行

- 用户反馈：方向摘要行已能看出控制方向，正常允许控制时的「本机可以控制对端播放」多余，删除。
- `MainActivity.kt`：原无条件 `Text` 改为 `mediaStatusHint`（`mediaAllowed -> null`）+ `if (mediaStatusHint != null)` 条件渲染；仍保留「已关闭：两端都不能互相控制播放」「连接后可控制对端播放」「对端未开启音乐控制，本机暂时不能控制对端播放」「本机不能控制对端播放（当前控制方向不允许）」等异常/未连接提示。
- 构建 `:app:testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL；release 1,858,779 B、sha256 `e6322ca254980964e3c01c9984f6d4cddd1d3741a29ef97dfbc5b523aa010cdb`（versionCode 15 同签名），已 `install -r -d` 覆盖 2edfbb59。真机 UI 由用户自测。


### 补充（2026-12-27 23:24）：通知镜像卡片整理（删序号与单方向开关）

- 按用户要求（同音乐控制卡片整理）：「通知镜像」卡片 `SectionCard` 去掉 `subtitle = "① 总开关"`；「② 同步方向」改为「同步方向」；删除「③ 单方向开关」小节与「主力机 → 备用机 / 备用机 → 主力机」两个 `SwitchRow`（与上方分段选择功能重复）。
- 保留：「同步方向」三段选择（主力 / 备用 / 双向）与 `pushDirectionConfig` 同步、方向来源提示、当前方向状态行、震动 / 头像角标开关、消息同步应用白名单；角色切换时的两开关翻转逻辑（`switchesToPreset`）未动。
- 构建 `:app:testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL；release 1,858,779 B、sha256 `10bd29c12ed601449f51a0d4d5389e46345ec77cfa18f4ea160954867ceb2bd6`（versionCode 15 同签名），已 `install -r -d` 覆盖 2edfbb59。真机 UI 由用户自测。


### 补充（2026-12-27 23:28）：「连接」卡设备列表过滤蓝牙音频类（耳机 / 音响）

- 按用户要求：主页「连接」卡片的已配对设备列表不再显示耳机 / 音响等音频设备。
- `MainActivity.kt`：`bondedDevices()` 对 `adapter.bondedDevices` 加 `filterNot { isBtAudioClass(it) }`（新增 `isBtAudioClass`：`BluetoothClass.majorDeviceClass == 0x400`，与 `AudioBridge.bondedAudioDevices` 同判据；读不到 class 按非音频处理）；空列表提示与「连接」日志文案同步改为「暂无可用作对端的已配对设备（耳机 / 音响不在列表中），请先在系统蓝牙里配对另一台手机」。
- 未改：`AudioBridge.bondedAudioDevices`（耳机流转列表）、`OnboardingScreen.bondedDevices`（引导页配对列表仍为全量，待用户确认是否同步过滤）。
- 构建 `:app:testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL；release 1,858,779 B、sha256 `b68ca7d2ae525515047d3c6000cad146d371da055c8ecdd70a7f0f52b3b7ae1c`（versionCode 15 同签名），已 `install -r -d` 覆盖 2edfbb59。真机 UI 由用户自测。


### 补充（2026-12-27 23:40）：通知监听掉线告警移出「通知镜像」卡片，固定置顶

- 按用户要求「监听掉线警告不要在通知镜像里了，直接强制置顶」：
  - `MainActivity.kt`：把「通知监听未生效，消息无法镜像」整块告警（errorContainer Surface + 重新绑定 / 打开通知权限开关 / 去放行自启动 / 后台运行按钮）从 `mirrorHomeCard` 里删除，改为独立 `item(key = "home-notif-alert")`，位于 `home-header` 之后、权限卡与所有 `homeOrder` 可排序卡片之前，不参与「主页编辑」排序；出现条件与内容不变（`notifAccess && (!listenerAlive || freshness DEAD / NO_INSTANCE)`），消失时不留空位。
- 构建 `:app:testDebugUnitTest assembleDebug assembleRelease` BUILD SUCCESSFUL；release 1,858,779 B、sha256 `3c71ada37168a641f8115272cca9e302f084129296cebd0bc5816fb8a57cc158`（versionCode 15 同签名），已 `install -r -d` 覆盖 2edfbb59。真机 UI 由用户自测。


## v1.2-beta2（versionCode 16，2026-12-28）

在 v1.2-beta1 基础上新增「蓝牙耳机流转」内置模块与主页冗余优化。协议仍为 V3 帧 + hello v5，签名不变，可直接覆盖 v1.2-beta1 / v1.1-RC4 升级，配置与绑定保留。

### 相对 v1.2-beta1 的变化

- **蓝牙耳机流转**（新内置模块 `builtin_audio`，开关「允许耳机流转」默认关）：
  - **手动一键流转**：本机连着耳机的「切到对端」→ 对端弹确认（前台弹窗 / 后台通知）→ 本机断开 A2DP+HFP → 对端反射 `BluetoothA2dp.connect` 接管；走 `/audio/handover/req | ack | go | result` 四帧 + MAC 校验，失败 / 超时 / 断链自动回滚；对端拒绝、对端开关关闭、本机未连耳机、未配对均有明确回执。
  - **默认允许流转**（模块设置 `audio_auto_accept`，默认关）：打开后对端发来的接管请求直接允许，不弹确认。
  - **拉取方向**（`/audio/handover/pull`）：本机未连的已配对耳机可点「把「X」拉到本机」，由持有方断开后本机接管；持有方当前没连着耳机时回 `not_connected`。
  - **主页音乐控制卡片入口**：「控制方向」上方显示耳机流转块——本机已连→实心主色「切到对端」（→）；对端已连→空心高亮描边「拉到本机」（←）；两端都没连不显示；新增 `/audio/state` 两端同步已连耳机列表（空列表 / 断链 / 关开关自动清空）。
  - 仅需既有 `BLUETOOTH_CONNECT` 权限，反射调用在 HyperOS 4.0 / ColorOS 17 / Android 17 实测放行，无需 Shizuku；两端均需本版。
- **主页冗余与 UI 优化**：
  - 音乐控制卡片：删除与「控制方向」分段选择重复的「主力机可控制备用机 / 备用机可控制主力机」两个单向开关，原位改为一行方向摘要（`当前方向：主力机 → 备用机` / `当前方向：备用机 → 主力机` / `当前方向：主力机 ↔ 备用机（双向控制）` / `当前方向：自定义（两端暂不互相控制）`）；正常允许控制时不再显示「本机可以控制对端播放」（异常提示保留）。
  - 通知镜像卡片：删除副标题「① 总开关」、「同步方向」前的「②」、「③ 单方向开关」及「主力机 → 备用机 / 备用机 → 主力机」两个开关（与同步方向分段重复）。
  - 连接卡片：已配对设备列表过滤蓝牙音频类设备（`BluetoothClass` 大类 `AUDIO_VIDEO`，耳机 / 音响不再出现），空列表提示同步调整。
  - 通知监听掉线告警（「通知监听未生效，消息无法镜像」）从「通知镜像」卡片移出，固定置顶在主页状态行下方、所有可排序卡片之前（不参与「主页编辑」排序）。
- `README.md` 当前版本同步为 `1.2-beta2`（versionCode 16）。

### 版本

- `versionCode 15 → 16`，`versionName "1.2-beta1" → "1.2-beta2"`。
- 协议仍为 V3 帧 + hello v5；新增业务路径 `/audio/handover/req | ack | go | result | pull`、`/audio/state`（耳机流转需两端均为本版）。
- 签名证书不变（release，SHA-256 `c5c18b1e…dcac`），可直接覆盖 v1.2-beta1 / v1.1-RC4；无新增第三方依赖、无新增权限。

### 验证

- `JAVA_HOME=A:/AndroidStudio/jbr ./gradlew :app:testDebugUnitTest :core-proto:test :app:assembleRelease`：BUILD SUCCESSFUL（core-proto 101 例、app 202 例全过）。
- 双机真机（9e1d07a6 Xiaomi 17 Max / HyperOS 4.0 ↔ 2edfbb59 Redmi Note 12 Turbo / ColorOS 17）：耳机流转（MOONDROP PILL）手动一键流转正向 / 反向、对端拒绝、对端开关关闭回执已验证；其后新增的「默认允许流转」「拉到本机」pull 方向、主页入口与主页冗余优化由用户自测。
- 未点测：回连顶回分支、后台 / 锁屏通知按钮、30s 确认超时、断链回滚、未配对拒绝；通话中检测未实现（确认弹窗文案提示）。
- 包体：`DualLink_1.2-beta2.apk` 1,858,779 字节，sha256 `647fb1bb024a06bfdfb9630d53db86f0d0b160b94e1a3e6ed970afd5a8901fd6`，versionCode 16 / versionName 1.2-beta2，签名证书 `c5c18b1e…dcac`。
