package fr.aleph00.amidiag

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Build
import fr.aleph00.amidiag.capture.CanFilter
import fr.aleph00.amidiag.capture.Capture
import fr.aleph00.amidiag.capture.SerialLink
import java.util.UUID

private val spp = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

// Permission checked before selection. Revocation or unpairing terminates the worker.
@SuppressLint("MissingPermission")
internal class SppLink(device: BluetoothDevice) : SerialLink {
    private val socket = device.createRfcommSocketToServiceRecord(spp)
    override fun connect() = socket.connect()
    override val input get() = socket.inputStream
    override val output get() = socket.outputStream
    override fun close() = socket.close()
}

// Single owner across activity recreation. Never retain an Activity in the worker.
internal object BluetoothCapture {
    var session: Capture? = null
    @Volatile var running = false
    @Volatile var failure: String? = null

    @SuppressLint("MissingPermission")
    fun choose(activity: Activity, configureOnly: Boolean = false, report: (String) -> Unit) {
        if (running && !configureOnly) return
        if (activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            val requested = mutableListOf(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
            activity.requestPermissions(requested.toTypedArray(), 31)
            return
        }
        try {
            val adapter = activity.getSystemService(BluetoothManager::class.java)?.adapter
                ?: return report("Bluetooth indisponible")
            if (!adapter.isEnabled) return report("Activer le Bluetooth dans Android")
            val devices = adapter.bondedDevices.sortedBy { it.name }
            if (devices.isEmpty()) return report("Appairer le Vgate dans les réglages Android")
            val prefs = activity.getSharedPreferences("bluetooth", Activity.MODE_PRIVATE)
            val previous = prefs.getString("address", null)
            var selected = devices.indexOfFirst { it.address == previous }
            val names = devices.map { "${it.name ?: "Appareil"}\n${it.address}" }.toTypedArray()
            val dialog = AlertDialog.Builder(activity)
                .setTitle("Adaptateur déjà appairé")
                .setSingleChoiceItems(names, selected) { dialog, index ->
                    selected = index
                    (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                }
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Continuer") { _, _ ->
                    val device = devices[selected]
                    prefs.edit().putString("address", device.address).apply()
                    confirm(activity, device, configureOnly)
                }.show()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = selected >= 0
        } catch (_: SecurityException) {
            report("Accès Bluetooth refusé")
        }
    }

    private fun confirm(activity: Activity, device: BluetoothDevice, configureOnly: Boolean) {
        val prefs = activity.getSharedPreferences("bluetooth", Activity.MODE_PRIVATE)
        var filter = if (prefs.getString("filter", null) == "5XX") CanFilter.EXPERIMENTAL else CanFilter.STANDARD
        AlertDialog.Builder(activity)
            .setTitle("Filtre CAN")
            .setSingleChoiceItems(arrayOf("58X · traction et odomètre", "5XX · expérimental, risque de pertes"), filter.ordinal) { _, i ->
                filter = if (i == 0) CanFilter.STANDARD else CanFilter.EXPERIMENTAL
            }
            .setNegativeButton("Annuler", null)
            .setPositiveButton(if (configureOnly) "Enregistrer" else "Continuer") { _, _ ->
                if (configureOnly) {
                    prefs.edit().putString("filter", filter.mask).apply()
                    return@setPositiveButton
                }
                AlertDialog.Builder(activity)
                    .setTitle("Capture ${filter.mask} · banc isolé")
                    .setMessage("Déconnecter le PC du Vgate. Le mode silencieux ne garantit pas " +
                        "l’absence d’émission CAN. Utiliser uniquement sur banc isolé avant validation matérielle.\n\n" +
                        "Capture en arrière-plan. Arrêt depuis la notification ou l’application.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Démarrer") { _, _ ->
                        prefs.edit().putString("filter", filter.mask).apply()
                        try {
                            activity.startForegroundService(Intent(activity, CaptureService::class.java)
                                .putExtra("address", device.address).putExtra("filter", filter.name))
                        } catch (_: RuntimeException) {
                            failure = "Démarrage refusé par Android"
                        }
                    }
                    .show()
            }.show()
    }
}
