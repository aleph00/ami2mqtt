package fr.aleph00.amidiag

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.*
import fr.aleph00.amidiag.capture.CaptureState
import fr.aleph00.amidiag.capture.CanFilter
import fr.aleph00.amidiag.dashboard.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun android.content.Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
internal fun Double.fmt(n: Int = 1) = "%.${n}f".format(Locale.FRANCE, this)

class MainActivity : Activity() {
    private val preferences by lazy { getSharedPreferences("dashboard", MODE_PRIVATE) }
    private var scale = CellScale()
    private var range = RangeSettings()
    private var configureOnly = false
    private val sync by lazy { SyncStore(this) }
    private val archives by lazy { ArchiveStore(this) }
    private lateinit var syncStatus: TextView
    private lateinit var recapButton: Button
    private lateinit var status: TextView
    private lateinit var record: Button
    private var notice: String? = null
    private lateinit var bar: VoltageBar
    private lateinit var voltage: TextView
    private lateinit var reason: TextView
    private lateinit var limits: TextView
    private lateinit var soc: TextView
    private lateinit var estimate: TextView
    private lateinit var reserve: TextView
    private lateinit var detail: TextView
    private lateinit var powerBar: PowerBar
    private lateinit var diagnostic: Diagnostic
    private var second = false

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("second", second)
        outState.putBoolean("configure", configureOnly)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scale = preferences.getString("scale", null)?.let { CellScale.parse(it.split('|')) } ?: CellScale()
        range = RangeSettings(preferences.getFloat("ah", 88.8f).toString().toDouble(), preferences.getInt("reserve", 10))
        configureOnly = savedInstanceState?.getBoolean("configure") == true
        val page = column()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF091319.toInt())
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
            addView(page)
        }
        page.setPadding(dp(16), dp(6), dp(16), dp(22))
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        page.addView(header)
        val drive = column()
        diagnostic = Diagnostic(this)
        val driving = header.action("Conduite")
        val battery = header.action("Diagnostic")
        header.action("⚙", false).apply {
            textSize = 25f
            contentDescription = "Réglages"
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
            setPadding(0,0,0,0)
            setOnClickListener { settings() }
        }
        fun show(diag: Boolean) {
            second = diag
            drive.visibility = if (diag) View.GONE else View.VISIBLE
            diagnostic.visibility = if (diag) View.VISIBLE else View.GONE
            for (tab in listOf(driving, battery)) {
                tab.isSelected = (tab == battery) == diag
                tab.setTextColor(if (tab.isSelected) accent else muted)
                tab.setBackgroundColor(if (tab.isSelected) 0xFF193338.toInt() else 0)
            }
            scroll.scrollTo(0,0)
            refresh()
        }
        driving.setOnClickListener { show(false) }
        battery.setOnClickListener { show(true) }
        status = page.label("", 13)
        page.addView(drive)
        page.addView(diagnostic)
        with(drive) {
            label("Tension minimale · Vmin candidate", 16).gravity = Gravity.CENTER
            voltage = label("", 78, bright).apply {
                setAutoSizeTextTypeUniformWithConfiguration(24, 84, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                maxLines = 1
                height = dp(if (resources.configuration.screenHeightDp < 600) 88 else 114)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            bar = VoltageBar(context)
            addView(bar, MATCH_PARENT, dp(56))
            limits = label("", 13).apply { gravity = Gravity.CENTER }
            reason = label("", 16).apply { gravity = Gravity.CENTER }
            val row = LinearLayout(context)
            addView(row)
            fun metric(name: String): LinearLayout = column().also {
                row.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                it.label(name, 15)
            }
            with(metric("Batterie")) {
                soc = label("", 34, bright)
                label("SoC du BMS", 13)
            }
            with(metric("Autonomie estimée")) {
                estimate = label("", 34, bright)
                reserve = label("", 13)
            }
            detail = label("", 21, accent).apply { gravity = Gravity.CENTER; minHeight = dp(44) }
            powerBar = PowerBar(context)
            addView(powerBar, MATCH_PARENT, dp(16))
        }
        record = page.action("", false).apply {
            setOnClickListener {
                configureOnly = false
                if (BluetoothCapture.running) BluetoothCapture.session?.stop() else selectDevice()
            }
        }
        syncStatus = page.label("", 13)
        recapButton = page.action("Dernier trajet", false).apply { setOnClickListener { showRecap() } }
        setContentView(scroll)
        if (sync.enabled && !BluetoothCapture.running) scheduleSync()
        if (archives.enabled && !BluetoothCapture.running) scheduleArchive()
        show(savedInstanceState?.getBoolean("second") == true)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun LinearLayout.label(value: String, size: Int, color: Int = muted) =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color)
            it.setPadding(0, dp(3), 0, dp(3))
            addView(it, MATCH_PARENT, WRAP_CONTENT)
        }

    private fun LinearLayout.action(title: String, tab: Boolean = true) =
        Button(context, null, android.R.attr.borderlessButtonStyle).also {
            it.text = title
            it.isAllCaps = false
            it.setTextColor(accent)
            it.setPadding(dp(4), 0, dp(4), 0)
            it.setBackgroundColor(0xFF172932.toInt())
            addView(it, LinearLayout.LayoutParams(if (tab) 0 else MATCH_PARENT, WRAP_CONTENT, if (tab) 1f else 0f))
        }

    private fun settings() {
        val form = column().apply { setBackgroundColor(0xFF091319.toInt()); setPadding(dp(12), dp(6), dp(12), dp(6)) }
        fun section(name: String, content: LinearLayout.() -> Unit) {
            val head = form.action("›   $name", false).apply { gravity = Gravity.CENTER_VERTICAL }
            val body = column().apply { content(); visibility = View.GONE }
            form.addView(body)
            head.setOnClickListener {
                val expand = body.visibility == View.GONE
                body.visibility = if (expand) View.VISIBLE else View.GONE
                head.text = getString(R.string.section_toggle, if (expand) "⌄" else "›", name)
            }
        }
        section("Affichage et jauge") {
            action("Échelle et aperçu", false).setOnClickListener {
                showScaleDialog(scale) { updated ->
                    scale = updated
                    preferences.edit().putString("scale", updated.fields().joinToString("|")).apply()
                    refresh()
                }
            }
            action("Information secondaire", false).setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("Complément de conduite")
                    .setSingleChoiceItems(arrayOf("Puissance", "Températures", "Aucun"),
                        preferences.getInt("extra", 0)) { dialog, index ->
                        preferences.edit().putInt("extra", index).apply()
                        dialog.dismiss()
                        refresh()
                    }.show()
            }
        }
        section("Autonomie") {
            label("Énergie nette sur 15 min maximum · 44 V approximatifs. Estimation sans prédiction de coupure.", 14)
            fun input(name: String, value: String): EditText {
                val caption = label(name, 14)
                return EditText(context).also {
                    it.id = View.generateViewId()
                    caption.labelFor = it.id
                    it.keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789,.")
                    it.setText(value)
                    addView(it)
                }
            }
            val ah = input("Capacité de référence · 1 à 200 Ah", range.capacityAh.fmt())
            val pct = input("Réserve · 0 à 50 %", range.reserve.toString())
            action("Enregistrer", false).setOnClickListener {
                val capacity = ah.text.toString().replace(',', '.')
                val limit = pct.text.toString().toIntOrNull()
                if (!Regex("""\d{1,3}(\.\d)?""").matches(capacity) || capacity.toDouble() !in 1.0..200.0)
                    ah.error = "De 1 à 200 Ah, une décimale"
                else if (limit == null || limit !in 0..50) pct.error = "Entier de 0 à 50"
                else {
                    range = RangeSettings(capacity.toDouble(), limit)
                    preferences.edit().putFloat("ah", range.capacityAh.toFloat()).putInt("reserve", limit).apply()
                    Toast.makeText(context, "Autonomie enregistrée", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
        }
        section("Bluetooth et capture") {
            label("Filtre 58X sans Vmin · 5XX expérimental. Les modifications s’appliquent à la prochaine session.", 14)
            action("Choisir l’appareil et le filtre", false).setOnClickListener { configureOnly = true; selectDevice() }
        }
        fun destination(name: String, type: Class<*>) = section(name) {
            action("Ouvrir · $name", false).setOnClickListener { startActivity(Intent(context, type)) }
        }
        destination("MQTT et Domoticz", MqttSettings::class.java)
        destination(getString(R.string.archive_settings), ArchiveSettings::class.java)
        destination("Stockage du téléphone", StorageSettings::class.java)
        AlertDialog.Builder(this).setTitle("Réglages").setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Fermer", null).show()
    }

    private fun selectDevice() {
        notice = null
        BluetoothCapture.failure = null
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean("askedNotification", false)) {
            preferences.edit().putBoolean("askedNotification", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 32)
        } else BluetoothCapture.choose(this, configureOnly) { notice = it }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 32) selectDevice()
        if (code == 31) {
            preferences.edit().putBoolean("askedNotification", true).apply()
            if (results.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) selectDevice()
            else notice = "Permission Bluetooth refusée"
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            status.postDelayed(this, 250)
        }
    }

    override fun onStart() {
        super.onStart()
        ticker.run()
    }

    override fun onStop() {
        status.removeCallbacks(ticker)
        super.onStop()
    }

    private fun showRecap() {
        val text = sync.recap ?: return
        preferences.edit().putString("seen", sync.session).apply()
        AlertDialog.Builder(this).setTitle("Bilan du trajet")
            .setMessage("$text\n\n${sync.status}").setPositiveButton("Fermer", null).show()
    }

    private fun refresh() {
        val info = "Brut et CSV · GZIP local · ${sync.status}\nSFTP · ${archives.status}"
        if (syncStatus.text != info) syncStatus.text = info
        recapButton.visibility = if (sync.recap == null || BluetoothCapture.running) View.GONE else View.VISIBLE
        if (hasWindowFocus() && !BluetoothCapture.running && sync.session != null &&
            sync.session != preferences.getString("seen", null)) showRecap()
        if (BluetoothCapture.running) notice = null
        BluetoothCapture.failure?.let { notice = it }
        val capture = BluetoothCapture.session
        render(capture?.state, capture?.filter == CanFilter.STANDARD, BluetoothCapture.running)
    }

    internal fun render(state: CaptureState?, filter58X: Boolean, running: Boolean) {
        record.text = if (running) "Arrêter la capture" else "Choisir le Vgate et enregistrer"
        val age = state?.data?.lastFrameNs?.let {
            " · %.1f s".format(Locale.FRANCE, (SystemClock.elapsedRealtimeNanos() - it) / 1e9)
        }.orEmpty()
        status.text = notice ?: if (state == null) "Vgate déconnecté · Acquisition inactive"
            else "${state.message}$age · ${state.errors} erreur(s) · ${state.invalidLines} rejet(s)"
        val session = state?.data
        val now = SystemClock.elapsedRealtimeNanos()
        if (second) return diagnostic.display(session, now, filter58X)
        val cell = cellReading(session?.cell, now, session != null, filter58X)
        val raw = cell.raw
        bar.update(scale, raw)
        limits.text = getString(R.string.scale_values, volts(scale.min), volts(scale.red), volts(scale.orange), volts(scale.max))
        voltage.text = raw?.let { "${volts(it)} V" } ?: "— V"
        val tone = raw?.let { scale.zone(it).color } ?: muted
        voltage.setTextColor(tone)
        reason.setTextColor(tone)
        reason.text = when (cell.status) {
            CellStatus.DISCONNECTED -> "Aucune connexion au Vgate"
            CellStatus.EXCLUDED_58X -> "Le filtre 58X exclut la trame 0x593"
            CellStatus.WAITING -> "En attente de la trame 0x593"
            CellStatus.STALE -> "Mesure périmée"
            CellStatus.CURRENT -> (session?.pair?.let { "Groupe ${it.lowGroup} · " } ?: "0x593 · ") + when (scale.zone(requireNotNull(raw))) {
                Zone.RED -> "Zone rouge"
                Zone.ORANGE -> "Zone orange"
                Zone.NEUTRAL -> "Zone verte"
            }
        }
        val traction = session?.traction?.freshAt(now)
        soc.text = getString(R.string.soc_value, traction?.socPct ?: "—")
        val rate = session?.whPerKm?.takeIf { session.motion?.freshAt(now) != null }
        val km = range.km(traction?.socPct, rate)
        estimate.text = getString(R.string.km_value, km ?: "—")
        reserve.text = if (traction != null && km == null) "Calcul en cours" else "Réserve ${range.reserve} %"
        val power = traction?.dischargePowerW
        val extra = preferences.getInt("extra", 0)
        powerBar.visibility = if (extra == 0) View.VISIBLE else View.GONE
        powerBar.watts = power
        detail.visibility = if (extra == 2) View.GONE else View.VISIBLE
        detail.text = when (extra) {
            0 -> when {
                power == null -> "Puissance  — kW"
                power < 0 -> "↙ Récupération   ${(abs(power) / 1000).fmt()} kW"
                power > 0 -> "↗ Traction   ${(power / 1000).fmt()} kW"
                else -> "Puissance   0,0 kW"
            }
            1 -> session?.temperatureText(now) ?: "Températures  — °C"
            else -> ""
        }
    }
}
