package fr.aleph00.amidiag

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import fr.aleph00.amidiag.capture.LiveData
import fr.aleph00.amidiag.capture.CanFilter
import fr.aleph00.amidiag.dashboard.CellScale
import fr.aleph00.amidiag.dashboard.CellStatus
import fr.aleph00.amidiag.dashboard.Zone
import fr.aleph00.amidiag.dashboard.cellReading
import java.util.Locale
import kotlin.math.roundToInt

internal fun Activity.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

class MainActivity : Activity() {
    private val preferences by lazy { getSharedPreferences("dashboard", MODE_PRIVATE) }
    private var scale = CellScale()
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
    private lateinit var minimum: TextView
    private lateinit var maximum: TextView
    private lateinit var soc: TextView
    private lateinit var charge: ProgressBar
    private lateinit var current: TextView
    private lateinit var pack: TextView
    private lateinit var speed: TextView
    private lateinit var odometer: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scale = preferences.getString("scale", null)?.let { CellScale.parse(it.split('|')) } ?: CellScale()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF09121C.toInt())
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        scroll.addView(page)
        with(page) {
            row {
                label(this@MainActivity.title.toString(), 22, bright).expand()
                addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                    text = "MQTT"
                    setTextColor(accent)
                    setOnClickListener { startActivity(Intent(context, MqttSettings::class.java)) }
                })
                addView(Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                    text = "Jauge"
                    isAllCaps = false
                    setTextColor(accent)
                    setOnClickListener {
                        showScaleDialog(scale) { updated ->
                            scale = updated
                            preferences.edit().putString("scale", updated.fields().joinToString("|")).apply()
                            refresh()
                        }
                    }
                })
            }
            status = label("", 14)
            record = Button(context).apply {
                isAllCaps = false
                setOnClickListener {
                    if (BluetoothCapture.running) BluetoothCapture.session?.stop() else selectDevice()
                }
            }
            addView(record, MATCH_PARENT, WRAP_CONTENT)
            card {
                label("Minimum indisponible", 14).gravity = Gravity.CENTER
                label("Tension cellule candidate (non validée)", 17, bright).gravity = Gravity.CENTER
                voltage = label("", 56, bright).apply {
                    gravity = Gravity.CENTER
                    setAutoSizeTextTypeUniformWithConfiguration(22, 56, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    height = dp(88)
                }
                reason = label("", 14).apply { gravity = Gravity.CENTER }
                bar = VoltageBar(context)
                addView(bar, MATCH_PARENT, dp(56))
                row {
                    minimum = label("", 13).apply { expand() }
                    maximum = label("", 13)
                }
                limits = label("", 14).apply { gravity = Gravity.CENTER }
                row {
                    label("Batterie · SoC", 16, bright).expand()
                    soc = label("", 22, bright)
                }
                charge = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progressTintList = ColorStateList.valueOf(accent)
                    progressBackgroundTintList = ColorStateList.valueOf(track)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                addView(charge, MATCH_PARENT, dp(12))
            }
            card {
                row {
                    current = metric("Courant")
                    pack = metric("Tension pack")
                }
                row {
                    speed = metric("Vitesse")
                    odometer = metric("Odomètre")
                }
            }
            syncStatus = label("", 14)
            addView(Button(context).apply {
                setText(R.string.archive_settings)
                isAllCaps = false
                setOnClickListener { startActivity(Intent(context, ArchiveSettings::class.java)) }
            }, MATCH_PARENT, WRAP_CONTENT)
            recapButton = Button(context).apply {
                text = "Dernier trajet"
                isAllCaps = false
                setOnClickListener { showRecap() }
            }
            addView(recapButton, MATCH_PARENT, WRAP_CONTENT)
        }
        setContentView(scroll)
        if (sync.enabled && !BluetoothCapture.running) scheduleSync()
        if (archives.enabled && !BluetoothCapture.running) scheduleArchive()
        refresh()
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
        } else BluetoothCapture.choose(this) { notice = it }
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

    private var lastState: fr.aleph00.amidiag.capture.CaptureState? = null
    private var lastNotice: String? = null
    private var lastScale: CellScale? = null

    private fun showRecap() {
        val text = sync.recap ?: return
        preferences.edit().putString("seen", sync.session).apply()
        AlertDialog.Builder(this).setTitle("Bilan du trajet")
            .setMessage("$text\n\n${sync.status}").setPositiveButton("Fermer", null).show()
    }

    private var lastRunning = false

    private fun refresh() {
        val info = "Brut et CSV · GZIP local · ${sync.status}\nSFTP · ${archives.status}"
        if (syncStatus.text != info) syncStatus.text = info
        recapButton.visibility = if (sync.recap == null || BluetoothCapture.running) View.GONE else View.VISIBLE
        if (hasWindowFocus() && !BluetoothCapture.running && sync.session != null &&
            sync.session != preferences.getString("seen", null)) showRecap()
        if (BluetoothCapture.running) notice = null
        BluetoothCapture.failure?.let { notice = it }
        val capture = BluetoothCapture.session
        val state = capture?.state
        if (state?.data == null && state === lastState && lastNotice == notice && lastScale == scale && lastRunning == BluetoothCapture.running) return
        lastRunning = BluetoothCapture.running
        lastState = state
        lastNotice = notice
        lastScale = scale
        record.text = if (BluetoothCapture.running) "Arrêter la capture" else "Choisir le Vgate et enregistrer"
        val age = state?.data?.lastFrameNs?.let {
            " · %.1f s".format(Locale.FRANCE, (SystemClock.elapsedRealtimeNanos() - it) / 1e9)
        }.orEmpty()
        status.text = notice ?: if (state == null) "Vgate déconnecté · Acquisition inactive"
            else "${state.message}$age · ${state.errors} erreur(s) · ${state.invalidLines} rejet(s)"
        render(state?.data, capture?.filter == CanFilter.STANDARD)
    }

    private fun render(session: LiveData?, filter58X: Boolean) {
        val now = SystemClock.elapsedRealtimeNanos()
        val cell = cellReading(session?.cell, now, session != null, filter58X)
        val raw = cell.raw
        bar.update(scale, raw)
        minimum.text = "${volts(scale.min)} V"
        maximum.text = "${volts(scale.max)} V"
        voltage.text = raw?.let { "${volts(it)} V" } ?: "— V"
        voltage.setTextColor(raw?.let { scale.zone(it).color } ?: muted)
        reason.text = when (cell.status) {
            CellStatus.DISCONNECTED -> "Aucune connexion au Vgate"
            CellStatus.EXCLUDED_58X -> "Le filtre 58X exclut la trame 0x593"
            CellStatus.WAITING -> "En attente de la trame 0x593"
            CellStatus.STALE -> "Mesure périmée"
            CellStatus.CURRENT -> "0x593 · " + when (scale.zone(requireNotNull(raw))) {
                Zone.RED -> "Zone rouge"
                Zone.ORANGE -> "Zone orange"
                Zone.NEUTRAL -> "Zone neutre"
            }
        }
        limits.text = "Rouge < ${volts(scale.red)} V   ·   Orange < ${volts(scale.orange)} V"
        val traction = session?.traction?.freshAt(now)
        val motion = session?.motion?.freshAt(now)
        soc.text = "${traction?.socPct ?: "—"} %"
        charge.progress = traction?.socPct ?: 0
        charge.visibility = if (traction == null) View.INVISIBLE else View.VISIBLE
        current.text = traction?.let { "%+.1f A".format(Locale.FRANCE, it.dischargeCurrentA) } ?: "— A"
        pack.text = traction?.let { "%.2f V".format(Locale.FRANCE, it.voltageV) } ?: "— V"
        speed.text = "${motion?.speedKmh ?: "—"} km/h"
        odometer.text = motion?.let { "%,.1f km".format(Locale.FRANCE, it.odometerKm) } ?: "— km"
    }

    private fun View.expand() {
        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
    }

    private fun LinearLayout.label(value: String, size: Int, color: Int = muted) =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color)
            it.setPadding(0, dp(4), 0, dp(4))
            addView(it)
        }

    private fun LinearLayout.row(content: LinearLayout.() -> Unit) {
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            content()
        }, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun LinearLayout.metric(name: String): TextView {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(column)
        column.expand()
        column.label(name, 14)
        return column.label("", 20, bright)
    }

    private fun LinearLayout.card(content: LinearLayout.() -> Unit) {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(0xFF152331.toInt())
                cornerRadius = dp(20).toFloat()
            }
            content()
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
    }
}
