package com.duallink.proto

/**
 * 帧路径常量（方案 §5.2）。
 *
 * 采用「长度前缀 + 路径路由」而非「类型枚举 + 固定字段」：
 * 新增功能只加新 path，帧头永远不变。
 */
object Paths {
    const val HELLO = "/hello"
    /**
     * 加密的完整握手声明（hello v5，第二阶段）。
     *
     * 明文 `/hello` 只带最小信封（v / nonce / eph）；双方用临时 ECDH 派生信封密钥后，
     * 把完整 `HelloClaims`（deviceId / 身份公钥 / 角色 / 开关方向 / caps / ts + 签名）
     * 放进本路径，用信封密钥 AES-256-GCM + HMAC 加密传输。验签通过后派生最终会话密钥。
     */
    const val HELLO_AUTH = "/hello/auth"
    /**
     * 握手密钥确认（2026-12-23，hello v4）。
     *
     * 双方派生会话密钥后各发一帧 AEAD 认证 + HMAC 的 `/hs/confirm`（body = 对端 hello 里的会话 nonce，即接收方自己的 nonce）；
     * 只有收到并校验对端这一帧，传输层才进入 CONNECTED 并通知应用层落定对端状态。
     * 用于挡住「重放旧 /hello 制造假连接 / 顶掉会话」：攻击者没有对端临时私钥，
     * 算不出本会话密钥，伪造不出这帧。
     */
    const val HS_CONFIRM = "/hs/confirm"
    const val ROLE = "/role"
    const val PING = "/ping"
    const val PONG = "/pong"

    const val NOTIF_POST = "/notif/post"
    const val NOTIF_REMOVE = "/notif/remove"
    const val NOTIF_DIR = "/notif/dir"

    // 对账补发（阶段三 #8 / L-02 / V-01）
    // 断链窗口期的通知既发不出去、也消不掉，只能靠握手后「比对两端分别认为对方显示了什么」补。
    // req 由刚建链的一方发起（带本端认为对端应显示的摘要），data 是对端回应（带本端缺哪些）。
    const val SYNC_REQ = "/sync/req"
    const val SYNC_DATA = "/sync/data"

    // 音乐播放控制（方案 §5.8）——与通知镜像完全独立的一套方向开关
    const val MEDIA_CMD = "/media/cmd"      // 远程控制指令（播放/暂停/切歌）
    const val MEDIA_STATE = "/media/state"  // 本机当前播放状态（给对端画 mini player）
    const val MEDIA_DIR = "/media/dir"      // 音乐控制方向配置（和 /notif/dir 同构）

    // 唤醒对端音乐软件（2026-12-27）：对端没开音乐 App 时没有 MediaSession，PLAY 无处可发。
    // 每台手机各自设置「本机允许被对端唤醒的音乐软件」列表，经 /media/wake 单向同步给对端画按钮；
    // 本机点按钮发 /media/launch{pkg}，对端只允许启动它自己列表里的包，并回 /media/launch/ack。
    const val MEDIA_WAKE = "/media/wake"             // 同步「可被对端唤醒」的应用列表
    const val MEDIA_LAUNCH = "/media/launch"         // 请求对端启动某个可唤醒应用
    const val MEDIA_LAUNCH_ACK = "/media/launch/ack" // 对端对唤醒请求的回执

    const val FIND_RING = "/find/ring"
    const val FIND_STOP = "/find/stop"

    // 敏感操作对端确认（2026-12-23）：关闭「找手机」/ 关闭或修改「防丢报警」必须由对端确认后才生效。
    // 走宿主静态路由（不受模块启停影响），body 为 GuardCodec 的扁平 JSON：
    //   /guard/req  {"id","module","op","key","value","ts"}
    //   /guard/resp {"id","approve"}
    const val GUARD_REQ = "/guard/req"
    const val GUARD_RESP = "/guard/resp"

    // 蓝牙耳机流转（2026-12-27，手动一键流转）：把当前连在本机的耳机切到对端。
    // 走宿主静态路由（不受模块启停影响），body 为 AudioHandoverCodec 的扁平 JSON：
    //   /audio/handover/req    {"id","mac","name","ts"}    发起端 → 对端：请求接管（对端用户确认）
    //   /audio/handover/pull   {"id","mac","name","ts"}    接入方 → 持有方：请求把对端耳机拉过来（由对端确认并释放）
    //   /audio/handover/ack    {"id","accept","reason"}    对端 → 发起方：确认结果（允许 / 拒绝及原因）
    //   /audio/handover/go     {"id"}                      持有方 → 接入方：已释放耳机，请现在 connect
    //   /audio/handover/result {"id","ok","reason"}        接入方 → 持有方：接管结果（成功 / 失败原因）
    // MAC 只放在已加密的 V3 帧体里，日志出口统一走 maskedMac 脱敏。
    const val AUDIO_HANDOVER_REQ = "/audio/handover/req"
    const val AUDIO_HANDOVER_PULL = "/audio/handover/pull"
    const val AUDIO_HANDOVER_ACK = "/audio/handover/ack"
    const val AUDIO_HANDOVER_GO = "/audio/handover/go"
    const val AUDIO_HANDOVER_RESULT = "/audio/handover/result"
    //   /audio/state           {"items":"<mac>\u0001<name>\n...","reply":false,"ts":...}
    //                          两端互发「本机当前 A2DP 已连接的耳机」列表；reply=true 表示应答上一帧（不再回，防循环）。
    //                          主页「音乐控制」卡片据此判断在「控制方向」上方显示 切到对端 / 拉到本机。
    const val AUDIO_STATE = "/audio/state"

    const val POKE = "/poke"
    const val BATTERY = "/battery"

    // 剪贴板同步（P2：手动拉取 / 自动落地）。
    // body = {"v":1,"ts":<毫秒>,"len":<字符数>,"text":"..."}，单帧文本由发送端限制在 64KB 内（K-14）。
    // 只做「点一下才发」的半自动链路：引擎侧 READ_CLIPBOARD 是 foreground 门，
    // 普通应用在后台读到的永远是空，所以由 QS 磁贴拉起透明页拿焦点后读。
    const val CLIP_TEXT = "/clip/text"

    // ---------------------------------------------------------------- 模块帧命名空间
    //
    // 模块化方案 §3「帧命名空间」/ §4 P-0：模块帧统一长成 `/m/<moduleId>/<path>`。
    // 前缀 `/m/` 由宿主保留——任何以它开头的帧只走模块路由，永远不会落回上面那批内置常量，
    // 所以内置功能和 P-1 起迁入的模块不会抢路径；反过来模块也不许用上面的内置路径。
    // 帧头与编解码不动：路径只是一个字符串，长度上限 MAX_PATH 足够。
    const val MODULE_PREFIX = "/m/"

    /** 拼一个模块帧全路径，例如 moduleFrame("notif", "post") -> "/m/notif/post"。 */
    fun moduleFrame(moduleId: String, path: String): String {
        val id = moduleId.trim().trim('/')
        val sub = path.trim().trim('/')
        require(id.isNotEmpty()) { "moduleId 不能为空" }
        return if (sub.isEmpty()) MODULE_PREFIX + id else "$MODULE_PREFIX$id/$sub"
    }

    /** 是否属于宿主保留的模块命名空间。 */
    fun isModulePath(path: String): Boolean = path.startsWith(MODULE_PREFIX)

    /** 取模块 id；不是模块路径（或只有 `/m/` 前缀、没写 id）时返回 null。 */
    fun moduleIdOf(path: String): String? {
        if (!isModulePath(path)) return null
        val rest = path.substring(MODULE_PREFIX.length)
        return rest.substringBefore('/').ifEmpty { null }
    }

    /** 取模块内相对路径；不是模块路径、或只有模块 id 没有子路径时返回 null。 */
    fun moduleSubPath(path: String): String? {
        if (!isModulePath(path)) return null
        val rest = path.substring(MODULE_PREFIX.length)
        val idx = rest.indexOf('/')
        if (idx < 0 || idx == rest.length - 1) return null
        return rest.substring(idx + 1)
    }
}
