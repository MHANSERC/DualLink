package com.duallink.proto

/**
 * 设备长期身份密钥（协议 V3）。
 *
 * 生产实现放在 Android Keystore（私钥不可导出，见 app 的 IdentityKeyStore，签名算法 SHA256withECDSA）；
 * core-proto 只依赖「公钥 SPKI + 签名」这个最小接口，JVM 单测用软件 EC 密钥即可覆盖。
 *
 * 身份公钥在 `/hello` 里随 `idPub` 字段明文发给对端，对端按 TOFU 绑定到 deviceId：
 * 首次见到这个 deviceId 时记下公钥指纹，之后必须一致，否则拒连（K-01 / K-02）。
 */
interface IdentityKey {

    /** X.509 SubjectPublicKeyInfo（DER）编码的 P-256 公钥。 */
    val publicKeySpki: ByteArray

    /** 对 [data] 做 SHA256withECDSA 签名，返回 ASN.1 DER 编码签名。 */
    fun sign(data: ByteArray): ByteArray
}

/** 身份公钥指纹工具（只用于展示 / 比对，不承担机密性）。 */
object IdentityKeys {

    /** 完整指纹：SHA-256(SPKI) 的 64 位小写十六进制。 */
    fun fingerprintHex(spki: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(spki)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    /** 日志 / 界面用短指纹：取完整指纹前 16 位。 */
    fun shortFingerprint(spki: ByteArray): String = fingerprintHex(spki).take(16)

    private const val HEX = "0123456789abcdef"
}
