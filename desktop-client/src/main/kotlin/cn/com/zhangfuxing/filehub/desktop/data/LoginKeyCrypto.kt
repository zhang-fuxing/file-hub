package cn.com.zhangfuxing.filehub.desktop.data

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.HexFormat

const val KEY_LOGIN_DOMAIN = "file-hub-key-login-v1"
const val KEY_ALGORITHM = "EC-P256-SHA256"
const val KEY_SIGNATURE_ALGORITHM = "SHA256withECDSA"

data class GeneratedLoginKey(
    val privateKeyPkcs8: String,
    val publicKeyBase64: String,
    val fingerprint: String
)

/**
 * 桌面端登录密钥工具：生成 ECDSA P-256 密钥对，并按服务端约定格式签名登录挑战。
 * 私钥以 PKCS#8 Base64 形式保存在本机 settings.json 中，不会上传到服务端。
 */
object LoginKeyCrypto {

    fun generate(): GeneratedLoginKey {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val privateBytes = pair.private.encoded
        val publicBytes = pair.public.encoded
        return GeneratedLoginKey(
            privateKeyPkcs8 = Base64.getEncoder().encodeToString(privateBytes),
            publicKeyBase64 = Base64.getEncoder().encodeToString(publicBytes),
            fingerprint = sha256Hex(publicBytes)
        )
    }

    fun sign(privateKeyPkcs8: String, challengeId: String, challenge: String): String {
        val keyBytes = Base64.getDecoder().decode(privateKeyPkcs8)
        val privateKey: PrivateKey = KeyFactory.getInstance("EC")
            .generatePrivate(PKCS8EncodedKeySpec(keyBytes))
        val payload = "$KEY_LOGIN_DOMAIN\n$challengeId\n$challenge".toByteArray(StandardCharsets.UTF_8)
        val signer = Signature.getInstance(KEY_SIGNATURE_ALGORITHM)
        signer.initSign(privateKey)
        signer.update(payload)
        return Base64.getEncoder().encodeToString(signer.sign())
    }

    fun fingerprint(publicKeyBase64: String): String =
        sha256Hex(Base64.getDecoder().decode(publicKeyBase64))

    fun defaultDeviceName(): String {
        val name = (System.getenv("COMPUTERNAME")
            ?: System.getenv("HOSTNAME")
            ?: System.getProperty("os.name")
            ?: "桌面设备").trim().take(64)
        return name.ifBlank { "桌面设备" }
    }

    private fun sha256Hex(data: ByteArray): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data))
}