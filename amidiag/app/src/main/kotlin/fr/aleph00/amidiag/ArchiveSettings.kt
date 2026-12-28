package fr.aleph00.amidiag

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.ImageView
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

    private var camera: CameraDialog? = null
    private lateinit var importPin: (String) -> Unit

    private fun scan() {
        camera = CameraDialog(this, importPin).also { it.show() }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 51) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) scan()
        else Toast.makeText(this, "Caméra refusée · le collage reste disponible", Toast.LENGTH_LONG).show()
    }

    override fun onStart() {
        super.onStart()
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        status.text = store.status
    }

    override fun onStop() {
        camera?.close()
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
        label("Tous les trajets locaux, y compris les anciens et les captures interrompues, seront copiés sur le serveur. Le nettoyage local est réglé séparément. MQTT est indépendant.")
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
        var confirmed = old?.fingerprint to rsa.isChecked
        fun review(value: String) {
            val proposed = value.trim()
            if (!validPin(proposed)) {
                pin.error = "Empreinte invalide · coller uniquement le champ SHA256 complet"
                Toast.makeText(this, "Empreinte invalide", Toast.LENGTH_SHORT).show()
                return
            }
            val type = rsa.isChecked
            AlertDialog.Builder(this).setTitle(if (old == null) "Confirmer l’hôte" else "Remplacer la clé d’hôte ?")
                .setMessage("Comparer avec le serveur de confiance.\n\n${if (type) "RSA" else "ECDSA P-256"}\n$proposed")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Confirmer") { _, _ ->
                    pin.setText(proposed)
                    confirmed = proposed to type
                    pin.error = null
                }.show()
        }
        importPin = ::review
        rsa.setOnCheckedChangeListener { _, _ -> pin.text.clear() }
        button("Scanner le QR du serveur") {
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scan()
            else requestPermissions(arrayOf(Manifest.permission.CAMERA), 51)
        }
        button("Coller et examiner l’empreinte") {
            review(getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString().orEmpty())
        }
        label("Clé du téléphone", 20)
        label("Ajouter la clé publique à authorized_keys du compte SFTP. Chaque téléphone conserve sa clé privée dans Android Keystore.")
        val phoneFingerprint = label("").apply { setTextIsSelectable(true) }
        val publicKey = label("").apply { setTextIsSelectable(true) }
        val qr = ImageView(this).apply {
            adjustViewBounds = true
            contentDescription = "QR de la clé publique du téléphone"
            form.addView(this)
        }
        button("Afficher le QR et ma clé publique") {
            thread {
                val identity = runCatching { phoneKey() }.getOrNull()
                val key = identity?.authorizedKey()
                val digest = identity?.let { fingerprint(it.publicKeyBlob) }
                val bitmap = key?.let { Bitmap.createBitmap(qrPixels(it, 900), 900, 900, Bitmap.Config.ARGB_8888) }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    phoneFingerprint.text = digest?.let { getString(R.string.phone_fingerprint, it) }.orEmpty()
                    publicKey.text = key ?: getString(R.string.archive_key_failed)
                    qr.setImageBitmap(bitmap)
                }
            }
        }
        button("Copier la clé publique") {
            val key = publicKey.text.toString()
            if (key.startsWith("ssh-rsa ")) {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Clé publique AmiDiag", key))
                Toast.makeText(this, "Clé publique copiée", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this, "Afficher la clé publique d’abord", Toast.LENGTH_SHORT).show()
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
            if (config != null && confirmed != (config.fingerprint to config.rsaHost)) {
                review(config.fingerprint)
                error.setText(R.string.archive_reviewed)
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
