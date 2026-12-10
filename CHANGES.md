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

