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
