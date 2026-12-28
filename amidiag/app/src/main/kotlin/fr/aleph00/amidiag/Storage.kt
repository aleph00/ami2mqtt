package fr.aleph00.amidiag

import android.content.Context
import android.net.ConnectivityManager
import java.util.UUID

internal fun Long.volume() = "${(this / 1e6).fmt()} Mo"

internal class Storage(private val context: Context) {
    val prefs = context.getSharedPreferences("cleanup", Context.MODE_PRIVATE)
    private val archives = ArchiveStore(context)
    private val sync = SyncStore(context)
    val autoDays get() = retention(runCatching { prefs.getInt("days", 0) }.getOrNull())
    val generation get() = prefs.getString("generation", null)
    val pinned get() = prefs.getStringSet("pinned", emptySet()).orEmpty().toSet()
    val destination get() = if (archives.enabled) archives.config()?.destination else null

    fun pin(id: String, pin: Boolean) = synchronized(cleanupGate) {
        prefs.edit().putStringSet("pinned", if (pin) pinned + id else pinned - id).apply()
    }

    fun automatic(days: Int) {
        synchronized(cleanupGate) {
            prefs.edit().putInt("days", retention(days)).putString("generation", UUID.randomUUID().toString()).apply()
        }
        // Replace the previous job. There is no separate deferred deletion task.
        context.scheduleArchive()
    }

    fun policy(days: Int): Policy = try {
        Policy(destination, days, pinned, when {
            BluetoothCapture.running -> "Capture en cours"
            sync.blocksCleanup() -> "Lot MQTT en attente"
            else -> null
        })
    } catch (_: Exception) { Policy(null, days, blocked = "Réglages illisibles") }

    fun inventory(rules: Policy) = context.filesDir.sessionFolders().map { inspect(it, rules) }

    fun report(message: String) = prefs.edit().putString("report", message).apply()

    /** Manual confirmation only applies to the selected local snapshots and the current destination. */
    fun manual(rows: List<LocalTrip>, days: Int, expected: String, open: () -> Boolean) {
        synchronized(transferLock) {
            val revision = archives.version
            val config = checkNotNull(archives.config())
            check(config.destination == expected)
            fun ready() = open() && !BluetoothCapture.running && archives.enabled && archives.version == revision
            val wifi = context.getSystemService(ConnectivityManager::class.java).activeNetwork
            if (wifi == null || !ready()) return report("Wi-Fi indisponible ou capture en cours")
            report("Vérification du Wi-Fi autorisé…")
            context.onWifiNetwork(wifi, config.ssid, ::ready, ::report) { network, allowed ->
                withSftp(config, phoneKey(), { network.socketFactory.createSocket() }, allowed) { remote ->
                    execute(remote, rows, days, allowed)
                }
                false
            }
        }
    }

    fun execute(remote: ArchiveRemote, rows: List<LocalTrip>, days: Int, allowed: () -> Boolean) {
        var freed = 0L
        var skipped = 0
        for (row in rows) {
            if (!allowed()) break
            try {
                row.clean(remote, { policy(days) }, { freed += it }, allowed)
            } catch (_: Exception) {
                skipped++
                prefs.edit().putString(row.folder.name, "Contrôle ou retrait interrompu").apply()
                continue
            }
            prefs.edit().remove(row.folder.name).apply()
        }
        val suffix = if (allowed()) "" else " · interrompu"
        report("${freed.volume()} libérés ($freed octets) · $skipped contrôle(s) en échec$suffix")
    }
}
