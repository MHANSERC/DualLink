package com.duallink.proto

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 帧级 HMAC-SHA256 工具（方案 §7.7.4）。
 *
 * 覆盖范围：`header[0..21] || path || body`。
 * `hmac` 字段自身不参与计算 —— 否则就成了自指。
 */
object FrameHmac {

    /** 派生密钥的固定前缀，改它等于改协议版本。 */
    private const val PREFIX = "DualLink/HMAC/v1"

    const val KEY_SIZE: Int = 32
    private const val ALGORITHM = "HmacSHA256"

    /**
     * 由两端 deviceId 派生会话密钥。
     *
     * 两端各自计算，不落盘、不上线：`SHA-256("DualLink/HMAC/v1" || min || max)`，
     * 其中 min / max 按字典序取，保证 A、B 两端结果一致。
     */
    fun deriveKey(deviceIdA: String, deviceIdB: String): ByteArray {
        val first = if (deviceIdA <= deviceIdB) deviceIdA else deviceIdB
        val second = if (deviceIdA <= deviceIdB) deviceIdB else deviceIdA
        val md = MessageDigest.getInstance("SHA-256")
        md.update(PREFIX.toByteArray(Charsets.UTF_8))
        md.update(first.toByteArray(Charsets.UTF_8))
        md.update(second.toByteArray(Charsets.UTF_8))
        return md.digest()
    }

    /** 按顺序拼接各段后算 HMAC-SHA256。 */
    fun compute(key: ByteArray, vararg segments: ByteArray): ByteArray {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(key, ALGORITHM))
        for (s in segments) mac.update(s)
        return mac.doFinal()
    }

    /** 定长比较，避免时序侧信道。 */
    fun matches(expected: ByteArray, actual: ByteArray): Boolean =
        expected.size == actual.size && MessageDigest.isEqual(expected, actual)
}

/**
 * 发送侧序号 / 随机数发生器（方案 §7.7.2）。
 *
 * - `seq`：单调递增 Int，从 1 开始，溢出回绕到 1。
 * - `nonce`：`SecureRandom` 生成的 64 位随机数，天然抗预测。
 */
class FrameSequence {

    private var seq: Int = 0
    private val random = SecureRandom()

    @Synchronized
    fun nextSeq(): Int {
        seq += 1
        if (seq <= 0) seq = 1          // 溢出回绕，绝不发 0 / 负数
        return seq
    }

    fun nextNonce(): Long = random.nextLong()

    @Synchronized
    fun current(): Int = seq

    @Synchronized
    fun reset() {
        seq = 0
    }
}

/**
 * 接收侧重放防护（方案 §7.7.2）。
 *
 * 双条件判定，任一不满足即丢弃：
 * 1. `seq` 必须严格大于已接受的最大序号（防重放 / 防乱序回退）；
 * 2. `nonce` 不得在本窗口内出现过（防序号被复用）。
 *
 * nonce 表按时间窗口 + 容量上限双重裁剪，避免长时间会话内存无界增长。
 */
class ReplayGuard(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {

    private var lastSeq: Int = 0
    private val seenNonces = LinkedHashMap<Long, Long>()

    /**
     * @param now 用于测试注入的当前时间戳（毫秒）
     * @return true = 接受，false = 判定为重复 / 陈旧，调用方应丢弃该帧
     */
    @Synchronized
    fun accept(seq: Int, nonce: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (seq <= lastSeq) return false
        if (seenNonces.containsKey(nonce)) return false
        lastSeq = seq
        seenNonces[nonce] = now
        prune(now)
        return true
    }

    @Synchronized
    fun lastSeq(): Int = lastSeq

    @Synchronized
    fun reset() {
        lastSeq = 0
        seenNonces.clear()
    }

    private fun prune(now: Long) {
        val it = seenNonces.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (now - e.value > windowMillis) it.remove() else break
        }
        while (seenNonces.size > maxEntries) {
            val eldest = seenNonces.keys.firstOrNull() ?: break
            seenNonces.remove(eldest)
        }
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS: Long = 5 * 60 * 1000L
        const val DEFAULT_MAX_ENTRIES: Int = 8192
    }
}
