package cn.com.zhangfuxing.filehub.desktop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

class LoginKeyCryptoTest {

    @Test
    fun generatedKeySignsChallengeVerifiableWithUploadedPublicKey() {
        val generated = LoginKeyCrypto.generate()
        val challengeId = "challenge-123"
        val challenge = "random-challenge-value"
        val signatureBase64 = LoginKeyCrypto.sign(generated.privateKeyPkcs8, challengeId, challenge)

        val publicKey = KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64.getDecoder().decode(generated.publicKeyBase64))
        )
        val verifier = Signature.getInstance(KEY_SIGNATURE_ALGORITHM)
        verifier.initVerify(publicKey)
        verifier.update("$KEY_LOGIN_DOMAIN\n$challengeId\n$challenge".toByteArray(StandardCharsets.UTF_8))
        assertTrue(verifier.verify(Base64.getDecoder().decode(signatureBase64)))
        assertEquals(generated.fingerprint, LoginKeyCrypto.fingerprint(generated.publicKeyBase64))
    }
}