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
internal fun wifi() = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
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
        if (!store.hasPending(config)) {
            if (store.status == SyncStore.WAIT) store.message("Aucune mesure en attente")
            return false
        }
        fun current() = !BluetoothCapture.running && active === params && store.enabled && store.revision == version
        return onHomeWifi(params, config.ssid, ::current, store::message) { network, allowed ->
            val sockets = if (config.tls) WifiTls { network.bindSocket(it) } else network.socketFactory
            var incomplete = false
            do {
                publish(config, { store.begin(version, config) }, sockets, allowed) { sensor, idx, reading ->
                    store.ack(version, sensor, idx, reading)
                    incomplete = reading.incomplete
                }
                if (!allowed()) return@onHomeWifi true
            } while (store.hasPending(config))
            val note = if (incomplete) " · bilan incomplet" else ""
            store.message("Lot acquitté par le broker · $TOPIC$note")
            if (Storage(this).autoDays != 0 && ArchiveStore(this).enabled) scheduleArchive()
            false
        }
    }
}

internal fun Context.onHomeWifi(
    params: JobParameters, expected: String, current: () -> Boolean, report: (String) -> Unit,
    work: (Network, () -> Boolean) -> Boolean
): Boolean {
    return onWifiNetwork(params.network ?: return true, expected, current, report, work)
}

internal fun Context.onWifiNetwork(
    network: Network, expected: String, current: () -> Boolean, report: (String) -> Unit,
    work: (Network, () -> Boolean) -> Boolean
): Boolean {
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
        fun allowed() = current() && matchesSsid(callback.ssid, expected)
        if (!current()) return true
        ssidProblem(callback.ssid, expected)?.let {
            report(it)
            return true
        }
        return work(network, ::allowed)
    } finally {
        cm.unregisterNetworkCallback(callback)
    }

}
