package chat.stoat.push

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Decrypts Web Push messages in both formats Stoat servers use: `aes128gcm` (RFC 8291) and the
 * older `aesgcm` draft, which every release up to at least 0.16.6 sends. Messages fit one record.
 */
object WebPushCrypto {
    private const val KEY_LENGTH = 65
    private const val HEADER_LENGTH = 16 + 4 + 1 + KEY_LENGTH

    fun decryptAes128Gcm(body: ByteArray, keys: KeyPair, auth: ByteArray): ByteArray? = runCatching {
        require(body.size > HEADER_LENGTH && body[20].toInt() == KEY_LENGTH)
        val salt = body.copyOfRange(0, 16)
        val sender = body.copyOfRange(21, HEADER_LENGTH)
        val receiver = encode(keys.public as ECPublicKey)
        val ikm = hkdf(auth, agree(keys, sender), "WebPush: info\u0000".toByteArray() + receiver + sender, 32)
        val plain = open(
            body.copyOfRange(HEADER_LENGTH, body.size),
            key = hkdf(salt, ikm, "Content-Encoding: aes128gcm\u0000".toByteArray(), 16),
            nonce = hkdf(salt, ikm, "Content-Encoding: nonce\u0000".toByteArray(), 12),
        )
        val end = plain.indexOfLast { it != 0.toByte() }
        require(end >= 0 && plain[end] == 2.toByte())
        plain.copyOfRange(0, end)
    }.getOrNull()

    fun decryptAesGcm(
        body: ByteArray,
        salt: ByteArray,
        sender: ByteArray,
        keys: KeyPair,
        auth: ByteArray,
    ): ByteArray? = runCatching {
        val receiver = encode(keys.public as ECPublicKey)
        val ikm = hkdf(auth, agree(keys, sender), "Content-Encoding: auth\u0000".toByteArray(), 32)
        val context = "P-256\u0000".toByteArray() + length(receiver) + receiver + length(sender) + sender
        val plain = open(
            body,
            key = hkdf(salt, ikm, "Content-Encoding: aesgcm\u0000".toByteArray() + context, 16),
            nonce = hkdf(salt, ikm, "Content-Encoding: nonce\u0000".toByteArray() + context, 12),
        )
        val padding = ((plain[0].toInt() and 0xff) shl 8) or (plain[1].toInt() and 0xff)
        plain.copyOfRange(2 + padding, plain.size)
    }.getOrNull()

    /** Uncompressed point, as used in push subscriptions. */
    fun encode(key: ECPublicKey): ByteArray {
        fun BigInteger.fixed() = toByteArray().let { raw ->
            ByteArray(32).also { out ->
                val size = minOf(raw.size, 32)
                raw.copyInto(out, 32 - size, raw.size - size)
            }
        }
        return byteArrayOf(4) + key.w.affineX.fixed() + key.w.affineY.fixed()
    }

    private fun agree(keys: KeyPair, sender: ByteArray): ByteArray =
        KeyAgreement.getInstance("ECDH").run {
            init(keys.private)
            doPhase(decode(sender), true)
            generateSecret()
        }

    private fun decode(raw: ByteArray): ECPublicKey {
        require(raw.size == KEY_LENGTH && raw[0] == 4.toByte())
        val curve = AlgorithmParameters.getInstance("EC")
            .apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
        val x = BigInteger(1, raw.copyOfRange(1, 33))
        val y = BigInteger(1, raw.copyOfRange(33, 65))
        // A point off the curve could be used to extract the private key.
        val p = (curve.curve.field as ECFieldFp).p
        require(x < p && y < p)
        require(y.modPow(BigInteger.valueOf(2), p) == (x.pow(3) + curve.curve.a * x + curve.curve.b).mod(p))
        return KeyFactory.getInstance("EC")
            .generatePublic(ECPublicKeySpec(ECPoint(x, y), curve)) as ECPublicKey
    }

    private fun open(body: ByteArray, key: ByteArray, nonce: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            doFinal(body)
        }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    // One block of output is enough for every length needed here.
    private fun hkdf(salt: ByteArray, ikm: ByteArray, info: ByteArray, size: Int): ByteArray =
        hmac(hmac(salt, ikm), info + 1).copyOf(size)

    private fun length(value: ByteArray): ByteArray =
        ByteBuffer.allocate(2).putShort(value.size.toShort()).array()
}
