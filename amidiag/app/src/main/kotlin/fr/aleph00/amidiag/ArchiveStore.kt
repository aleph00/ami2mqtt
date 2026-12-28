package fr.aleph00.amidiag

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.util.UUID

private const val KEY_ALIAS = "amidiag-sftp-identity-v1"

@Synchronized
internal fun phoneKey(): PhoneIdentity {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val key = store.getKey(KEY_ALIAS, null) as? PrivateKey
    if (key != null) return PhoneIdentity(KeyPair(store.getCertificate(KEY_ALIAS).publicKey, key))
    val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
        .setKeySize(3072)
        .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
        .build()
    val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
    generator.initialize(spec)
    return PhoneIdentity(generator.generateKeyPair())
}

internal class ArchiveStore(context: Context) {
    val prefs = context.getSharedPreferences("sftp", Context.MODE_PRIVATE)
    private val storage = SealedSettings("amidiag-sftp-config-v1")
    val enabled get() = prefs.getBoolean("enabled", false)
    val version get() = prefs.getString("revision", null)
    val status get() = if (enabled) prefs.getString("status", "En attente")!! else "Désactivé"
    fun message(text: String) = prefs.edit().putString("status", text).apply()

    fun config(): ArchiveConfig? = prefs.getString("config", null)?.let {
        val json = storage.open(it)
        ArchiveConfig(json.getString("ssid"), json.getString("ip"), json.getInt("port"),
            json.getString("user"), json.getString("directory"), json.getString("device"),
            json.getString("fingerprint"), json.getBoolean("rsa"))
    }

    fun save(config: ArchiveConfig?) {
        val edit = prefs.edit().putBoolean("enabled", config != null)
            .putString("revision", UUID.randomUUID().toString())
        if (config != null) {
            phoneKey()
            val json = JSONObject().put("ssid", config.ssid).put("ip", config.ip).put("port", config.port)
                .put("user", config.user).put("directory", config.directory).put("device", config.device)
                .put("fingerprint", config.fingerprint).put("rsa", config.rsaHost)
            edit.putString("config", storage.seal(json)).putString("status", "En attente du Wi-Fi")
                .putBoolean("check", true)
        }
        synchronized(cleanupGate) { check(edit.commit()) }
    }
}
