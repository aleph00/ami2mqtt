package fr.aleph00.amidiag

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.WindowInsets
import android.widget.*
import kotlin.concurrent.thread

class MqttSettings : Activity() {
    private val store by lazy { SyncStore(this) }
    private lateinit var form: LinearLayout
    private lateinit var access: TextView
    private lateinit var status: TextView
    private var configReadable = true
    private val statusListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "status" || key == "enabled") status.text = store.status
    }

    override fun onStart() {
        super.onStart()
        store.prefs.registerOnSharedPreferenceChangeListener(statusListener)
        if (configReadable) status.text = store.status
    }

    override fun onStop() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(statusListener)
        super.onStop()
    }

    private fun label(text: String, size: Int = 15) = TextView(this).also {
        it.text = text
        it.textSize = size.toFloat()
        it.setTextColor(if (size > 16) bright else muted)
        it.setPadding(0, dp(12), 0, dp(4))
        form.addView(it)
    }

    private fun field(title: String, value: String, numeric: Boolean = false) = EditText(this).also {
        val caption = label(title)
        it.id = android.view.View.generateViewId()
        caption.labelFor = it.id
        it.inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        it.setSingleLine()
        it.setText(value)
        it.isSaveEnabled = false
        form.addView(it)
    }

    private fun button(title: String, click: () -> Unit) = Button(this).also {
        it.text = title
        it.isAllCaps = false
        it.setOnClickListener { click() }
        form.addView(it)
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        access.text = when {
            !granted(Manifest.permission.ACCESS_FINE_LOCATION) -> "SSID inaccessible · autoriser la localisation précise"
            !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) -> "Wi-Fi en arrière-plan · choisir « Toujours autoriser »"
            else -> "Autorisations SSID accordées · laisser la localisation Android activée"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(28))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xFF09121C.toInt())
            addView(form)
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        })
        label("MQTT · Domoticz", 24)
        status = label(store.status)
        val old = runCatching { store.broker() }.getOrElse {
            configReadable = false
            status.text = "Configuration illisible · ressaisir les paramètres"
            null
        }
        label("Vérifier que la passerelle MQTT de Domoticz écoute « $TOPIC ».")
        val enabled = CheckBox(this).apply {
            text = getString(R.string.mqtt_publish, TOPIC)
            isChecked = store.enabled
            form.addView(this)
        }
        val ssid = field("Wi-Fi domestique · nom exact (SSID)", old?.ssid.orEmpty())
        label("Pour lire le SSID après fermeture, Android exige la localisation précise et l’accès en arrière-plan. AmiDiag ne lit aucune position GPS. Sans accès, les valeurs restent en attente.")
        access = label("")
        button("Autorisations Wi-Fi") {
            if (!granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
                !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply()
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION), 41)
            } else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        if (store.enabled && old != null) {
            button("Réessayer les envois en attente") {
                scheduleSync()
                Toast.makeText(this, "Envoi planifié avec les réglages enregistrés", Toast.LENGTH_SHORT).show()
            }
            button("Renvoyer les dernières mesures") {
                AlertDialog.Builder(this)
                    .setTitle("Renvoyer sur $TOPIC ?")
                    .setMessage("Les réglages déjà enregistrés seront utilisés. Les mesures conservent leur date d’origine, même si elles ont déjà été acquittées. Vérifier les automatismes Domoticz.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Renvoyer") { _, _ ->
                        thread {
                            val ok = runCatching { store.resend(); scheduleSync() }.isSuccess
                            runOnUiThread {
                                if (!ok) status.setText(R.string.mqtt_resend_failed)
                            }
                        }
                    }.show()
            }
        }
        label("Broker Mosquitto", 20)
        val ip = field("Adresse IPv4 privée", old?.ip.orEmpty())
        val port = field("Port", (old?.port ?: 1883).toString(), true)
        val tls = CheckBox(this).apply {
            text = "TLS · certificat valide pour cette adresse IP"
            isChecked = old?.tls == true
            setOnCheckedChangeListener { _, checked ->
                if (port.text.toString() in listOf("1883", "8883")) port.setText(if (checked) "8883" else "1883")
            }
            form.addView(this)
        }
        label("Sans TLS, les identifiants et mesures circulent en clair. Un autre réseau peut porter le même nom.")
        val user = field("Utilisateur (facultatif)", old?.user.orEmpty())
        val password = field("Mot de passe MQTT", "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(old?.password.orEmpty())
        }
        label("IDX Domoticz", 20)
        label("Un IDX distinct par capteur. Laisser vide pour ignorer. Pour les valeurs numériques, utiliser des capteurs simples ou personnalisés. Réserver un capteur texte à la date.")
        val fields = Sensor.entries.associateWith {
            if (it == Sensor.CELL_LOW) label("0x593 · hypothèses non validées", 18)
            field(it.label, old?.devices?.get(it)?.toString().orEmpty(), true)
        }
        label("Enregistrer avec MQTT actif redemande l’envoi des dernières mesures disponibles, y compris celles conservées hors ligne.")
        val error = label("")
        var saving = false
        fun save(networkName: String) {
            if (saving) return
            val config = try {
                if (!enabled.isChecked) null else Broker(networkName, ip.text.toString().trim(),
                    port.text.toString().toIntOrNull() ?: 0, tls.isChecked, user.text.toString(), password.text.toString(),
                    fields.filterValues { it.text.isNotBlank() }.mapValues { it.value.text.toString().toIntOrNull() ?: 0 })
            } catch (e: IllegalArgumentException) {
                error.text = e.message
                return
            }
            saving = true
            thread {
                val ok = runCatching { store.configure(config); scheduleSync() }.isSuccess
                runOnUiThread {
                    saving = false
                    if (ok) finish() else error.text = "Échec de sauvegarde ou de planification"
                }
            }
        }
        button("Enregistrer") {
            val name = ssid.text.toString()
            if (enabled.isChecked && name.isNotBlank() && name != name.trim()) {
                AlertDialog.Builder(this)
                    .setTitle("Espaces autour du nom Wi-Fi")
                    .setMessage("Le SSID commence ou finit par un espace. Garder ces espaces uniquement s’ils font partie du nom exact du réseau.")
                    .setPositiveButton("Retirer et enregistrer") { _, _ -> save(name.trim()) }
                    .setNegativeButton("Garder et enregistrer") { _, _ -> save(name) }
                    .setNeutralButton("Annuler", null).show()
            } else save(name)
        }
        button("Annuler") { if (!saving) finish() }
    }
}
