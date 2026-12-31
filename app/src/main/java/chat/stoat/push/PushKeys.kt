package chat.stoat.push

import android.content.Context
import androidx.core.content.edit
import org.unifiedpush.android.connector.data.PublicKeySet
import org.unifiedpush.android.connector.keys.KeyManager
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Push message keys. Kept by the app because the library cannot read the older message format. */
class PushKeys(context: Context) : KeyManager {
    private val store = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private class Entry(val keys: KeyPair, val auth: ByteArray)

    private fun load(instance: String): Entry? = runCatching {
        val factory = KeyFactory.getInstance("EC")
        Entry(
            KeyPair(
                factory.generatePublic(X509EncodedKeySpec(read("$instance.public")!!)),
                factory.generatePrivate(PKCS8EncodedKeySpec(read("$instance.private")!!)),
            ),
            read("$instance.auth")!!,
        )
    }.getOrNull()

    private fun read(key: String) = store.getString(key, null)?.let(::decode)

    override fun generate(instance: String) {
        val keys = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
        val auth = ByteArray(16).also(SecureRandom()::nextBytes)
        store.edit(commit = true) {
            putString("$instance.public", encode(keys.public.encoded))
            putString("$instance.private", encode(keys.private.encoded))
            putString("$instance.auth", encode(auth))
        }
    }

    override fun getPublicKeySet(instance: String): PublicKeySet? = load(instance)?.let {
        PublicKeySet(encode(WebPushCrypto.encode(it.keys.public as ECPublicKey)), encode(it.auth))
    }

    override fun decrypt(instance: String, sealed: ByteArray): ByteArray? =
        load(instance)?.let { WebPushCrypto.decryptAes128Gcm(sealed, it.keys, it.auth) }

    fun decryptLegacy(instance: String, sealed: ByteArray, salt: ByteArray, sender: ByteArray): ByteArray? =
        load(instance)?.let { WebPushCrypto.decryptAesGcm(sealed, salt, sender, it.keys, it.auth) }

    override fun exists(instance: String): Boolean = load(instance) != null

    override fun delete(instance: String) = store.edit(commit = true) {
        listOf("public", "private", "auth").forEach { remove("$instance.$it") }
    }

    companion object {
        const val FILE = "push_keys"

        fun encode(value: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
        fun decode(value: String): ByteArray = Base64.getUrlDecoder().decode(value)
    }
}
