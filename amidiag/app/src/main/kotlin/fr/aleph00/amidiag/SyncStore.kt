package fr.aleph00.amidiag

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import fr.aleph00.amidiag.capture.Trip
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class SealedSettings(private val alias: String) {
    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keys.getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
    }

    fun seal(json: JSONObject): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        check(c.iv.size == 12)
        return Base64.encodeToString(c.iv + c.doFinal(json.toString().toByteArray()), Base64.NO_WRAP)
    }

    fun open(value: String): JSONObject {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return JSONObject(String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
    }
}

private object Credentials {
    private val storage = SealedSettings("amidiag-broker-v1")
    fun seal(b: Broker): String {
        val json = JSONObject().put("ssid", b.ssid).put("ip", b.ip).put("port", b.port)
            .put("tls", b.tls).put("user", b.user).put("password", b.password)
        b.devices.forEach { (sensor, idx) -> json.put(sensor.name, idx) }
        return storage.seal(json)
    }

    fun open(value: String): Broker {
        val json = storage.open(value)
        return Broker(json.getString("ssid"), json.getString("ip"), json.getInt("port"),
            json.getBoolean("tls"), json.getString("user"), json.getString("password"),
            Sensor.entries.filter { json.has(it.name) }.associateWith { json.getInt(it.name) })
    }
}

internal class SyncStore(context: Context) {
    internal val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    val enabled get() = prefs.getBoolean("enabled", false)
    val revision get() = prefs.getString("revision", null)
    val recap get() = prefs.getString("recap", null)
    val session get() = prefs.getString("session", null)
    val status get() = when {
        !enabled -> "MQTT désactivé"
        prefs.getString("status", null) == "État acquitté par le broker" ->
            "Ancien topic domoticz · renvoyer les dernières mesures sur $TOPIC"
        else -> prefs.getString("status", "En attente")!!
    }
    fun broker() = prefs.getString("broker", null)?.let(Credentials::open)
    private fun box() = Outbox(JSONObject(prefs.getString("latest", "{}")!!))

    // A v0.3 batch no longer contains a complete list of contributing sessions.
    // Protect all journals while a configured publication may still be outstanding.
    fun blocksCleanup(): Boolean = synchronized(lock) {
        if (!enabled && !prefs.getBoolean("pausedPending", prefs.contains("broker"))) return false
        val config = broker() ?: return enabled
        box().hasPending(config.devices)
    }

    fun configure(config: Broker?) = synchronized(lock) {
        val editor = prefs.edit().putBoolean("enabled", config != null)
            .putString("revision", UUID.randomUUID().toString())
        if (config != null) {
            editor.putBoolean("pausedPending", false).putString("broker", Credentials.seal(config))
            prepareResend(editor, config)
        } else editor.putBoolean("pausedPending", blocksCleanup())
        check(editor.commit())
    }

    fun resend() = synchronized(lock) {
        check(enabled)
        val editor = prefs.edit().putString("revision", UUID.randomUUID().toString())
        prepareResend(editor, checkNotNull(broker()))
        check(editor.commit())
    }

    private fun prepareResend(editor: android.content.SharedPreferences.Editor, config: Broker) {
        val box = box().apply { resend(config.devices) }
        editor.putString("latest", box.toString())
            .putString("status", if (!box.hasPending(config.devices)) "Aucune mesure à publier" else WAIT)
    }

    fun save(trip: Trip, partial: Boolean = false) = synchronized(lock) {
        val box = box().apply { save(trip, partial) }
        val prefix = if (partial) "Bilan partiel · dernier segment fermé\n" else ""
        val edit = prefs.edit().putString("latest", box.toString())
            .putString("session", trip.id).putString("recap", prefix + trip.recap())
        if (enabled) edit.putString("status", WAIT)
        check(edit.commit())
    }

    fun hasPending(config: Broker) = synchronized(lock) { box().hasPending(config.devices) }

    fun begin(rev: String?, config: Broker) = synchronized(lock) {
        check(enabled && revision == rev && !BluetoothCapture.running)
        val box = box()
        val pending = box.begin(config.devices)
        check(prefs.edit().putString("latest", box.toString()).commit())
        pending
    }

    fun ack(rev: String?, sensor: Sensor, idx: Int, reading: Reading) = synchronized(lock) {
        if (revision == rev) {
            val box = box().apply { acknowledge(sensor, idx, reading) }
            check(prefs.edit().putString("latest", box.toString()).commit())
        }
    }

    fun message(text: String) = prefs.edit().putString("status", text).apply()

    companion object {
        const val WAIT = "En attente du Wi-Fi domestique"
        private val lock = cleanupGate
    }
}
