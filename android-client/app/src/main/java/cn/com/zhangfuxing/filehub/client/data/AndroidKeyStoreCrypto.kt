package cn.com.zhangfuxing.filehub.client.data

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_LOGIN_DOMAIN = "file-hub-key-login-v1"
private const val KEY_SIGNATURE_ALGORITHM = "SHA256withECDSA"

data class GeneratedAndroidKey(
    val alias: String,
    val publicKeyBase64: String,
    val fingerprint: String
)

/**
 * Android 端登录密钥工具：在 Android Keystore 中生成不可导出的 ECDSA P-256 私钥，
 * 仅把 X.509 SPKI 公钥上传到服务端，登录时用 Keystore 内的私钥对挑战做 SHA256withECDSA 签名。
 */
object AndroidKeyStoreCrypto {

    /**
     * 每次绑定生成新的别名（带时间戳），确保 API 上传失败时不会破坏本机已有的旧密钥；
     * 新密钥绑定成功后再清理旧别名。
     */
    fun newAliasFor(normalizedServerUrl: String, username: String): String {
        val digest = sha256Hex("$normalizedServerUrl|$username".toByteArray(StandardCharsets.UTF_8))
        return "file_hub_login_${digest.take(16)}_${System.currentTimeMillis()}"
    }

    fun generate(alias: String): GeneratedAndroidKey {
        val keyStore = keyStore()
        if (keyStore.containsAlias(alias)) {
            keyStore.deleteEntry(alias)
        }
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .build()
        generator.initialize(spec)
        generator.generateKeyPair()
        val publicKey = keyStore.getCertificate(alias)?.publicKey
            ?: throw IllegalStateException("生成登录密钥失败：Keystore 未返回公钥")
        val publicBytes = publicKey.encoded
        return GeneratedAndroidKey(
            alias = alias,
            publicKeyBase64 = Base64.encodeToString(publicBytes, Base64.NO_WRAP),
            fingerprint = sha256Hex(publicBytes)
        )
    }

    fun sign(alias: String, challengeId: String, challenge: String): String {
        val keyStore = keyStore()
        if (!keyStore.containsAlias(alias)) {
            throw IllegalStateException("本机登录密钥已丢失，请使用密码登录后在「登录密钥」中重新绑定")
        }
        val privateKey = keyStore.getKey(alias, null) as? PrivateKey
            ?: throw IllegalStateException("本机登录密钥不可用，请使用密码登录后重新绑定")
        val payload = "$KEY_LOGIN_DOMAIN\n$challengeId\n$challenge".toByteArray(StandardCharsets.UTF_8)
        val signer = Signature.getInstance(KEY_SIGNATURE_ALGORITHM)
        signer.initSign(privateKey)
        signer.update(payload)
        return Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
    }

    fun delete(alias: String) {
        runCatching {
            val keyStore = keyStore()
            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias)
            }
        }
    }

    fun defaultDeviceName(): String {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val name = when {
            model.isBlank() -> manufacturer
            manufacturer.isBlank() || model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }.trim().take(64)
        return name.ifBlank { "Android 设备" }
    }

    private fun keyStore(): KeyStore {
        return KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
    }

    private fun sha256Hex(data: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(data)
            .joinToString("") { "%02x".format(it) }
    }
}