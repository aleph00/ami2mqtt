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

/** Latest value per sensor. A late PUBACK never acknowledges a newer observation. */
internal class Outbox(private val state: JSONObject = JSONObject()) {
    fun update(values: Map<Sensor, Reading>) {
        values.forEach { (sensor, reading) -> state.put(sensor.name, reading.json()) }
    }

    fun pending(devices: Map<Sensor, Int>): Map<Sensor, Reading> = buildMap {
        for (sensor in devices.keys) {
            val item = state.optJSONObject(sensor.name) ?: continue
            if (!item.optBoolean("ack")) put(sensor, Reading.read(item))
        }
    }

    fun acknowledge(sensor: Sensor, sent: Reading) {
        val item = state.optJSONObject(sensor.name) ?: return
        if (Reading.read(item) == sent) item.put("ack", true)
    }

    fun resend() {
        Sensor.entries.forEach { state.optJSONObject(it.name)?.remove("ack") }
    }

    override fun toString() = state.toString()
}

private object Credentials {
    private const val alias = "amidiag-broker-v1"
    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keys.getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance("AES", "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
    }

    fun seal(b: Broker): String {
        val json = JSONObject().put("ssid", b.ssid).put("ip", b.ip).put("port", b.port)
            .put("tls", b.tls).put("user", b.user).put("password", b.password)
        b.devices.forEach { (sensor, idx) -> json.put(sensor.name, idx) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        check(c.iv.size == 12)
        return Base64.encodeToString(c.iv + c.doFinal(json.toString().toByteArray()), Base64.NO_WRAP)
    }

    fun open(value: String): Broker {
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val json = JSONObject(String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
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

    fun configure(config: Broker?) = synchronized(lock) {
        val editor = prefs.edit().putBoolean("enabled", config != null)
            .putString("revision", UUID.randomUUID().toString())
        if (config != null) {
            editor.putString("broker", Credentials.seal(config))
            prepareResend(editor, config)
        }
        check(editor.commit())
    }

    fun resend() = synchronized(lock) {
        check(enabled)
        val editor = prefs.edit().putString("revision", UUID.randomUUID().toString())
        prepareResend(editor, checkNotNull(broker()))
        check(editor.commit())
    }

    private fun prepareResend(editor: android.content.SharedPreferences.Editor, config: Broker) {
        val box = box().apply { resend() }
        editor.putString("latest", box.toString())
            .putString("status", if (box.pending(config.devices).isEmpty()) "Aucune mesure à publier" else WAIT)
    }

    fun save(trip: Trip, partial: Boolean = false) = synchronized(lock) {
        val box = box().apply { update(trip.readings()) }
        val prefix = if (partial) "Bilan partiel · dernier segment fermé\n" else ""
        val edit = prefs.edit().putString("latest", box.toString())
            .putString("session", trip.id).putString("recap", prefix + trip.recap())
        if (enabled) edit.putString("status", WAIT)
        check(edit.commit())
    }

    fun pending(config: Broker) = synchronized(lock) { box().pending(config.devices) }

    fun ack(rev: String?, sensor: Sensor, reading: Reading) = synchronized(lock) {
        if (revision == rev) {
            val box = box().apply { acknowledge(sensor, reading) }
            check(prefs.edit().putString("latest", box.toString()).commit())
        }
    }

    fun message(text: String) = prefs.edit().putString("status", text).apply()

    companion object {
        const val WAIT = "En attente du Wi-Fi domestique"
        private val lock = Any()
    }
}
