package com.duallink.app.clip

/**
 * 剪贴板同步的敏感内容闸门（安全记录 K-14 上线前置第 4 项「敏感内容过滤」）。
 *
 * 为什么必须在发送前拦：剪贴板是最容易夹带凭据的一类数据 —— 一次性密码链接、银行卡号、
 * 私钥、密码管理器临时粘贴的令牌都在里面，而且**用户点那一下并不知道此刻剪贴板里是什么**
 * （很多 App 会自己往剪贴板写内容）。P2 是「点一下才发」的半自动链路，这一层仍然不能省。
 *
 * 判定只做「拒绝」，不做脱敏：脱敏后仍可能残留半段密钥，不如让用户看到原因自己去处理。
 * 本类不依赖 Android API，纯 Kotlin，可直接单测（见 `ClipGuardTest`）。
 */
object ClipGuard {

    /** 单帧文本上限（字符数）。K-14 建议单帧 64KB，超了直接拒绝，不做分片。 */
    const val MAX_CHARS = 64 * 1024

    /** 银行卡候选：13~19 位连续数字，还必须过 Luhn 才算数，避免把订单号全拦掉。 */
    private val CARD_CANDIDATE = Regex("\\d{13,19}")

    /** 长令牌候选：一整段连续的可打印串，含 base64 / 各类 key 常见字符。 */
    private val LONG_TOKEN = Regex("[A-Za-z0-9+/=_\\-]{40,}")

    /**
     * JWT 形态：三段点分 base64url（header.payload.signature）。
     *
     * 单看每一段都可能不到 40 位被上面的长令牌规则漏掉，但三段点分这个形状在正常文本里
     * 几乎不会出现，所以单独认一条。签名段可以为空（alg=none 的退化 token 也要拦）。
     */
    private val JWT = Regex("[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]*")

    /**
     * 命中即拒绝的关键字，全部按小写比较。
     *
     * 选词标准：只要出现基本可以断定不是给人读的正文，而是机读凭据载体。
     * 「password=」这类带等号的写法不会误伤「我的密码是xxx」这种自然语句。
     */
    private val HARD_KEYS = listOf(
        "otpauth://",              // 二次验证密钥（导出的 TOTP 链接）
        "otpauth-migration://",    // Google Authenticator 迁移包
        "-----begin",              // PEM 私钥 / 证书
        "ssh-rsa aaa",
        "ssh-ed25519 aaa",
        "password=",
        "passwd=",
        "\"password\"",
        "access_token",
        "refresh_token",
        "client_secret",
        "api_key",
    )

    /** 64 位十六进制串（32 字节）：secp256k1 私钥 / Ed25519 种子 / 裸哈希形态。 */
    private val HEX64 = Regex("(?<![0-9A-Fa-f])[0-9A-Fa-f]{64}(?![0-9A-Fa-f])")

    /** 0x + 40 位十六进制：EVM 系钱包地址形态。 */
    private val HEX_ADDR = Regex("(?<![0-9A-Za-z])0x[0-9a-fA-F]{40}(?![0-9A-Za-z])")

    /**
     * Authorization: Bearer 令牌。
     *
     * 两种命中形态：带明显随机长度的串（≥20 位，不必含数字）；或 8 位以上且含数字
     * （覆盖较短的随机令牌）。「Bearer authentication」这类正文（后面跟的纯小写长单词
     * 不足 20 位且不含数字）不命中，避免误拦正常的英文说明文字。
     */
    private val BEARER = Regex(
        "(?i)\\bbearer\\s+(?:[A-Za-z0-9._~+/=-]{20,}|(?=[A-Za-z0-9._~+/=-]*[0-9])[A-Za-z0-9._~+/=-]{8,})"
    )

    /** 纯 4~8 位数字：短信验证码 / 一次性口令的常见形态（日期、邮编、订单号也会被连带拦下，按用户决策接受）。 */
    private val SHORT_CODE = Regex("^\\d{4,8}$")

    /** 空白切分（助记词按词查表）。 */
    private val WHITESPACE = Regex("\\s+")

    /**
     * 检查一段剪贴板文本是否允许上链路。
     *
     * @param raw 剪贴板取到的原始文本，可为 null（空剪贴板）
     * @return null 表示放行；非 null 是拒绝原因，调用方应原样展示给用户
     */
    /** 帧时间戳的有效窗口：超过这个时长才点确认的帧一律作废。 */
    const val TTL_MS = 5 * 60 * 1000L

    /** 允许的对端时钟超前量：时钟漂移难免，但明显来自未来的帧不可信。 */
    const val FUTURE_SKEW_MS = 60 * 1000L

    /**
     * 帧时间戳是否仍然新鲜（K-14 要求的帧内时间戳 + TTL）。
     *
     * 两个方向都要卡：太旧说明帧在链路或通知栏里躺了太久，内容可能已被别的操作覆盖；
     * 太新（超过本机时间一分钟）说明对端时钟不可信，或者有人在重放旧帧时乱写时间。
     */
    fun isFresh(ts: Long, now: Long, ttlMs: Long = TTL_MS): Boolean {
        if (ts <= 0L) return false
        // 传入值必须像个有效窗口：<=0 会让每一帧都过期，这里退回编译期常量而不是照单全收
        val ttl = if (ttlMs in 1L..MAX_TTL_MS) ttlMs else TTL_MS
        return ts >= now - ttl && ts <= now + FUTURE_SKEW_MS
    }

    /**
     * 允许通过设置项拉长到的上限（60 分钟）。
     *
     * v1.1 起从 24 小时收紧：片段挂在通知栏里超过一小时，用户早就不知道它对应的是哪次复制了，
     * 再长等于「永不过期」，K-14 的时效要求会被架空。设置项本身只有 1/5/15 分钟三档，不受影响。
     */
    const val MAX_TTL_MS = 60 * 60 * 1000L

    /**
     * 内容校验。
     *
     * [filterSensitive] 只关闭「疑似凭据」这一类判定，长度与空内容校验始终生效：
     * 开关的语义是「用户自愿同步自己的密码」，不是「允许发 10MB 的帧」。
     */
    fun check(raw: String?, filterSensitive: Boolean = true): Veto? {
        if (raw == null) return Veto("剪贴板为空")
        if (raw.isBlank()) return Veto("剪贴板内容为空")
        if (raw.length > MAX_CHARS) {
            return Veto("内容过长（${raw.length} 字，上限 $MAX_CHARS）")
        }
        // 用户在模块设置里显式关掉「拦截疑似凭据」时才走到这里：长度校验已经在上面过完了
        if (!filterSensitive) return null
        val lower = raw.lowercase()
        HARD_KEYS.firstOrNull { lower.contains(it) }?.let {
            return Veto("内容含疑似凭据（$it）")
        }
        if (JWT.containsMatchIn(raw)) return Veto("内容疑似 JWT 令牌")
        if (BEARER.containsMatchIn(raw)) return Veto("内容疑似 Bearer 令牌")
        if (HEX64.containsMatchIn(raw)) return Veto("内容疑似 64 位十六进制私钥/种子")
        if (HEX_ADDR.containsMatchIn(raw)) return Veto("内容疑似钱包地址（0x + 40 位十六进制）")
        if (looksLikeMnemonic(raw)) return Veto("内容疑似助记词（12 / 24 词）")
        if (looksLikeCard(raw)) return Veto("内容疑似银行卡号")
        if (SHORT_CODE.matches(raw.trim())) return Veto("内容疑似验证码（纯 4~8 位数字）")
        if (looksLikeToken(raw)) return Veto("内容疑似密钥/令牌")
        return null
    }

    /**
     * 助记词形态：按空白切分恰好 12 或 24 个词，且每个词都在 BIP-39 英文词表里。
     *
     * BIP-39 词表刻意不含 the / is / a / and 这类虚词，普通英文句子要 12 个词全落进词表
     * 几乎不可能，所以这条规则的误伤面比「12 个英文单词」这种纯形状判断小得多。
     */
    private fun looksLikeMnemonic(text: String): Boolean {
        val tokens = text.trim().split(WHITESPACE)
        if (tokens.size != 12 && tokens.size != 24) return false
        return tokens.all { it in Bip39Words.SET }
    }

    /**
     * 有一段连续数字通过 Luhn 就按卡号处理。
     *
     * 先去掉空白和连字符再判：卡号几乎总是按 4 位分组书写（`4111 1111 1111 1111`），
     * 直接在原文上匹配只认「连着 13 位以上、中间无分隔」，带空格的卡号会整块漏过去。
     */
    private fun looksLikeCard(text: String): Boolean {
        val compact = text.filterNot { it.isWhitespace() || it == '-' }
        return CARD_CANDIDATE.findAll(compact).any { luhnOk(it.value) }
    }

    /** 标准 Luhn：从最右位起算，最右位不乘 2。 */
    private fun luhnOk(digits: String): Boolean {
        if (digits.length < 13) return false
        var sum = 0
        var double = false
        for (i in digits.indices.reversed()) {
            var d = digits[i] - '0'
            if (d < 0 || d > 9) return false
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return sum % 10 == 0
    }

    /**
     * 长随机串：≥40 位、同一个连续串里同时出现大写、小写和数字。
     *
     * 三个条件缺一不可，是为了放过「英文段落」「长网址」「中文正文」这些正常内容 ——
     * 它们的连续串要么带标点断开，要么不含大小写混排。
     */
    private fun looksLikeToken(text: String): Boolean =
        LONG_TOKEN.findAll(text).any { m ->
            val t = m.value
            t.length >= 40 &&
                t.any { it.isLowerCase() } &&
                t.any { it.isUpperCase() } &&
                t.any { it.isDigit() }
        }

    /** 拒绝原因。做成数据类而不是异常：拦截是正常分支，不是错误。 */
    data class Veto(val reason: String)
}
