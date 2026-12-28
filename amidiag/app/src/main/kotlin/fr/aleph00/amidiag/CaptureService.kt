package fr.aleph00.amidiag

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import fr.aleph00.amidiag.capture.CanFilter
import fr.aleph00.amidiag.capture.Capture
import kotlin.concurrent.thread

class CaptureService : Service() {
    private val channel = "acquisition"
    private val main = Handler(Looper.getMainLooper())
    private var capture: Capture? = null
    private var displayed = ""

    override fun onBind(intent: Intent?) = null

    private fun notification(message: String): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, CaptureService::class.java).setAction("STOP"), flags)
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_ami)
            .setContentTitle("AmiDiag · Acquisition").setContentText(message)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build()).build()
    }

    private val tick = object : Runnable {
        override fun run() {
            val state = capture?.state ?: return
            val message = "${state.message} · ${state.errors} erreur(s)"
            if (message != displayed) {
                getSystemService(NotificationManager::class.java).notify(1, notification(message))
                displayed = message
            }
            main.postDelayed(this, 2000)
        }
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            capture?.stop() ?: stopSelf()
            return START_NOT_STICKY
        }
        if (BluetoothCapture.running) return START_NOT_STICKY
        BluetoothCapture.failure = null
        try {
            val device = getSystemService(BluetoothManager::class.java).adapter!!
                .getRemoteDevice(checkNotNull(intent?.getStringExtra("address")))
            val filter = CanFilter.valueOf(checkNotNull(intent?.getStringExtra("filter")))
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, "Enregistrement CAN", NotificationManager.IMPORTANCE_LOW))
            startForeground(1, notification("Ouverture du journal"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            var recoveryScheduled = false
            val store = SyncStore(this)
            val session = Capture(filesDir, filter, SystemClock::elapsedRealtimeNanos, open = {
                check(device.bondState == BluetoothDevice.BOND_BONDED) { "Appairage absent" }
                SppLink(device)
            }, checkpoint = { partial ->
                try {
                    store.save(partial, partial = true)
                    if (!recoveryScheduled && store.enabled) {
                        scheduleSync()
                        recoveryScheduled = true
                    }
                } catch (_: Exception) {
                    BluetoothCapture.failure = "Bilan intermédiaire indisponible · enregistrement en cours"
                }
            })
            capture = session
            BluetoothCapture.session = session
            synchronized(cleanupGate) { BluetoothCapture.running = true }
            runCatching { scheduleArchive() }
            main.post(tick)
            thread(name = "ami-spp") {
                try {
                    session.run()?.let { trip ->
                        val summary = runCatching { trip.saveSummary(filesDir, filter.mask) }
                        store.save(trip)
                        BluetoothCapture.failure = if (summary.isFailure) "Bilan JSON indisponible · vérifier le stockage" else null
                    }
                } catch (_: Exception) {
                    BluetoothCapture.failure = "Vérifier le stockage du bilan et la synchronisation"
                } finally {
                    main.post {
                        main.removeCallbacks(tick)
                        BluetoothCapture.running = false
                        capture = null
                        runCatching { scheduleSync() }.onFailure { store.message("En attente · planification refusée") }
                        runCatching { scheduleArchive() }.onFailure { ArchiveStore(this).message("Planification refusée") }
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        } catch (_: RuntimeException) {
            BluetoothCapture.failure = "Service indisponible · vérifier Bluetooth et autorisations"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        capture?.stop()
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        capture?.stop()
        super.onDestroy()
    }
}
