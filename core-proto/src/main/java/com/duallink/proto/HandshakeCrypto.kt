package com.duallink.proto

import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 握手与会话密钥协商（协议 V3 · C 档加固）。
 *
 * 解决的问题（安全文档 K-01 / K-02 / K-06 / K-14）：
 * - V2 的会话 HMAC 密钥只由双方 deviceId 与 nonce 派生，而二者在 `/hello` 里明文可见 ——
 *   被动抓到一次握手即可算出密钥并伪造后续帧；
 * - 载荷在应用层明文，只靠蓝牙链路加密。
 *
 * 当前流程（协议 V3 帧 · hello v5 握手，每轮新 socket）：
 * 1. 每端生成**临时 ECDH 密钥对**（P-256，secp256r1，内存中、会话结束即弃）；
 * 2. 明文 `/hello` 只发**最小信封**：版本、会话 nonce、`eph`（临时公钥）—— 不含 deviceId、
 *    身份公钥、角色或开关配置；双方各自用 ECDH 临时密钥 + nonce/eph 摘要派生**信封密钥**；
 * 3. 完整 `HelloClaims`（deviceId、`idPub`、role、开关方向、caps、ts）加身份签名放进
 *    `/hello/auth`，用信封密钥加密交换；收到后验签（证明对端持有该 deviceId 绑定的私钥）；
 * 4. 验签通过再用 ECDH 共享秘密 + 完整握手摘要派生最终会话密钥（`hmacKey` / `aeadKey`）；
 * 5. 双端互发 AEAD + HMAC 的 `/hs/confirm`，收到确认才算连接建立；其余帧全部加密 + HMAC。
 *
 * 本对象零 Android 依赖：JVM 上用 SunEC，Android 上走系统 JCA（无新依赖）。
 */
object HandshakeCrypto {

    /** 椭圆曲线：P-256（secp256r1）。 */
    const val CURVE: String = "secp256r1"

    /** 会话密钥长度（HMAC 与 AEAD 各 32 字节）。 */
    const val KEY_SIZE: Int = 32

    /** 签名算法。 */
    const val SIGNATURE_ALGORITHM: String = "SHA256withECDSA"

    /**
     * `/hello` 握手协议版本（协议 V3 的帧格式不变；2026-12-23 起握手升级为 v5）：
     * - 明文 `/hello` 收敛为**最小信封**：只带 `v / nonce / eph`（全是每会话随机值），
     *   deviceId、身份公钥、角色、开关方向等元数据全部不再明文出现；
     * - 双方先用临时 ECDH 派生**信封密钥**，再把完整 `HelloClaims`（含签名）放进
     *   `/hello/auth` 加密交换；验签通过后派生最终会话密钥（摘要覆盖完整声明）；
     * - 双端再互发一帧 AEAD+HMAC 的 `/hs/confirm` 密钥确认，确认后才进入 CONNECTED。
     */
    const val HELLO_VERSION: Int = 5

    /** 公钥 DER 上限：P-256 SPKI 约 91 字节，超过这个量级必非法，防畸形输入。 */
    const val MAX_PUBLIC_KEY_DER: Int = 256

    /** 签名 DER 上限：P-256 ECDSA 签名约 70~72 字节。 */
    const val MAX_SIGNATURE_DER: Int = 256

    private const val DOMAIN_TRANSCRIPT = "DualLink/V3/transcript"
    private const val DOMAIN_HELLO = "DualLink/HELLO/v5"
    private const val DOMAIN_SESSION_KEYS = "DualLink/V3/session-keys"
    private const val DOMAIN_ENVELOPE_SALT = "DualLink/V5/envelope-salt"
    private const val DOMAIN_ENVELOPE_KEYS = "DualLink/V5/envelope-keys"

    private val random = SecureRandom()

    /**
     * `/hello` 中所有需要签名 / 纳入握手摘要的字段（不含 `sig` 自身）。
     *
     * V4 起签名不再只覆盖 `(deviceId, nonce, eph)`：`role`、开关与方向、`caps`、`ts`
     * 任一被改都会让验签失败（旧版这些字段在签名之外，可在握手瞬间被在途篡改）。
     */
    class HelloClaims(
        val version: Int,
        val deviceId: String,
        val nonce: String,
        val ephSpki: ByteArray,
        val idPubSpki: ByteArray,
        val role: String,
        val enabled: Boolean,
        val p2s: Boolean,
        val s2p: Boolean,
        val mEnabled: Boolean,
        val mP2s: Boolean,
        val mS2p: Boolean,
        val caps: String,
        val ts: Long,
    )

    /** 解析后的 `/hello/auth`：claims 与签名分开存放，验签前不得信任任何 claim。 */
    class ParsedHello(val claims: HelloClaims, val signature: ByteArray)

    /**
     * 明文 `/hello` 的最小信封（hello v5）：只暴露每会话随机的 `v / nonce / eph`。
     * 稳定的 deviceId、身份公钥与全部配置都不在明文里；它们只在 `/hello/auth` 加密后交换。
     */
    class HelloEnvelope(
        val version: Int,
        val nonce: String,
        val ephSpki: ByteArray,
    )

    /** 单字段 Base64 上限：P-256 公钥约 124 字符、签名约 96 字符，512 足够且防超大输入。 */
    private const val MAX_B64_CHARS = 512
    private const val MAX_ROLE_CHARS = 32
    private const val MAX_CAPS_CHARS = 128

    /** 会话密钥对：一把用于帧尾 HMAC，一把用于载荷 AES-GCM（互相独立，不共用）。 */
    class SessionKeys(
        val hmacKey: ByteArray,
        val aeadKey: ByteArray,
    ) {
        /** 常量时间比较（用于单测与两端校验）。 */
        fun matches(other: SessionKeys): Boolean =
            MessageDigest.isEqual(hmacKey, other.hmacKey) && MessageDigest.isEqual(aeadKey, other.aeadKey)
    }

    /** 一端临时 ECDH 密钥对。私钥不外露，只在 [sharedSecret] / [deriveSession] 内使用。 */
    class EphemeralKeyPair internal constructor(
        internal val privateKey: ECPrivateKey,
        publicKeySpki: ByteArray,
    ) {
        /** X.509 SubjectPublicKeyInfo（DER）编码的临时公钥。 */
        val publicKeySpki: ByteArray = publicKeySpki.copyOf()

        /** Base64（标准编码），走 `/hello` 的 `eph` 字段。 */
        val publicKeyBase64: String
            get() = Base64.getEncoder().encodeToString(publicKeySpki)
    }

    // ---------------------------------------------------------------- 临时密钥

    /** 生成一次性 P-256 临时密钥对（每次新会话调用）。 */
    fun generateEphemeral(): EphemeralKeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE), random)
        val kp = kpg.generateKeyPair()
        val priv = kp.private as? ECPrivateKey
            ?: throw IllegalStateException("密钥生成器未返回 EC 私钥")
        return EphemeralKeyPair(priv, kp.public.encoded)
    }

    /**
     * 解析并校验对端公钥（SPKI DER）。
     *
     * 校验三项，任一不符抛 [IllegalArgumentException]，调用方必须拒连而不是「试一下」：
     * 1. 长度不超过 [MAX_PUBLIC_KEY_DER]，DER 可解析为 EC 公钥；
     * 2. 曲线参数必须是 P-256（防止换到弱曲线 / 自定义曲线）；
     * 3. 点必须真的在 P-256 曲线上且不是无穷远点（防无效曲线攻击）。
     */
    fun parsePublicKey(spki: ByteArray): ECPublicKey {
        require(spki.isNotEmpty() && spki.size <= MAX_PUBLIC_KEY_DER) {
            "公钥为空或超长：${spki.size}B"
        }
        val key = try {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        } catch (e: Exception) {
            throw IllegalArgumentException("公钥无法解析：${e.javaClass.simpleName}", e)
        }
        val ec = key as? ECPublicKey ?: throw IllegalArgumentException("不是 EC 公钥")
        require(isP256(ec.params)) { "公钥不是 P-256 曲线" }
        require(isPointOnCurve(ec)) { "公钥点不在 P-256 曲线上" }
        return ec
    }

    /** 非抛异常版本：给 hello 校验用。 */
    fun isValidPublicKey(spki: ByteArray?): Boolean {
        if (spki == null) return false
        return try {
            parsePublicKey(spki)
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------- ECDH

    /**
     * 计算临时 ECDH 共享秘密（P-256，32 字节 x 坐标）。
     *
     * 对端公钥非法时抛 [IllegalArgumentException]，不会退回任何静态派生。
     */
    fun sharedSecret(local: EphemeralKeyPair, peerPublicKeySpki: ByteArray): ByteArray {
        val peer = parsePublicKey(peerPublicKeySpki)
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(local.privateKey)
        ka.doPhase(peer, true)
        val secret = ka.generateSecret()
        require(secret.size == KEY_SIZE) { "ECDH 共享秘密长度异常：${secret.size}" }
        return secret
    }

    // ---------------------------------------------------------------- 身份签名

    /**
     * 本端 hello 的签名摘要：`"DualLink/HELLO/v4" || version || lp(deviceId) || lp(nonce) ||
     * lp(eph) || lp(idPub) || lp(role) || enabled || p2s || s2p || mEnabled || mP2s || mS2p ||
     * lp(caps) || ts`。
     *
     * 固定顺序 + 长度前缀 / 定长整数，字段拼接不产生歧义；`sig` 自身不在摘要里。
     */
    fun helloSignaturePayload(c: HelloClaims): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(DOMAIN_HELLO.toByteArray(Charsets.UTF_8))
        putInt(out, c.version)
        putLengthPrefixed(out, c.deviceId.toByteArray(Charsets.UTF_8))
        putLengthPrefixed(out, c.nonce.toByteArray(Charsets.UTF_8))
        putLengthPrefixed(out, c.ephSpki)
        putLengthPrefixed(out, c.idPubSpki)
        putLengthPrefixed(out, c.role.toByteArray(Charsets.UTF_8))
        putBoolean(out, c.enabled)
        putBoolean(out, c.p2s)
        putBoolean(out, c.s2p)
        putBoolean(out, c.mEnabled)
        putBoolean(out, c.mP2s)
        putBoolean(out, c.mS2p)
        putLengthPrefixed(out, c.caps.toByteArray(Charsets.UTF_8))
        putLong(out, c.ts)
        return out.toByteArray()
    }

    /**
     * 校验对端 hello 签名。覆盖全部字段；任何解析 / 验签异常一律返回 false（不抛给调用方）。
     */
    fun verifyHelloSignature(claims: HelloClaims, signature: ByteArray): Boolean {
        if (signature.isEmpty() || signature.size > MAX_SIGNATURE_DER) return false
        if (claims.version != HELLO_VERSION) return false
        if (claims.deviceId.isEmpty() || claims.nonce.isEmpty()) return false
        if (claims.role.length > MAX_ROLE_CHARS || claims.caps.length > MAX_CAPS_CHARS) return false
        if (claims.ephSpki.isEmpty() || claims.idPubSpki.isEmpty()) return false
        return try {
            val pub = parsePublicKey(claims.idPubSpki)
            val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
            verifier.initVerify(pub)
            verifier.update(helloSignaturePayload(claims))
            verifier.verify(signature)
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------- hello 编解码

    /** 组 `/hello` JSON（字段与 [parseHelloJson] 一一对应）。 */
    fun encodeHelloJson(claims: HelloClaims, signature: ByteArray): String {
        val enc = Base64.getEncoder()
        return JsonFlat.encode(
            linkedMapOf(
                "v" to claims.version,
                "deviceId" to claims.deviceId,
                "nonce" to claims.nonce,
                "eph" to if (claims.ephSpki.isNotEmpty()) enc.encodeToString(claims.ephSpki) else "",
                "idPub" to if (claims.idPubSpki.isNotEmpty()) enc.encodeToString(claims.idPubSpki) else "",
                "sig" to if (signature.isNotEmpty()) enc.encodeToString(signature) else "",
                "role" to claims.role,
                "enabled" to claims.enabled,
                "p2s" to claims.p2s,
                "s2p" to claims.s2p,
                "mEnabled" to claims.mEnabled,
                "mP2s" to claims.mP2s,
                "mS2p" to claims.mS2p,
                "caps" to claims.caps,
                "ts" to claims.ts,
            )
        )
    }

    /** 解析 `/hello` 原文；缺字段 / 类型不符 / Base64 非法一律返回 null（不抛异常）。 */
    fun parseHelloJson(raw: String): ParsedHello? =
        runCatching { parseHelloMap(JsonFlat.decode(raw)) }.getOrNull()

    private fun parseHelloMap(map: Map<String, Any?>): ParsedHello? {
        val version = (map["v"] as? Number)?.toInt() ?: return null
        val deviceId = map["deviceId"] as? String ?: return null
        val nonce = map["nonce"] as? String ?: return null
        val eph = decodeB64Field(map["eph"]) ?: return null
        val idPub = decodeB64Field(map["idPub"]) ?: return null
        val sig = decodeB64Field(map["sig"]) ?: return null
        val role = map["role"] as? String ?: return null
        val enabled = map["enabled"] as? Boolean ?: return null
        val p2s = map["p2s"] as? Boolean ?: return null
        val s2p = map["s2p"] as? Boolean ?: return null
        val mEnabled = map["mEnabled"] as? Boolean ?: return null
        val mP2s = map["mP2s"] as? Boolean ?: return null
        val mS2p = map["mS2p"] as? Boolean ?: return null
        val caps = map["caps"] as? String ?: return null
        val ts = (map["ts"] as? Number)?.toLong() ?: return null
        val claims = HelloClaims(
            version = version,
            deviceId = deviceId,
            nonce = nonce,
            ephSpki = eph,
            idPubSpki = idPub,
            role = role,
            enabled = enabled,
            p2s = p2s,
            s2p = s2p,
            mEnabled = mEnabled,
            mP2s = mP2s,
            mS2p = mS2p,
            caps = caps,
            ts = ts,
        )
        return ParsedHello(claims, sig)
    }

    private fun decodeB64Field(value: Any?): ByteArray? {
        val s = (value as? String)?.trim() ?: return null
        if (s.length > MAX_B64_CHARS) return null
        if (s.isEmpty()) return ByteArray(0)
        return runCatching { Base64.getDecoder().decode(s) }.getOrNull()
    }

    // ---------------------------------------------------------------- hello v5 明文信封

    /** 组明文 `/hello` 最小信封（只有版本、会话 nonce、临时公钥）。 */
    fun encodeHelloEnvelope(version: Int, nonce: String, ephSpki: ByteArray): String {
        val enc = Base64.getEncoder()
        return JsonFlat.encode(
            linkedMapOf(
                "v" to version,
                "nonce" to nonce,
                "eph" to if (ephSpki.isNotEmpty()) enc.encodeToString(ephSpki) else "",
            )
        )
    }

    /** 解析明文 `/hello` 信封；缺字段 / 类型不符 / Base64 非法一律返回 null。 */
    fun parseHelloEnvelope(raw: String): HelloEnvelope? {
        val map = runCatching { JsonFlat.decode(raw) }.getOrNull() ?: return null
        val version = (map["v"] as? Number)?.toInt() ?: return null
        val nonce = map["nonce"] as? String ?: return null
        val eph = decodeB64Field(map["eph"]) ?: return null
        return HelloEnvelope(version, nonce, eph)
    }

    /**
     * 信封密钥（hello v5 阶段一）：ECDH(临时私钥, 对端临时公钥) + 双方 (nonce, eph) 排序摘要，
     * 走 HKDF-SHA256；info 与最终会话密钥不同域，只用于加密 `/hello/auth`。
     */
    fun deriveEnvelopeKeys(
        local: EphemeralKeyPair,
        localNonce: String,
        peerNonce: String,
        peerEphSpki: ByteArray,
    ): SessionKeys {
        val shared = sharedSecret(local, peerEphSpki)
        val a = EnvelopeEntry(localNonce, local.publicKeySpki)
        val b = EnvelopeEntry(peerNonce, peerEphSpki)
        val ordered = if (compareEnvelopeEntries(a, b) <= 0) listOf(a, b) else listOf(b, a)
        val out = ByteArrayOutputStream()
        out.write(DOMAIN_ENVELOPE_SALT.toByteArray(Charsets.UTF_8))
        for (e in ordered) {
            putLengthPrefixed(out, e.nonce.toByteArray(Charsets.UTF_8))
            putLengthPrefixed(out, e.eph)
        }
        val salt = MessageDigest.getInstance("SHA-256").digest(out.toByteArray())
        val okm = hkdfSha256(
            ikm = shared,
            salt = salt,
            info = DOMAIN_ENVELOPE_KEYS.toByteArray(Charsets.UTF_8),
            length = KEY_SIZE * 2,
        )
        return SessionKeys(
            hmacKey = okm.copyOfRange(0, KEY_SIZE),
            aeadKey = okm.copyOfRange(KEY_SIZE, KEY_SIZE * 2),
        )
    }

    // ---------------------------------------------------------------- 会话密钥派生

    /**
     * 构造对称的握手摘要：两端把各自 `/hello` 的**全部签名字段**摘要（SHA-256）按
     * (deviceId, nonce, eph) 字典序排序后写入，因此 A、B 两端算出的字节完全相同。
     *
     * V4 起任何握手指标（role / 开关方向 / caps / ts / 身份公钥）变化都会改变摘要，
     * 进而改变会话密钥。
     */
    fun buildTranscript(a: HelloClaims, b: HelloClaims): ByteArray {
        val da = MessageDigest.getInstance("SHA-256").digest(helloSignaturePayload(a))
        val db = MessageDigest.getInstance("SHA-256").digest(helloSignaturePayload(b))
        val ordered = if (compareClaims(a, b) <= 0) listOf(da, db) else listOf(db, da)
        val out = ByteArrayOutputStream()
        out.write(DOMAIN_TRANSCRIPT.toByteArray(Charsets.UTF_8))
        for (d in ordered) putLengthPrefixed(out, d)
        return out.toByteArray()
    }

    /**
     * 由共享秘密与握手摘要派生两把会话密钥：
     * `OKM = HKDF-SHA256(ikm = sharedSecret, salt = SHA-256(transcript), info = "DualLink/V3/session-keys", 64)`，
     * 前 32 字节 = HMAC 密钥，后 32 字节 = AEAD 密钥。
     */
    fun deriveSessionKeys(sharedSecret: ByteArray, transcript: ByteArray): SessionKeys {
        require(sharedSecret.size == KEY_SIZE) { "共享秘密长度必须 $KEY_SIZE 字节：${sharedSecret.size}" }
        require(transcript.isNotEmpty()) { "握手摘要不能为空" }
        val salt = MessageDigest.getInstance("SHA-256").digest(transcript)
        val okm = hkdfSha256(
            ikm = sharedSecret,
            salt = salt,
            info = DOMAIN_SESSION_KEYS.toByteArray(Charsets.UTF_8),
            length = KEY_SIZE * 2,
        )
        return SessionKeys(
            hmacKey = okm.copyOfRange(0, KEY_SIZE),
            aeadKey = okm.copyOfRange(KEY_SIZE, KEY_SIZE * 2),
        )
    }

    /**
     * 一步完成本端会话密钥推导：ECDH（本端临时私钥 × 对端临时公钥）+ 握手摘要 + HKDF。
     *
     * 两端必须传入自己的与对端的完整 [HelloClaims]；版本不符、本端声明的临时公钥与
     * 实际密钥不一致、或对端临时公钥非法时抛 [IllegalArgumentException]，调用方据此断开。
     */
    fun deriveSession(
        local: EphemeralKeyPair,
        localClaims: HelloClaims,
        peerClaims: HelloClaims,
    ): SessionKeys {
        require(localClaims.version == HELLO_VERSION && peerClaims.version == HELLO_VERSION) {
            "握手版本不匹配：本端 v${localClaims.version} 对端 v${peerClaims.version}"
        }
        require(localClaims.ephSpki.contentEquals(local.publicKeySpki)) {
            "本端握手声明的临时公钥与实际密钥不一致"
        }
        val shared = sharedSecret(local, peerClaims.ephSpki)
        val transcript = buildTranscript(localClaims, peerClaims)
        return deriveSessionKeys(shared, transcript)
    }

    // ---------------------------------------------------------------- HKDF

    /**
     * RFC 5869 HKDF-SHA256。
     *
     * @param salt 空数组按规范视为全 0 的 32 字节盐
     * @param length 输出长度 1..8160（255 × 32）
     */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..(255 * KEY_SIZE)) { "HKDF 输出长度越界：$length" }
        val prk = if (salt.isEmpty()) hmacSha256(ByteArray(KEY_SIZE), ikm) else hmacSha256(salt, ikm)
        val okm = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            if (t.isNotEmpty()) mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val take = minOf(t.size, length - pos)
            System.arraycopy(t, 0, okm, pos, take)
            pos += take
            counter++
        }
        return okm
    }

    // ---------------------------------------------------------------- 内部

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun putLengthPrefixed(out: ByteArrayOutputStream, bytes: ByteArray) {
        require(bytes.size <= 0xFFFF) { "字段超长：${bytes.size}B" }
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun putInt(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun putLong(out: ByteArrayOutputStream, v: Long) {
        out.write(((v ushr 56) and 0xFF).toInt())
        out.write(((v ushr 48) and 0xFF).toInt())
        out.write(((v ushr 40) and 0xFF).toInt())
        out.write(((v ushr 32) and 0xFF).toInt())
        out.write(((v ushr 24) and 0xFF).toInt())
        out.write(((v ushr 16) and 0xFF).toInt())
        out.write(((v ushr 8) and 0xFF).toInt())
        out.write((v and 0xFF).toInt())
    }

    private fun putBoolean(out: ByteArrayOutputStream, v: Boolean) {
        out.write(if (v) 1 else 0)
    }

    private class EnvelopeEntry(val nonce: String, val eph: ByteArray)

    private fun compareEnvelopeEntries(a: EnvelopeEntry, b: EnvelopeEntry): Int {
        val c = a.nonce.compareTo(b.nonce)
        if (c != 0) return c
        return compareBytes(a.eph, b.eph)
    }

    private fun compareClaims(a: HelloClaims, b: HelloClaims): Int {
        var c = a.deviceId.compareTo(b.deviceId)
        if (c != 0) return c
        c = a.nonce.compareTo(b.nonce)
        if (c != 0) return c
        return compareBytes(a.ephSpki, b.ephSpki)
    }

    private fun compareBytes(a: ByteArray, b: ByteArray): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a[i].toInt() and 0xFF
            val y = b[i].toInt() and 0xFF
            if (x != y) return x - y
        }
        return a.size - b.size
    }

    private val P256_PARAMS: ECParameterSpec by lazy {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE))
        (kpg.generateKeyPair().public as ECPublicKey).params
    }

    private fun isP256(p: ECParameterSpec): Boolean {
        val ref = P256_PARAMS
        val f = p.curve.field as? ECFieldFp ?: return false
        val rf = ref.curve.field as? ECFieldFp ?: return false
        if (f.p != rf.p) return false
        if (p.curve.a != ref.curve.a || p.curve.b != ref.curve.b) return false
        if (p.generator.affineX != ref.generator.affineX) return false
        if (p.generator.affineY != ref.generator.affineY) return false
        return p.order == ref.order && p.cofactor == ref.cofactor
    }

    private fun isPointOnCurve(pub: ECPublicKey): Boolean {
        val p = (pub.params.curve.field as? ECFieldFp)?.p ?: return false
        val w = pub.w
        if (w == ECPoint.POINT_INFINITY) return false
        val x = w.affineX
        val y = w.affineY
        if (x.signum() < 0 || x >= p || y.signum() < 0 || y >= p) return false
        val a = pub.params.curve.a
        val b = pub.params.curve.b
        val lhs = y.multiply(y).mod(p)
        val rhs = x.multiply(x).multiply(x).add(a.multiply(x)).add(b).mod(p)
        return lhs == rhs
    }
}
