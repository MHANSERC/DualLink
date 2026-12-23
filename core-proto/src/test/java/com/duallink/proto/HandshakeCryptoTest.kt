package com.duallink.proto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * 协议 V3 握手与密钥协商（C 档）单测：
 * - ECDH 对称性与绑定（换任一输入即换密钥）；
 * - HKDF-SHA256 标准向量（RFC 5869）；
 * - 公钥合法性校验（非法点 / 非 P-256 曲线 / 畸形输入）；
 * - 身份签名摘要与验签边界。
 */
class HandshakeCryptoTest {

    private val nonceA = "0123456789abcdef0123456789abcdef"
    private val nonceB = "fedcba9876543210fedcba9876543210"

    private fun newIdentity(): IdentityKey {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        return object : IdentityKey {
            override val publicKeySpki: ByteArray = kp.public.encoded
            override fun sign(data: ByteArray): ByteArray {
                val s = Signature.getInstance("SHA256withECDSA")
                s.initSign(kp.private)
                s.update(data)
                return s.sign()
            }
        }
    }

    private fun decodeB64(s: String): ByteArray = Base64.getDecoder().decode(s)

    // ---------------------------------------------------------------- HKDF

    @Test
    fun `HKDF-SHA256 符合 RFC 5869 测试向量 1`() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = byteArrayOf(
            0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a, 0x0b, 0x0c,
        )
        val info = byteArrayOf(
            0xf0.toByte(), 0xf1.toByte(), 0xf2.toByte(), 0xf3.toByte(), 0xf4.toByte(),
            0xf5.toByte(), 0xf6.toByte(), 0xf7.toByte(), 0xf8.toByte(), 0xf9.toByte(),
        )
        val okm = HandshakeCrypto.hkdfSha256(ikm, salt, info, 42)
        val expected = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        assertEquals(expected, okm.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `HKDF-SHA256 空 salt 与空 info 符合测试向量 3`() {
        val ikm = ByteArray(22) { 0x0b }
        val okm = HandshakeCrypto.hkdfSha256(ikm, ByteArray(0), ByteArray(0), 42)
        val expected = "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"
        assertEquals(expected, okm.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `HKDF 输出长度越界被拒`() {
        val ikm = ByteArray(32) { 1 }
        for (bad in listOf(0, -1, 255 * 32 + 1)) {
            try {
                HandshakeCrypto.hkdfSha256(ikm, ByteArray(0), ByteArray(0), bad)
                fail("length=$bad 应被拒绝")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("HKDF"))
            }
        }
    }

    // ---------------------------------------------------------------- 测试夹具（hello v5）

    private fun claims(
        deviceId: String,
        nonce: String,
        eph: HandshakeCrypto.EphemeralKeyPair,
        id: IdentityKey,
        role: String = "PRIMARY",
        enabled: Boolean = true,
        p2s: Boolean = true,
        s2p: Boolean = false,
        mEnabled: Boolean = false,
        mP2s: Boolean = false,
        mS2p: Boolean = true,
        caps: String = "notif,media",
        ts: Long = 1_700_000_000_000L,
        version: Int = HandshakeCrypto.HELLO_VERSION,
        ephSpki: ByteArray = eph.publicKeySpki,
        idPubSpki: ByteArray = id.publicKeySpki,
    ): HandshakeCrypto.HelloClaims = HandshakeCrypto.HelloClaims(
        version = version,
        deviceId = deviceId,
        nonce = nonce,
        ephSpki = ephSpki,
        idPubSpki = idPubSpki,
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

    // ---------------------------------------------------------------- ECDH 与派生

    @Test
    fun `两端各自推导出完全相同的会话密钥`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val cA = claims("device-A", nonceA, ephA, idA)
        val cB = claims("device-B", nonceB, ephB, idB)

        // 模拟真实流程：各自对自己的 hello 全部字段签名，对端验签通过后才派生
        val sigA = idA.sign(HandshakeCrypto.helloSignaturePayload(cA))
        val sigB = idB.sign(HandshakeCrypto.helloSignaturePayload(cB))
        assertTrue(HandshakeCrypto.verifyHelloSignature(cB, sigB))
        assertTrue(HandshakeCrypto.verifyHelloSignature(cA, sigA))

        val keysA = HandshakeCrypto.deriveSession(ephA, cA, cB)
        val keysB = HandshakeCrypto.deriveSession(ephB, cB, cA)
        assertTrue(keysA.matches(keysB))
        assertEquals(32, keysA.hmacKey.size)
        assertEquals(32, keysA.aeadKey.size)
        assertFalse(keysA.hmacKey.contentEquals(keysA.aeadKey))
    }

    @Test
    fun `换对端临时公钥即换会话密钥`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val ephC = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val cA = claims("device-A", nonceA, ephA, idA)

        val k1 = HandshakeCrypto.deriveSession(ephA, cA, claims("device-B", nonceB, ephB, idB))
        val k2 = HandshakeCrypto.deriveSession(ephA, cA, claims("device-B", nonceB, ephC, idB))
        assertFalse(k1.matches(k2))
    }

    @Test
    fun `握手摘要任一字段变化都会改变会话密钥`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val otherId = newIdentity()
        val cA = claims("device-A", nonceA, ephA, idA)
        val cB = claims("device-B", nonceB, ephB, idB)
        val base = HandshakeCrypto.deriveSession(ephA, cA, cB)
        val otherNonce = "00000000000000000000000000000001"
        val cases = listOf(
            "对端 nonce 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", otherNonce, ephB, idB),
            ),
            "本端 nonce 不同" to HandshakeCrypto.deriveSession(
                ephA, claims("device-A", otherNonce, ephA, idA), cB,
            ),
            "对端身份公钥不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, otherId),
            ),
            "本端身份公钥不同" to HandshakeCrypto.deriveSession(
                ephA, claims("device-A", nonceA, ephA, otherId), cB,
            ),
            "对端 deviceId 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-C", nonceB, ephB, idB),
            ),
            // hello v5：以下字段以前不在签名/摘要里，现在任一变化都必须换密钥
            "对端 role 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, role = "SECONDARY"),
            ),
            "对端 enabled 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, enabled = false),
            ),
            "对端 p2s 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, p2s = false),
            ),
            "对端 s2p 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, s2p = true),
            ),
            "对端 mEnabled 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, mEnabled = true),
            ),
            "对端 mP2s 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, mP2s = true),
            ),
            "对端 caps 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, caps = "notif"),
            ),
            "对端 ts 不同" to HandshakeCrypto.deriveSession(
                ephA, cA, claims("device-B", nonceB, ephB, idB, ts = 1_700_000_000_001L),
            ),
        )
        for ((name, k) in cases) {
            assertFalse("$name 时应换密钥", base.matches(k))
        }
    }

    @Test
    fun `握手摘要与参数传入顺序无关`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val cA = claims("device-A", nonceA, ephA, idA)
        val cB = claims("device-B", nonceB, ephB, idB)
        val t1 = HandshakeCrypto.buildTranscript(cA, cB)
        val t2 = HandshakeCrypto.buildTranscript(cB, cA)
        assertArrayEquals(t1, t2)
    }

    // ---------------------------------------------------------------- 公钥校验

    @Test
    fun `生成的临时公钥合法且每次不同`() {
        val a = HandshakeCrypto.generateEphemeral()
        val b = HandshakeCrypto.generateEphemeral()
        assertTrue(HandshakeCrypto.isValidPublicKey(a.publicKeySpki))
        assertTrue(HandshakeCrypto.isValidPublicKey(b.publicKeySpki))
        assertFalse(a.publicKeySpki.contentEquals(b.publicKeySpki))
        assertArrayEquals(a.publicKeySpki, decodeB64(a.publicKeyBase64))
    }

    @Test
    fun `畸形或非法公钥被拒`() {
        val good = HandshakeCrypto.generateEphemeral().publicKeySpki
        val tamperedPoint = good.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0x01).toByte() }
        val truncated = good.copyOf(good.size - 10)
        val oversize = ByteArray(HandshakeCrypto.MAX_PUBLIC_KEY_DER + 1)
        val cases = listOf(
            "空数组" to ByteArray(0),
            "随机字节" to ByteArray(80) { it.toByte() },
            "截断的公钥" to truncated,
            "曲线点校验失败" to tamperedPoint,
            "超长输入" to oversize,
        )
        for ((name, bad) in cases) {
            assertFalse("$name 应判非法", HandshakeCrypto.isValidPublicKey(bad))
            try {
                HandshakeCrypto.parsePublicKey(bad)
                fail("$name 应抛 IllegalArgumentException")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.isNotEmpty())
            }
        }
        assertFalse(HandshakeCrypto.isValidPublicKey(null))
    }

    @Test
    fun `非 P-256 曲线公钥被拒`() {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp384r1"))
        val p384 = kpg.generateKeyPair().public.encoded
        assertFalse(HandshakeCrypto.isValidPublicKey(p384))
        try {
            HandshakeCrypto.parsePublicKey(p384)
            fail("P-384 公钥应被拒")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("P-256"))
        }
    }

    @Test
    fun `派生会话时遇到非法对端临时公钥抛异常`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val cA = claims("device-A", nonceA, ephA, idA)
        val badB = claims("device-B", nonceB, ephB, idB, ephSpki = ByteArray(32))
        try {
            HandshakeCrypto.deriveSession(ephA, cA, badB)
            fail("非法公钥应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("公钥"))
        }
    }

    @Test
    fun `派生会话要求本端声明临时公钥与实际密钥一致`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephOther = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val mismatchedLocal = claims("device-A", nonceA, ephA, idA, ephSpki = ephOther.publicKeySpki)
        try {
            HandshakeCrypto.deriveSession(ephA, mismatchedLocal, claims("device-B", nonceB, ephB, idB))
            fail("本端声明与密钥不一致应被拒")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("临时公钥"))
        }
    }

    // ---------------------------------------------------------------- 身份签名

    @Test
    fun `身份签名验签成功`() {
        val idA = newIdentity()
        val eph = HandshakeCrypto.generateEphemeral()
        val c = claims("device-A", nonceA, eph, idA)
        val sig = idA.sign(HandshakeCrypto.helloSignaturePayload(c))
        assertTrue(HandshakeCrypto.verifyHelloSignature(c, sig))
    }

    @Test
    fun `签名字段或临时公钥被改即验签失败`() {
        val idA = newIdentity()
        val idOther = newIdentity()
        val eph = HandshakeCrypto.generateEphemeral()
        val ephOther = HandshakeCrypto.generateEphemeral()
        val base = claims("device-A", nonceA, eph, idA)
        val sig = idA.sign(HandshakeCrypto.helloSignaturePayload(base))
        val tamperedSig = sig.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0xFF).toByte() }

        val cases = listOf(
            "deviceId 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-X", nonceA, eph, idA), sig,
            ),
            "nonce 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceB, eph, idA), sig,
            ),
            "eph 被换成别人的" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, ephSpki = ephOther.publicKeySpki), sig,
            ),
            "用另一把身份公钥验签" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idOther), sig,
            ),
            // hello v5 新增覆盖的字段：改任一字段也应验签失败
            "role 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, role = "SECONDARY"), sig,
            ),
            "enabled 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, enabled = false), sig,
            ),
            "p2s 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, p2s = false), sig,
            ),
            "s2p 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, s2p = true), sig,
            ),
            "mEnabled 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, mEnabled = true), sig,
            ),
            "mP2s 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, mP2s = true), sig,
            ),
            "mS2p 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, mS2p = false), sig,
            ),
            "caps 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, caps = "notif"), sig,
            ),
            "ts 被改" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, ts = 1_700_000_000_001L), sig,
            ),
            "签名被篡改" to HandshakeCrypto.verifyHelloSignature(base, tamperedSig),
            "空签名" to HandshakeCrypto.verifyHelloSignature(base, ByteArray(0)),
            "旧版握手版本 v3 被拒" to HandshakeCrypto.verifyHelloSignature(
                claims("device-A", nonceA, eph, idA, version = 3), sig,
            ),
            "非法身份公钥" to HandshakeCrypto.verifyHelloSignature(
                HandshakeCrypto.HelloClaims(
                    HandshakeCrypto.HELLO_VERSION, "device-A", nonceA, eph.publicKeySpki,
                    ByteArray(40), "PRIMARY", true, true, false, false, false, true, "notif,media",
                    1_700_000_000_000L,
                ),
                sig,
            ),
        )
        for ((name, ok) in cases) {
            assertFalse("$name 应验签失败", ok)
        }
    }

    @Test
    fun `签名摘要带长度前缀不会拼接歧义`() {
        val eph = HandshakeCrypto.generateEphemeral()
        val id = newIdentity()
        val p1 = HandshakeCrypto.helloSignaturePayload(claims("ab", "c", eph, id))
        val p2 = HandshakeCrypto.helloSignaturePayload(claims("a", "bc", eph, id))
        assertFalse(p1.contentEquals(p2))
        val p3 = HandshakeCrypto.helloSignaturePayload(claims("device-A", nonceA, eph, id))
        val p4 = HandshakeCrypto.helloSignaturePayload(
            claims("device-A", nonceA, eph, id, ephSpki = byteArrayOf(1)),
        )
        assertFalse(p3.contentEquals(p4))
    }

    // ---------------------------------------------------------------- hello JSON 编解码

    @Test
    fun `hello 编解码往返且字段齐全`() {
        val eph = HandshakeCrypto.generateEphemeral()
        val id = newIdentity()
        val c = claims("device-A", nonceA, eph, id, role = "SECONDARY", s2p = true, mEnabled = true, mP2s = true)
        val sig = id.sign(HandshakeCrypto.helloSignaturePayload(c))
        val json = HandshakeCrypto.encodeHelloJson(c, sig)
        val parsed = HandshakeCrypto.parseHelloJson(json)!!
        val p = parsed.claims
        assertEquals(HandshakeCrypto.HELLO_VERSION, p.version)
        assertEquals("device-A", p.deviceId)
        assertEquals(nonceA, p.nonce)
        assertArrayEquals(eph.publicKeySpki, p.ephSpki)
        assertArrayEquals(id.publicKeySpki, p.idPubSpki)
        assertEquals("SECONDARY", p.role)
        assertTrue(p.enabled)
        assertTrue(p.p2s)
        assertTrue(p.s2p)
        assertTrue(p.mEnabled)
        assertTrue(p.mP2s)
        assertTrue(p.mS2p)
        assertEquals("notif,media", p.caps)
        assertEquals(1_700_000_000_000L, p.ts)
        assertArrayEquals(sig, parsed.signature)
        assertTrue(HandshakeCrypto.verifyHelloSignature(p, parsed.signature))
    }

    @Test
    fun `hello 缺字段或类型非法被判解析失败`() {
        val eph = HandshakeCrypto.generateEphemeral()
        val id = newIdentity()
        val c = claims("device-A", nonceA, eph, id)
        val json = HandshakeCrypto.encodeHelloJson(c, ByteArray(0))
        // 布尔字段被改类型：连解析都不接受（不静默取默认值）
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloJson(json.replace("\"p2s\":true", "\"p2s\":\"yes\"")))
        // 缺字段
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloJson("{\"v\":4}"))
        // 非 JSON / 空串
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloJson(""))
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloJson("not json"))
    }

    @Test
    fun `旧版 hello 缺少 v4 字段无法解析`() {
        // 旧版 RC3 的 /hello 没有 mP2s / ts 等 v4 严格字段 → 解析直接 null
        val legacy = "{\"v\":3,\"deviceId\":\"device-A\",\"nonce\":\"$nonceA\",\"eph\":\"\",\"idPub\":\"\",\"sig\":\"\",\"role\":\"PRIMARY\",\"enabled\":true,\"p2s\":true,\"s2p\":false,\"mEnabled\":false,\"caps\":\"notif,media\",\"ts\":1}"
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloJson(legacy))
    }

    // ---------------------------------------------------------------- hello v5 明文信封

    @Test
    fun `hello 信封只含版本与随机值且可往返`() {
        val eph = HandshakeCrypto.generateEphemeral()
        val json = HandshakeCrypto.encodeHelloEnvelope(HandshakeCrypto.HELLO_VERSION, nonceA, eph.publicKeySpki)
        // 明文信封不含任何稳定标识或配置字段
        for (field in listOf("deviceId", "idPub", "sig", "role", "enabled", "p2s", "caps", "ts")) {
            assertFalse("明文信封不应包含 $field", json.contains("\"$field\""))
        }
        val env = HandshakeCrypto.parseHelloEnvelope(json)!!
        assertEquals(HandshakeCrypto.HELLO_VERSION, env.version)
        assertEquals(nonceA, env.nonce)
        assertArrayEquals(eph.publicKeySpki, env.ephSpki)
    }

    @Test
    fun `hello 信封缺字段或非法类型被拒`() {
        val eph = HandshakeCrypto.generateEphemeral()
        val json = HandshakeCrypto.encodeHelloEnvelope(HandshakeCrypto.HELLO_VERSION, nonceA, eph.publicKeySpki)
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloEnvelope("{\"v\":5,\"nonce\":\"$nonceA\"}"))
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloEnvelope(json.replace("\"eph\":", "\"ephX\":")))
        org.junit.Assert.assertNull(HandshakeCrypto.parseHelloEnvelope(""))
    }

    @Test
    fun `两端信封密钥一致且随 nonce 或临时公钥变化`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val ephC = HandshakeCrypto.generateEphemeral()
        val kA = HandshakeCrypto.deriveEnvelopeKeys(ephA, nonceA, nonceB, ephB.publicKeySpki)
        val kB = HandshakeCrypto.deriveEnvelopeKeys(ephB, nonceB, nonceA, ephA.publicKeySpki)
        assertTrue(kA.matches(kB))
        val otherNonce = "00000000000000000000000000000001"
        val cases = listOf(
            "对端 nonce 不同" to HandshakeCrypto.deriveEnvelopeKeys(ephA, nonceA, otherNonce, ephB.publicKeySpki),
            "对端临时公钥不同" to HandshakeCrypto.deriveEnvelopeKeys(ephA, nonceA, nonceB, ephC.publicKeySpki),
        )
        for ((name, k) in cases) assertFalse("$name 时应换信封密钥", kA.matches(k))
        // 信封密钥与最终会话密钥使用不同 HKDF info，不能互相替代
        val cA = claims("device-A", nonceA, ephA, newIdentity())
        val cB = claims("device-B", nonceB, ephB, newIdentity())
        val finalKeys = HandshakeCrypto.deriveSession(ephA, cA, cB)
        assertFalse(kA.matches(finalKeys))
    }

    @Test
    fun `信封密钥派生的对端公钥非法时抛异常`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        try {
            HandshakeCrypto.deriveEnvelopeKeys(ephA, nonceA, nonceB, ByteArray(32))
            fail("非法临时公钥应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("公钥"))
        }
    }

    // ---------------------------------------------------------------- 指纹

    @Test
    fun `身份公钥指纹稳定且区分不同密钥`() {
        val idA = newIdentity()
        val idB = newIdentity()
        val fa = IdentityKeys.fingerprintHex(idA.publicKeySpki)
        val fb = IdentityKeys.fingerprintHex(idB.publicKeySpki)
        assertEquals(64, fa.length)
        assertEquals(fa, IdentityKeys.fingerprintHex(idA.publicKeySpki))
        assertNotEquals(fa, fb)
        assertEquals(fa.take(16), IdentityKeys.shortFingerprint(idA.publicKeySpki))
        assertEquals(16, IdentityKeys.shortFingerprint(idA.publicKeySpki).length)
    }
}
