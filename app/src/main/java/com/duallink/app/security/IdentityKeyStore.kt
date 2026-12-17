package com.duallink.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.duallink.proto.HandshakeCrypto
import com.duallink.proto.IdentityKey
import com.duallink.proto.IdentityKeys
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * 本机长期身份密钥（协议 V3 / C 档加固，K-01 / K-02）。
 *
 * 存储：AndroidKeyStore 别名 [ALIAS]，EC P-256 密钥对，`PURPOSE_SIGN | PURPOSE_VERIFY`，
 * 摘要只允许 SHA-256，不要求用户认证（链路自动重连时无前台交互）。
 * 私钥由系统托管、**不可导出**：应用进程被读内存或备份带走也拿不到私钥本身，
 * 只能请求它对指定数据做 SHA256withECDSA 签名（`/hello` 的 `sig` 字段就是它签的）。
 *
 * 为什么不再用软件密钥：V3 的安全声明是「对端必须证明持有该 deviceId 绑定的身份私钥」，
 * 如果私钥能明文落盘，任何拿到应用数据的人都可冒充本机。因此 Keystore 不可用时不降级，
 * 直接返回 null 让上层拒连并落日志（修好 Keystore 后重启进程即恢复）。
 *
 * 密钥随应用卸载 / 清除数据一起消失；此时对端 TOFU 绑定的旧公钥不再匹配，
 * 按既有流程在本机首页点「解除绑定」后重新配对即可。
 */
object IdentityKeyStore {

    private const val TAG = "DualLink-Identity"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "duallink_identity_v1"

    @Volatile
    private var cached: IdentityKey? = null

    /**
     * 取本机身份密钥（首次调用时在 Android Keystore 里生成并持久化）。
     *
     * @return null = Keystore 不可用 / 密钥生成或读取失败（已落日志），调用方必须拒连，不得降级
     */
    fun get(): IdentityKey? {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val created = runCatching { loadOrCreate() }
                .onFailure { Log.w(TAG, "身份密钥不可用：${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
            if (created != null) {
                cached = created
                Log.i(
                    TAG,
                    "身份密钥就绪｜指纹 ${IdentityKeys.shortFingerprint(created.publicKeySpki)}（AndroidKeyStore P-256）"
                )
            }
            return created
        }
    }

    /** 仅用于排查 / 界面展示：本机身份密钥短指纹；不可用时返回 null。 */
    fun localShortFingerprint(): String? =
        get()?.let { IdentityKeys.shortFingerprint(it.publicKeySpki) }

    private fun loadOrCreate(): IdentityKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val entry = (ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry) ?: createKey()
        val pub = entry.certificate.publicKey.encoded
        // 生成时指定了 P-256；这里再校一次，避免 Keystore 里残留了别的曲线 / 坏公钥还继续用
        require(HandshakeCrypto.isValidPublicKey(pub)) { "Keystore 身份公钥不是合法的 P-256 公钥" }
        return KeystoreIdentityKey(pub, entry.privateKey)
    }

    private fun createKey(): KeyStore.PrivateKeyEntry {
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec(HandshakeCrypto.CURVE))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .build()
        kpg.initialize(spec)
        kpg.generateKeyPair()
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return ks.getEntry(ALIAS, null) as? KeyStore.PrivateKeyEntry
            ?: throw IllegalStateException("Keystore 生成后读不到别名 $ALIAS")
    }

    /** Keystore 私钥的 [IdentityKey] 适配：每次签名新建 Signature 实例（非线程共享）。 */
    private class KeystoreIdentityKey(
        override val publicKeySpki: ByteArray,
        private val privateKey: PrivateKey,
    ) : IdentityKey {
        override fun sign(data: ByteArray): ByteArray {
            val signer = Signature.getInstance(HandshakeCrypto.SIGNATURE_ALGORITHM)
            signer.initSign(privateKey)
            signer.update(data)
            return signer.sign()
        }
    }
}
