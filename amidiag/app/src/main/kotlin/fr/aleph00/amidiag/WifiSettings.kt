package fr.aleph00.amidiag

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.WindowInsets
import android.widget.*

abstract class WifiSettings : Activity() {
    protected lateinit var form: LinearLayout
    private lateinit var access: TextView
    protected fun label(text: String, size: Int = 15) = TextView(this).also {
        it.text = text
        it.textSize = size.toFloat()
        it.setTextColor(if (size > 16) bright else muted)
        it.setPadding(0, dp(12), 0, dp(4))
        form.addView(it)
    }

    protected fun field(title: String, value: String, numeric: Boolean = false) = EditText(this).also {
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

    protected fun button(title: String, click: () -> Unit) = Button(this).also {
        it.text = title
        it.isAllCaps = false
        it.setOnClickListener { click() }
        form.addView(it)
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        if (!::access.isInitialized) return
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
    }

    protected fun wifiPermissions() {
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
    }
}
