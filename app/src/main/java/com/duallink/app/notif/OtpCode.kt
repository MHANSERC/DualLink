package com.duallink.app.notif

import java.util.Locale

/**
 * 镜像通知里的验证码识别（纯文本逻辑，不依赖 Android，便于单测）。
 *
 * 识别口径刻意保守：**必须同时命中「关键词」和「4~8 位数字」才算验证码**。
 * 原因：镜像通知来自聊天软件，群里发「666666」、接龙号码、金额、日期都很常见，
 * 仅凭「看起来像一串数字」就自动覆盖用户剪贴板会打扰正常使用；
 * 宁可漏掉没有关键词的冷门短信模板，也不乱把普通数字当验证码。
 *
 * 关键词与数字的相对位置不限（「验证码 123456」「123456 是您的验证码」都认），
 * 中间允许隔少量标点/空格（[MAX_GAP] 以内）；同时排除明显不是验证码的数字：
 * 日期时间（2026-12-26、12:30）、金额（¥1000、1000元）、手机号/订单号等长数字串、
 * 脱敏号码（138****1234）与「尾号1234」这类账号尾号。
 */
object OtpCode {

    /** 候选数字与关键词之间允许的最大字符间隔（含空格、标点、括号、换行）。 */
    private const val MAX_GAP = 24

    /**
     * 验证码关键词（中文 + 英文，大小写不敏感）。
     *
     * 中文不需要空格分词，直接子串匹配；英文短语与 otp 这类缩写同样按子串匹配，
     * 通知文本里撞词的概率很低，不额外做词边界判断。
     */
    private val KEYWORDS = listOf(
        "验证码", "驗證碼", "校验码", "校驗碼", "动态码", "動態碼", "确认码", "確認碼",
        "安全码", "安全碼", "登录码", "登陆码", "登錄碼", "检验码", "授权码", "授權碼",
        "动态密码", "動態密碼", "一次性密码",
        "verification code", "verify code", "verification", "security code",
        "login code", "one-time code", "one time code", "confirmation code",
        "otp", "passcode", "your code", "code is", "code:",
    )

    /**
     * 候选数字：4~8 位，前后不能紧贴字母或数字。
     * 前后断言保证 11 位手机号、12 位订单号里的任意 4~8 位子串不会被截出来当成验证码。
     */
    private val DIGITS = Regex("(?<![0-9A-Za-z])([0-9]{4,8})(?![0-9A-Za-z])")

    /** 候选数字紧邻这些字符时不是验证码：日期/时间/小数/脱敏号码/金额前后缀。 */
    private const val BAD_BEFORE = "-/:.*¥￥$€£"
    private const val BAD_AFTER = "-/:.*年月日时分秒元万亿块折%°"

    /** 候选数字紧跟在这些词后面时属于账号/单号/金额等，不是验证码。 */
    private val BAD_PREFIX_WORDS = listOf(
        "尾号", "尾號", "账号", "帐号", "卡号", "卡號", "单号", "單號",
        "订单", "編號", "编号", "金额", "金額", "余额", "餘額", "积分", "積分",
        "有效期", "截止",
    )

    /**
     * 从镜像通知的标题 + 最新一条正文里识别验证码。
     *
     * @param title 通知标题（会话名 / 发送方）
     * @param text 最新一条正文（不含旧消息，避免把历史里的旧验证码当新码）
     * @return 命中时返回验证码数字串（原样，保留前导 0），否则返回 null
     */
    fun detect(title: String, text: String): String? {
        val hay = listOf(title.trim(), text.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        if (hay.isEmpty()) return null

        val lower = hay.lowercase(Locale.ROOT)
        val keywordRanges = KEYWORDS.flatMap { occurrences(lower, it) }
        if (keywordRanges.isEmpty()) return null

        var best: String? = null
        var bestGap = Int.MAX_VALUE
        var bestRank = Int.MAX_VALUE

        for (m in DIGITS.findAll(hay)) {
            val start = m.range.first
            val end = m.range.last + 1
            if (looksNonCode(hay, start, end)) continue

            val gap = keywordRanges.mapNotNull { range -> gap(start, end, range) }.minOrNull()
                ?: continue
            if (gap > MAX_GAP) continue

            val length = end - start
            // 同距离时优先 6 位（最常见的验证码长度），其次 4 位，再其次其它长度
            val rank = when (length) {
                6 -> 0
                4 -> 1
                else -> 2
            }
            if (gap < bestGap || (gap == bestGap && rank < bestRank)) {
                bestGap = gap
                bestRank = rank
                best = m.groupValues[1]
            }
        }
        return best
    }

    /** hay 里 needle 的全部出现位置（不重叠）。 */
    private fun occurrences(hay: String, needle: String): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var from = 0
        while (true) {
            val idx = hay.indexOf(needle, from)
            if (idx < 0) break
            out.add(idx..(idx + needle.length - 1))
            from = idx + needle.length
        }
        return out
    }

    /** 候选与关键词的字符间隔；数字与关键词区域重叠时返回 null（不算合法配对）。 */
    private fun gap(candStart: Int, candEndExclusive: Int, keyword: IntRange): Int? = when {
        candStart > keyword.last -> candStart - keyword.last - 1
        candEndExclusive <= keyword.first -> keyword.first - candEndExclusive
        else -> null
    }

    /** 排除明显不是验证码的数字（日期、时间、金额、脱敏号码、账号尾号等）。 */
    private fun looksNonCode(text: String, start: Int, endExclusive: Int): Boolean {
        val before = text.getOrNull(start - 1)
        val after = text.getOrNull(endExclusive)
        if (before != null && before in BAD_BEFORE) return true
        if (after != null && after in BAD_AFTER) return true

        // 紧跟在这些词后面的数字是账号尾号 / 单号 / 金额等，不是验证码
        val prefix = text.substring(maxOf(0, start - 4), start)
        if (BAD_PREFIX_WORDS.any { prefix.endsWith(it) }) return true
        return false
    }
}
