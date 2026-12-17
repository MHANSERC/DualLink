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

    // ---------------------------------------------------------------- ECDH 与派生

    @Test
    fun `两端各自推导出完全相同的会话密钥`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()

        // 模拟真实流程：各自对自己的 hello 摘要签名，对端验签通过后才派生
        val sigA = idA.sign(HandshakeCrypto.helloSignaturePayload("device-A", nonceA, ephA.publicKeySpki))
        val sigB = idB.sign(HandshakeCrypto.helloSignaturePayload("device-B", nonceB, ephB.publicKeySpki))
        assertTrue(HandshakeCrypto.verifyHelloSignature(idB.publicKeySpki, "device-B", nonceB, ephB.publicKeySpki, sigB))
        assertTrue(HandshakeCrypto.verifyHelloSignature(idA.publicKeySpki, "device-A", nonceA, ephA.publicKeySpki, sigA))

        val keysA = HandshakeCrypto.deriveSession(
            local = ephA,
            localDeviceId = "device-A", localNonce = nonceA, localIdPubSpki = idA.publicKeySpki,
            peerDeviceId = "device-B", peerNonce = nonceB, peerEphSpki = ephB.publicKeySpki,
            peerIdPubSpki = idB.publicKeySpki,
        )
        val keysB = HandshakeCrypto.deriveSession(
            local = ephB,
            localDeviceId = "device-B", localNonce = nonceB, localIdPubSpki = idB.publicKeySpki,
            peerDeviceId = "device-A", peerNonce = nonceA, peerEphSpki = ephA.publicKeySpki,
            peerIdPubSpki = idA.publicKeySpki,
        )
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

        val k1 = HandshakeCrypto.deriveSession(
            ephA, "device-A", nonceA, idA.publicKeySpki,
            "device-B", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
        )
        val k2 = HandshakeCrypto.deriveSession(
            ephA, "device-A", nonceA, idA.publicKeySpki,
            "device-B", nonceB, ephC.publicKeySpki, idB.publicKeySpki,
        )
        assertFalse(k1.matches(k2))
    }

    @Test
    fun `握手摘要任一字段变化都会改变会话密钥`() {
        val ephA = HandshakeCrypto.generateEphemeral()
        val ephB = HandshakeCrypto.generateEphemeral()
        val idA = newIdentity()
        val idB = newIdentity()
        val base = HandshakeCrypto.deriveSession(
            ephA, "device-A", nonceA, idA.publicKeySpki,
            "device-B", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
        )
        val otherNonce = "00000000000000000000000000000001"
        val otherIdB = newIdentity()
        val cases = listOf(
            "对端 nonce 不同" to HandshakeCrypto.deriveSession(
                ephA, "device-A", nonceA, idA.publicKeySpki,
                "device-B", otherNonce, ephB.publicKeySpki, idB.publicKeySpki,
            ),
            "本端 nonce 不同" to HandshakeCrypto.deriveSession(
                ephA, "device-A", otherNonce, idA.publicKeySpki,
                "device-B", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
            ),
            "对端身份公钥不同" to HandshakeCrypto.deriveSession(
                ephA, "device-A", nonceA, idA.publicKeySpki,
                "device-B", nonceB, ephB.publicKeySpki, otherIdB.publicKeySpki,
            ),
            "本端身份公钥不同" to HandshakeCrypto.deriveSession(
                ephA, "device-A", nonceA, otherIdB.publicKeySpki,
                "device-B", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
            ),
            "对端 deviceId 不同" to HandshakeCrypto.deriveSession(
                ephA, "device-A", nonceA, idA.publicKeySpki,
                "device-C", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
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
        val t1 = HandshakeCrypto.buildTranscript(
            "device-A", nonceA, ephA.publicKeySpki, idA.publicKeySpki,
            "device-B", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
        )
        val t2 = HandshakeCrypto.buildTranscript(
            "device-B", nonceB, ephB.publicKeySpki, idB.publicKeySpki,
            "device-A", nonceA, ephA.publicKeySpki, idA.publicKeySpki,
        )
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
        // Base64 与 SPKI 一致，可往返解码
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
        val idA = newIdentity()
        val idB = newIdentity()
        try {
            HandshakeCrypto.deriveSession(
                ephA, "device-A", nonceA, idA.publicKeySpki,
                "device-B", nonceB, ByteArray(32), idB.publicKeySpki,
            )
            fail("非法公钥应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("公钥"))
        }
    }

    // ---------------------------------------------------------------- 身份签名

    @Test
    fun `身份签名验签成功`() {
        val idA = newIdentity()
        val eph = HandshakeCrypto.generateEphemeral()
        val payload = HandshakeCrypto.helloSignaturePayload("device-A", nonceA, eph.publicKeySpki)
        val sig = idA.sign(payload)
        assertTrue(HandshakeCrypto.verifyHelloSignature(idA.publicKeySpki, "device-A", nonceA, eph.publicKeySpki, sig))
    }

    @Test
    fun `签名字段或临时公钥被改即验签失败`() {
        val idA = newIdentity()
        val idOther = newIdentity()
        val eph = HandshakeCrypto.generateEphemeral()
        val ephOther = HandshakeCrypto.generateEphemeral()
        val sig = idA.sign(HandshakeCrypto.helloSignaturePayload("device-A", nonceA, eph.publicKeySpki))

        val cases = listOf(
            "deviceId 被改" to HandshakeCrypto.verifyHelloSignature(idA.publicKeySpki, "device-X", nonceA, eph.publicKeySpki, sig),
            "nonce 被改" to HandshakeCrypto.verifyHelloSignature(idA.publicKeySpki, "device-A", nonceB, eph.publicKeySpki, sig),
            "eph 被换成别人的" to HandshakeCrypto.verifyHelloSignature(idA.publicKeySpki, "device-A", nonceA, ephOther.publicKeySpki, sig),
            "用另一把身份公钥验签" to HandshakeCrypto.verifyHelloSignature(idOther.publicKeySpki, "device-A", nonceA, eph.publicKeySpki, sig),
            "签名被篡改" to HandshakeCrypto.verifyHelloSignature(
                idA.publicKeySpki, "device-A", nonceA, eph.publicKeySpki,
                sig.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0xFF).toByte() },
            ),
            "空签名" to HandshakeCrypto.verifyHelloSignature(idA.publicKeySpki, "device-A", nonceA, eph.publicKeySpki, ByteArray(0)),
            "非法身份公钥" to HandshakeCrypto.verifyHelloSignature(ByteArray(40), "device-A", nonceA, eph.publicKeySpki, sig),
        )
        for ((name, ok) in cases) {
            assertFalse("$name 应验签失败", ok)
        }
    }

    @Test
    fun `签名摘要带长度前缀不会拼接歧义`() {
        val eph = ByteArray(0)
        val p1 = HandshakeCrypto.helloSignaturePayload("ab", "c", eph)
        val p2 = HandshakeCrypto.helloSignaturePayload("a", "bc", eph)
        assertFalse(p1.contentEquals(p2))
        val p3 = HandshakeCrypto.helloSignaturePayload("device-A", nonceA, eph)
        val p4 = HandshakeCrypto.helloSignaturePayload("device-A", nonceA, byteArrayOf(1))
        assertFalse(p3.contentEquals(p4))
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
