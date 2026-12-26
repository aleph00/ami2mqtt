package fr.aleph00.amidiag

import android.content.ClipData
import android.content.ClipboardManager
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import java.util.UUID
import kotlin.concurrent.thread

class ArchiveSettings : WifiSettings() {
    private val store by lazy { ArchiveStore(this) }
    private lateinit var status: TextView
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        status.text = store.status
    }

    override fun onStart() {
        super.onStart()
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        status.text = store.status
    }

    override fun onStop() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        label("Archivage SFTP", 24)
        status = label(store.status)
        val old = runCatching { store.config() }.getOrElse {
            label("Configuration illisible · ressaisir les paramètres")
            null
        }
        val enabled = CheckBox(this).apply {
            setText(R.string.archive_enable)
            isChecked = store.enabled
            form.addView(this)
        }
        label("Tous les trajets locaux, y compris les anciens et les captures interrompues, seront copiés sur le serveur. Les originaux restent sur le téléphone. MQTT est indépendant.")
        if (store.enabled) button("Réessayer avec les réglages enregistrés") {
            store.prefs.edit().putBoolean("check", true).putString("status", "Nouvel essai planifié · attente du Wi-Fi").apply()
            scheduleArchive()
            Toast.makeText(this, "Archivage planifié", Toast.LENGTH_SHORT).show()
        }
        val ssid = field("Wi-Fi autorisé · nom exact (SSID)", old?.ssid.orEmpty())
        wifiPermissions()
        label("Serveur SSH", 20)
        val ip = field("Adresse IPv4 privée", old?.ip.orEmpty())
        val port = field("Port SSH", (old?.port ?: 22).toString(), true)
        val user = field("Compte SFTP", old?.user.orEmpty())
        val directory = field("Dossier existant · chemin absolu", old?.directory.orEmpty())
        val device = field("Sous-dossier propre à ce téléphone", old?.device ?: "ami-" + UUID.randomUUID().toString().take(10))
        label("Clé du serveur", 20)
        label("Relever l’empreinte sur le serveur avec ssh-keygen -lf /etc/ssh/ssh_host_ecdsa_key.pub. Copier uniquement le champ SHA256. Pour RSA, utiliser ssh_host_rsa_key.pub.")
        val rsa = CheckBox(this).apply {
            setText(R.string.archive_rsa)
            isChecked = old?.rsaHost == true
            form.addView(this)
        }
        val pin = field("Empreinte SHA256 de la clé d’hôte", old?.fingerprint.orEmpty())
        label("Clé du téléphone", 20)
        label("Ajouter la clé publique à authorized_keys du compte SFTP. Chaque téléphone conserve sa clé privée dans Android Keystore.")
        val phoneFingerprint = label("").apply { setTextIsSelectable(true) }
        val publicKey = label("").apply { setTextIsSelectable(true) }
        button("Afficher et copier ma clé publique") {
            thread {
                val identity = runCatching { phoneKey() }.getOrNull()
                val key = identity?.authorizedKey()
                val digest = identity?.let { fingerprint(it.publicKeyBlob) }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    phoneFingerprint.text = digest?.let { getString(R.string.phone_fingerprint, it) }.orEmpty()
                    publicKey.text = key ?: getString(R.string.archive_key_failed)
                    if (key != null) getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Clé publique AmiDiag", key))
                }
            }
        }
        val error = label("")
        var saving = false
        button("Enregistrer") {
            if (saving) return@button
            val config = try {
                if (!enabled.isChecked) null else ArchiveConfig(ssid.text.toString(), ip.text.toString().trim(),
                    port.text.toString().toIntOrNull() ?: 0, user.text.toString().trim(),
                    directory.text.toString().trim().trimEnd('/'), device.text.toString().trim(),
                    pin.text.toString().trim(), rsa.isChecked)
            } catch (e: IllegalArgumentException) {
                error.text = e.message
                return@button
            }
            saving = true
            thread {
                val ok = runCatching { store.save(config); scheduleArchive() }.isSuccess
                runOnUiThread {
                    saving = false
                    if (ok) finish() else error.setText(R.string.archive_save_failed)
                }
            }
        }
        button("Annuler") { if (!saving) finish() }
    }
}
