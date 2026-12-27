package com.duallink.app.prefs

import android.content.Context
import com.duallink.app.model.MediaPreset
import com.duallink.app.model.MirrorPreset
import com.duallink.app.model.Role
import com.duallink.app.model.toMediaSwitches
import com.duallink.app.model.toSwitches

/**
 * 本地配置（方案 §5.6.5 LocalConfig 的子集）。
 * M0 阶段用 SharedPreferences，正式版换 DataStore。
 */
object Prefs {

    private const val NAME = "duallink_prefs"
    private const val K_ROLE = "role"
    private const val K_MIRROR = "mirror_enabled"
    private const val K_PRESET = "mirror_preset"
    private const val K_P2S = "p2s"
    private const val K_S2P = "s2p"
    private const val K_OVERRIDDEN = "direction_overridden"

    // 方向配置的来源（K-03 / K-04，v1.1-beta8）：区分「本机手动设置」与「对端同步下发」。
    // 只用于界面提示与排查，不参与任何业务判断——判据始终是实际的开关值。
    private const val K_DIRECTION_SOURCE = "direction_source"
    private const val K_PEER_MAC = "peer_mac"
    private const val K_PEER_ID = "peer_device_id"
    private const val K_AUTO_CONNECT = "auto_connect"

    // 已信任对端 deviceId 集合（K-01 应用层准入，§8 第7项）。
    // 首次握手按 TOFU 写入；之后只有集合内的 deviceId 才允许完成握手。
    private const val K_TRUSTED_PEERS = "trusted_peer_ids"
    private const val K_PEER_NAMES = "peer_names"

    // 对端身份公钥绑定（协议 V3 / C 档，K-01 / K-02）：deviceId -> 身份公钥 SPKI 的 Base64。
    // 首次握手按 TOFU 记下，之后同一 deviceId 必须出示同一把身份公钥并通过验签；
    // 与信任列表一样属于 sharedpref 域（已在 R3 备份排除范围内），随「解除绑定」一起清空。
    private const val K_PEER_IDENTITY_KEYS = "peer_identity_keys"

    // 通知震动开关（M0 #7 之后新增）：本机收到镜像通知时要不要震动。
    // 单端意愿，不同步对端；默认开，保持和原来行为一致。
    private const val K_NOTIF_HAPTIC = "notif_haptic"

    // 聊天头像角标总开关（2026-12-17）：镜像通知大图标右下角的会话头像角标。
    // 单端意愿，不同步对端；默认开（保持现有行为）。
    // 关掉后本机发通知不再提取/传输会话头像，收镜像通知也不再画头像角标（来源 App 图标保留）。
    private const val K_NOTIF_AVATAR_BADGE = "notif_avatar_badge"

    // 桌面图标底色（2026-12-22）：false=深色底（默认），true=白色底。
    // 单端外观偏好，不同步对端；实际切换由 launcher/LauncherIcon 启停两个 activity-alias 完成。
    private const val K_LAUNCHER_ICON_LIGHT = "launcher_icon_light"

    // 首启「开始界面」是否已走过（用户点过「进入 DualLink」或「稍后设置」）。
    // 只决定要不要再自动进引导页，不代表权限一定已授予——权限状态每次进页面实时查。
    private const val K_START_PERM_DONE = "start_permission_done"

    // 消息同步白名单（v1.1-beta5）：只把用户勾选的应用通知镜像给对端。
    // 默认关闭 —— 升级上来的用户行为不变（仍是全量镜像）。
    // 单端意愿，不同步对端（发不发由本机决定，对端只在收帧时按镜像开关处理）。
    private const val K_NOTIF_WHITELIST_ENABLED = "notif_whitelist_enabled"
    private const val K_NOTIF_WHITELIST = "notif_whitelist"

    // 音乐控制（§5.8）——刻意用独立的一组键，不复用通知那套
    private const val K_MEDIA_ENABLED = "media_enabled"
    private const val K_MEDIA_PRESET = "media_preset"
    private const val K_MEDIA_P2S = "media_p2s"
    private const val K_MEDIA_S2P = "media_s2p"
    private const val K_MEDIA_OVERRIDDEN = "media_direction_overridden"

    // 音乐控制方向的来源（K-04）：同 K_DIRECTION_SOURCE，只用于界面提示。
    private const val K_MEDIA_DIRECTION_SOURCE = "media_direction_source"

    // 唤醒对端音乐软件（2026-12-27）：本机允许被对端唤醒的音乐软件列表（pkg + 展示名）。
    // 每台手机各自设置自己的列表，只把列表单向同步给对端用于显示按钮；对端不能改本机列表。
    // 存成一个字符串：条目之间 `\n`、包名与展示名之间 `\u0001`（顺序即按钮顺序）。
    private const val K_MEDIA_WAKE_APPS = "media_wake_apps"

    // 首次添加唤醒软件时是否已确认过「允许 DualLink 打开软件」（2026-12-27）：只弹一次，之后不再打扰。
    private const val K_MEDIA_WAKE_CONSENT_OK = "media_wake_consent_ok"

    /** 方向配置来自本机手动设置。 */
    const val DIRECTION_SOURCE_LOCAL = "local"

    /** 方向配置由对端同步下发（K-03：界面需显式标注，不能让用户误以为是自己设的）。 */
    const val DIRECTION_SOURCE_PEER = "peer"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var Context.role: Role
        get() = runCatching {
            Role.valueOf(sp(this).getString(K_ROLE, Role.PRIMARY.name)!!)
        }.getOrDefault(Role.PRIMARY)
        set(v) = sp(this).edit().putString(K_ROLE, v.name).apply()

    var Context.mirrorEnabled: Boolean
        get() = sp(this).getBoolean(K_MIRROR, true)
        set(v) = sp(this).edit().putBoolean(K_MIRROR, v).apply()

    var Context.mirrorPreset: MirrorPreset
        get() = runCatching {
            MirrorPreset.valueOf(
                sp(this).getString(K_PRESET, MirrorPreset.PRIMARY_TO_SECONDARY.name)!!
            )
        }.getOrDefault(MirrorPreset.PRIMARY_TO_SECONDARY)
        set(v) {
            val (p2s, s2p) = v.toSwitches()
            sp(this).edit()
                .putString(K_PRESET, v.name)
                .putBoolean(K_P2S, p2s)
                .putBoolean(K_S2P, s2p)
                .apply()
        }

    var Context.primaryToSecondary: Boolean
        get() = sp(this).getBoolean(K_P2S, true)
        set(v) = sp(this).edit().putBoolean(K_P2S, v).apply()

    var Context.secondaryToPrimary: Boolean
        get() = sp(this).getBoolean(K_S2P, false)
        set(v) = sp(this).edit().putBoolean(K_S2P, v).apply()

    /** 用户手动改过方向 → 角色变化不再覆盖（方案 §5.6.4 优先级规则）。 */
    var Context.directionOverridden: Boolean
        get() = sp(this).getBoolean(K_OVERRIDDEN, false)
        set(v) = sp(this).edit().putBoolean(K_OVERRIDDEN, v).apply()

    /**
     * 通知镜像方向的来源（K-03）。
     *
     * 只记录「最近一次是谁写的方向」，供界面提示；不参与任何判据。
     * 目的：对端同步下来的方向必须在界面上标出来，否则用户会以为自己设过。
     */
    var Context.directionSource: String
        get() = sp(this).getString(K_DIRECTION_SOURCE, DIRECTION_SOURCE_LOCAL) ?: DIRECTION_SOURCE_LOCAL
        set(v) = sp(this).edit().putString(K_DIRECTION_SOURCE, v).apply()

    /** 通知监听器授权状态（只能跳系统设置，申请不到）。 */
    fun isNotificationAccessGranted(ctx: Context): Boolean {
        val flat = android.provider.Settings.Secure.getString(
            ctx.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(ctx.packageName)
    }

    // ---- 音乐播放控制（§5.8）----
    //
    // 默认关闭：控制别人的音乐比同步通知「侵入性」强得多，误触一下就把对方正在放的歌暂停了。
    // 让用户主动打开，比默认开着然后被抱怨要好。

    var Context.mediaEnabled: Boolean
        get() = sp(this).getBoolean(K_MEDIA_ENABLED, false)
        set(v) = sp(this).edit().putBoolean(K_MEDIA_ENABLED, v).apply()

    var Context.mediaPreset: MediaPreset
        get() = runCatching {
            MediaPreset.valueOf(
                sp(this).getString(K_MEDIA_PRESET, MediaPreset.SECONDARY_CONTROLS_PRIMARY.name)!!
            )
        }.getOrDefault(MediaPreset.SECONDARY_CONTROLS_PRIMARY)
        set(v) {
            val ed = sp(this).edit().putString(K_MEDIA_PRESET, v.name)
            // CUSTOM 没有固定方向组合，toMediaSwitches() 的兜底值（false,true）不能拿去覆盖
            // 用户刚手动改好的两个方向开关；只有预设型（主力控备用 / 备用控主力 / 双向）才派生。
            if (v != MediaPreset.CUSTOM) {
                val (p2s, s2p) = v.toMediaSwitches()
                ed.putBoolean(K_MEDIA_P2S, p2s).putBoolean(K_MEDIA_S2P, s2p)
            }
            ed.apply()
        }

    /** 主力机是否被允许控制备用机的播放。 */
    var Context.primaryControlsSecondary: Boolean
        get() = sp(this).getBoolean(K_MEDIA_P2S, false)
        set(v) = sp(this).edit().putBoolean(K_MEDIA_P2S, v).apply()

    /** 备用机是否被允许控制主力机的播放。 */
    var Context.secondaryControlsPrimary: Boolean
        get() = sp(this).getBoolean(K_MEDIA_S2P, true)
        set(v) = sp(this).edit().putBoolean(K_MEDIA_S2P, v).apply()

    var Context.mediaDirectionOverridden: Boolean
        get() = sp(this).getBoolean(K_MEDIA_OVERRIDDEN, false)
        set(v) = sp(this).edit().putBoolean(K_MEDIA_OVERRIDDEN, v).apply()

    /** 音乐控制方向的来源（K-04）：同 [directionSource]，只供界面提示。 */
    var Context.mediaDirectionSource: String
        get() = sp(this).getString(K_MEDIA_DIRECTION_SOURCE, DIRECTION_SOURCE_LOCAL)
            ?: DIRECTION_SOURCE_LOCAL
        set(v) = sp(this).edit().putString(K_MEDIA_DIRECTION_SOURCE, v).apply()

    // ---- 唤醒对端音乐软件（2026-12-27）----

    /**
     * 本机允许被对端唤醒的音乐软件列表（pkg + 展示名，顺序即按钮顺序）；空列表 = 未设置。
     *
     * 本机设置、本机所有：只经 `/media/wake` 单向同步给对端画按钮，对端发来的列表不会写到这里。
     */
    var Context.mediaWakeApps: List<com.duallink.proto.MediaWakeApp>
        get() {
            val raw = sp(this).getString(K_MEDIA_WAKE_APPS, "") ?: ""
            if (raw.isEmpty()) return emptyList()
            return raw.split('\n').mapNotNull { line ->
                val i = line.indexOf('\u0001')
                if (i <= 0) return@mapNotNull null
                val pkg = line.substring(0, i).trim()
                // 展示名允许为空（解析不到应用名时只显示包名），包名为空才丢
                if (pkg.isEmpty()) null
                else com.duallink.proto.MediaWakeApp(pkg, line.substring(i + 1).trim())
            }
        }
        set(v) = sp(this).edit().putString(
            K_MEDIA_WAKE_APPS,
            v.joinToString("\n") { "${it.pkg}\u0001${it.app}" }
        ).apply()

    /**
     * 是否已在第一次添加唤醒软件时确认过「允许 DualLink 打开软件」（2026-12-27）。
     *
     * 为 false 时，用户首次勾选某个应用要先弹出确认，同意后才写入 [mediaWakeApps]；
     * 取消勾选不需要确认（收回授权随时可以）。本机偏好，不同步给对端。
     */
    var Context.mediaWakeConsentOk: Boolean
        get() = sp(this).getBoolean(K_MEDIA_WAKE_CONSENT_OK, false)
        set(v) = sp(this).edit().putBoolean(K_MEDIA_WAKE_CONSENT_OK, v).apply()

    // ---- 自动重连（开机自启 / 服务重启后自动恢复链路）----

    /** 上次连接的对端 MAC。空串表示还没有过。 */
    var Context.lastPeerMac: String
        get() = sp(this).getString(K_PEER_MAC, "") ?: ""
        set(v) = sp(this).edit().putString(K_PEER_MAC, v).apply()

    /** 对端 deviceId（握手得到，持久化后用于传输角色协商）。 */
    var Context.lastPeerId: String
        get() = sp(this).getString(K_PEER_ID, "") ?: ""
        set(v) = sp(this).edit().putString(K_PEER_ID, v).apply()

    /** 已信任对端 deviceId 集合。 */
    var Context.trustedPeerIds: Set<String>
        get() = sp(this).getStringSet(K_TRUSTED_PEERS, emptySet())?.toSet() ?: emptySet()
        set(v) = sp(this).edit().putStringSet(K_TRUSTED_PEERS, v).apply()

    /**
     * 对端 deviceId → 已绑定的身份公钥（SPKI Base64，协议 V3 TOFU）。
     *
     * 用 StringSet 存 "deviceId\u0001base64"（deviceId 是十六进制串、Base64 不含控制符，分隔无歧义）。
     * 找不到条目 / 解码失败 / 格式非法都按「未绑定 / 不匹配」处理，由调用方拒连。
     */
    var Context.peerIdentityKeys: Map<String, String>
        get() = sp(this).getStringSet(K_PEER_IDENTITY_KEYS, emptySet())
            ?.mapNotNull { e ->
                val i = e.indexOf('\u0001')
                if (i <= 0 || i >= e.length - 1) null else e.substring(0, i) to e.substring(i + 1)
            }
            ?.toMap() ?: emptyMap()
        set(v) = sp(this).edit()
            .putStringSet(K_PEER_IDENTITY_KEYS, v.map { "${it.key}\u0001${it.value}" }.toSet())
            .apply()

    /** 记下对端身份公钥绑定（TOFU）。空 deviceId / 空公钥一律不落库，避免写入不可用条目。 */
    fun Context.rememberPeerIdentityKey(id: String, publicKeyBase64: String) {
        val pid = id.trim()
        val key = publicKeyBase64.trim()
        if (pid.isEmpty() || key.isEmpty()) return
        val cur = peerIdentityKeys
        if (cur[pid] == key) return
        peerIdentityKeys = cur + (pid to key)
    }

    /**
     * 对端 deviceId → 对端设备名（蓝牙名，如「泠的Xiaomi 17 Max」）。
     *
     * 蓝牙名只在连接期拿得到（BluetoothDevice.name），断链后本机不一定还持有这台设备的
     * 对象，所以握手时抄一份存下来，「对端绑定」卡片才能回答「绑的是哪台手机」。
     * 用 StringSet 存 "deviceId\u0001name"：设备名可能带 `|`、`,` 等符号，分隔符只能用
     * 用户输入里不会出现的控制符。
     */
    var Context.peerNames: Map<String, String>
        get() = sp(this).getStringSet(K_PEER_NAMES, emptySet())
            ?.mapNotNull { e ->
                val i = e.indexOf('\u0001')
                if (i <= 0) null else e.substring(0, i) to e.substring(i + 1)
            }
            ?.toMap() ?: emptyMap()
        set(v) = sp(this).edit()
            .putStringSet(K_PEER_NAMES, v.map { "${it.key}\u0001${it.value}" }.toSet())
            .apply()

    /** 记下对端设备名。空 id / 空名字一律不落库，避免把「未知」写成一堆空条目。 */
    fun Context.rememberPeerName(id: String, name: String) {
        val pid = id.trim()
        val nm = name.trim()
        if (pid.isEmpty() || nm.isEmpty()) return
        val cur = peerNames
        if (cur[pid] == nm) return
        peerNames = cur + (pid to nm)
    }

    /**
     * 重置对端绑定（换对端设备、对端恢复出厂 / 换机后用）。
     *
     * 必须连 `peer_device_id` 与 `peer_mac` 一起清：只清信任列表的话，
     * 准入判定的 TOFU 分支会因为「历史 lastPeerId 存在且不是这台」继续拒绝新设备，
     * 反而把用户锁死。
     *
     * 协议 V3 起还要清 `peer_identity_keys`：对端身份公钥（TOFU 绑定）与信任列表同生命周期，
     * 只清其一会出现「deviceId 已信任、旧公钥却还在」的半残状态。
     */
    fun Context.resetPeerBinding() {
        sp(this).edit()
            .remove(K_TRUSTED_PEERS)
            .remove(K_PEER_IDENTITY_KEYS)
            .remove(K_PEER_NAMES)
            .remove(K_PEER_ID)
            .remove(K_PEER_MAC)
            .apply()
    }

    var Context.autoConnect: Boolean
        get() = sp(this).getBoolean(K_AUTO_CONNECT, true)
        set(v) = sp(this).edit().putBoolean(K_AUTO_CONNECT, v).apply()

    /** 收到镜像通知时本机是否震动。默认开，只影响本机，不同步对端。 */
    var Context.notifHaptic: Boolean
        get() = sp(this).getBoolean(K_NOTIF_HAPTIC, true)
        set(v) = sp(this).edit().putBoolean(K_NOTIF_HAPTIC, v).apply()

    /**
     * 聊天头像角标总开关。默认开，只影响本机，不同步对端。
     * 关闭后：本机发送通知时不提取/不携带会话头像；接收镜像通知时不画头像角标（来源 App 图标照常显示）。
     */
    var Context.notifAvatarBadge: Boolean
        get() = sp(this).getBoolean(K_NOTIF_AVATAR_BADGE, true)
        set(v) = sp(this).edit().putBoolean(K_NOTIF_AVATAR_BADGE, v).apply()

    // ---- 首启「开始界面」----

    /**
     * 开始界面是否已走过。默认 false（首次安装直接进引导）。
     * 用户点「稍后设置」也会置 true，主页仍提供「打开权限引导」重新进入。
     */
    var Context.startPermissionDone: Boolean
        get() = sp(this).getBoolean(K_START_PERM_DONE, false)
        set(v) = sp(this).edit().putBoolean(K_START_PERM_DONE, v).apply()

    /** 桌面图标是否使用白色底（false=深色底默认；只影响本机桌面入口图标）。 */
    var Context.launcherIconLight: Boolean
        get() = sp(this).getBoolean(K_LAUNCHER_ICON_LIGHT, false)
        set(v) = sp(this).edit().putBoolean(K_LAUNCHER_ICON_LIGHT, v).apply()

    // 后台隐藏（2026-12-26）：在系统「最近任务」里隐藏 DualLink 卡片。
    // 只影响本机任务列表展示，进程、前台服务、通知与链路都不受影响；默认关。
    private const val K_HIDE_FROM_RECENTS = "hide_from_recents"

    var Context.hideFromRecents: Boolean
        get() = sp(this).getBoolean(K_HIDE_FROM_RECENTS, false)
        set(v) = sp(this).edit().putBoolean(K_HIDE_FROM_RECENTS, v).apply()

    // ---- 消息同步白名单（v1.1-beta5）----

    /**
     * 是否「仅同步所选应用」。
     *
     * 默认 **false**：老用户升级上来行为完全不变（全量镜像）。这是刻意的——
     * 一条通知该不该发是用户隐私相关决定，不能让升级动作替用户做。
     */
    var Context.notifWhitelistEnabled: Boolean
        get() = sp(this).getBoolean(K_NOTIF_WHITELIST_ENABLED, false)
        set(v) = sp(this).edit().putBoolean(K_NOTIF_WHITELIST_ENABLED, v).apply()

    /**
     * 白名单包名集合，默认空。
     *
     * 必须**复制一份**再交给调用方：SharedPreferences 返回的 Set 不允许修改，
     * 而且直接持有会和内部缓存共享引用，后续 mutate 会绕开 commit 语义。
     */
    var Context.notifWhitelist: Set<String>
        get() = (sp(this).getStringSet(K_NOTIF_WHITELIST, null) ?: emptySet()).toSet()
        set(v) = sp(this).edit().putStringSet(K_NOTIF_WHITELIST, v.toSet()).apply()

    // 主页卡片顺序（「设置 → 主页编辑」）：卡片 id 的逗号分隔串。
    // 只存本机偏好，不同步对端。空串 / 脏值由 HomeLayout.normalize 兜底成默认顺序。
    private const val K_HOME_CARD_ORDER = "home_card_order"

    /** 主页卡片顺序原始串；读写都只经 HomeLayout，别处不要直接解析。 */
    var Context.homeCardOrder: String
        get() = sp(this).getString(K_HOME_CARD_ORDER, "") ?: ""
        set(v) = sp(this).edit().putString(K_HOME_CARD_ORDER, v).apply()

    // ---------------------------------------------------------------- 模块注册表
    //
    // 模块化方案 §3「模块注册表」/ §4 P-0：注册表只把「用户侧状态」落盘，模块清单本身
    // （id / 版本 / 来源 / 声明）每次启动从 ModuleRegistry 现场重建——盘上不存清单，
    // 就不会出现「模块已删、Prefs 里还留着一条脏记录」把启动带偏的情况。
    // 启用状态存「停用集合」而不是「启用集合」：新模块默认就是开的，用户不动就无需写盘。
    private const val K_MODULE_DISABLED = "module_disabled"
    private const val K_MODULE_GRANTS = "module_grants"
    private const val K_MODULE_DEFAULTS_V1 = "module_defaults_v1"

    /** 授权键内部用的分隔符（模块 id 分隔能力名），用不可见控制字符避免和 id 撞。 */
    private const val MODULE_GRANT_SEP = "\u0001"

    var Context.disabledModuleIds: Set<String>
        get() = (sp(this).getStringSet(K_MODULE_DISABLED, null) ?: emptySet()).toSet()
        set(v) = sp(this).edit().putStringSet(K_MODULE_DISABLED, v.toSet()).apply()

    /** 模块是否启用。空 id 一律当作停用，避免脏帧绕过注册表。 */
    fun Context.isModuleEnabled(moduleId: String): Boolean {
        val id = moduleId.trim()
        return id.isNotEmpty() && id !in disabledModuleIds
    }

    fun Context.setModuleEnabled(moduleId: String, enabled: Boolean) {
        val id = moduleId.trim()
        if (id.isEmpty()) return
        val cur = disabledModuleIds
        val next = if (enabled) cur - id else cur + id
        if (next != cur) disabledModuleIds = next
    }

    /**
     * 一次性应用「全新安装默认停用」模块清单（2026-12-24，防丢报警）。
     *
     * 为什么需要迁移：启用状态以「停用集合」存盘（缺省=启用），无法区分「用户显式开启」与
     * 「从未动过」。直接改缺省会把老用户手动开着的模块悄悄关掉，所以：
     * - 本机已有旧配置（旧版升级）→ 不改动任何模块开关，只写迁移标记，保留用户现状；
     * - 迁移前 prefs 完全为空（全新安装）→ 把 freshInstallDisabled 写入停用集合。
     */
    fun Context.applyModuleDefaultsOnce(freshInstallDisabled: Set<String>) {
        val p = sp(this)
        if (p.getBoolean(K_MODULE_DEFAULTS_V1, false)) return
        val existing = p.getStringSet(K_MODULE_DISABLED, null)?.toSet() ?: emptySet()
        val next = resolveInitialDisabledModules(
            existingDisabled = existing,
            hadExistingPrefs = p.all.isNotEmpty(),
            freshInstallDisabled = freshInstallDisabled,
        )
        p.edit()
            .putStringSet(K_MODULE_DISABLED, next)
            .putBoolean(K_MODULE_DEFAULTS_V1, true)
            .apply()
    }

    /** 纯函数便于单测：旧安装保留原停用集合，全新安装叠加默认停用清单。 */
    internal fun resolveInitialDisabledModules(
        existingDisabled: Set<String>,
        hadExistingPrefs: Boolean,
        freshInstallDisabled: Set<String>,
    ): Set<String> =
        if (hadExistingPrefs) existingDisabled.toSet() else existingDisabled + freshInstallDisabled

    /**
     * 模块已获授权的能力集合，键形如 `moduleId\u0001capability`。
     *
     * 能力授权是按「模块 + 能力」一对一记的，不按模块整体记——
     * 否则某个模块一旦被放行通知镜像，顺手把音乐控制也拿到了。
     */
    var Context.moduleGrants: Set<String>
        get() = (sp(this).getStringSet(K_MODULE_GRANTS, null) ?: emptySet()).toSet()
        set(v) = sp(this).edit().putStringSet(K_MODULE_GRANTS, v.toSet()).apply()

    fun Context.moduleCapabilities(moduleId: String): Set<String> {
        val id = moduleId.trim()
        if (id.isEmpty()) return emptySet()
        val prefix = id + MODULE_GRANT_SEP
        return moduleGrants.filter { it.startsWith(prefix) }.map { it.substring(prefix.length) }.toSet()
    }

    fun Context.grantModuleCapability(moduleId: String, capability: String, granted: Boolean) {
        val id = moduleId.trim()
        val cap = capability.trim()
        if (id.isEmpty() || cap.isEmpty()) return
        val key = id + MODULE_GRANT_SEP + cap
        val cur = moduleGrants
        val next = if (granted) cur + key else cur - key
        if (next != cur) moduleGrants = next
    }
    // ------------------------------------------------------------ 模块设置 KV（P-1）
    //
    // 模块设置按「模块 + 键」一对一落盘，键名形如 `module_setting/<模块 id>/<设置键>`。
    // 没有把整份设置塞成一个 JSON 字符串：模块卸载时要能按前缀一次清干净，
    // 而单个键写坏也不会连带把同模块其它设置一起带走。
    private const val K_MODULE_SETTING_PREFIX = "module_setting/"

    /** 拼接完整键并做合法性检查：id / 键里都不许出现分隔符，否则前缀清理会跨模块误删。 */
    private fun Context.moduleSettingKey(moduleId: String, key: String): String? {
        val id = moduleId.trim()
        val k = key.trim()
        if (id.isEmpty() || k.isEmpty()) return null
        if (id.contains('/') || k.contains('/')) return null
        return K_MODULE_SETTING_PREFIX + id + "/" + k
    }

    /** 读一个模块设置值；没写过返回 null，由调用方按模块声明的默认值兜底。 */
    fun Context.moduleSettingValue(moduleId: String, key: String): String? {
        val full = moduleSettingKey(moduleId, key) ?: return null
        return sp(this).getString(full, null)
    }

    /** 写一个模块设置值；value 传 null 表示删掉该项，让它回到声明里的默认值。 */
    fun Context.setModuleSettingValue(moduleId: String, key: String, value: String?) {
        val full = moduleSettingKey(moduleId, key) ?: return
        val editor = sp(this).edit()
        if (value == null) editor.remove(full) else editor.putString(full, value)
        editor.apply()
    }

    /** 某模块当前写过的全部设置（返回的键已去掉前缀）。 */
    fun Context.moduleSettingValues(moduleId: String): Map<String, String> {
        val id = moduleId.trim()
        if (id.isEmpty()) return emptyMap()
        val prefix = K_MODULE_SETTING_PREFIX + id + "/"
        return sp(this).all.entries
            .mapNotNull { (fullKey, value) ->
                if (value is String && fullKey.startsWith(prefix)) {
                    fullKey.substring(prefix.length) to value
                } else {
                    null
                }
            }
            .toMap()
    }

    /** 清空某模块的全部设置（模块卸载时用；P-1 界面不调用）。 */
    fun Context.clearModuleSettings(moduleId: String) {
        val id = moduleId.trim()
        if (id.isEmpty()) return
        val prefix = K_MODULE_SETTING_PREFIX + id + "/"
        val editor = sp(this).edit()
        sp(this).all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }
}
