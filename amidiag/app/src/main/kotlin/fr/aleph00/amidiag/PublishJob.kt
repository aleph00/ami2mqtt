package fr.aleph00.amidiag

import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.net.*
import android.net.wifi.WifiInfo
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val JOB = 202
private fun wifi() = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()

internal fun Context.scheduleSync() {
    val store = SyncStore(this)
    val scheduler = getSystemService(JobScheduler::class.java)
    if (!store.enabled) {
        scheduler.cancel(JOB)
        return
    }
    val job = JobInfo.Builder(JOB, ComponentName(this, PublishJob::class.java))
        .setRequiredNetwork(wifi()).setPersisted(true)
        .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_LINEAR).build()
    if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) store.message("En attente · planification refusée")
}

class PublishJob : JobService() {
    @Volatile private var active: JobParameters? = null

    override fun onStartJob(params: JobParameters): Boolean {
        active = params
        thread(name = "ami-mqtt") {
            val store = SyncStore(this)
            val retry = try {
                deliver(params, store)
            } catch (_: SecurityException) {
                store.message("En attente · vérifier les autorisations Wi-Fi")
                true
            } catch (_: Exception) {
                store.message("En attente · vérifier le broker, TLS et les identifiants")
                true
            }
            Handler(Looper.getMainLooper()).post {
                if (active === params) {
                    active = null
                    jobFinished(params, retry)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (active === params) active = null
        return true
    }

    private fun deliver(params: JobParameters, store: SyncStore): Boolean {
        if (!store.enabled) return false
        if (BluetoothCapture.running) return true
        val version = store.revision
        val config = store.broker() ?: return false
        val pending = store.pending(config)
        if (pending.isEmpty()) {
            if (store.status == SyncStore.WAIT) store.message("Aucune mesure en attente")
            return false
        }
        val network = params.network ?: return true
        val cm = getSystemService(ConnectivityManager::class.java)
        val ready = CountDownLatch(1)
        val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            @Volatile var ssid: String? = null
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                if (n != network) return
                ssid = (caps.transportInfo as? WifiInfo)?.ssid
                ready.countDown()
            }
            override fun onLost(n: Network) {
                if (n == network) ssid = null
            }
        }
        cm.registerNetworkCallback(wifi(), callback)
        try {
            ready.await(4, TimeUnit.SECONDS)
            fun current() = !BluetoothCapture.running && active === params && store.enabled && store.revision == version
            fun allowed() = current() && matchesSsid(callback.ssid, config.ssid)
            if (!current()) return true
            ssidProblem(callback.ssid, config.ssid)?.let {
                store.message(it)
                return true
            }
            val sockets = if (config.tls) WifiTls { network.bindSocket(it) } else network.socketFactory
            publish(config, pending, sockets, ::allowed) { sensor, reading ->
                store.ack(version, sensor, reading)
            }
            if (!allowed() || store.pending(config).isNotEmpty()) return true
            store.message("État acquitté par le broker · $TOPIC")
            return false
        } finally {
            cm.unregisterNetworkCallback(callback)
        }
    }
}
