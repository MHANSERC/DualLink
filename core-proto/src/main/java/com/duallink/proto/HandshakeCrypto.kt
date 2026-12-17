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
 * V3 流程（每轮新 socket）：
 * 1. 每端生成**临时 ECDH 密钥对**（P-256，secp256r1，内存中、会话结束即弃）；
 * 2. `/hello` 仍明文，但携带：会话 nonce、`eph`（临时公钥 SPKI Base64）、
 *    `idPub`（长期身份公钥 SPKI Base64）、`sig`（用身份私钥对 hello 摘要的 ECDSA 签名）；
 * 3. 收到对端 hello 后先验签（证明对端持有该 deviceId 绑定的身份私钥），
 *    再做 ECDH 得到共享秘密，把**按 deviceId 排序后的完整握手摘要**作为 HKDF salt，
 *    派生两把 32 字节会话密钥：`hmacKey`（帧尾 HMAC）与 `aeadKey`（AES-256-GCM 载荷加密）；
 * 4. 其余所有帧的 body 用 `aeadKey` 加密（见 [FrameCodec]），`/hello` 之外不再有明文载荷。
 *
 * 本对象零 Android 依赖：JVM 上用 SunEC，Android 上走系统 JCA（无新依赖）。
 */
object HandshakeCrypto {

    /** 椭圆曲线：P-256（secp256r1）。 */
    const val CURVE: String = "secp256r1"

    /** 会话密钥长度（HMAC 与 AEAD 各 32 字节）。 */
    const val KEY_SIZE: Int = 32

    /** 身份签名算法。 */
    const val SIGNATURE_ALGORITHM: String = "SHA256withECDSA"

    /** 公钥 DER 上限：P-256 SPKI 约 91 字节，超过这个量级必非法，防畸形输入。 */
    const val MAX_PUBLIC_KEY_DER: Int = 256

    /** 签名 DER 上限：P-256 ECDSA 签名约 70~72 字节。 */
    const val MAX_SIGNATURE_DER: Int = 256

    private const val DOMAIN_TRANSCRIPT = "DualLink/V3/transcript"
    private const val DOMAIN_HELLO = "DualLink/HELLO/v3"
    private const val DOMAIN_SESSION_KEYS = "DualLink/V3/session-keys"

    private val random = SecureRandom()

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
     * 本端 hello 的签名摘要：`"DualLink/HELLO/v3" || lp(deviceId) || lp(nonce) || lp(eph)`。
     *
     * 身份私钥对这段摘要签名，把「我是这个 deviceId」与「本轮临时公钥 / nonce」绑在一起，
     * 中间人改任一项都会让签名失效。
     */
    fun helloSignaturePayload(deviceId: String, nonce: String, ephSpki: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(DOMAIN_HELLO.toByteArray(Charsets.UTF_8))
        putLengthPrefixed(out, deviceId.toByteArray(Charsets.UTF_8))
        putLengthPrefixed(out, nonce.toByteArray(Charsets.UTF_8))
        putLengthPrefixed(out, ephSpki)
        return out.toByteArray()
    }

    /**
     * 校验对端 hello 签名。任何解析 / 验签异常一律返回 false（不抛给调用方）。
     *
     * @param idPubSpki 对端 hello 的 `idPub`（已通过 TOFU 绑定校验）
     */
    fun verifyHelloSignature(
        idPubSpki: ByteArray,
        deviceId: String,
        nonce: String,
        ephSpki: ByteArray,
        signature: ByteArray,
    ): Boolean {
        if (signature.isEmpty() || signature.size > MAX_SIGNATURE_DER) return false
        if (deviceId.isEmpty() || nonce.isEmpty()) return false
        return try {
            val pub = parsePublicKey(idPubSpki)
            val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
            verifier.initVerify(pub)
            verifier.update(helloSignaturePayload(deviceId, nonce, ephSpki))
            verifier.verify(signature)
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------------- 会话密钥派生

    /**
     * 构造对称的握手摘要：两端把 (deviceId, nonce, eph, idPub) 按 (deviceId, nonce, eph) 字典序排序后
     * 依次写入，因此 A、B 两端算出的字节完全相同。
     */
    fun buildTranscript(
        idA: String, nonceA: String, ephA: ByteArray, idPubA: ByteArray,
        idB: String, nonceB: String, ephB: ByteArray, idPubB: ByteArray,
    ): ByteArray {
        val a = Entry(idA, nonceA, ephA, idPubA)
        val b = Entry(idB, nonceB, ephB, idPubB)
        val ordered = if (compareEntries(a, b) <= 0) listOf(a, b) else listOf(b, a)
        val out = ByteArrayOutputStream()
        out.write(DOMAIN_TRANSCRIPT.toByteArray(Charsets.UTF_8))
        for (e in ordered) {
            putLengthPrefixed(out, e.id.toByteArray(Charsets.UTF_8))
            putLengthPrefixed(out, e.nonce.toByteArray(Charsets.UTF_8))
            putLengthPrefixed(out, e.eph)
            putLengthPrefixed(out, e.idPub)
        }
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
     * 对端临时公钥非法时抛 [IllegalArgumentException]；调用方据此断开，不得降级。
     */
    fun deriveSession(
        local: EphemeralKeyPair,
        localDeviceId: String,
        localNonce: String,
        localIdPubSpki: ByteArray,
        peerDeviceId: String,
        peerNonce: String,
        peerEphSpki: ByteArray,
        peerIdPubSpki: ByteArray,
    ): SessionKeys {
        val shared = sharedSecret(local, peerEphSpki)
        val transcript = buildTranscript(
            localDeviceId, localNonce, local.publicKeySpki, localIdPubSpki,
            peerDeviceId, peerNonce, peerEphSpki, peerIdPubSpki,
        )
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

    private class Entry(val id: String, val nonce: String, val eph: ByteArray, val idPub: ByteArray)

    private fun compareEntries(a: Entry, b: Entry): Int {
        var c = a.id.compareTo(b.id)
        if (c != 0) return c
        c = a.nonce.compareTo(b.nonce)
        if (c != 0) return c
        return compareBytes(a.eph, b.eph)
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
