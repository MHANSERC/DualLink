package com.duallink.proto

import java.security.SecureRandom

/**
 * 会话级随机 nonce（v1.1 加固 B1）。
 *
 * 为什么需要它：v1.1 之前会话密钥只由双方 deviceId 静态派生，而 seq 每会话从 1 重来、
 * 重放窗口每会话清空 —— 上个会话抓到的合法帧，在新会话里原样重放会被当成新帧受理。
 * 把每会话新生成的随机 nonce 混进密钥派生后，旧会话的帧在新密钥下 HMAC 必不匹配，直接作废。
 *
 * 编码统一为 32 位小写十六进制（16 字节 = 128 位随机量），走 `/hello` 的 `nonce` 字段交换。
 * 只做格式校验与生成，不依赖 Android，可直接单测。
 */
object SessionNonce {

    /** 随机字节数。 */
    const val BYTES: Int = 16

    /** 十六进制字符串长度（[BYTES] × 2）。 */
    const val HEX_LEN: Int = BYTES * 2

    /** 固定小写 hex 格式；长度、字符集任一不符都判非法（拒绝而不是容错，避免弱 nonce 混进来）。 */
    private val FORMAT = Regex("^[0-9a-f]{$HEX_LEN}$")

    private const val HEX_CHARS = "0123456789abcdef"

    private val random = SecureRandom()

    /** 生成一个本会话专用的随机 nonce。 */
    fun generate(): String {
        val bytes = ByteArray(BYTES)
        random.nextBytes(bytes)
        val sb = StringBuilder(HEX_LEN)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4]).append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    /**
     * 校验对端 `/hello` 里带来的 nonce。
     *
     * 缺失（null / 空串）、长度不对、含大写或非 hex 字符一律返回 false —— 调用方必须据此断开链路，
     * 不能「退回旧的静态密钥派生」继续跑（那等于给降级攻击留门）。
     */
    fun isValid(value: String?): Boolean = value != null && FORMAT.matches(value)
}
